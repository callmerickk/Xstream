package com.xcoder.ai

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The Xcoder AI look: Spatial navy glass, same family as Xstream Music (see the approved preview). */
object X {
    val Void = Color(0xFF05070C)
    val Navy = Color(0xFF0B1426)
    val Ice = Color(0xFFDDE6F7)
    val Sub = Color(0x99DDE6F7)
    val Blue = Color(0xFF7FA6FF)
    val Red = Color(0xFFE50914)
    val Glow = Color(0xFFFF6B73)
    val Ok = Color(0xFF3DDC97)
    val Warn = Color(0xFFFFB547)
    val UserBubble = Brush.linearGradient(listOf(Color(0xFF2B4A8C), Color(0xFF1B2F5C)))
}

/** The dark room behind every screen: night gradient, light from above, a breathing blue glow, a red hint, a floor. */
@Composable
fun Room(modifier: Modifier = Modifier) {
    val breath by rememberInfiniteTransition(label = "room").animateFloat(0f, 1f, infiniteRepeatable(tween(8000), RepeatMode.Reverse), label = "b")
    Canvas(modifier.fillMaxSize()) {
        val w = size.width; val h = size.height; val m = maxOf(w, h)
        drawRect(Brush.verticalGradient(listOf(X.Void, Color(0xFF081022), Color(0xFF0A0D16), X.Void)))
        drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.08f), Color.Transparent), Offset(w / 2, -h * 0.05f), m * 0.6f))
        drawRect(Brush.radialGradient(listOf(Color(0xFF2B4A8C).copy(alpha = 0.35f + 0.08f * breath), Color.Transparent), Offset(w / 2, h * 0.4f), m * (0.55f + 0.08f * breath)))
        drawRect(Brush.radialGradient(listOf(X.Red.copy(alpha = 0.10f), Color.Transparent), Offset(w, h * 0.9f), m * 0.45f))
        val floor = h * 0.72f
        for (i in 0..12) {
            val bx = w * (-0.3f + 1.6f * i / 12f)
            drawLine(Color.White.copy(alpha = 0.03f), Offset(bx, h), Offset(w / 2 + (bx - w / 2) * 0.18f, floor), 1.dp.toPx())
        }
    }
}

/** Frosted glass: deep shadow, navy fill, light top edge. */
fun Modifier.glass(shape: Shape = RoundedCornerShape(24.dp), lifted: Boolean = false): Modifier = this
    .shadow(if (lifted) 26.dp else 14.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
    .clip(shape)
    .background(Color(0x8C0E1424))
    .background(Brush.verticalGradient(listOf(Color(0x1AFFFFFF), Color(0x08FFFFFF))))
    .border(1.dp, Brush.verticalGradient(listOf(Color(0x47FFFFFF), Color(0x21FFFFFF), Color(0x14FFFFFF))), shape)

/** Touch reaction: tilts toward the finger, a light follows it, sinks a little, a haptic tick. Never takes the touch. */
fun Modifier.press(): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    var at by remember { mutableStateOf<Offset?>(null) }
    var last by remember { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val p = at
    val fx = if (p != null && box.width > 0) p.x / box.width else 0.5f
    val fy = if (p != null && box.height > 0) p.y / box.height else 0.5f
    val sp = spring<Float>(dampingRatio = 0.7f, stiffness = 400f)
    val ry by animateFloatAsState(if (p != null) (fx - 0.5f) * 10f else 0f, sp, label = "ry")
    val rx by animateFloatAsState(if (p != null) (0.5f - fy) * 10f else 0f, sp, label = "rx")
    val sc by animateFloatAsState(if (p != null) 0.96f else 1f, sp, label = "sc")
    val glow by animateFloatAsState(if (p != null) 0.2f else 0f, tween(220), label = "g")
    this.onSizeChanged { box = it }
        .pointerInput(Unit) {
            awaitEachGesture {
                val d = awaitFirstDown(requireUnconsumed = false)
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                at = d.position; last = d.position
                do {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    ev.changes.firstOrNull()?.let { at = it.position; last = it.position }
                } while (ev.changes.any { it.pressed })
                at = null
            }
        }
        .graphicsLayer { rotationX = rx; rotationY = ry; scaleX = sc; scaleY = sc; cameraDistance = 12f * density }
        .drawWithContent {
            drawContent()
            if (glow > 0.01f) drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = glow), Color.Transparent), last, 140.dp.toPx()))
        }
}

@Composable
fun Logo(size: Dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.3f))) {
        Image(painterResource(R.drawable.ic_logo_bg), null, Modifier.fillMaxSize())
        Image(painterResource(R.drawable.ic_logo_fg), "Xcoder AI", Modifier.fillMaxSize())
    }
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp) {
    Box(Modifier.size(size).shadow(6.dp, RoundedCornerShape(50), ambientColor = color, spotColor = color).clip(RoundedCornerShape(50)).background(color))
}
fun healthColor(h: String) = when (h) { "ok" -> X.Ok; "warn", "untested" -> X.Warn; else -> X.Red }

/** A progress ring with the value in the middle (dashboard and server). */
@Composable
fun RingStat(pct: Int, color: Color, title: String, sub: String, modifier: Modifier = Modifier) {
    val v by animateFloatAsState(pct.coerceIn(0, 100) / 100f, tween(1200), label = "ring")
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(74.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val sw = 8.dp.toPx(); val r = size.minDimension / 2 - sw / 2
                val tl = Offset(size.width / 2 - r, size.height / 2 - r); val sz = Size(r * 2, r * 2)
                drawArc(Color.White.copy(alpha = 0.08f), 0f, 360f, false, tl, sz, style = Stroke(sw))
                drawArc(color, -90f, 360f * v, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
            }
            Text("$pct%", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
        }
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(sub, color = X.Sub, fontSize = 11.sp)
    }
}

/** A smooth filled curve (requests by hour). */
@Composable
fun Curve(values: List<Int>, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val mx = (values.maxOrNull() ?: 0).coerceAtLeast(1).toFloat()
        val pts = values.mapIndexed { i, v -> Offset(i / (values.size - 1f) * size.width, size.height - 6.dp.toPx() - v / mx * (size.height - 16.dp.toPx())) }
        val line = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) { val a = pts[i - 1]; val b = pts[i]; val cx = (a.x + b.x) / 2; cubicTo(cx, a.y, cx, b.y, b.x, b.y) }
        }
        val fill = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(fill, Brush.verticalGradient(listOf(X.Blue.copy(alpha = 0.45f), Color.Transparent)))
        drawPath(line, X.Blue, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}
