package com.example.streamnest
import com.example.streamnest.xconnect.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.*
/** Emulator check only. */
object DemoStore : XcStore {
    private val T get() = System.currentTimeMillis()
    private val w = List(32) { (0.2f + 0.8f * kotlin.math.abs(kotlin.math.sin(it * 1.7f))).coerceIn(0f, 1f) }
    private var n = 0
    private fun m(chat: String, from: String, ago: Int, text: String = "", voice: XcVoice? = null, photo: XcPhoto? = null, reply: XcQuote? = null, re: Map<String, List<String>> = emptyMap()) =
        XcMessage("d${n++}", chat, from, if (from == "me") "You" else from.replaceFirstChar { it.uppercase() }, T - ago * 60_000L, text, photo, voice, reply, re, viewOnce = photo?.label?.startsWith("View once") == true)
    private val data = HashMap<String, MutableStateFlow<List<XcMessage>>>().apply {
        put("a", MutableStateFlow(listOf(m("a", "meera", 40, "Aaj phir baarish"), m("a", "meera", 39, "Chhat pe aa gayi main"), m("a", "me", 34, "Uff, kitna sundar! Ruko, iske liye ek gaana hai", re = mapOf("❤️" to listOf("meera"))), m("a", "me", 33, XcRich.song("dQw4w9WgXcQ", "Naav", "Coral Room")),
            m("a", "meera", 31, voice = XcVoice(14_000, w, null)), m("a", "meera", 30, photo = XcPhoto(null, "View once · tap to open"), text = ""), m("a", "meera", 28, XcRich.film("movie", "tt1254207", "Big Buck Bunny (2008)")),
            m("a", "meera", 26, XcRich.poll("Film kab dekhein?", listOf("Aaj raat 9 baje", "Kal shaam")), re = mapOf(XcRich.votes[0] to listOf("meera", "kabir"), XcRich.votes[1] to listOf("me"))), m("a", "me", 20, XcRich.sticker(xcStickers[0].id, "x")), m("a", "me", 12, "Haan, ginger wali", reply = XcQuote("d0", "Meera", "Aaj phir baarish")), m("a", "meera", 10, "Baarish mein chai, abhi?"))))
        put("a", MutableStateFlow(get("a")!!.value + listOf(m("a", "meera", 3, XcRich.file("A".repeat(32), "B".repeat(43), 2_400_000, "trip-plan.pdf", T + 23 * 3_600_000L)), m("a", "me", 2, XcRich.file("C".repeat(32), "D".repeat(43), 812_000, "tickets.zip", T - 60_000L))))); put("b", MutableStateFlow(listOf(m("b", "kabir", 90, "Sat 9 pm, sab free?")))); put("c", MutableStateFlow(listOf(m("c", "tara", 200, voice = XcVoice(9_000, w, null)))))
        put("g", MutableStateFlow(listOf(m("g", "kabir", 60, "Scooter ya gaadi?"), m("g", "me", 50, "Friday! Subah beach pe honge"), m("g", "tara", 45, "Tickets ho gayi!"))))
        for (x in listOf("d", "e", "f", "h")) put(x, MutableStateFlow(listOf(m(x, "me", 2000, "See you there"))))
    }
    private fun c(id: String, name: String, col: Long, un: Int = 0, pin: Boolean = false, g: Boolean = false, on: Boolean = false, ty: String = "", fav: Boolean = false, arch: Boolean = false) = XcChat(id, name, "u$id", col, group = g, pinned = pin, unread = un, online = on, typing = ty, favourite = fav, archived = arch, last = data[id]!!.value.last())
    private val list = MutableStateFlow(listOf(c("a", "Meera", 0xFFFF9BD2, 2, true, on = true), c("b", "Kabir", 0xFFFFB46B, 1, true), c("c", "Tara", 0xFF2EE6C5, 0, true, ty = "Tara"), c("g", "Goa gang", 0xFF7BE0FF, 4, g = true), c("d", "Zoya", 0xFFC7A6FF, fav = true), c("e", "Dev", 0xFFFF8A80), c("f", "Anya", 0xFF7BE0FF), c("h", "Rohan", 0xFFFFE07A, arch = true)))
    override val chats: StateFlow<List<XcChat>> = list
    override fun messages(chatId: String): StateFlow<List<XcMessage>> = data[chatId]!!
    private fun up(id: String, f: (XcChat) -> XcChat) { list.value = list.value.map { if (it.id == id) f(it) else it } }
    override suspend fun sendText(chatId: String, text: String, reply: XcQuote?) { data[chatId]!!.value += m(chatId, "me", 0, text, reply = reply); up(chatId) { it.copy(typing = "Meera") }; CoroutineScope(Dispatchers.Main).launch { delay(2500); up(chatId) { it.copy(typing = "") }; data[chatId]!!.value += m(chatId, "meera", 0, "Haha, pakka!") } }
    override suspend fun sendPhoto(chatId: String, file: java.io.File, caption: String, reply: XcQuote?) {}
    override suspend fun sendVoice(chatId: String, file: java.io.File, durationMs: Long, wave: List<Float>, reply: XcQuote?) {}
    override fun react(chatId: String, messageId: String, emoji: String) { data[chatId]!!.value = data[chatId]!!.value.map { if (it.id != messageId) it else it.copy(reactions = it.reactions.let { r -> val had = r[emoji]?.contains("me") == true; (r + (emoji to (if (had) r[emoji].orEmpty() - "me" else r[emoji].orEmpty() + "me"))).filterValues { v -> v.isNotEmpty() } }) } }
    override fun pin(chatId: String, messageId: String, on: Boolean) { data[chatId]!!.value = data[chatId]!!.value.map { if (it.id == messageId) it.copy(pinnedAt = if (on) T else 0L) else if (on) it.copy(pinnedAt = 0L) else it } }
    override fun edit(chatId: String, messageId: String, text: String) { data[chatId]!!.value = data[chatId]!!.value.map { if (it.id == messageId) it.copy(text = text, edited = true, editedAt = T) else it } }
    override fun opened(chatId: String) { up(chatId) { it.copy(unread = 0) } }
    override fun closed(chatId: String) {}
    override fun toggleFavourite(chatId: String) = up(chatId) { it.copy(favourite = !it.favourite) }
    override fun togglePin(chatId: String) = up(chatId) { it.copy(pinned = !it.pinned) }
    override fun toggleMute(chatId: String) = up(chatId) { it.copy(muted = !it.muted) }
    override fun toggleArchive(chatId: String) = up(chatId) { it.copy(archived = !it.archived) }
    override fun markVerified(chatId: String) {}
    override fun safetyNumber(chatId: String) = "1".repeat(60)
    override val editable get() = true
    override val encrypted get() = false
    override val voiceNotes get() = true
    override val keepsPhotos get() = true
    override suspend fun sendKept(chatId: String, file: java.io.File, reply: XcQuote?) { data[chatId]!!.value += m(chatId, "me", 0, photo = XcPhoto(file.path, "23 h left", 0.75f)) }
    fun pic(ctx: android.content.Context) { val f = java.io.File(ctx.cacheDir, "t.jpg"); val b = android.graphics.Bitmap.createBitmap(900, 1200, android.graphics.Bitmap.Config.ARGB_8888); android.graphics.Canvas(b).apply { drawColor(0xFF3377AA.toInt()); drawCircle(450f, 400f, 200f, android.graphics.Paint().apply { color = 0xFFFFDD88.toInt() }) }; f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }; kotlinx.coroutines.MainScope().launch { sendKept("a", f, null) } }
    fun now() { XcNow.list.value = listOf(XcNow.Entry("ua", "Meera", true, "dQw4w9WgXcQ", "Naav", "Coral Room", T), XcNow.Entry("ub", "Kabir", false, "tt1254207", "Big Buck Bunny", "", T)) }
}
