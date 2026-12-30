package com.example.streamnest

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

/*
 * The living edge of Surf UI (0.9.77). Touch a panel or a card at its edge: a small light appears under the finger, the edge
 * hangs on the finger like rubber, and when it is let go it springs back and the light goes out.
 */

/** Rubber: follows less the further it is pulled, never more than [most]. */
internal fun edgeSoft(v: Float, most: Float) = v * most * 0.6f / (most + 0.6f * abs(v))

@Stable
internal class SurfEdge(private val scope: CoroutineScope) {
    /** Where the light is, in the thing's own pixels. */
    var at by mutableStateOf(Offset.Zero)
    val glow = Animatable(0f)
    val x = Animatable(0f)
    val y = Animatable(0f)
    /** Which edge is held: -1 left / top, 1 right / bottom, 0 neither. */
    var sideX by mutableFloatStateOf(0f); private set
    var sideY by mutableFloatStateOf(0f); private set

    fun grab(p: Offset, s: Size, reach: Float) {
        at = p
        sideX = if (p.x < reach) -1f else if (p.x > s.width - reach) 1f else 0f
        sideY = if (p.y < reach) -1f else if (p.y > s.height - reach) 1f else 0f
        scope.launch { glow.animateTo(1f, surfSpring(0.22f)) }
    }
    fun pull(d: Offset, p: Offset, most: Float) {
        at = p
        val tx = edgeSoft(d.x, most); val ty = edgeSoft(d.y, most)
        // A short spring behind the finger, so it feels soft and not stuck to it.
        scope.launch { x.animateTo(tx, surfSpring(0.12f, 0.9f)) }
        scope.launch { y.animateTo(ty, surfSpring(0.12f, 0.9f)) }
    }
    fun drop() {
        scope.launch { x.animateTo(0f, surfSpring(0.42f, 0.52f)) }
        scope.launch { y.animateTo(0f, surfSpring(0.42f, 0.52f)) }
        scope.launch { glow.animateTo(0f, surfSpring(0.55f)) }
    }

    /** The held edge comes along, the far one stays: the thing stretches a little instead of only moving. */
    fun shape(g: GraphicsLayerScope) {
        val dx = x.value; val dy = y.value
        if (dx == 0f && dy == 0f) return
        val w = g.size.width.coerceAtLeast(1f); val h = g.size.height.coerceAtLeast(1f)
        g.transformOrigin = TransformOrigin(if (sideX > 0f) 0f else if (sideX < 0f) 1f else 0.5f, if (sideY > 0f) 0f else if (sideY < 0f) 1f else 0.5f)
        if (sideX != 0f) g.scaleX *= 1f + (dx * sideX / w).coerceIn(-0.12f, 0.12f) else g.translationX += dx * 0.35f
        if (sideY != 0f) g.scaleY *= 1f + (dy * sideY / h).coerceIn(-0.12f, 0.12f) else g.translationY += dy * 0.35f
    }

    fun light(d: DrawScope, corner: Float) = with(d) {
        val a = glow.value.coerceIn(0f, 1f)
        if (a < 0.004f) return@with
        val s = 2.dp.toPx(); val r = (corner - s / 2f).coerceAtLeast(0f)
        val far = 120.dp.toPx() * (0.7f + 0.3f * a)
        drawRoundRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.20f * a), Color.Transparent), at, far * 0.62f), cornerRadius = CornerRadius(corner))
        drawRoundRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.95f * a), Color.White.copy(alpha = 0.35f * a), Color.Transparent), at, far),
            Offset(s / 2f, s / 2f), Size(size.width - s, size.height - s), CornerRadius(r), style = Stroke(s))
    }
}

@Composable
internal fun rememberSurfEdge(): SurfEdge { val s = rememberCoroutineScope(); return remember { SurfEdge(s) } }

/**
 * Gives a card of Surf UI its living edge. It only looks on: taps, holds and scrolling go on as always, and once a scroll takes
 * the finger the edge lets go. [corner] = the card's round corner. Put it before the card's own clip.
 */
internal fun Modifier.surfEdge(corner: Dp, reach: Dp = 26.dp): Modifier = composed {
    val e = rememberSurfEdge()
    val hap = LocalHapticFeedback.current
    pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val rx = reach.toPx().coerceAtMost(size.width * 0.3f); val s = Size(size.width.toFloat(), size.height.toFloat())
            val near = minOf(d.position.x, s.width - d.position.x, d.position.y, s.height - d.position.y)
            if (near > rx) return@awaitEachGesture
            e.grab(d.position, s, rx); hap.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            try {
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Final)
                    val c = ev.changes.firstOrNull { it.id == d.id } ?: break
                    if (!c.pressed) break
                    e.pull(c.position - d.position, c.position, 30.dp.toPx())
                    // A list took the finger: the card goes along with it, the edge springs home.
                    if (c.isConsumed && hypot(c.position.x - d.position.x, c.position.y - d.position.y) > viewConfiguration.touchSlop * 1.5f) break
                }
            } finally { e.drop() }
        }
    }.graphicsLayer { e.shape(this) }.drawWithContent { drawContent(); e.light(this, corner.toPx()) }
}
