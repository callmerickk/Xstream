package com.example.streamnest

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.withLink
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ───────────── state ─────────────

/**
 * 0.9.78: what Xpress has loaded (every list and where it was left, and the tab) while the app runs, so switching
 * away from the Xpress tab and back finds the same lists and places. One profile at a time. The player is NOT kept:
 * it is released when the page is left, as before.
 */
internal object XpKeep {
    val scope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    private var pid: String? = null
    val feeds = HashMap<String, Feed>()
    var tab = 0
    /** When the page was left: after half an hour the lists are asked for again. */
    var leftAt = 0L
    fun of(profileId: String): XpKeep { if (pid != profileId || (leftAt > 0 && System.currentTimeMillis() - leftAt > 30 * 60_000L)) { feeds.clear(); tab = 0; pid = profileId }; return this }
}

/** One scrolling list and what it has loaded; it outlives its screen, so Back returns to the same place. */
internal class Feed(private val scope: CoroutineScope, private val first: suspend () -> XpPage?, private val moreOf: suspend (String) -> XpPage?) {
    val list = LazyListState()
    var items by mutableStateOf<List<XpItem>>(emptyList()); private set
    var title by mutableStateOf(""); private set
    var avatar by mutableStateOf(""); private set
    var sorts by mutableStateOf<List<Pair<String, String>>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set
    var loaded by mutableStateOf(false); private set
    /** 0.9.82: the last saved page is showing until the new one comes. */
    private var seeded = false
    private var next: String? = null
    private var emptyPages = 0
    private var job: kotlinx.coroutines.Job? = null

    fun start() { if (!loaded && !loading) reload() }
    fun reload() {
        if (loading) return
        loading = true; failed = false
        job = scope.launch {
            val p = first()
            loading = false
            if (p == null) { failed = true; return@launch }
            // The saved page stays when you already scroll in it; otherwise the new one takes its place.
            if (!seeded || list.firstVisibleItemIndex <= 1) items = p.items
            seeded = false; next = p.next; title = p.title; avatar = p.avatar; sorts = p.sorts; loaded = true; emptyPages = 0
        }
    }
    fun more() {
        val t = next ?: return
        if (loading) return
        loading = true
        job = scope.launch {
            val p = moreOf(t)
            loading = false
            if (p == null) return@launch   // asked again at the next scroll
            val have = items.mapTo(HashSet()) { it.kind.name + it.id }
            val fresh = p.items.filter { have.add(it.kind.name + it.id) }
            emptyPages = if (fresh.isEmpty()) emptyPages + 1 else 0
            next = if (emptyPages >= 3) null else p.next
            items = items + fresh
        }
    }
    val hasMore get() = next != null
    /** Pulled down: the first page again, whatever was loading; the old page stays until the new one is here. */
    suspend fun refresh() { job?.cancel(); loading = false; reload(); job?.join(); if (failed && items.isNotEmpty()) { failed = false; Snack.show("Couldn't load. Check your internet.") } else list.scrollToItem(0) }
    fun insertAfter(id: String?, v: XpItem) { val l = items.filter { it.id != v.id }; val i = l.indexOfFirst { it.id == id }; items = l.take(i + 1) + v + l.drop(i + 1) }
    fun fill(list: List<XpItem>, name: String) { items = list; title = name; loaded = true }
    /** 0.9.82: the last saved page, shown at once; the new one is still asked for. */
    fun seed(list: List<XpItem>) { if (items.isEmpty() && list.isNotEmpty()) { items = list; seeded = true } }
    /** "Try again" while it still loads: asks once more from the start. */
    fun again() { job?.cancel(); loading = false; reload() }
}

internal sealed interface XpRoute {
    data class Search(val q: String) : XpRoute
    data class Channel(val id: String, val name: String) : XpRoute
    data class Playlist(val id: String, val name: String) : XpRoute
    data object Find : XpRoute
    data object Going : XpRoute
    data class Shorts(val from: XpItem) : XpRoute
    data object SignIn : XpRoute
}

@Stable
internal class XpState(ctx: android.content.Context, val scope: CoroutineScope, val store: XpressStore, val play: XpressPlayer, private val kept: XpKeep? = null) {
    var tab by mutableIntStateOf(kept?.tab ?: 0)
    val pages = mutableStateListOf<XpRoute>()
    private var bigNow by mutableStateOf(false)
    /** The video page is open (false + a video = small player). Setting it springs the picture there. */
    var big: Boolean get() = bigNow; set(v) { if (v != bigNow || page.targetValue != (if (v) 1f else 0f)) show(v) }
    var full by mutableStateOf(false)
    /** 0.9.81: the picture stands in a film's page (a trailer), not on Xpress' own video page: [shut] puts it away. */
    var shut: (() -> Unit)? = null
    /** The controls are on the picture now. */
    var controls by mutableStateOf(false)
    var locked by mutableStateOf(false)
    /** The system's small window (picture in picture) is showing the video. */
    var pip by mutableStateOf(false)
    /** 0 = small player, 1 = video page; between = under the finger. */
    val page = Animatable(0f)
    /** Full screen being pulled down (above 0) or the page's picture being pulled up into it (below 0). */
    val lift = Animatable(0f)
    /** Up next over a full screen video: 0 = away, 1 = open. */
    val tray = Animatable(0f)
    /** The small player: a floating box. [sink] = how far it has faded away (1 = gone). */
    val box = XpBox(scope, ctx)
    val sink = Animatable(0f)
    fun sinkAlpha() = (1f - sink.value - (if (big) 0f else box.over() * 0.5f)).coerceIn(0f, 1f)
/** Takes the floating box away: [v] = thrown down with that speed, null = it fades where it is. */
    fun closeSmall(v: Float?) { scope.launch { if (v == null) sink.animateTo(1f, xpSpring(0.26f, 1f)) else box.fall(v); play.close(); sink.snapTo(0f); box.back() } }
    /** Brightness set by hand in full screen; null = Xstream's starting brightness. */
    var bright: Float? = null
    var startBright: () -> Float? = { null }
    val zoom = XpZoom()
    val panel = Morph(scope)
    /** The poster being held, with its options. */
    val hold = XpHold(scope)
    val shortInfo = mutableStateMapOf<String, XpShort>()
    /** Where each Shorts feed was left ("" = the tab). */
    val shortAt = HashMap<String, Int>()
    fun shorts(from: XpItem?): Feed = feed("shorts:${from?.id.orEmpty()}", moreOf = { t -> fresh(if (t.startsWith("seed|")) XpressApi.shorts(XpItem(XpKind.SHORT, t.substringAfter('|'), "")) else XpressApi.moreShorts(t), null) }) { fresh(XpressApi.shorts(from), from) }
    /** Only Shorts never shown on this profile; asks further until there are some. */
    private suspend fun fresh(first: XpPage?, keep: XpItem?): XpPage? {
        var p = first ?: return null
        val out = LinkedHashMap<String, XpItem>()
        var n = 0
        while (true) {
            p.items.forEach { if (it.id == keep?.id || (store.shortNew(it.id) && it.id !in store.hidden.value)) out.putIfAbsent(it.id, it) }
            val t = p.next
            if (out.size >= 4 || t == null || n++ >= 6) return XpPage(out.values.toList(), t ?: out.keys.lastOrNull()?.let { "seed|$it" })
            p = XpressApi.moreShorts(t) ?: return XpPage(out.values.toList(), t)
        }
    }
    fun queueNext(v: XpItem) {
        val now = play.item ?: return
        val q = queue
        if (q == null || q.items.none { it.id == now.id }) { queue = feedOf("Up next", listOf(now, v)); queueName = "Up next" } else q.insertAfter(now.id, v)
        Snack.show("Plays next")
    }
    fun goChannel(v: XpItem) {
        val known = v.channelId.ifEmpty { shortInfo[v.id]?.channelId.orEmpty() }
        if (known.isNotEmpty()) { toChannel(known, v.channel.ifEmpty { shortInfo[v.id]?.channel.orEmpty() }); return }
        scope.launch {
            val who = if (v.kind == XpKind.SHORT) XpressApi.short(v.id)?.let { shortInfo[v.id] = it; it.channelId to it.channel } else XpressApi.info(v.id)?.let { it.channelId to it.channel }
            if (who == null || who.first.isEmpty()) Snack.show("Couldn't open the channel. Try again.") else toChannel(who.first, who.second)
        }
    }
    private fun toChannel(id: String, name: String) { if ((pages.lastOrNull() as? XpRoute.Channel)?.id == id) { big = false; full = false } else go(XpRoute.Channel(id, name)) }
    fun saveLater(v: XpItem) { scope.launch { Snack.show(if (XpressApi.watchLater(v.id)) "Saved to Watch later" else "YouTube didn't save it. Try again later.") } }
    /** Counts the pulls on Home: without an account each one mixes other topics. */
    var turn = 0
    private var style by mutableStateOf(store.subStyle())
    var subStyle: SubStyle get() = style; set(v) { style = v; store.subStyle(v) }
    var deckAt by mutableIntStateOf(0)
    /** What the video page knows about the video playing now. */
    var info by mutableStateOf<XpInfo?>(null)
    var infoTried by mutableStateOf(false)

    fun show(open: Boolean, speed: Float = 0f) {
        bigNow = open
        if (!open) { full = false; panel.close() }
        scope.launch { page.animateTo(if (open) 1f else 0f, xpSpring(0.40f, 0.85f), speed) }
    }
    // 0.9.78: kept between visits (XpKeep), loading in a scope that outlives the page.
    private val feeds = kept?.feeds ?: HashMap()
    private val feedScope = kept?.scope ?: scope
    /** Channels already looked up. */
    val channels = mutableStateMapOf<String, XpChannel>()

    fun feed(key: String, moreOf: suspend (String) -> XpPage? = { XpressApi.more(it) }, first: suspend () -> XpPage?): Feed = feeds.getOrPut(key) { Feed(feedScope, first, moreOf) }
    fun forget() { feeds.clear(); channels.clear(); shortAt.clear() }
    /** A finished list (a shuffled playlist). */
    fun feedOf(title: String, items: List<XpItem>): Feed = Feed(scope, { XpPage(items, null, title) }, { null }).also { it.fill(items, title) }

    /** The mix or playlist being played: its videos follow each other by themselves. */
    var queue by mutableStateOf<Feed?>(null); private set
    var queueName by mutableStateOf(""); private set
    fun openFrom(f: Feed, name: String, v: XpItem) { open(v); if (v.kind == XpKind.VIDEO) { queue = f; queueName = name } }
    fun upNext(): XpItem? { val l = queue?.items ?: return null; val i = l.indexOfFirst { it.id == play.item?.id }; return if (i < 0) null else l.drop(i + 1).firstOrNull { it.kind == XpKind.VIDEO } }
    // ── what comes after this video ──
    private var auto by mutableStateOf(store.autoplay)
    var autoplay: Boolean get() = auto; set(v) { auto = v; store.autoplay = v; if (!v) cancelNext() }
    private var behind by mutableStateOf(store.background)
    var background: Boolean get() = behind; set(v) { behind = v; store.background = v; if (!v) XpressService.hide() }
    private var window by mutableStateOf(store.smallWindow)
    /** Leaving the app with a video playing: the phone's small window. */
    var smallWindow: Boolean get() = window; set(v) { window = v; store.smallWindow = v }
    /** Starts by itself in [nextIn] seconds. */
    var nextUp by mutableStateOf<XpItem?>(null); private set
    var nextIn by mutableIntStateOf(0); private set
    private var nextJob: kotlinx.coroutines.Job? = null
    /** Played one after another in this visit: Autoplay never goes round in circles, and Back knows the way. */
    private val played = ArrayList<XpItem>()
    private var infoJob: kotlinx.coroutines.Job? = null
    var visible = true
    fun cancelNext() { nextJob?.cancel(); nextUp = null }
    private fun following(): XpItem? = upNext() ?: nextList().let { l -> l.firstOrNull { n -> !n.live && played.none { it.id == n.id } && n.id !in store.hidden.value && n.channelId !in store.hidden.value } }
    /** The next video now (the button, headphones, the media card). */
    fun next() { cancelNext(); if (upNext() != null) playNext() else following()?.let { play.open(it) } }
    fun previous() { if (play.nowMs() > 5_000 || played.size < 2) play.seekTo(0) else { cancelNext(); played.removeAt(played.lastIndex); play.open(played.last()) } }
    fun opened(v: XpItem) {
        cancelNext(); info = null; infoTried = false; infoJob?.cancel()
        if (v.kind != XpKind.VIDEO) { XpressService.hide(); return }
        if (played.lastOrNull()?.id != v.id) { played += v; if (played.size > 100) played.removeAt(0) }
        infoJob = scope.launch { val i = XpressApi.info(v.id); if (play.item?.id == v.id) { info = i; infoTried = true } }
    }
    fun over() {
        val v = play.item ?: return
        if (v.kind != XpKind.VIDEO || v.live || (!auto && queue == null)) return
        nextJob?.cancel()
        nextJob = scope.launch {
            infoJob?.join()
            val n = following() ?: return@launch
            if (visible && !pip) { nextUp = n; for (s in (if (queue != null) 2 else 5) downTo 1) { nextIn = s; delay(1_000) }; nextUp = null }
            if (play.item?.id == v.id && play.ended) { ActLog.add("XPRESS", "next by itself${if (visible) "" else " (in the background)"}"); if (upNext() != null) playNext() else play.open(n) }
        }
    }

    fun playNext() { val n = upNext() ?: return; play.open(n); queue?.let { q -> if (q.items.size - q.items.indexOfFirst { it.id == n.id } < 5) q.more() } }

    /** After this video: the rest of the mix or playlist, else what YouTube puts beside the video. */
    fun nextList(): List<XpItem> {
        val q = queue?.items
        if (q != null) { val i = q.indexOfFirst { it.id == play.item?.id }; return q.drop(i + 1).filter { it.kind == XpKind.VIDEO }.take(30) }
        return info?.related.orEmpty().filter { it.kind == XpKind.VIDEO }
    }
    fun playFrom(v: XpItem) { val q = queue; if (q != null && q.items.any { it.id == v.id }) { openFrom(q, queueName, v); if (q.items.size - q.items.indexOfFirst { it.id == v.id } < 5) q.more() } else open(v) }

    fun open(v: XpItem) {
        if (v.kind == XpKind.VIDEO || v.kind == XpKind.SHORT) queue = null
        when (v.kind) {
            XpKind.CHANNEL -> go(XpRoute.Channel(v.id, v.title))
            XpKind.PLAYLIST -> go(XpRoute.Playlist(v.id, v.title))
            XpKind.POST -> v.link?.let { open(it) }
            XpKind.SHORT -> go(XpRoute.Shorts(v))
            else -> { play.open(v); big = true }
        }
    }
    fun go(p: XpRoute) { if (pages.lastOrNull() != p) pages.add(p); big = false; full = false }
    fun watchedChannels(): List<String> = store.seen.value.map { it.item.channel }.filter { it.isNotBlank() }.distinct()

    fun home(topic: String): Feed = if (topic == "All") feeds["home"] ?: feed("home", moreOf = { t -> if (t.startsWith("mix|")) XpressApi.mix(t.substringAfter('|').toInt(), watchedChannels(), turn) else XpressApi.more(t) }) {
        // Signed in: the account's own Home. If YouTube sends nothing, the mix.
        ((if (MusicAccount.activeCookie() != null) XpressApi.browse("FEwhat_to_watch")?.takeIf { it.items.isNotEmpty() } else null) ?: XpressApi.mix(0, watchedChannels(), turn))
            ?.also { p -> if (p.items.isNotEmpty()) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { store.saveHome(p.items) } }
    }.also { f -> feedScope.launch { val l = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { store.savedHome() }; f.seed(l) } } else feed("topic:$topic") { if (topic == "Live") XpressApi.search("live now", XpressApi.LIVE) else XpressApi.weekTop(topic.lowercase()) }
}

// ───────────── the app ─────────────

@Composable
fun XpressApp(profileId: String, profileName: String, vm: AppViewModel?, start: XpItem? = null, onStarted: () -> Unit = {}, onSwitch: (() -> Unit)? = null, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // 0.9.78: the account already read for this profile = ready at once (no empty page on every visit to the tab).
    var ready by remember(profileId) { mutableStateOf(MusicAccount.activeId == profileId) }
    LaunchedEffect(profileId) { if (MusicAccount.activeId != profileId) MusicAccount.use(ctx.applicationContext, profileId); ready = true }
    if (!ready) { Box(Modifier.fillMaxSize().background(XpBg)); return }
    // Only the tab in Xstream: Xpress's own window has lists of its own (two windows must not share one list).
    val kept = remember(profileId) { if (onSwitch == null) XpKeep.of(profileId) else null }
    DisposableEffect(kept) { onDispose { kept?.leftAt = System.currentTimeMillis() } }
    val st = remember(profileId) { XpressStore(ctx.applicationContext, profileId).let { XpState(ctx.applicationContext, scope, it, XpressPlayer(ctx.applicationContext, scope, it), kept) } }
    LaunchedEffect(st) { snapshotFlow { st.tab }.collect { kept?.tab = it } }
    DisposableEffect(st) {
        // Playing on in the background: the phone's media card drives the same player.
        val act = generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()
        val session = runCatching { xpressSession(ctx.applicationContext, st.play.player, act?.javaClass ?: XpressActivity::class.java, { st.next() }, { st.previous() }) }.onFailure { ActLog.add("XPRESS", "media card: ${it.message?.take(80)}") }.getOrNull()
        st.play.onOpen = { st.opened(it) }
        st.play.onEnd = { st.over() }
        st.play.onClose = { st.cancelNext(); XpressService.hide() }
        st.play.onPlaying = { if (session != null && st.background && st.play.web == null && st.play.item?.kind == XpKind.VIDEO) XpressService.show(ctx.applicationContext, session) }
        onDispose { XpressPip.prepare(act, false, 1.78f, null); XpressService.hide(); session?.release(); st.play.release() }
    }
    LaunchedEffect(start) { if (start != null) { st.open(start); onStarted() } }   // a video tapped on the profile page
    // Minimised or screen off: a video goes on with its sound. A Short, the backup player and a closed small window stop.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, st) {
        val o = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) {
                st.visible = false
                // In the small window: the screen went off = go on with the sound; the window was closed = stop.
                val awake = (ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager).isInteractive
                val go = st.background && (!XpressPip.on.value || !awake) && st.play.web == null && st.play.item?.kind == XpKind.VIDEO && (st.play.playing || st.play.loading || st.play.ended)
                if (go) st.play.away(true) else st.play.pause()
            } else if (e == Lifecycle.Event.ON_START) { st.visible = true; st.play.away(false) }
        }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    val act = ctx as? Activity
    LaunchedEffect(st.full) {
        act ?: return@LaunchedEffect
        act.requestedOrientation = if (st.full && st.play.shape > 1f) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        WindowCompat.getInsetsController(act.window, act.window.decorView).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (st.full) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
        }
    }
    val view = LocalView.current
    KeepScreenOn(st.play.playing)
    LaunchedEffect(st.play.playing) { view.keepScreenOn = st.play.playing }
    // 0.9.78: leaving the page (another tab) never leaves the screen kept awake.
    DisposableEffect(view) { onDispose { view.keepScreenOn = false } }
    // ONE picture surface, moved between the watch page, the mini player and Shorts without a reload.
    val surface = remember(st) { movableContentOf { XpSurface(st.play) } }
    val shortsOpen = ((st.tab == 1 && st.pages.isEmpty()) || st.pages.lastOrNull() is XpRoute.Shorts) && !st.big
    LaunchedEffect(shortsOpen) { if (!shortsOpen && !st.big && st.play.item?.kind == XpKind.SHORT) st.play.close() }

    BackHandler(enabled = true) {
        when {
            st.locked -> Snack.show("Tap the lock to unlock the screen")
            st.hold.item != null -> st.hold.close()
            st.panel.key != null -> st.panel.close()
            st.tray.value > 0.01f -> st.scope.launch { st.tray.animateTo(0f, xpSpring(0.36f, 0.95f)) }
            st.full -> st.full = false
            st.big -> st.big = false
            st.pages.isNotEmpty() -> st.pages.removeAt(st.pages.lastIndex)
            st.tab != 0 -> { if (st.tab == 1) st.play.close(); st.tab = 0 }
            else -> onExit()
        }
    }

    // Full screen, the end, and no mix: what's next comes up by itself.
    LaunchedEffect(st.play.ended) { if (st.play.ended && st.full && st.queue == null && !st.autoplay && st.nextList().isNotEmpty()) st.tray.animateTo(1f, xpSpring(0.42f, 0.86f)) }
    LaunchedEffect(st.play.item == null) { if (st.play.item == null) { st.full = false; if (st.big) st.big = false } }
    val pip by XpressPip.on.collectAsState()
    LaunchedEffect(pip) { if (pip) { st.panel.drop(); st.hold.drop(); st.pip = true } else st.pip = false }
    val texts = vm?.texts?.collectAsState()?.value.orEmpty()
    SideEffect { st.startBright = {
        fun opt(k: String) = texts[k] ?: Defaults[k] ?: ""
        if (!isOn(opt("startBright"))) null
        else ((if (opt("startBrightMode") == "last") vm?.playerPref("bright")?.toFloatOrNull() else null) ?: ((opt("startBrightLevel").toFloatOrNull() ?: 50f) / 100f)).coerceIn(0.1f, 1f)
    } }

    CompositionLocalProvider(androidx.compose.material3.LocalTextStyle provides androidx.compose.material3.LocalTextStyle.current.copy(fontFamily = InterFont, letterSpacing = 0.sp)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(if (st.full || st.pip) Color.Black else XpBg)) {
            val den = LocalDensity.current
            val fw = constraints.maxWidth.toFloat(); val fh = constraints.maxHeight.toFloat()
            val statusTop = WindowInsets.statusBars.getTop(den).toFloat(); val navLow = WindowInsets.navigationBars.getBottom(den).toFloat()
            // The frame takes the shape of the video, so nothing black stays around it.
            val ratio by androidx.compose.animation.core.animateFloatAsState(st.play.shape.coerceIn(0.78f, 2.45f), xpSpring(0.42f, 1f), label = "shape")
            val ime = WindowInsets.ime.getBottom(den).toFloat()   // the box moves up for the keyboard
            val geo = remember(fw, fh, statusTop, navLow, ratio, ime) { with(den) {
                val w = fw - 20.dp.toPx()
                StageGeo(10.dp.toPx(), statusTop + 6.dp.toPx(), w, w / ratio, 12.dp.toPx(), statusTop + 8.dp.toPx(), fw - 12.dp.toPx(), minOf(fh - navLow - (14 + 60 + 12).dp.toPx(), fh - ime - 10.dp.toPx()),
                    150.dp.toPx(), fw * 0.56f, minOf(fw - 24.dp.toPx(), 360.dp.toPx()), 900.dp.toPx())
            } }
            LaunchedEffect(geo, st.full, st.pip) { if (!st.full && !st.pip && fh > fw) st.box.settle(geo) }
            val signIn = st.pages.lastOrNull() == XpRoute.SignIn
            val v = st.play.item
            val stage = v != null && !shortsOpen && (st.big || !signIn)
            val pick: (Int) -> Unit = { i ->
                if (st.tab == i && st.pages.isEmpty()) { if (i == 0) st.scope.launch { st.home("All").list.animateScrollToItem(0) } }
                else { if (st.tab == 1 && !st.big) st.play.close(); st.pages.clear(); st.tab = i }
            }
            // The tabs are in the Surf bar (Xstream's own, or the same one in the Xpress app); it steps aside for the video page, sign-in and the small window.
            SurfPublish("xpress", st.tab, hidden = st.big || st.full || st.pip || signIn || st.hold.open, pick = pick)
            val places = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            if (!st.full && !st.pip) {
                val covered by remember { derivedStateOf { st.page.value > 0.995f } }
                // Nothing under a fully open video page is drawn.
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (covered && stage) 0f else 1f }) {
                    // 0.9.81: tabs and pages keep their place while another page is open; Back finds them as they were.
                    val p = st.pages.lastOrNull()
                    val n = st.pages.size
                    key(if (p == null) "tab${st.tab}" else "$n:$p") { if (p == null) places.SaveableStateProvider("tab${st.tab}") {
                        when (st.tab) {
                            0 -> HomeTab(st)
                            1 -> ShortsTab(st, active = !st.big, surface = surface)
                            2 -> SubsTab(st)
                            else -> YouTab(st, profileName, vm, onSwitch?.let { sw -> { st.play.close(); sw() } })
                        }
                    } else PageKeep(places, "$n:$p", { st.pages.size >= n && st.pages[n - 1] == p }) { when (p) {
                        is XpRoute.Search -> SearchPage(st, p.q)
                        is XpRoute.Channel -> ChannelPage(st, p)
                        is XpRoute.Playlist -> PlaylistPage(st, p)
                        XpRoute.Find -> FindPage(st)
                        XpRoute.Going -> GoingPage(st)
                        is XpRoute.Shorts -> key(p.from.id) { ShortsTab(st, active = !st.big, from = p.from, surface = surface) }
                        XpRoute.SignIn -> SignInPage(st, profileId)
                    } } }
                }
                if (stage) {
                    WatchPage(st, v!!, geo)
                    BoxShadow(st, geo)
                }
            }
            if (stage) Stage(st, v!!, geo, texts, surface)
            // Leaving the app with a video playing: the phone's own small window takes over, growing out of the picture.
            val may = st.smallWindow && st.play.playing && st.play.web == null && v?.kind == XpKind.VIDEO
            LaunchedEffect(may, st.play.shape, st.big, st.full, st.box.right, st.box.low, st.box.base, geo) {
                fun rect(): android.graphics.Rect { val b = st.box
                    return if (st.full || st.pip) android.graphics.Rect(0, 0, fw.toInt(), fh.toInt()) else if (st.big) android.graphics.Rect(geo.pageX.toInt(), geo.pageY.toInt(), (geo.pageX + geo.pageW).toInt(), (geo.pageY + geo.pageH).toInt())
                    else android.graphics.Rect(b.x.value.toInt(), b.y.value.toInt(), (b.x.value + b.w(geo)).toInt(), (b.y.value + b.h(geo)).toInt()) }
                XpressPip.prepare(act, may, st.play.shape, rect()); delay(700); XpressPip.prepare(act, may, st.play.shape, rect())
            }
            if (!st.pip) MorphHost(st.panel, ::panelWidth) { PanelContent(st, it) }
            if (!st.pip) HoldHost(st)
        }
    }
}

@Composable
internal fun XpSurface(play: XpressPlayer) {
    // The backup player (YouTube's own) takes the same place.
    play.web?.let { w -> key(w) { AndroidView(factory = { w.view.also { (it.parent as? android.view.ViewGroup)?.removeView(it) } }, modifier = Modifier.fillMaxSize()) }; return }
    AndroidView(
        factory = { c -> TextureView(c).also { play.attach(it) } },
        onRelease = { play.detach(it) },
        modifier = Modifier.fillMaxSize(),
    )
}

// ───────────── bars ─────────────

@Composable
private fun TopBar(st: XpState, title: String? = null) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        if (title != null) Text(title, Modifier.weight(1f), fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp, maxLines = 1)
        else {
            XpressLogo(34.dp)
            Text(androidx.compose.ui.text.buildAnnotatedString {
                pushStyle(androidx.compose.ui.text.SpanStyle(color = XpRed)); append("X"); pop(); append("press")
            }, Modifier.weight(1f), fontFamily = BrandFont, fontWeight = FontWeight.Bold, fontSize = 25.sp, letterSpacing = (-1.1).sp)
        }
        FriendHere("xpress")   // 0.9.81: their small face, as in Music and Xconnect
        GlassIcon(Icons.Default.Search, "Search") { st.go(XpRoute.Find) }
    }
}

@Composable
private fun BackBar(st: XpState, title: String, onTitle: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back") { st.pages.removeLastOrNull2() }
        Text(title, Modifier.weight(1f).padding(horizontal = 6.dp).then(if (onTitle != null) Modifier.clickable(onClick = onTitle) else Modifier), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        GlassIcon(Icons.Default.Search, "Search") { st.go(XpRoute.Find) }
    }
}
/** Kotlin's removeLastOrNull on old Androids. */
private fun <T> MutableList<T>.removeLastOrNull2() { if (isNotEmpty()) removeAt(lastIndex) }

// ───────────── lists ─────────────

/** Videos full width; Shorts that follow each other sit together in one row. */
private sealed interface Block { class One(val v: XpItem) : Block; class Shorts(val list: List<XpItem>) : Block }
private fun blocks(items: List<XpItem>): List<Block> {
    val out = ArrayList<Block>(); var run = ArrayList<XpItem>()
    fun flush() { if (run.isNotEmpty()) { run.chunked(24).forEach { out += Block.Shorts(it) }; run = ArrayList() } }
    items.forEach { if (it.kind == XpKind.SHORT) run += it else { flush(); out += Block.One(it) } }
    flush()
    return out
}

@Composable
private fun FeedList(st: XpState, f: Feed, small: Boolean = false, listName: String? = null, empty: String = "Nothing here yet.", hide: Set<String> = emptySet(), header: (@Composable () -> Unit)? = null) {
    LaunchedEffect(f) { f.start() }
    val off by st.store.hidden.collectAsState()
    val rows = remember(f.items, hide, off) { blocks(if (hide.isEmpty() && off.isEmpty()) f.items else f.items.filter { it.id !in hide && it.id !in off && (it.channelId.isEmpty() || it.channelId !in off || st.pages.lastOrNull() is XpRoute.Channel) }) }
    val nearEnd by remember(f) { derivedStateOf { val i = f.list.layoutInfo; (i.visibleItemsInfo.lastOrNull()?.index ?: 0) >= i.totalItemsCount - 5 } }
    LaunchedEffect(f, nearEnd, f.items.size) { if (nearEnd && f.loaded) f.more() }
    LazyColumn(Modifier.fillMaxSize(), state = f.list, contentPadding = PaddingValues(bottom = 190.dp)) {
        if (header != null) item(key = "header") { header() }
        itemsIndexed(rows, key = { i, b -> when (b) { is Block.One -> b.v.kind.name + b.v.id; is Block.Shorts -> "shorts$i" + b.list[0].id } }) { _, b ->
            when (b) {
                is Block.One -> when {
                    b.v.kind == XpKind.POST -> PostCard(st, b.v)
                    b.v.kind == XpKind.CHANNEL -> ChannelRow(b.v, st) { st.open(b.v) }
                    small -> SmallCard(b.v, st) { if (listName != null) st.openFrom(f, listName, b.v) else st.open(b.v) }
                    else -> BigCard(st, b.v)
                }
                is Block.Shorts -> ShortsShelf(st, b.list)
            }
        }
        when {
            f.failed && rows.isEmpty() -> item { Message("Couldn't load this page.", "Try again") { f.reload() } }
            f.loading && rows.isEmpty() -> {
                // 0.9.82: a soft light moves over the empty boxes; after 6 s one line with Try again.
                item(key = "slow") { var late by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { delay(6_000); late = true }
                    androidx.compose.animation.AnimatedVisibility(late) { Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Slow internet, still trying.", Modifier.weight(1f), fontSize = 14.sp, color = XpSub); XpPill("Try again", false) { f.again() } } } }
                items(4) { Skeleton() }
            }
            f.loading || (f.hasMore && rows.isNotEmpty()) -> item { Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { XpWait(28.dp) } }
            f.loaded && rows.isEmpty() && f.items.isEmpty() && empty.isNotEmpty() -> item { Message(empty) }
        }
    }
}

@Composable
internal fun Message(text: String, button: String? = null, onClick: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, fontSize = 15.sp, color = XpSub, textAlign = TextAlign.Center)
        if (button != null) { Spacer(Modifier.height(18.dp)); XpPill(button, true, onClick) }
    }
}

@Composable
internal fun XpPill(text: String, strong: Boolean, onClick: () -> Unit) {
    Box(Modifier.press(0.94f, onClick).clip(CircleShape).background(if (strong) XpInk else Color(0x2EFFFFFF)).padding(horizontal = 18.dp, vertical = 11.dp)) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (strong) Color.Black else Color.White, maxLines = 1)
    }
}

@Composable
private fun Skeleton() {
    val light = xpLight()
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(24.dp)).background(XpHole).xpShine(light))
        Row(Modifier.padding(12.dp)) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(XpHole).xpShine(light))
            Column(Modifier.padding(start = 12.dp)) {
                Box(Modifier.fillMaxWidth(0.9f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(XpHole).xpShine(light))
                Box(Modifier.padding(top = 8.dp).fillMaxWidth(0.55f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(XpHole).xpShine(light))
            }
        }
    }
}

/** 0.9.82: a soft light that moves over a box while it loads (no blur, one value for the whole screen). */
@Composable
internal fun xpLight(): androidx.compose.runtime.State<Float> = androidx.compose.animation.core.rememberInfiniteTransition(label = "xpLight").animateFloat(-0.4f, 1.4f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1_400, easing = androidx.compose.animation.core.LinearEasing)), label = "xpLight")
internal fun Modifier.xpShine(at: androidx.compose.runtime.State<Float>): Modifier = this.then(Modifier.drawWithContent {
    drawContent(); val x = at.value * size.width; val w = size.width * 0.45f
    drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, Color(0x16FFFFFF), Color.Transparent), startX = x - w, endX = x + w))
})

@Composable
internal fun Thumb(st: XpState?, v: XpItem, modifier: Modifier) {
    Box(modifier.background(XpHole)) {
        AsyncImage(v.thumb.ifEmpty { "https://i.ytimg.com/vi/${v.id}/hqdefault.jpg" }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (v.badge.isNotEmpty()) Text(v.badge, Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 13.dp).clip(RoundedCornerShape(9.dp)).background(if (v.live) XpRed else Color(0xCC0B0809)).padding(horizontal = 7.dp, vertical = 2.dp),
            fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        val seen = st?.store?.seen?.collectAsState()?.value?.firstOrNull { it.item.id == v.id }
        if (seen != null && seen.dur > 0 && seen.pos > 0) Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 10.dp, vertical = 6.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Color(0x4DFFFFFF))) { Box(Modifier.fillMaxWidth((seen.pos.toFloat() / seen.dur).coerceIn(0.02f, 1f)).fillMaxHeight().clip(CircleShape).background(XpRed)) }
    }
}

@Composable
private fun BigCard(st: XpState, v: XpItem) {
    val spot = rememberSpot()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).holds(0.975f, { st.hold.show(v, spot, 24.dp) }) { st.open(v) }.padding(bottom = 20.dp)) {
        Thumb(st, v, Modifier.spot(st.hold, spot).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(24.dp)))
        Row(Modifier.padding(start = 2.dp, end = 2.dp, top = 10.dp)) {
            if (v.avatar.isNotEmpty()) AsyncImage(v.avatar, v.channel, Modifier.padding(end = 12.dp).size(38.dp).clip(CircleShape).background(XpCard)
                .clickable(enabled = v.channelId.isNotEmpty()) { st.go(XpRoute.Channel(v.channelId, v.channel)) }, contentScale = ContentScale.Crop)
            Column {
                Text(v.title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOf(v.channel, v.meta).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.padding(top = 3.dp), fontSize = 12.sp, lineHeight = 16.sp, color = XpSub, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SmallCard(v: XpItem, st: XpState, from: XpFrom = XpFrom.PAGE, onClick: () -> Unit) {
    val now = st.play.item?.id == v.id
    val spot = rememberSpot()
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).holds(0.98f, { st.hold.show(v, spot, 16.dp, from) }, onClick).clip(RoundedCornerShape(22.dp)).background(if (now) Color(0x24FFFFFF) else Color.Transparent).padding(6.dp)) {
        Thumb(st, v, Modifier.spot(st.hold, spot).width(150.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)))
        Column(Modifier.padding(start = 12.dp, top = 2.dp)) {
            Text(v.title, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = if (now) Color(0xFFFF6B73) else Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (v.channel.isNotEmpty()) Text(v.channel, Modifier.padding(top = 3.dp), fontSize = 12.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (v.meta.isNotEmpty()) Text(v.meta, fontSize = 12.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ChannelRow(v: XpItem, st: XpState, onClick: () -> Unit) {
    val spot = rememberSpot()
    Row(Modifier.fillMaxWidth().holds(0.98f, { st.hold.show(v, spot, 32.dp) }, onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(v.thumb, null, Modifier.spot(st.hold, spot).size(64.dp).clip(CircleShape).background(XpCard), contentScale = ContentScale.Crop)
        Column(Modifier.padding(start = 16.dp)) {
            Text(v.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(v.meta, fontSize = 12.sp, color = XpSub)
        }
    }
}

@Composable
private fun ShortsShelf(st: XpState, list: List<XpItem>) {
    Column(Modifier.padding(bottom = 18.dp)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Bolt, null, Modifier.size(22.dp), tint = XpRed)
            Text("Shorts", Modifier.padding(start = 6.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list, key = { it.id }) { v ->
                val spot = rememberSpot()
                Box(Modifier.width(152.dp).aspectRatio(9f / 16f).spot(st.hold, spot).holds(0.97f, { st.hold.show(v, spot, 20.dp) }) { st.open(v) }.clip(RoundedCornerShape(20.dp)).background(XpHole)) {
                    AsyncImage(v.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))).padding(8.dp)) {
                        Text(v.title, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(v.meta, fontSize = 11.sp, color = Color(0xFFDDDDDD))
                    }
                }
            }
        }
    }
}

@Composable
private fun Chips(names: List<String>, on: String, onPick: (String) -> Unit) {
    LazyRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(names) { n ->
            Box(Modifier.height(36.dp).press(0.92f) { onPick(n) }.then(if (n == on) Modifier.clip(CircleShape).background(XpInk) else Modifier.xpGlass()).padding(horizontal = 14.dp), Alignment.Center) {
                Text(n, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (n == on) Color(0xFF17090B) else Color.White)
            }
        }
    }
}

// ───────────── tabs ─────────────

@Composable
private fun HomeTab(st: XpState) {
    var topic by rememberSaveableTopic()
    val f = st.home(topic)
    val seen by st.store.seen.collectAsState()
    val off by st.store.hidden.collectAsState()
    val front = remember(f.items, off) { f.items.filter { it.kind == XpKind.VIDEO && it.id !in off && it.channelId !in off }.take(8) }
    val mixes = remember(f.items) { f.items.filter { it.kind == XpKind.PLAYLIST && it.id.startsWith("RD") } }
    val hide = remember(front, mixes) { (front + mixes).mapTo(HashSet()) { it.id } }
    val going = remember(seen) { st.store.going(seen).take(12).map { it.item } }
    LaunchedEffect(topic) { st.deckAt = 0 }
    // The emulator check can't play anything: it gets a few half-watched videos to look at.
    if (BuildConfig.SMOKE) LaunchedEffect(f.items.isEmpty()) { if (seen.isEmpty()) f.items.filter { it.kind == XpKind.VIDEO }.drop(9).take(5).forEachIndexed { i, v -> st.store.seen(v, 60_000L * (i + 1), 600_000) } }
    Box {
        Ambient((front.getOrNull(if (front.isEmpty()) 0 else st.deckAt.mod(front.size)))?.thumb)
        Column {
            TopBar(st)
            Chips(listOf("All", "Music", "Live", "Movies", "Comedy", "Gaming", "Cricket", "News", "Tech", "Podcasts"), topic) { topic = it }
            XpPull({ st.turn++; f.refresh(); st.deckAt = 0 }) {
                FeedList(st, f, hide = hide) {
                    Column {
                        Spacer(Modifier.height(6.dp))   // never empty: the list must start at the deck, also when it arrives later
                        if (front.isEmpty() && f.loading) Box(Modifier.padding(start = 16.dp, end = 66.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(24.dp)).background(XpHole).xpShine(xpLight()))
                        val near by remember(f) { derivedStateOf { f.list.firstVisibleItemIndex == 0 && f.list.firstVisibleItemScrollOffset < 380 } }
                        if (front.isNotEmpty()) XpDeck(front, st.deckAt, { st.deckAt = it }, active = near && !st.big && !st.pip && st.hold.item == null && st.panel.key == null, onOpen = { st.open(it) },
                            onHold = { v, s -> st.hold.show(v, s, 24.dp) }, hold = st.hold, poster = { Thumb(st, it, Modifier.fillMaxSize()) }) { FrontWords(st, it, going) }
                        if (topic == "All") {
                            if (going.isNotEmpty()) { GoingTitle { st.go(XpRoute.Going) }; VideoRow(st, going, 196.dp, from = XpFrom.GOING) }
                            if (mixes.isNotEmpty()) { XpSectionTitle("Your mixes"); LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(mixes, key = { it.id }) { MixCard(it, st) { st.open(it) } } } }
                        }
                        if (front.isNotEmpty()) XpSectionTitle(if (topic == "All") "For you" else topic)
                    }
                }
            }
        }
    }
}

/** The bin at the right opens every video you started, to delete some or all of them. */
@Composable
private fun GoingTitle(onBin: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Pick where you left off", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.size(38.dp).press(0.88f, onBin).xpGlass(), Alignment.Center) { Icon(Icons.Default.DeleteSweep, "All videos and Clear all", Modifier.size(19.dp), tint = Color(0xFFFF8A80)) }
    }
}

/** Every video you started (no limit). Hold one to select it, then tap others; the bin deletes them, or all with nothing selected. */
@Composable
private fun GoingPage(st: XpState) {
    val seen by st.store.seen.collectAsState()
    val list = remember(seen) { st.store.going(seen) }
    val picked = remember { mutableStateListOf<String>() }
    val choosing = picked.isNotEmpty()
    var ask by remember { mutableStateOf(false) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    BackHandler(choosing) { picked.clear() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassIcon(if (choosing) Icons.Default.Close else Icons.AutoMirrored.Filled.ArrowBack, if (choosing) "Cancel selection" else "Back") { if (choosing) picked.clear() else st.pages.removeLastOrNull2() }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(if (choosing) "${picked.size} selected" else "Pick where you left off", fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (choosing) "Tap videos to add or remove them" else if (list.size == 1) "1 video · hold to select" else "${list.size} videos · hold to select", fontSize = 12.sp, color = XpSub)
            }
            if (list.isNotEmpty()) Box(Modifier.size(44.dp).press(0.88f) { ask = true }.xpGlass(), Alignment.Center) {
                Icon(if (choosing) Icons.Default.DeleteOutline else Icons.Default.DeleteSweep, if (choosing) "Delete selected" else "Clear all", Modifier.size(22.dp), tint = Color(0xFFFF8A80))
            }
        }
        if (list.isEmpty()) Message("Nothing here yet.")
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(androidx.compose.foundation.lazy.grid.GridCells.Adaptive(150.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 190.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            items(list.size, key = { list[it].item.id }) { i ->
                val v = list[i].item; val on = v.id in picked
                val dim by androidx.compose.animation.core.animateFloatAsState(if (choosing && !on) 0.5f else 1f, xpSpring(0.3f, 1f), label = "dim")
                fun flip() { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); if (on) picked.remove(v.id) else picked.add(v.id) }
                Column(Modifier.animateItem(placementSpec = xpSpring(0.42f, 0.9f)).graphicsLayer { alpha = dim }.holds(0.96f, { flip() }) { if (choosing) flip() else st.open(v) }) {
                    Box {
                        Thumb(st, v, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(18.dp)).then(if (on) Modifier.border(2.dp, XpRed, RoundedCornerShape(18.dp)) else Modifier))
                        androidx.compose.animation.AnimatedVisibility(on, Modifier.align(Alignment.TopStart).padding(8.dp), enter = androidx.compose.animation.scaleIn(xpSpring(0.3f, 0.6f)), exit = androidx.compose.animation.scaleOut(xpSpring(0.2f, 1f))) {
                            Box(Modifier.size(26.dp).clip(CircleShape).background(XpRed), Alignment.Center) { Icon(Icons.Default.Check, "Selected", Modifier.size(17.dp)) }
                        }
                    }
                    Text(v.title, Modifier.padding(top = 8.dp), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${xpClock((list[i].dur - list[i].pos).coerceAtLeast(0))} left", fontSize = 12.sp, color = XpSub, maxLines = 1)
                }
            }
        }
    }
    if (ask) PremiumAlert(
        onDismissRequest = { ask = false },
        title = { Text(if (choosing) "Delete ${picked.size} selected?" else "Clear all?") },
        text = { Text(if (choosing) "They leave this row on this phone." else "All ${list.size} videos leave this row on this phone.") },
        confirmButton = { androidx.compose.material3.TextButton({
            ask = false
            if (choosing) { st.store.forgetPlace(picked.toSet()); picked.clear() } else { st.store.forgetPlace(list.mapTo(HashSet()) { it.item.id }); st.pages.removeLastOrNull2() }
        }) { Text(if (choosing) "Delete" else "Clear all", color = Color(0xFFFF8A80)) } },
        dismissButton = { androidx.compose.material3.TextButton({ ask = false }) { Text("Cancel") } },
    )
}

/** Under the deck: what the card in front is. */
@Composable
private fun FrontWords(st: XpState, v: XpItem, going: List<XpItem>) {
    Row(Modifier.fillMaxWidth().press(0.98f) { st.open(v) }.padding(start = 4.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).heightIn(min = 66.dp)) {
            Text(v.title, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOf(if (going.any { it.id == v.id }) "Carry on watching" else "", v.channel, if (v.channel.isEmpty()) v.meta else "").filter { it.isNotEmpty() }.joinToString(" · "), Modifier.padding(top = 4.dp), fontSize = 13.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.padding(start = 12.dp).size(48.dp).clip(CircleShape).background(XpPlay), Alignment.Center) { Icon(Icons.Default.PlayArrow, null, Modifier.size(27.dp)) }
    }
}

/** A mix holds many videos: two cards peek out behind it, in its own colour. */
@Composable
private fun MixCard(v: XpItem, st: XpState, onClick: () -> Unit) {
    val spot = rememberSpot()
    val ctx = LocalContext.current
    var c by remember(v.thumb) { mutableStateOf(XpCard) }
    LaunchedEffect(v.thumb) { XpTint.of(ctx, v.thumb)?.let { c = it } }
    Box(Modifier.width(168.dp).height(130.dp).holds(0.96f, { st.hold.show(v, spot, 20.dp) }, onClick)) {
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth(0.82f).height(40.dp).clip(RoundedCornerShape(16.dp)).background(c.copy(alpha = 0.5f)))
        Box(Modifier.align(Alignment.TopCenter).padding(top = 5.dp).fillMaxWidth(0.91f).height(40.dp).clip(RoundedCornerShape(18.dp)).background(c))
        Box(Modifier.padding(top = 11.dp).spot(st.hold, spot).fillMaxSize().clip(RoundedCornerShape(20.dp)).background(XpHole)) {
            AsyncImage(v.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(XpShade))
            Text(v.title, Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 50.dp, bottom = 11.dp), fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Box(Modifier.align(Alignment.BottomEnd).padding(9.dp).size(34.dp).clip(CircleShape).background(XpPlay), Alignment.Center) { Icon(Icons.Default.PlayArrow, null, Modifier.size(20.dp)) }
        }
    }
}

@Composable
private fun VideoRow(st: XpState, list: List<XpItem>, w: Dp, own: Boolean = false, from: XpFrom = XpFrom.PAGE) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(list, key = { it.kind.name + it.id }) { v ->
            val spot = rememberSpot()
            Column(Modifier.animateItem(placementSpec = xpSpring(0.4f, 0.9f)).width(w).holds(0.97f, { st.hold.show(v, spot, 20.dp, from) }) { st.open(v) }) {
                Thumb(st, v, Modifier.spot(st.hold, spot).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(20.dp)))
                Text(v.title, Modifier.padding(top = 8.dp), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (own) v.meta else v.channel.ifEmpty { v.meta }, fontSize = 12.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable private fun rememberSaveableTopic() = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("All") }

@Composable
private fun SignInCard(st: XpState, text: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
        Text("Your sign-in stays on this phone. Xstream Music uses the same one.", Modifier.padding(top = 8.dp, bottom = 20.dp), fontSize = 13.sp, color = XpSub, textAlign = TextAlign.Center)
        XpPill("Sign in with Google", true) { st.go(XpRoute.SignIn) }
    }
}

@Composable
private fun SubsTab(st: XpState) {
    val acct by MusicAccount.current.collectAsState()
    val f = st.feed("subs") { XpressApi.browse("FEsubscriptions") }
    Box {
        Ambient(if (acct.signedIn) f.items.firstOrNull { it.kind == XpKind.VIDEO }?.thumb else null, 0.42f)
        Column {
            TopBar(st, "Subscriptions")
            if (!acct.signedIn) SignInCard(st, "Sign in to see new videos from the channels you follow.")
            else FeedList(st, f, empty = "No new videos from your channels.") {
                // The channels with something new, newest first.
                val who = remember(f.items) { f.items.filter { it.channelId.isNotEmpty() && it.avatar.isNotEmpty() }.distinctBy { it.channelId }.take(24) }
                LazyRow(Modifier.padding(top = 6.dp, bottom = 20.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(who, key = { it.channelId }) { c ->
                        Column(Modifier.width(64.dp).press(0.92f) { st.go(XpRoute.Channel(c.channelId, c.channel)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(64.dp).border(2.dp, XpRed, CircleShape), Alignment.Center) { AsyncImage(c.avatar, null, Modifier.size(56.dp).clip(CircleShape).background(XpCard), contentScale = ContentScale.Crop) }
                            Text(c.channel, Modifier.padding(top = 6.dp), fontSize = 12.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YouTab(st: XpState, name: String, vm: AppViewModel?, onSwitch: (() -> Unit)?) {
    val acct by MusicAccount.current.collectAsState()
    val seen by st.store.seen.collectAsState()
    val ctx = LocalContext.current
    Box { Ambient(seen.firstOrNull()?.item?.thumb, 0.42f)
    Column(Modifier.fillMaxSize()) {
        TopBar(st, "You")
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(16.dp).fillMaxWidth().xpGlass(RoundedCornerShape(26.dp), Color(0x801A1214)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                val p = vm?.current?.collectAsState()?.value
                if (vm != null && p != null) ProfileAvatar(vm, p, 64.dp) else Icon(Icons.Default.AccountCircle, null, Modifier.size(64.dp), tint = XpSub)
                Column(Modifier.weight(1f).padding(start = 14.dp, end = 10.dp)) {
                    Text(name, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (acct.signedIn) acct.label.ifBlank { "Signed in with Google" } else "Not signed in", fontSize = 13.sp, color = XpSub)
                }
                if (onSwitch != null) GlassPill("Switch", null, height = 38.dp, onClick = onSwitch)
            }
            SettingRow(st, "dq", Icons.Default.HighQuality, "Default quality", openName(st.play.opensIn))
            SettingRow(st, "sb", Icons.Default.SkipNext, "Skip sponsors", if (st.play.skipKinds.isEmpty()) "Off" else "On")
            FlipRow(Icons.Default.PlaylistPlay, "Autoplay", st.autoplay) { st.autoplay = !st.autoplay }
            FlipRow(Icons.Default.PictureInPictureAlt, "Small window when you leave", st.smallWindow) { st.smallWindow = !st.smallWindow }
            FlipRow(Icons.Default.Headphones, "Background play", st.background) { st.background = !st.background }
            // 0.9.85: the extras of Xpress, each off until turned on.
            XpSectionTitle("Extras", null) {}
            Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp)) { ExtrasCard("xpress") }
            val xt by Extras.changed.collectAsState()
            if (remember(xt) { Extras.on(ctx, "quiet") }) Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp).fillMaxWidth().height(60.dp).press(0.98f) {
                val s = XpQuiet.start(ctx); android.app.TimePickerDialog(ctx, { _, h, m -> val e = XpQuiet.end(ctx); android.app.TimePickerDialog(ctx, { _, h2, m2 -> XpQuiet.set(ctx, h * 60 + m, h2 * 60 + m2) }, e / 60, e % 60, false).apply { setTitle("Shorts are back at") }.show() }, s / 60, s % 60, false).apply { setTitle("Shorts stop at") }.show()
            }.xpGlass(RoundedCornerShape(22.dp), Color(0x801A1214)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Bedtime, null, Modifier.size(24.dp))
                Text("Quiet hours", Modifier.weight(1f).padding(start = 14.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(remember(xt) { "${XpQuiet.label(XpQuiet.start(ctx))} to ${XpQuiet.label(XpQuiet.end(ctx))}" }, fontSize = 14.sp, color = XpSub)
            }
            val saved by XpOffline.tick.collectAsState()
            val kept = remember(saved, xt) { if (Extras.on(ctx, "offline")) XpOffline.all(ctx) else emptyList() }
            if (kept.isNotEmpty()) {
                XpSectionTitle("Saved for offline", null) {}
                kept.take(40).forEach { k -> val it = XpItem(XpKind.VIDEO, k.id, k.title, k.thumb, k.channel); SmallCard(it, st, XpFrom.SEEN) { st.open(it) } }
            }
            if (!acct.signedIn) SignInCard(st, "Sign in to bring your Home, subscriptions, playlists, liked videos and history.")
            else {
                Shelf(st, "History", st.feed("history") { XpressApi.browse("FEhistory") }, "FEhistory")
                Shelf(st, "Playlists", st.feed("lists") { XpressApi.browse("FEplaylist_aggregation") }, null)
                Shelf(st, "Watch later", st.feed("later") { XpressApi.browse("VLWL") }, "VLWL")
                Shelf(st, "Liked videos", st.feed("liked") { XpressApi.browse("VLLL") }, "VLLL")
            }
            if (seen.isNotEmpty()) {
                XpSectionTitle("Watched in Xpress", "Clear") { st.store.clear() }
                seen.take(30).forEach { s -> SmallCard(s.item, st, XpFrom.SEEN) { st.open(s.item) } }
            }
            if (acct.signedIn) Box(Modifier.padding(16.dp)) {
                XpPill("Sign out", false) { st.scope.launch { st.play.close(); MusicAccount.activeId?.let { MusicAccount.signOut(ctx.applicationContext, it) }; YtMusic.clearCache(); st.forget() } }
            }
            Spacer(Modifier.height(190.dp))
        }
    } }
}

@Composable
private fun FlipRow(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, on: Boolean, onFlip: () -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp).fillMaxWidth().height(60.dp).press(0.98f, onFlip).xpGlass(RoundedCornerShape(22.dp), Color(0x801A1214)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(24.dp))
        Text(name, Modifier.weight(1f).padding(start = 14.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        val x by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, xpSpring(0.3f, 0.8f), label = "flip")
        Box(Modifier.size(46.dp, 28.dp).clip(CircleShape).background(androidx.compose.ui.graphics.lerp(Color(0x33FFFFFF), XpRed, x.coerceIn(0f, 1f))).padding(3.dp)) {
            Box(Modifier.size(22.dp).graphicsLayer { translationX = x * 18.dp.toPx() }.clip(CircleShape).background(Color.White))
        }
    }
}

/** A setting: its choices grow out of the row. */
@Composable
private fun SettingRow(st: XpState, key: String, icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, now: String) {
    Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp).fillMaxWidth().height(60.dp).grows(st.panel, key).press(0.98f) { st.panel.toggle(key) }.xpGlass(RoundedCornerShape(22.dp), Color(0x801A1214)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(24.dp))
        Text(name, Modifier.weight(1f).padding(start = 14.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(now, fontSize = 14.sp, color = XpSub)
        Icon(Icons.Default.KeyboardArrowDown, null, Modifier.padding(start = 4.dp).size(20.dp), tint = XpSub)
    }
}

@Composable
private fun Shelf(st: XpState, title: String, f: Feed, all: String?) {
    LaunchedEffect(f) { f.start() }
    if (f.loaded && f.items.isEmpty()) return
    XpSectionTitle(title, if (all != null) "See all" else null) { if (all != null) st.go(XpRoute.Playlist(all, title)) }
    if (f.failed) Text("Couldn't load. Tap to try again.", Modifier.clickable { f.reload() }.padding(horizontal = 16.dp, vertical = 8.dp), fontSize = 13.sp, color = XpSub)
    VideoRow(st, f.items.take(20), 164.dp)
}

/** Like [FitVideo]; with [fill] it is enlarged until no edge stays empty (what sticks out is cut off by the frame around it). */
@Composable
internal fun FillVideo(ratio: Float, fill: Boolean, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().then(if (fill) Modifier.clipToBounds() else Modifier), Alignment.Center) {
        val own = maxWidth / maxHeight
        val k = if (fill && ratio > 0f) maxOf(own / ratio, ratio / own) else 1f
        Box(Modifier.fillMaxSize().graphicsLayer { scaleX = k; scaleY = k }) { FitVideo(ratio, content) }
    }
}

/** The picture at its own shape, as big as fits. */
@Composable
internal fun FitVideo(ratio: Float, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
        val wide = maxWidth / maxHeight > ratio
        Box(if (wide) Modifier.fillMaxHeight().width(maxHeight * ratio) else Modifier.fillMaxWidth().height(maxWidth / ratio)) { content() }
    }
}

// ───────────── pages ─────────────

@Composable
private fun FindPage(st: XpState) {
    var q by remember { mutableStateOf((st.pages.getOrNull(st.pages.lastIndex - 1) as? XpRoute.Search)?.q.orEmpty()) }
    var hints by remember { mutableStateOf<List<String>>(emptyList()) }
    val focus = remember { FocusRequester() }
    val fm = LocalFocusManager.current
    fun go(text: String) {
        val t = text.trim(); if (t.isEmpty()) return
        st.store.ask(t)
        fm.clearFocus(); st.pages.removeLastOrNull2(); if (st.pages.lastOrNull() is XpRoute.Search) st.pages.removeLastOrNull2(); st.go(XpRoute.Search(t))
    }
    LaunchedEffect(Unit) { delay(80); runCatching { focus.requestFocus() } }
    LaunchedEffect(q) { if (q.isBlank()) { hints = emptyList(); return@LaunchedEffect }; delay(180); hints = XpressApi.suggestions(q) }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(end = 12.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.padding(start = 16.dp, end = 10.dp)) { GlassIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back") { st.pages.removeLastOrNull2() } }
            Row(Modifier.weight(1f).height(46.dp).xpGlass().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (q.isEmpty()) Text("Search Xpress", fontSize = 15.sp, color = XpSub)
                    BasicTextField(q, { q = it }, Modifier.fillMaxWidth().focusRequester(focus), textStyle = TextStyle(color = Color.White, fontSize = 15.sp, fontFamily = InterFont), singleLine = true, cursorBrush = SolidColor(XpRed),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go(q) }))
                }
                if (q.isNotEmpty()) XpRoundIcon(Icons.Default.Close, "Clear", 20.dp) { q = "" }
            }
        }
        val asked by st.store.asked.collectAsState()
        val old = remember(asked, q) { if (q.isBlank()) asked else asked.filter { it.contains(q.trim(), true) && !it.equals(q.trim(), true) }.take(3) }
        LazyColumn(contentPadding = PaddingValues(bottom = 120.dp)) {
            if (q.isBlank() && asked.isNotEmpty()) item(key = "title") {
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Your searches", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("Clear all", Modifier.press(0.93f) { st.store.clearAsked() }.padding(8.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFFF8A80))
                }
            }
            items(old, key = { "o$it" }) { h -> FindRow(Icons.Default.History, h, Icons.Default.Close, "Remove", Modifier.animateItem(), { st.store.unask(h) }) { go(h) } }
            items(hints.filter { it !in old }.distinct(), key = { "h$it" }) { h -> FindRow(Icons.Default.Search, h, Icons.Default.NorthWest, "Edit this search", Modifier, { q = h }) { go(h) } }
        }
    }
}

@Composable
private fun FindRow(icon: androidx.compose.ui.graphics.vector.ImageVector, words: String, end: androidx.compose.ui.graphics.vector.ImageVector, what: String, modifier: Modifier, onEnd: () -> Unit, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().press(0.985f, onClick).padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = XpSub)
        Text(words, Modifier.weight(1f).padding(start = 18.dp), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        XpRoundIcon(end, what, 18.dp, XpSub, onEnd)
    }
}

private val SearchFilters = listOf("All" to "", "Videos" to XpressApi.VIDEOS, "Shorts" to XpressApi.SHORTS, "Channels" to XpressApi.CHANNELS, "Playlists" to XpressApi.PLAYLISTS, "Live" to XpressApi.LIVE)

@Composable
private fun SearchPage(st: XpState, q: String) {
    var filter by androidx.compose.runtime.saveable.rememberSaveable(q) { mutableStateOf("All") }
    Column {
        BackBar(st, q) { st.go(XpRoute.Find) }
        Chips(SearchFilters.map { it.first }, filter) { filter = it }
        FeedList(st, st.feed("search:$filter:$q") { XpressApi.search(q, SearchFilters.first { it.first == filter }.second) }, empty = "No results for \"$q\".")
    }
}

/** A channel with the tabs it really has on YouTube: Home with its rows, videos, playlists, posts… and a search inside it. */
@Composable
private fun ChannelPage(st: XpState, p: XpRoute.Channel) {
    var tab by androidx.compose.runtime.saveable.rememberSaveable(p.id) { mutableStateOf("Home") }
    var sort by androidx.compose.runtime.saveable.rememberSaveable(p.id, tab) { mutableStateOf("") }
    var words by androidx.compose.runtime.saveable.rememberSaveable(p.id) { mutableStateOf("") }
    val c = st.channels[p.id]
    var tried by remember(p.id) { mutableIntStateOf(0) }
    var failed by remember(p.id) { mutableStateOf(false) }
    LaunchedEffect(p.id, tried) { if (st.channels[p.id] == null) { failed = false; val a = XpressApi.about(p.id); if (a != null) st.channels[p.id] = a else failed = true } }
    if (c == null) {
        Column { BackBar(st, p.name); if (failed) Message("Couldn't load this channel.", "Try again") { tried++ } else { Skeleton(); Skeleton() } }
        return
    }
    val rows = c.shelves.isNotEmpty() || c.featured != null
    val names = (if (rows) listOf("Home") else emptyList()) + c.tabs.map { it.first }
    val now = if (tab in names) tab else names.firstOrNull { it != "Search" } ?: "Videos"
    val ask = c.tabs.firstOrNull { it.first == now }?.second ?: XpressApi.CHANNEL_VIDEOS
    val base = when {
        now == "Home" -> remember(c) { st.feedOf(c.title, emptyList()) }
        now == "Search" -> if (words.isBlank()) remember(p.id) { st.feedOf(c.title, emptyList()) } else st.feed("channel:${p.id}:search:$words") { XpressApi.channelTab(p.id, ask, c, words) }
        else -> st.feed("channel:${p.id}:$now") { XpressApi.channelTab(p.id, ask, c) }
    }
    val token = base.sorts.firstOrNull { it.first == sort }?.second?.takeIf { base.sorts.first().first != sort }
    val f = if (token == null) base else st.feed("channel:${p.id}:$now:$sort") { XpressApi.more(token)?.let { XpressApi.own(it, p.id, c.title, c.avatar) } }
    Box { Ambient(c.banner.ifEmpty { c.avatar }, 0.6f)
    Column {
        BackBar(st, c.title)
        FeedList(st, f, small = now in setOf("Playlists", "Releases", "Podcasts", "Courses"), empty = if (now == "Home" || (now == "Search" && words.isBlank())) "" else if (now == "Search") "Nothing found in this channel." else "Nothing here yet.") {
            Column {
                ChannelHead(c)
                Chips(names, now) { tab = it }
                if (now == "Search") ChannelSearch(words) { words = it }
                else if (base.sorts.isNotEmpty()) Row(Modifier.padding(start = 18.dp, bottom = 12.dp, top = 2.dp), Arrangement.spacedBy(20.dp)) {
                    base.sorts.forEach { (n, _) ->
                        val on = n == sort || (sort.isEmpty() && n == base.sorts.first().first)
                        Text(n, Modifier.press(0.92f) { sort = n }.padding(vertical = 5.dp), fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) XpInk else XpSub)
                    }
                }
                if (now == "Home") {
                    c.featured?.let { v -> Spacer(Modifier.height(8.dp)); BigCard(st, v) }
                    c.shelves.forEach { s ->
                        if (s.items.first().kind == XpKind.SHORT) ShortsShelf(st, s.items)
                        else {
                            // "See all": the playlist behind the row, or the tab with the same name.
                            val to = names.firstOrNull { it == s.title }
                            XpSectionTitle(s.title, if (s.list.isNotEmpty() || to != null) "See all" else null) { if (s.list.isNotEmpty()) st.go(XpRoute.Playlist(s.list, s.title)) else if (to != null) tab = to }
                            if (s.items.first().kind == XpKind.CHANNEL) s.items.take(5).forEach { v -> ChannelRow(v, st) { st.open(v) } } else if (s.items.first().kind == XpKind.POST) s.items.take(2).forEach { PostCard(st, it) } else VideoRow(st, s.items, 208.dp, own = true)
                        }
                    }
                }
            }
        }
    } }
}

@Composable
private fun ChannelHead(c: XpChannel) {
    var more by remember(c) { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 6.dp)) {
        if (c.banner.isNotEmpty()) AsyncImage(c.banner, null, Modifier.fillMaxWidth().aspectRatio(6.2f).clip(RoundedCornerShape(20.dp)).background(XpHole), contentScale = ContentScale.Crop)
        Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(c.avatar, null, Modifier.size(72.dp).clip(CircleShape).background(XpCard), contentScale = ContentScale.Crop)
            Column(Modifier.padding(start = 16.dp)) {
                Text(c.title, fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (c.facts.isNotEmpty()) Text(c.facts, Modifier.padding(top = 3.dp), fontSize = 13.sp, lineHeight = 18.sp, color = XpSub, maxLines = 2)
            }
        }
        if (c.about.isNotEmpty()) Text(c.about, Modifier.fillMaxWidth().animateContentSize(xpSpring(0.36f, 0.9f)).clickable { more = !more }.padding(top = 12.dp, bottom = 4.dp), fontSize = 13.sp, lineHeight = 18.sp, color = Color(0xFFD9CDCF), maxLines = if (more) 40 else 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ChannelSearch(words: String, onGo: (String) -> Unit) {
    var q by remember { mutableStateOf(words) }
    val fm = LocalFocusManager.current
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().height(46.dp).xpGlass().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            if (q.isEmpty()) Text("Search this channel", fontSize = 15.sp, color = XpSub)
            BasicTextField(q, { q = it }, Modifier.fillMaxWidth(), textStyle = TextStyle(color = Color.White, fontSize = 15.sp, fontFamily = InterFont), singleLine = true, cursorBrush = SolidColor(XpRed),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { fm.clearFocus(); onGo(q.trim()) }))
        }
        XpRoundIcon(Icons.Default.Search, "Search", 20.dp) { fm.clearFocus(); onGo(q.trim()) }
    }
}

/** A channel's post: words, pictures, a poll's answers, or the video it talks about. */
@Composable
private fun PostCard(st: XpState, v: XpItem) {
    var more by remember(v.id) { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp).fillMaxWidth().xpGlass(RoundedCornerShape(24.dp), Color(0x801A1214)).padding(vertical = 14.dp)) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(v.avatar, null, Modifier.size(34.dp).clip(CircleShape).background(XpCard), contentScale = ContentScale.Crop)
            Column(Modifier.padding(start = 11.dp)) { Text(v.channel, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(v.meta, fontSize = 12.sp, color = XpSub, maxLines = 1) }
        }
        if (v.title.isNotBlank()) Text(v.title.trim(), Modifier.fillMaxWidth().animateContentSize(xpSpring(0.36f, 0.9f)).clickable { more = !more }.padding(horizontal = 14.dp).padding(top = 10.dp), fontSize = 14.sp, lineHeight = 20.sp, maxLines = if (more) 60 else 5, overflow = TextOverflow.Ellipsis)
        if (v.pics.size == 1) AsyncImage(v.pics[0], null, Modifier.padding(horizontal = 14.dp).padding(top = 12.dp).fillMaxWidth().heightIn(min = 120.dp, max = 420.dp).clip(RoundedCornerShape(16.dp)).background(XpHole), contentScale = ContentScale.FillWidth)
        else if (v.pics.isNotEmpty()) LazyRow(Modifier.padding(top = 12.dp), contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(v.pics) { u -> AsyncImage(u, null, Modifier.size(236.dp).clip(RoundedCornerShape(16.dp)).background(XpHole), contentScale = ContentScale.Crop) } }
        v.choices.forEach { c -> Text(c, Modifier.padding(horizontal = 14.dp).padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x1FFFFFFF)).padding(horizontal = 14.dp, vertical = 11.dp), fontSize = 14.sp) }
        v.link?.let { l -> Box(Modifier.padding(top = 10.dp)) { SmallCard(l, st) { st.open(l) } } }
    }
}

@Composable
private fun PlaylistPage(st: XpState, p: XpRoute.Playlist) {
    val f = st.feed("list:${p.id}") { if (p.id.startsWith("FE")) XpressApi.browse(p.id) else XpressApi.playlist(p.id) }
    val videos = f.items.filter { it.kind == XpKind.VIDEO }
    val cover = videos.firstOrNull()?.thumb
    val pctx = LocalContext.current; val offlineOn = remember(Extras.changed.collectAsState().value) { Extras.on(pctx, "offline") }   // 0.9.85 (Learn offline)
    Box {
        Ambient(cover)
        Column {
            BackBar(st, "")
            FeedList(st, f, small = true, listName = p.name, empty = "This playlist is empty.") {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 14.dp)) {
                    if (cover != null) Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(28.dp)).background(XpHole)) {
                        AsyncImage(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        Box(Modifier.fillMaxSize().background(XpShade))
                    }
                    Text(p.name.ifEmpty { f.title }, Modifier.padding(top = 16.dp), fontSize = 25.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (videos.isNotEmpty()) {
                        Text(if (p.id.startsWith("RD")) "Mix for you" else if (f.hasMore) "${videos.size}+ videos" else if (videos.size == 1) "1 video" else "${videos.size} videos", Modifier.padding(top = 4.dp, bottom = 14.dp), fontSize = 13.sp, color = XpSub)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.height(46.dp).press(0.95f) { st.openFrom(f, p.name, videos.first()) }.clip(CircleShape).background(XpPlay).padding(start = 16.dp, end = 22.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Icon(Icons.Default.PlayArrow, null, Modifier.size(24.dp)); Text("Play", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                            if (offlineOn) { val busy by XpOffline.busy.collectAsState(); GlassPill(busy ?: "Save for offline", Icons.Default.Download, height = 46.dp) { if (busy == null) st.scope.launch { val n = XpOffline.save(pctx, videos); android.widget.Toast.makeText(pctx, if (n > 0) "$n saved for offline: in You" else "Couldn't save them now", android.widget.Toast.LENGTH_SHORT).show() } } }
                            if (videos.size > 2) GlassPill("Shuffle", Icons.Default.Shuffle, height = 46.dp) {
                                // A shuffled copy of what is loaded: the page itself keeps its order.
                                val mixed = videos.shuffled()
                                st.openFrom(st.feedOf(p.name, mixed), p.name, mixed.first())
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SignInPage(st: XpState, profileId: String) {
    val ctx = LocalContext.current.applicationContext
    GoogleSignInWeb(title = "Sign in to YouTube", onBack = { st.pages.removeLastOrNull2() }, onCookie = { cookie ->
        st.scope.launch {
            MusicSync.refreshLabel(ctx, profileId, cookie)
            clearWebCookies()   // the browser must not carry this account into another profile
            YtMusic.clearCache()
            MusicAccount.signIn(ctx, profileId, cookie)
            ActLog.add("XPRESS", "signed in with Google (same sign-in as Music)")
            st.forget(); st.pages.clear(); st.tab = 0
            if (st.play.needsSignIn) { st.play.again(); st.big = true }   // back to the video that asked for it
        }
    })
}

// ───────────── watching ─────────────

@Composable
private fun WatchPage(st: XpState, v: XpItem, g: StageGeo) {
    val seen by remember { derivedStateOf { st.page.value > 0.02f } }
    if (!seen) return
    val den = LocalDensity.current
    val info = st.info
    Box(Modifier.fillMaxSize().graphicsLayer { val q = st.page.value; alpha = ((q - 0.2f) / 0.4f).coerceIn(0f, 1f); translationY = (1f - q).coerceAtLeast(0f) * 90.dp.toPx() }.background(XpBg)
        .then(if (st.big) Modifier.pointerInput(Unit) { detectTapGestures { } } else Modifier)) {
        Ambient(v.thumb, 0.72f)
        val list = remember(v.id) { LazyListState() }
        LazyColumn(Modifier.fillMaxSize().padding(top = with(den) { (g.pageY + g.pageH).toDp() } + 4.dp), state = list, contentPadding = PaddingValues(bottom = 60.dp)) {
            item { About(st, v, info) }
            if (st.queue != null) item(key = "queue") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().xpGlass(RoundedCornerShape(24.dp), Color(0x801A1214)).padding(vertical = 10.dp)) {
                    Text("Next in ${st.queueName}", Modifier.padding(horizontal = 16.dp, vertical = 3.dp), fontSize = 13.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    st.upNext()?.let { n -> SmallCard(n, st) { st.playNext() } } ?: Text("That was the last one.", Modifier.padding(16.dp), fontSize = 14.sp)
                }
            }
            info?.talk?.let { t -> item(key = "talk") { Talk(st, v, t) } }
            if (info == null && !st.infoTried) items(2) { Skeleton() }
            if (!info?.related.isNullOrEmpty()) item(key = "more") { XpSectionTitle("Up next", if (st.autoplay) "Autoplay on" else "Autoplay off") { st.autoplay = !st.autoplay } }
            blocks(info?.related.orEmpty()).forEachIndexed { i, b ->
                item(key = "r$i") { when (b) { is Block.One -> if (b.v.kind == XpKind.VIDEO) BigCard(st, b.v) else SmallCard(b.v, st) { st.open(b.v) }; is Block.Shorts -> ShortsShelf(st, b.list) } }
            }
        }
    }
}

/** Comments: the first one on the card; tap it to read them all in place. */
@Composable
private fun Talk(st: XpState, v: XpItem, token: String) {
    var talk by remember(v.id) { mutableStateOf<XpTalk?>(null) }
    var open by remember(v.id) { mutableStateOf(false) }
    var busy by remember(v.id) { mutableStateOf(false) }
    LaunchedEffect(v.id) { talk = XpressApi.talk(token) }
    val t = talk ?: return
    if (t.list.isEmpty()) return
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().animateContentSize(xpSpring(0.38f, 0.9f)).xpGlass(RoundedCornerShape(24.dp), Color(0x801A1214))) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Comments", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(t.count, Modifier.weight(1f).padding(start = 7.dp), fontSize = 13.sp, color = XpSub)
            Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, if (open) "Close comments" else "Read comments", Modifier.size(24.dp), tint = XpSub)
        }
        (if (open) t.list else t.list.take(1)).forEach { c ->
            Row(Modifier.fillMaxWidth().then(if (open) Modifier else Modifier.clickable { open = true }).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)) {
                AsyncImage(c.avatar, null, Modifier.size(30.dp).clip(CircleShape).background(XpCard), contentScale = ContentScale.Crop)
                Column(Modifier.padding(start = 11.dp)) {
                    if (open) Text(listOf(c.name, c.date).filter { it.isNotEmpty() }.joinToString(" · "), fontSize = 12.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(c.text, fontSize = 14.sp, lineHeight = 19.sp, maxLines = if (open) 12 else 2, overflow = TextOverflow.Ellipsis)
                    if (open && c.likes.isNotEmpty() && c.likes != "0") Text("${c.likes} likes", Modifier.padding(top = 3.dp), fontSize = 12.sp, color = XpSub)
                }
            }
        }
        if (open && t.next != null) Box(Modifier.fillMaxWidth().padding(bottom = 14.dp), Alignment.Center) {
            XpPill(if (busy) "Loading…" else "More comments", false) {
                if (!busy) { busy = true; st.scope.launch { val m = XpressApi.talk(t.next); busy = false; if (m != null) talk = XpTalk((t.list + m.list).distinctBy { it.id }, m.next.takeIf { m.list.isNotEmpty() }, t.count) } }
            }
        }
    }
}

@Composable
private fun About(st: XpState, v: XpItem, info: XpInfo?) {
    val ctx = LocalContext.current
    var more by remember(v.id) { mutableStateOf(false) }
    var link by remember { mutableStateOf<String?>(null) }
    link?.let { u -> XpLinkSheet(u) { link = null } }
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Column(Modifier.fillMaxWidth().animateContentSize(xpSpring(0.36f, 0.9f)).clickable { more = !more }.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(info?.title?.ifEmpty { null } ?: v.title, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, maxLines = if (more) 6 else 2, overflow = TextOverflow.Ellipsis)
            Text((info?.let { listOf(it.views, it.date, if (it.likes.isEmpty()) "" else "${it.likes} likes").filter { s -> s.isNotEmpty() }.joinToString(" · ") } ?: v.meta) + if (more) "" else "  …more", Modifier.padding(top = 5.dp), fontSize = 13.sp, color = XpSub)
            // 0.9.81: links, hashtags and times in the description work.
            if (more && !info?.about.isNullOrBlank()) XpAboutText(info!!.about, onLink = { link = it }, onTag = { st.go(XpRoute.Search(it)) }, onTime = { st.play.seekTo(it) })
        }
        val name = info?.channel?.ifEmpty { null } ?: v.channel
        val id = info?.channelId?.ifEmpty { null } ?: v.channelId
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).press(0.985f) { if (id.isNotEmpty()) st.go(XpRoute.Channel(id, name)) }, verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(info?.avatar?.ifEmpty { null } ?: v.avatar, null, Modifier.size(42.dp).clip(CircleShape).background(XpCard), contentScale = ContentScale.Crop)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(name, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!info?.subs.isNullOrEmpty()) Text(info!!.subs, fontSize = 12.sp, color = XpSub, maxLines = 1)
                }
            }
            GlassIcon(Icons.Default.Share, "Share") {
                runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://youtu.be/${v.id}"), "Share")) }
            }
        }
        // 0.9.81: ask Aiden (or June) what this video is about.
        if (FriendCall.host && !BuildConfig.IS_TV && XcSurf.look) {
            val title = info?.title?.ifEmpty { null } ?: v.title
            // 0.9.82: with the channel and the description, so he can really answer; he knows he is in Xpress.
            val ask = buildString { append("What is this video about: $title"); (info?.channel?.ifEmpty { null } ?: v.channel).takeIf { it.isNotBlank() }?.let { append("\nChannel: $it") }; info?.about?.takeIf { it.isNotBlank() }?.let { append("\nDescription: ${it.take(900)}") } }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).press(0.97f) { FriendCall.place = "xpress"; VoiceAskBus.pending.value = ask }.clip(CircleShape).background(Color(0x1CFFFFFF)).border(1.dp, Color(0x21FFFFFF), CircleShape).padding(start = 7.dp, end = 18.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                FriendFace(32.dp)
                Text("Ask ${if (Friend.june()) "June" else "Aiden"}", Modifier.padding(start = 10.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        // 0.9.85 (extras): search inside the video and ask it, only when it has captions.
        val xt by Extras.changed.collectAsState()
        val vs = remember(xt) { Extras.on(ctx, "vsearch") }; val av = remember(xt) { Extras.on(ctx, "askvid") }
        var inside by remember(v.id) { mutableStateOf(false) }; var askIt by remember(v.id) { mutableStateOf(false) }
        if ((vs || av) && st.play.captions.isNotEmpty()) Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (vs) GlassPill("Search inside", Icons.Default.Search, height = 40.dp) { inside = true }
            if (av) GlassPill("Ask the video", Icons.Default.QuestionAnswer, height = 40.dp) { askIt = true }
        }
        if (inside) XpSearchInside(st.play, v.id) { inside = false }
        if (askIt) XpAskVideo(st.play, v.id, info?.title?.ifEmpty { null } ?: v.title) { askIt = false }
        // Chapters: tap one to go there.
        val ch = info?.chapters.orEmpty()
        if (ch.isNotEmpty()) LazyRow(Modifier.padding(top = 8.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(ch) { i, c ->
                val on = st.play.posMs >= c.at && (ch.getOrNull(i + 1)?.let { st.play.posMs < it.at } ?: true)
                Column(Modifier.widthIn(max = 190.dp).press(0.95f) { st.play.seekTo(c.at) }.xpGlass(RoundedCornerShape(16.dp), if (on) Color(0xCC5A1219) else Color(0x801A1214)).padding(horizontal = 13.dp, vertical = 8.dp)) {
                    Text(xpClock(c.at), fontSize = 12.sp, color = Color(0xCCFFFFFF)); Text(c.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** YouTube wraps the links of a description ("youtube.com/redirect?q=…"): this is where they really lead. */
internal fun xpRealLink(u: String): String {
    val full = if (u.startsWith("http", true)) u else "https://$u"
    return runCatching {
        val p = android.net.Uri.parse(full)
        if (p.host.orEmpty().endsWith("youtube.com") && p.path == "/redirect") p.getQueryParameter("q")?.takeIf { it.startsWith("http") } ?: full else full
    }.getOrDefault(full)
}

private val XpLinkRe = Regex("""(?i)\b((?:https?://|www\.)[^\s<>()"]+[^\s<>()".,;:!?'])""")
private val XpTagRe = Regex("""(?<![\w&])#([\p{L}\p{N}_]{2,60})""")
private val XpTimeRe = Regex("""(?<![\d:])((?:\d{1,2}:)?[0-5]?\d:[0-5]\d)(?![\d:])""")

/** The description, with its links, hashtags and times in the accent colour; a tap does what each one says. */
@Composable
internal fun XpAboutText(text: String, onLink: (String) -> Unit, onTag: (String) -> Unit, onTime: (Long) -> Unit) {
    val look = androidx.compose.ui.text.TextLinkStyles(androidx.compose.ui.text.SpanStyle(color = Color(0xFF7FB2FF), fontWeight = FontWeight.SemiBold))
    val shown = remember(text) {
        data class Hit(val r: IntRange, val go: () -> Unit)
        val hits = (XpLinkRe.findAll(text).map { m -> Hit(m.range) { onLink(xpRealLink(m.value)) } } +
            XpTagRe.findAll(text).map { m -> Hit(m.range) { onTag("#" + m.groupValues[1]) } } +
            XpTimeRe.findAll(text).map { m -> val ms = m.value.split(':').fold(0L) { a, x -> a * 60 + (x.toLongOrNull() ?: 0L) } * 1000; Hit(m.range) { onTime(ms) } })
            .sortedBy { it.r.first }.fold(mutableListOf<Hit>()) { l, h -> if (l.isEmpty() || h.r.first > l.last().r.last) l += h; l }
        androidx.compose.ui.text.buildAnnotatedString {
            var at = 0
            hits.forEach { h ->
                append(text.substring(at, h.r.first))
                withLink(androidx.compose.ui.text.LinkAnnotation.Clickable("x", look) { h.go() }) { append(text.substring(h.r.first, h.r.last + 1)) }
                at = h.r.last + 1
            }
            append(text.substring(at))
        }
    }
    Text(shown, Modifier.padding(top = 10.dp), fontSize = 13.sp, lineHeight = 19.sp, color = Color(0xFFE6DCDD))
}

/** A link was tapped: the real address, then which app or browser opens it. */
@Composable
internal fun XpLinkSheet(url: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    SurfAsk("Open this link?", url, onClose) {
        SurfAskRow(Icons.Default.OpenInNew, "Choose an app or browser") {
            onClose()
            runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE), "Open with")) }
                .onFailure { Snack.show("No app here can open this link") }
        }
        SurfAskRow(Icons.Default.ContentCopy, "Copy the address") {
            onClose()
            (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager)?.setPrimaryClip(android.content.ClipData.newPlainText("Link", url))
            Snack.show("Address copied")
        }
        LinkCheckRow(url)
    }
}

/** 0.9.85 (H2): only on a tap, the address goes to our server, which says where it really leads and whether it is known as bad. */
@Composable
internal fun LinkCheckRow(url: String) {
    val scope = rememberCoroutineScope()
    var said by remember(url) { mutableStateOf<String?>(null) }
    var bad by remember(url) { mutableStateOf(false) }
    if (said == null) SurfAskRow(Icons.Default.Search, "Check where it leads") { said = "Checking…"; scope.launch { val r = LinkCheck.ask(url); bad = r.second; said = r.first } }
    else Text(said!!, Modifier.padding(vertical = 10.dp), fontSize = 14.sp, lineHeight = 19.sp, color = if (bad) Color(0xFFFF9A95) else Color(0xCCFFFFFF))
}

internal object LinkCheck {
    /** (what to show, known bad). Never says "safe": only "Nothing bad known". */
    suspend fun ask(url: String): Pair<String, Boolean> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val t = Cloud.token() ?: return@withContext "Sign in to check links." to false
        val (code, o) = XcHub.ask("POST", "/api/xconnect/friend/link", t, kotlinx.serialization.json.buildJsonObject { put("url", kotlinx.serialization.json.JsonPrimitive(url)) })
        if (code == 429) return@withContext "Too many checks just now. Try again in a minute." to false
        if (code != 200 || o == null) return@withContext "Couldn't check it now." to false
        fun s(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
        val host = runCatching { android.net.Uri.parse(s("final")).host }.getOrNull().orEmpty().removePrefix("www.")
        val known = s("bad") == "true"
        val stop = when (s("stopped")) { "inside a private network" -> " It points inside a private network, so it wasn't followed."; "no answer" -> " The site didn't answer."; null -> ""; else -> "" }
        (if (known) "Known as a bad page. Better not to open it." else "Nothing bad known.") + (if (host.isNotEmpty()) " It leads to $host." else "") + stop to known
    }
}

internal fun xpClock(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
