package com.example.streamnest

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Someone in your circle: a room friend, or a person who chose to be visible to you. */
data class Person(val uid: String, val name: String)

/** A message in your social inbox (friend requests, introductions, plans, pings). */
@Serializable data class SocialMsg(
    val t: String = "", val from: String = "", val fromName: String = "",
    /** introductions: the person this is about (and who introduced you) */
    val about: String = "", val aboutName: String = "",
    val item: String = "", val plan: String = "", val title: String = "", val at: Long = 0, val code: String = "",
    val sent: Long = 0,
)

/** A plan to watch a shared title at [at] with [with] (uid → name). [room]: the room code once someone started it. */
data class WatchPlan(val id: String, val at: Long, val with: Map<String, String>, val by: String, val byName: String, val room: String?)

/** A title shared with some of your friends (only its members can see it), with its watch plans. */
data class SharedItem(val id: String, val meta: Meta, val by: String, val members: Map<String, String>, val plans: List<WatchPlan>)

/** A chat: one-to-one (photos allowed, keep time 1–7 days) or a group (text only, cleared after 24 hours). */
@Serializable data class ChatInfo(val id: String, val members: Map<String, String>, val group: Boolean, val name: String, val ttlH: Int, val by: String)

@Serializable data class SocialLine(val id: String, val from: String, val name: String, val text: String, val img: Boolean, val at: Long, val seen: Boolean, val system: Boolean = false,
    /** 0.9.33 (batch 2 B2): reactions, uid -> emoji (msgs/<chat>/<id>/r). Older apps don't read or write them. */
    val reacts: Map<String, String> = emptyMap(),
    /** 0.9.49: changed after it was sent (msgs/<chat>/<id>/ed). */
    val edited: Boolean = false,
    /** 0.9.83 (C7): when it was changed (msgs/<chat>/<id>/eda); 0 = not known (an older app changed it). */
    val editedAt: Long = 0L,
    /** 0.9.83 (C9): pinned on top of the chat, when (msgs/<chat>/<id>/pin); 0 = not pinned. */
    val pinnedAt: Long = 0L)

/**
 * Watch together's circle of people, kept in the cloud (Firebase, under social/…).
 *
 *  • Room friends: you and the person you invited (or who invited you) — saved, can be rung, planned with, chatted with.
 *    Also anyone whose friend request you accepted.
 *  • Introductions: a friend can introduce you to one of their friends. Each of you is asked separately; when you
 *    accept, that person can see you (in a live room). You can take it back at any time.
 *  • In a live room you see your friends and the people who chose to be visible to you; the rest show as "+N" on the
 *    friend who brought them. Voice, video and chat only work between people who approved each other.
 *
 * Every user only writes their own lists; anything for someone else goes to their inbox (social/inbox/{uid}).
 */
object Social {
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val JSONT = "application/json; charset=utf-8".toMediaType()

    val friends = MutableStateFlow<List<Person>>(emptyList())
    /** People you allowed to see you (and can take back). */
    val seeMe = MutableStateFlow<List<Person>>(emptyList())
    /** People who allowed you to see them. */
    val iCanSee = MutableStateFlow<List<Person>>(emptyList())
    /** Friend requests and introductions waiting for your answer. */
    val pending = MutableStateFlow<List<Pair<String, SocialMsg>>>(emptyList())
    val items = MutableStateFlow<List<SharedItem>>(emptyList())
    val chats = MutableStateFlow<List<ChatInfo>>(emptyList())
    /** The cloud has said which chats there are (an empty list before that means nothing). */
    @Volatile var asked = false
    val error = MutableStateFlow<String?>(null)
    /** A plan whose room this phone should start when its video plays (item id, plan id). */
    @Volatile var hostPlan: Pair<String, String>? = null

    val me: String get() = Cloud.user.value?.uid ?: ""
    val myName: String get() = Together.myName.ifBlank { Cloud.user.value?.email?.substringBefore('@') ?: "A friend" }

    // ───────────── cloud ─────────────

    private fun url(path: String, t: String) = "${CloudConfig.DB_URL}/social/$path.json?auth=$t"

    /** The cloud's last answer (for the log). */
    @Volatile var lastCode = 0
    /** [quiet]: a refusal isn't shown to the user (extras like typing and pictures). */
    suspend fun get(path: String, quiet: Boolean = false, q: String = ""): JsonElement? = withContext(Dispatchers.IO) {
        val t = Cloud.token() ?: return@withContext null
        runCatching {
            Api.http.newCall(Request.Builder().url(url(path, t) + q).build()).execute().use { r ->
                lastCode = r.code
                if (r.code == 401 || r.code == 403) { if (!quiet) error.value = "Watch together needs the new Firebase rules (social)."; null }
                else if (!r.isSuccessful) null else r.body?.string()?.let { Api.json.parseToJsonElement(it) }
            }
        }.getOrNull()
    }

    suspend fun send(method: String, path: String, body: JsonElement? = null, quiet: Boolean = false): String? = withContext(Dispatchers.IO) {
        val t = Cloud.token() ?: return@withContext null
        runCatching {
            val b = Request.Builder().url(url(path, t))
            val rb = (body ?: JsonNull).toString().toRequestBody(JSONT)
            when (method) { "PUT" -> b.put(rb); "PATCH" -> b.patch(rb); "POST" -> b.post(rb); "DELETE" -> b.delete(); else -> b.get() }
            Api.http.newCall(b.build()).execute().use { r ->
                lastCode = r.code
                if (!quiet && (r.code == 401 || r.code == 403)) error.value = "Watch together needs the new Firebase rules (social)."
                if (r.isSuccessful) r.body?.string() ?: "" else null
            }
        }.getOrNull()
    }

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.s(k: String) = this[k].str()
    private fun JsonObject.l(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
    private fun names(o: JsonObject?): Map<String, String> = o?.mapValues { (_, v) -> v.obj()?.s("n") ?: v.str() ?: "" } ?: emptyMap()
    private fun nameJson(n: String) = buildJsonObject { put("n", n) }

    /** Your public name card (so others can show your name). */
    fun publishCard() { if (me.isNotBlank()) io.launch { send("PUT", "card/$me", nameJson(myName)) } }
    suspend fun cardName(uid: String): String = get("card/$uid").obj()?.s("n") ?: ""

    /** StreamX: sends a message to someone's inbox (used by recommendations). */
    suspend fun sendRaw(to: String, m: SocialMsg) = inbox(to, m)

    private suspend fun inbox(to: String, m: SocialMsg) {
        if (to.isBlank() || to == me) return
        send("POST", "inbox/$to", Api.json.encodeToJsonElement(SocialMsg.serializer(), m.copy(from = me, fromName = myName, sent = System.currentTimeMillis())))
        // 0.9.53: their phone may have Xstream closed.
        if (m.t == "msg" || m.t == "call" && m.plan == "ring") XcPush.wake(to, if (m.t == "msg") "msg" else "call")
    }

    /** 0.9.43: "typing…" for a friend's phone. One place per person (inbox/<friend>/typ_<you>), so it never piles up; the
     *  friend's phone hears it live and deletes it. Older apps ignore it. */
    private var typeTurn = 0
    suspend fun sendTyping(to: String, chat: String, on: Boolean): Boolean {
        if (to.isBlank() || to == me || me.isBlank()) return false
        val m = SocialMsg(t = "typing", from = me, fromName = myName, item = chat, plan = if (on) "on" else "off", sent = System.currentTimeMillis())
        // A few places in turn: the database doesn't let anyone write over something that is still in your inbox.
        typeTurn = (typeTurn + 1) % 5
        return send("PUT", "inbox/$to/typ_${me}_$typeTurn", Api.json.encodeToJsonElement(SocialMsg.serializer(), m), quiet = true) != null
    }

    /** Reloads your lists (friends, who sees you, who you see, shared titles, chats). */
    suspend fun refresh() {
        if (me.isBlank()) return
        friends.value = names(get("friends/$me").obj()).map { Person(it.key, it.value) }.sortedBy { it.name.lowercase() }
        seeMe.value = names(get("seeme/$me").obj()).map { Person(it.key, it.value) }
        iCanSee.value = names(get("icansee/$me").obj()).map { Person(it.key, it.value) }
        val ids = get("myitems/$me").obj()?.keys.orEmpty()
        items.value = ids.mapNotNull { id -> loadItem(id) }.sortedByDescending { it.plans.maxOfOrNull { p -> p.at } ?: 0L }
        // No answer = no connection: the chats you have stay.
        val cids = (get("mychats/$me") ?: return).obj()?.keys.orEmpty()
        val had = chats.value.associateBy { it.id }
        val now = kotlinx.coroutines.coroutineScope { cids.map { id -> async { loadChat(id) ?: had[id] } }.awaitAll() }.filterNotNull()
        asked = true; chats.value = now
    }

    // ───────────── friends ─────────────

    fun isFriend(uid: String) = friends.value.any { it.uid == uid }
    /** Shown to you in a live room: a friend, or someone who chose to be visible to you. */
    fun visible(uid: String) = uid == me || isFriend(uid) || iCanSee.value.any { it.uid == uid }
    /** Voice, video and chat in a room: friends, or people who approved each other both ways. */
    fun approved(uid: String) = uid == me || isFriend(uid) || (iCanSee.value.any { it.uid == uid } && seeMe.value.any { it.uid == uid })

    /** You joined [uid]'s room through their invite (or they joined yours through yours): you become room friends. */
    private val befriended = java.util.Collections.synchronizedSet(HashSet<String>())
    fun befriend(uid: String, name: String) {
        if (uid.isBlank() || uid == me || me.isBlank() || !befriended.add(uid)) return
        io.launch {
            val n = name.ifBlank { cardName(uid) }.ifBlank { "Friend" }
            if (!isFriend(uid)) {
                send("PUT", "friends/$me/$uid", nameJson(n))
                friends.value = (friends.value + Person(uid, n)).distinctBy { it.uid }
                inbox(uid, SocialMsg(t = "fadd"))
            }
        }
    }

    fun requestFriend(p: Person) = io.launch { inbox(p.uid, SocialMsg(t = "freq")); Snack.show("Friend request sent to ${p.name}") }

    fun removeFriend(p: Person) = io.launch {
        send("DELETE", "friends/$me/${p.uid}"); friends.value = friends.value.filter { it.uid != p.uid }
        inbox(p.uid, SocialMsg(t = "fbye"))
    }

    /** Introduce some of your friends to [to]: both sides are asked; each decides for themselves. */
    fun introduce(to: Person, people: List<Person>) = io.launch {
        people.filter { it.uid != to.uid }.forEach { p ->
            inbox(to.uid, SocialMsg(t = "share", about = p.uid, aboutName = p.name))
            inbox(p.uid, SocialMsg(t = "share", about = to.uid, aboutName = to.name))
        }
        Snack.show("Asked ${to.name} and ${people.size} friend${if (people.size == 1) "" else "s"}")
    }

    /** Answer a friend request or an introduction. */
    fun answer(id: String, m: SocialMsg, yes: Boolean) = io.launch {
        send("DELETE", "inbox/$me/$id")
        pending.value = pending.value.filter { it.first != id }
        if (!yes) return@launch
        when (m.t) {
            "freq" -> { send("PUT", "friends/$me/${m.from}", nameJson(m.fromName)); friends.value = (friends.value + Person(m.from, m.fromName)).distinctBy { it.uid }; inbox(m.from, SocialMsg(t = "fadd")) }
            "share" -> {
                // You allow [about] to see you (in a live room), and tell them.
                send("PUT", "seeme/$me/${m.about}", nameJson(m.aboutName))
                seeMe.value = (seeMe.value + Person(m.about, m.aboutName)).distinctBy { it.uid }
                inbox(m.about, SocialMsg(t = "shown"))
            }
        }
    }

    /** Take back being visible to [p]: they can't see, hear or chat with you any more. */
    fun revoke(p: Person) = io.launch {
        send("DELETE", "seeme/$me/${p.uid}"); seeMe.value = seeMe.value.filter { it.uid != p.uid }
        inbox(p.uid, SocialMsg(t = "hidden"))
    }

    /** 0.9.42: the second tick: this phone has the message, also when Xconnect isn't open. */
    private suspend fun gotMessage(chat: String) {
        if (send("PATCH", "chats/$chat/rc/$me", buildJsonObject { put("d", System.currentTimeMillis()) }) == null) ActLog.add("SYNC", "chat: the delivered tick couldn't be saved")
    }
    /** The coloured ticks: you have this chat open (only when read receipts are on). */
    suspend fun readChat(ctx: Context, chat: String) {
        ConnectLocal.init(ctx); if (!ConnectLocal.readReceipts) return
        val t = System.currentTimeMillis()
        send("PATCH", "chats/$chat/rc/$me", buildJsonObject { put("d", t); put("r", t) })
    }
    private val checking = kotlinx.coroutines.sync.Mutex()
    /** 0.9.42: a message just arrived on the live inbox: handled now instead of at the next 20 s look. */
    suspend fun checkNow(ctx: Context) { if (checking.tryLock()) try { check(ctx) } finally { checking.unlock() } }

    // ───────────── inbox ─────────────

    /** Reads the inbox: applies what can be applied, keeps questions for you, shows notifications. */
    suspend fun check(ctx: Context) {
        if (me.isBlank()) return
        val box = get("inbox/$me").obj() ?: run { pending.value = emptyList(); return }
        val keep = ArrayList<Pair<String, SocialMsg>>()
        var changed = false
        for ((id, el) in box) {
            var m = runCatching { Api.json.decodeFromJsonElement(SocialMsg.serializer(), el) }.getOrNull() ?: continue
            // 0.9.54: an encrypted chat's message is told without its words; this phone opens it for the notification.
            if (m.t == "msg" && m.aboutName.isBlank() && !ChatState.open(m.item)) runCatching { preview(m.item, m.from) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { m = m.copy(aboutName = it) }
            var done = true
            when (m.t) {
                "fadd" -> { send("PUT", "friends/$me/${m.from}", nameJson(m.fromName)); SocialNotes.post(ctx, "${m.fromName} is now your watch friend", "You can ring them, plan and chat in Watch together", id) }
                "fbye" -> send("DELETE", "friends/$me/${m.from}")
                "freq" -> { done = false; if (pending.value.none { it.first == id }) SocialNotes.post(ctx, "${m.fromName} wants to be your watch friend", "Open Watch together to answer", id) }
                "share" -> { done = false; if (pending.value.none { it.first == id }) SocialNotes.post(ctx, "${m.fromName} wants to connect you with ${m.aboutName}", "You decide if ${m.aboutName} can see you", id) }
                "shown" -> send("PUT", "icansee/$me/${m.from}", nameJson(m.fromName))
                "hidden" -> send("DELETE", "icansee/$me/${m.from}")
                "item" -> { send("PUT", "myitems/$me/${m.item}", JsonPrimitive(true)); SocialNotes.post(ctx, "${m.fromName} shared ${m.title} with you", "In Watch together › Shared lists", id) }
                "plan", "replan" -> {
                    send("PUT", "myitems/$me/${m.item}", JsonPrimitive(true))
                    PlanAlarm.schedule(ctx, m.item, m.plan, m.at, m.title)
                    SocialNotes.post(ctx, "${m.fromName} planned ${m.title}", "${planTime(m.at)} · you'll get a reminder", id)
                }
                "unplan" -> { PlanAlarm.cancel(ctx, m.item, m.plan); SocialNotes.post(ctx, "${m.fromName} cancelled ${m.title}", "${planTime(m.at)} is off the calendar", id) }
                "watchnow" -> SocialNotes.post(ctx, "${m.fromName} wants to watch ${m.title} now", "Open Watch together › Shared lists to join", id, item = m.item, plan = m.plan)
                "waiting" -> {
                    ConnectCalls.add(ctx, ConnectCalls.Entry(m.fromName, m.from, m.title, m.code, System.currentTimeMillis(), incoming = true))
                    SocialNotes.post(ctx, "${m.fromName} is waiting for you in the room", "${m.title} · join fast", id, code = m.code, by = m.from)
                }
                "msg" -> { arrived.tryEmit(m.item); gotMessage(m.item); ConnectLocal.init(ctx); if (!ChatState.open(m.item) && !ConnectLocal.muted(ctx, m.item)) if (Feature.xconnect && XcPriv.hidden(m.item)) { if (!XcPriv.open) XcPrivNotes.show(ctx, m.item, m.fromName.ifBlank { "Friend" }, m.aboutName.ifBlank { "New message" }, call = false) } else if (Feature.xconnect) XcChatNotes.message(ctx, m) else SocialNotes.post(ctx, if (m.title.isNotBlank()) "${m.fromName} · ${m.title}" else m.fromName, m.aboutName.ifBlank { "New message" }, "chat_" + m.item, chat = m.item) }
                // 0.9.43: heard live by XcCalls.take; what is left here is old. Nothing to reload for these.
                "typing" -> { send("DELETE", "inbox/$me/$id", quiet = true); continue }
                "now" -> { XcNow.heard(m); send("DELETE", "inbox/$me/$id", quiet = true); continue }
                "pic" -> { XcFaces.heard(ctx, m); send("DELETE", "inbox/$me/$id", quiet = true); continue }
                "chat" -> send("PUT", "mychats/$me/${m.item}", JsonPrimitive(true))
                // 0.9.37 (Xconnect calls v1): ring / accept / decline / busy / cancel / missed / end. XcCalls deletes it.
                "call" -> if (Feature.xcCalls) { XcCalls.init(ctx); XcCalls.onInbox(id, m) }
                "rec" -> { Recs.incoming(ctx, m); SocialNotes.post(ctx, "${m.fromName} recommended ${m.title}", "It's in your library now. Watch it and tell ${m.fromName} what you thought", id) }
                "recfb" -> { Recs.feedback(ctx, m); SocialNotes.post(ctx, "${m.fromName} watched ${m.title}", "“${m.aboutName}”", id) }
                else -> {}
            }
            if (done) { send("DELETE", "inbox/$me/$id"); changed = true } else keep += id to m
        }
        pending.value = keep.sortedByDescending { it.second.sent }
        // Lists are reloaded only when something new came in (the inbox is checked every 20 s).
        if (changed) refresh()
    }

    // ───────────── shared titles and plans ─────────────

    private suspend fun loadItem(id: String): SharedItem? {
        val o = get("items/$id").obj() ?: return null
        val meta = o.s("meta")?.let { runCatching { Api.json.decodeFromString<Meta>(it) }.getOrNull() } ?: return null
        val plans = o["plans"].obj()?.mapNotNull { (pid, pe) ->
            val p = pe.obj() ?: return@mapNotNull null
            WatchPlan(pid, p.l("at") ?: 0L, names(p["with"].obj()), p.s("by") ?: "", p.s("byName") ?: "", p.s("room")?.takeIf { it.length == 4 })
        }.orEmpty().sortedBy { it.at }
        return SharedItem(id, meta, o.s("by") ?: "", names(o["members"].obj()), plans)
    }

    /** Shares [m] with [with] (some of your friends): only they and you can see it. Returns the item id. */
    suspend fun share(m: Meta, with: List<Person>): String? {
        if (me.isBlank()) { Snack.show("Sign in first (Settings › Account & Cloud Sync)."); return null }
        val members = buildJsonObject { put(me, nameJson(myName)); with.forEach { put(it.uid, nameJson(it.name)) } }
        val slim = m.copy(videos = null, description = m.description?.take(300))
        val body = buildJsonObject { put("meta", Api.json.encodeToString(slim)); put("by", me); put("members", members) }
        val r = send("POST", "items", body) ?: return null
        val id = runCatching { Api.json.parseToJsonElement(r).jsonObject["name"].str() }.getOrNull() ?: return null
        send("PUT", "myitems/$me/$id", JsonPrimitive(true))
        with.forEach { inbox(it.uid, SocialMsg(t = "item", item = id, title = m.name)) }
        refresh()
        return id
    }

    /** 0.9.76: "Watch together" on a film in a chat: shared with them and planned for now, with no notes of its own. Xstream then
     *  opens the film, tells them you want to watch it now ([watchNow]) and the room starts with the video. */
    suspend fun nowTogether(m: Meta, with: Map<String, String>): Pair<String, String>? {
        if (me.isBlank()) return null
        val all = with.filterKeys { it != me } + (me to myName)
        val names = buildJsonObject { all.forEach { (u, n) -> put(u, nameJson(n)) } }
        val r = send("POST", "items", buildJsonObject { put("meta", Api.json.encodeToString(m)); put("by", me); put("members", names) }) ?: return null
        val id = runCatching { Api.json.parseToJsonElement(r).jsonObject["name"].str() }.getOrNull() ?: return null
        send("PUT", "myitems/$me/$id", JsonPrimitive(true))
        val pid = "p${System.currentTimeMillis()}"
        send("PUT", "items/$id/plans/$pid", buildJsonObject { put("at", System.currentTimeMillis()); put("by", me); put("byName", myName); put("with", names) }) ?: return null
        return id to pid
    }

    /** Plans [item] at [at] with [with] (or only you). Everyone in it gets the reminder at the same time. */
    suspend fun plan(ctx: Context, item: SharedItem, at: Long, with: List<Person>, existing: String? = null): Boolean {
        val pid = existing ?: "p${System.currentTimeMillis()}"
        // Everyone in the plan must be able to see the title.
        val add = with.filter { it.uid !in item.members }
        if (add.isNotEmpty()) send("PATCH", "items/${item.id}/members", buildJsonObject { add.forEach { put(it.uid, nameJson(it.name)) } })
        val body = buildJsonObject {
            put("at", at); put("by", me); put("byName", myName)
            put("with", buildJsonObject { put(me, nameJson(myName)); with.forEach { put(it.uid, nameJson(it.name)) } })
        }
        send("PUT", "items/${item.id}/plans/$pid", body) ?: return false
        PlanAlarm.schedule(ctx, item.id, pid, at, item.meta.name)
        with.forEach { inbox(it.uid, SocialMsg(t = if (existing != null) "replan" else "plan", item = item.id, plan = pid, title = item.meta.name, at = at)) }
        refresh()
        return true
    }

    /** "Watch now" on a plan: tells the others; the room starts when your video plays. */
    fun watchNow(item: SharedItem, plan: WatchPlan) = io.launch {
        hostPlan = item.id to plan.id
        plan.with.keys.filter { it != me }.forEach { inbox(it, SocialMsg(t = "watchnow", item = item.id, plan = plan.id, title = item.meta.name)) }
    }

    /** Your room for a plan has started: saved on the plan and everyone in it is told you're waiting. */
    fun planRoomStarted(code: String) {
        val (itemId, pid) = hostPlan ?: return
        hostPlan = null
        io.launch {
            send("PUT", "items/$itemId/plans/$pid/room", JsonPrimitive(code))
            val it = loadItem(itemId) ?: return@launch
            val p = it.plans.firstOrNull { p -> p.id == pid } ?: return@launch
            p.with.keys.filter { u -> u != me }.forEach { u -> inbox(u, SocialMsg(t = "waiting", item = itemId, plan = pid, title = it.meta.name, code = code)) }
        }
    }

    /**
     * Removes a shared title from your Shared lists (and its plans from your calendar). Shared by you: it goes for
     * everyone in it; shared with you: only you leave it. It doesn't come back on the next sync.
     */
    suspend fun leaveItem(ctx: Context, item: SharedItem): Boolean {
        item.plans.forEach { p -> runCatching { PlanAlarm.cancel(ctx, item.id, p.id) } }
        if (item.by == me) {
            send("DELETE", "items/${item.id}") ?: return false
            item.members.keys.filter { it != me }.forEach { u -> runCatching { send("DELETE", "myitems/$u/${item.id}") }; inbox(u, SocialMsg(t = "unshare", item = item.id, title = item.meta.name)) }
        } else send("DELETE", "items/${item.id}/members/$me")
        send("DELETE", "myitems/$me/${item.id}")
        refresh()
        return true
    }

    /** Takes a plan off the calendar (everyone in it is told), and its reminder is cancelled. */
    suspend fun removePlan(ctx: Context, item: SharedItem, plan: WatchPlan): Boolean {
        send("DELETE", "items/${item.id}/plans/${plan.id}") ?: return false
        PlanAlarm.cancel(ctx, item.id, plan.id)
        plan.with.keys.filter { it != me }.forEach { inbox(it, SocialMsg(t = "unplan", item = item.id, plan = plan.id, title = item.meta.name, at = plan.at)) }
        refresh()
        return true
    }

    /** Ring the others of a plan right now ("let's watch"). */
    fun ring(item: SharedItem, plan: WatchPlan) = io.launch {
        plan.with.keys.filter { it != me }.forEach { inbox(it, SocialMsg(t = "watchnow", item = item.id, plan = plan.id, title = item.meta.name)) }
        Snack.show("Rang ${plan.with.filterKeys { it != me }.values.joinToString(", ")}")
    }

    suspend fun item(id: String): SharedItem? = loadItem(id)

    // ───────────── chats ─────────────

    suspend fun chat(id: String): ChatInfo? = loadChat(id)
    private suspend fun loadChat(id: String): ChatInfo? {
        val o = get("chats/$id").obj() ?: return null
        return ChatInfo(id, names(o["members"].obj()), (o["group"] as? JsonPrimitive)?.booleanOrNull == true, o.s("name") ?: "", (o.l("ttl") ?: 72L).toInt(), o.s("by") ?: "")
    }

    /** The one-to-one chat with a friend (made the first time). */
    suspend fun dm(p: Person): ChatInfo? {
        val id = "dm_" + listOf(me, p.uid).sorted().joinToString("_")
        loadChat(id)?.let { c -> send("PUT", "mychats/$me/$id", JsonPrimitive(true)); return c }
        val body = buildJsonObject { put("members", buildJsonObject { put(me, nameJson(myName)); put(p.uid, nameJson(p.name)) }); put("group", false); put("ttl", 72); put("by", me) }
        send("PUT", "chats/$id", body) ?: return null
        send("PUT", "mychats/$me/$id", JsonPrimitive(true))
        inbox(p.uid, SocialMsg(t = "chat", item = id))
        return loadChat(id).also { refresh() }
    }

    /** A group chat with some friends: text only, cleared after 24 hours. */
    suspend fun group(name: String, people: List<Person>): ChatInfo? {
        val body = buildJsonObject {
            put("members", buildJsonObject { put(me, nameJson(myName)); people.forEach { put(it.uid, nameJson(it.name)) } })
            put("group", true); put("ttl", 24); put("name", name.ifBlank { "Movie night" }); put("by", me)
        }
        val r = send("POST", "chats", body) ?: return null
        val id = runCatching { Api.json.parseToJsonElement(r).jsonObject["name"].str() }.getOrNull() ?: return null
        send("PUT", "mychats/$me/$id", JsonPrimitive(true))
        people.forEach { inbox(it.uid, SocialMsg(t = "chat", item = id)) }
        return loadChat(id).also { refresh() }
    }

    /** One-to-one chats: how long messages are kept (24, 72, 120 or 168 hours). Both people see a note. */
    suspend fun setKeep(c: ChatInfo, hours: Int) {
        if (c.group) return
        send("PATCH", "chats/${c.id}", buildJsonObject { put("ttl", hours) })
        val label = if (hours == 24) "24 hours" else "${hours / 24} days"
        post(c, "$myName set messages to clear after $label", system = true)
        refresh()
    }

    /** Messages of a chat (oldest first); ones older than the chat's keep time are deleted for everyone. */
    suspend fun lines(c: ChatInfo): List<SocialLine> = read(c, get("msgs/${c.id}"))

    private suspend fun read(c: ChatInfo, all: JsonElement?): List<SocialLine> {
        val o = all.obj() ?: return emptyList()
        val cut = System.currentTimeMillis() - c.ttlH * 3_600_000L
        val out = ArrayList<SocialLine>(); val twice = HashSet<String>()
        for ((id, el) in o) {
            val m = el.obj() ?: continue
            val at = m.l("at") ?: 0L
            if (at < cut) { if (dropped.add(id)) { send("DELETE", "msgs/${c.id}/$id"); send("DELETE", "imgs/${c.id}/$id"); XcE2e.drop(c.id, id, m.s("text")) }; continue }
            val sys = (m["sys"] as? JsonPrimitive)?.booleanOrNull == true; val from = m.s("from") ?: ""; val raw = m.s("text") ?: ""
            // A sealed text that is there twice was copied by someone in the middle: once is enough.
            if (XcE2e.sealed(raw) && !twice.add(raw)) continue
            val words = XcE2e.openText(c, id, from, at, sys, raw)
            // An ordinary photo leaves after 24 hours, also in a chat that keeps its messages longer.
            if (at < System.currentTimeMillis() - com.example.streamnest.xconnect.XcRich.PHOTO_MS && com.example.streamnest.xconnect.XcRich.photoOf(words) != null) {
                if (dropped.add(id)) { send("DELETE", "msgs/${c.id}/$id", quiet = true); send("DELETE", "imgs/${c.id}/$id", quiet = true); XcE2e.drop(c.id, id, raw) }; continue
            }
            out += SocialLine(id, from, m.s("n") ?: "", words, (m["img"] as? JsonPrimitive)?.booleanOrNull == true, at,
                (m["seen"] as? JsonPrimitive)?.booleanOrNull == true, (m["sys"] as? JsonPrimitive)?.booleanOrNull == true,
                m["r"].obj()?.mapNotNull { (k, v) -> v.str()?.let { XcE2e.openValue(c, k, "re:$id", it) }?.let { k to it } }?.toMap().orEmpty(),
                (m["ed"] as? JsonPrimitive)?.booleanOrNull == true, (m["eda"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L,
                (m["pin"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0L)
        }
        return out.sortedBy { it.at }
    }
    private val dropped = java.util.Collections.synchronizedSet(HashSet<String>())

    // ── smallSync: chats that send only what is new ──
    /** An open chat, live: its messages once, then each new message, reaction or "seen" by itself. */
    fun follow(c: ChatInfo): kotlinx.coroutines.flow.Flow<List<SocialLine>> = kotlinx.coroutines.flow.channelFlow { DbLive.flow("social/msgs/${c.id}").collectLatest {
        var l = read(c, it); send(l)
        while (l.any { x -> XcE2e.waits(x.text) }) { kotlinx.coroutines.delay(20_000); l = read(c, it); send(l) }   // a key that is still on its way
    } }
    /** For the chat list: only the messages after the ones this phone has. null = couldn't ask. */
    suspend fun newer(c: ChatInfo, have: List<SocialLine>): List<SocialLine>? {
        val last = if (have.any { XcE2e.waits(it.text) }) null else have.maxByOrNull { it.id }?.id
        val o = get("msgs/${c.id}", q = if (last == null) "" else "&orderBy=%22%24key%22&startAt=%22" + java.net.URLEncoder.encode(last, "UTF-8") + "%22") ?: return null
        val got = read(c, o); val cut = System.currentTimeMillis() - c.ttlH * 3_600_000L
        // 0.9.49: the newest one this phone has is always asked for again; when it doesn't come back it was deleted.
        return (have.filter { h -> h.at >= cut && h.id != last && got.none { it.id == h.id } } + got).sortedBy { it.at }
    }
    /** After sending: a live chat shows it by itself. */
    suspend fun after(c: ChatInfo, now: List<SocialLine>): List<SocialLine> = if (Feature.smallSync) now else lines(c)
    /** A chat that just got a message (from your live inbox). */
    val arrived = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 32)

    suspend fun post(c: ChatInfo, text: String, system: Boolean = false): Boolean {
        val t = text.trim().take(1000); if (t.isEmpty()) return false
        val body = buildJsonObject { put("from", me); put("n", myName); put("text", if (system) t else XcE2e.sealText(c, t) ?: return false); put("at", System.currentTimeMillis()); if (system) put("sys", true) }
        send("POST", "msgs/${c.id}", body) ?: return false
        if (!system) c.members.keys.filter { it != me }.forEach { inbox(it, SocialMsg(t = "msg", item = c.id, title = if (c.group) c.name else "", aboutName = if (XcE2e.on(c.id)) "" else com.example.streamnest.xconnect.XcRich.plain(t).take(80))) }
        return true
    }

    /** 0.9.49: changes the words of your own message, for everyone. Rules that don't know "ed" still take the new words. */
    suspend fun editLine(c: ChatInfo, id: String, text: String): Boolean {
        val old = XcE2e.refOf(id); val t = XcE2e.sealText(c, text.take(1000)) ?: return false
        // 0.9.83 (C7): with the time it was changed; rules that don't know "eda" (or "ed") still take the rest.
        val ok = send("PATCH", "msgs/${c.id}/$id", buildJsonObject { put("text", t); put("ed", true); put("eda", System.currentTimeMillis()) }, quiet = true) != null ||
            send("PATCH", "msgs/${c.id}/$id", buildJsonObject { put("text", t); put("ed", true) }, quiet = true) != null || send("PATCH", "msgs/${c.id}/$id", buildJsonObject { put("text", t) }) != null
        if (ok && old != null) send("DELETE", "imgs/${c.id}/b_$old", quiet = true)   // only when the new words are there
        return ok
    }
    /** 0.9.83 (C9): pins a message on top of the chat for everyone in it (only the time; the words stay sealed). */
    suspend fun pinLine(c: ChatInfo, id: String, on: Boolean): Boolean =
        if (on) send("PATCH", "msgs/${c.id}/$id", buildJsonObject { put("pin", System.currentTimeMillis()) }, quiet = true) != null else send("DELETE", "msgs/${c.id}/$id/pin", quiet = true) != null
    /** 0.9.83 (C8): the kinds one person left, each once (older apps wrote one emoji, newer ones "❤️ 👍"). */
    fun kinds(v: String): List<String> = v.split(' ').filter { it.isNotBlank() }.distinct()
    /** 0.9.54: a reaction, sealed like the messages ("" = taken back). */
    suspend fun react(c: ChatInfo, id: String, emoji: String): Boolean {
        val p = "msgs/${c.id}/$id/r/$me"
        if (emoji.isEmpty()) return send("DELETE", p) != null
        val v = XcE2e.sealValue(c, "re:$id", emoji) ?: return false
        return (send("PUT", p, JsonPrimitive(v), quiet = v != emoji) != null).also { if (!it && v != emoji) ActLog.add("XC", "keys: a sealed reaction wasn't accepted") }
    }
    /** What a notification says for a sealed message: read and opened on this phone. */
    internal suspend fun preview(chat: String, from: String): String {
        val c = chat(chat) ?: return ""
        suspend fun last() = read(c, get("msgs/$chat", quiet = true, q = "&orderBy=%22%24key%22&limitToLast=3")).lastOrNull { it.from == from && !it.system }
        var l = last() ?: return ""
        // Its key can be a moment behind (a weak connection, a phone that just woke): twice more, then without the words.
        for (ms in longArrayOf(1_000L, 2_500L)) { if (!XcE2e.waits(l.text)) break; kotlinx.coroutines.delay(ms); XcE2e.again(chat); l = last() ?: l }
        if (XcE2e.waits(l.text)) { ActLog.add("XC", "notification: no key yet${if (XcE2e.news(chat).isNotEmpty()) " (a new phone waits to be allowed)" else ""}"); return if (XcE2e.news(chat).isNotEmpty()) "New message. Open the chat to allow a new phone" else "New message" }
        return if (l.img) "Photo" else com.example.streamnest.xconnect.XcRich.short(l.text).take(120)
    }
    /** 0.9.49: takes your own message back for everyone, with its photo or voice. */
    suspend fun deleteLine(chat: String, id: String): Boolean {
        send("DELETE", "msgs/$chat/$id") ?: return false
        XcE2e.drop(chat, id); send("DELETE", "imgs/$chat/$id", quiet = true); return true
    }

    /** A view-once photo (one-to-one chats only): kept in the cloud until the other person has opened and closed it. */
    suspend fun postPhoto(c: ChatInfo, jpeg: ByteArray): Boolean {
        if (c.group) return false
        val pic = XcE2e.sealBytes(c, "media", jpeg) ?: return false
        val r = send("POST", "msgs/${c.id}", buildJsonObject { put("from", me); put("n", myName); put("text", ""); put("img", true); put("at", System.currentTimeMillis()) }) ?: return false
        val id = runCatching { Api.json.parseToJsonElement(r).jsonObject["name"].str() }.getOrNull() ?: return false
        send("PUT", "imgs/${c.id}/$id", JsonPrimitive(android.util.Base64.encodeToString(pic, android.util.Base64.NO_WRAP))) ?: return false
        c.members.keys.filter { it != me }.forEach { inbox(it, SocialMsg(t = "msg", item = c.id, aboutName = "📷 Photo · view once")) }
        return true
    }

    /** 0.9.41: a voice note: a text line ([text] = XcRich.voice) and its sound where photos are kept, so it clears with the
     *  message. Returns the message's id, or null when it couldn't be sent (then nothing is left behind). */
    suspend fun postVoice(c: ChatInfo, text: String, sound: ByteArray, first: (String) -> Unit = {}): String? {
        val words = XcE2e.sealText(c, text) ?: return null; val body = XcE2e.sealBytes(c, "media", sound) ?: return null
        val r = send("POST", "msgs/${c.id}", buildJsonObject { put("from", me); put("n", myName); put("text", words); put("at", System.currentTimeMillis()) }) ?: return null
        val id = runCatching { Api.json.parseToJsonElement(r).jsonObject["name"].str() }.getOrNull() ?: return null
        runCatching { first(id) }
        if (send("PUT", "imgs/${c.id}/$id", JsonPrimitive(android.util.Base64.encodeToString(body, android.util.Base64.NO_WRAP))) == null) { send("DELETE", "msgs/${c.id}/$id"); return null }
        c.members.keys.filter { it != me }.forEach { inbox(it, SocialMsg(t = "msg", item = c.id, title = if (c.group) c.name else "", aboutName = if (XcE2e.on(c.id)) "" else com.example.streamnest.xconnect.XcRich.plain(text))) }
        return id
    }

    suspend fun photo(c: ChatInfo, line: SocialLine): ByteArray? =
        get("imgs/${c.id}/${line.id}").str()?.let { runCatching { android.util.Base64.decode(it, android.util.Base64.NO_WRAP) }.getOrNull() }?.let { XcE2e.openBytes(c, line.from, "media", it) }

    /** The photo was opened and closed: deleted from the cloud for good. */
    suspend fun photoSeen(c: ChatInfo, line: SocialLine) {
        send("DELETE", "imgs/${c.id}/${line.id}")
        send("PATCH", "msgs/${c.id}/${line.id}", buildJsonObject { put("seen", true) })
    }

    fun planTime(at: Long): String = java.text.SimpleDateFormat("EEE d MMM · h:mm a", java.util.Locale.getDefault()).format(java.util.Date(at))
}

/** Which chat is open on screen (its messages don't also pop up as notifications). */
object ChatState {
    @Volatile var openId: String? = null
    fun open(id: String) = openId == id
}

/** Watch together notifications (friend requests, plans, "waiting for you", messages). */
object SocialNotes {
    private const val CHANNEL = "social"
    fun post(ctx: Context, title: String, text: String, tag: String, code: String = "", by: String = "", item: String = "", plan: String = "", chat: String = "") = runCatching {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        if (android.os.Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(android.app.NotificationChannel(CHANNEL, "Watch together", android.app.NotificationManager.IMPORTANCE_HIGH))
        val open = android.content.Intent(ctx, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("social", true)
        if (code.isNotBlank()) open.putExtra("joinCode", code).putExtra("joinBy", by).putExtra("joinFrom", title.substringBefore(" is waiting"))
        if (item.isNotBlank()) open.putExtra("planItem", item).putExtra("planId", plan)
        if (chat.isNotBlank()) open.putExtra("chatId", chat)
        // 0.9.42: a message opens its chat in Xconnect (it opened the Watch together page's old chat).
        if (chat.isNotBlank() && Feature.xconnect) open.setClass(ctx, XconnectActivity::class.java)
        val pi = android.app.PendingIntent.getActivity(ctx, tag.hashCode(), open, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        val n = androidx.core.app.NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_stat_signal)
            .setContentTitle(title).setContentText(text).setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true).setContentIntent(pi).build()
        androidx.core.app.NotificationManagerCompat.from(ctx).notify(tag.hashCode(), n)
    }
}

/** What a Watch together notification asked for (open a chat / a plan), read once the profile is picked. */
object SocialIntent {
    val chat = MutableStateFlow<String?>(null)
    val plan = MutableStateFlow<Pair<String, String>?>(null)
    val open = MutableStateFlow(false)
    fun take(i: android.content.Intent?) {
        i ?: return
        i.getStringExtra("chatId")?.let { chat.value = it; open.value = true }
        i.getStringExtra("planItem")?.let { plan.value = it to i.getStringExtra("planId").orEmpty(); open.value = true }
        if (i.getBooleanExtra("social", false)) open.value = true
        i.removeExtra("chatId"); i.removeExtra("planItem"); i.removeExtra("social")
    }
}

/** Reminders for planned watches, at the planned time (also after a restart of the phone they're set again on open). */
object PlanAlarm {
    fun cancel(ctx: Context, item: String, plan: String) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val i = android.content.Intent(ctx, PlanAlarmReceiver::class.java)
        val pi = android.app.PendingIntent.getBroadcast(ctx, (item + plan).hashCode(), i, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_NO_CREATE)
        if (pi != null) runCatching { am.cancel(pi); pi.cancel() }
        val ep = android.app.PendingIntent.getBroadcast(ctx, (item + plan + "early").hashCode(), i, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_NO_CREATE)
        if (ep != null) runCatching { am.cancel(ep); ep.cancel() }
    }
    /** "Remind me before" choices (minutes; 0 = no early reminder). */
    val Choices = listOf(0 to "Off", 5 to "5 min", 15 to "15 min", 30 to "30 min", 60 to "1 hour", 120 to "2 hours", 1440 to "1 day")
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("plans", Context.MODE_PRIVATE)
    fun defaultBefore(ctx: Context) = prefs(ctx).getInt("before", 30)
    fun setDefaultBefore(ctx: Context, m: Int) { prefs(ctx).edit().putInt("before", m).apply() }
    fun schedule(ctx: Context, item: String, plan: String, at: Long, title: String) {
        if (at <= System.currentTimeMillis()) return
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val i = android.content.Intent(ctx, PlanAlarmReceiver::class.java).putExtra("item", item).putExtra("plan", plan).putExtra("title", title)
        val pi = android.app.PendingIntent.getBroadcast(ctx, (item + plan).hashCode(), i, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        runCatching { am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, pi) }
        // The early reminder ("Dune at 6:00 PM · in 30 min").
        val before = defaultBefore(ctx)
        val early = at - before * 60_000L
        if (before > 0 && early > System.currentTimeMillis()) {
            val e = android.content.Intent(ctx, PlanAlarmReceiver::class.java).putExtra("item", item).putExtra("plan", plan).putExtra("title", title)
                .putExtra("early", before).putExtra("at", at)
            val ep = android.app.PendingIntent.getBroadcast(ctx, (item + plan + "early").hashCode(), e, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            runCatching { am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, early, ep) }
        }
    }
}

class PlanAlarmReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: android.content.Intent) {
        val item = intent.getStringExtra("item") ?: return
        val plan = intent.getStringExtra("plan") ?: return
        val title = intent.getStringExtra("title") ?: "your plan"
        val early = intent.getIntExtra("early", 0)
        if (early > 0) {
            val at = intent.getLongExtra("at", 0L)
            val left = if (early >= 1440) "tomorrow" else if (early >= 60) "in ${early / 60} h" else "in $early min"
            val time = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(java.util.Date(at))
            SocialNotes.post(ctx, "$title at $time", "Your watch plan starts $left.", "planpre_$item$plan", item = item, plan = plan)
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                Cloud.init(ctx)
                val it = Social.item(item)
                val p = it?.plans?.firstOrNull { p -> p.id == plan }
                val others = p?.with?.filterKeys { k -> k != Social.me }?.values.orEmpty()
                val who = if (others.isEmpty()) "You planned to watch it now." else "You, ${others.joinToString(", ")} planned to watch it together now."
                SocialNotes.post(ctx, "$title · it's time", "$who Tap to join the room.", "plan_$item$plan", code = p?.room.orEmpty(), item = if (p?.room == null) item else "", plan = plan)
            }
            pending.finish()
        }
    }
}
