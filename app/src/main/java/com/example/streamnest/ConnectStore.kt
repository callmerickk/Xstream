package com.example.streamnest

import android.content.Context
import android.content.SharedPreferences
import com.example.streamnest.xconnect.XcCall
import com.example.streamnest.xconnect.XcChat
import com.example.streamnest.xconnect.XcMessage
import com.example.streamnest.xconnect.XcPhoto
import com.example.streamnest.xconnect.XcQuote
import com.example.streamnest.xconnect.XcStore
import com.example.streamnest.xconnect.XcRich
import com.example.streamnest.xconnect.XcTick
import com.example.streamnest.xconnect.XcVoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File

/*
 * 0.9.33 (batch 2 B2, Liquid glass theme): the bar's Connect tab shows the Xconnect screens. Until real encryption
 * lands, your existing chats (Social: the Watch together chats) feed those screens through [SocialXcStore].
 * What Social keeps in the cloud: messages, view-once photos, reactions (msgs/<chat>/<id>/r/<uid>) and receipts
 * (chats/<chat>/rc/<uid> = when you last got / read it). What stays on this phone ([ConnectLocal]): pinned, favourite,
 * archived, muted, starred, deleted for me, wallpaper and when you last read each chat. Calls ([ConnectCalls]) are the
 * Watch together rings you got and sent.
 */

/** What Connect keeps on this phone only. */
object ConnectLocal {
    private var sp: SharedPreferences? = null
    private var reads: SharedPreferences? = null
    val changed = MutableStateFlow(0)
    fun init(ctx: Context) {
        XcE2e.init(ctx)
        if (sp != null) return
        sp = ctx.applicationContext.getSharedPreferences("connect", Context.MODE_PRIVATE)
        // Same "last read" as the Liquid Chats tab, so unread counts carry over.
        reads = ctx.applicationContext.getSharedPreferences("liquidChats", Context.MODE_PRIVATE)
    }
    private fun set(key: String) = sp?.getStringSet(key, emptySet()).orEmpty()
    fun has(key: String, id: String) = id in set(key)
    fun toggle(key: String, id: String) {
        val s = set(key).toMutableSet(); if (!s.remove(id)) s += id
        sp?.edit()?.putStringSet(key, s)?.apply(); changed.value++
    }
    fun add(key: String, id: String) { if (!has(key, id)) toggle(key, id) }
    /** For the notification check (may run before the UI did init). */
    fun muted(ctx: Context, chatId: String) =
        chatId in ctx.applicationContext.getSharedPreferences("connect", Context.MODE_PRIVATE).getStringSet("muted", emptySet()).orEmpty()
    fun wallpaper(id: String) = sp?.getInt("wp_$id", 0) ?: 0
    fun setWallpaper(id: String, i: Int) { sp?.edit()?.putInt("wp_$id", i)?.apply(); changed.value++ }
    fun readAt(id: String) = reads?.getLong("read_$id", 0L) ?: 0L
    fun markRead(id: String) { reads?.edit()?.putLong("read_$id", System.currentTimeMillis())?.apply() }
    /** 0.9.84 (C): a chat deleted on this phone, when; its older messages stay away, a new one brings the chat back. */
    fun goneAt(id: String) = sp?.getLong("gone_$id", 0L) ?: 0L
    fun markGone(id: String) { sp?.edit()?.putLong("gone_$id", System.currentTimeMillis())?.apply(); changed.value++ }
    var myName: String
        get() = sp?.getString("myName", "").orEmpty()
        set(v) { sp?.edit()?.putString("myName", v)?.apply() }
    /** 0.9.43: friends see when you're typing. */
    var showTyping: Boolean
        get() = sp?.getBoolean("typing", true) ?: true
        set(v) { sp?.edit()?.putBoolean("typing", v)?.apply(); changed.value++ }
    var readReceipts: Boolean
        get() = sp?.getBoolean("receipts", true) ?: true
        set(v) { sp?.edit()?.putBoolean("receipts", v)?.apply(); changed.value++ }
    /** 0.9.83 (C4): friends see when you are in Xconnect, and you see theirs. Off works both ways. */
    var showOnline: Boolean
        get() = sp?.getBoolean("online", true) ?: true
        set(v) { sp?.edit()?.putBoolean("online", v)?.apply(); changed.value++ }
}

/** Connect › Calls: Watch together rings you got (missed until you join that room) and rang. Kept on this phone. */
object ConnectCalls {
    @Serializable data class Entry(val name: String, val uid: String, val title: String, val code: String, val at: Long, val incoming: Boolean)
    val list = MutableStateFlow<List<Entry>>(emptyList())
    val joined = MutableStateFlow<Set<String>>(emptySet())
    private var sp: SharedPreferences? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Synchronized fun init(ctx: Context) {
        if (sp != null) return
        val p = ctx.applicationContext.getSharedPreferences("connectCalls", Context.MODE_PRIVATE); sp = p
        list.value = runCatching { Api.json.decodeFromString<List<Entry>>(p.getString("all", null) ?: "[]") }.getOrDefault(emptyList())
        joined.value = p.getStringSet("joined", emptySet()).orEmpty()
        scope.launch { Together.code.collect { c -> if (c != null && c !in joined.value) { joined.value = joined.value + c; sp?.edit()?.putStringSet("joined", joined.value.toList().takeLast(80).toSet())?.apply() } } }
    }
    fun add(ctx: Context, e: Entry) { init(ctx); note(e) }
    @Synchronized fun note(e: Entry) {
        val p = sp ?: return
        if (list.value.any { it.code == e.code && it.uid == e.uid && it.incoming == e.incoming }) return
        list.value = (listOf(e) + list.value).sortedByDescending { it.at }.take(60)
        p.edit().putString("all", Api.json.encodeToString(list.value)).apply()
    }
}

private val palette = listOf(0xFFFFB46B, 0xFFC7A6FF, 0xFFFF9BD2, 0xFF7BE0FF, 0xFFB9F27C, 0xFFFFE07A, 0xFF2EE6C5, 0xFFFF8A80)
internal fun connectColor(key: String): Long = palette[(key.hashCode() and 0x7fffffff) % palette.size]

/** Your existing chats (Social) as an [XcStore], for the Xconnect screens in the Connect tab. */
object SocialXcStore : XcStore {
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var app: Context? = null
    private const val FWD = "⤳ Forwarded\n"

    private val infos = HashMap<String, ChatInfo>()
    private val lines = HashMap<String, List<SocialLine>>()
    /** chat -> uid -> (got, read) times. */
    private val receipts = HashMap<String, Map<String, Pair<Long, Long>>>()
    /** 0.9.83 (C4): chats/<chat>/rc/<uid>/o: when they were last in Xconnect (negative = they left then, 0 = they hide it). */
    private val here = HashMap<String, Map<String, Long>>()
    private var shownHere = false
    /** While Xconnect shows: tells your one-to-one chats you are here, and reads whether they are. */
    private suspend fun beHere(on: Boolean) {
        val cs = synchronized(infos) { infos.values.toList() }.filter { !it.group }
            .sortedByDescending { c -> synchronized(lines) { lines[c.id] }?.lastOrNull()?.at ?: 0L }.take(8)
        val show = ConnectLocal.showOnline
        if (show || shownHere) {
            val v = if (!show) 0L else if (on) System.currentTimeMillis() else -System.currentTimeMillis()
            cs.forEach { c -> Social.send("PATCH", "chats/${c.id}/rc/${Social.me}", buildJsonObject { put("o", v) }, quiet = true) }
            shownHere = show && on
        }
        if (on && show) { cs.forEach { if (it.id != openChat) runCatching { readRc(it.id) } }; rebuild() }
    }
    private val local = HashMap<String, List<XcMessage>>()
    /** 0.9.41: a sent message's local id -> the text it was sent with, and a cloud id -> the local id it had (so the bubble stays the same one). */
    private val sentAs = HashMap<String, String>()
    private val keyOf = HashMap<String, String>()
    private val voiceBusy = java.util.Collections.synchronizedSet(HashSet<String>())
    private val wroteGot = HashMap<String, Long>()
    private val wroteRead = HashMap<String, Long>()
    private val flows = HashMap<String, MutableStateFlow<List<XcMessage>>>()
    @Volatile private var openChat: String? = null

    private val chatState = MutableStateFlow<List<XcChat>>(emptyList())
    override val chats: StateFlow<List<XcChat>> = chatState.asStateFlow()

    fun init(ctx: Context) {
        if (app != null) return
        app = ctx.applicationContext
        ConnectLocal.init(ctx); ConnectCalls.init(ctx); XcE2e.init(ctx)
        // 0.9.41: opened from the shortcut, Xstream's profile isn't loaded: the name you used last is remembered.
        if (Together.myName.isBlank()) Together.myName = ConnectLocal.myName else ConnectLocal.myName = Together.myName
        restore()
        io.launch { keptDir()?.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > XcRich.PHOTO_MS) it.delete() } }
    }

    // ── 0.9.77: the chats as you last saw them, so the page opens with them already in place ──
    @Serializable private class Seen(val chats: List<ChatInfo>, val lines: Map<String, List<SocialLine>>, val got: Map<String, Map<String, List<Long>>>)
    @Volatile private var restored = ""
    private var saving: kotlinx.coroutines.Job? = null
    /** Read once per account, before the first frame of the list. */
    @Synchronized private fun restore() {
        val me = Social.me; if (me.isBlank() || restored == me) return
        val other = restored.isNotEmpty(); restored = me
        if (other) { synchronized(infos) { infos.clear() }; synchronized(lines) { lines.clear() }; synchronized(receipts) { receipts.clear() } }
        val s = XcE2e.readLocal("chat-list")?.let { runCatching { Api.json.decodeFromString<Seen>(String(it)) }.getOrNull() }
        if (s != null) {
            val now = System.currentTimeMillis()
            synchronized(infos) { s.chats.forEach { infos.getOrPut(it.id) { it } } }
            synchronized(lines) { s.chats.forEach { c -> if (lines[c.id] == null) lines[c.id] = s.lines[c.id].orEmpty().filter { it.at > now - c.ttlH * 3_600_000L } } }
            synchronized(receipts) { s.got.forEach { (c, m) -> if (receipts[c] == null) receipts[c] = m.mapValues { (_, v) -> (v.getOrElse(0) { 0L }) to (v.getOrElse(1) { 0L }) } } }
        }
        if (s != null || other) rebuild()
    }
    private fun saveSoon() {
        if (restored.isEmpty()) return
        val me = restored
        saving?.cancel(); saving = io.launch {
            delay(1_500); if (Social.me != me) return@launch
            val cs = synchronized(infos) { infos.values.toList() }.filter { !ConnectLocal.has("priv", it.id) }   // the private space leaves nothing here
            val l = synchronized(lines) { cs.associate { it.id to lines[it.id].orEmpty().filter { x -> !XcE2e.waits(x.text) }.takeLast(60) } }
            val r = synchronized(receipts) { cs.associate { it.id to receipts[it.id].orEmpty().mapValues { (_, v) -> listOf(v.first, v.second) } } }
            XcE2e.keepLocal("chat-list", Api.json.encodeToString(Seen(cs, l, r)).toByteArray())
        }
    }
    private fun know(cs: List<ChatInfo>) { if (cs.isEmpty() && !Social.asked) return; synchronized(infos) { infos.clear(); cs.forEach { infos[it.id] = it } } }
    /** Xstream is open: the newest messages are fetched before you go to the chats. */
    suspend fun warm(ctx: Context) { init(ctx); restore(); if (Social.me.isBlank()) return; know(Social.chats.value); loadAll() }

    override val calls: StateFlow<List<XcCall>> by lazy {
        combine(ConnectCalls.list, ConnectCalls.joined, chatState) { l, j, _ ->
            l.map { e ->
                val dm = "dm_" + listOf(Social.me, e.uid).sorted().joinToString("_")
                XcCall("${e.code}-${e.uid}-${e.incoming}", e.name.ifBlank { "Friend" }, connectColor(e.uid), e.incoming, missed = e.incoming && e.code !in j,
                    video = true, at = e.at, title = e.title, code = e.code, chatId = dm.takeIf { synchronized(infos) { it in infos } })
            }
        }.stateIn(io, SharingStarted.Eagerly, emptyList())
    }

    /** Keeps everything fresh while the Connect tab shows: the list every 8 s, the open chat every 3 s. */
    suspend fun live() = try { ChatState.openId = openChat; coroutineScope {
        restore()
        launch { Cloud.user.collect { restore() } }
        if (Feature.smallSync) {
            // The list: once, then a chat when a message for it arrives. The open chat and its ticks: live.
            launch { runCatching { Social.refresh() } }
            launch { Social.chats.collectLatest { cs -> know(cs); runCatching { loadAll() } } }
            launch { Social.arrived.collect { id -> if (id != openChat) info(id)?.let { c -> runCatching { loadLines(c); rebuild() } } } }
            launch { while (isActive) { delay(8_000); runCatching { waitingTicks() } } }
            launch { openState.collectLatest { id -> if (id != null) coroutineScope {
                val c = withTimeoutOrNull(15_000) { while (info(id) == null) delay(200); info(id) } ?: return@coroutineScope
                launch { Social.follow(c).collect { l -> runCatching { took(info(id) ?: c, l); readNow(id); rebuild() } } }
                launch { DbLive.flow("social/chats/$id/rc").collect { rc(id, it); rebuild() } }
            } } }
        } else {
            launch { runCatching { Social.refresh() }; while (isActive) { runCatching { loadAll() }; delay(8_000) } }
            launch { while (isActive) { openChat?.let { id -> runCatching { loadChat(id) } }; delay(3_000) } }
        }
        launch { delay(2_500); while (isActive) { app?.let { runCatching { XcFaces.sync(it) } }; delay(60_000) } }
        // 0.9.54: this phone's key is put next to every chat, so chats become encrypted as soon as both have the new app.
        launch { delay(1_500); while (isActive) { Social.chats.value.take(40).forEach { if (it.id != openChat) runCatching { XcE2e.key(it) } }; delay(10 * 60_000) } }
        launch { ConnectLocal.changed.collect { rebuild() } }
        // 0.9.83 (C4): "online" while you are in Xconnect; leaving says when you were last here.
        // 0.9.84 (review): only while Xconnect is on the screen, every 90 s, for the 8 newest chats; one round when you leave.
        launch { var here = false
            try { AppFront.on.collectLatest { front ->
                if (front) while (isActive) { runCatching { beHere(true) }; here = true; delay(90_000) }
                else if (here) { here = false; runCatching { beHere(false) } }
            } } finally { if (here) kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { runCatching { beHere(false) } } } }
        launch { var was = ConnectLocal.showOnline; ConnectLocal.changed.collect { if (ConnectLocal.showOnline != was) { was = ConnectLocal.showOnline; runCatching { beHere(true) } } } }
        launch { Social.chats.collect { cs -> know(cs); rebuild() } }
        Unit
    } } finally { ChatState.openId = null }

    private val openState = MutableStateFlow<String?>(null)
    /** Chats where your last message isn't read yet: only their ticks (a few numbers). */
    private suspend fun waitingTicks() {
        val wait = synchronized(infos) { infos.values.toList() }.filter { it.id != openChat && synchronized(lines) { lines[it.id] }?.lastOrNull { l -> !l.system }?.let { l -> l.from == Social.me && !readByAll(it, l.at) } == true }
        if (wait.isEmpty()) return
        wait.forEach { readRc(it.id) }; rebuild()
    }
    private fun readByAll(c: ChatInfo, at: Long): Boolean { val r = synchronized(receipts) { receipts[c.id] }.orEmpty(); return c.members.keys.filter { it != Social.me }.all { (r[it]?.second ?: 0L) >= at } }

    private fun info(id: String) = synchronized(infos) { infos[id] }

    private suspend fun loadAll() {
        val cs = synchronized(infos) { infos.values.toList() }
        // Side by side, and shown together at the end: the list changes its order once, not chat by chat.
        cs.filter { it.id != openChat }.chunked(8).forEach { part -> coroutineScope { part.forEach { c -> launch { runCatching {
            loadLines(c)
            // 0.9.42: the list's ticks move too, while your last message there isn't read yet.
            if (synchronized(lines) { lines[c.id] }?.lastOrNull { !it.system }?.from == Social.me) readRc(c.id)
        } } } } }
        rebuild()
    }

    /** When each member last got and read this chat. */
    private suspend fun readRc(id: String) {
        rc(id, Social.get("chats/$id/rc"))
    }
    private fun rc(id: String, e: kotlinx.serialization.json.JsonElement?) {
        val m = (e as? kotlinx.serialization.json.JsonObject)?.mapNotNull { (uid, v) ->
            val o = v as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            uid to (((o["d"] as? JsonPrimitive)?.longOrNull ?: 0L) to ((o["r"] as? JsonPrimitive)?.longOrNull ?: 0L))
        }?.toMap().orEmpty()
        synchronized(receipts) { receipts[id] = m }
        val h = (e as? kotlinx.serialization.json.JsonObject)?.mapNotNull { (uid, v) -> ((v as? kotlinx.serialization.json.JsonObject)?.get("o") as? JsonPrimitive)?.longOrNull?.let { uid to it } }?.toMap().orEmpty()
        synchronized(here) { here[id] = h }
    }

    private suspend fun loadChat(id: String) {
        val c = info(id) ?: return
        if (Feature.smallSync && openState.value == id && synchronized(lines) { lines[id] } != null) { rebuild(); return }   // it is live already
        loadLines(c)
        readRc(id)
        readNow(id)
        rebuild()
    }

    private suspend fun readNow(id: String) {
        // Read receipt (when you allow them): you read up to now.
        val newest = lines[id]?.filter { it.from != Social.me && !it.system }?.maxOfOrNull { it.at } ?: 0L
        if (ConnectLocal.readReceipts && newest > (wroteRead[id] ?: 0L)) {
            wroteRead[id] = newest
            Social.send("PATCH", "chats/$id/rc/${Social.me}", buildJsonObject { val t = System.currentTimeMillis(); put("d", t); put("r", t) })
        }
        ConnectLocal.markRead(id)
    }

    private suspend fun loadLines(c: ChatInfo) {
        val l = if (Feature.smallSync) Social.newer(c, synchronized(lines) { lines[c.id] }.orEmpty()) ?: return else Social.lines(c)
        took(c, l)
    }

    private suspend fun took(c: ChatInfo, l: List<SocialLine>) {
        synchronized(lines) { lines[c.id] = l }
        // Delivered receipt: this phone has their newest message.
        val newest = l.filter { it.from != Social.me && !it.system }.maxOfOrNull { it.at } ?: 0L
        if (newest > (wroteGot[c.id] ?: 0L)) {
            wroteGot[c.id] = newest
            Social.send("PATCH", "chats/${c.id}/rc/${Social.me}", buildJsonObject { put("d", System.currentTimeMillis()) })
        }
        fetchVoices(c, l); fetchPhotos(c, l)
        // Sends that are now in the cloud list leave the local list; the bubble keeps its key, so it doesn't blink.
        synchronized(local) {
            local[c.id]?.let { pend ->
                local[c.id] = pend.filter { p ->
                    val text = sentAs[p.id] ?: p.text
                    val hit = l.firstOrNull { it.from == Social.me && it.id !in keyOf && it.text == text && kotlin.math.abs(it.at - p.at) < 120_000 }
                    if (hit != null) keyOf[hit.id] = p.id
                    hit == null
                }
            }
        }
    }

    private fun title(c: ChatInfo) = if (c.group) c.name.ifBlank { "Group" } else c.members.filterKeys { it != Social.me }.values.firstOrNull()?.ifBlank { null } ?: c.name.ifBlank { "Friend" }
    private fun peer(c: ChatInfo) = if (c.group) c.id else c.members.keys.firstOrNull { it != Social.me } ?: c.id

    private fun toMsg(c: ChatInfo, l: SocialLine): XcMessage {
        val mine = l.from == Social.me
        var body = l.text
        val fwd = body.startsWith(FWD); if (fwd) body = body.removePrefix(FWD)
        var reply: XcQuote? = null
        if (body.startsWith("↪ ")) {
            val first = body.substringBefore('\n')
            reply = XcQuote("", first.removePrefix("↪ ").substringBefore(": "), first.substringAfter(": ", ""))
            body = body.substringAfter('\n', "")
        }
        // 0.9.83 (C8): one person can leave several kinds (kept as "❤️ 👍" under their uid), each kind once.
        val reacts = l.reacts.entries.flatMap { (u, v) -> Social.kinds(v).map { it to u } }.groupBy({ it.first }, { if (it.second == Social.me) XcStore.ME else it.second })
        val others = c.members.keys.filter { it != Social.me }
        val rc = synchronized(receipts) { receipts[c.id] }.orEmpty()
        val got = others.map { rc[it]?.first ?: 0L }
        val read = others.map { rc[it]?.second ?: 0L }
        // 0.9.42: someone who wrote back after your message has seen it, also from an app without receipts.
        val answered = synchronized(lines) { lines[c.id] }.orEmpty().filter { it.from != Social.me && !it.system && it.at > l.at }.map { it.from }.toSet()
        val allRead = ConnectLocal.readReceipts && others.isNotEmpty() && others.indices.all { read[it] >= l.at || others[it] in answered }
        val allGot = others.isNotEmpty() && (got.all { it >= l.at } || allRead)
        val tick = when { !mine -> XcTick.Read; l.seen || allRead -> XcTick.Read; allGot -> XcTick.Delivered; else -> XcTick.Sent }
        val note = XcRich.voiceOf(body)
        val kept = if (note == null) XcRich.photoOf(body) else null
        return XcMessage(
            l.id, c.id, if (l.system) XcStore.SYSTEM else if (mine) XcStore.ME else l.from, if (mine) "You" else l.name.ifBlank { "Friend" }, l.at,
            text = if (note != null || kept != null) "" else body,
            voice = note?.let { (ms, w) -> XcVoice(ms, w, voiceFile(l.id)?.takeIf { it.exists() }?.absolutePath) },
            key = synchronized(local) { keyOf[l.id] } ?: l.id,
            photo = if (kept != null) { val f = keptFile(l.id)?.takeIf { it.exists() }; XcPhoto(f?.absolutePath, if (f == null) "Loading…" else leftOf(l.at), kept) } else if (l.img) XcPhoto(null, when { mine && l.seen -> "Opened"; mine -> "View once · sent"; l.seen -> "Opened"; else -> "View once · tap to open" }) else null,
            reply = reply, reactions = reacts, tick = tick, forwarded = fwd, starred = ConnectLocal.has("star", "${c.id}/${l.id}"),
            deliveredAt = if (mine && allGot) got.maxOrNull() ?: 0L else 0L, readAt = if (mine && allRead) read.maxOrNull() ?: 0L else 0L,
            viewOnce = l.img, edited = l.edited, editedAt = l.editedAt, pinnedAt = l.pinnedAt,
        )
    }

    private fun flowFor(id: String) = synchronized(flows) { flows.getOrPut(id) { MutableStateFlow(emptyList()) } }

    override fun messages(chatId: String): StateFlow<List<XcMessage>> = flowFor(chatId).asStateFlow()

    /** Rebuilds the chat list and every open message list from what was loaded. */
    private fun rebuild() {
        val cs = synchronized(infos) { infos.values.toList() }
        val out = cs.map { c ->
            val gone = ConnectLocal.goneAt(c.id)
            val msgs = (synchronized(lines) { lines[c.id] }.orEmpty().filter { it.at > gone && !ConnectLocal.has("hidden", "${c.id}/${it.id}") && !(it.at < System.currentTimeMillis() - XcRich.PHOTO_MS && XcRich.photoOf(it.text) != null) }.map { toMsg(c, it) } +
                synchronized(local) { local[c.id] }.orEmpty().filter { it.at > gone }).sortedBy { it.at }
            flowFor(c.id).value = msgs
            val readAt = ConnectLocal.readAt(c.id)
            val last = msgs.lastOrNull { it.from != XcStore.SYSTEM }
            // 0.9.83 (C4): only when you show yours (a stale "here" older than ~1.5 min counts as left then).
            val seen = if (c.group || !ConnectLocal.showOnline) 0L else synchronized(here) { here[c.id]?.get(peer(c)) } ?: 0L
            XcChat(
                c.id, title(c), peer(c), connectColor(peer(c)), group = c.group,
                favourite = ConnectLocal.has("fav", c.id), pinned = ConnectLocal.has("pin", c.id), archived = ConnectLocal.has("archive", c.id),
                muted = ConnectLocal.has("muted", c.id), wallpaper = ConnectLocal.wallpaper(c.id), keepHours = if (c.group) 24 else c.ttlH,
                unread = if (c.id == openChat) 0 else msgs.count { !it.mine && it.from != XcStore.SYSTEM && it.at > readAt },
                last = last, typing = synchronized(typers) { typers[c.id]?.takeIf { it.second > System.currentTimeMillis() }?.first }.orEmpty(),
                online = seen > System.currentTimeMillis() - 100_000, lastSeen = if (seen > System.currentTimeMillis() - 100_000) 0L else kotlin.math.abs(seen),
            )
        }.filter { it.last != null || ConnectLocal.goneAt(it.id) == 0L }.sortedByDescending { it.last?.at ?: 0L }
        // 0.9.45: chats moved into the private space show only there.
        chatState.value = out.filter { !ConnectLocal.has("priv", it.id) }
        hiddenState.value = out.filter { ConnectLocal.has("priv", it.id) }
        saveSoon()
    }
    private val hiddenState = MutableStateFlow<List<XcChat>>(emptyList())
    internal val hiddenChats: StateFlow<List<XcChat>> = hiddenState.asStateFlow()
    internal fun redo() = rebuild()

    private suspend fun toast(t: String) = withContext(Dispatchers.Main) { XcToast.show(t) }

    override suspend fun sendText(chatId: String, text: String, reply: XcQuote?) {
        val c = info(chatId) ?: return
        val full = (reply?.let { "↪ ${it.who}: ${it.what.replace('\n', ' ').take(80)}\n" } ?: "") + text
        val tmp = XcMessage("local-${System.nanoTime()}", chatId, XcStore.ME, "You", System.currentTimeMillis(), text = text, reply = reply, tick = XcTick.Pending)
        synchronized(local) { local[chatId] = local[chatId].orEmpty() + tmp; sentAs[tmp.id] = full.trim().take(1000) }
        rebuild()
        val ok = withContext(Dispatchers.IO) { runCatching { Social.post(c, full) }.getOrDefault(false) }
        if (!ok) { synchronized(local) { local[chatId] = local[chatId].orEmpty().filter { it.id != tmp.id } }; rebuild(); toast("Not sent. Check the connection") }
        withContext(Dispatchers.IO) { runCatching { loadChat(chatId) } }
    }

    override suspend fun sendPhoto(chatId: String, file: File, caption: String, reply: XcQuote?) {
        val c = info(chatId) ?: return
        if (c.group) { toast("Photos go in one-to-one chats (view once)"); return }
        val ctx = app ?: return
        val bytes = withContext(Dispatchers.IO) { photoUpTo3Mb(ctx, android.net.Uri.fromFile(file)) }
        val ok = bytes != null && withContext(Dispatchers.IO) { runCatching { Social.postPhoto(c, bytes) }.getOrDefault(false) }
        file.delete()
        toast(if (ok) "One-time photo sent" else "Couldn't send the photo")
        withContext(Dispatchers.IO) { runCatching { loadChat(chatId) } }
    }

    override suspend fun sendVoice(chatId: String, file: File, durationMs: Long, wave: List<Float>, reply: XcQuote?) {
        val c = info(chatId) ?: return
        if (file.length() > 3_000_000) { file.delete(); toast("That voice note is too long. Keep it under 6 minutes"); return }
        val text = XcRich.voice(durationMs, wave)
        val tmp = XcMessage("local-${System.nanoTime()}", chatId, XcStore.ME, "You", System.currentTimeMillis(), voice = XcVoice(durationMs, wave, file.absolutePath), tick = XcTick.Pending)
        synchronized(local) { local[chatId] = local[chatId].orEmpty() + tmp; sentAs[tmp.id] = text }
        rebuild()
        val id = withContext(Dispatchers.IO) { runCatching { Social.postVoice(c, text, file.readBytes()) }.getOrNull() }
        if (id != null) { withContext(Dispatchers.IO) { runCatching { file.copyTo(voiceFile(id)!!, true) } } }
        else { synchronized(local) { local[chatId] = local[chatId].orEmpty().filter { it.id != tmp.id } }; rebuild(); toast("Voice note not sent. Check the connection") }
        withContext(Dispatchers.IO) { runCatching { loadChat(chatId) } }
    }

    // ── 0.9.77: photos that stay 24 hours ──
    override val keepsPhotos: Boolean get() = true
    private fun keptDir(): File? = app?.let { File(it.cacheDir, "xc-kept").apply { mkdirs() } }
    private fun keptFile(id: String): File? = keptDir()?.let { File(it, "p-$id.jpg") }
    private fun leftOf(at: Long): String { val m = ((at + XcRich.PHOTO_MS - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1); return if (m >= 60) "${m / 60} h left" else "$m min left" }

    override suspend fun sendKept(chatId: String, file: File, reply: XcQuote?) {
        val c = info(chatId) ?: return
        val pic = withContext(Dispatchers.IO) { photoForChat(file) }
        if (pic == null) { file.delete(); toast("Couldn't open that photo"); return }
        val text = XcRich.photo(pic.second, pic.third)
        val shown = File(keptDir()!!, "local-${System.nanoTime()}.jpg").apply { withContext(Dispatchers.IO) { writeBytes(pic.first) } }
        val tmp = XcMessage("local-${System.nanoTime()}", chatId, XcStore.ME, "You", System.currentTimeMillis(), photo = XcPhoto(shown.absolutePath, "Sending…", pic.second.toFloat() / pic.third), tick = XcTick.Pending)
        synchronized(local) { local[chatId] = local[chatId].orEmpty() + tmp; sentAs[tmp.id] = text }
        rebuild()
        // Its place is taken by the sent one only when that one's picture is here too: nothing blinks.
        val id = withContext(Dispatchers.IO) { runCatching { Social.postVoice(c, text, pic.first) { id -> shown.copyTo(keptFile(id)!!, true) } }.getOrNull() }
        file.delete()
        if (id == null) { synchronized(local) { local[chatId] = local[chatId].orEmpty().filter { it.id != tmp.id } }; shown.delete(); rebuild(); toast("Photo not sent. Check the connection") }
        withContext(Dispatchers.IO) { runCatching { loadChat(chatId) } }
    }

    private fun fetchPhotos(c: ChatInfo, l: List<SocialLine>) = l.filter { XcRich.photoOf(it.text) != null && it.at > System.currentTimeMillis() - XcRich.PHOTO_MS }.forEach { line ->
        val f = keptFile(line.id) ?: return@forEach
        if (f.exists() || !voiceBusy.add(line.id)) return@forEach
        io.launch {
            try {
                var b: ByteArray? = null
                for (i in 0..6) { b = runCatching { Social.photo(c, line) }.getOrNull(); if (b != null) break; delay(2_000L * (i + 1)) }
                if (b != null) { val part = File(f.path + ".part"); part.writeBytes(b); part.renameTo(f); f.setLastModified(line.at); rebuild() } else delay(5_000)
            } finally { voiceBusy.remove(line.id) }
        }
    }

    private fun voiceFile(id: String): File? = app?.let { File(File(it.cacheDir, "xc-voice").apply { mkdirs() }, "note-$id.m4a") }

    /** Gets the sound of new voice notes (one read each); a note that isn't there yet is asked for again on the next look. */
    private fun fetchVoices(c: ChatInfo, l: List<SocialLine>) = l.filter { XcRich.voiceOf(it.text) != null }.forEach { line ->
        val f = voiceFile(line.id) ?: return@forEach
        if (f.exists() || !voiceBusy.add(line.id)) return@forEach
        io.launch {
            try {
                var b = runCatching { Social.photo(c, line) }.getOrNull()
                // The message comes a moment before its sound; a live chat isn't read again by itself.
                if (Feature.smallSync) for (i in 1..6) { if (b != null) break; delay(2_000L * i); b = runCatching { Social.photo(c, line) }.getOrNull() }
                if (b != null) { val part = File(f.path + ".part"); part.writeBytes(b); part.renameTo(f); rebuild() } else delay(5_000)
            } finally { voiceBusy.remove(line.id) }
        }
    }

    override val voiceNotes: Boolean get() = true
    override val encrypted: Boolean get() = false
    override val editable: Boolean get() = true

    /** Only the words change: a reply's quote and "forwarded" in front of them stay. */
    override fun edit(chatId: String, messageId: String, text: String) {
        val c = info(chatId) ?: return
        val l = synchronized(lines) { lines[chatId] }?.firstOrNull { it.id == messageId && it.from == Social.me } ?: return
        val shown = toMsg(c, l).text; val t = text.trim(); if (t.isEmpty() || t == shown || !l.text.endsWith(shown)) return
        val full = (l.text.removeSuffix(shown) + t).take(1000)
        fun show(x: SocialLine) { synchronized(lines) { lines[chatId] = lines[chatId].orEmpty().map { if (it.id == messageId) x else it } }; rebuild() }
        show(l.copy(text = full, edited = true, editedAt = System.currentTimeMillis()))
        io.launch { if (!Social.editLine(c, messageId, full)) { show(l); toast("Not changed. Check the connection") } }
    }

    override fun deleteForAll(chatId: String, messageIds: List<String>) {
        val was = synchronized(lines) { lines[chatId] }.orEmpty().filter { it.id in messageIds && it.from == Social.me }; if (was.isEmpty()) return
        synchronized(lines) { lines[chatId] = lines[chatId].orEmpty().filter { l -> was.none { it.id == l.id } } }; rebuild()
        io.launch {
            val back = was.filter { !Social.deleteLine(chatId, it.id) }
            if (back.isNotEmpty()) { synchronized(lines) { lines[chatId] = (lines[chatId].orEmpty() + back).distinctBy { it.id }.sortedBy { it.at } }; rebuild(); toast("Not deleted. Check the connection") }
        }
    }

    /** 0.9.83 (C9): one pinned message a chat, for everyone; the one pinned before is let go. */
    override fun pin(chatId: String, messageId: String, on: Boolean) {
        val c = info(chatId) ?: return
        val before = synchronized(lines) { lines[chatId] }.orEmpty().filter { it.pinnedAt > 0L && it.id != messageId }
        val now = System.currentTimeMillis()
        synchronized(lines) { lines[chatId] = lines[chatId].orEmpty().map { when { it.id == messageId -> it.copy(pinnedAt = if (on) now else 0L); on && it.pinnedAt > 0L -> it.copy(pinnedAt = 0L); else -> it } } }
        rebuild()
        io.launch {
            if (on) before.forEach { Social.pinLine(c, it.id, false) }
            // 0.9.84 (review): said out loud, never only in the log: the other side doesn't see it.
            if (!Social.pinLine(c, messageId, on)) { ActLog.add("XC", "a pin wasn't shared (kept on this phone)"); toast(if (on) "Pinned only on this phone: the chat didn't take it" else "Unpinned only on this phone: the chat didn't take it") }
        }
    }

    override fun react(chatId: String, messageId: String, emoji: String) {
        val l = synchronized(lines) { lines[chatId] }?.firstOrNull { it.id == messageId } ?: return
        // 0.9.83 (C8): a tap adds this kind next to the others, or takes just this one back.
        val mine = Social.kinds(l.reacts[Social.me].orEmpty())
        val now = (if (emoji in mine) mine - emoji else mine + emoji).joinToString(" ")
        val next = if (now.isEmpty()) l.reacts - Social.me else l.reacts + (Social.me to now)
        synchronized(lines) { lines[chatId] = lines[chatId].orEmpty().map { if (it.id == messageId) it.copy(reacts = next) else it } }
        rebuild()
        io.launch {
            info(chatId)?.let { c -> if (!Social.react(c, messageId, now)) toast("The reaction wasn't sent") }
        }
    }

    // ── 0.9.43: typing ──
    /** chat -> who is typing there, until when. */
    private val typers = HashMap<String, Pair<String, Long>>()
    private var typedChat = ""; private var typedAt = 0L

    /** Told to the other phones while you write, at most every 4 s, and once when you stop. */
    override fun typing(chatId: String, typing: Boolean) {
        val c = info(chatId) ?: return
        val now = System.currentTimeMillis()
        synchronized(typers) {
            if (typing) { if (!ConnectLocal.showTyping || (typedChat == chatId && now - typedAt < 4_000)) return; typedChat = chatId; typedAt = now }
            else { if (typedChat != chatId || typedAt == 0L) return; typedAt = 0L }
        }
        val to = c.members.keys.filter { it != Social.me }.take(8)
        io.launch { to.forEach { u -> if (!Social.sendTyping(u, chatId, typing)) ActLog.add("XC", "typing couldn't be sent") } }
    }

    /** A friend is typing (or stopped); it goes away by itself 7 s after the last sign. */
    internal fun heardTyping(m: SocialMsg) {
        val c = info(m.item) ?: return
        if (m.from !in c.members || m.from == Social.me) return
        val now = System.currentTimeMillis()
        val on = m.plan == "on" && kotlin.math.abs(now - m.sent) < 60_000
        synchronized(typers) { if (on) typers[m.item] = m.fromName.ifBlank { "Friend" } to now + 7_000 else typers.remove(m.item) }
        rebuild()
        if (on) io.launch { delay(7_200); val gone = synchronized(typers) { typers[m.item]?.let { it.second <= System.currentTimeMillis() } == true && typers.remove(m.item) != null }; if (gone) rebuild() }
    }

    /** A message just arrived in [chatId]: read now when it's on screen, instead of at the next 3 s look. */
    internal fun poke(chatId: String) {
        synchronized(typers) { typers.remove(chatId) }
        if (openChat == chatId && ChatState.open(chatId)) io.launch { runCatching { loadChat(chatId) } }
    }

    override fun opened(chatId: String) {
        app?.let { XcChatNotes.cancel(it, chatId) }
        openChat = chatId; openState.value = chatId; ChatState.openId = chatId
        ConnectLocal.markRead(chatId); rebuild()
        io.launch { info(chatId)?.let { XcE2e.key(it) }; runCatching { loadChat(chatId) } }
    }

    override fun closed(chatId: String) {
        typing(chatId, false)
        if (openChat == chatId) { openChat = null; openState.value = null }
        if (ChatState.openId == chatId) ChatState.openId = null
        ConnectLocal.markRead(chatId); rebuild()
    }

    override fun toggleFavourite(chatId: String) = ConnectLocal.toggle("fav", chatId)
    override fun togglePin(chatId: String) = ConnectLocal.toggle("pin", chatId)
    override fun toggleArchive(chatId: String) { if (ConnectLocal.has("pin", chatId)) ConnectLocal.toggle("pin", chatId); ConnectLocal.toggle("archive", chatId) }
    override fun toggleMute(chatId: String) = ConnectLocal.toggle("muted", chatId)
    // 0.9.84 (C): for several chats at once from the list.
    override fun markRead(chatId: String) { ConnectLocal.markRead(chatId); app?.let { XcChatNotes.cancel(it, chatId) }; rebuild() }
    override fun deleteChats(ids: List<String>) { ids.forEach { ConnectLocal.markGone(it); if (ConnectLocal.has("pin", it)) ConnectLocal.toggle("pin", it) }; rebuild() }
    override fun toggleStar(chatId: String, messageId: String) = ConnectLocal.toggle("star", "$chatId/$messageId")
    override fun deleteForMe(chatId: String, messageId: String) = ConnectLocal.add("hidden", "$chatId/$messageId")
    override fun setWallpaper(chatId: String, index: Int) = ConnectLocal.setWallpaper(chatId, index)
    override fun markVerified(chatId: String) {}
    override fun safetyNumber(chatId: String): String = XcE2e.safety(chatId)

    override suspend fun forward(toChatId: String, m: XcMessage): Boolean {
        val c = info(toChatId) ?: return false
        val pic = m.photo?.takeIf { !m.viewOnce }?.file?.let(::File)?.takeIf { it.exists() }
        if (pic != null) { val copy = File(pic.parentFile, "copy-${System.nanoTime()}.jpg"); withContext(Dispatchers.IO) { pic.copyTo(copy, true) }; io.launch { sendKept(toChatId, copy, null) }; return true }
        if (m.photo != null || m.voice != null) { toast(if (m.voice != null) "Voice notes can't be forwarded yet" else "View-once photos can't be forwarded"); return false }
        val ok = withContext(Dispatchers.IO) { runCatching { Social.post(c, FWD + m.text) }.getOrDefault(false) }
        if (!ok) toast("Not sent. Check the connection")
        io.launch { runCatching { loadLines(c); rebuild() } }
        return ok
    }

    override fun keepChoices(chatId: String): List<Int> = if (info(chatId)?.group == false) listOf(24, 72, 120, 168) else emptyList()

    override suspend fun setDisappearing(chatId: String, hours: Int) {
        val c = info(chatId) ?: return
        withContext(Dispatchers.IO) { runCatching { Social.setKeep(c, hours); loadChat(chatId) } }
    }

    override suspend fun photoFile(chatId: String, m: XcMessage): File? {
        val c = info(chatId) ?: return null
        val l = synchronized(lines) { lines[chatId] }?.firstOrNull { it.id == m.id } ?: return null
        if (!l.img) return keptFile(l.id)?.takeIf { it.exists() }.also { if (it == null) toast("The photo is still loading") }
        if (l.seen) { toast("This photo was opened already"); return null }
        val ctx = app ?: return null
        return withContext(Dispatchers.IO) {
            val bytes = runCatching { Social.photo(c, l) }.getOrNull() ?: return@withContext null
            File(File(ctx.cacheDir, "xc-photos").apply { mkdirs() }, "view-${m.id}.jpg").apply { writeBytes(bytes) }
        }
    }

    override fun photoClosed(chatId: String, m: XcMessage) {
        if (!m.viewOnce) return
        val ctx = app
        ctx?.let { File(File(it.cacheDir, "xc-photos"), "view-${m.id}.jpg").delete() }
        if (m.mine) return
        val c = info(chatId) ?: return
        val l = synchronized(lines) { lines[chatId] }?.firstOrNull { it.id == m.id } ?: return
        io.launch { runCatching { Social.photoSeen(c, l); loadChat(chatId) } }
    }
}
