package com.example.streamnest

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

// The one video picture of Xpress and everything on it. It is never reloaded: the small player, the video page and full
// screen are the same surface, moved and resized by springs that follow the finger.
// Gestures are Xstream's own (PlayerScreen.kt), with the same settings (Settings › Gestures & controls).

/** Places, in px: the video page's picture and the room for the small player ([XpBox]). */
internal class StageGeo(val pageX: Float, val pageY: Float, val pageW: Float, val pageH: Float,
    /** The room the floating box may use, its sizes (smallest, usual, biggest width) and how fast a throw is. */
    val l: Float, val t: Float, val r: Float, val b: Float, val least: Float, val usual: Float, val most: Float, val fling: Float)

/** The picture's place for [XpState.page] (0 = small player, 1 = video page), or the whole screen with [XpState.lift]. */
private fun Modifier.staged(st: XpState, g: StageGeo, wide: Boolean): Modifier = (if (wide) fillMaxSize() else layoutAt(g.pageX, g.pageY, g.pageW, g.pageH)).stageLayer(st, g, wide)
private fun Modifier.stageLayer(st: XpState, g: StageGeo, wide: Boolean): Modifier = if (wide) graphicsLayer {
    val d = st.lift.value.coerceIn(0f, 1f)
    val s = 1f - 0.24f * d
    scaleX = s; scaleY = s; translationY = d * size.height * 0.30f
    shape = RoundedCornerShape(30.dp * d); clip = d > 0f && st.play.web == null
} else graphicsLayer {
        val q = st.page.value
        val s = lerp(st.box.w(g) / g.pageW, 1f, q).coerceAtLeast(0.05f)
        val up = (-st.lift.value).coerceIn(0f, 1f)
        val z = s * (1f + 0.05f * up)
        transformOrigin = TransformOrigin(0f, 0f)
        scaleX = z; scaleY = z
        val x0 = st.box.x.value; val y0 = st.box.y.value
        translationX = lerp(x0, g.pageX, q) - g.pageX - g.pageW * (z - s) / 2f
        translationY = lerp(y0, g.pageY, q) - g.pageY - up * 26.dp.toPx()
        // A web page inside a see-through or rounded layer can draw black: it stays plain.
        val page = st.play.web != null
        alpha = if (page) 1f else st.sinkAlpha()
        shape = RoundedCornerShape((lerp(18f, 26f, q.coerceIn(0f, 1f)).dp.toPx() / z)); clip = !page
    }

private fun Modifier.layoutAt(x: Float, y: Float, w: Float, h: Float): Modifier = offset { IntOffset(x.roundToInt(), y.roundToInt()) }.layout { m, _ ->
    val p = m.measure(androidx.compose.ui.unit.Constraints.fixed(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)))
    layout(p.width, p.height) { p.place(0, 0) }
}

/** How the picture fills a full screen, as in Xstream: Original, Zoomed to fill, Cinematic zoom; or Free zoom to any size. */
@Stable
internal class XpZoom {
    /** Every video starts zoomed until no edge stays empty; what you choose holds for that video. */
    var step by mutableIntStateOf(1)
    var seenFor: String? = null
    var told = false
    var free by mutableStateOf(false)
    val scale = Animatable(1f)
    val x = Animatable(0f)
    val y = Animatable(0f)
    var label by mutableStateOf<String?>(null)
    /** The scale of [step] for a picture of shape [ratio] on a w × h screen. */
    fun target(s: Int, ratio: Float, w: Float, h: Float): Float {
        val screen = if (h > 0) w / h else 1f
        val fill = max(ratio / screen, screen / ratio)
        return when (s) { 0 -> 1f; 1 -> fill; else -> fill * 1.2f }
    }
}

private class Hud(val bright: Boolean, val level: Float)

/** Video, gestures and controls. */
@Composable
internal fun Stage(st: XpState, v: XpItem, g: StageGeo, texts: Map<String, String>, surface: @Composable () -> Unit) {
    val p = st.play
    val ctx = LocalContext.current
    val act = ctx as? Activity
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val wide = st.full || st.pip
    val zoom = st.zoom
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var shown by remember(v.id) { mutableStateOf(false) }
    var touch by remember { mutableIntStateOf(0) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var hud by remember { mutableStateOf<Hud?>(null) }
    var jumpSum by remember { mutableIntStateOf(0) }
    var jumpAt by remember { mutableIntStateOf(0) }
    var center by remember { mutableIntStateOf(0) }
    var tapJob by remember { mutableStateOf<Job?>(null) }
    val panel = st.panel
    LaunchedEffect(shown, touch, p.playing, drag != null, panel.key) { if (shown && p.playing && drag == null && panel.key == null) { delay(3_000); shown = false } }
    SideEffect { st.controls = shown }
    LaunchedEffect(jumpAt) { if (jumpSum != 0) { delay(700); jumpSum = 0 } }
    LaunchedEffect(center) { if (center != 0) { delay(450); center = 0 } }
    LaunchedEffect(zoom.label) { if (zoom.label != null) { delay(1_400); zoom.label = null } }
    // The screen's own brightness comes back outside full screen.
    LaunchedEffect(st.full, v.id) {
        shown = false; panel.drop(); st.locked = false
        if (st.full && zoom.seenFor != v.id) {
            zoom.seenFor = v.id; zoom.free = false
            // YouTube's own player keeps its shape: its buttons would be cut off.
            zoom.step = if (p.web == null) 1 else 0; zoom.scale.snapTo(1f)
            if (p.web == null && !zoom.told) { zoom.told = true; zoom.label = "Fills the screen · pinch in for the whole picture" }
        }
        // Xstream's starting brightness (Settings › Playback › Brightness), or what was set by hand in this visit.
        if (st.full) (st.bright ?: st.startBright())?.let { b -> act?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = b } } }
        if (!st.full) { st.tray.snapTo(0f); act?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = -1f } } }
        st.lift.animateTo(0f, xpSpring(0.42f, 0.9f))
    }

    // 1 · the picture
    Box(Modifier.staged(st, g, wide).background(Color.Black)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
            LaunchedEffect(p.shape, w, h, zoom.step, zoom.free) { if (wide && !zoom.free) { launch { zoom.x.animateTo(0f, xpSpring()) }; launch { zoom.y.animateTo(0f, xpSpring()) }; zoom.scale.animateTo(zoom.target(zoom.step, p.shape, w, h), xpSpring(0.36f, 0.82f)) } }
            Box(Modifier.fillMaxSize().graphicsLayer {
                if (st.full && !st.pip) {
                    val t = st.tray.value
                    val k = zoom.scale.value * (1f - 0.16f * t)
                    scaleX = k; scaleY = k; translationX = zoom.x.value; translationY = zoom.y.value - size.height * 0.10f * t
                }
            }) {
                FillVideo(p.shape, !wide || st.pip) {
                    // Bars that are part of the file are pushed out of the frame.
                    if (p.web != null) surface() else Box(Modifier.fillMaxSize().clipToBounds()) { Box(Modifier.fillMaxSize().graphicsLayer { scaleX = 1f / (1f - 2f * p.cutX); scaleY = 1f / (1f - 2f * p.cutY) }) { surface() } }
                }
                if (!p.firstFrame) AsyncImage(v.thumb.ifEmpty { "https://i.ytimg.com/vi/${v.id}/hqdefault.jpg" }, null, Modifier.fillMaxSize(), contentScale = if (wide) ContentScale.Fit else ContentScale.Crop)
            }
        }
        if (!st.pip) SubLine(st, shown)
        val low by remember { derivedStateOf { st.page.value < 0.5f } }
        if (low && !wide) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(part(p)).height(9.dp).background(XpRed))
    }
    if (st.pip) return

    // 2 · the fingers
    val zones = Triple(texts["gestLeft"].orEmpty().ifBlank { "brightness" }, texts["gestMiddle"].orEmpty().ifBlank { "watchnext" }, texts["gestRight"].orEmpty().ifBlank { "volume" })
    val midW = (texts["gestMidWidth"]?.toFloatOrNull() ?: 0.5f).coerceIn(0.2f, 0.8f)
    val small = !wide && !st.big
    val area = if (wide) Modifier.fillMaxSize() else Modifier.layoutAt(g.pageX, g.pageY, g.pageW, g.pageH)
    val theirs = !small && p.web?.needsTouch == true   // YouTube's own player asks for the finger (an advert)
    if (small) FloatBox(st, g)
    else Box(if (theirs) area else area.pointerInput(v.id, wide, small, st.locked, zones, midW) {
        val slop = viewConfiguration.touchSlop
        val longMs = viewConfiguration.longPressTimeoutMillis
        var lastTapAt = 0L; var lastTapX = 0f
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val start = down.position
            // On a button: a tap is the button's, but a pull may start there too (the play button is where the thumb lands).
            val onButton = down.isConsumed
            if (st.locked && onButton) return@awaitEachGesture
            if (st.locked) {
                while (true) { if (awaitPointerEvent().changes.none { it.pressed }) break }
                shown = !shown; touch++; return@awaitEachGesture
            }
            // Taking hold of the picture stops its spring: it can be caught halfway.
            val page0 = st.page.value
            var mode = 0   // 1 brightness/volume · 2 hold speed · 3 pinch · 4 ignore · 5 up next · 6 move the zoomed picture · 7 page ⇄ small · 8 leave / enter full
            val zone = when { start.x < size.width * (0.5f - midW / 2f) -> zones.first; start.x > size.width * (0.5f + midW / 2f) -> zones.third; else -> zones.second }
            // Swipes from the top and bottom edge belong to the phone (status bar, home).
            val edge = wide && (start.y < size.height * 0.13f || start.y > size.height * 0.87f)
            val vt = VelocityTracker(); vt.addPosition(down.uptimeMillis, down.position)
            var level = 0f
            var pinch0 = 1f; var pinch = 1f; var scale0 = 1f; var zx0 = 0f; var zy0 = 0f; var c0 = Offset.Zero
            var lastStep = 0
            val downAt = android.os.SystemClock.uptimeMillis()
            fun clampX(s: Float) = (((s - 1f) * size.width) / 2f).coerceAtLeast(0f)
            fun clampY(s: Float) = (((s - 1f) * size.height) / 2f).coerceAtLeast(0f)
            while (true) {
                val wait = if (mode == 0 && !small) (longMs - (android.os.SystemClock.uptimeMillis() - downAt)).coerceAtLeast(1L) else Long.MAX_VALUE / 4
                val ev = withTimeoutOrNull(wait) { awaitPointerEvent() }
                if (ev == null) {
                    if (mode == 0) {
                        if (p.firstFrame && !v.live && !onButton) { mode = 2; p.hold(2f); shown = false; haptics.performHapticFeedback(HapticFeedbackType.LongPress) } else mode = 4
                    }
                    continue
                }
                val on = ev.changes.filter { it.pressed }
                if (on.isEmpty()) break
                if (on.size >= 2 && (mode == 0 || mode == 3 || mode == 6)) {
                    val d = (on[0].position - on[1].position).getDistance(); val cen = (on[0].position + on[1].position) / 2f
                    if (mode != 3) { mode = 3; shown = false; pinch0 = d.coerceAtLeast(1f); pinch = 1f; scale0 = zoom.scale.value; zx0 = zoom.x.value; zy0 = zoom.y.value; c0 = cen }
                    else pinch = d / pinch0
                    if (wide) {
                        val top = if (zoom.free) 5f else zoom.target(2, p.shape, size.width.toFloat(), size.height.toFloat()) * 1.08f
                        val s = (scale0 * pinch).coerceIn(if (zoom.free) 0.9f else 0.86f, top)
                        val k = s / scale0
                        val cx = c0.x - size.width / 2f; val cy = c0.y - size.height / 2f
                        val nx = if (zoom.free) (cx - (cx - zx0) * k + cen.x - c0.x).coerceIn(-clampX(s), clampX(s)) else 0f
                        val ny = if (zoom.free) (cy - (cy - zy0) * k + cen.y - c0.y).coerceIn(-clampY(s), clampY(s)) else 0f
                        scope.launch { zoom.scale.snapTo(s); zoom.x.snapTo(nx); zoom.y.snapTo(ny) }
                    }
                    ev.changes.forEach { it.consume() }
                    continue
                }
                val c = ev.changes.firstOrNull { it.id == down.id } ?: on.first()
                vt.addPosition(c.uptimeMillis, c.position)
                val d = c.position - start
                if (mode == 0 && c.isConsumed && c.position != c.previousPosition) mode = 4   // the timeline has it
                when (mode) {
                    0 -> {
                        val vertical = abs(d.y) > slop && abs(d.y) > abs(d.x)
                        when {
                            wide && zoom.free && zoom.scale.value > 1.01f && d.getDistance() > slop -> mode = 6
                            !wide && vertical && st.shut != null -> mode = 4   // in a film's page the finger scrolls the page
                            !wide && vertical && (small || d.y > 0) -> { mode = 7; shown = false; panel.close() }
                            !wide && vertical -> mode = 8
                            wide && vertical && edge -> mode = 4
                            wide && vertical && zone == "watchnext" -> { mode = if (d.y < 0) 5 else 8; shown = false; panel.close() }
                            wide && vertical && zone == "none" -> mode = 4
                            wide && vertical -> {
                                mode = 1
                                level = if (zone == "brightness") act?.window?.attributes?.screenBrightness?.let { if (it < 0f) 0.5f else it } ?: 0.5f else audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol
                            }
                            abs(d.x) > slop * 2 -> mode = 4
                        }
                    }
                    1 -> {
                        level = (level - (c.position.y - c.previousPosition.y) / (size.height * 0.8f)).coerceIn(0f, 1f)
                        if (zone == "brightness") st.bright = level.coerceAtLeast(0.01f)
                        if (zone == "brightness") act?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = level.coerceAtLeast(0.01f) } }
                        else runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (level * maxVol).roundToInt(), 0) }
                        hud = Hud(zone == "brightness", level); c.consume()
                    }
                    2 -> {
                        val step = (d.x / 36.dp.toPx()).toInt()
                        if (step != lastStep) { lastStep = step; val sp = (2f + 0.25f * step).coerceIn(0.5f, 4f); if (sp != p.held) { p.holdTo(sp); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
                        c.consume()
                    }
                    5 -> { val to = (-d.y / (size.height * 0.55f)).coerceIn(0f, 1.06f); scope.launch { st.tray.snapTo(to) }; c.consume() }
                    6 -> {
                        val s = zoom.scale.value; val m = c.position - c.previousPosition
                        val nx = (zoom.x.value + m.x).coerceIn(-clampX(s), clampX(s)); val ny = (zoom.y.value + m.y).coerceIn(-clampY(s), clampY(s))
                        scope.launch { zoom.x.snapTo(nx); zoom.y.snapTo(ny) }; c.consume()
                    }
                    7 -> {
                        // Down: the page's picture becomes the floating box, wherever that sits.
                        val to = (page0 - d.y / maxOf(st.box.y.value - g.pageY, size.height * 1.4f)).coerceIn(-0.03f, 1.04f)
                        scope.launch { st.page.snapTo(to) }; c.consume()
                    }
                    8 -> { val to = if (wide) (d.y / (size.height * 0.7f)).coerceIn(0f, 1f) else (d.y / 180.dp.toPx()).coerceIn(-1f, 0f); scope.launch { st.lift.snapTo(to) }; c.consume() }
                }
            }
            val vel = vt.calculateVelocity()
            when (mode) {
                0 -> {
                    val t = android.os.SystemClock.uptimeMillis()
                    if (onButton) {}
                    else if (small) st.show(true)
                    else if (t - lastTapAt < 300 && abs(start.x - lastTapX) < 120.dp.toPx()) {
                        tapJob?.cancel(); lastTapAt = 0L
                        when {
                            v.live && start.x !in size.width / 3f..size.width * 2 / 3f -> {}
                            start.x < size.width / 3f -> { p.jump(-10_000); jumpSum = (if (jumpSum < 0) jumpSum else 0) - 10; jumpAt++ }
                            start.x > size.width * 2 / 3f -> { p.jump(10_000); jumpSum = (if (jumpSum > 0) jumpSum else 0) + 10; jumpAt++ }
                            else -> { center = if (p.playing) 1 else 2; p.toggle() }
                        }
                    } else { lastTapAt = t; lastTapX = start.x; tapJob?.cancel(); tapJob = scope.launch { delay(240); shown = !shown; touch++ } }
                }
                1 -> hud = null
                2 -> p.hold(null)
                3 -> if (wide) {
                    if (zoom.free) { if (zoom.scale.value < 1.03f) scope.launch { launch { zoom.x.animateTo(0f, xpSpring()) }; launch { zoom.y.animateTo(0f, xpSpring()) }; zoom.scale.animateTo(1f, xpSpring(0.36f, 0.82f)) } }
                    else {
                        val same = zoom.target(1, p.shape, size.width.toFloat(), size.height.toFloat()) < 1.03f   // it already fills the screen
                        val to = when { pinch > 1.12f -> if (zoom.step == 0) (if (same) 2 else 1) else 2; pinch < 0.9f -> if (zoom.step == 2) (if (same) 0 else 1) else 0; else -> zoom.step }
                        if (to != zoom.step) { zoom.label = when (to) { 0 -> "Original"; 1 -> "Zoomed to fill"; else -> "Cinematic zoom" }; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); zoom.step = to }
                        else scope.launch { zoom.scale.animateTo(zoom.target(zoom.step, p.shape, size.width.toFloat(), size.height.toFloat()), xpSpring(0.36f, 0.78f)) }
                    }
                }
                5 -> { val open = st.tray.value > 0.3f || vel.y < -900.dp.toPx(); scope.launch { st.tray.animateTo(if (open) 1f else 0f, xpSpring(0.4f, 0.84f), -vel.y / (size.height * 0.55f)) } }
                7 -> { val v0 = -vel.y / maxOf(st.box.y.value - g.pageY, size.height * 1.4f); st.show(st.page.value + v0 * 0.18f > 0.5f, v0) }
                8 -> {
                    val go = if (wide) st.lift.value > 0.28f || vel.y > 900.dp.toPx() else st.lift.value < -0.3f || vel.y < -700.dp.toPx()
                    if (go) { st.full = !wide } else scope.launch { st.lift.animateTo(0f, xpSpring(0.38f, 0.8f)) }
                }
            }
        }
    }) {
    // 3 · what is written on it (inside the touch layer, so a pull can also start on a button)
    if (!small) Box(Modifier.fillMaxSize().stageLayer(st, g, wide).graphicsLayer { alpha = ((st.page.value - 0.7f) / 0.3f).coerceIn(0f, 1f) * (1f - st.tray.value * 1.6f).coerceIn(0f, 1f) * (1f - st.lift.value.coerceAtLeast(0f) * 2f).coerceIn(0f, 1f) * (if (panel.key != null) (1f - panel.p.value * 1.4f).coerceIn(0f, 1f) else 1f) }) {
        Bits(jumpSum, center, hud, p.held, zoom.label)
        // A marked part was jumped over: say so, with a way back.
        var lastSkip by remember { mutableStateOf<XpSkip?>(null) }; p.skipped?.let { lastSkip = it }
        val rise by animateDpAsState(if (shown) (if (st.full) 128.dp else 58.dp) else 16.dp, xpSpring(0.36f, 0.9f), label = "skip")
        AnimatedVisibility(p.skipped != null, Modifier.align(Alignment.BottomEnd).padding(end = if (st.full) 44.dp else 12.dp, bottom = rise), enter = fadeIn(xpSpring(0.25f, 1f)) + scaleIn(xpSpring(0.34f, 0.72f), 0.8f), exit = fadeOut(xpSpring(0.25f, 1f)) + scaleOut(xpSpring(0.25f, 1f), 0.9f)) {
            Row(Modifier.xpGlass(CircleShape, Color(0xE61A1214)).height(40.dp).padding(start = 15.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(lastSkip?.let { XpressSkips.said(it.kind) }.orEmpty(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("Undo", Modifier.padding(start = 10.dp).press(0.92f) { p.undoSkip() }.clip(CircleShape).background(Color(0x33FFFFFF)).padding(horizontal = 12.dp, vertical = 6.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        val err = if (BuildConfig.SMOKE) null else p.error   // the emulator can't play: its check still needs to see the controls
        when {
            err != null -> Column(Modifier.fillMaxSize().background(Color(0xD90B0809)).padding(20.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Text(err, fontSize = 14.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { if (p.needsSignIn && st.shut == null) XpPill("Sign in", true) { st.go(XpRoute.SignIn) }; XpPill("Try again", !p.needsSignIn || st.shut != null) { p.again() }; if (!st.full) XpPill("Open YouTube", false) { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://youtu.be/${v.id}"))) } }; if (st.full) XpPill("Leave full screen", false) { st.full = false } }
            }
            p.loading && !shown -> XpWait(if (st.full) 54.dp else 44.dp, Modifier.align(Alignment.Center))
        }
        // 0.9.81: on weak internet it says so while it waits.
        if (err == null) WeakLine(p.weakLine, Modifier.align(Alignment.Center).padding(top = if (st.full) 120.dp else 96.dp))
        NextCard(st, err == null)
        AnimatedVisibility(shown && err == null && st.nextUp == null, Modifier.fillMaxSize(), enter = fadeIn(xpSpring(0.3f, 1f)), exit = fadeOut(xpSpring(0.3f, 1f))) {
            if (st.locked) Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) { GlassIcon(Icons.Default.Lock, "Unlock", Modifier.align(Alignment.CenterStart).padding(start = 26.dp), 48.dp) { st.locked = false; touch++ } }
            else if (st.full) FullControls(st, v, drag, { drag = it }) { touch++ }
            else PageControls(st, v, drag, { drag = it }) { touch++ }
        }
    }
    }
    if (st.full) Tray(st, v)
}

@Composable private fun density(): Float = LocalDensity.current.density
private fun part(p: XpressPlayer) = if (p.durMs > 0) (p.posMs.toFloat() / p.durMs).coerceIn(0f, 1f) else 0f

/** The video is over: what comes next, and how long until it starts. */
@Composable
private fun BoxScope.NextCard(st: XpState, on: Boolean) {
    var last by remember { mutableStateOf<XpItem?>(null) }; st.nextUp?.let { last = it }
    AnimatedVisibility(on && st.nextUp != null, Modifier.fillMaxSize(), enter = fadeIn(xpSpring(0.3f, 1f)), exit = fadeOut(xpSpring(0.25f, 1f))) {
        val n = last ?: return@AnimatedVisibility
        Column(Modifier.fillMaxSize().background(Color(0xC70B0809)).padding(horizontal = 16.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Text("Up next in ${st.nextIn}", fontSize = 13.sp, color = Color(0xFFDDD2D4))
            Row(Modifier.padding(top = 10.dp, bottom = 14.dp).widthIn(max = 420.dp), verticalAlignment = Alignment.CenterVertically) {
                Thumb(st, n, Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(13.dp)))
                Column(Modifier.weight(1f, fill = false).padding(start = 12.dp)) {
                    Text(n.title, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(n.channel, fontSize = 12.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { XpPill("Cancel", false) { st.cancelNext() }; XpPill("Play now", true) { st.next() } }
        }
    }
}

/** Subtitles: over the picture, gliding up while the controls show. */
@Composable
private fun BoxScope.SubLine(st: XpState, controls: Boolean) {
    val p = st.play
    if (p.cues.isEmpty() || (!st.full && !st.big)) return
    var now by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(p.cues) { while (true) { now = XpressSubs.at(p.cues, p.nowMs()); delay(80) } }
    val up by animateDpAsState(if (controls) (if (st.full) 118.dp else 52.dp) else (if (st.full) 26.dp else 10.dp), xpSpring(0.36f, 0.9f), label = "subs")
    now?.let {
        val s = st.subStyle
        Text(it, Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp).padding(bottom = up).then(if (s.box) Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xB3000000)).padding(horizontal = 9.dp, vertical = 4.dp) else Modifier),
            fontSize = (if (st.full) 19f else 13.5f).times(s.size).sp, lineHeight = (if (st.full) 25f else 18f).times(s.size).sp, fontWeight = FontWeight.SemiBold, color = if (s.yellow) Color(0xFFFFE26A) else Color.White, textAlign = TextAlign.Center,
            style = androidx.compose.material3.LocalTextStyle.current.copy(shadow = androidx.compose.ui.graphics.Shadow(Color.Black, Offset(0f, 2f), 7f)))
    }
}
internal data class SubStyle(val size: Float = 1f, val yellow: Boolean = false, val box: Boolean = false)

/** Small answers to the fingers: ±10 s, play/pause, brightness and volume, hold speed, zoom name. */
@Composable
private fun BoxScope.Bits(jump: Int, center: Int, hud: Hud?, held: Float?, zoom: String?) {
    val pop = fadeIn(xpSpring(0.2f, 1f)) + scaleIn(xpSpring(0.3f, 0.7f), 0.8f); val gone = fadeOut(xpSpring(0.25f, 1f)) + scaleOut(xpSpring(0.25f, 1f), 0.9f)
    var lastJump by remember { mutableIntStateOf(0) }; if (jump != 0) lastJump = jump
    AnimatedVisibility(jump != 0, Modifier.align(if (lastJump < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 34.dp), enter = pop, exit = gone) {
        Row(Modifier.xpGlass().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Icon(if (lastJump < 0) Icons.Default.FastRewind else Icons.Default.FastForward, null, Modifier.size(20.dp)); Text("${abs(lastJump)} s", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
    var lastC by remember { mutableIntStateOf(1) }; if (center != 0) lastC = center
    AnimatedVisibility(center != 0, Modifier.align(Alignment.Center), enter = pop, exit = gone) { Box(Modifier.size(64.dp).xpGlass(), Alignment.Center) { Icon(if (lastC == 1) Icons.Default.Pause else Icons.Default.PlayArrow, null, Modifier.size(34.dp)) } }
    var lastH by remember { mutableStateOf(Hud(true, 0f)) }; if (hud != null) lastH = hud
    AnimatedVisibility(hud != null, Modifier.align(if (lastH.bright) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 40.dp), enter = pop, exit = gone) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(46.dp).height(150.dp).xpGlass(RoundedCornerShape(23.dp)), Alignment.BottomCenter) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(lastH.level).background(Color(0xE6FFFFFF)))
                Icon(if (lastH.bright) Icons.Default.LightMode else if (lastH.level == 0f) Icons.Default.VolumeOff else Icons.Default.VolumeUp, null, Modifier.padding(bottom = 13.dp).size(21.dp), tint = if (lastH.level > 0.16f) Color(0xFF17090B) else Color.White)
            }
            Text("${(lastH.level * 100).roundToInt()}%", Modifier.padding(top = 7.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
    var lastS by remember { mutableFloatStateOf(2f) }; if (held != null) lastS = held
    AnimatedVisibility(held != null, Modifier.align(Alignment.TopCenter).padding(top = 14.dp), enter = pop, exit = gone) {
        Row(Modifier.xpGlass().padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
            Text(speedName(lastS), fontSize = 15.sp, fontWeight = FontWeight.Bold)
            // The line shows how far a slide can go: 0.5x to 4x.
            val at by animateFloatAsState((lastS - 0.5f) / 3.5f, xpSpring(0.25f, 0.8f), label = "sp")
            Box(Modifier.width(92.dp).height(4.dp).clip(CircleShape).background(Color(0x4DFFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(at.coerceIn(0f, 1f)).background(XpRed)) }
            Icon(Icons.Default.FastForward, null, Modifier.size(18.dp))
        }
    }
    var lastZ by remember { mutableStateOf("") }; if (zoom != null) lastZ = zoom
    AnimatedVisibility(zoom != null, Modifier.align(Alignment.TopCenter).padding(top = 14.dp), enter = pop, exit = gone) { Text(lastZ, Modifier.xpGlass().padding(horizontal = 16.dp, vertical = 9.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
}
internal fun speedName(s: Float) = (if (s % 1f == 0f) s.toInt().toString() else s.toString()) + "x"

@Composable
private fun PlayButton(p: XpressPlayer, size: Dp, onTouch: () -> Unit) {
    Box(Modifier.size(size).press(0.88f) { p.toggle(); onTouch() }.clip(CircleShape).then(if (p.loading) Modifier.background(Color(0x990B0809)) else Modifier.background(XpPlay)), Alignment.Center) {
        if (p.loading) XpWait(size * 0.62f)
        else Icon(when { p.ended -> Icons.Default.Replay; p.playing -> Icons.Default.Pause; else -> Icons.Default.PlayArrow }, "Play or pause", Modifier.size(size * 0.54f))
    }
}
private fun sizeName(s: Int) = if (s >= 4320) "8K" else if (s >= 2160) "4K" else "${s}p"
internal fun openName(q: Int) = when (q) { XpressPlayer.MAX -> "Highest"; XpressPlayer.AUTO -> "Auto"; else -> sizeName(q) }
private fun qualityName(p: XpressPlayer) = when { p.web != null -> "YouTube"; p.quality == XpressPlayer.AUTO -> if (p.size > 0) "Auto ${p.size}p" else "Auto"; p.size > 0 -> "${p.size}p"; else -> "Quality" }

/** On the video page: small set of controls, everything else under More. */
@Composable
private fun PageControls(st: XpState, v: XpItem, drag: Float?, onDrag: (Float?) -> Unit, onTouch: () -> Unit) {
    val p = st.play
    Box(Modifier.fillMaxSize().background(XpShade)) {
        val shut = st.shut
        if (shut == null) GlassIcon(Icons.Default.KeyboardArrowDown, "Make small", Modifier.align(Alignment.TopStart).padding(10.dp), 40.dp) { st.show(false) }
        else Row(Modifier.align(Alignment.TopStart).padding(10.dp), Arrangement.spacedBy(8.dp)) {
            GlassIcon(Icons.Default.Close, "Stop the trailer", size = 40.dp) { shut() }
            GlassIcon(if (p.muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp, if (p.muted) "Sound on" else "Sound off", size = 40.dp) { p.mute(!p.muted); onTouch() }
        }
        val ctx = LocalContext.current
        Row(Modifier.align(Alignment.TopEnd).padding(10.dp), Arrangement.spacedBy(8.dp)) {
            GlassIcon(Icons.Default.Share, "Share this video", size = 40.dp) { shareVideo(ctx, v); onTouch() }
            GlassPill(qualityName(p), null, Modifier.grows(st.panel, "q"), 40.dp) { st.panel.toggle("q"); onTouch() }
            GlassIcon(Icons.Default.MoreHoriz, "More", Modifier.grows(st.panel, "m"), 40.dp) { st.panel.toggle("m"); onTouch() }
        }
        Box(Modifier.align(Alignment.Center)) { PlayButton(p, 60.dp, onTouch) }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 16.dp, end = 6.dp, bottom = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Times(st, v, drag, Modifier.weight(1f))
                XpRoundIcon(Icons.Default.Fullscreen, "Full screen", 26.dp) { st.full = true }
            }
            if (!v.live) Timeline(st, drag, onDrag, Modifier.padding(end = 10.dp).offset(y = (-6).dp), onTouch)
        }
    }
}

@Composable
private fun Times(st: XpState, v: XpItem, drag: Float?, modifier: Modifier) {
    val p = st.play
    val at = drag?.let { (it * p.durMs).toLong() } ?: p.posMs
    val ch = st.info?.chapters.orEmpty().lastOrNull { it.at <= at }?.title
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(if (v.live) "LIVE" else "${xpClock(at)} / ${xpClock(p.durMs)}", fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        if (!ch.isNullOrEmpty()) Text("  ·  $ch", Modifier.weight(1f, fill = false), fontSize = 13.sp, color = Color(0xD9FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Full screen, in the places approved for Xstream: lock on the left, panels grow out of their own buttons. */
@Composable
private fun FullControls(st: XpState, v: XpItem, drag: Float?, onDrag: (Float?) -> Unit, onTouch: () -> Unit) {
    val p = st.play
    BoxWithConstraints(Modifier.fillMaxSize().background(XpShade).windowInsetsPadding(WindowInsets.displayCutout)) {
        val tall = maxWidth < maxHeight   // an upright video in full screen
        val side = if (tall) 18.dp else 92.dp; val end = if (tall) 18.dp else 44.dp; val top = if (tall) 46.dp else 24.dp
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = side, end = end, top = top), Arrangement.spacedBy(10.dp), Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(v.title, fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, maxLines = if (tall) 2 else 1, overflow = TextOverflow.Ellipsis)
                Text(v.channel, Modifier.padding(top = 2.dp), fontSize = 13.sp, color = Color(0xCCFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            GlassPill(qualityName(p), null, Modifier.grows(st.panel, "q"), after = Icons.Default.KeyboardArrowDown) { st.panel.toggle("q"); onTouch() }
            val ctx = LocalContext.current
            GlassIcon(Icons.Default.Share, "Share this video") { shareVideo(ctx, v); onTouch() }
            GlassIcon(Icons.Default.Close, "Leave full screen") { st.full = false }
        }
        GlassIcon(Icons.Default.LockOpen, "Lock", Modifier.align(Alignment.CenterStart).padding(start = if (tall) 18.dp else 26.dp), 48.dp) { st.panel.close(); st.locked = true; onTouch() }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = side, end = end, bottom = if (tall) 40.dp else 18.dp)) {
            Times(st, v, drag, Modifier.fillMaxWidth())
            if (!v.live) Timeline(st, drag, onDrag, Modifier, onTouch) else Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                if (tall) GlassIcon(Icons.Default.Subtitles, "Audio and subtitles", Modifier.grows(st.panel, "a")) { st.panel.toggle("a"); onTouch() }
                else GlassPill("Audio & Subtitles", Icons.Default.Subtitles, Modifier.grows(st.panel, "a")) { st.panel.toggle("a"); onTouch() }
                GlassPill("Up next", Icons.Default.PlaylistPlay, Modifier.grows(st.panel, "n")) { st.panel.toggle("n"); onTouch() }
                Spacer(Modifier.weight(1f))
                PlayButton(p, 58.dp, onTouch)
                GlassIcon(Icons.Default.MoreHoriz, "More", Modifier.grows(st.panel, "m")) { st.panel.toggle("m"); onTouch() }
            }
        }
    }
}

/** Split by chapters. Under the finger it grows and shows the picture; the video moves only when you let go. */
@Composable
private fun Timeline(st: XpState, drag: Float?, onDrag: (Float?) -> Unit, modifier: Modifier, onTouch: () -> Unit) {
    val p = st.play
    val grow by animateFloatAsState(if (drag != null) 1f else 0f, xpSpring(0.3f, 0.75f), label = "line")
    val chapters = st.info?.chapters.orEmpty()
    val setDrag by rememberUpdatedState(onDrag); val touched by rememberUpdatedState(onTouch)
    BoxWithConstraints(modifier.fillMaxWidth().height(34.dp)) {
        val w = maxWidth
        if (drag != null) Peek(st, drag, w)
        Canvas(Modifier.fillMaxSize().pointerInput(p.durMs > 0) {
            if (p.durMs <= 0) return@pointerInput
            awaitEachGesture {
                val d = awaitFirstDown(); d.consume()
                var f = (d.position.x / size.width).coerceIn(0f, 1f)
                setDrag(f)
                var ok = true
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id }
                    if (c == null) { ok = false; break }
                    if (!c.pressed) { c.consume(); break }
                    f = (c.position.x / size.width).coerceIn(0f, 1f); setDrag(f); c.consume()
                }
                if (ok) p.seekTo((f * p.durMs).toLong())
                setDrag(null); touched()
            }
        }) {
            val dur = p.durMs.coerceAtLeast(1).toFloat()
            val at = drag ?: part(p); val buf = (p.bufMs / dur).coerceIn(0f, 1f)
            val hgt = (4f + 3f * grow).dp.toPx(); val y = size.height / 2f - hgt / 2f; val r = CornerRadius(hgt / 2f)
            val cuts = (listOf(0f) + chapters.map { (it.at / dur).coerceIn(0f, 1f) } + 1f).distinct().sorted()
            val gap = if (cuts.size > 2) 2.dp.toPx() else 0f
            for (i in 0 until cuts.size - 1) {
                val a = cuts[i] * size.width + if (i > 0) gap / 2 else 0f; val b = cuts[i + 1] * size.width - if (i < cuts.size - 2) gap / 2 else 0f
                if (b <= a) continue
                fun bar(to: Float, c: Color) { val e = (to * size.width).coerceIn(a, b); if (e > a) drawRoundRect(c, Offset(a, y), Size(e - a, hgt), r) }
                bar(1f, Color(0x4DFFFFFF)); bar(buf, Color(0x59FFFFFF)); bar(at, XpRed)
            }
            // Parts that will be skipped.
            p.skips.forEach { k -> if (k.kind in p.skipKinds) { val a = (k.from / dur).coerceIn(0f, 1f) * size.width; val b = (k.to / dur).coerceIn(0f, 1f) * size.width; drawRoundRect(Color(0xFFFFC83D), Offset(a, y), Size((b - a).coerceAtLeast(3.dp.toPx()), hgt), r) } }
            drawCircle(XpRed, (6f + 4f * grow).dp.toPx(), Offset((at * size.width).coerceIn(0f, size.width), size.height / 2f))
        }
    }
}

/** The picture at the finger, with its time and chapter. */
@Composable
private fun Peek(st: XpState, at: Float, w: Dp) {
    val p = st.play
    val ctx = LocalContext.current
    val ms = (at * p.durMs).toLong()
    val board = p.board
    val tile = board?.tile(ms, p.durMs)
    var sheet by remember { mutableStateOf<Pair<String, ImageBitmap>?>(null) }
    LaunchedEffect(tile?.url) { tile?.url?.let { u -> XpressBoard.sheet(ctx, u)?.let { sheet = u to it } } }
    val pw = if (st.full) 176.dp else 128.dp
    val x by animateDpAsState((w * at - pw / 2).coerceIn(0.dp, (w - pw).coerceAtLeast(0.dp)), xpSpring(0.18f, 0.9f), label = "peek")
    val picture = board != null && tile != null && sheet != null
    val ph = if (picture) pw * (board!!.h.toFloat() / board.w).coerceAtMost(1f) else 0.dp
    Column(Modifier.offset(x = x, y = -(ph + 38.dp)).wrapContentHeight(Alignment.Top, unbounded = true).width(pw), horizontalAlignment = Alignment.CenterHorizontally) {
        if (picture) Canvas(Modifier.size(pw, ph).xpGlass(RoundedCornerShape(14.dp))) {
            val s = sheet!!.second; val tw = s.width / board!!.cols; val th = s.height / board.rows
            if (sheet!!.first == tile!!.url && tw > 0 && th > 0 && (tile.y + 1) * th <= s.height) drawImage(s, IntOffset(tile.x * tw, tile.y * th), IntSize(tw, th), dstSize = IntSize(size.width.toInt(), size.height.toInt()))
        }
        Text(xpClock(ms) + (st.info?.chapters.orEmpty().lastOrNull { it.at <= ms }?.title?.let { "  $it" } ?: ""), Modifier.padding(top = 5.dp).clip(CircleShape).background(Color(0xB3000000)).padding(horizontal = 9.dp, vertical = 3.dp), fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ───────────── up next ─────────────

/** Swipe up in the middle of a full screen video: what comes next slides up with the finger, the video steps back. */
@Composable
private fun Tray(st: XpState, v: XpItem) {
    val scope = rememberCoroutineScope()
    val open by remember { derivedStateOf { st.tray.value > 0.001f } }
    if (!open) return
    val list = st.nextList()
    fun close(vel: Float = 0f) { scope.launch { st.tray.animateTo(0f, xpSpring(0.36f, 0.95f), vel) } }
    Box(Modifier.fillMaxSize()) {
        val up by remember { derivedStateOf { st.tray.value > 0.6f } }
        if (up) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { close() } })
        BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.62f).widthIn(max = 1400.dp).graphicsLayer { translationY = (1f - st.tray.value) * size.height }
            .xpGlass(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp), Color(0xF0150E10))
            .pointerInput(Unit) {
                val vt = VelocityTracker()
                detectVerticalDragGestures(onDragStart = { vt.resetTracking() }, onDragCancel = { scope.launch { st.tray.animateTo(1f, xpSpring()) } }, onDragEnd = {
                    val vel = vt.calculateVelocity().y
                    if (st.tray.value < 0.7f || vel > 700.dp.toPx()) close(-vel / size.height) else scope.launch { st.tray.animateTo(1f, xpSpring(0.36f, 0.8f), -vel / size.height) }
                }) { c, d -> c.consume(); vt.addPosition(c.uptimeMillis, c.position); val to = (st.tray.value - d / size.height).coerceIn(0f, 1.05f); scope.launch { st.tray.snapTo(to) } }
            }) {
            val cardH = (maxHeight - 118.dp).coerceIn(70.dp, 190.dp)
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 9.dp).size(40.dp, 4.dp).clip(CircleShape).background(Color(0x66FFFFFF)))
                Text(if (st.queue != null) "Next in ${st.queueName}" else "Up next", Modifier.padding(start = 30.dp, top = 9.dp, bottom = 11.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                if (list.isEmpty()) Text(if (st.info == null) "Loading…" else "Nothing to show here.", Modifier.padding(horizontal = 30.dp), fontSize = 14.sp, color = XpSub)
                LazyRow(contentPadding = PaddingValues(horizontal = 30.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(list, key = { it.id }) { n ->
                        Column(Modifier.width(cardH * 16f / 9f).press(0.96f) { close(); st.playFrom(n) }) {
                            Thumb(st, n, Modifier.fillMaxWidth().height(cardH).clip(RoundedCornerShape(18.dp)))
                            Text(n.title, Modifier.padding(top = 7.dp), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(n.channel, fontSize = 12.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

// ───────────── what is inside the panels ─────────────

internal fun panelWidth(k: String): Dp = when (k) { "sc" -> 370.dp; "q" -> 250.dp; "dq" -> 330.dp; "sb" -> 340.dp; "a" -> 390.dp; "n" -> 350.dp; else -> 396.dp }

@Composable
internal fun PanelContent(st: XpState, k: String) {
    val p = st.play
    var sub by remember(k) { mutableStateOf(k) }
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp).padding(top = if (k == "q" || k == "m" || k == "dq" || k == "sb") 12.dp else 4.dp, bottom = 10.dp)) {
        if (sub != k) Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            XpRoundIcon(Icons.Default.KeyboardArrowLeft, "Back", 26.dp) { sub = k }
            Text(when (sub) { "speed" -> "Speed"; "sleep" -> "Sleep timer"; "info" -> "Info"; "sb" -> "Skip parts"; else -> "Audio & Subtitles" }, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        when (sub) {
            "sc" -> ShortComments(st)
            "q" -> {
                if (p.sizes.isEmpty()) Text(if (p.web != null) "YouTube is limiting requests, so its own player shows this video and picks the quality." else "The sizes show once the video starts.", Modifier.padding(10.dp), fontSize = 13.sp, lineHeight = 18.sp, color = XpSub)
                else Grid(3, 38.dp) {
                    if (p.autoWorks) tile(null, "Auto", "", p.quality == XpressPlayer.AUTO) { p.chooseQuality(XpressPlayer.AUTO); st.panel.close() }
                    p.sizes.forEach { s -> tile(null, sizeName(s), "", if (p.quality == XpressPlayer.MAX) p.size == s else p.quality == s) { p.chooseQuality(s); st.panel.close() } }
                }
            }
            "dq" -> {
                Text("Videos open in", Modifier.padding(start = 6.dp, bottom = 8.dp), fontSize = 13.sp, color = XpSub)
                Grid(3, 40.dp) {
                    (listOf(XpressPlayer.MAX, XpressPlayer.AUTO) + listOf(2160, 1440, 1080, 720, 480, 360, 240)).forEach { q -> tile(null, openName(q), "", p.opensIn == q) { p.chooseDefault(q); st.panel.close() } }
                }
                Text("Auto follows your internet. If a video doesn't have the size, the next lower one opens.", Modifier.padding(start = 6.dp, end = 6.dp, top = 9.dp), fontSize = 12.sp, lineHeight = 16.sp, color = XpSub)
            }
            "sb" -> {
                Text("Skip by itself", Modifier.padding(start = 6.dp, bottom = 8.dp), fontSize = 13.sp, color = XpSub)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { XpressSkips.Kinds.forEach { (key, name, _) -> Opt(name, if (key in p.skipKinds) "on" else "off", key in p.skipKinds) { p.chooseSkip(key) } } }
                Text("Viewers mark these parts. Uses SponsorBlock data from sponsor.ajay.app (CC BY-NC-SA 4.0).", Modifier.padding(start = 6.dp, end = 6.dp, top = 9.dp), fontSize = 12.sp, lineHeight = 16.sp, color = XpSub)
            }
            "a" -> AudioSubs(st)
            "n" -> {
                Text(if (st.queue != null) "Next in ${st.queueName}" else "Up next", Modifier.padding(start = 6.dp, bottom = 6.dp), fontSize = 13.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val l = st.nextList()
                if (l.isEmpty()) Text(if (st.info == null) "Loading…" else "Nothing to show here.", Modifier.padding(6.dp), fontSize = 13.sp, color = XpSub)
                l.take(12).forEach { n ->
                    Row(Modifier.fillMaxWidth().press(0.97f) { st.panel.close(); st.playFrom(n) }.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Thumb(st, n, Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(13.dp)))
                        Column(Modifier.padding(start = 11.dp)) {
                            Text(n.title, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(n.channel, fontSize = 12.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            "m" -> {
                val on = "on"; val off = "off"
                Grid {
                    if (!st.full) tile(Icons.Default.Subtitles, "Audio & Subtitles", "") { sub = "a" }
                    tile(Icons.Default.Speed, "Speed", speedName(p.speed)) { sub = "speed" }
                    tile(Icons.Default.Bedtime, "Sleep timer", if (p.sleep == 0) off else if (p.sleep < 0) "at the end" else "${p.sleep} min") { sub = "sleep" }
                    if (st.full) tile(Icons.Default.ZoomOutMap, "Free zoom", if (st.zoom.free) on else off) {
                        st.zoom.free = !st.zoom.free; st.zoom.step = 0
                        st.zoom.label = if (st.zoom.free) "Pinch anywhere, drag to move" else "Pinch to fill"; st.panel.close()
                    }
                    if (st.full) tile(Icons.Default.AspectRatio, "Picture", listOf("original", "fill", "cinematic")[st.zoom.step]) { st.zoom.free = false; st.zoom.step = (st.zoom.step + 1) % 3 }
                    if (PipState.supported(ctx) && p.web == null) tile(Icons.Default.PictureInPictureAlt, "Small window", "") { st.panel.drop(); (ctx as? Activity)?.let { XpressPip.enter(it) } }
                    tile(Icons.Default.PlaylistPlay, "Autoplay", if (st.autoplay) on else off) { st.autoplay = !st.autoplay }
                    tile(Icons.Default.Repeat, "Repeat", if (p.repeat) on else off) { p.chooseRepeat(!p.repeat) }
                    tile(Icons.Default.SkipNext, "Skip parts", if (p.skipKinds.isEmpty()) off else on) { sub = "sb" }
                    tile(Icons.Default.Info, "Info", "") { sub = "info" }
                }
            }
            "speed" -> Grid(3) { listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f).forEach { s -> tile(null, if (s == 1f) "Normal" else speedName(s), "", p.speed == s) { p.chooseSpeed(s) } } }
            "sleep" -> Grid(3) { (listOf(0 to "Off", 10 to "10 min", 20 to "20 min", 30 to "30 min", 45 to "45 min", 60 to "1 hour") + if (st.play.item?.live == true) emptyList() else listOf(-1 to "End of video")).forEach { (m, n) -> tile(null, n, "", p.sleep == m) { p.chooseSleep(m); st.panel.close() } } }
            "info" -> p.facts().forEach { (a, b) -> Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp)) { Text(a, Modifier.width(110.dp), fontSize = 13.sp, color = XpSub); Text(b, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) } }
        }
    }
}

@Composable
private fun AudioSubs(st: XpState) {
    val p = st.play
    var tab by remember { mutableIntStateOf(0) }
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.spacedBy(6.dp)) { listOf("Audio", "Subtitles", "Style").forEachIndexed { i, n -> Box(Modifier.weight(1f)) { Opt(n, "", tab == i, center = true) { tab = i } } } }
    when (tab) {
        0 -> {
            if (p.langs.size > 1) { Grid { p.langs.forEach { (l, n) -> tile(null, n, "", p.lang == l) { p.chooseLang(l) } } }; Spacer(Modifier.height(6.dp)) }
            if (p.web != null) Text("YouTube's own player is showing this video. Audio boost and Night mode work with Xpress' player.", Modifier.padding(10.dp), fontSize = 13.sp, lineHeight = 18.sp, color = XpSub)
            else Grid {
                tile(Icons.Default.VolumeUp, "Audio boost", if (p.boost) "on" else "off") { p.chooseSound(boost = !p.boost) }
                if (android.os.Build.VERSION.SDK_INT >= 28) tile(Icons.Default.Hearing, "Night mode", if (p.night) "on" else "off") { p.chooseSound(night = !p.night) }
            }
        }
        1 -> if (p.captions.isEmpty()) Text("This video has no subtitles.", Modifier.padding(10.dp), fontSize = 13.sp, color = XpSub) else Grid {
            tile(null, "Off", "", p.caption == null) { p.chooseCaption(null) }
            p.captions.forEach { c -> tile(null, c.name.substringBefore(" (auto"), if (c.auto) "auto" else "", p.caption == c) { p.chooseCaption(c) } }
        }
        else -> {
            val s = st.subStyle
            Grid(3) {
                listOf(0.8f to "Small", 1f to "Normal", 1.3f to "Large").forEach { (z, n) -> tile(null, n, "", s.size == z) { st.subStyle = s.copy(size = z) } }
                tile(null, "White", "", !s.yellow) { st.subStyle = s.copy(yellow = false) }
                tile(null, "Yellow", "", s.yellow) { st.subStyle = s.copy(yellow = true) }
                tile(null, "Dark box", "", s.box) { st.subStyle = s.copy(box = !s.box) }
            }
        }
    }
}

private class Cell(val icon: ImageVector?, val name: String, val note: String, val on: Boolean, val go: () -> Unit)
private class Cells { val l = ArrayList<Cell>(); fun tile(icon: ImageVector?, name: String, note: String, on: Boolean = false, go: () -> Unit) { l += Cell(icon, name, note, on, go) } }
@Composable
private fun Grid(across: Int = 2, tall: Dp = 46.dp, build: Cells.() -> Unit) {
    val l = Cells().apply(build).l
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        l.chunked(across).forEach { r -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            r.forEach { c -> Row(Modifier.weight(1f).heightIn(min = tall).press(0.96f, c.go).clip(RoundedCornerShape(14.dp)).background(if (c.on || c.note == "on") Color(0x4DFFFFFF) else Color(0x17FFFFFF)).padding(horizontal = 11.dp, vertical = 6.dp), if (across > 2) Arrangement.Center else Arrangement.Start, Alignment.CenterVertically) {
                if (c.icon != null) { Icon(c.icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(9.dp)) }
                Text(c.name, if (across > 2) Modifier else Modifier.weight(1f), fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (c.note.isNotEmpty()) Text(c.note, Modifier.padding(start = 6.dp), fontSize = 12.sp, color = Color(0xB8FFFFFF), maxLines = 1)
            } }
            repeat(across - r.size) { Spacer(Modifier.weight(1f)) }
        } }
    }
}
@Composable
private fun Opt(name: String, note: String, on: Boolean, center: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(if (center) 38.dp else 44.dp).press(0.97f, onClick).clip(RoundedCornerShape(14.dp)).background(if (on) Color(0x3DFFFFFF) else Color.Transparent).padding(horizontal = 13.dp), if (center) Arrangement.Center else Arrangement.Start, Alignment.CenterVertically) {
        Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (note.isNotEmpty()) { Spacer(Modifier.weight(1f)); Text(note, fontSize = 12.sp, color = Color(0xB8FFFFFF), maxLines = 1) }
    }
}

/** "Weak internet, still trying", under the turning circle; it fades in and out. */
@Composable
internal fun WeakLine(line: String?, modifier: Modifier = Modifier) {
    var last by remember { mutableStateOf(line) }; if (line != null) last = line
    AnimatedVisibility(line != null, modifier, enter = fadeIn(xpSpring(0.3f, 1f)), exit = fadeOut(xpSpring(0.3f, 1f))) {
        Text(last.orEmpty(), Modifier.xpGlass(CircleShape).padding(horizontal = 14.dp, vertical = 7.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
