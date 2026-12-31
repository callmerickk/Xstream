package com.example.streamnest

// 0.9.81: a film's trailer plays in Xpress' own player, right in the film's page: the same picture, fingers, panels and full
// screen (XpressStage.kt), not a copy. It starts in the film's original language. The other languages stand under the picture,
// only while a trailer is there: another soundtrack of the same video, or else the trailer made in that language.

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** What the page gives the trailer: the one playing, all of them in their order, the film's own language ("hi"). */
internal class SurfClip(val now: TmVideo, val all: List<TmVideo>, val film: String, val own: String?, val pick: (TmVideo) -> Unit, val over: () -> Unit)

@Stable
internal class SurfTrailer(val st: XpState) {
    var clip by mutableStateOf<SurfClip?>(null)
    /** Soundtracks found inside a video: language to that video and the soundtrack's full name. */
    val dubs = mutableStateMapOf<String, Pair<TmVideo, String>>()
    private var want: String? = null
    private fun short(l: String) = l.substringBefore('-').lowercase()

    suspend fun play(c: SurfClip) {
        if (st.play.item?.id == c.now.key) return
        fun item(v: TmVideo) = XpItem(XpKind.VIDEO, v.key, v.name, "https://i.ytimg.com/vi/${v.key}/hqdefault.jpg", channel = c.film)
        st.page.snapTo(1f)
        val l = (if (c.all.any { it.key == c.now.key }) c.all else listOf(c.now) + c.all).map(::item).distinctBy { it.id }
        st.openFrom(st.feedOf(c.film, l), c.film, item(c.now))
        want?.let { st.play.chooseLang(it) }; want = null
    }
    /** Languages to choose from, the film's own first. */
    fun tongues(): List<String> { val c = clip ?: return emptyList()
        return (listOfNotNull(c.own) + c.all.filter { it.type == "Trailer" || it.type == "Teaser" }.mapNotNull { it.lang }.map(::short) + st.play.langs.map { short(it.first) } + dubs.keys).filter { it.length in 2..3 }.distinct().take(16) }
    fun now(): String? { val c = clip ?: return null; return st.play.lang.takeIf { st.play.langs.isNotEmpty() && it.isNotEmpty() }?.let(::short) ?: c.now.lang?.let(::short) ?: c.own }
    fun choose(l: String) {
        val c = clip ?: return
        st.play.langs.firstOrNull { short(it.first) == l }?.let { st.play.chooseLang(it.first); return }
        val other = c.all.filter { it.lang?.let(::short) == l }.let { x -> x.firstOrNull { it.type == "Trailer" } ?: x.firstOrNull() }
        val dub = dubs[l]
        if (other != null && other.key != c.now.key) c.pick(other) else if (dub != null && dub.first.key != c.now.key) { want = dub.second; c.pick(dub.first) }
    }
    fun learn() { val c = clip ?: return; if (st.play.item?.id == c.now.key) st.play.langs.forEach { (l, _) -> if (short(l) !in dubs) dubs[short(l)] = c.now to l } }
}

@Composable
internal fun rememberSurfTrailer(clip: SurfClip): SurfTrailer {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tr = remember {
        val store = XpressStore(ctx.applicationContext, Public.vm?.current?.value?.id ?: "p1")
        SurfTrailer(XpState(ctx.applicationContext, scope, store, XpressPlayer(ctx.applicationContext, scope, store).apply { quiet = true }))
    }
    val st = tr.st
    SideEffect { tr.clip = clip; st.shut = { tr.clip?.over?.invoke() } }
    val rings = rememberPhoneRings()   // the sound follows the phone's own ring / silent switch
    LaunchedEffect(rings) { st.play.mute(!rings) }
    DisposableEffect(tr) {
        st.play.onOpen = { st.opened(it) }
        // In the page a finished trailer goes away, as before; in full screen the next one follows.
        st.play.onEnd = { if (st.full) st.over() else tr.clip?.over?.invoke() }
        st.play.onClose = { st.cancelNext() }
        onDispose { st.play.release() }
    }
    LaunchedEffect(clip.now.key) { tr.clip = clip; tr.play(clip) }
    // The player went on to another one by itself (Up next): the page follows.
    LaunchedEffect(tr) { snapshotFlow { st.play.item?.id }.collect { id -> val c = tr.clip; if (id != null && c != null && id != c.now.key) c.all.firstOrNull { it.key == id }?.let(c.pick) } }
    LaunchedEffect(tr) { snapshotFlow { st.play.langs }.collect { tr.learn() } }
    // The film itself starts: the trailer lets go of everything at once.
    LaunchedEffect(tr) { TrailerHold.on.drop(1).collect { if (it) tr.clip?.over?.invoke() } }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, tr) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) { st.visible = false; st.play.pause() } else if (e == Lifecycle.Event.ON_START) st.visible = true }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    KeepScreenOn(st.play.playing)
    val act = remember(ctx) { generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull() }
    // The phone's small window (More › Small window).
    DisposableEffect(act) {
        val c = act as? androidx.activity.ComponentActivity
        val l = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { st.panel.drop(); st.pip = it.isInPictureInPictureMode }
        c?.addOnPictureInPictureModeChangedListener(l)
        onDispose { c?.removeOnPictureInPictureModeChangedListener(l) }
    }
    // Out of full screen after the end: there is nothing left to show.
    LaunchedEffect(st.full) { if (!st.full && st.play.ended) { st.cancelNext(); tr.clip?.over?.invoke() } }
    LaunchedEffect(st.play.shape) { XpressPip.prepare(act, false, st.play.shape, null) }
    if (act != null && st.full) DisposableEffect(Unit) {
        val before = act.requestedOrientation
        val bars = WindowCompat.getInsetsController(act.window, act.window.decorView)
        act.requestedOrientation = if (st.play.shape > 1f) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { act.requestedOrientation = before; bars.show(WindowInsetsCompat.Type.systemBars()); act.window.let { w -> w.attributes = w.attributes.apply { screenBrightness = -1f } } }
    }
    return tr
}

/** ONE picture surface, moved between the page and full screen without a reload. */
@Composable
internal fun rememberTrailerSurface(tr: SurfTrailer): @Composable () -> Unit = remember(tr) { movableContentOf { XpSurface(tr.st.play) } }

@Composable
private fun Written(content: @Composable () -> Unit) = CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(fontFamily = InterFont, letterSpacing = 0.sp), content = content)

/** The picture in the page, with the languages under it. */
@Composable
internal fun SurfTrailerCard(tr: SurfTrailer, surface: @Composable () -> Unit) {
    val st = tr.st; val v = st.play.item
    val texts = Public.vm?.texts?.collectAsState()?.value.orEmpty()
    val shape by animateFloatAsState(st.play.shape.coerceIn(1f, 2.4f), surfSpring(0.44f, 0.9f), label = "shape")
    // Scrolled out of sight: it waits.
    DisposableEffect(tr) { onDispose { if (!st.full && !st.pip && st.play.item != null) st.play.pause() } }
    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.padding(start = 14.dp, end = 14.dp, top = 18.dp).fillMaxWidth().aspectRatio(shape).clip(RoundedCornerShape(26.dp)).background(Color.Black)) {
            val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
            val geo = remember(w, h) { StageGeo(0f, 0f, w, h, 0f, 0f, w, h, w * 0.4f, w * 0.5f, w * 0.9f, 2000f) }
            if (v != null && !st.full && !st.pip) Written {
                Stage(st, v, geo, texts, surface)
                // Silent because the phone is: one tap turns the sound on.
                androidx.compose.animation.AnimatedVisibility(st.play.muted && st.play.playing && !st.controls, Modifier.align(Alignment.BottomEnd).padding(12.dp), enter = fadeIn(), exit = fadeOut()) {
                    Box(Modifier.size(38.dp).press(0.86f) { st.play.mute(false) }.xpGlass(), Alignment.Center) { Icon(Icons.Default.VolumeOff, "Sound on", Modifier.size(20.dp), tint = Color.White) }
                }
            }
        }
        val l = tr.tongues(); val now = tr.now(); val own = tr.clip?.own
        if (l.size > 1) Row(Modifier.fillMaxWidth().padding(top = 12.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp), Arrangement.spacedBy(8.dp)) {
            l.forEach { c ->
                val on = c == now
                val bg by androidx.compose.animation.animateColorAsState(if (on) Color.White else Color(0x1FFFFFFF), label = "tongue")
                Row(Modifier.press(0.93f) { if (!on) tr.choose(c) }.clip(CircleShape).background(bg).padding(horizontal = 15.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(YtDirect.langName(c), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (on) SurfInk else Color.White, maxLines = 1)
                    if (c == own) Text("  original", fontSize = 12.sp, color = if (on) Color(0x99141012) else Color(0x99FFFFFF), maxLines = 1)
                }
            }
        }
    }
}

/** Over the whole page: full screen, and the panels that grow out of the player's buttons. */
@Composable
internal fun SurfTrailerOver(tr: SurfTrailer, surface: @Composable () -> Unit) {
    val st = tr.st; val v = st.play.item ?: return
    val texts = Public.vm?.texts?.collectAsState()?.value.orEmpty()
    BackHandler(st.full || st.panel.key != null) {
        when {
            st.locked -> Snack.show("Tap the lock to unlock the screen")
            st.panel.key != null -> st.panel.close()
            st.tray.value > 0.01f -> st.scope.launch { st.tray.animateTo(0f, xpSpring(0.36f, 0.95f)) }
            else -> st.full = false
        }
    }
    Written { BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat(); val den = LocalDensity.current
        if (st.full || st.pip) Box(Modifier.fillMaxSize().background(Color.Black)) {
            Stage(st, v, remember(w, h) { StageGeo(0f, 0f, w, h, 0f, 0f, w, h, w * 0.4f, w * 0.5f, w * 0.9f, with(den) { 900.dp.toPx() }) }, texts, surface)
        }
        if (!st.pip) MorphHost(st.panel, ::panelWidth) { PanelContent(st, it) }
    } }
}
