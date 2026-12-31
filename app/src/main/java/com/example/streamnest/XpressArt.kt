package com.example.streamnest

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Xpress' logo "Fast X" (the owner's pick, 29 Dec 2026): Music's dark tile and glossy red ribbon X, leaning forward, with
 * three silver speed lines behind it. Drawn on a 1024-unit canvas; the launcher icon (ic_xpress_*) is the same art.
 */
private val XpBar = Brush.verticalGradient(
    0f to Color(0xFFFF7A7F), 0.3f to Color(0xFFF01622), 0.8f to Color(0xFFB8060F), 1f to Color(0xFF6E0007), startY = -82f, endY = 82f)
private val XpPillBrush = Brush.verticalGradient(0f to Color(0xFFFF2A34), 1f to Color(0xFFB8050E), startY = 0f, endY = 97f)
/** x, y, width of the three speed lines. */
private val XpLines = listOf(Triple(174f, 333f, 195f), Triple(102f, 481f, 287f), Triple(174f, 630f, 195f))
private val XpSkew = Matrix().apply { values[Matrix.SkewX] = -0.158f }

internal fun DrawScope.xpressArt(pulse: Float = 0f) {
    if (pulse > 0f && pulse < 3f) XpLines.forEachIndexed { i, (x, y, w) ->
        val p = (pulse - i * 0.12f).let { if (it <= 0f) return@forEachIndexed else it % 1f }
        drawRoundRect(Color(0xFFFFB3B8), Offset(x + 350f - 700f * p, y + 13f), Size(w, 36f), CornerRadius(18f), alpha = (1f - p) * 0.9f)
    }
    XpLines.forEach { (x, y, w) ->
        drawRoundRect(Brush.horizontalGradient(listOf(Color(0x408A8A93), Color(0xFFF4F4F6)), x, x + w), Offset(x, y), Size(w, 62f), CornerRadius(31f))
    }
    withTransform({ translate(625f, 512f); transform(XpSkew) }) {
        for (deg in floatArrayOf(-45f, 45f)) withTransform({ rotate(deg, Offset.Zero) }) {
            drawRoundRect(Color.Black.copy(alpha = 0.35f), Offset(-276f, -62f), Size(573f, 164f), CornerRadius(82f))
            drawRoundRect(XpBar, Offset(-287f, -82f), Size(573f, 164f), CornerRadius(82f))
            drawRoundRect(Color.White.copy(alpha = 0.45f), Offset(-235f, -57f), Size(470f, 31f), CornerRadius(15f))
        }
    }
}

@Composable
fun XpressLogo(size: Dp, modifier: Modifier = Modifier, pulse: () -> Float = { 0f }) {
    if (XcSurf.look) { FamLogo(FamApp.XPRESS, size, modifier); return }
    val clip = remember { Path() }
    Canvas(modifier.size(size)) {
        val k = this.size.minDimension / 1024f
        withTransform({ scale(k, k, Offset.Zero) }) {
            xLogoTile()
            clip.reset(); clip.addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, 1024f, 1024f, CornerRadius(230f)))
            withTransform({ clipPath(clip) }) { xpressArt(pulse()) }
        }
    }
}

private val XpLetters: Path by lazy {
    PathParser().parsePathString("M0,30V0H12A9,9 0 0 1 12,18H0 M36,0V30H52 M62,30L75,0L88,30M67,20H83 M96,0L108,16L120,0M108,16V30").toPath()
}

/** The red "● PLAY" pill of the opening. */
@Composable
private fun XpressPill(width: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(width, width * (97f / 300f))) {
        val k = size.width / 300f
        withTransform({ scale(k, k, Offset.Zero) }) {
            drawRoundRect(XpPillBrush, Offset(3f, 3f), Size(294f, 91f), CornerRadius(45f))
            drawRoundRect(Color(0xFF5A0006), Offset(3f, 3f), Size(294f, 91f), CornerRadius(45f), style = Stroke(5f))
            drawCircle(Color.White, 13f, Offset(68f, 48.5f))
            withTransform({ translate(102f, 30f); scale(1.22f, 1.22f, Offset.Zero) }) {
                drawPath(XpLetters, Color.White, style = Stroke(6.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

/**
 * Xpress' opening: Xstream Music's steps, colours and timing. The logo pops while its speed lines shoot past, "press"
 * slides in, the red X pops, the PLAY pill pops under the "ss" and runs out to the right; then the red X flies at you.
 */
@Composable
fun XpressOpening(onLanded: () -> Unit = {}, onDone: () -> Unit) {
    if (XcSurf.look) { SurfOpening(FamApp.XPRESS, onLanded, onDone); return }
    val bg = remember { Animatable(0f) }
    val mark = remember { Animatable(0f) }
    val word = remember { Animatable(0f) }
    val x = remember { Animatable(0f) }
    val pill = remember { Animatable(0f) }
    val pulse = remember { Animatable(0f) }
    val zoom = remember { Animatable(1f) }
    val out = remember { Animatable(1f) }
    val xAlpha = remember { Animatable(1f) }
    val done by rememberUpdatedState(onDone)
    /** Where the first "s" of "press" starts, and the bottom of the line (px). */
    var ss by remember { mutableStateOf(IntOffset.Zero) }

    LaunchedEffect(Unit) {
        launch { bg.animateTo(1f, tween(600)) }
        launch { delay(260); mark.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 260f)) }
        launch { delay(780); word.animateTo(1f, tween(480, easing = FastOutSlowInEasing)) }
        delay(980)
        launch { pulse.animateTo(3f, tween(900, easing = LinearEasing)) }
        launch { delay(120); pill.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 300f)) }
        x.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 300f))
        delay(650)
        launch { out.animateTo(0f, tween(320)) }
        launch { delay(250); bg.animateTo(0f, tween(800)) }
        launch { delay(260); xAlpha.animateTo(0f, tween(700)) }
        zoom.animateTo(26f, tween(950, easing = CubicBezierEasing(0.6f, 0f, 0.8f, 0.4f)))
        done()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = bg.value }) {
            drawRect(Brush.linearGradient(listOf(Color(0xFF1C0B34), Color(0xFF12061F), Color(0xFF07040A)), Offset.Zero, Offset(size.width, size.height)))
            drawRect(Brush.radialGradient(listOf(Color(0x80803CC8), Color.Transparent), Offset(size.width * 0.5f, size.height * 0.2f), size.maxDimension * 0.6f))
            drawRect(Brush.radialGradient(listOf(Color(0x99E50914), Color.Transparent), Offset(size.width * 0.5f, size.height * 0.88f), size.maxDimension * 0.8f))
        }
        Row(Modifier.align(Alignment.Center).offset(x = (-18).dp, y = (-30).dp), verticalAlignment = Alignment.CenterVertically) {
            XpressLogo(76.dp, Modifier.graphicsLayer {
                val v = mark.value
                alpha = v.coerceIn(0f, 1f) * out.value
                scaleX = 0.5f + 0.5f * v; scaleY = scaleX
            }) { pulse.value }
            Spacer(Modifier.width(14.dp))
            ZoomX(44f, { x.value }, { zoom.value }, { xAlpha.value })
            Box {
                Text(
                    "press",
                    Modifier.graphicsLayer { alpha = word.value * out.value; translationX = (1f - word.value) * -18.dp.toPx() },
                    fontFamily = BrandFont, fontWeight = FontWeight.Bold, fontSize = 44.sp, letterSpacing = (-1).sp, color = Color.White, softWrap = false,
                    onTextLayout = { r -> ss = IntOffset(r.getHorizontalPosition(3, true).toInt(), r.getLineBaseline(0).toInt()) },
                )
                XpressPill(99.dp, Modifier.offset { IntOffset(ss.x, ss.y + 11.dp.roundToPx()) }.graphicsLayer {
                    val v = pill.value
                    alpha = v.coerceIn(0f, 1f) * out.value
                    val s = 0.4f + 0.6f * v; scaleX = s; scaleY = s
                    transformOrigin = TransformOrigin(0f, 0.5f)
                })
            }
        }
    }
}
