package com.example.streamnest.xconnect

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.sin

/*
 * Xconnect X2: what the chat screens read and write. The screens only ever talk to [XcStore]; in X2 it is
 * [FakeXcStore] (made-up chats kept on the phone, sends go through the stand-in Xc.crypto / Xc.relay so the ticks move
 * like the real thing). X3 swaps in a store built on the real XcCrypto + XcRelay without touching the screens.
 */

enum class XcTick { Pending, Sent, Delivered, Read }

/** The message a reply points at, as the bubble shows it. */
data class XcQuote(val messageId: String, val who: String, val what: String)

/** [ratio]: width ÷ height, 0 = not known. */
data class XcPhoto(val file: String?, val label: String, val ratio: Float = 0f)

data class XcVoice(val durationMs: Long, val wave: List<Float>, val file: String?)

data class XcMessage(
    val id: String,
    val chatId: String,
    /** [XcStore.ME] for your own messages. */
    val from: String,
    val fromName: String,
    val at: Long,
    val text: String = "",
    val photo: XcPhoto? = null,
    val voice: XcVoice? = null,
    val reply: XcQuote? = null,
    /** emoji -> who reacted ([XcStore.ME] for you). */
    val reactions: Map<String, List<String>> = emptyMap(),
    val tick: XcTick = XcTick.Read,
    /** 0.9.33 (batch 2 B2): forwarded from another chat; starred by you; when it reached / was read by everyone (0 = not known). */
    val forwarded: Boolean = false,
    val starred: Boolean = false,
    val deliveredAt: Long = 0L,
    val readAt: Long = 0L,
    /** A view-once photo (opens once, then it is gone). */
    val viewOnce: Boolean = false,
    /** 0.9.49: changed after it was sent. */
    val edited: Boolean = false,
    /** 0.9.83 (C7): when it was changed (0 = not known). */
    val editedAt: Long = 0L,
    /** 0.9.83 (C9): pinned on top of the chat, when; 0 = not. */
    val pinnedAt: Long = 0L,
    /** 0.9.41: stays the same when a sent message gets its cloud id, so its bubble isn't drawn as a new one. */
    val key: String = id,
) {
    val mine get() = from == XcStore.ME
    /** One line for the chat list, a reply's quote or a notification. */
    fun summary(): String = when {
        voice != null -> "🎤 Voice message (${durationLabel(voice.durationMs)})"
        photo != null -> if (viewOnce) "① Photo" else if (text.isNotBlank()) "📷 $text" else "📷 Photo"
        else -> XcRich.short(text)
    }
}

data class XcChat(
    val id: String,
    val name: String,
    /** The other person's uid (1:1) or the group id: what the safety number is worked out from. */
    val peer: String,
    val color: Long,
    val group: Boolean = false,
    val online: Boolean = false,
    val favourite: Boolean = false,
    val verified: Boolean = false,
    val unread: Int = 0,
    val last: XcMessage? = null,
    /** Who is typing right now ("" = nobody). */
    val typing: String = "",
    val lastSeen: Long = 0L,
    /** 0.9.33 (batch 2 B2): kept at the top / out of the list / no notifications; chat wallpaper (0 = default);
     *  messages clear after this many hours (0 = kept). */
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val muted: Boolean = false,
    val wallpaper: Int = 0,
    val keepHours: Int = 0,
)

/** One row of the Calls tab. [code]: a Watch together room the call was about ("" = none). */
data class XcCall(
    val id: String, val name: String, val color: Long, val incoming: Boolean, val missed: Boolean, val video: Boolean,
    val at: Long, val title: String = "", val code: String = "", val chatId: String? = null,
    /** 0.9.37: the friend's uid for a real Xconnect call ("" = a Watch together ring or a made-up call). */
    val peer: String = "",
)

private val noCalls = kotlinx.coroutines.flow.MutableStateFlow<List<XcCall>>(emptyList())

interface XcStore {
    companion object { const val ME = "me"; /** A note from the chat itself ("… set messages to clear after 3 days"). */ const val SYSTEM = "system" }

    /** Every chat, newest first. */
    val chats: StateFlow<List<XcChat>>
    /** One chat's messages, oldest first. */
    fun messages(chatId: String): StateFlow<List<XcMessage>>

    suspend fun sendText(chatId: String, text: String, reply: XcQuote?)
    suspend fun sendPhoto(chatId: String, file: File, caption: String, reply: XcQuote?)
    suspend fun sendVoice(chatId: String, file: File, durationMs: Long, wave: List<Float>, reply: XcQuote?)
    /** 0.9.77: ordinary photos (they stay 24 hours) next to the ones that open once. */
    val keepsPhotos: Boolean get() = false
    suspend fun sendKept(chatId: String, file: File, reply: XcQuote?) = sendPhoto(chatId, file, "", reply)

    /** Adds your reaction, or takes it off if it is the one you already gave. One reaction per person. */
    fun react(chatId: String, messageId: String, emoji: String)
    fun opened(chatId: String)
    fun closed(chatId: String)
    fun toggleFavourite(chatId: String)
    fun markVerified(chatId: String)
    /** 60 digits, the same on both phones (from Xc.crypto). */
    fun safetyNumber(chatId: String): String

    // ── 0.9.33 (batch 2 B2): the rest of the WhatsApp-style chat. Defaults do nothing, so a store can skip any. ──
    /** Recent and missed calls, newest first. */
    val calls: StateFlow<List<XcCall>> get() = noCalls
    fun togglePin(chatId: String) {}
    fun toggleArchive(chatId: String) {}
    fun toggleMute(chatId: String) {}
    /** 0.9.84 (C): choose several chats in the list. */
    fun markRead(chatId: String) {}
    /** Deletes chats on this phone only (friends keep theirs; a new message brings a chat back). */
    fun deleteChats(ids: List<String>) {}
    fun toggleStar(chatId: String, messageId: String) {}
    /** 0.9.83 (C9): pin a message on top of the chat (also kept on this phone, XcPins). */
    fun pin(chatId: String, messageId: String, on: Boolean) {}
    /** Hides the message on this phone only. */
    fun deleteForMe(chatId: String, messageId: String) {}
    /** 0.9.49: your own messages can be changed or taken back for everyone in the chat. */
    val editable: Boolean get() = false
    fun edit(chatId: String, messageId: String, text: String) {}
    fun deleteForAll(chatId: String, messageIds: List<String>) {}
    /** Sends a copy of [m] to another chat; false = it can't be forwarded (the store says why). */
    suspend fun forward(toChatId: String, m: XcMessage): Boolean = false
    fun setWallpaper(chatId: String, index: Int) {}
    /** Disappearing messages: the choices (hours, 0 = off) this chat offers; empty = can't be changed. */
    fun keepChoices(chatId: String): List<Int> = listOf(0, 24, 168, 2160)
    suspend fun setDisappearing(chatId: String, hours: Int) {}
    /** The photo's file to show full screen (null = it couldn't be opened). */
    suspend fun photoFile(chatId: String, m: XcMessage): File? = m.photo?.file?.let(::File)
    /** The full-screen photo was closed (a view-once photo is then gone). */
    fun photoClosed(chatId: String, m: XcMessage) {}
    /** Voice notes can be sent in this store. */
    val voiceNotes: Boolean get() = true
    /** X3: you are (or stopped) typing in this chat; the store tells the other phone (sealed). */
    fun typing(chatId: String, typing: Boolean) {}
    /** End-to-end encrypted (safety numbers, the lock notice). False = the chats of the Watch together system. */
    val encrypted: Boolean get() = true
}

fun durationLabel(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "${s / 60}:${(s % 60).toString().padStart(2, '0')}" }

/** A waveform that looks like speech, for the made-up voice notes. */
fun fakeWave(seed: Int, n: Int = 32): List<Float> = List(n) { i -> (0.18f + 0.82f * abs(sin(i * 1.7 + seed)).toFloat() * (0.55f + 0.45f * abs(sin(i * 0.37 + seed * 2.0)).toFloat())).coerceIn(0.12f, 1f) }

/**
 * STAND-IN store for X2: made-up people (as in the preview), kept in memory on the phone. Your sends are "sealed" and
 * "sent" through Xc.crypto / Xc.relay (both stand-ins: nothing leaves the phone), and their receipts move the ticks.
 * A 1:1 chat answers with a short made-up reply so incoming bubbles, typing dots and unread counts can be tried.
 */
object FakeXcStore : XcStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val chatState = MutableStateFlow<List<XcChat>>(emptyList())
    private val msgs = HashMap<String, MutableStateFlow<List<XcMessage>>>()
    /** relay message id -> chat id, so receipts find their message. */
    private val sentIn = HashMap<String, String>()
    private var openChat: String? = null
    private var replyJob: Job? = null

    override val chats: StateFlow<List<XcChat>> = chatState.asStateFlow()

    init {
        seed()
        scope.launch {
            Xc.relay.events().collect { e ->
                if (e is XcEvent.Receipt) {
                    val chatId = synchronized(sentIn) { sentIn[e.messageId] } ?: return@collect
                    val tick = if (e.read) XcTick.Read else XcTick.Delivered
                    flowFor(chatId).update { l -> l.map { if (it.id == e.messageId && it.tick.ordinal < tick.ordinal) it.copy(tick = tick) else it } }
                    refresh(chatId)
                }
            }
        }
    }

    override fun messages(chatId: String): StateFlow<List<XcMessage>> = flowFor(chatId).asStateFlow()

    private fun flowFor(chatId: String) = synchronized(msgs) { msgs.getOrPut(chatId) { MutableStateFlow(emptyList()) } }

    private fun chat(chatId: String) = chatState.value.firstOrNull { it.id == chatId }

    private fun editChat(chatId: String, f: (XcChat) -> XcChat) = chatState.update { l -> l.map { if (it.id == chatId) f(it) else it } }

    /** Keeps the list row (last message, order) in step with the chat. */
    private fun refresh(chatId: String) {
        val last = flowFor(chatId).value.lastOrNull()
        chatState.update { l -> l.map { if (it.id == chatId) it.copy(last = last) else it }.sortedByDescending { it.last?.at ?: 0L } }
    }

    private fun quoteText(m: XcMessage) = XcQuote(m.id, if (m.mine) "You" else m.fromName, m.summary())

    private suspend fun send(chatId: String, m: XcMessage, payload: ByteArray) {
        flowFor(chatId).update { it + m }
        refresh(chatId)
        val c = chat(chatId)
        // Stand-in seal and relay: the same calls X3 makes, but nothing is encrypted and nothing leaves the phone.
        val sealed = if (c?.group == true) Xc.crypto.sealGroup(c.peer, payload) else Xc.crypto.seal(c?.peer ?: chatId, payload)
        val relayId = Xc.relay.send(c?.peer ?: chatId, "msg", sealed)
        synchronized(sentIn) { sentIn[relayId] = chatId }
        flowFor(chatId).update { l -> l.map { if (it.id == m.id) it.copy(id = relayId, tick = XcTick.Sent) else it } }
        refresh(chatId)
        if (c != null && !c.group) fakeAnswer(c)
    }

    override suspend fun sendText(chatId: String, text: String, reply: XcQuote?) {
        val m = XcMessage("local-${UUID.randomUUID()}", chatId, XcStore.ME, "You", System.currentTimeMillis(), text = text, reply = reply, tick = XcTick.Pending)
        send(chatId, m, text.toByteArray())
    }

    override suspend fun sendPhoto(chatId: String, file: File, caption: String, reply: XcQuote?) {
        val mb = file.length() / 1_048_576.0
        val m = XcMessage("local-${UUID.randomUUID()}", chatId, XcStore.ME, "You", System.currentTimeMillis(), text = caption,
            photo = XcPhoto(file.absolutePath, "HD · ${"%.1f".format(mb.coerceAtLeast(0.1))} MB"), reply = reply, tick = XcTick.Pending)
        send(chatId, m, ByteArray(0))
    }

    override suspend fun sendVoice(chatId: String, file: File, durationMs: Long, wave: List<Float>, reply: XcQuote?) {
        val m = XcMessage("local-${UUID.randomUUID()}", chatId, XcStore.ME, "You", System.currentTimeMillis(),
            voice = XcVoice(durationMs, wave, file.absolutePath), reply = reply, tick = XcTick.Pending)
        send(chatId, m, ByteArray(0))
    }

    override fun react(chatId: String, messageId: String, emoji: String) {
        flowFor(chatId).update { l ->
            l.map { m ->
                if (m.id != messageId) return@map m
                // 0.9.83 (C8): several kinds per person, each once; a second tap takes only that kind back.
                val had = m.reactions[emoji]?.contains(XcStore.ME) == true
                val who = m.reactions[emoji].orEmpty()
                m.copy(reactions = (m.reactions + (emoji to (if (had) who - XcStore.ME else who + XcStore.ME))).filterValues { it.isNotEmpty() })
            }
        }
    }

    override fun opened(chatId: String) {
        openChat = chatId
        editChat(chatId) { it.copy(unread = 0) }
        // As in the preview: Aarav is typing when you open the chat, then stops.
        val c = chat(chatId) ?: return
        if (c.online && !c.group) scope.launch {
            delay(400); editChat(chatId) { it.copy(typing = it.name) }
            delay(2600); editChat(chatId) { it.copy(typing = "") }
        }
    }

    override fun closed(chatId: String) { if (openChat == chatId) openChat = null }

    override fun toggleFavourite(chatId: String) = editChat(chatId) { it.copy(favourite = !it.favourite) }

    override fun markVerified(chatId: String) = editChat(chatId) { it.copy(verified = true) }

    override fun safetyNumber(chatId: String): String = Xc.crypto.safetyNumber(chat(chatId)?.peer ?: chatId)

    override fun togglePin(chatId: String) = editChat(chatId) { it.copy(pinned = !it.pinned) }
    override fun toggleArchive(chatId: String) = editChat(chatId) { it.copy(archived = !it.archived, pinned = false) }
    override fun toggleMute(chatId: String) = editChat(chatId) { it.copy(muted = !it.muted) }
    override fun toggleStar(chatId: String, messageId: String) = flowFor(chatId).update { l -> l.map { if (it.id == messageId) it.copy(starred = !it.starred) else it } }
    override fun deleteForMe(chatId: String, messageId: String) { flowFor(chatId).update { l -> l.filter { it.id != messageId } }; refresh(chatId) }
    override suspend fun forward(toChatId: String, m: XcMessage): Boolean {
        val c = XcMessage("local-${UUID.randomUUID()}", toChatId, XcStore.ME, "You", System.currentTimeMillis(), text = m.text, photo = m.photo, voice = m.voice,
            forwarded = true, tick = XcTick.Pending)
        send(toChatId, c, m.text.toByteArray())
        return true
    }
    override fun setWallpaper(chatId: String, index: Int) = editChat(chatId) { it.copy(wallpaper = index) }
    override suspend fun setDisappearing(chatId: String, hours: Int) = editChat(chatId) { it.copy(keepHours = hours) }

    private val callState = MutableStateFlow(run {
        val now = System.currentTimeMillis(); val min = 60_000L; val day = 86_400_000L
        listOf(
            XcCall("c1", "Aarav", 0xFFFFB46B, incoming = true, missed = false, video = true, at = now - 70 * min, chatId = "aarav"),
            XcCall("c2", "Movie night", 0xFFC7A6FF, incoming = false, missed = false, video = true, at = now - 3 * 60 * min, chatId = "movie"),
            XcCall("c3", "Meera", 0xFFFF9BD2, incoming = true, missed = true, video = false, at = now - day, chatId = "meera"),
            XcCall("c4", "Kabir", 0xFF7BE0FF, incoming = false, missed = false, video = false, at = now - 3 * day, chatId = "kabir"),
        )
    })
    override val calls: StateFlow<List<XcCall>> = callState.asStateFlow()

    private val answers = listOf("Haha nice 😄", "Okay, see you then!", "Sounds good 👍", "On my way", "Sending it now", "😂😂", "Perfect, thanks!")

    /** Made-up reply (stand-in only): they read it, type for a moment, then answer. */
    private fun fakeAnswer(c: XcChat) {
        replyJob?.cancel()
        replyJob = scope.launch {
            delay(2400)
            editChat(c.id) { it.copy(typing = it.name, online = true) }
            delay(1800)
            editChat(c.id) { it.copy(typing = "") }
            val m = XcMessage("in-${UUID.randomUUID()}", c.id, c.peer, c.name, System.currentTimeMillis(), text = answers.random())
            flowFor(c.id).update { it + m }
            if (openChat != c.id) editChat(c.id) { it.copy(unread = it.unread + 1) }
            refresh(c.id)
        }
    }

    // ───────── Made-up chats (names and lines from the approved preview) ─────────

    private fun seed() {
        val now = System.currentTimeMillis()
        val min = 60_000L; val day = 86_400_000L
        fun them(chat: String, who: String, name: String, at: Long, text: String = "", photo: XcPhoto? = null, voice: XcVoice? = null, reply: XcQuote? = null) =
            XcMessage("seed-${UUID.randomUUID()}", chat, who, name, at, text, photo, voice, reply)
        fun mine(chat: String, at: Long, text: String = "", tick: XcTick = XcTick.Read, reply: XcQuote? = null, reactions: Map<String, List<String>> = emptyMap(), voice: XcVoice? = null) =
            XcMessage("seed-${UUID.randomUUID()}", chat, XcStore.ME, "You", at, text, null, voice, reply, reactions, tick)

        // Aarav: everything the preview's chat shows.
        val a = "aarav"
        val poster = them(a, "u-aarav", "Aarav", now - 5 * min, "Poster for tonight", photo = XcPhoto(null, "HD · 2.1 MB"))
        val aarav = listOf(
            them(a, "u-aarav", "Aarav", now - day - 70 * min, "Did you finish the series?"),
            mine(a, now - day - 66 * min, "Two episodes left 😅"),
            mine(a, now - day - 65 * min, "No spoilers please"),
            them(a, "u-aarav", "Aarav", now - 8 * min, "Are we still on for the movie tonight? 🎬"),
            mine(a, now - 7 * min, "Yes! Starting at 10, I'll send the room link"),
            poster,
            mine(a, now - 4 * min, "Looks great 🔥", reply = quoteText(poster), reactions = mapOf("❤️" to listOf("u-aarav"))),
            them(a, "u-aarav", "Aarav", now - 3 * min, voice = XcVoice(14_000, fakeWave(3), null)),
        )
        val movie = "movie"
        val movieNight = listOf(
            them(movie, "u-kabir", "Kabir", now - 50 * min, "10 pm works for me"),
            mine(movie, now - 45 * min, "Same, I'll host"),
            them(movie, "u-meera", "Meera", now - 20 * min, "I'm bringing snacks"),
        )
        val meera = listOf(
            mine("meera", now - 3 * 60 * min, "Did you get home okay?"),
            them("meera", "u-meera", "Meera", now - 2 * 60 * min, voice = XcVoice(22_000, fakeWave(7), null)),
        )
        val kabir = listOf(
            them("kabir", "u-kabir", "Kabir", now - day - 3 * 60 * min, "Look what I found"),
            them("kabir", "u-kabir", "Kabir", now - day - 3 * 60 * min + min, photo = XcPhoto(null, "HD · 1.4 MB")),
        )
        val riya = listOf(
            them("riya", "u-riya", "Riya", now - day - 5 * 60 * min, "Lunch tomorrow?"),
            mine("riya", now - day - 4 * 60 * min, "See you tomorrow", tick = XcTick.Delivered),
        )
        val dev = emptyList<XcMessage>()

        val lists = mapOf(a to aarav, movie to movieNight, "meera" to meera, "kabir" to kabir, "riya" to riya, "dev" to dev)
        lists.forEach { (id, l) -> flowFor(id).value = l }
        chatState.value = listOf(
            XcChat(a, "Aarav", "u-aarav", 0xFFFFB46B, online = true, favourite = true, unread = 2),
            XcChat(movie, "Movie night", "g-movie", 0xFFC7A6FF, group = true, unread = 1),
            XcChat("meera", "Meera", "u-meera", 0xFFFF9BD2, online = true, favourite = true),
            XcChat("kabir", "Kabir", "u-kabir", 0xFF7BE0FF, lastSeen = now - 40 * min),
            XcChat("riya", "Riya", "u-riya", 0xFFB9F27C, lastSeen = now - 3 * 60 * min),
            XcChat("dev", "Dev", "u-dev", 0xFFFFE07A, lastSeen = now - 2 * day),
        ).map { it.copy(last = lists[it.id]?.lastOrNull()) }.sortedByDescending { it.last?.at ?: 0L }
    }
}
