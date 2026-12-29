package com.example.streamnest

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.sqrt

// The small player: the video itself in a floating box. Drag it anywhere, it glides to the nearer side; throw it down to
// close it; pull its corner to make it bigger or smaller; tap it to open the page.

/** Where the floating box is and how big. Side, height on the screen and size are remembered. */
@Stable
internal class XpBox(private val scope: CoroutineScope, private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("xpress", Context.MODE_PRIVATE)
    val x = Animatable(0f)
    val y = Animatable(0f)
    /** Width of a 16:9 video, px; other shapes get about the same area. */
    var base by mutableFloatStateOf(0f)
    var right by mutableStateOf(true); private set
    /** 0 = top of the free room, 1 = bottom. */
    var low by mutableFloatStateOf(1f); private set
    private var g: StageGeo? = null
    private var set = false
    init { prefs.getString("box", null)?.split('|')?.let { if (it.size == 3) runCatching { right = it[0] == "1"; low = it[1].toFloat(); base = it[2].toFloat() } } }
    private fun save() { prefs.edit().putString("box", "${if (right) 1 else 0}|$low|$base").apply() }

    fun w(g: StageGeo): Float {
        val r = g.pageW / g.pageH
        return (base.coerceIn(g.least, g.most) * sqrt(r / (16f / 9f)).coerceAtMost(1.1f)).coerceAtMost(g.r - g.l)
    }
    fun h(g: StageGeo) = w(g) * g.pageH / g.pageW
    private fun homeX(g: StageGeo) = if (right) g.r - w(g) else g.l
    private fun homeY(g: StageGeo) = g.t + low * (g.b - g.t - h(g)).coerceAtLeast(0f)

    /** The screen, the video's shape or the keyboard changed. */
    fun settle(n: StageGeo) {
        g = n
        if (base <= 0f) base = n.usual
        if (!set) { set = true; scope.launch { x.snapTo(homeX(n)); y.snapTo(homeY(n)) } }
        else { scope.launch { x.animateTo(homeX(n), xpSpring(0.40f, 0.86f)) }; scope.launch { y.animateTo(homeY(n), xpSpring(0.40f, 0.86f)) } }
    }
    fun move(d: Offset) { scope.launch { x.snapTo(x.value + d.x); y.snapTo(y.value + d.y) } }
    /** How far it hangs over the lower edge, 0..1. */
    fun over(): Float { val n = g ?: return 0f; return ((y.value + h(n) - n.b) / (h(n) * 0.9f)).coerceIn(0f, 1f) }
    /** Let go: true = thrown away downwards. */
    fun letGo(v: Offset): Boolean {
        val n = g ?: return false
        if (over() > 0.55f || (v.y > n.fling && y.value + v.y * 0.18f + h(n) * 0.4f > n.b)) return true
        right = x.value + v.x * 0.14f + w(n) / 2f > (n.l + n.r) / 2f
        low = ((y.value + v.y * 0.12f - n.t) / (n.b - n.t - h(n)).coerceAtLeast(1f)).coerceIn(0f, 1f)
        scope.launch { x.animateTo(homeX(n), xpSpring(0.42f, 0.74f), v.x) }
        scope.launch { y.animateTo(homeY(n), xpSpring(0.42f, 0.80f), v.y) }
        save()
        return false
    }
    /** The corner is pulled: [d] px bigger. The corner at the screen's edge stays where it is. */
    fun size(d: Float) {
        val n = g ?: return
        base = (base + d).coerceIn(n.least, n.most)
        scope.launch { x.snapTo(homeX(n)); y.snapTo(homeY(n)) }
    }
    fun sized() = save()
    suspend fun fall(v: Float) { val n = g ?: return; y.animateTo(n.b + h(n) * 1.6f, xpSpring(0.34f, 1f), v.coerceAtLeast(0f)) }
    fun back() { val n = g ?: return; scope.launch { x.snapTo(homeX(n)); y.snapTo(homeY(n)) } }
}

/** Placed and measured where the box is right now (read while laying out, so a drag recomposes nothing). */
private fun Modifier.inBox(b: XpBox, g: StageGeo): Modifier = layout { m, _ ->
    val p = m.measure(Constraints.fixed(b.w(g).roundToInt().coerceAtLeast(1), b.h(g).roundToInt().coerceAtLeast(1)))
    layout(p.width, p.height) { p.place(b.x.value.roundToInt(), b.y.value.roundToInt()) }
}

/** Under the picture: a soft shadow, so the box floats over the page. */
@Composable
internal fun BoxShadow(st: XpState, g: StageGeo) {
    Box(Modifier.inBox(st.box, g).graphicsLayer {
        alpha = (1f - st.page.value * 3f).coerceIn(0f, 1f) * st.sinkAlpha()
        shadowElevation = 16.dp.toPx(); shape = RoundedCornerShape(18.dp); clip = false
    }.background(Color(0xFF120C0E), RoundedCornerShape(18.dp)))
}

/** On the picture: play, close and the corner to pull; the finger that moves it. */
@Composable
internal fun FloatBox(st: XpState, g: StageGeo) {
    val b = st.box
    val p = st.play
    val haptics = LocalHapticFeedback.current
    val gNow by rememberUpdatedState(g)
    Box(Modifier.inBox(b, g).graphicsLayer { alpha = (1f - st.page.value * 3f).coerceIn(0f, 1f) * st.sinkAlpha() }.semantics { contentDescription = "Small player" }
        .pointerInput(Unit) {
            val reach = 40.dp.toPx()
            awaitEachGesture {
                val d = awaitFirstDown(requireUnconsumed = false)
                if (d.isConsumed) return@awaitEachGesture
                val gripX = if (b.right) d.position.x < reach else d.position.x > size.width - reach
                val gripY = if (b.low > 0.5f) d.position.y < reach else d.position.y > size.height - reach
                val grip = gripX && gripY
                // The box moves under the finger, so its way is added up from the steps.
                val vt = VelocityTracker(); var way = Offset.Zero; vt.addPosition(d.uptimeMillis, way)
                var on = false; var two = 0f
                while (true) {
                    val ev = awaitPointerEvent()
                    val down = ev.changes.filter { it.pressed }
                    if (down.isEmpty()) break
                    if (down.size >= 2) {
                        // Two fingers do the same as the corner.
                        val far = (down[0].position - down[1].position).getDistance(); val was = (down[0].previousPosition - down[1].previousPosition).getDistance()
                        two += 1f; on = true; b.size((far - was) * 1.2f); ev.changes.forEach { it.consume() }; continue
                    }
                    val c = down[0]
                    val step = c.position - c.previousPosition
                    way += step; vt.addPosition(c.uptimeMillis, way)
                    if (!on && way.getDistance() > viewConfiguration.touchSlop) { on = true; if (!grip) b.move(way - step) }
                    if (on && two == 0f) {
                        if (grip) b.size((if (b.right) -step.x else step.x)) else b.move(step)
                    }
                    if (on) c.consume()
                }
                if (!on) { st.show(true); return@awaitEachGesture }
                if (grip || two > 0f) { b.sized(); b.letGo(Offset.Zero); return@awaitEachGesture }
                val v = vt.calculateVelocity()
                if (b.letGo(Offset(v.x, v.y))) st.closeSmall(v.y) else haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x59000000), Color.Transparent, Color(0x66000000))), RoundedCornerShape(18.dp))
            .border(1.dp, Brush.verticalGradient(listOf(Color(0x80FFFFFF), Color(0x24FFFFFF))), RoundedCornerShape(18.dp)))
        val side = if (b.right) Alignment.End else Alignment.Start
        Column(Modifier.align(if (b.right) Alignment.CenterEnd else Alignment.CenterStart).fillMaxHeight().padding(7.dp), Arrangement.SpaceBetween, side) {
            GlassIcon(Icons.Default.Close, "Close", size = 32.dp) { st.closeSmall(null) }
            GlassIcon(if (p.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", Modifier.padding(bottom = 4.dp), 36.dp) { p.toggle() }
        }
        if (p.error != null) androidx.compose.material3.Text("Tap to see what's wrong", Modifier.align(Alignment.Center).padding(horizontal = 44.dp), fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        else if (p.loading) XpWait(30.dp, Modifier.align(Alignment.Center))
        // The corner to pull.
        val lowNow = b.low > 0.5f
        Canvas(Modifier.align(if (lowNow) (if (b.right) Alignment.TopStart else Alignment.TopEnd) else if (b.right) Alignment.BottomStart else Alignment.BottomEnd).size(30.dp).semantics { contentDescription = "Change size" }) {
            val i = 6.dp.toPx(); val r = 13.dp.toPx()
            val ox = if (b.right) i else size.width - i - 2 * r; val oy = if (lowNow) i else size.height - i - 2 * r
            val from = if (b.right && lowNow) 190f else if (b.right) 100f else if (lowNow) 280f else 10f
            drawArc(Color(0xD9FFFFFF), from, 70f, false, Offset(ox, oy), Size(2 * r, 2 * r), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

/** The phone's own small window (outside the app) continues the floating box: leaving Xpress with a video playing goes there by itself. */
object XpressPip {
    /** Whether that window shows Xpress now. */
    val on = kotlinx.coroutines.flow.MutableStateFlow(false)
    private var ready = false
    private var ratio = 16f / 9f
    private var from: android.graphics.Rect? = null

    private fun params(): PictureInPictureParams? = if (Build.VERSION.SDK_INT < 26) null else PictureInPictureParams.Builder()
        .setAspectRatio(android.util.Rational((ratio.coerceIn(0.42f, 2.38f) * 1000).toInt(), 1000)).setSourceRectHint(from)
        .apply { if (Build.VERSION.SDK_INT >= 31) { setAutoEnterEnabled(ready); setSeamlessResizeEnabled(true) } }.build()

    /** [go]: a video plays that may continue there. [rect]: where its picture is now, so the window grows out of it. */
    fun prepare(act: Activity?, go: Boolean, shape: Float, rect: android.graphics.Rect?) {
        act ?: return
        if (!PipState.supported(act)) return
        ready = go; ratio = shape; from = rect
        if (Build.VERSION.SDK_INT >= 31) runCatching { params()?.let(act::setPictureInPictureParams) }
    }
    /** Android 8 to 11 don't do it by themselves: called when the person leaves the app. */
    fun leave(act: Activity) { if (ready && Build.VERSION.SDK_INT in 26..30) enter(act) }
    fun enter(act: Activity) { if (Build.VERSION.SDK_INT >= 26) runCatching { params()?.let(act::enterPictureInPictureMode) }.onFailure { ActLog.add("XPRESS", "small window: ${it.message?.take(80)}") } }
}

/** The one Share of the player: the video playing now. */
internal fun shareVideo(ctx: Context, v: XpItem) {
    runCatching { ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, (if (v.title.isEmpty()) "" else v.title + "\n") + "https://youtu.be/${v.id}"), "Share")) }
}
