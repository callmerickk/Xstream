package com.example.streamnest

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/*
 * The guide of an update (0.9.77, owner's rule): a short film that plays by itself. A finger touches a small phone, things open
 * under it, and one line says what is happening. It is drawn, so it is always sharp and adds nothing to the app's size.
 *
 * EVERY UPDATE GETS ONE: add a [GuideFilm] with the new version code to [GuideFilms.all], with a [GuideScene] for each new thing.
 * It shows once after the update (and to new people), and again from Settings.
 */

/** One part of a film: [draw] gets the time in seconds since the part began. The phone's screen is 390 × 780 units. */
class GuideScene(val title: String, val words: String, val secs: Float, val draw: GuidePen.(Float) -> Unit)
class GuideFilm(val version: Int, val scenes: List<GuideScene>, val tabletOnly: Boolean = false)

object GuideFilms {
    val all = listOf(GuideFilm(139, film139), GuideFilm(140, film140), GuideFilm(141, film141), GuideFilm(142, film142), GuideFilm(143, film143), GuideFilm(144, film144), GuideFilm(148, film148), GuideFilm(149, film149, tabletOnly = true))
    var show by mutableStateOf(false); private set
    private fun sp(ctx: Context) = ctx.getSharedPreferences("guideFilm", Context.MODE_PRIVATE)
    /** 0.9.87: a tablet (Surf UI, smallest side 600 dp and more) also gets the tablet films; a phone never sees them. */
    fun tablet(ctx: Context) = Surf.EVERYONE && ctx.resources.configuration.smallestScreenWidthDp >= 600
    fun mine(ctx: Context) = all.filter { !it.tabletOnly || tablet(ctx) }
    fun due(ctx: Context) = mine(ctx).maxOf { it.version }.let { it <= BuildConfig.VERSION_CODE && sp(ctx).getInt("seen", 0) < it }
    fun again() { show = true }
    fun done(ctx: Context) { show = false; sp(ctx).edit().putInt("seen", all.maxOf { it.version }).apply() }
}

/** Plays the newest film once ([ready] = Home is in front and nothing else asks for attention). */
@Composable
fun GuideGate(ready: Boolean) {
    val ctx = LocalContext.current
    var due by remember { mutableStateOf(GuideFilms.due(ctx)) }
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(ready, due) { if (ready && due) { kotlinx.coroutines.delay(900); on = true } }
    if (on || GuideFilms.show) GuidePlayer(GuideFilms.mine(ctx).maxBy { it.version }) { GuideFilms.done(ctx); due = false; on = false }
}

/** The pictures the films draw with (the apps' logos, then the friends). */
@Composable
internal fun guideLogos(): List<ImageBitmap?> { val ctx = LocalContext.current; return remember { FamApp.entries.map { a -> runCatching { androidx.core.content.ContextCompat.getDrawable(ctx, AppIcons.pictures.first { it.id == a.own }.res)?.toBitmap(256, 256)?.asImageBitmap() }.getOrNull() } + listOf(R.drawable.friend_a_face, R.drawable.friend_j_face, R.drawable.fw_a_grin, R.drawable.fw_a_body, R.drawable.fw_a_arm1).map { r -> runCatching { android.graphics.BitmapFactory.decodeResource(ctx.resources, r, android.graphics.BitmapFactory.Options().apply { inScaled = false }).asImageBitmap() }.getOrNull() } } }

/** 0.9.86: one part of a film, looping in a small phone (the permission page). [playing] false = it stands still.
 *  With Android's animations off it shows one still picture, taken near the end. */
@Composable
fun GuideLoop(scene: GuideScene, playing: Boolean, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val words = rememberTextMeasurer(cacheSize = 32); val logos = guideLogos()
    val still = remember { runCatching { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false) }
    var t by remember(scene) { mutableFloatStateOf(if (still) scene.secs * 0.82f else 0f) }
    LaunchedEffect(scene, playing, still) {
        if (!playing || still) return@LaunchedEffect
        var last = withFrameNanos { it }
        // real time, also on a slow phone that draws few frames (at most a quarter second per frame)
        while (true) { val now = withFrameNanos { it }; t += ((now - last) / 1e9f).coerceAtMost(0.25f); if (t >= scene.secs) t = 0f; last = now }
    }
    Canvas(modifier.aspectRatio(0.5f).semantics { contentDescription = "${scene.title}. ${scene.words}" }) { phone(words, logos) { scene.draw(this, t) } }
}

@Composable
private fun GuidePlayer(film: GuideFilm, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val words = rememberTextMeasurer(cacheSize = 64)
    val logos = guideLogos()
    var i by remember { mutableIntStateOf(0) }
    var t by remember { mutableFloatStateOf(0f) }
    var hold by remember { mutableStateOf(false) }
    val end by rememberUpdatedState(onDone)
    val come = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { come.animateTo(1f, surfSpring(0.5f, 0.9f)) }
    LaunchedEffect(i) {
        t = 0f; var last = withFrameNanos { it }
        while (t < film.scenes[i].secs) { val now = withFrameNanos { it }; if (!hold) t += ((now - last) / 1e9f).coerceAtMost(0.05f); last = now }
        // The last part stays on its end until it is closed.
        if (i < film.scenes.lastIndex) i++
    }
    BackHandler { end() }
    val s = film.scenes[i]
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = come.value.coerceIn(0f, 1f) }.background(Brush.verticalGradient(listOf(Color(0xFF3A1420), Color(0xFF160C12), SurfNight))).pointerInput(Unit) {
        detectTapGestures(onPress = { hold = true; tryAwaitRelease(); hold = false }) { o -> if (o.x < size.width * 0.3f) { if (i > 0) i-- else t = 0f } else if (i < film.scenes.lastIndex) i++ }
    }) {
        Column(Modifier.align(Alignment.TopCenter).fillMaxHeight().widthIn(max = SurfWide.SHEET).fillMaxWidth().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(5.dp)) {
                film.scenes.indices.forEach { k ->
                    Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(Color(0x40FFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth().graphicsLayer { scaleX = if (k < i) 1f else if (k > i) 0f else (t / s.secs).coerceIn(0f, 1f); transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }.background(Color.White)) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("New in ${Brand.NAME}", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xCCFFFFFF))
                Box(Modifier.press(0.92f) { end() }.height(44.dp).padding(horizontal = 8.dp), Alignment.Center) { Text("Skip", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xCCFFFFFF)) }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) {
                Canvas(Modifier.fillMaxHeight().aspectRatio(0.5f, matchHeightConstraintsFirst = true).semantics { contentDescription = "${s.title}. ${s.words}" }) { phone(words, logos) { s.draw(this, t) } }
            }
            androidx.compose.animation.AnimatedContent(i, Modifier.fillMaxWidth().height(116.dp), transitionSpec = {
                (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(260, 60)) + androidx.compose.animation.slideInVertically(surfSpring(0.5f, 0.9f)) { it / 4 }).togetherWith(androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(140)))
            }, label = "guide") { k ->
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(film.scenes[k].title, Modifier.padding(top = 6.dp), fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp, color = Color.White, textAlign = TextAlign.Center)
                    Text(film.scenes[k].words, Modifier.padding(top = 6.dp).widthIn(max = 340.dp), fontSize = 15.sp, lineHeight = 21.sp, color = Color(0xCCFFFFFF), textAlign = TextAlign.Center)
                }
            }
            SurfPill(if (i == film.scenes.lastIndex) "Let's go" else "Next", null, Modifier.fillMaxWidth().padding(bottom = 14.dp), height = 52.dp) { if (i == film.scenes.lastIndex) end() else i++ }
        }
    }
}

private fun DrawScope.phone(words: TextMeasurer, logos: List<ImageBitmap?>, draw: GuidePen.() -> Unit) {
    val r = size.width * 0.13f
    drawRoundRect(Color(0xFF2A2328), size = size, cornerRadius = CornerRadius(r)); val b = size.width * 0.016f
    val inner = Rect(b, b, size.width - b, size.height - b); val ri = r - b
    clipPath(Path().apply { addRoundRect(RoundRect(inner, CornerRadius(ri))) }) {
        withTransform({ translate(inner.left, inner.top); val k = inner.width / 390f; scale(k, k, Offset.Zero) }) { GuidePen(this, words, logos, inner.width / 390f).draw() }
    }
    drawRoundRect(Color(0x40FFFFFF), size = size, cornerRadius = CornerRadius(r), style = Stroke(1.dp.toPx()))
}

/** What the parts of a film draw with. Everything is in the small phone's own units (390 wide, 780 high). */
class GuidePen(val d: DrawScope, private val words: TextMeasurer, val logos: List<ImageBitmap?>, private val k: Float) {
    private val W = 390f; private val H = 780f
    // ── time ──
    /** 0 → 1 from second [at], as a spring that swings a little. */
    fun go(t: Float, at: Float, len: Float = 0.5f, swing: Float = 0.22f): Float { val x = (t - at) / len; if (x <= 0f) return 0f; if (x > 4f) return 1f; val w = 2f * PI.toFloat() * 0.62f; return 1f - exp(-4.4f * x * (1f - swing * 0.5f)) * (cos(w * x * swing * 3f) + 0.3f * sin(w * x * swing * 3f) * swing) }
    /** 0 → 1, even at both ends: a finger that moves. */
    fun move(t: Float, at: Float, len: Float): Float { val x = ((t - at) / len).coerceIn(0f, 1f); return x * x * (3f - 2f * x) }
    fun mix(a: Float, b: Float, v: Float) = a + (b - a) * v
    fun mix(a: Rect, b: Rect, v: Float) = Rect(mix(a.left, b.left, v), mix(a.top, b.top, v), mix(a.right, b.right, v), mix(a.bottom, b.bottom, v))

    // ── things ──
    fun box(r: Rect, c: Color, round: Float, line: Color? = null) { d.drawRoundRect(c, r.topLeft, r.size, CornerRadius(round)); if (line != null) d.drawRoundRect(line, r.topLeft, r.size, CornerRadius(round), style = Stroke(1.4f)) }
    fun room(c: Color) = d.drawRect(Brush.verticalGradient(0f to surfMix(c, 0.74f), 0.3f to surfMix(c, 0.42f), 0.7f to surfMix(c, 0.12f), 1f to SurfNight, startY = 0f, endY = H), size = Size(W, H))
    fun text(s: String, x: Float, y: Float, size: Float, c: Color = Color.White, bold: Boolean = true, mid: Boolean = false, wide: Float = 380f) {
        val l = words.measure(s, TextStyle(fontSize = with(d) { (size * k).toSp() }, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium, fontFamily = InterFont), maxLines = 2, constraints = androidx.compose.ui.unit.Constraints(maxWidth = (wide * k).toInt().coerceAtLeast(1)))
        val w = l.size.width / k; val h = l.size.height / k
        d.withTransform({ translate(if (mid) x - w / 2 else x, if (mid) y - h / 2 else y); scale(1f / k, 1f / k, Offset.Zero) }) { drawText(l, c) }
    }
    val colours = listOf(Color(0xFF4F86A8), Color(0xFFD9753A), Color(0xFF8566C9), Color(0xFFC4283A), Color(0xFF3F8F86), Color(0xFFCF5F7F), Color(0xFFD7A02C), Color(0xFF3D74B8))
    fun colour(n: Int) = colours[n.mod(colours.size)]
    /** An invented film: a sky, a light and hills in its own colour. */
    fun film(r: Rect, n: Int, round: Float, shade: Float = 0f, a: Float = 1f) {
        val c = colour(n); val p = Path().apply { addRoundRect(RoundRect(r, CornerRadius(round))) }
        d.clipPath(p) {
            drawRect(Brush.verticalGradient(listOf(lerp(c, Color.White, 0.22f), c, lerp(c, Color.Black, 0.62f)), r.top, r.bottom), r.topLeft, r.size, a)
            drawCircle(Color(0xFFFFF1D6), r.width * (0.11f + 0.03f * (n % 3)), Offset(r.left + r.width * (0.28f + 0.16f * (n % 4)), r.top + r.height * 0.27f), alpha = 0.92f * a)
            for (j in 0..2) { val h = Path(); val y = r.top + r.height * (0.52f + 0.13f * j); h.moveTo(r.left, r.bottom); h.lineTo(r.left, y)
                for (q in 0..8) h.lineTo(r.left + r.width * q / 8f, y + r.height * 0.07f * sin((q * 1.3f + n * 2.1f + j * 1.7f))); h.lineTo(r.right, r.bottom); h.close()
                drawPath(h, lerp(c, Color.Black, 0.42f + 0.2f * j), a) }
            if (shade > 0f) drawRect(SurfNight, r.topLeft, r.size, shade)
        }
        d.drawRoundRect(Color(0x33FFFFFF), r.topLeft, r.size, CornerRadius(round), alpha = a, style = Stroke(1.4f))
    }
    fun play(c: Offset, r: Float) { d.drawCircle(Color.White, r, c); val s = r * 0.42f; d.drawPath(Path().apply { moveTo(c.x - s * 0.7f, c.y - s); lineTo(c.x + s, c.y); lineTo(c.x - s * 0.7f, c.y + s); close() }, SurfInk) }
    fun head(s: String, down: Boolean = true) {
        text(s, 20f, 48f, 30f)
        if (down) { round(Offset(306f, 68f)); arrow(Offset(306f, 68f)); round(BELL); bell(BELL) }
    }
    val BELL = Offset(356f, 68f)
    fun round(c: Offset, a: Float = 1f) { d.drawCircle(Color(0x99101420), 21f, c, a); d.drawCircle(Color(0x40FFFFFF), 21f, c, a, Stroke(1.3f)) }
    fun arrow(c: Offset) { val s = Stroke(2.4f, cap = StrokeCap.Round); d.drawPath(Path().apply { moveTo(c.x, c.y - 8f); lineTo(c.x, c.y + 4f); moveTo(c.x - 5f, c.y - 1f); lineTo(c.x, c.y + 4f); lineTo(c.x + 5f, c.y - 1f); moveTo(c.x - 7f, c.y + 8.5f); lineTo(c.x + 7f, c.y + 8.5f) }, Color.White, style = s) }
    fun bell(c: Offset) { d.drawPath(Path().apply { moveTo(c.x - 8f, c.y + 5f); quadraticTo(c.x - 5f, c.y + 1f, c.x - 5.5f, c.y - 3f); cubicTo(c.x - 5f, c.y - 11f, c.x + 5f, c.y - 11f, c.x + 5.5f, c.y - 3f); quadraticTo(c.x + 5f, c.y + 1f, c.x + 8f, c.y + 5f); close() }, Color.White); d.drawCircle(Color.White, 2.4f, Offset(c.x, c.y + 8.5f)); d.drawCircle(Color(0xFFFF3B46), 4.5f, Offset(c.x + 8f, c.y - 8f)) }
    /** The bar at the bottom; [at] = where the white pill is (0..5). */
    fun bar(at: Float, y: Float = 0f) {
        val r = Rect(14f, 692f + y, 376f, 752f + y); box(r, Color(0xF21C1517), 30f, Color(0x40FFFFFF))
        val step = (r.width - 12f - 112f) / 5f; val pill = Rect(r.left + 6f + at * step, r.top + 6f, r.left + 118f + at * step, r.bottom - 6f); box(pill, Color.White, 24f)
        val names = listOf("Home", "Search", "Music", "Xpress", "Xconnect", "Me"); val on = Math.round(at)
        for (n in 0..5) { val near = (1f - kotlin.math.abs(n - at)).coerceIn(0f, 1f); val x = r.left + 6f + n * step + (if (n > at) 112f - step else 0f) * min(1f, kotlin.math.abs(n - at)) + step / 2f
            if (near < 0.5f) mark(n, Offset(x, r.center.y)) }
        text(names[on], pill.center.x, pill.center.y, 15f, SurfInk, mid = true)
    }
    private fun mark(n: Int, c: Offset) { val s = Stroke(2.6f, cap = StrokeCap.Round); val w = Color(0xE6FFFFFF)
        when (n) {
            0 -> d.drawPath(Path().apply { moveTo(c.x - 9f, c.y); lineTo(c.x, c.y - 8f); lineTo(c.x + 9f, c.y); moveTo(c.x - 6.5f, c.y - 1f); lineTo(c.x - 6.5f, c.y + 8f); lineTo(c.x + 6.5f, c.y + 8f); lineTo(c.x + 6.5f, c.y - 1f) }, w, style = s)
            1 -> { d.drawCircle(w, 6.5f, Offset(c.x - 1.5f, c.y - 1.5f), style = s); d.drawLine(w, Offset(c.x + 3.5f, c.y + 3.5f), Offset(c.x + 8f, c.y + 8f), 2.6f, StrokeCap.Round) }
            2 -> { d.drawArc(w, 180f, 180f, false, Offset(c.x - 8f, c.y - 8f), Size(16f, 17f), style = s); d.drawLine(w, Offset(c.x - 8f, c.y + 1f), Offset(c.x - 8f, c.y + 6f), 4.4f, StrokeCap.Round); d.drawLine(w, Offset(c.x + 8f, c.y + 1f), Offset(c.x + 8f, c.y + 6f), 4.4f, StrokeCap.Round) }
            3 -> { d.drawLine(w, Offset(c.x - 4f, c.y - 7f), Offset(c.x + 7f, c.y + 7f), 2.8f, StrokeCap.Round); d.drawLine(w, Offset(c.x + 7f, c.y - 7f), Offset(c.x - 4f, c.y + 7f), 2.8f, StrokeCap.Round); d.drawLine(w, Offset(c.x - 10f, c.y), Offset(c.x - 4f, c.y), 2.4f, StrokeCap.Round) }
            4 -> { d.drawRoundRect(w, Offset(c.x - 9f, c.y - 8f), Size(18f, 13f), CornerRadius(4f), style = s); d.drawLine(w, Offset(c.x - 4f, c.y + 5f), Offset(c.x - 5f, c.y + 9f), 2.6f, StrokeCap.Round) }
            else -> { d.drawCircle(w, 4f, Offset(c.x, c.y - 4.5f), style = s); d.drawArc(w, 200f, 140f, false, Offset(c.x - 8f, c.y + 2f), Size(16f, 14f), style = s) }
        } }
    /** The finger: [down] 0..1 = pressed; a ring runs out where it touched. */
    fun finger(c: Offset, down: Float, a: Float = 1f) {
        if (a <= 0f) return
        d.drawCircle(Color.Black, 27f, Offset(c.x + 1f, c.y + 3f), 0.20f * a)
        d.drawCircle(Color.White, 25f - 4.5f * down, c, (0.18f + 0.16f * down) * a); d.drawCircle(Color.White, 25f - 4.5f * down, c, 0.95f * a, Stroke(2.6f))
    }
    fun ring(c: Offset, v: Float) { if (v > 0f && v < 1f) d.drawCircle(Color.White, 24f + 42f * v, c, (1f - v) * 0.6f, Stroke(3f)) }
    /** The light at an edge, as in the app. */
    fun glow(r: Rect, round: Float, at: Offset, a: Float) { if (a <= 0f) return
        d.drawRoundRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.26f * a), Color.Transparent), at, 90f), r.topLeft, r.size, CornerRadius(round))
        d.drawRoundRect(Brush.radialGradient(listOf(Color.White.copy(alpha = a), Color.White.copy(alpha = 0.35f * a), Color.Transparent), at, 130f), r.topLeft, r.size, CornerRadius(round), style = Stroke(3.4f)) }
    fun pill(r: Rect, s: String, white: Boolean = true) { box(r, if (white) Color.White else Color(0x2EFFFFFF), r.height / 2); text(s, r.center.x, r.center.y, 15.5f, if (white) SurfInk else Color.White, mid = true) }
    fun dim(a: Float) = d.drawRect(SurfNight, size = Size(W, H), alpha = a.coerceIn(0f, 1f))
    inline fun under(a: Float, block: GuidePen.() -> Unit) { if (a > 0.01f) block() }
    fun turned(c: Offset, dx: Float, deg: Float, z: Float = 1f, block: GuidePen.() -> Unit) = d.withTransform({ translate(dx, 0f); rotate(deg, c); scale(z, z, c) }) { block() }
    fun picture(i: ImageBitmap, r: Rect, round: Float) = d.clipPath(Path().apply { addRoundRect(RoundRect(r, CornerRadius(round))) }) {
        // The pictures carry a margin for round launchers: only their middle is shown.
        val m = (i.width * 0.166f).toInt()
        drawImage(i, IntOffset(m, m), IntSize(i.width - 2 * m, i.height - 2 * m), IntOffset(r.left.toInt(), r.top.toInt()), IntSize(r.width.toInt(), r.height.toInt()))
    }

    // ── pages ──
    val CARD = Rect(45f, 150f, 345f, 575f)
    fun card(r: Rect, n: Int, shade: Float = 0f) { film(r, n, 34f, 0f); val z = r.width / 300f
        text(NAMES[n.mod(NAMES.size)], r.left + 20f * z, r.bottom - 128f * z, 28f * z); text("2026 · Drama", r.left + 20f * z, r.bottom - 90f * z, 13.5f * z, Color(0xD4FFFFFF), false)
        pill(Rect(r.left + 20f * z, r.bottom - 66f * z, r.right - 78f * z, r.bottom - 18f * z), "Play"); d.drawCircle(Color(0x40FFFFFF), 24f * z, Offset(r.right - 42f * z, r.bottom - 42f * z)); text("+", r.right - 42f * z, r.bottom - 42f * z, 24f * z, mid = true)
        if (shade > 0f) box(r, SurfNight.copy(alpha = shade), 34f) }
    /** Home with [front] in front; [off] 0..1 = it is swiped away to the left. */
    fun home(front: Int, off: Float = 0f, dx: Float = 0f, bar: Boolean = true) {
        room(lerp(colour(front), colour(front + 1), off)); head("Xstream")
        for (j in 3 downTo 1) { val q = (j - off).coerceIn(0f, 3f); val z = 1f - q * 0.065f; val r = CARD.let { val w = it.width * z; val h = it.height * z; Rect(it.center.x - w / 2, it.top + (it.height - h) / 2 - q * 25f, it.center.x + w / 2, it.top + (it.height + h) / 2 - q * 25f) }; card(r, front + j, 0.2f * q) }
        if (dx > -470f) turned(CARD.center, dx, dx / 17f) { card(CARD, front) }
        text("Continue watching", 20f, 606f, 19f); film(Rect(20f, 640f, 250f, 770f), front + 4, 26f); film(Rect(262f, 640f, 480f, 770f), front + 6, 26f)
        if (bar) bar(0f)
    }
    companion object { val NAMES = listOf("The Last Ferry", "Paper Sails", "Chaand", "Red Hour", "Above Spiti", "Coral Room", "City of Kites", "Slow Signal") }
}

private val film139 = listOf(
    GuideScene("Surf UI is your look now", "One bar for everything. Slide the white pill to any part of the app.", 6.2f) { t ->
        val at = 4f * move(t, 1.4f, 1.9f) - 4f * move(t, 4.1f, 1.1f)
        room(lerp(lerp(colour(0), colour(2), (at / 2f).coerceIn(0f, 1f)), colour(3), ((at - 2f) / 2f).coerceIn(0f, 1f)))
        val names = listOf("Xstream", "Search", "Music", "Xpress", "Xconnect"); val n = Math.round(at)
        head(names[n], n == 0)
        for (y in 0..2) for (x in 0..1) { val r = Rect(20f + x * 180f, 130f + y * 180f, 190f + x * 180f, 296f + y * 180f); val a = 1f - 2f * kotlin.math.abs(at - n); val s = 0.92f + 0.08f * a
            film(Rect(r.center.x - r.width / 2 * s, r.center.y - r.height / 2 * s, r.center.x + r.width / 2 * s, r.center.y + r.height / 2 * s), n * 3 + y * 2 + x, if (n == 4) 83f else 26f, 1f - a) }
        bar(at)
        val step = (362f - 124f) / 5f; val x = 14f + 6f + 56f + at * step; val down = go(t, 1.1f, 0.2f, 0f) - go(t, 5.3f, 0.2f, 0f)
        ring(Offset(76f, 738f), (t - 1.15f) / 0.6f); finger(Offset(x, mix(800f, 738f, go(t, 0.5f, 0.5f, 0f))), down, go(t, 0.4f, 0.3f, 0f) - go(t, 5.6f, 0.3f, 0f))
    },
    GuideScene("Swipe the big pictures", "The next film comes up, and the whole page takes its colour.", 5.6f) { t ->
        val turn = if (t < 3.05f) 0 else 1; val b = if (turn == 0) 1.0f else 3.3f
        val drag = move(t, b, 0.55f); val fly = move(t, b + 0.55f, 0.35f); val dx = -150f * drag - 340f * fly
        home(turn, (drag * 0.6f + fly * 0.4f).coerceIn(0f, 1f), dx)
        val a = go(t, b - 0.5f, 0.25f, 0f) - go(t, b + 0.62f, 0.25f, 0f); finger(Offset(250f - 160f * drag, 380f), go(t, b - 0.15f, 0.15f, 0f), a); ring(Offset(250f, 380f), (t - b + 0.1f) / 0.5f)
    },
    GuideScene("A film opens out of its picture", "Tap it. Pull the page down and it goes back where it came from.", 7.2f) { t ->
        home(2)
        val up = go(t, 1.2f, 0.55f); val pull = move(t, 4.1f, 0.8f) * 170f; val back = go(t, 5.05f, 0.5f, 0.1f)
        val v = (up - back).coerceIn(0f, 1.04f)
        under(v) {
            dim(v * 0.9f * (1f - pull / 420f)); val s = 1f - pull / 900f; val full = Rect(195f - 195f * s, pull * 0.6f, 195f + 195f * s, pull * 0.6f + 780f * s); val r = mix(CARD, full, v)
            val round = mix(34f, if (pull > 0f) 34f else 0f, v.coerceIn(0f, 1f))
            d.clipPath(Path().apply { addRoundRect(RoundRect(r, CornerRadius(round))) }) { drawRect(surfMix(colour(2), 0.3f), r.topLeft, r.size) }
            film(Rect(r.left, r.top, r.right, r.top + mix(CARD.height, 500f * s, v)), 2, round)
            val a = ((v - 0.5f) * 2f).coerceIn(0f, 1f) * (1f - pull / 260f)
            if (a > 0.05f) d.withTransform({ translate(r.left, r.top + (1f - v) * 80f); scale(r.width / 390f, r.width / 390f, Offset.Zero) }) {
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, surfMix(colour(2), 0.3f)), 300f, 500f), Offset(0f, 300f), Size(390f, 201f), a)
                text("Chaand", 20f, 370f, 42f, Color.White.copy(alpha = a)); text("8.0   2025 · Romance", 20f, 428f, 14f, Color.White.copy(alpha = 0.8f * a), false)
                drawRoundRect(Color.White, Offset(20f, 462f), Size(280f, 56f), CornerRadius(28f), alpha = a); text("Play", 160f, 490f, 17f, SurfInk.copy(alpha = a), mid = true); drawCircle(Color.White, 28f, Offset(342f, 490f), 0.2f * a)
                for (q in 0..3) { drawRoundRect(Color.White, Offset(20f + q * 89f, 540f), Size(80f, 70f), CornerRadius(24f), alpha = 0.12f * a); text(listOf("Together", "Trailer", "Download", "Share")[q], 60f + q * 89f, 592f, 12f, Color.White.copy(alpha = a), mid = true) }
                drawRoundRect(Color.White, Offset(20f, 634f), Size(350f, 44f), CornerRadius(22f), alpha = 0.12f * a); drawRoundRect(Color.White, Offset(23f, 637f), Size(172f, 38f), CornerRadius(19f), alpha = a); text("Episodes", 109f, 656f, 14f, SurfInk.copy(alpha = a), mid = true); text("More like this", 282f, 656f, 14f, Color.White.copy(alpha = a), mid = true)
            }
        }
        finger(Offset(195f, 330f), go(t, 1.0f, 0.15f, 0f), go(t, 0.5f, 0.25f, 0f) - go(t, 1.5f, 0.25f, 0f)); ring(Offset(195f, 330f), (t - 1.05f) / 0.6f)
        finger(Offset(195f, 210f + pull * 1.1f), go(t, 3.9f, 0.15f, 0f), go(t, 3.5f, 0.25f, 0f) - go(t, 5.0f, 0.2f, 0f))
    },
    GuideScene("Panels live under your finger", "Touch an edge: it lights up, follows you and springs back. Slide the small mark to close.", 8f) { t ->
        home(4)
        val open = go(t, 1.1f, 0.5f); val x = move(t, 2.7f, 0.5f) - move(t, 3.4f, 0.5f) * 0.4f; val out = go(t, 4.4f, 0.5f, 0.75f); val pull = x * 34f * (1f - out)
        val y = move(t, 3.2f, 0.9f) * 90f; val shut = move(t, 5.9f, 0.7f); val gone = go(t, 6.6f, 0.4f, 0f); val v = (open - 0.45f * shut - gone).coerceIn(0f, 1.05f)
        val b = Rect(335f, 47f, 377f, 89f)
        under(v) {
            val r = mix(b, Rect(40f - pull, 47f, 377f, 380f), v); box(r, Color(0xFA221A1D), mix(21f, 30f, v.coerceIn(0f, 1f)), Color(0x4DFFFFFF))
            val a = ((v - 0.45f) * 2f).coerceIn(0f, 1f); val z = r.width / 337f
            if (a > 0.05f) d.withTransform({ translate(r.left, r.top); scale(z, z, Offset.Zero) }) {
                text("Notifications", 20f, 18f, 18f, Color.White.copy(alpha = a))
                listOf("Red Hour" to "Season 2 is here", "Kabir" to "Wants to watch Chaand with you", "Slow Signal" to "New episode tonight").forEachIndexed { q, (p, l) -> film(Rect(20f, 62f + q * 76f, 64f, 122f + q * 76f), q + 3, 14f, a = a); text(p, 78f, 70f + q * 76f, 16f, Color.White.copy(alpha = a)); text(l, 78f, 93f + q * 76f, 13f, Color.White.copy(alpha = 0.65f * a), false) }
                drawArc(Color.White, 100f, 70f, false, Offset(9f, 333f / 1f - 49f), Size(40f, 40f), alpha = a, style = Stroke(5f, cap = StrokeCap.Round))
            }
            glow(r, 30f, Offset(r.left, 170f + y), go(t, 2.5f, 0.2f, 0f) - go(t, 4.4f, 0.4f, 0f))
        }
        finger(BELL, go(t, 0.95f, 0.12f, 0f), go(t, 0.5f, 0.2f, 0f) - go(t, 1.4f, 0.2f, 0f)); ring(BELL, (t - 1f) / 0.6f)
        finger(Offset(40f - pull * 1.3f, 170f + y), go(t, 2.5f, 0.12f, 0f), go(t, 2.1f, 0.2f, 0f) - go(t, 4.4f, 0.2f, 0f))
        finger(Offset(mix(62f, 210f, shut), mix(350f, 214f, shut)), go(t, 5.7f, 0.12f, 0f), go(t, 5.3f, 0.2f, 0f) - go(t, 6.6f, 0.2f, 0f))
    },
    GuideScene("Hold any picture", "It lifts out with its menu: play, keep it, watch together, or \"Not for me\".", 5.6f) { t ->
        room(colour(6)); head("Xstream"); text("Something for you", 20f, 120f, 20f)
        val src = Rect(140f, 392f, 250f, 550f)
        for (y in 0..2) for (x in 0..2) if (!(x == 1 && y == 1) || t < 1.35f) film(Rect(18f + x * 122f, 158f + y * 234f - 0f, 128f + x * 122f, 316f + y * 234f), x + y * 3, 24f)
        bar(0f)
        val v = go(t, 1.35f, 0.5f) - go(t, 4.6f, 0.45f, 0f)
        if (t >= 1.35f) { dim(0.66f * v); film(mix(src, Rect(105f, 130f, 285f, 394f), v), 4, 26f)
            val m = ((v - 0.3f) / 0.7f).coerceIn(0f, 1.05f); if (m > 0.05f) { val r = Rect(75f, 416f - (1f - m) * 50f, 315f, 416f - (1f - m) * 50f + 216f); box(r, Color(0xFF221920).copy(alpha = m.coerceAtMost(0.98f)), 28f, Color(0x33FFFFFF)); listOf("Play", "Add to my list", "Watch together", "Not for me").forEachIndexed { q, s -> text(s, 100f, r.top + 18f + q * 48f, 16f, Color.White.copy(alpha = m.coerceAtMost(1f))) } } }
        val c = Offset(195f, 470f); finger(c, go(t, 0.8f, 0.15f, 0f), go(t, 0.4f, 0.2f, 0f) - go(t, 2.0f, 0.3f, 0f)); ring(c, (t - 1.3f) / 0.6f)
    },
    GuideScene("Can't decide?", "In Search, Surprise me deals the pictures and opens one for tonight.", 6.4f) { t ->
        var n = 0; var at = 1.3f; var w = 0.10f; var born = 0f
        while (n < 13 && t > at) { born = at; at += w; w *= 1.17f; n++ }
        val big = go(t, 4.7f, 0.55f); val pick = (n * 5 + 3)
        room(colour(pick)); text("Search", 20f, 48f, 30f); box(Rect(18f, 100f, 372f, 154f), Color(0x26FFFFFF), 27f, Color(0x29FFFFFF)); text("Films, series, people", 42f, 118f, 15f, Color(0x99FFFFFF), false)
        val tile = Rect(18f, 172f, 372f, 350f); box(tile, surfMix(colour(pick), 0.8f), 32f, Color(0x33FFFFFF)); text("Can't\ndecide?", 38f, 190f, 25f); pill(Rect(38f, 288f, 176f, 330f), "Surprise me")
        val src = Rect(246f, 188f, 348f, 334f); val v = go(t, born, 0.22f, 0.4f)
        if (big < 0.02f) turned(src.center, 0f, (v - 1f) * 9f) { film(src.translate(Offset(0f, (v - 1f) * 46f)), pick, 20f) }
        text("What's the mood?", 20f, 374f, 20f); listOf(3, 6, 0, 4).forEachIndexed { q, c -> val r = Rect(18f + (q % 2) * 183f, 412f + (q / 2) * 100f, 189f + (q % 2) * 183f, 500f + (q / 2) * 100f); box(r, surfMix(colour(c), 0.85f), 26f, Color(0x2BFFFFFF)); text(listOf("Edge of my seat", "Make me laugh", "Rainy evening", "With the family")[q], r.left + 16f, r.bottom - 34f, 15f) }
        bar(1f)
        if (big >= 0.02f) { dim(0.9f * big); film(mix(src, Rect(0f, 0f, 390f, 780f), big), pick, mix(20f, 0f, big.coerceIn(0f, 1f))); if (big > 0.6f) { text(GuidePen.NAMES[pick.mod(8)], 20f, 560f, 38f); pill(Rect(20f, 640f, 300f, 696f), "Play") } }
        val c = Offset(107f, 309f); finger(c, go(t, 0.95f, 0.12f, 0f), go(t, 0.5f, 0.2f, 0f) - go(t, 1.6f, 0.25f, 0f)); ring(c, (t - 1.05f) / 0.6f)
    },
    GuideScene("Photos in Xconnect", "Send keeps a photo for 24 hours. One time shows only a small line and opens once.", 7f) { t ->
        room(Color(0xFFA03448)); box(Rect(14f, 48f, 376f, 104f), Color(0xE61D161B), 28f, Color(0x33FFFFFF)); d.drawCircle(Color(0xFFFF8A80), 19f, Offset(44f, 76f)); text("M", 44f, 76f, 17f, SurfInk, mid = true); text("Meera", 74f, 66f, 16f)
        val sent = go(t, 2.6f, 0.45f); val again = go(t, 5.2f, 0.45f)
        val up = 74f * again
        under(sent) { val r = Rect(152f, 330f - up, 372f, 610f - up); val z = 0.86f + 0.14f * sent; turned(Offset(r.right, r.bottom), 0f, 0f, z) { box(r, XcSurf.deep(Color(0xFFC4283A)), 24f); film(Rect(r.left + 9f, r.top + 9f, r.right - 9f, r.bottom - 36f), 1, 18f); box(Rect(r.left + 18f, r.bottom - 66f, r.left + 100f, r.bottom - 43f), Color(0x99000000), 12f); text("23 h left", r.left + 59f, r.bottom - 54.5f, 12f, mid = true); text("9:41 pm", r.right - 66f, r.bottom - 27f, 12f, Color(0xB3FFFFFF), false) } }
        under(again) { val r = Rect(196f, 548f, 372f, 610f); turned(Offset(r.right, r.bottom), 0f, 0f, 0.6f + 0.4f * again) { box(r, XcSurf.deep(Color(0xFFC4283A)), 24f); d.drawCircle(Color.White, 15f, Offset(r.left + 28f, r.center.y), style = Stroke(2f)); text("1", r.left + 28f, r.center.y, 14f, mid = true); text("Photo", r.left + 54f, r.top + 12f, 15f); text("One time", r.left + 54f, r.top + 33f, 12f, Color(0xB3FFFFFF), false) } }
        box(Rect(14f, 700f, 316f, 752f), Color(0xE61D161B), 26f, Color(0x33FFFFFF)); text("Message", 36f, 717f, 15f, Color(0x99FFFFFF), false); d.drawCircle(Color(0xFFB8434F), 26f, Offset(350f, 726f))
        val s1 = go(t, 0.7f, 0.45f) - go(t, 2.4f, 0.35f, 0f); val s2 = go(t, 3.6f, 0.45f) - go(t, 5.0f, 0.35f, 0f); val s = maxOf(s1, s2)
        under(s) { dim(0.55f * s); val top = mix(790f, 330f, s); box(Rect(0f, top, 390f, 840f), Color(0xFF221920), 34f); text("Send photo", 22f, top + 26f, 20f); film(Rect(95f, top + 66f, 295f, top + 300f), if (s1 > s2) 1 else 6, 22f)
            val y = top + 320f; box(Rect(22f, y, 190f, y + 66f), Color(0x24FFFFFF), 24f); text("One time", 106f, y + 24f, 16f, mid = true); text("Opens once", 106f, y + 46f, 12f, Color(0xB3FFFFFF), false, true); box(Rect(200f, y, 368f, y + 66f), Color.White, 24f); text("Send", 284f, y + 24f, 16f, SurfInk, mid = true); text("Stays 24 hours", 284f, y + 46f, 12f, Color(0xFF5A5055), false, true) }
        val a = Offset(284f, 683f); val b = Offset(106f, 683f)
        finger(a, go(t, 2.1f, 0.12f, 0f), go(t, 1.5f, 0.2f, 0f) - go(t, 2.5f, 0.2f, 0f)); ring(a, (t - 2.15f) / 0.5f); finger(b, go(t, 4.7f, 0.12f, 0f), go(t, 4.2f, 0.2f, 0f) - go(t, 5.1f, 0.2f, 0f)); ring(b, (t - 4.75f) / 0.5f)
    },
    GuideScene("New logos", "Your own pick stays. Change them in Settings, Layout, App Icon.", 4.6f) { t ->
        room(Color(0xFF7A1B2A)); text("New logos", 195f, 120f, 30f, mid = true)
        logos.take(4).forEachIndexed { q, i -> val v = go(t, 0.3f + q * 0.28f, 0.6f, 0.7f); if (i != null && v > 0.01f) { val c = Offset(108f + (q % 2) * 174f, 280f + (q / 2) * 210f); val h = 66f * v; picture(i, Rect(c.x - h, c.y - h, c.x + h, c.y + h), 32f * v); text(FamApp.entries[q].label, c.x, c.y + 92f, 16f, Color.White.copy(alpha = v.coerceIn(0f, 1f)), mid = true) } }
    },
)
