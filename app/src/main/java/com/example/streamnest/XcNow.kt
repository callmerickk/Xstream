package com.example.streamnest

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * "Right now" (0.9.76): what your friends are watching or listening to. You only tell yours when you turned it on (off
 * for everyone until then), only to your friends, and it is never kept anywhere: a small note in their inbox that their
 * phone takes out and forgets after 12 minutes.
 */
object XcNow {
    class Entry(val uid: String, val name: String, val song: Boolean, val id: String, val title: String, val by: String, val at: Long)
    private const val LIFE = 12 * 60_000L
    val list = MutableStateFlow<List<Entry>>(emptyList())
    val changed = MutableStateFlow(0)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var app: Context? = null
    private var turn = 0
    private val film = MutableStateFlow<Triple<String, String, String>?>(null)
    private var job: Job? = null
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("xcSurf", Context.MODE_PRIVATE)
    fun sharing(ctx: Context) = sp(ctx).getBoolean("now", false)
    fun asked(ctx: Context) = sp(ctx).getBoolean("nowAsked", false)
    fun setSharing(ctx: Context, on: Boolean) {
        sp(ctx).edit().putBoolean("now", on).putBoolean("nowAsked", true).apply(); changed.value++
        if (on) start(ctx) else { job?.cancel(); job = null; if (told) io.launch { told = false; tell(null) } }
    }
    @Volatile private var told = false

    /** The film or episode on the screen (null = none). */
    fun film(key: String?, title: String) { film.value = key?.takeIf { it.startsWith("tt") }?.let { Triple("f", it.substringBefore(':'), title.take(80)) } }

    /** Watches what plays on this phone, only while you share it. */
    @Synchronized fun start(ctx: Context) {
        app = ctx.applicationContext
        if (!Feature.xconnect || !sharing(ctx) || job?.isActive == true) return
        job = io.launch {
            val song = MusicPlayer.now.map { n -> n.track?.takeIf { n.playing && it.id.startsWith("yt:") }?.let { Triple("s", it.id.removePrefix("yt:"), it.title.take(80) + "\n" + it.artist.take(60)) } }
            kotlinx.coroutines.flow.combine(song, film) { s, f -> f ?: s }.distinctUntilChanged().collectLatest { w ->
                if (w == null) { delay(20_000); if (told) { told = false; tell(null) }; return@collectLatest }
                delay(15_000)   // skipping through songs tells nobody anything
                while (isActive) { told = true; tell(w); delay(9 * 60_000L) }
            }
        }
    }

    private suspend fun tell(w: Triple<String, String, String>?) {
        val me = Social.me; if (me.isBlank()) return
        if (Social.friends.value.isEmpty()) runCatching { Social.refresh() }
        turn = (turn + 1) % 3   // a few places in turn, so it never piles up in the inbox of a phone that is off
        val m = SocialMsg(t = "now", from = me, fromName = Social.myName, item = w?.let { "${it.first}:${it.second}" }.orEmpty(), title = w?.third?.substringBefore('\n').orEmpty(), plan = w?.third?.substringAfter('\n', "").orEmpty(), sent = System.currentTimeMillis())
        val body = Api.json.encodeToJsonElement(SocialMsg.serializer(), m)
        Social.friends.value.take(12).forEach { p -> Social.send("PUT", "inbox/${p.uid}/now_${me}_$turn", body, quiet = true) }
    }

    private val id = Regex("""s:[\w-]{11}|f:tt\d{5,10}""")
    fun heard(m: SocialMsg) {
        if (!Social.isFriend(m.from)) return
        val old = list.value.filter { it.uid != m.from && System.currentTimeMillis() - it.at < LIFE }
        val fresh = kotlin.math.abs(System.currentTimeMillis() - m.sent) < LIFE
        list.value = if (!fresh || !id.matches(m.item)) old else listOf(Entry(m.from, m.fromName.ifBlank { "Friend" }, m.item[0] == 's', m.item.drop(2), m.title.take(80), m.plan.take(60), System.currentTimeMillis())) + old
    }
    fun tidy() { val l = list.value.filter { System.currentTimeMillis() - it.at < LIFE }; if (l.size != list.value.size) list.value = l }
    fun of(l: List<Entry>, uid: String): Entry? = l.firstOrNull { it.uid == uid }
}

/** Tells [XcNow] about the film in the player. */
@androidx.compose.runtime.Composable
internal fun XcNowFilm(on: Boolean, key: String?, title: String) {
    androidx.compose.runtime.LaunchedEffect(on, key) { XcNow.film(key.takeIf { on }, title) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { XcNow.film(null, "") } }
}
