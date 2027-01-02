package com.example.streamnest

// 0.9.25 Liquid glass theme: real glass that bends what is behind it (Android 13+, phones with enough memory),
// light glass everywhere else. Our own shader and physics; nothing copied from other projects.

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/** Whether the Liquid glass theme is on, and the colour of the front poster (Home is tinted by it). */
object Liquid {
    fun on(texts: Map<String, String>?): Boolean = Feature.liquid25 && !BuildConfig.IS_TV && (texts?.get("liquid") == "yes" || Surf.on(texts))
    val tint = MutableStateFlow(Color(0xFF2A1450))
    /** "full" = real refraction allowed on this phone; else light glass only. */
    @Volatile private var full: Boolean? = null
    fun real(ctx: android.content.Context): Boolean = full ?: (false && Build.VERSION.SDK_INT >= 33 && !MusicPerf.lightGlass(ctx)).also { full = it }
}

/** What glass bends: a layer that records the content under the glass, and where that content sits on screen. */
class Backdrop internal constructor() {
    internal var layer: GraphicsLayer? = null
    internal var origin by mutableStateOf(Offset.Zero)
    /** Bumped each time the content is recorded again, so the glass over it redraws too. */
    internal var version by mutableIntStateOf(0)
}

@Composable
fun rememberBackdrop(): Backdrop {
    val l = rememberGraphicsLayer()
    return remember { Backdrop() }.also { it.layer = l }
}

/** Put this on the content that glass will sit over. The glass itself must NOT be inside this content. */
fun Modifier.backdropSource(b: Backdrop): Modifier = this
    .onGloballyPositioned { b.origin = it.positionInRoot() }
    .drawWithContent {
        val l = b.layer
        if (l == null) { drawContent(); return@drawWithContent }
        l.record { this@drawWithContent.drawContent() }
        drawLayer(l)
        b.version++
    }

private object GlassShader {
    // A rounded-rectangle lens: the edge bends the picture inwards (like a thick glass rim), with a hint of colour split.
    const val SRC = """
        uniform shader content;
        uniform float2 size;
        uniform float radius;
        uniform float depth;
        uniform float strength;
        uniform float chroma;
        float sdRound(float2 p, float2 b, float r) {
            float2 q = abs(p) - b + r;
            return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
        }
        half4 main(float2 p) {
            float2 c = size * 0.5;
            float2 lp = p - c;
            float d = sdRound(lp, c, radius);
            float t = clamp(1.0 + d / depth, 0.0, 1.0);
            float bend = t * t * t * strength;
            float e = 1.0;
            float2 g = float2(sdRound(lp + float2(e, 0.0), c, radius) - sdRound(lp - float2(e, 0.0), c, radius),
                              sdRound(lp + float2(0.0, e), c, radius) - sdRound(lp - float2(0.0, e), c, radius));
            float2 n = g / max(length(g), 0.0001);
            float2 sp = p - n * bend;
            float2 cs = n * bend * chroma;
            float2 lo = float2(0.5);
            float2 hi = size - 0.5;
            half4 mid = content.eval(clamp(sp, lo, hi));
            half r = content.eval(clamp(sp - cs, lo, hi)).r;
            half b = content.eval(clamp(sp + cs, lo, hi)).b;
            return half4(r, mid.g, b, mid.a);
        }
    """
}

/**
 * Glass over [b]. Real refraction (bent edges, slight blur, colour split) where the phone allows it; otherwise the
 * light glass from GlassKit. [level] 1 = full lens (bars, Island, sheets, player controls, Watch Now), 0.5 = softer.
 */
fun Modifier.liquidGlass(b: Backdrop?, corner: Dp, tint: Color = Color(0x1AFFFFFF), level: Float = 1f, blur: Dp = 3.dp, chroma: Float = 0.14f): Modifier = composed {
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(corner)
    if (b == null || Build.VERSION.SDK_INT < 33 || !Liquid.real(ctx)) this.lightGlass(shape, Color.White, 0.8f * level + 0.2f)
    else real(b, corner, tint, level, blur, chroma)
}

@RequiresApi(33)
private fun Modifier.real(b: Backdrop, corner: Dp, tint: Color, level: Float, blur: Dp, chroma: Float = 0.14f): Modifier = composed {
    val shape = RoundedCornerShape(corner)
    var pos by remember { mutableStateOf(Offset.Zero) }
    val shader = remember { RuntimeShader(GlassShader.SRC) }
    val inner = rememberGraphicsLayer()
    this
        .onGloballyPositioned { pos = it.positionInRoot() }
        .clip(shape)
        .drawBehind {
            @Suppress("UNUSED_VARIABLE") val v = b.version   // redraw when the content behind changes
            val src = b.layer ?: return@drawBehind
            val d = pos - b.origin
            val r = corner.toPx().coerceAtMost(size.minDimension / 2f)
            shader.setFloatUniform("size", size.width, size.height)
            shader.setFloatUniform("radius", r)
            shader.setFloatUniform("depth", (size.minDimension * 0.5f).coerceAtMost(26.dp.toPx()))
            shader.setFloatUniform("strength", 16.dp.toPx() * level)
            shader.setFloatUniform("chroma", chroma)
            val bp = blur.toPx().coerceAtLeast(0.1f)
            inner.renderEffect = RenderEffect.createChainEffect(
                RenderEffect.createRuntimeShaderEffect(shader, "content"),
                RenderEffect.createBlurEffect(bp, bp, Shader.TileMode.CLAMP),
            ).asComposeRenderEffect()
            inner.record { translate(-d.x, -d.y) { drawLayer(src) } }
            drawLayer(inner)
            drawRect(tint)
        }
        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.6f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.32f))), shape)
        .drawWithContent {
            drawContent()
            drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.16f), 0.4f to Color.White.copy(alpha = 0.04f), 0.55f to Color.Transparent, 1f to Color.Transparent))
        }
}

/**
 * Jelly physics: pressing squashes it a little, dragging stretches it towards the finger (with a rubber band),
 * and letting go springs it back with a small wobble. A press that did not travel counts as a tap.
 */
fun Modifier.jelly(onClick: () -> Unit): Modifier = composed {
    val scope = rememberCoroutineScope()
    val press = remember { Animatable(0f) }
    val pull = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    this
        .graphicsLayer {
            val p = press.value
            val o = pull.value
            val w = size.width.coerceAtLeast(1f); val h = size.height.coerceAtLeast(1f)
            val stretchX = (abs(o.x) / w).coerceAtMost(0.4f)
            val stretchY = (abs(o.y) / h).coerceAtMost(0.6f)
            scaleX = 1f + 0.05f * p + 0.35f * stretchX - 0.12f * stretchY
            scaleY = 1f + 0.05f * p + 0.30f * stretchY - 0.12f * stretchX
            translationX = o.x * 0.35f
            translationY = o.y * 0.35f
        }
        .pointerInput(onClick) {
            val limit = 70.dp.toPx()
            fun rubber(v: Float) = sign(v) * limit * (1f - 1f / (abs(v) / limit + 1f))
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                scope.launch { press.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 700f)) }
                var total = Offset.Zero
                var tap = true
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (ch.isConsumed && total.getDistance() > 2f) { tap = false }
                    if (!ch.pressed) break
                    total += ch.positionChange()
                    if (total.getDistance() > 18.dp.toPx()) tap = false
                    val target = Offset(rubber(total.x), rubber(total.y))
                    scope.launch { pull.snapTo(target) }
                }
                scope.launch { press.animateTo(0f, spring(dampingRatio = 0.38f, stiffness = 320f)) }
                scope.launch { pull.animateTo(Offset.Zero, spring(dampingRatio = 0.42f, stiffness = 260f)) }
                if (tap) onClick()
            }
        }
}
