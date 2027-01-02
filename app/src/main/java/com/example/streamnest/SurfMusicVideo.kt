package com.example.streamnest

// Xstream Music's video in Surf UI (approved 30 Dec 2026). One picture that is never swapped: it grows out of the poster into
// the player's 16:9 place, the whole upright screen or the sideways full screen. The look, places and gestures of the
// 16:9 and sideways player are Xpress' own (XpressStage.kt), driven by the music player.

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the music player says about its picture, and what can be asked of it. */
@Stable
private class SurfVid {
    var ratio by mutableFloatStateOf(16f / 9f)
    var high by mutableIntStateOf(0)
    var sizes by mutableStateOf<List<Int>>(emptyList())
    var posMs by mutableLongStateOf(0L)
    var bufMs by mutableLongStateOf(0L)
    var held by mutableStateOf<Float?>(null)
    /** Auto = whatever the internet carries, up to 1080p; it begins with the size that starts at once. */
    var quality by mutableIntStateOf(AUTO)
    fun look() {
        val vs = MusicPlayer.videoSize()
        if (vs.width > 0 && vs.height > 0) { ratio = vs.width * vs.pixelWidthHeightRatio / vs.height; high = vs.height } else high = 0
        val p = MusicService.live
        posMs = p?.currentPosition ?: MusicPlayer.now.value.posMs
        bufMs = p?.bufferedPosition ?: 0L
        val l = p?.currentTracks?.groups.orEmpty().filter { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO }.flatMap { g -> (0 until g.length).map { g.getTrackFormat(it).height } }.filter { it > 0 }.distinct().sortedDescending()
        if (l != sizes) sizes = l
    }
    fun hold(s: Float?) { if (ListenRoom.isMusicRoom.value) return; held = s; MusicPlayer.syncSpeed(s ?: MusicSound.state.value.speed) }
    fun jump(ms: Long) = MusicPlayer.seekTo((MusicPlayer.positionMs() + ms).coerceAtLeast(0L))
    val name get() = if (quality == AUTO) (if (high > 0) "Auto ${high}p" else "Auto") else "${quality}p"
    companion object { const val AUTO = Int.MAX_VALUE }
}

private class Window(val r: Rect, val round: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Rounded(RoundRect(r, CornerRadius(round)))
}
private class Level(val bright: Boolean, val v: Float)
private fun mix(a: Rect, b: Rect, k: Float) = Rect(lerp(a.left, b.left, k), lerp(a.top, b.top, k), lerp(a.right, b.right, k), lerp(a.bottom, b.bottom, k))

@Composable
internal fun SurfVideoLayer(poster: Rect?, page: Rect?, isVideo: Boolean, art: String?, sheet: Animatable<Float, *>) {
    val view by SurfTune.view
    var shown by remember { mutableIntStateOf(SurfTune.SONG) }       // still drawn while it goes back into the poster
    if (view != SurfTune.SONG && shown != view) shown = view
    if (shown == SurfTune.SONG) return
    KeepScreenOn()
    val ctx = LocalContext.current
    val act = remember(ctx) { generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull() }
    val scope = rememberCoroutineScope()
    val v = remember { SurfVid() }
    val panel = remember { Morph(scope) }
    val zoom = remember { XpZoom() }
    val tray = remember { Animatable(0f) }
    val lift = remember { Animatable(0f) }
    var locked by remember { mutableStateOf(false) }
    var back by remember { mutableIntStateOf(SurfTune.PAGE) }        // where the sideways player returns to
    var fill by remember { mutableStateOf(true) }                    // upright: fills the phone, or the whole frame
    val filled by animateFloatAsState(if (fill) 1f else 0f, surfSpring(0.44f, 0.84f), label = "fill")
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    val wide = view == SurfTune.WIDE
    var ready by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { while (true) { v.look(); if (isVideoNow()) { if (v.high > 0 && !MusicPlayer.now.value.buffering) ready = true } else ready = false; delay(180) } }
    LaunchedEffect(isVideo, v.quality, view != SurfTune.SONG) { if (isVideo && view != SurfTune.SONG) MusicPlayer.setVideo(true, v.quality) }
    LaunchedEffect(now.track?.id) { ready = false; now.track?.let { t -> if (t.format == "ytv") SurfSync.learn(t, t.id.removePrefix("yt:")) } }

    // Turning the phone sideways opens the sideways player; its button does too.
    val land = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    LaunchedEffect(land) { if (land && (view == SurfTune.PAGE || view == SurfTune.TALL)) SurfTune.view.intValue = SurfTune.WIDE }
    val before = remember { act?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    fun bars(on: Boolean) = act?.window?.let { w -> WindowCompat.getInsetsController(w, w.decorView).run {
        if (on) show(WindowInsetsCompat.Type.systemBars()) else { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(WindowInsetsCompat.Type.systemBars()) } } }
    fun light(b: Float?) = act?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = b ?: -1f } }
    var wasWide by remember { mutableStateOf(false) }
    LaunchedEffect(view) {
        panel.drop(); locked = false; tray.snapTo(0f)
        if (view == SurfTune.PAGE || view == SurfTune.TALL) back = view
        bars(view != SurfTune.WIDE && view != SurfTune.TALL)
        if (view == SurfTune.WIDE) { wasWide = true; zoom.step = 1; zoom.free = false; act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
        else if (wasWide) { wasWide = false; light(null); act?.requestedOrientation = act?.let { SurfWide.upright(it) } ?: ActivityInfo.SCREEN_ORIENTATION_PORTRAIT; delay(1_400); act?.requestedOrientation = before }
    }
    DisposableEffect(Unit) { onDispose { if (v.held != null) v.hold(null); bars(true); light(null); act?.requestedOrientation = before } }
    BackHandler(view != SurfTune.SONG) {
        when { panel.going -> panel.close(); tray.value > 0.5f -> scope.launch { tray.animateTo(0f, xpSpring(0.36f, 0.95f)) }; wide -> SurfTune.view.intValue = back; else -> SurfTune.view.intValue = SurfTune.SONG }
    }

    val words = rememberSurfLines(now.track, now.track?.id?.removePrefix("yt:"))
    val cover by rememberMusicCover(now.track?.artworkURL)
    val behind by remember { derivedStateOf { sheet.value > 0.3f } }
    BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { if (view == SurfTune.PAGE) alpha = (1f - sheet.value * 2.2f).coerceIn(0f, 1f) }) {
        val W = constraints.maxWidth.toFloat(); val H = constraints.maxHeight.toFloat()
        val d = LocalDensity.current.density
        val all = Rect(0f, 0f, W, H)
        val card = poster ?: Rect(W / 2 - 103 * d, H * 0.24f, W / 2 + 103 * d, H * 0.24f + 206 * d)
        val sixteen = page ?: Rect(22 * d, H * 0.2f, W - 22 * d, H * 0.2f + (W - 44 * d) * 9f / 16f)
        // Where the picture is for each view, with the finger's pull on it.
        fun place(k: Int): Rect = when (k) {
            SurfTune.SONG -> card
            SurfTune.PAGE -> { val l = lift.value; val up = (-l).coerceIn(0f, 1f); val dn = l.coerceIn(0f, 1f); mix(sixteen, card, dn * 0.7f).inflate(up * 12 * d).translate(0f, -up * 26 * d + dn * 40 * d) }
            else -> { val q = lift.value.coerceIn(0f, 1f); val s = 1f - 0.30f * q; Rect(W * (1 - s) / 2, H * (1 - s) / 2 + q * H * 0.22f, W * (1 + s) / 2, H * (1 + s) / 2 + q * H * 0.22f) }
        }
        fun round(k: Int): Float = when (k) { SurfTune.SONG -> 20 * d; SurfTune.PAGE -> 24 * d; else -> 36 * d * (lift.value * 6f).coerceIn(0f, 1f) }
        // The picture itself is laid out once, as big as it fits the screen; only its layer moves.
        val bw = if (W / H > v.ratio) H * v.ratio else W; val bh = if (W / H > v.ratio) H else W / v.ratio
        fun scale(k: Int, r: Rect): Float {
            val fit = minOf(r.width / bw, r.height / bh); val full = maxOf(r.width / bw, r.height / bh)
            return when (k) { SurfTune.SONG -> full; SurfTune.PAGE -> if (abs(v.ratio - 16f / 9f) < 0.3f) full else fit; SurfTune.TALL -> lerp(fit, full, filled); else -> fit * zoom.scale.value * (1f - 0.16f * tray.value) }
        }
        val go = remember { Animatable(0f) }
        var was by remember { mutableIntStateOf(SurfTune.SONG) }
        var from by remember { mutableStateOf(card) }
        var target by remember { mutableIntStateOf(SurfTune.SONG) }
        LaunchedEffect(view) {
            if (view == target) return@LaunchedEffect
            val jump = view == SurfTune.WIDE || target == SurfTune.WIDE
            from = mix(from, place(target), go.value.coerceIn(0f, 1f)); was = target; target = view
            lift.snapTo(0f)
            if (jump) { go.snapTo(1f) } else { go.snapTo(0f); go.animateTo(1f, if (view == SurfTune.SONG) surfSpring(0.44f, 1f) else surfSpring(0.56f, 0.86f)) }
            if (view == SurfTune.SONG) shown = SurfTune.SONG
        }
        fun rect() = mix(from, place(target), go.value)
        fun seen() = if (target == SurfTune.SONG) 1f - ((go.value - 0.55f) / 0.45f).coerceIn(0f, 1f) else if (was == SurfTune.SONG) (go.value * 6f).coerceIn(0f, 1f) else 1f

        // 1 · the picture
        Box(Modifier.fillMaxSize().graphicsLayer { shape = Window(rect(), lerp(round(was), round(target), go.value.coerceIn(0f, 1f)).coerceAtLeast(0f)); clip = true; alpha = seen() }.background(Color.Black)) {
            if (shown == SurfTune.TALL && filled < 0.98f) SurfMelt(now.track?.artworkURL)
            Box(Modifier.align(Alignment.Center).requiredSize((bw / d).dp, (bh / d).dp).graphicsLayer {
                val r = rect(); val s = lerp(scale(was, r), scale(target, r), go.value)
                scaleX = s; scaleY = s
                translationX = r.center.x - W / 2 + if (target == SurfTune.WIDE) zoom.x.value else 0f
                translationY = r.center.y - H / 2 + if (target == SurfTune.WIDE) zoom.y.value - H * 0.10f * tray.value else 0f
            }) { if (isVideo) MusicBits.Picture(Modifier.fillMaxSize()) }
            val still by animateFloatAsState(if (ready) 0f else 1f, tween(420), label = "still")
            if (still > 0.01f) Box(Modifier.fillMaxSize().graphicsLayer {
                val r = rect(); alpha = still; translationX = r.center.x - W / 2; translationY = r.center.y - H / 2
                val s = maxOf(r.width / W, r.height / H); scaleX = s; scaleY = s
            }) { SurfCover(art ?: now.track?.artworkURL, now.track?.title, now.track?.artist.orEmpty(), cover.deep, Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().background(Color(0x40000000))) }
            // Upright: its lower part goes over into the song's own colours.
            if (shown == SurfTune.TALL) Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (target == SurfTune.TALL) go.value.coerceIn(0f, 1f) else 0f }.background(Brush.verticalGradient(
                0f to Color(0x73000000), 0.22f to Color(0x1F000000), 0.55f to Color(0x26000000), 0.80f to cover.deep.copy(alpha = 0.72f), 1f to androidx.compose.ui.graphics.lerp(cover.deep, Color.Black, 0.45f))))
        }
        // 2 · the fingers and what is written on it
        if (view != SurfTune.SONG && !behind) {
            val at = if (view == SurfTune.PAGE) sixteen else all
            LaunchedEffect(zoom.step, zoom.free, v.ratio, W, H, wide) { if (wide && !zoom.free) { launch { zoom.x.animateTo(0f, xpSpring()) }; launch { zoom.y.animateTo(0f, xpSpring()) }; zoom.scale.animateTo(zoom.target(zoom.step, v.ratio, W, H), xpSpring(0.36f, 0.82f)) } }
            Box(Modifier.offset { IntOffset(at.left.roundToInt(), at.top.roundToInt()) }.size((at.width / d).dp, (at.height / d).dp)) {
                key(view) { SurfStage(view, v, now, words, zoom, panel, tray, lift, act, locked, { locked = it }, fill, { fill = it }, ready) { SurfTune.view.intValue = it } }
            }
            if (wide) SurfTray(tray, now)
            MorphHost(panel, { k -> when (k) { "q" -> 250.dp; "a" -> 390.dp; "n" -> 350.dp; else -> 396.dp } }) { k -> SurfPanel(k, v, panel, zoom, wide, now) }
        }
    }
}
private fun isVideoNow() = MusicPlayer.now.value.track?.format == "ytv"

private object SurfSubs { val on = mutableStateOf(true); val style = mutableStateOf(SubStyle()) }

/** Gestures and controls. Up / down, double taps, hold for 2x, pinch and the edges are the same as in Xpress. */
@Composable
private fun SurfStage(view: Int, v: SurfVid, now: MusicPlayer.Now, words: SurfLines, zoom: XpZoom, panel: Morph, tray: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    lift: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>, act: Activity?, locked: Boolean, onLock: (Boolean) -> Unit, fill: Boolean, onFill: (Boolean) -> Unit, ready: Boolean, go: (Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val wide = view == SurfTune.WIDE; val tall = view == SurfTune.TALL
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var shown by remember { mutableStateOf(true) }
    var touch by remember { mutableIntStateOf(0) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var level by remember { mutableStateOf<Level?>(null) }
    var jumpSum by remember { mutableIntStateOf(0) }
    var jumpAt by remember { mutableIntStateOf(0) }
    var center by remember { mutableIntStateOf(0) }
    var tapJob by remember { mutableStateOf<Job?>(null) }
    val lock by rememberUpdatedState(locked)
    LaunchedEffect(shown, touch, now.playing, drag != null, panel.key) { if (shown && now.playing && drag == null && panel.key == null) { delay(3_000); shown = false } }
    LaunchedEffect(jumpAt) { if (jumpSum != 0) { delay(700); jumpSum = 0 } }
    LaunchedEffect(center) { if (center != 0) { delay(450); center = 0 } }
    LaunchedEffect(zoom.label) { if (zoom.label != null) { delay(1_400); zoom.label = null } }
    Box(Modifier.fillMaxSize().pointerInput(view) {
        val slop = viewConfiguration.touchSlop; val longMs = viewConfiguration.longPressTimeoutMillis
        var lastTapAt = 0L; var lastTapX = 0f
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val start = down.position; val onButton = down.isConsumed
            if (lock) {
                if (onButton) return@awaitEachGesture
                while (true) { if (awaitPointerEvent().changes.none { it.pressed }) break }
                shown = !shown; touch++; return@awaitEachGesture
            }
            var mode = 0   // 1 brightness/volume · 2 hold speed · 3 pinch · 4 ignore · 5 up next · 6 move the zoomed picture · 8 leave or grow
            val left = start.x < size.width * 0.25f; val right = start.x > size.width * 0.75f
            val edge = view != SurfTune.PAGE && (start.y < size.height * (if (wide) 0.13f else 0.05f) || start.y > size.height * (if (wide) 0.87f else 0.95f))
            val vt = VelocityTracker(); vt.addPosition(down.uptimeMillis, down.position)
            var lv = 0f; var pinch0 = 1f; var pinch = 1f; var scale0 = 1f; var x0 = 0f; var y0 = 0f; var c0 = Offset.Zero; var lastStep = 0
            val downAt = android.os.SystemClock.uptimeMillis()
            fun clampX(s: Float) = (((s - 1f) * size.width) / 2f).coerceAtLeast(0f)
            fun clampY(s: Float) = (((s - 1f) * size.height) / 2f).coerceAtLeast(0f)
            while (true) {
                val wait = if (mode == 0) (longMs - (android.os.SystemClock.uptimeMillis() - downAt)).coerceAtLeast(1L) else Long.MAX_VALUE / 4
                val ev = withTimeoutOrNull(wait) { awaitPointerEvent() }
                if (ev == null) { if (mode == 0) { if (!onButton && !ListenRoom.isMusicRoom.value) { mode = 2; v.hold(2f); shown = false; haptics.performHapticFeedback(HapticFeedbackType.LongPress) } else mode = 4 }; continue }
                val on = ev.changes.filter { it.pressed }
                if (on.isEmpty()) break
                if (on.size >= 2 && (mode == 0 || mode == 3 || mode == 6)) {
                    val dist = (on[0].position - on[1].position).getDistance(); val cen = (on[0].position + on[1].position) / 2f
                    if (mode != 3) { mode = 3; shown = false; pinch0 = dist.coerceAtLeast(1f); pinch = 1f; scale0 = zoom.scale.value; x0 = zoom.x.value; y0 = zoom.y.value; c0 = cen } else pinch = dist / pinch0
                    if (wide) {
                        val top = if (zoom.free) 5f else zoom.target(2, v.ratio, size.width.toFloat(), size.height.toFloat()) * 1.08f
                        val s = (scale0 * pinch).coerceIn(if (zoom.free) 0.9f else 0.86f, top); val k = s / scale0
                        val cx = c0.x - size.width / 2f; val cy = c0.y - size.height / 2f
                        val nx = if (zoom.free) (cx - (cx - x0) * k + cen.x - c0.x).coerceIn(-clampX(s), clampX(s)) else 0f
                        val ny = if (zoom.free) (cy - (cy - y0) * k + cen.y - c0.y).coerceIn(-clampY(s), clampY(s)) else 0f
                        scope.launch { zoom.scale.snapTo(s); zoom.x.snapTo(nx); zoom.y.snapTo(ny) }
                    }
                    ev.changes.forEach { it.consume() }; continue
                }
                val c = ev.changes.firstOrNull { it.id == down.id } ?: on.first()
                vt.addPosition(c.uptimeMillis, c.position)
                val m = c.position - start
                if (mode == 0 && c.isConsumed && c.position != c.previousPosition) mode = 4   // the timeline has it
                when (mode) {
                    0 -> { val vertical = abs(m.y) > slop && abs(m.y) > abs(m.x); when {
                        wide && zoom.free && zoom.scale.value > 1.01f && m.getDistance() > slop -> mode = 6
                        vertical && edge -> mode = 4
                        vertical && !wide -> { mode = 8; shown = false; panel.close() }
                        vertical && !left && !right -> { mode = if (m.y < 0) 5 else 8; shown = false; panel.close() }
                        vertical -> { mode = 1; lv = if (left) act?.window?.attributes?.screenBrightness?.let { if (it < 0f) 0.5f else it } ?: 0.5f else audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol }
                        abs(m.x) > slop * 2 -> mode = 4
                    } }
                    1 -> {
                        lv = (lv - (c.position.y - c.previousPosition.y) / (size.height * 0.8f)).coerceIn(0f, 1f)
                        if (left) act?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = lv.coerceAtLeast(0.01f) } } else runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (lv * maxVol).roundToInt(), 0) }
                        level = Level(left, lv); c.consume()
                    }
                    2 -> { val step = (m.x / 36.dp.toPx()).toInt(); if (step != lastStep) { lastStep = step; val sp = (2f + 0.25f * step).coerceIn(0.5f, 4f); if (sp != v.held) { v.hold(sp); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }; c.consume() }
                    5 -> { val to = (-m.y / (size.height * 0.55f)).coerceIn(0f, 1.06f); scope.launch { tray.snapTo(to) }; c.consume() }
                    6 -> { val s = zoom.scale.value; val g = c.position - c.previousPosition; val nx = (zoom.x.value + g.x).coerceIn(-clampX(s), clampX(s)); val ny = (zoom.y.value + g.y).coerceIn(-clampY(s), clampY(s)); scope.launch { zoom.x.snapTo(nx); zoom.y.snapTo(ny) }; c.consume() }
                    8 -> { val to = if (view == SurfTune.PAGE) (m.y / 180.dp.toPx()).coerceIn(-1f, 1f) else (m.y / (size.height * 0.7f)).coerceIn(0f, 1f); scope.launch { lift.snapTo(to) }; c.consume() }
                }
            }
            val vel = vt.calculateVelocity()
            when (mode) {
                0 -> {
                    val t = android.os.SystemClock.uptimeMillis()
                    if (onButton) {}
                    else if (t - lastTapAt < 300 && abs(start.x - lastTapX) < 120.dp.toPx()) {
                        tapJob?.cancel(); lastTapAt = 0L
                        when {
                            start.x < size.width / 3f -> { v.jump(-10_000); jumpSum = (if (jumpSum < 0) jumpSum else 0) - 10; jumpAt++ }
                            start.x > size.width * 2 / 3f -> { v.jump(10_000); jumpSum = (if (jumpSum > 0) jumpSum else 0) + 10; jumpAt++ }
                            else -> { center = if (MusicPlayer.now.value.playing) 1 else 2; MusicPlayer.toggle() }
                        }
                    } else { lastTapAt = t; lastTapX = start.x; tapJob?.cancel(); tapJob = scope.launch { delay(240); shown = !shown; touch++ } }
                }
                1 -> level = null
                2 -> v.hold(null)
                3 -> if (wide) {
                    if (zoom.free) { if (zoom.scale.value < 1.03f) scope.launch { launch { zoom.x.animateTo(0f, xpSpring()) }; launch { zoom.y.animateTo(0f, xpSpring()) }; zoom.scale.animateTo(1f, xpSpring(0.36f, 0.82f)) } }
                    else {
                        val same = zoom.target(1, v.ratio, size.width.toFloat(), size.height.toFloat()) < 1.03f
                        val to = when { pinch > 1.12f -> if (zoom.step == 0) (if (same) 2 else 1) else 2; pinch < 0.9f -> if (zoom.step == 2) (if (same) 0 else 1) else 0; else -> zoom.step }
                        if (to != zoom.step) { zoom.label = Pictures[to]; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); zoom.step = to }
                        else scope.launch { zoom.scale.animateTo(zoom.target(zoom.step, v.ratio, size.width.toFloat(), size.height.toFloat()), xpSpring(0.36f, 0.78f)) }
                    }
                } else if (tall) { if (pinch > 1.12f) onFill(true) else if (pinch < 0.9f) onFill(false) } else if (pinch > 1.12f) go(SurfTune.WIDE)
                5 -> { val open = tray.value > 0.3f || vel.y < -900.dp.toPx(); scope.launch { tray.animateTo(if (open) 1f else 0f, xpSpring(0.4f, 0.84f), -vel.y / (size.height * 0.55f)) } }
                8 -> when {
                    view == SurfTune.PAGE && (lift.value < -0.3f || vel.y < -700.dp.toPx()) -> go(SurfTune.WIDE)
                    view == SurfTune.PAGE && (lift.value > 0.4f || vel.y > 900.dp.toPx()) -> go(SurfTune.SONG)
                    view != SurfTune.PAGE && (lift.value > 0.28f || vel.y > 900.dp.toPx()) -> go(if (wide) SurfTune.PAGE else SurfTune.SONG)
                    else -> scope.launch { lift.animateTo(0f, xpSpring(0.38f, 0.8f)) }
                }
            }
        }
    }) {
        if (tall) SurfFloatingWords(words, Modifier.graphicsLayer { alpha = 1f - (lift.value * 4f).coerceIn(0f, 1f) })
        else if (wide) SurfSubLine(words, wide, shown, tray)   // in the page the two lines under the video already say it
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - tray.value * 1.6f).coerceIn(0f, 1f) * (1f - abs(lift.value) * 2f).coerceIn(0f, 1f) * (if (panel.key != null) (1f - panel.p.value * 1.4f).coerceIn(0f, 1f) else 1f) }) {
            SurfBits(jumpSum, center, level, v.held, zoom.label)
            if ((now.buffering || !ready) && !shown) XpWait(if (wide || tall) 54.dp else 44.dp, Modifier.align(Alignment.Center))
            AnimatedVisibility(shown, Modifier.fillMaxSize(), enter = fadeIn(xpSpring(0.3f, 1f)), exit = fadeOut(xpSpring(0.3f, 1f))) {
                val poke = { touch++; Unit }
                when {
                    locked -> Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) { GlassIcon(Icons.Default.Lock, "Unlock", Modifier.align(Alignment.CenterStart).padding(start = 26.dp), 48.dp) { onLock(false); poke() } }
                    wide -> WideControls(v, now, panel, drag, { drag = it }, { onLock(true) }, go, poke)
                    tall -> TallControls(v, now, panel, drag, { drag = it }, fill, onFill, go, poke)
                    else -> PageControls(v, now, panel, drag, { drag = it }, go, poke)
                }
            }
        }
    }
}
private val Pictures = listOf("Original", "Zoomed to fill", "Cinematic zoom")

@Composable
private fun BoxScope.SurfSubLine(l: SurfLines, wide: Boolean, controls: Boolean, tray: Animatable<Float, *>) {
    if (!SurfSubs.on.value || l.lines.isEmpty()) return
    val s = SurfSubs.style.value
    val cur by remember(l) { derivedStateOf { val p = l.pos(); l.lines.indexOfLast { it.startMs <= p + 160L }.let { i -> l.lines.getOrNull(i)?.takeIf { it.text.isNotBlank() && (it.endMs <= it.startMs || p < it.endMs + 1_500L) } } } }
    val up by animateDpAsState(if (controls) (if (wide) 118.dp else 52.dp) else (if (wide) 26.dp else 10.dp), xpSpring(0.36f, 0.9f), label = "subs")
    cur?.let {
        Text(it.text.trim(), Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = 1f - (tray.value as Float).coerceIn(0f, 1f) }.padding(horizontal = 24.dp).padding(bottom = up).then(if (s.box) Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xB3000000)).padding(horizontal = 9.dp, vertical = 4.dp) else Modifier),
            fontSize = (if (wide) 19f else 13.5f).times(s.size).sp, lineHeight = (if (wide) 25f else 18f).times(s.size).sp, fontWeight = FontWeight.SemiBold, color = if (s.yellow) Color(0xFFFFE26A) else Color.White, textAlign = TextAlign.Center,
            style = androidx.compose.material3.LocalTextStyle.current.copy(shadow = androidx.compose.ui.graphics.Shadow(Color.Black, Offset(0f, 2f), 7f)))
    }
}

/** ±10 s, play / pause, brightness and volume, hold speed, picture size. */
@Composable
private fun BoxScope.SurfBits(jump: Int, center: Int, level: Level?, held: Float?, zoom: String?) {
    val pop = fadeIn(xpSpring(0.2f, 1f)) + scaleIn(xpSpring(0.3f, 0.7f), 0.8f); val gone = fadeOut(xpSpring(0.25f, 1f)) + scaleOut(xpSpring(0.25f, 1f), 0.9f)
    var lastJump by remember { mutableIntStateOf(0) }; if (jump != 0) lastJump = jump
    AnimatedVisibility(jump != 0, Modifier.align(if (lastJump < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 34.dp), enter = pop, exit = gone) {
        Row(Modifier.xpGlass().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(if (lastJump < 0) Icons.Default.FastRewind else Icons.Default.FastForward, null, Modifier.size(20.dp)); Text("${abs(lastJump)} s", fontSize = 14.sp, fontWeight = FontWeight.Bold) }
    }
    var lastC by remember { mutableIntStateOf(1) }; if (center != 0) lastC = center
    AnimatedVisibility(center != 0, Modifier.align(Alignment.Center), enter = pop, exit = gone) { Box(Modifier.size(64.dp).xpGlass(), Alignment.Center) { Icon(if (lastC == 1) Icons.Default.Pause else Icons.Default.PlayArrow, null, Modifier.size(34.dp)) } }
    var lastL by remember { mutableStateOf(Level(true, 0f)) }; if (level != null) lastL = level
    AnimatedVisibility(level != null, Modifier.align(if (lastL.bright) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 40.dp), enter = pop, exit = gone) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(46.dp).height(150.dp).xpGlass(RoundedCornerShape(23.dp)), Alignment.BottomCenter) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(lastL.v).background(Color(0xE6FFFFFF)))
                Icon(if (lastL.bright) Icons.Default.LightMode else if (lastL.v == 0f) Icons.Default.VolumeOff else Icons.Default.VolumeUp, null, Modifier.padding(bottom = 13.dp).size(21.dp), tint = if (lastL.v > 0.16f) Color(0xFF17090B) else Color.White)
            }
            Text("${(lastL.v * 100).roundToInt()}%", Modifier.padding(top = 7.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
    var lastS by remember { mutableFloatStateOf(2f) }; if (held != null) lastS = held
    AnimatedVisibility(held != null, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 14.dp), enter = pop, exit = gone) {
        Row(Modifier.xpGlass().padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            Text(speedName(lastS), fontSize = 15.sp, fontWeight = FontWeight.Bold)
            val at by animateFloatAsState((lastS - 0.5f) / 3.5f, xpSpring(0.25f, 0.8f), label = "sp")
            Box(Modifier.width(92.dp).height(4.dp).clip(CircleShape).background(Color(0x4DFFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(at.coerceIn(0f, 1f)).background(XpRed)) }
            Icon(Icons.Default.FastForward, null, Modifier.size(18.dp))
        }
    }
    var lastZ by remember { mutableStateOf("") }; if (zoom != null) lastZ = zoom
    AnimatedVisibility(zoom != null, Modifier.align(Alignment.TopCenter).padding(top = 14.dp), enter = pop, exit = gone) { Text(lastZ, Modifier.xpGlass().padding(horizontal = 16.dp, vertical = 9.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun PlayKey(now: MusicPlayer.Now, size: Dp, onTouch: () -> Unit) {
    Box(Modifier.size(size).press(0.88f) { MusicPlayer.toggle(); onTouch() }.clip(CircleShape).then(if (now.buffering) Modifier.background(Color(0x990B0809)) else Modifier.background(XpPlay)), Alignment.Center) {
        if (now.buffering) XpWait(size * 0.62f) else SurfPlayMark(now.playing, size * 0.52f, Color.White)
    }
}

@Composable
private fun PageControls(v: SurfVid, now: MusicPlayer.Now, panel: Morph, drag: Float?, onDrag: (Float?) -> Unit, go: (Int) -> Unit, onTouch: () -> Unit) {
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp)).background(XpShade)) {
        Row(Modifier.align(Alignment.TopEnd).padding(10.dp), Arrangement.spacedBy(8.dp)) {
            GlassPill(v.name, null, Modifier.grows(panel, "q"), 40.dp) { panel.toggle("q"); onTouch() }
            GlassIcon(Icons.Default.MoreHoriz, "More", Modifier.grows(panel, "m"), 40.dp) { panel.toggle("m"); onTouch() }
        }
        Box(Modifier.align(Alignment.Center)) { PlayKey(now, 60.dp, onTouch) }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 16.dp, end = 6.dp, bottom = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { SurfTimes(v, now, drag, Modifier.weight(1f)); XpRoundIcon(Icons.Default.Fullscreen, "Full screen", 26.dp) { go(SurfTune.WIDE) } }
            SurfLine(v, now, false, drag, onDrag, Modifier.padding(end = 10.dp).offset(y = (-6).dp), onTouch)
        }
    }
}
@Composable
private fun SurfTimes(v: SurfVid, now: MusicPlayer.Now, drag: Float?, modifier: Modifier) =
    Text("${xpClock(drag?.let { (it * now.durMs).toLong() } ?: v.posMs)} / ${xpClock(now.durMs)}", modifier, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)

@Composable
private fun WideControls(v: SurfVid, now: MusicPlayer.Now, panel: Morph, drag: Float?, onDrag: (Float?) -> Unit, onLock: () -> Unit, go: (Int) -> Unit, onTouch: () -> Unit) {
    Box(Modifier.fillMaxSize().background(XpShade).windowInsetsPadding(WindowInsets.displayCutout)) {
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = 92.dp, end = 44.dp, top = 24.dp), Arrangement.spacedBy(10.dp), Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(now.track?.title.orEmpty(), fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(now.track?.artist.orEmpty(), Modifier.padding(top = 2.dp), fontSize = 13.sp, color = Color(0xCCFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            GlassPill(v.name, null, Modifier.grows(panel, "q"), after = Icons.Default.KeyboardArrowDown) { panel.toggle("q"); onTouch() }
            GlassIcon(Icons.Default.Close, "Leave full screen") { go(SurfTune.PAGE) }
        }
        GlassIcon(Icons.Default.LockOpen, "Lock", Modifier.align(Alignment.CenterStart).padding(start = 26.dp), 48.dp) { panel.close(); onLock(); onTouch() }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 92.dp, end = 44.dp, bottom = 18.dp)) {
            SurfTimes(v, now, drag, Modifier.fillMaxWidth())
            SurfLine(v, now, true, drag, onDrag, Modifier, onTouch)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                GlassPill("Audio & Subtitles", Icons.Default.Subtitles, Modifier.grows(panel, "a")) { panel.toggle("a"); onTouch() }
                GlassPill("Up next", Icons.Default.PlaylistPlay, Modifier.grows(panel, "n")) { panel.toggle("n"); onTouch() }
                Spacer(Modifier.weight(1f))
                PlayKey(now, 58.dp, onTouch)
                GlassIcon(Icons.Default.MoreHoriz, "More", Modifier.grows(panel, "m")) { panel.toggle("m"); onTouch() }
            }
        }
    }
}

/** Upright: the picture and the words are the page; the buttons come with a tap. */
@Composable
private fun TallControls(v: SurfVid, now: MusicPlayer.Now, panel: Morph, drag: Float?, onDrag: (Float?) -> Unit, fill: Boolean, onFill: (Boolean) -> Unit, go: (Int) -> Unit, onTouch: () -> Unit) {
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 18.dp)) {
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            GlassIcon(Icons.Default.KeyboardArrowDown, "Close the video") { go(SurfTune.SONG) }
            Spacer(Modifier.weight(1f))
            GlassIcon(if (fill) Icons.Default.FitScreen else Icons.Default.Fullscreen, if (fill) "Show the whole picture" else "Fill the screen") { onFill(!fill); onTouch() }
            GlassIcon(Icons.Default.ScreenRotation, "Turn sideways") { go(SurfTune.WIDE) }
            GlassPill(v.name, null, Modifier.grows(panel, "q"), 44.dp) { panel.toggle("q"); onTouch() }
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = 12.dp)) {
            Text(now.track?.title.orEmpty(), fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(now.track?.artist.orEmpty(), fontSize = 14.sp, color = Color(0xCCFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
            SurfLine(v, now, false, drag, onDrag, Modifier.padding(top = 6.dp), onTouch)
            SurfTimes(v, now, drag, Modifier)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(30.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                GlassIcon(Icons.Default.SkipPrevious, "Previous", size = 54.dp) { MusicPlayer.previous(); onTouch() }
                Box(Modifier.size(72.dp).press(0.88f) { MusicPlayer.toggle(); onTouch() }.clip(CircleShape).background(Color.White), Alignment.Center) { if (now.buffering) XpWait(42.dp) else SurfPlayMark(now.playing, 38.dp, Color.Black) }
                GlassIcon(Icons.Default.SkipNext, "Next", size = 54.dp) { MusicPlayer.next(); onTouch() }
            }
        }
    }
}

/** The timeline: it grows under the finger and shows the picture there; the video moves when you let go. */
@Composable
private fun SurfLine(v: SurfVid, now: MusicPlayer.Now, wide: Boolean, drag: Float?, onDrag: (Float?) -> Unit, modifier: Modifier, onTouch: () -> Unit) {
    val grow by animateFloatAsState(if (drag != null) 1f else 0f, xpSpring(0.3f, 0.75f), label = "line")
    val set by rememberUpdatedState(onDrag); val touched by rememberUpdatedState(onTouch); val dur by rememberUpdatedState(now.durMs)
    BoxWithConstraints(modifier.fillMaxWidth().height(34.dp)) {
        if (drag != null) SurfPeek(now, wide, drag, maxWidth)
        Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitEachGesture {
                val d = awaitFirstDown(); d.consume()
                var f = (d.position.x / size.width).coerceIn(0f, 1f); set(f)
                var ok = true
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id }
                    if (c == null) { ok = false; break }
                    if (!c.pressed) { c.consume(); break }
                    f = (c.position.x / size.width).coerceIn(0f, 1f); set(f); c.consume()
                }
                if (ok && dur > 0) MusicPlayer.seekTo((f * dur).toLong())
                set(null); touched()
            }
        }) {
            val all = now.durMs.coerceAtLeast(1).toFloat()
            val at = drag ?: (v.posMs / all).coerceIn(0f, 1f); val buf = (v.bufMs / all).coerceIn(0f, 1f)
            val h = (4f + 3f * grow).dp.toPx(); val y = size.height / 2f - h / 2f; val r = CornerRadius(h / 2f)
            drawRoundRect(Color(0x4DFFFFFF), Offset(0f, y), Size(size.width, h), r); drawRoundRect(Color(0x59FFFFFF), Offset(0f, y), Size(size.width * buf, h), r)
            drawRoundRect(XpRed, Offset(0f, y), Size(size.width * at, h), r); drawCircle(XpRed, (6f + 4f * grow).dp.toPx(), Offset(size.width * at, size.height / 2f))
        }
    }
}
@Composable
private fun SurfPeek(now: MusicPlayer.Now, wide: Boolean, at: Float, w: Dp) {
    val ctx = LocalContext.current
    val ms = (at * now.durMs).toLong(); val vid = now.track?.id?.removePrefix("yt:").orEmpty()
    val board = remember(vid) { YtDirect.extrasOf[vid]?.storyboard?.let { XpressBoard.of(it) } }
    val tile = board?.tile(ms, now.durMs)
    var sheet by remember { mutableStateOf<Pair<String, ImageBitmap>?>(null) }
    LaunchedEffect(tile?.url) { tile?.url?.let { u -> XpressBoard.sheet(ctx, u)?.let { sheet = u to it } } }
    val pw = if (wide) 176.dp else 128.dp
    val x by animateDpAsState((w * at - pw / 2).coerceIn(0.dp, (w - pw).coerceAtLeast(0.dp)), xpSpring(0.18f, 0.9f), label = "peek")
    val s = sheet
    val ph = if (board != null && tile != null && s != null) pw * (board.h.toFloat() / board.w).coerceAtMost(1f) else 0.dp
    Column(Modifier.offset(x = x, y = -(ph + 38.dp)).wrapContentHeight(Alignment.Top, unbounded = true).width(pw), horizontalAlignment = Alignment.CenterHorizontally) {
        if (board != null && tile != null && s != null) Canvas(Modifier.size(pw, ph).xpGlass(RoundedCornerShape(14.dp))) {
            val tw = s.second.width / board.cols; val th = s.second.height / board.rows
            if (s.first == tile.url && tw > 0 && th > 0 && (tile.y + 1) * th <= s.second.height) drawImage(s.second, IntOffset(tile.x * tw, tile.y * th), IntSize(tw, th), dstSize = IntSize(size.width.toInt(), size.height.toInt()))
        }
        Text(xpClock(ms), Modifier.padding(top = 5.dp).clip(CircleShape).background(Color(0xB3000000)).padding(horizontal = 9.dp, vertical = 3.dp), fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Swiped up in the middle of the sideways player: the next songs slide up with the finger. */
@Composable
private fun SurfTray(tray: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>, now: MusicPlayer.Now) {
    val scope = rememberCoroutineScope()
    val open by remember { derivedStateOf { tray.value > 0.001f } }
    if (!open) return
    val queue by MusicPlayer.queue.collectAsStateWithLifecycle()
    fun close(v: Float = 0f) { scope.launch { tray.animateTo(0f, xpSpring(0.36f, 0.95f), v) } }
    Box(Modifier.fillMaxSize()) {
        val up by remember { derivedStateOf { tray.value > 0.6f } }
        if (up) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { close() } })
        BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.62f).graphicsLayer { translationY = (1f - tray.value) * size.height }
            .xpGlass(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp), Color(0xF0150E10)).pointerInput(Unit) {
                val vt = VelocityTracker()
                detectVerticalDragGestures(onDragStart = { vt.resetTracking() }, onDragCancel = { scope.launch { tray.animateTo(1f, xpSpring()) } }, onDragEnd = {
                    val vel = vt.calculateVelocity().y
                    if (tray.value < 0.7f || vel > 700.dp.toPx()) close(-vel / size.height) else scope.launch { tray.animateTo(1f, xpSpring(0.36f, 0.8f), -vel / size.height) }
                }) { c, dy -> c.consume(); vt.addPosition(c.uptimeMillis, c.position); val to = (tray.value - dy / size.height).coerceIn(0f, 1.05f); scope.launch { tray.snapTo(to) } }
            }) {
            val tall = (maxHeight - 118.dp).coerceIn(70.dp, 190.dp)
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 9.dp).size(40.dp, 4.dp).clip(CircleShape).background(Color(0x66FFFFFF)))
                Text("Up next", Modifier.padding(start = 30.dp, top = 9.dp, bottom = 11.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                LazyRow(contentPadding = PaddingValues(horizontal = 30.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val first = now.index + 1
                    itemsIndexed(queue.drop(first), key = { i, q -> "$i${q.id}" }) { i, q ->
                        Column(Modifier.width(tall * 16f / 9f).press(0.96f) { close(); MusicPlayer.jumpTo(first + i) }) {
                            SurfCover(wideArt(q), q.title, q.artist, Color(0xFF2A2023), Modifier.fillMaxWidth().height(tall).clip(RoundedCornerShape(18.dp)), wide = true, px = 720)
                            Text(q.title, Modifier.padding(top = 7.dp), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(q.artist, fontSize = 12.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
private fun wideArt(q: LiveServer.Track) = if (q.id.startsWith("yt:")) "https://i.ytimg.com/vi/${q.id.removePrefix("yt:")}/hqdefault.jpg" else q.artworkURL

// ───────────── what is inside the panels ─────────────

private class Tile(val icon: ImageVector?, val name: String, val note: String, val on: Boolean = false, val go: () -> Unit)
@Composable
private fun Tiles(across: Int, l: List<Tile>) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    l.chunked(across).forEach { r -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        r.forEach { c -> Row(Modifier.weight(1f).heightIn(min = if (across > 2) 38.dp else 46.dp).press(0.96f, c.go).clip(RoundedCornerShape(14.dp)).background(if (c.on || c.note == "on") Color(0x4DFFFFFF) else Color(0x17FFFFFF)).padding(horizontal = 11.dp, vertical = 6.dp),
            if (across > 2) Arrangement.Center else Arrangement.Start, Alignment.CenterVertically) {
            if (c.icon != null) { Icon(c.icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(9.dp)) }
            Text(c.name, if (across > 2) Modifier else Modifier.weight(1f), fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (c.note.isNotEmpty()) Text(c.note, Modifier.padding(start = 6.dp), fontSize = 12.sp, color = Color(0xB8FFFFFF), maxLines = 1)
        } }
        repeat(across - r.size) { Spacer(Modifier.weight(1f)) }
    } }
}

@Composable
private fun SurfPanel(k: String, v: SurfVid, panel: Morph, zoom: XpZoom, wide: Boolean, now: MusicPlayer.Now) {
    val ctx = LocalContext.current
    var sub by remember(k) { mutableStateOf(k) }
    val sound by MusicSound.state.collectAsState()
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp).padding(top = if (k == "q" || k == "m") 12.dp else 4.dp, bottom = 10.dp)) {
        if (sub != k) Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            XpRoundIcon(Icons.Default.KeyboardArrowLeft, "Back", 26.dp) { sub = k }
            Text(when (sub) { "speed" -> "Speed"; "sleep" -> "Sleep timer"; else -> "Audio & Subtitles" }, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        when (sub) {
            "q" -> if (v.sizes.isEmpty()) Text("The sizes show once the video starts.", Modifier.padding(10.dp), fontSize = 13.sp, color = XpSub)
                else Tiles(3, listOf(Tile(null, "Auto", "", v.quality == SurfVid.AUTO) { v.quality = SurfVid.AUTO; panel.close() }) + v.sizes.map { s -> Tile(null, "${s}p", "", v.quality == s) { v.quality = s; panel.close() } })
            "a" -> {
                var s by SurfSubs.style; var on by SurfSubs.on
                Text("Subtitles · the song's lyrics", Modifier.padding(start = 6.dp, top = 4.dp, bottom = 8.dp), fontSize = 13.sp, color = XpSub)
                Tiles(2, listOf(Tile(Icons.Default.Subtitles, "On", "", on) { on = true }, Tile(Icons.Default.SubtitlesOff, "Off", "", !on) { on = false }))
                Text("Look", Modifier.padding(start = 6.dp, top = 12.dp, bottom = 8.dp), fontSize = 13.sp, color = XpSub)
                Tiles(3, listOf(0.85f to "Small", 1f to "Normal", 1.3f to "Large").map { (z, n) -> Tile(null, n, "", s.size == z) { s = s.copy(size = z) } } +
                    listOf(Tile(null, "White", "", !s.yellow) { s = s.copy(yellow = false) }, Tile(null, "Yellow", "", s.yellow) { s = s.copy(yellow = true) }, Tile(null, "Box", "", s.box) { s = s.copy(box = !s.box) }))
                Text("Sound", Modifier.padding(start = 6.dp, top = 12.dp, bottom = 8.dp), fontSize = 13.sp, color = XpSub)
                Tiles(2, listOf(Tile(Icons.Default.Equalizer, "Equaliser", sound.preset) { panel.close(); SurfTune.view.intValue = if (wide) SurfTune.PAGE else SurfTune.view.intValue; SurfTune.sound.value = true }))
            }
            "n" -> {
                val queue by MusicPlayer.queue.collectAsStateWithLifecycle()
                Text("Up next", Modifier.padding(start = 6.dp, bottom = 6.dp), fontSize = 13.sp, color = XpSub)
                queue.drop(now.index + 1).take(14).forEachIndexed { i, q ->
                    Row(Modifier.fillMaxWidth().press(0.97f) { panel.close(); MusicPlayer.jumpTo(now.index + 1 + i) }.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        SurfCover(wideArt(q), q.title, q.artist, Color(0xFF2A2023), Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(13.dp)), wide = true, px = 320)
                        Column(Modifier.padding(start = 11.dp)) {
                            Text(q.title, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(q.artist, fontSize = 12.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            "speed" -> Tiles(3, listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).map { s -> Tile(null, if (s == 1f) "Normal" else speedName(s), "", sound.speed == s) { MusicSound.apply(ctx, sound.copy(speed = s)); panel.close() } })
            "sleep" -> Tiles(3, listOf(10, 20, 30, 45, 60, 90).map { m -> Tile(null, "$m min", "") { MusicPlayer.sleepIn(m * 60_000L); Snack.show("Music stops in $m minutes"); panel.close() } })
            else -> Tiles(2, buildList {
                if (!wide) add(Tile(Icons.Default.Subtitles, "Audio & Subtitles", "") { sub = "a" })
                add(Tile(Icons.Default.Speed, "Speed", speedName(sound.speed)) { sub = "speed" })
                add(Tile(Icons.Default.Bedtime, "Sleep timer", "") { sub = "sleep" })
                if (wide) add(Tile(Icons.Default.ZoomOutMap, "Free zoom", if (zoom.free) "on" else "off") { zoom.free = !zoom.free; zoom.step = 0; zoom.label = if (zoom.free) "Pinch anywhere, drag to move" else "Pinch to fill"; panel.close() })
                if (wide) add(Tile(Icons.Default.AspectRatio, "Picture", listOf("original", "fill", "cinematic")[zoom.step]) { zoom.free = false; zoom.step = (zoom.step + 1) % 3 })
                add(Tile(Icons.Default.Repeat, "Repeat", if (now.repeat == androidx.media3.common.Player.REPEAT_MODE_OFF) "off" else "on") { MusicPlayer.cycleRepeat() })
                add(Tile(Icons.Default.SkipPrevious, "Previous", "") { MusicPlayer.previous(); panel.close() })
                add(Tile(Icons.Default.SkipNext, "Next", "") { MusicPlayer.next(); panel.close() })
            })
        }
    }
}
