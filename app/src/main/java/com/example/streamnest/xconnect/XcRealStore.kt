package com.example.streamnest.xconnect

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

/*
 * Xconnect X3 (duet-xconnect.md): the store the chat screens use, built on XcCrypto + XcRelay.
 * - A text, a reply, a reaction, a read receipt and "typing" are each one sealed message (XcCrypto.seal, X3DH + Double
 *   Ratchet) sent with XcRelay.send; the relay only ever sees sealed bytes.
 * - A photo or voice note is sealed on the phone with XcCrypto.sealFile (AES-256-GCM in 64 KiB chunks, a random key),
 *   uploaded with XcRelay.upload; its id and key travel inside the sealed chat message. The other phone downloads,
 *   opens it and keeps the plain copy in its private storage.
 * - Delivered (grey ✓✓) comes from the relay (XcEvent.Receipt); read (red ✓✓) and typing are sealed messages from the
 *   other phone.
 * Chats and messages are kept in the Keystore-wrapped vault ([XcBlobs] "store").
 */
class XcRealStore(
    private val crypto: XcCryptoApi,
    private val relay: XcRelayApi,
    private val blobs: XcBlobs,
    /** Where opened photos and voice notes are kept (app-private). */
    private val media: File,
    identityChanged: Flow<String>? = null,
) : XcStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val chatState = MutableStateFlow<List<XcChat>>(emptyList())
    private val msgs = HashMap<String, MutableStateFlow<List<XcMessage>>>()
    /** relay message id -> (chat, message id), so the relay's delivered receipt finds its bubble. */
    private val sentIn = HashMap<String, Pair<String, String>>()
    @Volatile private var openChat: String? = null
    private var saveJob: Job? = null
    private val typingClear = HashMap<String, Job>()
    private var myTypingAt = 0L
    private var myTypingOff: Job? = null

    override val chats: StateFlow<List<XcChat>> = chatState.asStateFlow()
    override val voiceNotes: Boolean get() = true
    override val encrypted: Boolean get() = true

    init {
        load()
        media.mkdirs()
        scope.launch { relay.events().collect { e -> runCatching { onEvent(e) }.onFailure { log("event failed: ${it.message}") } } }
        identityChanged?.let { f ->
            scope.launch {
                f.collect { peer ->
                    val c = chatState.value.firstOrNull { it.peer == peer } ?: return@collect
                    editChat(c.id) { it.copy(verified = false) }
                    addSystem(c.id, "${c.name}'s safety number changed. Tap the name to check it.")
                }
            }
        }
    }

    /** Makes sure a 1:1 chat with [peer] exists (the test contact, or anyone who writes first). */
    fun ensureChat(peer: String, name: String, color: Long, online: Boolean = false): String {
        chatState.value.firstOrNull { it.peer == peer }?.let { return it.id }
        val id = "c-" + peer
        chatState.update { l -> (l + XcChat(id, name, peer, color, online = online)).sortedByDescending { it.last?.at ?: 0L } }
        flowFor(id)
        save()
        return id
    }

    override fun messages(chatId: String): StateFlow<List<XcMessage>> = flowFor(chatId).asStateFlow()

    private fun flowFor(chatId: String) = synchronized(msgs) { msgs.getOrPut(chatId) { MutableStateFlow(emptyList()) } }
    private fun chat(chatId: String) = chatState.value.firstOrNull { it.id == chatId }
    private fun editChat(chatId: String, f: (XcChat) -> XcChat) { chatState.update { l -> l.map { if (it.id == chatId) f(it) else it } }; save() }
    private fun editMsg(chatId: String, id: String, f: (XcMessage) -> XcMessage) { flowFor(chatId).update { l -> l.map { if (it.id == id) f(it) else it } }; refresh(chatId) }

    private fun refresh(chatId: String) {
        val last = flowFor(chatId).value.lastOrNull { it.from != XcStore.SYSTEM } ?: flowFor(chatId).value.lastOrNull()
        chatState.update { l -> l.map { if (it.id == chatId) it.copy(last = last) else it }.sortedByDescending { it.last?.at ?: 0L } }
        save()
    }

    private fun addSystem(chatId: String, text: String) {
        flowFor(chatId).update { it + XcMessage("sys-${UUID.randomUUID()}", chatId, XcStore.SYSTEM, "", System.currentTimeMillis(), text = text) }
        refresh(chatId)
    }

    // ───────── sending ─────────

    /** Seals [payload] for the chat's peer and hands it to the relay. Returns the relay id (null = it couldn't go). */
    private suspend fun sendSealed(c: XcChat, type: String, payload: JsonObject): String? = runCatching {
        val sealed = crypto.seal(c.peer, payload.toString().toByteArray())
        relay.send(c.peer, type, sealed)
    }.onFailure { log("send to ${c.peer} failed: ${it.message}") }.getOrNull()

    private suspend fun sendMessage(chatId: String, m: XcMessage, payload: JsonObject, shown: Boolean = false) {
        if (!shown) { flowFor(chatId).update { it + m }; refresh(chatId) }
        val c = chat(chatId) ?: return
        val relayId = sendSealed(c, "msg", payload)
        if (relayId == null) {
            addSystem(chatId, "This message couldn't be sent. ${if (c.group) "Group chats come in a later test build." else "${c.name} has no Xconnect keys yet."}")
            return
        }
        synchronized(sentIn) { sentIn[relayId] = chatId to m.id }
        editMsg(chatId, m.id) { if (it.tick == XcTick.Pending) it.copy(tick = XcTick.Sent) else it }
    }

    private fun basePayload(id: String, text: String, reply: XcQuote?, forwarded: Boolean = false) = buildJsonObject {
        put("t", "msg"); put("id", id); put("text", text)
        if (forwarded) put("fwd", true)
        if (reply != null) put("reply", buildJsonObject { put("id", reply.messageId); put("who", reply.who); put("what", reply.what) })
    }

    override suspend fun sendText(chatId: String, text: String, reply: XcQuote?) {
        stopTyping(chatId)
        val id = UUID.randomUUID().toString()
        val m = XcMessage(id, chatId, XcStore.ME, "You", System.currentTimeMillis(), text = text, reply = reply, tick = XcTick.Pending)
        sendMessage(chatId, m, basePayload(id, text, reply))
    }

    /** Seals the file, uploads it and returns what the chat message carries about it (null = it couldn't be sealed). */
    private suspend fun sealAndUpload(file: File): Pair<String, String>? = runCatching {
        withContext(Dispatchers.IO) {
            val tmp = File(media, "up-${UUID.randomUUID()}.sealed")
            try {
                val key = file.inputStream().use { i -> tmp.outputStream().use { o -> crypto.sealFile(i, o) } }
                relay.upload(tmp) to hex(key.bytes)
            } finally { tmp.delete() }
        }
    }.onFailure { log("file seal/upload failed: ${it.message}") }.getOrNull()

    private fun fileJson(up: Pair<String, String>, kind: String, label: String = "", ms: Long = 0, wave: List<Float> = emptyList()) = buildJsonObject {
        put("id", up.first); put("k", up.second); put("kind", kind)
        if (label.isNotEmpty()) put("label", label)
        if (ms > 0) put("ms", ms)
        if (wave.isNotEmpty()) put("wave", buildJsonArray { wave.forEach { add(JsonPrimitive(it)) } })
    }

    private fun JsonObject.plusField(key: String, v: JsonElement) = JsonObject(this + (key to v))

    override suspend fun sendPhoto(chatId: String, file: File, caption: String, reply: XcQuote?) {
        stopTyping(chatId)
        val id = UUID.randomUUID().toString()
        val label = "HD · ${"%.1f".format((file.length() / 1_048_576.0).coerceAtLeast(0.1))} MB"
        val m = XcMessage(id, chatId, XcStore.ME, "You", System.currentTimeMillis(), text = caption, photo = XcPhoto(file.absolutePath, label), reply = reply, tick = XcTick.Pending)
        flowFor(chatId).update { it + m }; refresh(chatId)
        val up = sealAndUpload(file) ?: run { addSystem(chatId, "That photo couldn't be sealed and sent."); return }
        sendMessage(chatId, m, basePayload(id, caption, reply).plusField("file", fileJson(up, "photo", label)), shown = true)
    }

    override suspend fun sendVoice(chatId: String, file: File, durationMs: Long, wave: List<Float>, reply: XcQuote?) {
        stopTyping(chatId)
        val id = UUID.randomUUID().toString()
        val m = XcMessage(id, chatId, XcStore.ME, "You", System.currentTimeMillis(), voice = XcVoice(durationMs, wave, file.absolutePath), reply = reply, tick = XcTick.Pending)
        flowFor(chatId).update { it + m }; refresh(chatId)
        val up = sealAndUpload(file) ?: run { addSystem(chatId, "That voice message couldn't be sealed and sent."); return }
        sendMessage(chatId, m, basePayload(id, "", reply).plusField("file", fileJson(up, "voice", ms = durationMs, wave = wave)), shown = true)
    }

    override suspend fun forward(toChatId: String, m: XcMessage): Boolean {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val photo = m.photo?.file?.let(::File)?.takeIf { it.exists() }
        val voice = m.voice?.file?.let(::File)?.takeIf { it.exists() }
        if ((m.photo != null && photo == null) || (m.voice != null && voice == null)) return false
        val copy = XcMessage(id, toChatId, XcStore.ME, "You", now, text = m.text, photo = m.photo, voice = m.voice, forwarded = true, tick = XcTick.Pending)
        var payload = basePayload(id, m.text, null, forwarded = true)
        val f = photo ?: voice
        if (f != null) {
            val up = sealAndUpload(f) ?: return false
            payload = payload.plusField("file", if (photo != null) fileJson(up, "photo", m.photo?.label.orEmpty()) else fileJson(up, "voice", ms = m.voice!!.durationMs, wave = m.voice.wave))
        }
        sendMessage(toChatId, copy, payload)
        return true
    }

    override fun react(chatId: String, messageId: String, emoji: String) {
        var now = ""
        flowFor(chatId).update { l ->
            l.map { m ->
                if (m.id != messageId) return@map m
                // 0.9.83 (C8): several kinds per person, each once; "e" carries all of mine ("❤️ 👍").
                val had = m.reactions[emoji]?.contains(XcStore.ME) == true
                val who = m.reactions[emoji].orEmpty()
                val next = (m.reactions + (emoji to (if (had) who - XcStore.ME else who + XcStore.ME))).filterValues { it.isNotEmpty() }
                now = next.filterValues { XcStore.ME in it }.keys.joinToString(" ")
                m.copy(reactions = next)
            }
        }
        save()
        val c = chat(chatId) ?: return
        scope.launch { sendSealed(c, "react", buildJsonObject { put("t", "react"); put("target", messageId); put("e", now) }) }
    }

    override fun typing(chatId: String, typing: Boolean) {
        val c = chat(chatId) ?: return
        val now = System.currentTimeMillis()
        if (!typing) { stopTyping(chatId); return }
        myTypingOff?.cancel()
        myTypingOff = scope.launch { delay(5_000); stopTyping(chatId) }
        if (now - myTypingAt < 3_500) return
        myTypingAt = now
        scope.launch { sendSealed(c, "typing", buildJsonObject { put("t", "typing"); put("on", true) }) }
    }

    private fun stopTyping(chatId: String) {
        myTypingOff?.cancel(); myTypingOff = null
        if (myTypingAt == 0L) return
        myTypingAt = 0L
        val c = chat(chatId) ?: return
        scope.launch { sendSealed(c, "typing", buildJsonObject { put("t", "typing"); put("on", false) }) }
    }

    override fun opened(chatId: String) {
        openChat = chatId
        editChat(chatId) { it.copy(unread = 0) }
        sendRead(chatId)
    }

    override fun closed(chatId: String) { if (openChat == chatId) { openChat = null; stopTyping(chatId) } }

    /** Tells them which of their messages you have now seen (red ✓✓ on their phone). */
    private fun sendRead(chatId: String) {
        val c = chat(chatId) ?: return
        val ids = flowFor(chatId).value.filter { !it.mine && it.from != XcStore.SYSTEM && it.readAt == 0L }.map { it.id }.toSet()
        if (ids.isEmpty()) return
        val now = System.currentTimeMillis()
        flowFor(chatId).update { l -> l.map { if (it.id in ids) it.copy(readAt = now) else it } }
        save()
        scope.launch { sendSealed(c, "read", buildJsonObject { put("t", "read"); put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } }) }) }
    }

    // ───────── receiving ─────────

    private suspend fun onEvent(e: XcEvent) {
        when (e) {
            is XcEvent.Receipt -> {
                val (chatId, id) = synchronized(sentIn) { sentIn[e.messageId] } ?: return
                val tick = if (e.read) XcTick.Read else XcTick.Delivered
                editMsg(chatId, id) { if (it.tick.ordinal < tick.ordinal) it.copy(tick = tick, deliveredAt = if (it.deliveredAt == 0L) System.currentTimeMillis() else it.deliveredAt) else it }
            }
            is XcEvent.Typing -> chatState.value.firstOrNull { it.peer == e.from }?.let { setTyping(it, e.typing) }
            is XcEvent.Call -> log("call signals come in X4")
            is XcEvent.Message -> onMessage(e)
        }
    }

    private suspend fun onMessage(e: XcEvent.Message) {
        val plain = runCatching { crypto.open(e.from, e.sealed) }.getOrElse { log("couldn't open a message from ${e.from}: ${it.message}"); return }
        val j = runCatching { Json.parseToJsonElement(String(plain)).jsonObject }.getOrElse { log("unreadable message from ${e.from}"); return }
        val chatId = ensureChat(e.from, e.from.take(12), 0xFFFF9BD2)
        val c = chat(chatId) ?: return
        when (j.str("t")) {
            "typing" -> setTyping(c, j["on"]?.jsonPrimitive?.booleanOrNull == true)
            "read" -> {
                val ids = j["ids"]?.jsonArray?.mapNotNull { (it as? JsonPrimitive)?.content }?.toSet().orEmpty()
                val now = System.currentTimeMillis()
                flowFor(chatId).update { l -> l.map { if (it.mine && it.id in ids) it.copy(tick = XcTick.Read, readAt = now, deliveredAt = if (it.deliveredAt == 0L) now else it.deliveredAt) else it } }
                refresh(chatId)
            }
            "react" -> {
                val target = j.str("target") ?: return; val emoji = j.str("e").orEmpty(); val who = e.from
                editMsg(chatId, target) { m ->
                    val cleared = m.reactions.mapValues { (_, w) -> w - who }.filterValues { it.isNotEmpty() }
                    // 0.9.83 (C8): older apps send one emoji, newer ones all of theirs ("❤️ 👍").
                    val kinds = emoji.split(' ').filter { it.isNotBlank() }.distinct()
                    m.copy(reactions = kinds.fold(cleared) { r, k -> r + (k to ((r[k] ?: emptyList()) + who)) })
                }
            }
            "msg" -> {
                setTyping(c, false)
                val id = j.str("id") ?: e.id
                if (flowFor(chatId).value.any { it.id == id }) return
                val reply = (j["reply"] as? JsonObject)?.let { r -> XcQuote(r.str("id").orEmpty(), r.str("who").orEmpty(), r.str("what").orEmpty()) }
                val file = j["file"] as? JsonObject
                var photo: XcPhoto? = null; var voice: XcVoice? = null
                if (file != null) {
                    val kind = file.str("kind")
                    val out = File(media, "$id.${if (kind == "voice") "m4a" else "jpg"}")
                    val ok = fetchFile(file, out)
                    if (kind == "voice") voice = XcVoice(file["ms"]?.jsonPrimitive?.longOrNull ?: 0L,
                        file["wave"]?.jsonArray?.mapNotNull { it.jsonPrimitive.floatOrNull }?.takeIf { it.isNotEmpty() } ?: fakeWave(id.hashCode()), if (ok) out.absolutePath else null)
                    else photo = XcPhoto(if (ok) out.absolutePath else null, file.str("label") ?: if (ok) "Photo" else "Photo (couldn't be opened)")
                }
                val m = XcMessage(id, chatId, e.from, c.name, e.at, text = j.str("text").orEmpty(), photo = photo, voice = voice, reply = reply,
                    forwarded = j["fwd"]?.jsonPrimitive?.booleanOrNull == true)
                flowFor(chatId).update { it + m }
                if (openChat == chatId) sendRead(chatId) else editChat(chatId) { it.copy(unread = it.unread + 1) }
                refresh(chatId)
            }
            else -> log("unknown message kind from ${e.from}")
        }
    }

    /** Downloads a sealed file from the relay and opens it with the key from the chat message. */
    private suspend fun fetchFile(f: JsonObject, out: File): Boolean = runCatching {
        withContext(Dispatchers.IO) {
            val sealed = File(media, "dl-${UUID.randomUUID()}.sealed")
            try {
                relay.download(f.str("id") ?: error("no file id"), sealed)
                val key = FileKey(f.str("id")!!, unhex(f.str("k") ?: error("no file key")))
                val tmp = File(out.path + ".part")
                sealed.inputStream().use { i -> tmp.outputStream().use { o -> crypto.openFile(key, i, o) } }
                if (!tmp.renameTo(out)) { out.delete(); tmp.renameTo(out) }
            } finally { sealed.delete() }
        }
        true
    }.onFailure { log("file couldn't be opened: ${it.message}") }.getOrDefault(false)

    private fun setTyping(c: XcChat, on: Boolean) {
        synchronized(typingClear) { typingClear.remove(c.id)?.cancel() }
        chatState.update { l -> l.map { if (it.id == c.id) it.copy(typing = if (on) it.name else "", online = true) else it } }
        if (on) synchronized(typingClear) { typingClear[c.id] = scope.launch { delay(6_000); chatState.update { l -> l.map { if (it.id == c.id) it.copy(typing = "") else it } } } }
    }

    // ───────── this phone only ─────────

    override fun toggleFavourite(chatId: String) = editChat(chatId) { it.copy(favourite = !it.favourite) }
    override fun markVerified(chatId: String) = editChat(chatId) { it.copy(verified = true) }
    override fun safetyNumber(chatId: String): String = crypto.safetyNumber(chat(chatId)?.peer ?: chatId)
    override fun togglePin(chatId: String) = editChat(chatId) { it.copy(pinned = !it.pinned) }
    override fun toggleArchive(chatId: String) = editChat(chatId) { it.copy(archived = !it.archived, pinned = false) }
    override fun toggleMute(chatId: String) = editChat(chatId) { it.copy(muted = !it.muted) }
    override fun toggleStar(chatId: String, messageId: String) = editMsg(chatId, messageId) { it.copy(starred = !it.starred) }
    override fun deleteForMe(chatId: String, messageId: String) {
        flowFor(chatId).value.firstOrNull { it.id == messageId && !it.mine }?.let { m -> (m.photo?.file ?: m.voice?.file)?.let { File(it).delete() } }
        flowFor(chatId).update { l -> l.filter { it.id != messageId } }; refresh(chatId)
    }
    override fun setWallpaper(chatId: String, index: Int) = editChat(chatId) { it.copy(wallpaper = index) }
    /** Disappearing messages come in X6. */
    override fun keepChoices(chatId: String): List<Int> = emptyList()
    override suspend fun photoFile(chatId: String, m: XcMessage): File? = m.photo?.file?.let(::File)?.takeIf { it.exists() }

    // ───────── keeping it (vault blob "store") ─────────

    private fun save() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(400)
            val snapshot = buildJsonObject {
                put("v", 1)
                put("chats", buildJsonArray { chatState.value.forEach { add(chatJson(it)) } })
                put("msgs", buildJsonObject {
                    synchronized(msgs) { msgs.toMap() }.forEach { (id, f) -> put(id, buildJsonArray { f.value.takeLast(2000).forEach { add(msgJson(it)) } }) }
                })
            }
            withContext(Dispatchers.IO) { runCatching { blobs.write("store", snapshot.toString().toByteArray()) }.onFailure { log("couldn't keep the chats: ${it.message}") } }
        }
    }

    private fun load() {
        val b = runCatching { blobs.read("store") }.getOrNull() ?: return
        runCatching {
            val j = Json.parseToJsonElement(String(b)).jsonObject
            val ms = j["msgs"]?.jsonObject.orEmpty()
            ms.forEach { (id, arr) -> flowFor(id).value = arr.jsonArray.mapNotNull { runCatching { msgFrom(it.jsonObject) }.getOrNull() } }
            chatState.value = j["chats"]?.jsonArray.orEmpty().mapNotNull { runCatching { chatFrom(it.jsonObject) }.getOrNull() }
                .map { c -> c.copy(typing = "", last = flowFor(c.id).value.lastOrNull()) }.sortedByDescending { it.last?.at ?: 0L }
        }.onFailure { log("kept chats couldn't be read: ${it.message}") }
    }

    private fun chatJson(c: XcChat) = buildJsonObject {
        put("id", c.id); put("name", c.name); put("peer", c.peer); put("color", c.color); put("group", c.group)
        put("fav", c.favourite); put("ver", c.verified); put("unread", c.unread); put("seen", c.lastSeen)
        put("pin", c.pinned); put("arch", c.archived); put("mute", c.muted); put("wall", c.wallpaper)
    }

    private fun chatFrom(j: JsonObject) = XcChat(
        j.str("id")!!, j.str("name").orEmpty(), j.str("peer")!!, j.long("color") ?: 0xFFFF9BD2, group = j.bool("group"),
        favourite = j.bool("fav"), verified = j.bool("ver"), unread = j["unread"]?.jsonPrimitive?.intOrNull ?: 0, lastSeen = j.long("seen") ?: 0L,
        pinned = j.bool("pin"), archived = j.bool("arch"), muted = j.bool("mute"), wallpaper = j["wall"]?.jsonPrimitive?.intOrNull ?: 0,
    )

    private fun msgJson(m: XcMessage) = buildJsonObject {
        put("id", m.id); put("chat", m.chatId); put("from", m.from); put("name", m.fromName); put("at", m.at); put("text", m.text)
        m.photo?.let { p -> put("photo", buildJsonObject { put("file", p.file?.let { JsonPrimitive(it) } ?: JsonNull); put("label", p.label) }) }
        m.voice?.let { v -> put("voice", buildJsonObject { put("ms", v.durationMs); put("file", v.file?.let { JsonPrimitive(it) } ?: JsonNull); put("wave", buildJsonArray { v.wave.forEach { add(JsonPrimitive(it)) } }) }) }
        m.reply?.let { r -> put("reply", buildJsonObject { put("id", r.messageId); put("who", r.who); put("what", r.what) }) }
        if (m.reactions.isNotEmpty()) put("react", buildJsonObject { m.reactions.forEach { (e, who) -> put(e, buildJsonArray { who.forEach { add(JsonPrimitive(it)) } }) } })
        put("tick", m.tick.name); put("fwd", m.forwarded); put("star", m.starred); put("dat", m.deliveredAt); put("rat", m.readAt)
    }

    private fun msgFrom(j: JsonObject): XcMessage {
        val p = j["photo"] as? JsonObject; val v = j["voice"] as? JsonObject; val r = j["reply"] as? JsonObject
        val tick = runCatching { XcTick.valueOf(j.str("tick")!!) }.getOrDefault(XcTick.Read)
        return XcMessage(
            j.str("id")!!, j.str("chat")!!, j.str("from")!!, j.str("name").orEmpty(), j.long("at") ?: 0L, j.str("text").orEmpty(),
            photo = p?.let { XcPhoto(it.str("file"), it.str("label").orEmpty()) },
            voice = v?.let { XcVoice(it.long("ms") ?: 0L, it["wave"]?.jsonArray?.mapNotNull { w -> w.jsonPrimitive.floatOrNull }.orEmpty(), it.str("file")) },
            reply = r?.let { XcQuote(it.str("id").orEmpty(), it.str("who").orEmpty(), it.str("what").orEmpty()) },
            reactions = (j["react"] as? JsonObject)?.mapValues { (_, a) -> a.jsonArray.mapNotNull { (it as? JsonPrimitive)?.content } }.orEmpty(),
            // A message that never left (the app closed mid-send) stays "pending" honestly.
            tick = tick, forwarded = j.bool("fwd"), starred = j.bool("star"), deliveredAt = j.long("dat") ?: 0L, readAt = j.long("rat") ?: 0L,
        )
    }

    companion object {
        /** Where the log line goes (ActLog on the phone). */
        @Volatile var logger: (String) -> Unit = {}
        private fun log(s: String) = logger("Xconnect: $s")
        private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        private fun JsonObject.long(k: String): Long? = (this[k] as? JsonPrimitive)?.longOrNull
        private fun JsonObject.bool(k: String): Boolean = (this[k] as? JsonPrimitive)?.booleanOrNull == true
        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
        fun unhex(s: String): ByteArray { require(s.length % 2 == 0); return ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }
    }
}
