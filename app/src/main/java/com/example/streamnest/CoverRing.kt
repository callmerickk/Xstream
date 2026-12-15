package com.example.streamnest

import androidx.compose.material.icons.filled.Album
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 0.9.18 Spatial: the queue as an endless 3D ring of covers. The playing one is in front with one on each side.
 * Spin it with a finger (it keeps turning and settles on a cover, a light haptic tick on every cover that passes):
 * spinning only CHOOSES — the song playing keeps playing. Tapping a cover plays it.
 * (An Xcoder worker was given this (#69) but its runs failed; written here.)
 */
@Composable
fun CoverRing(
    count: Int,
    current: Int,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    cover: @Composable (index: Int, focused: Boolean) -> Unit,
) {
    if (count <= 0) return
    val slots = max(count, 7)
    val step = 360f / slots
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val angle = remember { Animatable(-current.coerceAtLeast(0) * step) }
    var dragging by remember { mutableStateOf(false) }
    var lastFront by remember { mutableIntStateOf(current) }
    val pick by rememberUpdatedState(onPick)
    // Slot s shows item s % count (short queues repeat around the ring).
    fun frontSlot(a: Float) = ((-a / step).roundToInt() % slots + slots) % slots
    fun tick() { val f = frontSlot(angle.value); if (f != lastFront) { lastFront = f; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
    fun targetFor(slot: Int): Float {
        val k = (-angle.value / step).roundToInt()
        var d = ((slot - k) % slots + slots) % slots
        if (d > slots / 2) d -= slots
        return -(k + d) * step
    }
    // The song changed (next, previous, a tap): bring it to the front the short way, unless a finger is on the ring.
    LaunchedEffect(current, count) {
        if (dragging) return@LaunchedEffect
        val slot = (0 until slots).firstOrNull { it % count == current && abs(((it * step + angle.value) % 360f + 540f) % 360f - 180f) <= 180f } ?: current
        val nearest = (0 until slots).filter { it % count == current }.minByOrNull { abs(targetFor(it) - angle.value) } ?: slot
        angle.animateTo(targetFor(nearest), spring(dampingRatio = 0.8f, stiffness = 300f))
    }
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // 0.9.19: the front cover is big (70 % of the width, like the preview); the side covers peek in.
        // 0.9.20: like the preview: the front cover sits inside the visualiser ring with air around it; the side
        // covers peek in from the edges.
        val slotDp = (maxWidth * 0.60f).coerceAtMost(320.dp)
        val radiusPx = with(LocalDensity.current) { (slotDp * 0.78f).toPx() }
        val widthPx = constraints.maxWidth.toFloat()
        Box(Modifier.fillMaxWidth().height(slotDp + 110.dp)
            .pointerInput(count) {
                val tracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true; tracker.resetTracking(); scope.launch { angle.stop() } },
                    onDragEnd = {
                        dragging = false
                        val v = tracker.calculateVelocity().x * 0.35f / density
                        scope.launch {
                            angle.animateDecay(v, exponentialDecay(frictionMultiplier = 1.4f)) { tick() }
                            angle.animateTo(targetFor(frontSlot(angle.value)), spring(dampingRatio = 0.8f, stiffness = 300f)) { tick() }
                        }
                    },
                    onDragCancel = { dragging = false; scope.launch { angle.animateTo(targetFor(frontSlot(angle.value))) } },
                ) { change, dx ->
                    change.consume()
                    tracker.addPosition(change.uptimeMillis, change.position)
                    scope.launch { angle.snapTo(angle.value + dx * 0.35f / density); tick() }
                }
            }
            .pointerInput(count) {
                detectTapGestures { o ->
                    // Which cover is under the finger: the one whose centre is closest, front ones first.
                    val cx = widthPx / 2f
                    val hit = (0 until slots).mapNotNull { s ->
                        val a = ((s * step + angle.value) % 360f + 540f) % 360f - 180f
                        val front = cos(a * PI / 180).toFloat()
                        if (front < 0.1f) null else Triple(s, cx + sin(a * PI / 180).toFloat() * radiusPx * 1.3f, front)
                    }.filter { abs(it.second - o.x) < slotDp.toPx() / 2f * (0.68f + 0.32f * it.third) }.maxByOrNull { it.third }
                    if (hit != null) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        scope.launch { angle.animateTo(targetFor(hit.first), spring(dampingRatio = 0.8f, stiffness = 300f)) }
                        pick(hit.first % count)
                    }
                }
            })
        for (s in 0 until slots) {
            val a = ((s * step + angle.value) % 360f + 540f) % 360f - 180f
            val rad = a * PI / 180
            val front = cos(rad).toFloat()
            if (front < -0.2f) continue
            val shape = RoundedCornerShape(22.dp)
            Box(Modifier.size(slotDp).zIndex(front)
                .graphicsLayer {
                    translationX = sin(rad).toFloat() * radiusPx * 1.3f
                    val sc = 0.68f + 0.32f * max(0f, front)
                    scaleX = sc; scaleY = sc
                    rotationY = a * 0.8f
                    alpha = (0.35f + front).coerceIn(0f, 1f)
                    cameraDistance = 14f * density
                }
                .shadow(if (front > 0.9f) 30.dp else 12.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
                .clip(shape)) {
                cover(s % count, abs(a) < step / 2)
                if (front < 0.98f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (1f - front) * 0.45f)))
            }
        }
        // 0.9.32: back to the song playing: shows once the ring has been spun away from it. The ring spins back with one
        // extra turn the other way and settles on the playing cover.
        val away = !dragging && frontSlot(angle.value) % count != current
        androidx.compose.animation.AnimatedVisibility(away, Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp),
            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(spring(dampingRatio = 0.6f, stiffness = 500f), initialScale = 0.6f),
            exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut(targetScale = 0.6f)) {
            Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0x8C0B0E16)).lightGlass(RoundedCornerShape(50), Color.White, 0.9f)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    val nearest = (0 until slots).filter { it % count == current }.minByOrNull { abs(targetFor(it) - angle.value) } ?: current
                    val target = targetFor(nearest)
                    val dir = if (target >= angle.value) 1f else -1f
                    scope.launch {
                        angle.animateTo(target + dir * 360f, androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                        angle.snapTo(target)
                    }
                }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Album, null, Modifier.size(18.dp), tint = Color.White)
                androidx.compose.material3.Text("  Now playing", fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = Color.White)
            }
        }
    }
}
