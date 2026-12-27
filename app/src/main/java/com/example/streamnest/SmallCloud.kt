package com.example.streamnest

import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Feature.smallSync: live sync that sends only what changed (see [SmallSync] for the places in the database).
 *
 * Before: every save while watching sent the whole history, the server sent all of it back to every device, and every short
 * network drop downloaded the whole account again (16 GB in December 2026).
 * Now: the live link follows users/<uid>/x only. Your place is one line every 5 s; a field that changed is one number, and a
 * device then reads just that field. The whole account is read once, when a device signs in (or gets this version).
 * Older versions: their fields are looked at when the app comes to the front and when a title opens or closes; for them the
 * full lists are written when a title closes.
 */
internal object SmallCloud {
    private lateinit var scope: CoroutineScope
    private lateinit var prefs: SharedPreferences
    @Volatile private var tree: JsonElement = JsonNull
    private val work = Mutex()
    private var me = ""

    fun init(s: CoroutineScope, p: SharedPreferences) {
        scope = s; prefs = p
        me = p.getString("smallDev", null) ?: java.util.UUID.randomUUID().toString().take(8).also { p.edit().putString("smallDev", it).apply() }
    }
    fun reset() { tree = JsonNull; synchronized(out) { out.clear(); mine.clear() }; full.clear(); lists.clear(); legacyAt = 0L }
    /** Signed out: the next account starts from its own copy. */
    fun forgetAccount() { reset(); val e = prefs.edit(); prefs.all.keys.filter { it.startsWith("sm|") }.forEach { e.remove(it) }; e.apply() }

    private fun node(vararg k: String): JsonObject? = k.fold(tree as JsonElement?) { a, x -> (a as? JsonObject)?.get(x) } as? JsonObject
    private fun num(e: JsonElement?) = (e as? JsonPrimitive)?.longOrNull
    private fun stamp(path: String) = num(node("s")?.get(SmallSync.stampKey(path))) ?: 0L
    /** The version of a field this device last had in common with the cloud. */
    private fun seen(path: String) = prefs.getLong("sm|b|$path", 0L)
    private fun setSeen(path: String, at: Long) = prefs.edit().putLong("sm|b|$path", at).apply()

    // ───────────── the live link ─────────────

    suspend fun loop() {
        var wait = 1_000L
        while (Cloud.canSync) {
            AppFront.on.first { it }
            val uid = Cloud.user.value?.uid ?: return
            val t = Cloud.token()
            if (t == null) { Cloud.status.value = "Offline — will retry"; wait = DbLive.nextWait(wait, 0); delay(wait); continue }
            if (Cloud.waitingForCloud || !prefs.getBoolean("sm|whole", false)) {
                if (!whole(uid, t)) { Cloud.status.value = "Offline — will retry"; wait = DbLive.nextWait(wait, 0); delay(wait); continue }
            }
            var fresh = true
            val end = DbLive.whileShown {
                DbLive.once("users/$uid/x", t) { _, now ->
                    work.withLock { val old = tree; tree = now; changed(uid, if (fresh) JsonNull else old) }
                    if (fresh) { fresh = false; scope.launch { runCatching { older(uid, all = true) } } }
                    Cloud.synced()
                }
            } ?: continue
            when (end.why) {
                "reauth" -> Cloud.dropToken()
                "denied" -> {
                    Cloud.dropToken()
                    if (end.livedMs < 5_000) { Cloud.status.value = "Sync blocked — verify your email (or check the database rules)"; ActLog.add("SYNC", "blocked by the account (verify the email, or the database rules)"); delay(30_000) }
                }
                else -> {
                    wait = DbLive.nextWait(wait, end.livedMs)
                    Cloud.status.value = "Offline — will retry"
                    ActLog.add("SYNC", "live link ended · ${end.why} · lived ${end.livedMs / 1000} s · net ${ActLog.netHandle()} · again in ${wait / 1000} s")
                    delay(wait)
                }
            }
        }
    }

    /** The whole account, once per device and account. */
    private suspend fun whole(uid: String, t: String): Boolean {
        val root = DbLive.readOnce("users/$uid", t) ?: return false
        work.withLock {
            Cloud.fullMerge(root as? JsonObject)
            Cloud.fields().forEach { p -> val at = Cloud.localAt(p); if (at > 0 && !Cloud.isDirty(p)) setSeen(p, at) }
            prefs.edit().putBoolean("sm|whole", true).putLong("sm|sent", System.currentTimeMillis()).apply()
        }
        return true
    }

    /** Works through what is different between [old] and the copy now. */
    private suspend fun changed(uid: String, old: JsonElement) {
        val o = old as? JsonObject
        val first = o == null
        // Places watched here while offline (or before the app was closed) are kept aside before anything is taken in.
        val carry = if (first) unsent() else emptyMap()
        val s = node("s").orEmpty(); val os = (o?.get("s") as? JsonObject).orEmpty()
        val keys = s.keys.filter { first || s[it] != os[it] }.sortedByDescending { it == "app|profiles" }
        for (k in keys) look(uid, SmallSync.pathOf(k), num(s[k]) ?: 0L)
        if (carry.isNotEmpty()) resend(carry)
        val pos = node("pos").orEmpty(); val op = (o?.get("pos") as? JsonObject).orEmpty()
        for ((pid, el) in pos) {
            val was = (op[pid] as? JsonObject).orEmpty()
            val lines = (el as? JsonObject).orEmpty().filter { (k, v) -> (first || v != was[k]) && (first || SmallSync.by(v) != me) }.values.mapNotNull { SmallSync.parse(it) }
            if (lines.isNotEmpty()) places(pid, lines)
        }
        // A line that went away and isn't in the newest full lists either: the title was removed on another device.
        for ((pid, el) in op) {
            val keys = lists[pid] ?: continue; val there = (pos[pid] as? JsonObject).orEmpty()
            val gone = (el as? JsonObject).orEmpty().filterKeys { it !in there }.values.mapNotNull { SmallSync.parse(it) }.filter { it.key !in keys.first && it.key !in keys.second }
            if (gone.isEmpty()) continue
            synchronized(out) { gone.forEach { g -> val id = "$pid\n${g.key}"; if ((mine[id]?.second?.updated ?: 0L) <= g.updated) mine.remove(id) } }
            withContext(Dispatchers.Main) { runCatching { Cloud.host?.cloudGone(pid, gone.associate { it.key to it.updated }) } }
        }
        val live = node("live"); if (live != o?.get("live")) Cloud.liveAll(live)
    }

    /** The titles in the full lists as last read from (or sent to) the cloud: profile -> (prog, eprog). */
    private val lists = java.util.concurrent.ConcurrentHashMap<String, Pair<Set<String>, Set<String>>>()
    private fun noteList(pid: String, field: String, v: String?) {
        val now = lists[pid] ?: (emptySet<String>() to emptySet())
        val e = runCatching { Api.json.parseToJsonElement(v.orEmpty().ifBlank { "null" }) }.getOrNull()
        lists[pid] = if (field == "prog") (e as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { ((it as? JsonObject)?.get("key") as? JsonPrimitive)?.content }.toSet() to now.second
            else now.first to (e as? JsonObject)?.keys.orEmpty().toSet()
    }

    private suspend fun places(pid: String, lines: List<Progress>) { withContext(Dispatchers.Main) { runCatching { Cloud.host?.cloudPlaces(pid, lines) } } }
    private fun listAt(pid: String) = Cloud.localAt("p/$pid/prog")
    /**
     * Every line of a profile again (its lists were just replaced by the cloud's, or the profile was just opened). Whoever
     * writes the full lists takes the lines away that are in them (or were removed), so a line that is still there counts,
     * whatever its time: it was written while the other device didn't know about it.
     */
    suspend fun overlay(pid: String) {
        val own = synchronized(out) { mine.values.filter { it.first == pid }.map { it.second } }
        val l = node("pos", pid).orEmpty().values.mapNotNull { SmallSync.parse(it) } + own
        if (l.isNotEmpty()) places(pid, l)
    }

    private suspend fun known(path: String): Boolean {
        val p = path.split("/")
        if (p[0] == "app") return p.size == 2
        return p.size == 3 && p[0] == "p" && (!p[2].startsWith("dev_") || p[2] == Cloud.DEVICE_FIELD) && withContext(Dispatchers.Main) { p[1] in Cloud.host?.cloudProfileIds().orEmpty() }
    }

    /** The cloud's copy of a field is from [at]: newer than ours = read it; older = send ours. */
    private suspend fun look(uid: String, path: String, at: Long) {
        if (!known(path)) return
        val mine = Cloud.localAt(path)
        if (at > mine) take(uid, path) else if (mine > at) Cloud.dirty(path)
    }

    private suspend fun take(uid: String, path: String) {
        val t = Cloud.token() ?: return
        val o = DbLive.readOnce("users/$uid/$path", t) as? JsonObject ?: return
        val at = num(o["at"]) ?: return
        if (at <= Cloud.localAt(path)) return
        val p = path.split("/")
        val v = (o["v"] as? JsonPrimitive)?.let { if (it.isString) it.content else null }
        val pid = p.getOrNull(1).takeIf { p[0] == "p" }
        val before = if (path == "app/profiles") withContext(Dispatchers.Main) { Cloud.host?.cloudProfileIds().orEmpty() } else emptyList()
        Cloud.apply(p[0], pid, p.last(), v, at, path)
        setSeen(path, at)
        ActLog.add("SYNC", "got ${p.last().substringBefore('_')} (${(v?.length ?: 0) / 1000} KB)")
        if (pid != null && (p[2] == "prog" || p[2] == "eprog")) { noteList(pid, p[2], v); overlay(pid) }
        if (path == "app/profiles") {   // a profile that is new here: its own fields too
            val new = withContext(Dispatchers.Main) { Cloud.host?.cloudProfileIds().orEmpty() } - before.toSet()
            node("s").orEmpty().forEach { (k, a) -> if (new.any { k.startsWith("p|$it|") }) look(uid, SmallSync.pathOf(k), num(a) ?: 0L) }
            new.forEach { overlay(it) }
        }
    }

    // ───────────── devices with an older version ─────────────

    @Volatile private var legacyAt = 0L
    /** Older versions don't write x/s: the "at" of the fields themselves is read (a number each). */
    private suspend fun older(uid: String, all: Boolean, pid: String? = null) {
        val now = System.currentTimeMillis()
        val every = all && now - legacyAt > 10 * 60_000L
        val list = if (every) Cloud.fields() else listOfNotNull(pid ?: Cloud.host?.cloudCurrent()).flatMap { p -> listOf("prog", "eprog", "list", "done").map { "p/$p/$it" } }
        if (every) legacyAt = now
        val t = Cloud.token() ?: return
        for (part in list.chunked(8)) {
            val ats = coroutineScope { part.map { p -> async { p to DbLive.readOnce("users/$uid/$p/at", t) } }.awaitAll() }
            work.withLock {
                for ((p, a) in ats) {
                    if (a == null) continue                       // couldn't ask: nothing is concluded
                    val at = num(a) ?: 0L
                    if (at == 0L) { if (Cloud.localAt(p) > 0L || Cloud.hasLocal(p)) Cloud.dirty(p) } else if (at != stamp(p)) look(uid, p, maxOf(at, stamp(p)))
                }
            }
        }
    }
    /** A title opened or closed. */
    fun titleMoved(pid: String?) { val uid = Cloud.user.value?.uid ?: return; if (Cloud.canSync && !Cloud.waitingForCloud) scope.launch { runCatching { older(uid, false, pid) } } }

    // ───────────── your place, while you watch ─────────────

    private val out = LinkedHashMap<String, Pair<String, Progress>>()   // pid + key -> newest place not sent yet
    private val full = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()   // -> the link and time of its last whole line
    private val mine = HashMap<String, Pair<String, Progress>>()   // -> its newest place that isn't in the cloud's full lists yet
    private var sender: Job? = null

    /** A time for a new place of a title: always later than what it replaces, also when another device's clock is ahead. */
    fun at(pid: String?, floor: Long): Long = maxOf(System.currentTimeMillis(), floor + 1, if (pid == null) 0L else listAt(pid) + 1)

    fun place(pid: String, p: Progress) {
        if (Cloud.user.value == null || p.key.isBlank()) return
        if (!prefs.getBoolean("sm|open|$pid", false)) prefs.edit().putBoolean("sm|open|$pid", true).apply()
        if (!Cloud.canSync || Cloud.waitingForCloud) return
        synchronized(out) { out["$pid\n${p.key}"] = pid to p; mine["$pid\n${p.key}"] = pid to p; if (sender?.isActive != true) sender = scope.launch { send() } }
    }

    private suspend fun send() {
        var wait = 1_000L
        while (true) {
            val batch = synchronized(out) { val b = out.toMap(); out.clear(); if (b.isEmpty()) sender = null; b }
            if (batch.isEmpty()) return
            val ok = Cloud.canSync && runCatching { patch(buildJsonObject { batch.values.forEach { (pid, p) -> line(pid, p) } }) }.getOrDefault(false)
            if (ok) {
                wait = 1_000L
                val newest = batch.values.maxOf { it.second.updated }
                if (newest > prefs.getLong("sm|sent", 0L)) prefs.edit().putLong("sm|sent", newest).apply()
            } else synchronized(out) { batch.forEach { (k, v) -> if (k !in out) out[k] = v }; batch.values.forEach { (pid, p) -> full.remove("$pid\n${p.key}") } }
            delay(if (ok) 700L else wait)
            if (!ok) wait = (wait * 2).coerceAtMost(30_000L)
        }
    }

    /** A whole line the first time (and every 2 minutes, or with a new link); in between only the place and the time. */
    private fun JsonObjectBuilder.line(pid: String, p: Progress) {
        val e = SmallSync.enc(p.key); val at = "x/pos/$pid/$e"; val id = "$pid\n${p.key}"
        val now = System.currentTimeMillis(); val last = full[id]
        val there = node("pos", pid)?.get(e) as? JsonObject
        if (last == null || last.first != p.url || now - last.second > 120_000L || there == null || there["k"] == null || SmallSync.by(there) != me) {
            put(at, SmallSync.line(p, me)); full[id] = p.url to now
        } else { put("$at/p", p.positionMs); put("$at/d", p.durationMs); put("$at/at", p.updated) }
    }

    private suspend fun unsent(): Map<String, List<Progress>> {
        val since = prefs.getLong("sm|sent", 0L)
        return withContext(Dispatchers.Main) {
            Cloud.host?.cloudProfileIds().orEmpty().filter { prefs.getBoolean("sm|open|$it", false) }
                .associateWith { pid -> Cloud.host?.cloudPlacesSince(pid, since).orEmpty().sortedByDescending { it.updated }.take(20) }
        }
    }
    /** Each of them still counts, unless the same title was watched later somewhere else. */
    private suspend fun resend(carry: Map<String, List<Progress>>) {
        for ((pid, l) in carry) {
            val now = withContext(Dispatchers.Main) { Cloud.host?.cloudPlacesAll(pid).orEmpty() }.associate { it.key to it.updated }
            val mine = l.sortedBy { it.updated }.filter { it.updated >= (now[it.key] ?: 0L) }.map { it.copy(updated = at(pid, it.updated)) }
            if (mine.isNotEmpty()) { places(pid, mine); mine.forEach { place(pid, it) } }
            Cloud.markProfile(pid, "prog"); Cloud.markProfile(pid, "eprog")
        }
    }

    /** The player closed: the full lists are written once (for a new device, and for older versions). */
    fun titleClosed(pid: String?) {
        if (pid == null || !prefs.getBoolean("sm|open|$pid", false)) return
        scope.launch { delay(1_200); Cloud.markProfile(pid, "prog"); Cloud.markProfile(pid, "eprog") }
    }

    // ───────────── sending fields ─────────────

    /** Before the full lists go up: when another device wrote them since we last had them, both are put together first. */
    suspend fun mergeBeforePush(paths: List<String>) {
        val uid = Cloud.user.value?.uid ?: return
        for (path in paths) {
            val p = path.split("/"); if (p.size != 3 || (p[2] != "prog" && p[2] != "eprog")) continue
            val t = Cloud.token() ?: return
            val at = maxOf(stamp(path), num(DbLive.readOnce("users/$uid/$path/at", t)) ?: 0L)
            if (at <= seen(path) || seen(path) == 0L) continue
            val v = ((DbLive.readOnce("users/$uid/$path", t) as? JsonObject)?.get("v") as? JsonPrimitive)?.content ?: continue
            withContext(Dispatchers.Main) { runCatching { Cloud.host?.cloudMerge(p[1], p[2], v) } }
            if (at >= Cloud.localAt(path)) Cloud.setLocalAt(path, at + 1)
            ActLog.add("SYNC", "put together with another device's ${p[2]}")
        }
    }

    /** Next to the fields themselves: their times, and the lines that are in the full lists now are taken away. */
    fun JsonObjectBuilder.extras(ats: Map<String, Long>, applied: Map<String, List<Progress>>, current: String?) {
        ats.forEach { (p, at) -> put("x/s/${SmallSync.stampKey(p)}", at) }
        ats.keys.map { it.split("/") }.filter { it.size == 3 && it[0] == "p" }.groupBy({ it[1] }, { it[2] }).forEach { (pid, f) ->
            if ("prog" !in f || "eprog" !in f) return@forEach
            val have = applied[pid].orEmpty().associate { it.key to it.updated }
            synchronized(out) { val t = ats["p/$pid/prog"]!!; mine.entries.removeAll { it.value.first == pid && it.value.second.updated <= t }; if (pid == current) out.entries.removeAll { it.value.first == pid && it.value.second.key !in have } }
            node("pos", pid).orEmpty().forEach { (e, v) -> SmallSync.parse(v)?.let { l -> if ((have[l.key] ?: if (pid == current) ats["p/$pid/prog"]!! else 0L) >= l.updated) put("x/pos/$pid/$e", JsonNull) } }
        }
    }
    fun pushed(ats: Map<String, Long>, applied: Map<String, List<Progress>>) {
        applied.forEach { (pid, l) -> val k = l.map { it.key }.toSet(); lists[pid] = k to k }
        val e = prefs.edit()
        ats.forEach { (p, at) -> e.putLong("sm|b|$p", at) }
        ats.keys.map { it.split("/") }.filter { it.size == 3 && it[2] == "eprog" }.forEach { e.remove("sm|open|${it[1]}") }
        e.apply()
    }

    suspend fun patch(body: JsonObject): Boolean {
        if (body.isEmpty()) return true
        val u = Cloud.user.value ?: return false
        val t = Cloud.token() ?: return false
        return withContext(Dispatchers.IO) { Cloud.patch(u.uid, t, body) }
    }
}
