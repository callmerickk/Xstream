package com.example.streamnest

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Openings in Surf UI (0.9.78): every app opens with what it does. Always deep black, never a coloured glow.
 * Xstream: posters circle and fold into the logo. Music: a sound wave becomes the headphones. Xpress: videos fall on a pile.
 * Xconnect: two people meet. StreamX has its own one ready (SurfStreamX.kt), it is not used yet.
 */

/** Where a spring that starts at [t] = 0 stands after [t] seconds (0 → 1). */
internal fun springAt(t: Float, response: Float, damping: Float): Float {
    if (t <= 0f) return 0f
    val w = 2f * PI.toFloat() / response
    if (damping >= 1f) return 1f - exp(-w * t) * (1f + w * t)
    val d = w * sqrt(1f - damping * damping)
    return 1f - exp(-damping * w * t) * (cos(d * t) + damping * w / d * sin(d * t))
}
internal fun part01(t: Float, from: Float, len: Float) = ((t - from) / len).coerceIn(0f, 1f)

/** The family's name: a ruby X, the rest silver, always in the brand's own letters. */
@Composable
internal fun SurfName(rest: String, size: TextUnit, modifier: Modifier = Modifier, tail: String = "", before: String = "") {
    val px = with(LocalDensity.current) { size.toPx() }
    val silver = remember(px) { Brush.verticalGradient(0.18f to Color.White, 0.72f to Color(0xFFB9BEC9), 1f to Color(0xFFE9ECF2), startY = 0f, endY = px * 1.4f) }
    val ruby = remember(px) { Brush.verticalGradient(0.1f to Color(0xFFFF6A5C), 0.5f to Color(0xFFF01C2A), 1f to Color(0xFFA80712), startY = 0f, endY = px * 1.4f) }
    val text = remember(rest, tail, before, px) { buildAnnotatedString {
        if (before.isNotEmpty()) withStyle(SpanStyle(silver)) { append(before) }
        withStyle(SpanStyle(ruby)) { append("X") }
        withStyle(SpanStyle(silver)) { append(rest) }
        if (tail.isNotEmpty()) withStyle(SpanStyle(silver, fontWeight = FontWeight.Medium, fontStyle = FontStyle.Italic)) { append(" $tail") }
    } }
    Text(text, modifier, fontSize = size, fontFamily = BrandFont, fontWeight = FontWeight.Bold, letterSpacing = (-0.03f * size.value).sp, color = Color.White, maxLines = 1, softWrap = false)
}

/** This app's own name, whichever of the two it is: Xstream (ruby X first) or StreamX (ruby X last). */
@Composable
internal fun SurfOwnName(size: TextUnit, modifier: Modifier = Modifier, tail: String = "") = if (Brand.X_FIRST) SurfName(Brand.NAME.drop(1), size, modifier, tail) else SurfName("", size, modifier, tail, Brand.NAME.dropLast(1))

/** The pictures the opening uses: the ones in front on Home last time, so they are on the phone already. */
internal object OpenPics {
    private fun sp(c: Context) = c.getSharedPreferences("open_pics", Context.MODE_PRIVATE)
    fun save(c: Context, app: String, list: List<String>) { if (list.size >= 3) sp(c).edit().putString(app, list.take(5).joinToString("\n")).apply() }
    fun get(c: Context, app: String): List<String> = sp(c).getString(app, "").orEmpty().split("\n").filter { it.isNotBlank() }
}

@Composable
internal fun OpenCard(url: String?, wide: androidx.compose.ui.unit.Dp, high: androidx.compose.ui.unit.Dp, round: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    val ctx = LocalContext.current; val shape = RoundedCornerShape(round); val den = LocalDensity.current.density
    Box(modifier.size(wide, high).clip(shape).background(Brush.verticalGradient(listOf(Color(0xFF2B2D35), Color(0xFF14151A)))).border(1.dp, Color(0x40FFFFFF), shape)) {
        if (url != null) AsyncImage(remember(url) { ImageRequest.Builder(ctx).data(url).size((wide.value * den).toInt(), (high.value * den).toInt()).build() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** The dark stage: a breath of light in the middle, so it is deep and not flat. */
@Composable
internal fun OpenStage() = Canvas(Modifier.fillMaxSize()) {
    drawRect(Color(0xFF060608))
    drawRect(Brush.radialGradient(0f to Color(0xFF20222A), 0.62f to Color(0xFF0B0B0E), 1f to Color(0xFF060608), center = Offset(size.width / 2, size.height * 0.46f), radius = size.height * 0.46f))
}

/** Runs [t] in seconds; a slow first frame never makes the movement jump. */
@Composable
internal fun openClock(end: Float, land: Float, onLanded: () -> Unit, onDone: () -> Unit): FloatState {
    val t = remember { mutableFloatStateOf(0f) }
    val done by rememberUpdatedState(onDone); val landed by rememberUpdatedState(onLanded)
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        val still = android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        if (still) { t.floatValue = land; landed(); kotlinx.coroutines.delay(500); done(); return@LaunchedEffect }
        var last = 0L; var said = false
        while (t.floatValue < end) withFrameNanos { n ->
            if (last != 0L) t.floatValue += ((n - last) / 1e9f).coerceIn(0f, 0.034f)
            last = n
            if (!said && t.floatValue >= land) { said = true; landed() }
        }
        done()
    }
    return t
}

@Composable
internal fun SurfOpening(app: FamApp, onLanded: () -> Unit = {}, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val pics = remember(app) { OpenPics.get(ctx, app.key) }
    val name = when (app) { FamApp.MAIN -> 1.72f; FamApp.MUSIC -> 1.6f; FamApp.XPRESS -> 1.5f; else -> 1.62f }
    // The page below is built only when everything stands still: building it takes a moment, and it stopped the logo half way.
    val land = name + 0.74f; val out = land + 0.14f
    val clock = openClock(out + 0.42f, land, onLanded, onDone)
    val pop = when (app) { FamApp.MAIN -> 1.28f; FamApp.MUSIC -> 1.05f; FamApp.XPRESS -> 1.0f; else -> 1.12f }
    val hap = androidx.compose.ui.platform.LocalHapticFeedback.current
    LaunchedEffect(Unit) { snapshotFlow { clock.floatValue >= pop }.collect { if (it) hap.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) } }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }.graphicsLayer { alpha = 1f - part01(clock.floatValue, out, 0.4f) }) {
        OpenStage()
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            when (app) {
                FamApp.MAIN -> repeat(5) { i ->
                    // They run in a circle, seen from the side, faster and then into the middle.
                    OpenCard(pics.getOrNull(i), 210.dp, 307.dp, 26.dp, Modifier.graphicsLayer {
                        val k = part01(clock.floatValue, 0f, 1.5f); val e = 1f - (1f - k).pow(2.6f); val a = e * PI.toFloat() * 2.4f + i * 1.2566f - 1.2f
                        val fold = part01(k, 0.62f, 0.38f).pow(2); val z = (cos(a) + 1f) / 2f; val r = (270f - 90f * (k * 2.2f).coerceAtMost(1f)) * (1f - fold)
                        translationX = sin(a) * r * density; translationY = (z - 0.5f) * 34f * (1f - fold) * density
                        val s = (0.34f + 0.4f * z) * (1f - fold * 0.62f); scaleX = s; scaleY = s; rotationZ = sin(a) * -7f * (1f - fold)
                        alpha = (k * 7f - i * 0.35f).coerceIn(0f, 1f) * (1f - part01(fold, 0.72f, 0.28f))
                    })
                }
                FamApp.MUSIC -> Canvas(Modifier.fillMaxSize()) { wave(clock.floatValue) }
                FamApp.XPRESS -> repeat(3) { i ->
                    OpenCard(pics.getOrNull(i), 214.dp, 122.dp, 22.dp, Modifier.graphicsLayer {
                        val t = clock.floatValue; val f = springAt(t - i * 0.21f, 0.46f, 0.66f); val g = springAt(t - 0.98f, 0.34f, 1f)
                        translationX = lerp(lerp(floatArrayOf(-150f, 170f, 0f)[i], floatArrayOf(-16f, 14f, 0f)[i], f), 0f, g) * density
                        translationY = lerp(lerp(-size.height / density - 420f, -20f + i * 12f, f), 0f, g) * density
                        rotationZ = lerp(lerp(floatArrayOf(-30f, 26f, 8f)[i], floatArrayOf(-9f, 7f, -2f)[i], f), -6f, g)
                        val s = lerp(1f, 0.42f, g); scaleX = s; scaleY = s; alpha = 1f - g
                    })
                }
                else -> Canvas(Modifier.fillMaxSize()) { bubbles(clock.floatValue) }
            }
            OpenLogo(clock, pop, name, fall = app == FamApp.MUSIC, turn = app == FamApp.XPRESS, logo = { m -> FamLogo(app, 128.dp, m) }) { m ->
                when (app) {
                    FamApp.MAIN -> SurfOwnName(44.sp, m); FamApp.MUSIC -> SurfOwnName(34.sp, m, tail = "Music")
                    FamApp.XPRESS -> SurfName("press", 44.sp, m); else -> SurfName("connect", 42.sp, m)
                }
            }
        }
    }
}

/** Too faint to see, but drawn: the letters and the logo are ready for the screen before they have to move. */
private const val READY = 0.005f

/** The logo pops in the middle, then makes place for the name. */
@Composable
internal fun BoxScope.OpenLogo(clock: FloatState, pop: Float, name: Float, fall: Boolean = false, turn: Boolean = false, logo: @Composable (Modifier) -> Unit, word: @Composable (Modifier) -> Unit) {
    var wide by remember { mutableIntStateOf(0) }
    val place = Modifier.graphicsLayer {
        val t = clock.floatValue; val p = springAt(t - pop, 0.44f, 0.58f); val k = springAt(t - name, 0.5f, 0.82f)
        alpha = part01(t, pop, 0.14f).coerceAtLeast(READY)
        val full = 74.dp.toPx() + 10.dp.toPx() + wide
        translationX = (-full / 2f + 37.dp.toPx()) * k
        if (fall) translationY = -62.dp.toPx() * (1f - springAt(t - pop, 0.5f, 0.55f))
        if (turn) rotationZ = -14f * (1f - springAt(t - pop, 0.5f, 0.5f))
        val s = lerp(0.3f + 0.8f * p, 74f / 128f, k); scaleX = s; scaleY = s
    }
    // A soft mirror on the floor.
    logo(place.graphicsLayer { translationY = 118.dp.toPx(); scaleY = -1f; alpha = 0.16f; compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent(); drawRect(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color.Black), blendMode = BlendMode.DstIn)
    })
    logo(place)
    word(Modifier.onSizeChanged { wide = it.width }.graphicsLayer {
        val t = clock.floatValue; val k = springAt(t - name - 0.04f, 0.5f, 0.8f); val full = 74.dp.toPx() + 10.dp.toPx() + wide
        translationX = full / 2f - wide / 2f - 30.dp.toPx() * (1f - k); alpha = part01(t, name + 0.03f, 0.26f).coerceAtLeast(READY)
    })
}

private fun DrawScope.wave(t: Float) {
    if (t > 1.6f) return
    val g = part01(t, 1f, 0.45f); val c = center; val d = density
    val paint = Brush.verticalGradient(listOf(Color.White, Color(0xFF9AA0AC)), c.y - 60 * d, c.y + 60 * d)
    for (i in 0 until 33) {
        val x = (i - 16) / 16f; val a = (t * 2.6f - (1f - abs(x)) * 0.9f).coerceIn(0f, 1f)
        val h = (0.16f + 0.84f * abs(sin(t * 7f + i * 0.7f) * cos(t * 4.3f - i * 0.4f))) * (1f - x * x * 0.7f) * a * (1f - g) * 120f * d
        if (h > 0.5f) drawRoundRect(paint, Offset(c.x + x * 165f * (1f - g * 0.75f) * d - 2.5f * d, c.y - h / 2), Size(5f * d, h), CornerRadius(2.5f * d), alpha = a * (1f - g))
    }
}

private val bubble = Path().apply { addSvg("M30 6h90a26 26 0 0 1 26 26v32a26 26 0 0 1-26 26H62l-26 24V90h-6A26 26 0 0 1 4 64V32A26 26 0 0 1 30 6z") }
private fun Path.addSvg(s: String) { addPath(androidx.compose.ui.graphics.vector.PathParser().parsePathString(s).toPath()) }

private fun DrawScope.bubbles(t: Float) {
    val g = springAt(t - 1.12f, 0.36f, 1f); if (g > 0.995f) return
    for (n in 0..1) {
        val a = springAt(t - n * 0.26f, 0.6f, 0.66f); val way = if (n == 0) 1f else -1f
        val den = density
        val x = lerp(lerp(-255f, -65f, a) * way, 0f, g) + (if (n == 1) 2f * (1f - g) else 0f); val y = lerp(if (n == 0) -50f else 50f, 0f, g); val s = lerp(0.9f, 0.35f, g)
        withTransform({
            translate(center.x + x * den, center.y + y * den); rotate(-14f * way * (1f - a), Offset.Zero); scale(s * den * way, s * den, Offset.Zero); translate(-75f, -60f)
        }) {
            val al = (1f - g) * part01(t, n * 0.26f, 0.12f)
            drawPath(bubble, if (n == 0) Color(0xFFF3EFE6) else Color(0xFFC79A4A), al)
            for (i in 0..2) drawCircle(Color(0xFF141012), 8f, Offset(46f + 29f * i, 48f - maxOf(0f, sin(t * 8f - i * 0.7f)) * 11f), al)
        }
    }
}
