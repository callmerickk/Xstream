package com.example.streamnest

import android.content.Context
import android.util.Base64
import com.example.streamnest.xc.XcChatKeys
import com.example.streamnest.xc.XcTinkPrims
import com.example.streamnest.xconnect.XcVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.security.MessageDigest

/*
 * 0.9.55: end-to-end encryption of the friends' chats. The cloud only ever gets sealed bytes; the keys stay on the phones
 * (XcVault: files sealed by the phone's Keystore). There is no master key and no way round for the owner.
 *
 * In the cloud, next to the chat's photos (imgs/<chat>/…, so the same database rules apply):
 *   ek_<uid>    "phone:publicKey,phone:publicKey"   that person's phones
 *   ck          "epoch"                              the newest chat key's name
 *   ck_<epoch>  {"at":…, "k":{"uid.phone":"uid.phone of who wrapped it|wrap"}}
 *   b_<ref>     a long message's sealed text
 * A chat becomes encrypted when everyone in it has the new app, and never goes back. A key is replaced every 3 days and when
 * a phone leaves; old ones are deleted after 12 days (messages live 7 at most). A person's new phone gets no key until
 * the others allow it, because a new phone that nobody expected is what an intruder would look like.
 */
object XcE2e {
    private val P = XcTinkPrims.INSTANCE
    const val MARK = "🔒 Update Xstream to read this message\n"
    private const val EPOCH_MS = 3 * 86_400_000L
    private const val KEEP_MS = 12 * 86_400_000L
    private const val FRESH_MS = 5 * 60_000L
    val changed = MutableStateFlow(0)
    @Volatile private var app: Context? = null
    private val lock = Mutex()
    private val mem = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()                      // chat|epoch -> key
    private val ready = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()           // chat -> newest epoch, checked when
    private val waits = java.util.concurrent.ConcurrentHashMap<String, String>()   // chat -> who still needs the new app
    private val missed = java.util.concurrent.ConcurrentHashMap<String, Long>()                        // chat|epoch asked for and not there, when
    private val bodies = android.util.LruCache<String, String>(200)     // long messages by their ref
    private val refs = java.util.Collections.synchronizedMap(HashMap<String, String>())   // message id -> ref

    fun init(ctx: Context) { if (app == null) app = ctx.applicationContext }
    private fun sp() = app?.getSharedPreferences("xcE2e_${h(Social.me).take(12)}", Context.MODE_PRIVATE)
    private fun h(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
    private var vaultOf: Pair<String, XcVault>? = null
    private fun vault(): XcVault? { val c = app ?: return null; val me = Social.me; if (me.isBlank()) return null
        return vaultOf?.takeIf { it.first == me }?.second ?: XcVault(File(c.filesDir, "xc-e2e"), h(me)).also { vaultOf = me to it; mem.clear(); ready.clear() } }
    /** Something this phone keeps for itself, locked with this phone's own key (the chat list as you last saw it). */
    internal fun keepLocal(name: String, b: ByteArray) { runCatching { vault()?.write(name, b) } }
    internal fun readLocal(name: String): ByteArray? = runCatching { vault()?.read(name) }.getOrNull()
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun un(s: String): ByteArray? = runCatching { Base64.decode(s, Base64.NO_WRAP) }.getOrNull()

    // ───────── what the screens ask ─────────
    fun on(chat: String) = sp()?.getBoolean("on_$chat", false) == true
    private fun onAt(chat: String) = sp()?.getLong("onAt_$chat", Long.MAX_VALUE) ?: Long.MAX_VALUE
    /** Who still needs the new app ("" = nobody, or not known yet). */
    fun waiting(chat: String) = waits[chat].orEmpty()
    /** Someone whose keys changed since you last looked ("" = nobody). */
    fun news(chat: String) = sp()?.getString("new_$chat", "").orEmpty()
    fun checked(chat: String) = safety(chat).let { it.isNotEmpty() && sp()?.getString("ver_$chat", "") == it }
    fun setChecked(chat: String) { sp()?.edit()?.putString("ver_$chat", safety(chat))?.apply(); allow(chat) }
    /** The 60 digits both of you compare. */
    fun safety(chat: String): String {
        if (!on(chat)) return ""
        val c = Social.chats.value.firstOrNull { it.id == chat } ?: return ""
        val l = people(c).flatMap { u -> (known(u) + parse(sp()?.getString("pend_$u", "").orEmpty())).map { (d, p) -> "$u.$d.$p" } }
        return runCatching { XcChatKeys.safety(chat, l) }.getOrDefault("")
    }

    // ───────── phones ─────────
    /** A one-to-one chat's id holds its two people, so the server can't add a third. */
    private fun people(c: ChatInfo): Set<String> = if (c.group) sp()?.getStringSet("m_${c.id}", null)?.let { m -> c.members.keys.filter { it in m }.toSet() } ?: c.members.keys else c.members.keys.filter { c.id == "dm_" + listOf(Social.me, it).sorted().joinToString("_") || it == Social.me }.toSet()
    private fun known(uid: String): Map<String, String> = parse(sp()?.getString("d_$uid", "").orEmpty())
    private fun parse(s: String): Map<String, String> = s.split(',').mapNotNull { e -> val d = e.substringBefore(':'); val k = e.substringAfter(':', ""); if (d.length == 8 && un(k)?.size == 32) d to k else null }.takeLast(6).toMap()
    private fun text(e: JsonElement?) = (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

    private var mineKey: Triple<String, ByteArray, String>? = null
    /** This phone's name and key pair for the signed-in account. */
    private fun device(): Pair<String, ByteArray>? {
        val me = Social.me; mineKey?.takeIf { it.first == me }?.let { return it.third to it.second }
        val v = vault() ?: return null
        val b = runCatching { v.read("device") }.getOrNull() ?: (name().toByteArray() + P.x25519Private()).also { v.write("device", it) }
        val d = String(b, 0, 8); val k = b.copyOfRange(8, 40); mineKey = Triple(me, k, d); return d to k
    }
    private fun name(): String { val a = "abcdefghijkmnpqrstuvwxyz23456789"; return P.random(8).joinToString("") { a[(it.toInt() and 0xFF) % a.length].toString() } }

    /** A person's phones as the cloud lists them, checked against what this phone knew. null = couldn't ask. */
    private suspend fun phones(c: ChatInfo, uid: String): Map<String, String>? {
        val e = Social.get("imgs/${c.id}/ek_$uid", quiet = true) ?: return null
        val now = parse(text(e).orEmpty()); val old = known(uid)
        // The same phone with another key can't happen: it is left out, and told.
        val bad = now.filter { (d, k) -> old[d] != null && old[d] != k }
        val good = now - bad.keys; val fresh = good.keys - old.keys
        if (good.isEmpty()) return if (bad.isEmpty()) emptyMap() else old
        if (old.isEmpty()) { sp()?.edit()?.putString("d_$uid", list(good))?.apply(); return good }
        // A phone that wasn't there before gets no key, and what it writes isn't opened, until you allow it: a dishonest cloud
        // could have made it up.
        if (fresh.isNotEmpty() || bad.isNotEmpty()) {
            val was = sp()?.getString("pend_$uid", "").orEmpty(); val p = list(good - old.keys)
            if (p != was || bad.isNotEmpty() && sp()?.getString("new_${c.id}", "").isNullOrEmpty()) {
                val who = if (uid == Social.me) "You" else c.members[uid]?.ifBlank { null } ?: "Friend"
                sp()?.edit()?.putString("pend_$uid", p)?.apply { Social.chats.value.filter { uid in it.members }.forEach { putString("new_${it.id}", who) } }?.apply(); changed.value++
                ActLog.add("XC", "keys: ${fresh.size} new phone(s) of a member wait to be allowed${if (bad.isNotEmpty()) ", a changed key was refused" else ""}")
            }
        }
        return (good - fresh).ifEmpty { old }
    }
    private fun list(m: Map<String, String>) = m.entries.joinToString(",") { "${it.key}:${it.value}" }
    /** You allowed what is new in this chat: phones and, in a group, people. */
    fun allow(chat: String) {
        val c = Social.chats.value.firstOrNull { it.id == chat } ?: return; val s = sp() ?: return; val e = s.edit()
        if (c.group && s.contains("m_$chat")) e.putStringSet("m_$chat", c.members.keys.toSet())
        for (u in if (c.group) c.members.keys else people(c)) { val p = s.getString("pend_$u", "").orEmpty(); if (p.isEmpty()) continue
            e.putString("d_$u", list(known(u) + parse(p))).remove("pend_$u")
            Social.chats.value.filter { u in it.members }.forEach { e.remove("new_${it.id}") } }
        e.remove("new_$chat").apply(); ready.clear(); missed.clear(); changed.value++
    }

    // ───────── chat keys ─────────
    private fun blob(chat: String, epoch: String) = "k-" + h("$chat|$epoch")
    private fun have(chat: String, epoch: String): ByteArray? = mem["$chat|$epoch"] ?: runCatching { vault()?.read(blob(chat, epoch)) }.getOrNull()?.also { mem["$chat|$epoch"] = it }
    private suspend fun keep(chat: String, epoch: String, key: ByteArray, at: Long) {
        mem["$chat|$epoch"] = key; vault()?.write(blob(chat, epoch), key)
        val l = sp()?.getString("ep_$chat", "").orEmpty().split(',').filter { it.contains(':') && !it.startsWith("$epoch:") } + "$epoch:$at"
        val (old, live) = l.partition { (it.substringAfter(':').toLongOrNull() ?: 0L) < System.currentTimeMillis() - KEEP_MS }
        old.forEach { val e = it.substringBefore(':'); mem.remove("$chat|$e"); vault()?.delete(blob(chat, e)); Social.send("DELETE", "imgs/$chat/ck_$e", quiet = true) }
        sp()?.edit()?.putString("ep_$chat", live.joinToString(","))?.apply()
    }
    private fun node(e: JsonElement?): JsonObject? = text(e)?.let { runCatching { Api.json.parseToJsonElement(it).jsonObject }.getOrNull() }
    private fun wraps(n: JsonObject?) = (n?.get("k") as? JsonObject)?.mapNotNull { (k, v) -> text(v)?.let { k to it } }?.toMap().orEmpty()

    private suspend fun openWrap(c: ChatInfo, epoch: String, n: JsonObject?): ByteArray? {
        val (d, priv) = device() ?: return null; val id = "${Social.me}.$d"
        val w = wraps(n)[id] ?: return null
        val by = w.substringBefore('|'); val uid = by.substringBeforeLast('.'); val dev = by.substringAfterLast('.')
        if (uid !in people(c)) return null
        val pub = known(uid)[dev] ?: phones(c, uid)?.get(dev) ?: return null
        return runCatching { XcChatKeys.unwrap(P, un(w.substringAfter('|')), priv, un(pub), c.id, epoch, by, id) }.onFailure { ActLog.add("XC", "keys: a wrap couldn't be opened (${it.javaClass.simpleName})") }.getOrNull()
    }

    /** The key to write with, after making sure every phone of the chat has it. null = this chat isn't encrypted (yet), or the key can't be had now. */
    suspend fun key(c: ChatInfo, quick: Boolean = false): Pair<String, ByteArray>? = withContext(Dispatchers.IO) { lock.withLock { runCatching { keyIn(c, quick) }.onFailure { ActLog.add("XC", "keys: ${it.javaClass.simpleName} ${it.message}") }.getOrNull() } }

    private suspend fun keyIn(c: ChatInfo, quick: Boolean): Pair<String, ByteArray>? {
        val s = sp() ?: return null; val me = Social.me; val (dev, priv) = device() ?: return null; val now = System.currentTimeMillis()
        ready[c.id]?.let { (e, at) -> if (quick || now - at < FRESH_MS) have(c.id, e)?.let { return e to it } }
        fun last() = if (on(c.id)) s.getString("cur_${c.id}", null)?.let { e -> have(c.id, e)?.let { e to it } } else null
        if (quick) return last()
        val myId = "$me.$dev"; val myPub = b64(P.x25519Public(priv))
        val mine = Social.get("imgs/${c.id}/ek_$me", quiet = true) ?: return last()
        val listed = parse(text(mine).orEmpty())
        if (listed[dev] != myPub) { if (Social.send("PUT", "imgs/${c.id}/ek_$me", JsonPrimitive((listed + (dev to myPub)).entries.toList().takeLast(6).joinToString(",") { "${it.key}:${it.value}" }), quiet = true) == null) { ActLog.add("XC", "keys: this phone's key wasn't accepted by the cloud"); return last() } }
        val all = LinkedHashMap<String, String>(); val lacking = ArrayList<String>()
        for (u in people(c)) { val l = phones(c, u) ?: return last(); if (l.isEmpty()) lacking += c.members[u]?.ifBlank { null } ?: "Friend"; l.forEach { (d, k) -> all["$u.$d"] = k } }
        all[myId] = myPub
        val w = lacking.joinToString(", "); if (waits.put(c.id, w).orEmpty() != w) changed.value++
        if (lacking.isNotEmpty() || people(c).size < 2) return last()
        // Someone who wasn't in this group before (the member list is the cloud's word): said to everyone.
        if (c.group) { val was = s.getStringSet("m_${c.id}", null); val add = c.members.keys - was.orEmpty() - me
            if (was != null && add.isNotEmpty()) { s.edit().putString("new_${c.id}", "+" + add.joinToString(", ") { c.members[it]?.ifBlank { null } ?: "Someone" }).apply(); changed.value++ }
            if (was == null) s.edit().putStringSet("m_${c.id}", c.members.keys.toSet()).apply() }

        val ptr = Social.get("imgs/${c.id}/ck", quiet = true) ?: return last()
        var epoch = text(ptr)?.takeIf { it.matches(Regex("[a-z0-9]{8}")) }
        var n = epoch?.let { node(Social.get("imgs/${c.id}/ck_$it", quiet = true) ?: return last()) }
        var key = epoch?.let { have(c.id, it) ?: openWrap(c, it, n)?.also { k -> keep(c.id, it, k, (n?.get("at") as? JsonPrimitive)?.longOrNull ?: now) } }
        val at = (n?.get("at") as? JsonPrimitive)?.longOrNull ?: 0L
        fun wrapFor(e: String, k: ByteArray, to: String) = "$myId|" + b64(XcChatKeys.wrap(P, k, priv, un(all[to]!!), c.id, e, myId, to))
        val gone = wraps(n).keys - all.keys
        if (key == null || gone.isNotEmpty() || now - at > EPOCH_MS || at > now + 86_400_000L) {
            val e = name(); val k = P.random(32)
            val body = buildJsonObject { put("at", now); put("k", buildJsonObject { all.keys.forEach { put(it, wrapFor(e, k, it)) } }) }.toString()
            if (Social.send("PUT", "imgs/${c.id}/ck_$e", JsonPrimitive(body), quiet = true) == null) { ActLog.add("XC", "keys: the chat key wasn't accepted by the cloud"); return last() }
            if (Social.send("PUT", "imgs/${c.id}/ck", JsonPrimitive(e), quiet = true) == null) return last()
            keep(c.id, e, k, now); epoch = e; key = k
        } else (all.keys - wraps(n).keys).takeIf { it.isNotEmpty() }?.let { more ->
            // A new phone of someone: it gets the key too.
            val body = JsonObject(n!! + ("k" to JsonObject((n!!["k"] as JsonObject) + more.associateWith { JsonPrimitive(wrapFor(epoch!!, key!!, it)) }))).toString()
            Social.send("PUT", "imgs/${c.id}/ck_$epoch", JsonPrimitive(body), quiet = true)
        }
        s.edit().putString("cur_${c.id}", epoch).apply { if (!on(c.id)) { putBoolean("on_${c.id}", true); putLong("onAt_${c.id}", now); ActLog.add("XC", "a chat is end-to-end encrypted now") } }.apply()
        ready[c.id] = epoch!! to now; changed.value++
        return epoch!! to key!!
    }

    private suspend fun keyFor(c: ChatInfo, epoch: String): ByteArray? {
        have(c.id, epoch)?.let { return it }
        if (!epoch.matches(Regex("[a-z0-9]{8}"))) return null
        val id = "${c.id}|$epoch"; val now = System.currentTimeMillis()
        if (now - (missed[id] ?: 0L) < 15_000) return null
        return withContext(Dispatchers.IO) { lock.withLock {
            have(c.id, epoch) ?: run {
                val n = node(Social.get("imgs/${c.id}/ck_$epoch", quiet = true))
                openWrap(c, epoch, n)?.also { k -> keep(c.id, epoch, k, (n?.get("at") as? JsonPrimitive)?.longOrNull ?: now); missed.remove(id) } ?: run { missed[id] = now; null }
            }
        } }
    }

    // ───────── sealing and opening ─────────
    /** What goes to the cloud for [text]; null = this chat is encrypted but the key can't be had now, so nothing may be sent. */
    suspend fun sealText(c: ChatInfo, text: String): String? {
        val (e, k) = key(c) ?: return if (on(c.id)) null else text
        val b = b64(XcChatKeys.seal(P, k, c.id, e, Social.me, "text", text.toByteArray()))
        if (b.length <= 840) return MARK + b
        val ref = name() + name()
        if (Social.send("PUT", "imgs/${c.id}/b_$ref", JsonPrimitive(b)) == null) return null
        bodies.put("${c.id}/$ref", b); return "$MARK#$ref"
    }
    private const val NOKEY = "🔒 This phone doesn't have the key for this message"
    /** Its key may still come: worth looking again. */
    fun waits(t: String) = t == NOKEY
    /** Ask the cloud again now, not only after the usual pause. */
    fun again(chat: String) { missed.keys.filter { it.startsWith("$chat|") }.forEach { missed.remove(it) } }
    fun sealed(t: String) = t.startsWith(MARK)
    fun note(id: String, raw: String) { if (raw.startsWith("$MARK#")) refs[id] = raw.removePrefix("$MARK#").filter { it.isLetterOrDigit() }.take(16) }
    fun refOf(id: String): String? = refs[id]
    /** A deleted message takes its long text with it. */
    suspend fun drop(chat: String, id: String, raw: String? = null) { raw?.let { note(id, it) }; refs.remove(id)?.let { Social.send("DELETE", "imgs/$chat/b_$it", quiet = true) } }

    suspend fun openText(c: ChatInfo, id: String, from: String, at: Long, system: Boolean, raw: String): String {
        if (!sealed(raw)) return if (!system && raw.isNotEmpty() && from != Social.me && at > onAt(c.id) + 120_000L) "🔓 Not encrypted: $raw" else raw
        note(id, raw); val v = raw.removePrefix(MARK)
        val b = if (v.startsWith("#")) { val r = v.drop(1).filter { it.isLetterOrDigit() }.take(16); bodies.get("${c.id}/$r") ?: text(Social.get("imgs/${c.id}/b_$r", quiet = true))?.also { bodies.put("${c.id}/$r", it) } } else v
        val s = b?.let { un(it) } ?: return "🔒 Couldn't load this message"
        val e = XcChatKeys.epochOf(s) ?: return "🔒 This message is damaged"
        val k = keyFor(c, e) ?: return NOKEY
        return runCatching { String(XcChatKeys.open(k, c.id, from, "text", s)) }.getOrDefault("🔒 This message was changed on the way")
    }

    /** Photos, voice notes and small values. null = encrypted chat without a key now. */
    suspend fun sealBytes(c: ChatInfo, what: String, b: ByteArray): ByteArray? { val (e, k) = key(c) ?: return if (on(c.id)) null else b; return XcChatKeys.seal(P, k, c.id, e, Social.me, what, b) }
    suspend fun openBytes(c: ChatInfo, from: String, what: String, b: ByteArray): ByteArray? {
        val e = XcChatKeys.epochOf(b) ?: return b
        val k = keyFor(c, e) ?: return null
        return runCatching { XcChatKeys.open(k, c.id, from, what, b) }.getOrNull()
    }
    suspend fun sealValue(c: ChatInfo, what: String, s: String): String? { val b = s.toByteArray(); val r = sealBytes(c, what, b) ?: return null; return if (r === b) s else "e:" + b64(r) }
    suspend fun openValue(c: ChatInfo, from: String, what: String, s: String): String? = if (!s.startsWith("e:")) s else un(s.drop(2))?.takeIf { XcChatKeys.epochOf(it) != null }?.let { openBytes(c, from, what, it) }?.let { String(it) }

    /** A call's set-up (it holds the fingerprints of both phones' call keys), sealed with the chat's key when there is one. */
    suspend fun sealCall(peer: String, sdp: String): String {
        val c = Social.chats.value.firstOrNull { it.id == XcFaces.dmOf(peer) } ?: return sdp
        val (e, k) = key(c, quick = true) ?: return sdp
        return "e:" + b64(XcChatKeys.seal(P, k, c.id, e, Social.me, "call", sdp.toByteArray()))
    }
    /** The set-up, and whether it was sealed. null = sealed but not by that friend. */
    suspend fun openCall(peer: String, sdp: String): Pair<String, Boolean>? {
        if (!sdp.startsWith("e:")) return sdp to false
        val c = Social.chats.value.firstOrNull { it.id == XcFaces.dmOf(peer) } ?: Social.chat(XcFaces.dmOf(peer)) ?: return null
        return openValue(c, peer, "call", sdp)?.let { it to true }
    }
}
