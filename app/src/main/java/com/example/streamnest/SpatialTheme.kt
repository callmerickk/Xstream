package com.example.streamnest

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 0.9.17: the "Spatial" Music look (visionOS-like): a dark black / graphite / navy room, frosted 3D glass panels that
 * float at different depths, cover-flow rows, a tilt that follows how the phone is held, and a visualiser ring around
 * the playing cover. Picked like any other look (Music › look: "Spatial"); nothing changes for the other looks.
 * First drafts by Xcoder workers (#67, #68), finished here so they compile and stay smooth.
 */
object SpatialColors {
    val Void = Color(0xFF05070C)
    val Navy = Color(0xFF0B1426)
    val DeepNavy = Color(0xFF081022)
    val Graphite = Color(0xFF1A1E27)
    val Steel = Color(0xFF8E9BB5)
    val Ice = Color(0xFFDDE6F7)
    val Accent = Color(0xFF7FA6FF)
    val GlassTop = Color(0x26FFFFFF)
    val GlassBottom = Color(0x0DFFFFFF)
}

object Spatial {
    const val NAME = "Spatial"
    /** True while the Spatial look is chosen. */
    fun on(look: MusicLook.Look) = look.name == NAME
}

/** The dark room behind everything: night gradient, soft window light, a breathing tinted glow and a perspective floor. */
@Composable
fun SpatialRoom(tint: Color = SpatialColors.Navy, modifier: Modifier = Modifier) {
    val glow by animateColorAsState(tint, tween(900), label = "roomTint")
    val breath by rememberInfiniteTransition(label = "room").animateFloat(0f, 1f,
        infiniteRepeatable(tween(8000), RepeatMode.Reverse), label = "breath")
    Canvas(modifier.fillMaxSize()) {
        val w = size.width; val h = size.height; val cx = w / 2f
        val m = max(w, h)
        drawRect(Brush.verticalGradient(listOf(SpatialColors.Void, SpatialColors.DeepNavy, Color(0xFF0A0D16), SpatialColors.Void)))
        // window light from above
        drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.07f), Color.Transparent), Offset(cx, -h * 0.12f), m * 0.75f))
        // tinted glow behind the content, breathing
        val r = m * (0.55f + 0.13f * breath)
        drawRect(Brush.radialGradient(listOf(glow.copy(alpha = 0.33f), glow.copy(alpha = 0.10f), Color.Transparent), Offset(cx, h * 0.45f), r))
        // side fill lights (graphite / navy)
        drawRect(Brush.radialGradient(listOf(Color(0x332A3A5C), Color.Transparent), Offset(0f, h * 0.8f), m * 0.5f))
        drawRect(Brush.radialGradient(listOf(Color(0x261E2533), Color.Transparent), Offset(w, h * 0.3f), m * 0.5f))
        // floor
        val floor = h * 0.72f
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)), floor, h), Offset(0f, floor), Size(w, h - floor))
        drawOval(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.045f), Color.Transparent), Offset(cx, h * 0.86f), w * 0.6f),
            Offset(cx - w * 0.6f, h * 0.74f), Size(w * 1.2f, h * 0.24f))
        val line = Color.White.copy(alpha = 0.03f); val sw = 1.dp.toPx()
        for (i in 0..12) {
            val bx = w * (-0.3f + 1.6f * i / 12f)
            drawLine(line, Offset(bx, h), Offset(cx + (bx - cx) * 0.18f, floor), sw)
        }
        for (i in 1..5) {
            val t = i / 6f; val y = floor + (h - floor) * t * t
            drawLine(Color.White.copy(alpha = 0.02f), Offset(0f, y), Offset(w, y), sw * 0.6f)
        }
    }
}

/** Tilt in degrees (x = left/right ±6, y = up/down ±4) from how the phone is held; re-centres slowly. */
@Composable
fun rememberSpatialTilt(): State<Offset> {
    val ctx = LocalContext.current
    val tilt = remember { mutableStateOf(Offset.Zero) }
    val still = remember { runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false) }
    if (still) return tilt
    val sm = remember { ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }
    val sensor = remember {
        sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    }
    if (sensor == null || sm == null) {
        // No sensor: a slow sway so the room still feels alive.
        val sway = rememberInfiniteTransition(label = "sway")
        val p by sway.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(9000)), label = "p")
        LaunchedEffect(p) { tilt.value = Offset(2f * sin(p), 1.2f * cos(p)) }
        return tilt
    }
    DisposableEffect(sensor) {
        val mat = FloatArray(9); val ori = FloatArray(3)
        var nx = 0f; var ny = 0f; var first = true; var sx = 0f; var sy = 0f
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val rx: Float; val ry: Float
                if (e.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                    val x = e.values[0]; val y = e.values[1]; val z = e.values[2]
                    rx = Math.toDegrees(atan2(-x, sqrt(y * y + z * z)).toDouble()).toFloat()
                    ry = Math.toDegrees(atan2(y, sqrt(x * x + z * z)).toDouble()).toFloat()
                } else {
                    SensorManager.getRotationMatrixFromVector(mat, e.values)
                    SensorManager.getOrientation(mat, ori)
                    rx = Math.toDegrees(ori[2].toDouble()).toFloat()
                    ry = Math.toDegrees(-ori[1].toDouble()).toFloat()
                }
                if (first) { nx = rx; ny = ry; first = false }
                nx += (rx - nx) * 0.01f; ny += (ry - ny) * 0.01f
                val tx = ((rx - nx) / 30f * 6f).coerceIn(-6f, 6f)
                val ty = ((ry - ny) / 20f * 4f).coerceIn(-4f, 4f)
                sx += (tx - sx) * 0.15f; sy += (ty - sy) * 0.15f
                tilt.value = Offset(sx, sy)
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm.unregisterListener(l) }
    }
    return tilt
}

/** Turns with the phone ([depth] = how strongly: 1 = full). Reads the tilt only in the layer (no recomposition). */
fun Modifier.spatialTilt(tilt: State<Offset>, depth: Float = 1f): Modifier = graphicsLayer {
    val t = tilt.value
    rotationY = t.x * depth
    rotationX = -t.y * depth
    translationX = t.x * depth * 2.dp.toPx()
    cameraDistance = 14f * density
}

/** A frosted 3D glass panel: deep shadow, frosted navy fill, a light top edge and a thin specular line. */
fun Modifier.spatialGlass(shape: Shape = RoundedCornerShape(24.dp), lifted: Boolean = false): Modifier = this
    .shadow(if (lifted) 30.dp else 16.dp, shape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)
    .clip(shape)
    .background(Color(0xCC0E1424))
    .background(Brush.verticalGradient(listOf(SpatialColors.GlassTop, SpatialColors.GlassBottom)))
    .border(1.dp, Brush.verticalGradient(listOf(Color(0x59FFFFFF), Color(0x14FFFFFF), Color(0x0AFFFFFF))), shape)
    .drawWithContent {
        drawContent()
        val inset = size.width * 0.18f
        drawLine(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.35f), Color.Transparent), inset, size.width - inset),
            Offset(inset, 1.dp.toPx()), Offset(size.width - inset, 1.dp.toPx()), 1.dp.toPx())
    }

/** Cover flow for a horizontal row: items turn away and shrink towards the edges. */
fun Modifier.coverFlow(state: LazyListState, index: Int): Modifier = graphicsLayer {
    val li = state.layoutInfo
    val info = li.visibleItemsInfo.firstOrNull { it.index == index } ?: return@graphicsLayer
    val vc = (li.viewportStartOffset + li.viewportEndOffset) / 2f
    val half = ((li.viewportEndOffset - li.viewportStartOffset) / 2f).coerceAtLeast(1f)
    val f = ((info.offset + info.size / 2f - vc) / half).coerceIn(-1f, 1f)
    rotationY = -f * 24f
    val s = 1f - 0.10f * abs(f)
    scaleX = s; scaleY = s
    alpha = 1f - 0.30f * abs(f)
    translationX = -f * 8.dp.toPx()
    cameraDistance = 12f * density
}

/** A floating cover: soft shadow underneath, the picture, and a diagonal glass sheen on top. */
@Composable
fun SpatialCover(modifier: Modifier = Modifier, corner: Dp = 18.dp, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(corner)
    Box(modifier) {
        Box(Modifier.matchParentSize().graphicsLayer { scaleX = 0.88f; scaleY = 0.92f; translationY = 14.dp.toPx() }
            .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(26.dp) else Modifier)
            .clip(shape).background(Color.Black.copy(alpha = 0.65f)))
        Box(Modifier.matchParentSize().shadow(24.dp, shape, ambientColor = Color.Black, spotColor = Color.Black).clip(shape)) {
            content()
            Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(Color(0x30FFFFFF), Color.Transparent, Color.Transparent))))
            Box(Modifier.matchParentSize().border(1.dp, Brush.verticalGradient(listOf(Color(0x4DFFFFFF), Color(0x0DFFFFFF))), shape))
        }
    }
}

/** A ring of bars around the cover that moves while the song plays. */
@Composable
fun VisualizerRing(playing: Boolean, color: Color, modifier: Modifier = Modifier) {
    val n = 56
    val levels = remember { FloatArray(n) { 0.05f } }
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(playing) {
        val t0 = System.nanoTime()
        while (true) {
            val nanos = withFrameNanos { it }
            val t = (nanos - t0) / 1e9f
            var settled = true
            for (i in 0 until n) {
                val want = if (playing) 0.2f + 0.8f * abs(sin(t * 2.1f + i * 0.55f) * sin(t * 1.3f + i * 0.21f)) else 0.05f
                levels[i] += (want - levels[i]) * 0.18f
                if (levels[i] > 0.07f) settled = false
            }
            frame++
            if (!playing && settled) break
        }
    }
    Canvas(modifier) {
        @Suppress("UNUSED_EXPRESSION") frame
        val c = Offset(size.width / 2f, size.height / 2f)
        val r0 = min(size.width, size.height) * 0.42f
        val lo = 4.dp.toPx(); val hi = 18.dp.toPx(); val sw = 3.dp.toPx()
        for (i in 0 until n) {
            val a = (i * 2 * PI / n - PI / 2).toFloat()
            val lv = levels[i]
            val len = lo + (hi - lo) * lv
            val col = if (i % 2 == 0) color else SpatialColors.Ice
            drawLine(col.copy(alpha = 0.35f + 0.65f * lv), Offset(c.x + cos(a) * r0, c.y + sin(a) * r0),
                Offset(c.x + cos(a) * (r0 + len), c.y + sin(a) * (r0 + len)), sw, StrokeCap.Round)
        }
    }
}

/** A floating glass capsule (visionOS "ornament") for a row of controls. */
@Composable
fun SpatialOrnament(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.spatialGlass(RoundedCornerShape(50), lifted = true).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

/**
 * 0.9.18: any card reacts to touch like 3D glass: it tilts toward the finger, a soft light follows it, it sinks a
 * little, and a light haptic tick on touch. Never takes the touch (clicks underneath still work).
 * Drafted by an Xcoder worker (#70), finished here.
 */
fun Modifier.spatialPress(enabled: Boolean = true): Modifier = if (!enabled) this else composed {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var press by remember { mutableStateOf<Offset?>(null) }
    var last by remember { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val p = press
    val fx = if (p != null && box.width > 0) p.x / box.width else 0.5f
    val fy = if (p != null && box.height > 0) p.y / box.height else 0.5f
    val spec = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.7f, stiffness = 400f)
    val ry by androidx.compose.animation.core.animateFloatAsState(if (p != null) (fx - 0.5f) * 10f else 0f, spec, label = "ry")
    val rx by androidx.compose.animation.core.animateFloatAsState(if (p != null) (0.5f - fy) * 10f else 0f, spec, label = "rx")
    val sc by androidx.compose.animation.core.animateFloatAsState(if (p != null) 0.96f else 1f, spec, label = "sc")
    val glow by androidx.compose.animation.core.animateFloatAsState(if (p != null) 0.22f else 0f, tween(220), label = "glow")
    this
        .onSizeChanged { box = it }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                press = down.position; last = down.position
                do {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    ev.changes.firstOrNull()?.let { press = it.position; last = it.position }
                } while (ev.changes.any { it.pressed })
                press = null
            }
        }
        .graphicsLayer { rotationX = rx; rotationY = ry; scaleX = sc; scaleY = sc; cameraDistance = 12f * density }
        .drawWithContent {
            drawContent()
            if (glow > 0.01f) drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = glow), Color.Transparent), last, 160.dp.toPx()))
        }
}
