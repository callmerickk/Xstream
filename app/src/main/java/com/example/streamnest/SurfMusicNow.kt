package com.example.streamnest

// Xstream Music's player in the Surf UI theme (approved 30 Dec 2026): the same places and buttons as always, on the song's
// own cover melted behind it; the sticks glow and turn with the posters; Up next · Lyrics · Related grow out of their pill.
// Only used when Surf UI is on. Every other theme keeps NowPlaying in MusicApp.kt.

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/** What Music's Surf screens share. [on] is also read by the music service (slow song change) and by the lyric timing. */
object SurfTune {
    @Volatile var on = false; private set
    fun set(ctx: android.content.Context, v: Boolean) { if (on != v || !read) { on = v; read = true; prefs(ctx).edit().putBoolean("surfTune", v).apply() } }
    /** The service can start from the widget, without any screen: it reads what was on last. */
    fun load(ctx: android.content.Context) { if (!read) { on = prefs(ctx).getBoolean("surfTune", false); read = true } }
    @Volatile private var read = false
    /** Whose music the widgets show. */
    fun profile(ctx: android.content.Context, id: String? = null): String? { if (id != null) prefs(ctx).edit().putString("surfWho", id).apply(); return id ?: prefs(ctx).getString("surfWho", null) }
    private fun prefs(ctx: android.content.Context) = ctx.getSharedPreferences("music", android.content.Context.MODE_PRIVATE)
    /** The Sound panel (equaliser, song fade, speed), opened from ⋮. */
    val sound = mutableStateOf(false)
    /** What the player shows. Every song opens as sound. */
    val view = mutableIntStateOf(SONG)
    const val SONG = 0
    /** The video in the player's own place, 16:9. */ const val PAGE = 1
    /** The whole screen, sideways. */ const val WIDE = 2
    /** The whole screen, upright, with the words over it. */ const val TALL = 3
}

private fun cut(v: Float, from: Float, len: Float) = ((v - from) / len).coerceIn(0f, 1f)

// ───────────── the cover, melted ─────────────

internal object SurfMeltArt {
    private val known = android.util.LruCache<String, ImageBitmap>(24)
    fun cached(url: String?): ImageBitmap? = url?.let { known.get(it) }
    /** The cover, 40 × 40 and blurred once: drawn large it is one soft wash of its colours, and costs nothing per frame. */
    suspend fun of(ctx: android.content.Context, url: String): ImageBitmap? = known.get(url) ?: withContext(Dispatchers.IO) {
        try {
            val r = coil.Coil.imageLoader(ctx).execute(coil.request.ImageRequest.Builder(ctx).data(url).size(120).allowHardware(false).build())
            val b = (r.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return@withContext null
            val bars = url.contains("/hqdefault") || url.contains("/sddefault")
            val side = (minOf(b.width, b.height) * if (bars) 0.72f else 1f).toInt().coerceAtLeast(1)
            val sq = android.graphics.Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side)
            val n = 40
            val s = android.graphics.Bitmap.createScaledBitmap(sq, n, n, true)
            var px = IntArray(n * n); s.getPixels(px, 0, n, 0, 0, n, n)
            repeat(3) { px = soften(soften(px, n, true), n, false) }
            // A little stronger in colour: blurring greys it.
            val hsv = FloatArray(3)
            for (i in px.indices) { android.graphics.Color.colorToHSV(px[i], hsv); hsv[1] = (hsv[1] * 1.28f).coerceAtMost(0.92f); hsv[2] = (hsv[2] * 1.05f + 0.03f).coerceAtMost(0.86f); px[i] = android.graphics.Color.HSVToColor(hsv) }
            android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap().also { known.put(url, it) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
    }
    private fun soften(a: IntArray, n: Int, across: Boolean): IntArray {
        val out = IntArray(a.size); val r = 4
        for (y in 0 until n) for (x in 0 until n) {
            var rr = 0; var g = 0; var b = 0
            for (k in -r..r) { val q = if (across) y * n + (x + k).coerceIn(0, n - 1) else (y + k).coerceIn(0, n - 1) * n + x; val c = a[q]; rr += c shr 16 and 255; g += c shr 8 and 255; b += c and 255 }
            val w = 2 * r + 1
            out[y * n + x] = (255 shl 24) or (rr / w shl 16) or (g / w shl 8) or b / w
        }
        return out
    }
}

private class Coat(val art: ImageBitmap, val a: Animatable<Float, AnimationVector1D>)

/** The song's cover, melted: it drifts slowly, and the next song's colours flow in over 1.5 s. */
@Composable
internal fun SurfMelt(url: String?, modifier: Modifier = Modifier, dim: Float = 1f) {
    val ctx = LocalContext.current
    val coats = remember { mutableStateListOf<Coat>().apply { SurfMeltArt.cached(url)?.let { add(Coat(it, Animatable(1f))) } } }
    LaunchedEffect(url) {
        val b = url?.let { SurfMeltArt.of(ctx, it) } ?: return@LaunchedEffect
        if (coats.lastOrNull()?.art === b) return@LaunchedEffect
        val c = Coat(b, Animatable(0f)); coats.add(c)
        c.a.animateTo(1f, tween(1500))
        while (coats.size > 1 && coats.first() !== c) coats.removeAt(0)
    }
    val inf = rememberInfiniteTransition(label = "melt")
    val turn by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(38_000, easing = LinearEasing)), label = "turn")
    // 0.9.81: the cover is drawn 1.55x the size and turned, so without a clip it spilled past the page as a wedge
    // (seen after closing the player, and below the tops of Music's pages and the profile).
    Canvas(modifier.fillMaxSize().clipToBounds().background(Color(0xFF0C0B0E))) {
        val a = turn * 2 * PI.toFloat()
        val big = maxOf(size.width, size.height) * 1.55f
        val dst = IntSize(big.toInt(), big.toInt())
        coats.forEach { c ->
            val al = c.a.value
            withTransform({ translate(size.width / 2 + sin(a) * size.width * 0.09f, size.height / 2 + cos(a) * size.height * 0.05f); rotate(12f * sin(a), Offset.Zero) }) {
                drawImage(c.art, dstOffset = IntOffset(-dst.width / 2, -dst.height / 2), dstSize = dst, alpha = al, filterQuality = FilterQuality.Low)
            }
            withTransform({ translate(size.width / 2 - sin(a * 2) * size.width * 0.14f, size.height / 2 - cos(a) * size.height * 0.1f); rotate(150f - 18f * cos(a), Offset.Zero) }) {
                drawImage(c.art, dstOffset = IntOffset(-dst.width / 2, -dst.height / 2), dstSize = dst, alpha = al * 0.42f, filterQuality = FilterQuality.Low)
            }
        }
        drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.30f * dim), 0.42f to Color.Black.copy(alpha = 0.34f * dim), 1f to Color.Black.copy(alpha = 0.70f * dim)))
    }
}

/** The cover's colour, made bright enough to glow on the dark. */
internal fun glowOf(c: Color): Color {
    val h = FloatArray(3)
    android.graphics.Color.RGBToHSV((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt(), h)
    return Color.hsv(h[0], h[1].coerceIn(0f, 0.72f), h[2].coerceAtLeast(0.94f))
}

// ───────────── the sticks ─────────────

/** 72 sticks round the poster. They beat with the music, a light runs round them, and they turn with the posters ([spin]). */
@Composable
private fun SurfSticks(playing: Boolean, glow: Color, spin: () -> Float, modifier: Modifier) {
    val beat by animateFloatAsState(if (playing) 1f else 0f, surfSpring(0.7f), label = "beat")
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        var last = 0L
        while (true) { val f = withFrameNanos { it }; if (last != 0L) t += ((f - last) / 1e9f).coerceAtMost(0.05f) * (0.15f + 0.85f * beat); last = f; if (!playing && beat < 0.002f) break }
    }
    Canvas(modifier) {
        val b = beat.coerceIn(0f, 1f); val c = Offset(size.width / 2, size.height / 2)
        val pulse = maxOf(0f, sin(t * 6.9f)).pow(6) * b
        val r0 = 135.dp.toPx()
        drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.30f + 0.14f * pulse), glow.copy(alpha = 0.10f), Color.Transparent), c, (186 + pulse * 8).dp.toPx()), (186 + pulse * 8).dp.toPx(), c)
        val n = 72; val lamp = t * 0.9f; val whole = 2 * PI.toFloat()
        for (i in 0 until n) {
            val base = i / n.toFloat() * whole
            val an = base + spin() * 0.34f - PI.toFloat() / 2
            val s = abs(sin(t * 2.3f + i * 0.52f) * sin(t * 1.1f - i * 0.19f) + 0.35f * sin(t * 5.1f + i * 1.7f))
            var off = (base - lamp) % whole; if (off < 0) off += whole
            val lit = maxOf(0f, 1f - minOf(off, whole - off) / 0.95f)
            val h = (7f + b * (s * 15f + pulse * 4f) * (1f + 0.4f * lit)).dp.toPx()
            val dx = cos(an); val dy = sin(an)
            val p0 = Offset(c.x + dx * r0, c.y + dy * r0); val p1 = Offset(c.x + dx * (r0 + h), c.y + dy * (r0 + h))
            val a = 0.55f + 0.45f * lit
            // Many thin veils, so the light falls off softly instead of ending in an edge.
            for (k in 0 until 6) drawLine(glow.copy(alpha = (0.035f + 0.012f * k) * a + 0.02f * lit), p0, p1, (15f - 2.1f * k).dp.toPx(), StrokeCap.Round)
            drawLine(androidx.compose.ui.graphics.lerp(glow, Color.White, 0.25f + 0.6f * lit).copy(alpha = 0.72f + 0.28f * lit), p0, p1, 2.6.dp.toPx(), StrokeCap.Round)
        }
    }
}

// ───────────── the posters ─────────────

/** A cover that is never a black square: its colour first, the small picture next, the sharp one fades in over it. */
@Composable
internal fun SurfCover(url: String?, title: String?, artist: String, tint: Color, modifier: Modifier = Modifier, px: Int = 800, wide: Boolean = false) {
    val ctx = LocalContext.current
    Box(modifier.background(Brush.linearGradient(listOf(androidx.compose.ui.graphics.lerp(tint, Color.White, 0.16f), androidx.compose.ui.graphics.lerp(tint, Color.Black, 0.35f))))) {
        if (!url.isNullOrBlank()) {
            val small = remember(url) { coil.request.ImageRequest.Builder(ctx).data(url).size(96).crossfade(260).build() }
            coil.compose.AsyncImage(small, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            HdImage(url, title, Modifier.fillMaxSize(), wide = wide, px = px, artist = artist)
        }
    }
}

/** A quiet colour of its own for every song, until its picture is there. */
internal fun shadeOf(name: String) = Color.hsv((name.hashCode() and 0xffff) % 360f, 0.46f, 0.44f)

/** The posters inside the ring: a fan of the songs before and after. A flick deals several, a tap plays. */
// 0.9.82 (B3): without an end on both sides, also at the first song (the queue goes round: [pos] is a place on an
// endless strip, song = place mod the queue's length). The pictures of 6 songs on each side are fetched before they show.
// Shuffle deals the posters once.
@Composable
private fun SurfFan(queue: List<LiveServer.Track>, index: Int, art: String?, tint: Color, pos: Animatable<Float, AnimationVector1D>, shuffled: Boolean, onPick: (Int) -> Unit, onPlace: (Rect) -> Unit, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val ctx = LocalContext.current
    var held by remember { mutableStateOf(false) }
    val n = queue.size.coerceAtLeast(1); val round = n > 1
    fun song(k: Int) = ((k % n) + n) % n
    LaunchedEffect(index, n) { if (!held) { val to = if (round) nearest(pos.value, index, n) else index.toFloat(); if (abs(pos.value - to) > 12f) pos.snapTo(to - 6f * sign(to - pos.value)); pos.animateTo(to, surfSpring(0.60f, 0.80f)) } }
    // Pictures ahead: the small cover of 6 songs on each side is in the memory before it can be seen.
    LaunchedEffect(index, queue) {
        val loader = coil.Coil.imageLoader(ctx)
        (1..6).flatMap { listOf(index + it, index - it) }.map { if (round) song(it) else it }.filter { it in queue.indices }.distinct().forEach { i ->
            queue[i].artworkURL?.takeIf { it.isNotBlank() }?.let { u -> loader.enqueue(coil.request.ImageRequest.Builder(ctx).data(u).size(96).build()) }
        }
    }
    val deal = remember { Animatable(1f) }
    var seenShuffle by remember { mutableStateOf(shuffled) }
    LaunchedEffect(shuffled) { if (shuffled != seenShuffle) { seenShuffle = shuffled; deal.snapTo(0f); deal.animateTo(1f, tween(760, easing = androidx.compose.animation.core.FastOutSlowInEasing)) } }
    val grab by animateFloatAsState(if (held) 1f else 0f, surfSpring(0.3f, 0.7f), label = "grab")
    val mid by remember { derivedStateOf { pos.value.roundToInt() } }
    LaunchedEffect(mid) { if (held || pos.isRunning && song(mid) != index) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    val pick by rememberUpdatedState(onPick)
    val lastNow by rememberUpdatedState(n - 1)
    val roundNow by rememberUpdatedState(round)
    Box(modifier.pointerInput(Unit) {
        val vt = VelocityTracker(); val card = 104.dp.toPx(); var raw = 0f
        fun keep(v: Float) = if (roundNow) v else v.coerceIn(0f, lastNow.toFloat())
        detectHorizontalDragGestures(
            onDragStart = { held = true; vt.resetTracking(); raw = pos.value; scope.launch { pos.stop() } },
            onDragCancel = { held = false; scope.launch { pos.animateTo(keep(pos.value.roundToInt().toFloat()), surfSpring(0.56f, 0.76f)) } },
            onDragEnd = {
                held = false
                val v = -vt.calculateVelocity().x / card
                val to = keep((pos.value + (v * 0.20f).coerceIn(-6f, 6f)).roundToInt().toFloat())
                scope.launch { pos.animateTo(to, surfSpring(0.58f, 0.76f), v.coerceIn(-24f, 24f)) }
            }) { c, dx ->
            c.consume(); vt.addPosition(c.uptimeMillis, c.position)
            raw -= dx / card
            val to = when { roundNow -> raw; raw < 0f -> raw * 0.35f; raw > lastNow -> lastNow + (raw - lastNow) * 0.35f; else -> raw }
            scope.launch { pos.snapTo(to) }
        }
    }.pointerInput(Unit) {
        detectTapGestures { o ->
            val m = pos.value.roundToInt(); val half = 103.dp.toPx(); val dx = o.x - size.width / 2f
            val k = when { dx < -half -> m - 1; dx > half -> m + 1; else -> m }.let { if (roundNow) it else it.coerceIn(0, lastNow) }
            scope.launch { pos.animateTo(k.toFloat(), surfSpring(0.56f, 0.8f)) }
            pick(((k % (lastNow + 1)) + lastNow + 1) % (lastNow + 1))
        }
    }, Alignment.Center) {
        val corner = RoundedCornerShape(20.dp)
        val ks = if (round) (mid - 6)..(mid + 6) else (mid - 6).coerceAtLeast(0)..(mid + 6).coerceAtMost(n - 1)
        for (k in ks) {
            val i = if (round) song(k) else k
            val q = queue.getOrNull(i) ?: continue
            key(k) {
                Box(Modifier.zIndex(100f - abs(k - mid) * 10f).size(206.dp).then(if (k == mid && i == index) Modifier.onGloballyPositioned { onPlace(it.boundsInRoot()) } else Modifier).graphicsLayer {
                    val d = k - pos.value; val a = abs(d); val g = sign(d)
                    val out = if (a < 1f) sin(a * PI.toFloat()) else 0f
                    // Shuffle: every poster lifts and turns a little, each its own way, and lands again.
                    val dl = sin(deal.value * PI.toFloat()); val w = ((k * 7919) % 5 - 2).toFloat()
                    translationX = g * (27f * a.pow(0.94f) + out * 96f * (1f + 0.12f * grab)).dp.toPx() + w * 9f * dl * density
                    translationY = -dl * (26f + (abs(k * 31) % 3) * 14f) * density
                    val s = (1f - 0.042f * a.coerceAtMost(6f)) * (1f + 0.035f * grab * (1f - a.coerceAtMost(1f)))
                    scaleX = s; scaleY = s
                    rotationY = -g * (out * 26f + a.coerceAtMost(4f) * 3f); cameraDistance = 16f * density
                    rotationZ = w * 5f * dl
                    alpha = (5.6f - a).coerceIn(0f, 1f)
                    shape = corner; clip = true
                    shadowElevation = if (a < 5f) 14.dp.toPx() * (1f - a / 6f) else 0f
                }) {
                    SurfCover(if (i == index) art ?: q.artworkURL else q.artworkURL, q.title, q.artist, if (i == index) tint else shadeOf(q.title), Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = (abs(k - pos.value) * 0.16f).coerceIn(0f, 0.6f) }.background(Color.Black))
                    Box(Modifier.fillMaxSize().border(1.dp, Brush.verticalGradient(listOf(Color(0x4DFFFFFF), Color(0x12FFFFFF))), corner))
                }
            }
        }
    }
}

/** The place on the endless strip, nearest to [from], that shows song [index] of [n]. */
internal fun nearest(from: Float, index: Int, n: Int): Float {
    if (n <= 1) return index.toFloat()
    val base = Math.floorDiv(from.roundToInt(), n) * n
    return listOf(base - n + index, base + index, base + n + index).minByOrNull { abs(it - from) }!!.toFloat()
}

/** "Naav (From \"UR Debut\")" → "Naav" and "From \"UR Debut\"". */
internal fun splitFrom(title: String): Pair<String, String?> {
    val m = Regex("^(.*?)\\s*[\\(\\[]\\s*((?:From|from)\\b[^\\)\\]]*)[\\)\\]]\\s*(.*)$").find(title) ?: return title to null
    val name = (m.groupValues[1] + " " + m.groupValues[3]).trim()
    return if (name.isEmpty()) title to null else name to m.groupValues[2].trim()
}

// ───────────── small pieces ─────────────

/** Play and pause are one drawing: the bars close into the arrow and open again. */
@Composable
internal fun SurfPlayMark(playing: Boolean, size: Dp, color: Color) {
    val p by animateFloatAsState(if (playing) 0f else 1f, surfSpring(0.34f, 0.72f), label = "mark")
    val path = remember { Path() }
    Canvas(Modifier.size(size)) {
        val u = this.size.width / 24f
        fun quad(a: FloatArray, b: FloatArray) { for (k in 0 until 4) { val x = lerp(a[k * 2], b[k * 2], p) * u; val y = lerp(a[k * 2 + 1], b[k * 2 + 1], p) * u; if (k == 0) path.moveTo(x, y) else path.lineTo(x, y) }; path.close() }
        path.reset()
        quad(floatArrayOf(6f, 5f, 10f, 5f, 10f, 19f, 6f, 19f), floatArrayOf(8f, 5f, 13.6f, 8.6f, 13.6f, 15.4f, 8f, 19f))
        quad(floatArrayOf(14f, 5f, 18f, 5f, 18f, 19f, 14f, 19f), floatArrayOf(13.4f, 8.5f, 19f, 12f, 19f, 12f, 13.4f, 15.5f))
        drawPath(path, color); drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(1.1f * u, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    }
}

@Composable
private fun SurfChip(icon: ImageVector, label: String?, what: String, onClick: () -> Unit) {
    Row(Modifier.height(if (label == null) 44.dp else 38.dp).then(if (label == null) Modifier.width(44.dp) else Modifier).press(0.92f, onClick).clip(CircleShape).background(Color(0x24FFFFFF)).padding(horizontal = if (label == null) 0.dp else 14.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, what, Modifier.size(if (label == null) 21.dp else 18.dp), tint = Color.White)
        if (label != null) Text(label, Modifier.padding(start = 7.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
    }
}

@Composable
private fun SurfKey(icon: ImageVector, what: String, size: Dp, tint: Color = Color.White, onClick: () -> Unit) {
    Box(Modifier.size(56.dp).press(0.82f, onClick), Alignment.Center) { Icon(icon, what, Modifier.size(size), tint = tint) }
}

// ───────────── the player ─────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SurfNowPlaying(nav: MusicNav, onClose: () -> Unit, onArtist: (String) -> Unit, sheetState: MutableState<Int?>) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    val queue by MusicPlayer.queue.collectAsStateWithLifecycle()
    val t = now.track
    val vid = t?.id?.takeIf { it.startsWith("yt:") }?.removePrefix("yt:")
    val isVideo = t?.format == "ytv"
    var view by SurfTune.view
    var sheet by sheetState
    var liked by remember(vid) { mutableStateOf(MusicLibraryStore.active().liked.any { it.id == vid }) }
    val cover by rememberMusicCover(t?.artworkURL)
    val glow by animateColorAsState(glowOf(cover.accent), tween(1200), label = "glow")
    val deep by animateColorAsState(cover.deep, tween(1200), label = "deep")
    LaunchedEffect(cover.deep) { ListenRoomUi.cover.value = cover.deep }
    val art = rememberNowArt(t)
    val item = t?.let { YtmItem(if (isVideo) YtmKind.VIDEO else YtmKind.SONG, vid ?: it.id, it.title, it.artist, it.artworkURL) }
    val wifi = remember { runCatching {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
    }.getOrDefault(false) }

    // Sound first, always: the picture is only loaded while it is on the screen.
    DisposableEffect(Unit) { onDispose { SurfTune.view.intValue = SurfTune.SONG; MusicPlayer.setVideo(false) } }
    LaunchedEffect(view, isVideo) { if (view == SurfTune.SONG || !isVideo) MusicPlayer.setVideo(false) }
    // The next song came while a video shows: its own video, or back to the poster when it has none.
    LaunchedEffect(vid, view != SurfTune.SONG) {
        if (view == SurfTune.SONG || isVideo || vid == null) return@LaunchedEffect
        repeat(16) { MusicPlayer.counterparts[vid]?.let { MusicPlayer.swapVersion(ctx, it, asVideo = true); return@LaunchedEffect }; delay(250) }
        if (view != SurfTune.SONG) { view = SurfTune.SONG; sheet = 1 }   // no video: the moving lyrics
    }
    // 0.9.82 (B5): a video for every song: asked for when YouTube Music didn't name one (MusicVideoFind).
    var looked by remember(vid) { mutableIntStateOf(0) }
    // The sound first: the video is looked for about 4 s after the song starts.
    LaunchedEffect(vid) { if (vid != null && !isVideo && MusicPlayer.counterparts[vid] == null && t != null) { delay(4_000); MusicVideoFind.find(vid, t.title, t.artist, now.durMs); looked++ } }
    fun showVideo(how: Int) {
        val other = vid?.let { MusicPlayer.counterparts[it] }
        when {
            isVideo -> view = how
            other != null -> { view = how; MusicPlayer.swapVersion(ctx, other, asVideo = true) }
            vid != null && !MusicVideoFind.asked(vid) -> { Snack.show("Looking for its video"); scope.launch { MusicVideoFind.find(vid, t?.title.orEmpty(), t?.artist.orEmpty(), now.durMs)?.let { o -> view = how; MusicPlayer.swapVersion(ctx, o, asVideo = true) } ?: run { sheet = 1 } } }
            else -> sheet = 1   // no video: the moving lyrics
        }
    }

    val pull = remember { Animatable(0f) }          // the whole player, pulled down by the finger
    val up = remember { Animatable(0f) }            // Up next · Lyrics · Related: 0 = the pill, 1 = the open sheet
    var pill by remember { mutableStateOf<Rect?>(null) }
    var poster by remember { mutableStateOf<Rect?>(null) }
    var page by remember { mutableStateOf<Rect?>(null) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var tab by remember { mutableIntStateOf(sheet ?: 0) }
    sheet?.let { if (tab != it) tab = it }
    var speed by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(sheet != null) { val v = speed; speed = 0f; up.animateTo(if (sheet != null) 1f else 0f, if (sheet != null) surfSpring(0.52f, 0.86f) else surfSpring(0.44f, 1f), v) }
    val fan = remember { Animatable(now.index.toFloat()) }
    val close by rememberUpdatedState(onClose)

    CompositionLocalProvider(LocalContentColor provides Color.White) {
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origin = it.boundsInRoot().topLeft }.graphicsLayer {
        val k = (pull.value / size.height).coerceIn(0f, 1f)
        translationY = pull.value; val s = 1f - 0.08f * k; scaleX = s; scaleY = s
        shape = RoundedCornerShape((36f * (k * 9f).coerceAtMost(1f)).dp); clip = k > 0f
    }) {
        val high = constraints.maxHeight.toFloat()
        SurfMelt(t?.artworkURL)
        // Tablet look (lying): the cover, its posters and the controls take the left half; the lyrics stay on the right.
        val halves = SurfWide.rail()
        if (halves && t != null) Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.5f).statusBarsPadding().navigationBarsPadding().padding(end = 24.dp, top = 16.dp, bottom = 16.dp)) { LyricsPro(vid, t, null) }
        Column((if (halves) Modifier.fillMaxHeight().fillMaxWidth(0.5f).padding(start = 16.dp) else Modifier.fillMaxSize())
            .pointerInput(high) {
                val vt = VelocityTracker(); var total = 0f
                detectVerticalDragGestures(onDragStart = { vt.resetTracking(); total = 0f }, onDragCancel = { scope.launch { pull.animateTo(0f, surfSpring(0.4f, 0.8f)) }; scope.launch { up.animateTo(if (sheet != null) 1f else 0f, surfSpring(0.4f)) } }, onDragEnd = {
                    val v = vt.calculateVelocity().y
                    if (total < 0f || up.value > 0.001f && sheet == null) {
                        // Pulled up: the pill grows with the finger.
                        speed = (-v / (high * 0.8f)).coerceIn(-8f, 8f)
                        if (up.value > 0.22f || v < -700.dp.toPx()) sheet = tab else scope.launch { up.animateTo(0f, surfSpring(0.4f, 0.9f)) }
                    } else if (total > 130.dp.toPx() || v > 800.dp.toPx()) close()
                    else scope.launch { pull.animateTo(0f, surfSpring(0.42f, 0.78f), v.coerceIn(-4000f, 4000f)) }
                }) { c, dy ->
                    vt.addPosition(c.uptimeMillis, c.position); total += dy
                    if (total < 0f) scope.launch { pull.snapTo(0f); up.snapTo((-total / (high * 0.62f)).coerceIn(0f, 1f)) }
                    else scope.launch { up.snapTo(0f); pull.snapTo(total) }
                }
            }
            .graphicsLayer { val q = up.value.coerceIn(0f, 1f); val s = 1f - 0.06f * q; scaleX = s; scaleY = s; alpha = 1f - 0.55f * q }
            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 22.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                XpRoundIcon(Icons.Default.KeyboardArrowDown, "Close", 30.dp) { onClose() }
                Spacer(Modifier.weight(1f))
                if (vid != null) SurfCapsule(view != SurfTune.SONG, isVideo || MusicPlayer.counterparts[vid] != null) { v -> if (v) showVideo(SurfTune.PAGE) else view = SurfTune.SONG }
                Spacer(Modifier.weight(1f))
                XpRoundIcon(Icons.Default.MoreVert, "More") { item?.let(nav.menu) }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), Alignment.Center) {
                val room = maxWidth
                val fit = minOf(1f, maxWidth / 340.dp, maxHeight / 322.dp)
                val seen by animateFloatAsState(if (view == SurfTune.SONG) 1f else 0f, surfSpring(0.4f), label = "seen")
                Box(Modifier.requiredSize(350.dp).graphicsLayer { scaleX = fit * (0.9f + 0.1f * seen); scaleY = scaleX; alpha = seen }, Alignment.Center) {
                    SurfSticks(now.playing && !now.buffering, glow, { fan.value }, Modifier.fillMaxSize())
                    if (queue.isNotEmpty()) SurfFan(queue, now.index.coerceIn(0, queue.lastIndex), art, cover.deep, fan, now.shuffle, onPick = { i ->
                        if (i != now.index) { MusicLog.add("Posters: tapped \"${queue.getOrNull(i)?.title}\""); MusicPlayer.jumpTo(i) }
                    }, onPlace = { poster = it }, Modifier.requiredWidth(room).height(270.dp))
                    else SurfCover(art, t?.title, t?.artist.orEmpty(), cover.deep, Modifier.size(206.dp).clip(RoundedCornerShape(20.dp)))
                }
                val playing by rememberUpdatedState(now.index)
                // Looked through the posters: one tap goes back to the song that plays.
                val away by remember { derivedStateOf { !fan.isRunning && abs(fan.value - nearest(fan.value, playing, queue.size)) > 0.6f } }
                androidx.compose.animation.AnimatedVisibility(away && view == SurfTune.SONG && queue.isNotEmpty(), Modifier.align(Alignment.BottomCenter), enter = fadeIn() + scaleIn(surfSpring(0.36f, 0.7f), 0.7f), exit = fadeOut() + scaleOut(surfSpring(0.3f), 0.8f)) {
                    Row(Modifier.press(0.92f) { scope.launch { fan.animateTo(nearest(fan.value, now.index, queue.size), surfSpring(0.62f, 0.78f)) } }.xpGlass().padding(horizontal = 15.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Album, null, Modifier.size(17.dp)); Text("Now playing", Modifier.padding(start = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
                // Where the video sits when the capsule says Video.
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).onGloballyPositioned { page = it.boundsInRoot() })
            }
            if (Feature.lyrics24 && t != null && !halves) MiniLyrics(t, vid, Modifier.padding(top = 10.dp)) { sheet = 1 }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    // 0.9.82: the real name first; "(From …)" small below (the moving text hid the start).
                    val (name, from) = remember(t?.title) { splitFrom(t?.title ?: "Nothing playing") }
                    Text(name, Modifier.basicMarquee(initialDelayMillis = 2_500), fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    if (from != null) Text(from, fontSize = 12.sp, lineHeight = 15.sp, color = Color(0xB3FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(now.error ?: t?.artist.orEmpty(), Modifier.clickable(remember { MutableInteractionSource() }, null) { t?.artist?.let(onArtist) }, fontSize = 15.sp, color = if (now.error != null) Color(0xFFFF8A80) else Color(0xD9FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (vid != null) Box(Modifier.padding(start = 12.dp).size(42.dp).press(0.84f) { showVideo(SurfTune.TALL) }.xpGlass(CircleShape, Color(0x40000000)).graphicsLayer { looked; alpha = 1f }, Alignment.Center) {
                    Icon(Icons.Rounded.Videocam, "Play the video", Modifier.size(22.dp))
                }
            }
            if (t != null) Row(Modifier.padding(top = 6.dp).clip(CircleShape).background(Color(0x33000000)).padding(horizontal = 9.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (wifi) Icons.Default.Wifi else Icons.Default.SignalCellularAlt, null, Modifier.size(12.dp), tint = Color(0xFFEEDDDD))
                Text(if (wifi || MusicQuality.hi) " 160 kbps" + (if (wifi) " · Wi-Fi" else " · auto") else " 128 kbps · auto", fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFEEDDDD))
            }
            // 0.9.82 (B3): the options as icons only, all of them on the screen.
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                run { SurfChip(if (liked) Icons.Default.ThumbUp else Icons.Default.ThumbUpOffAlt, null, if (liked) "Liked" else "Like") {
                    item?.let { i -> CoroutineScope(Dispatchers.Main).launch { liked = MusicLibraryStore.toggleLiked(ctx, i); if (Feature.musicOrbit) MusicSync.rate("yt:" + i.id.removePrefix("yt:"), if (liked) 1 else 0) } }
                } }
                run { SurfChip(Icons.Default.ThumbDownOffAlt, null, "Dislike") { MusicLog.add("tap: dislike → next song"); MusicPlayer.next(); Snack.show("You won't hear this one again for a while") } }
                if (Feature.listenTogether) run {
                    val room by ListenRoom.isMusicRoom.collectAsState()
                    SurfChip(Icons.Default.Groups, null, if (room) "Room" else "Listen together") { ListenRoomUi.fromMenu(ctx) }
                }
                run {
                    val dl by MusicDownloads.progress.collectAsState(); val saved by MusicDownloads.items.collectAsState()
                    val p = vid?.let { dl[it] }; val have = vid != null && saved.any { it.id.removePrefix("yt:") == vid }
                    SurfChip(if (have) Icons.Default.DownloadDone else if (p != null) Icons.Default.Downloading else Icons.Default.Download, null, when { p != null -> "${(p * 100).toInt()}%"; have -> "Downloaded"; else -> "Download" }) {
                        item?.let { i -> if (have) Snack.show("Saved on this phone · Downloads") else MusicDownloads.download(ctx, i) }
                    }
                }
                run { SurfChip(Icons.Default.Bedtime, null, "Sleep timer, 30 minutes") { MusicPlayer.sleepIn(30 * 60_000L); Snack.show("Music stops in 30 minutes") } }
                run { SurfChip(Icons.Default.Person, null, "Artist") { t?.artist?.let(onArtist) } }
            }
            var drag by remember { mutableStateOf<Float?>(null) }
            val dur = now.durMs.coerceAtLeast(1)
            MusicBits.Heartbeat(drag ?: (now.posMs.toFloat() / dur).coerceIn(0f, 1f), now.playing, Modifier.padding(top = 10.dp), onDrag = { drag = it }, onDone = { drag?.let { MusicPlayer.seekTo((it * dur).toLong()) }; drag = null })
            Row(Modifier.fillMaxWidth()) {
                Text(xpClock(drag?.let { (it * dur).toLong() } ?: now.posMs), fontSize = 12.sp, color = Color(0xCCFFFFFF)); Spacer(Modifier.weight(1f)); Text(xpClock(now.durMs), fontSize = 12.sp, color = Color(0xCCFFFFFF))
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                SurfKey(Icons.Default.Shuffle, "Shuffle", 24.dp, if (now.shuffle) Color.White else Color(0x99FFFFFF)) { MusicPlayer.shuffle() }
                SurfKey(Icons.Default.SkipPrevious, "Previous", 38.dp) { MusicPlayer.previous() }
                Box(Modifier.size(74.dp).press(0.88f) { MusicPlayer.toggle() }.clip(CircleShape).background(Color.White), Alignment.Center) {
                    if (now.buffering) androidx.compose.material3.CircularProgressIndicator(Modifier.size(30.dp), color = Color.Black, strokeWidth = 3.dp) else SurfPlayMark(now.playing, 40.dp, Color.Black)
                }
                SurfKey(Icons.Default.SkipNext, "Next", 38.dp) { MusicPlayer.next() }
                val one = now.repeat == androidx.media3.common.Player.REPEAT_MODE_ONE
                SurfKey(if (one) Icons.Default.RepeatOne else Icons.Default.Repeat, "Repeat", 24.dp, if (now.repeat == androidx.media3.common.Player.REPEAT_MODE_OFF) Color(0x99FFFFFF) else Color.White) { MusicPlayer.cycleRepeat() }
            }
            Box(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 10.dp), Alignment.Center) {
                Row(Modifier.onGloballyPositioned { pill = it.boundsInRoot() }.graphicsLayer { alpha = 1f - cut(up.value, 0f, 0.06f) }.xpGlass(CircleShape, Color(0x33000000)).padding(4.dp)) {
                    Tabs.forEachIndexed { i, l -> Box(Modifier.height(40.dp).press(0.92f) { sheet = i }.padding(horizontal = 18.dp), Alignment.Center) { Text(l, fontSize = 13.5.sp, fontWeight = FontWeight.Bold) } }
                }
            }
        }
        val open by remember { derivedStateOf { up.value > 0.001f } }
        if (open || sheet != null) SurfNowSheet(up, pill?.translate(-origin.x, -origin.y), deep, tab, t, vid, nav, now.playing, onTab = { tab = it; if (sheet != null) sheet = it }, onSettle = { stay, v ->
            speed = v
            if (stay) { if (sheet == null) sheet = tab else scope.launch { up.animateTo(1f, surfSpring(0.4f, 0.8f), v) } }
            else if (sheet != null) sheet = null else scope.launch { up.animateTo(0f, surfSpring(0.4f)) }
        })
        // The picture, over everything of the player.
        SurfVideoLayer(poster?.translate(-origin.x, -origin.y), page?.translate(-origin.x, -origin.y), isVideo, art, up)
    }
    }
}

private val Tabs = listOf("Up next", "Lyrics", "Related")

/** Song | Video: the white part slides over with a spring. */
@Composable
private fun SurfCapsule(video: Boolean, has: Boolean, onPick: (Boolean) -> Unit) {
    val at by animateFloatAsState(if (video) 1f else 0f, surfSpring(0.36f, 0.8f), label = "capsule")
    Box(Modifier.size(168.dp, 38.dp).clip(CircleShape).background(Color(0x40000000)).padding(3.dp)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(0.5f).graphicsLayer { translationX = at * size.width }.clip(CircleShape).background(Color.White))
        Row(Modifier.fillMaxSize()) {
            listOf("Song", "Video").forEachIndexed { i, n ->
                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).clickable(remember { MutableInteractionSource() }, null) { onPick(i == 1) }, Alignment.Center) {
                    Text(n, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if ((i == 1) == video) Color.Black else if (i == 1 && !has) Color(0x66FFFFFF) else Color.White)
                }
            }
        }
    }
}

// ───────────── Up next · Lyrics · Related ─────────────

private class Grown(val from: Rect, val to: Rect, val p: Float, val r0: Float, val r1: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = lerp(r0, r1, p)
        return Outline.Rounded(RoundRect(Rect(lerp(from.left, to.left, p) - to.left, lerp(from.top, to.top, p) - to.top, lerp(from.right, to.right, p) - to.left, lerp(from.bottom, to.bottom, p) - to.top), CornerRadius(r)))
    }
}

/** The pill, grown: laid out once at its full size and only uncovered, so nothing jumps while it follows the finger. */
@Composable
private fun BoxWithConstraintsScope.SurfNowSheet(p: Animatable<Float, AnimationVector1D>, pill: Rect?, deep: Color, tab: Int, t: LiveServer.Track?, vid: String?, nav: MusicNav, playing: Boolean, onTab: (Int) -> Unit, onSettle: (Boolean, Float) -> Unit) {
    val scope = rememberCoroutineScope()
    val d = LocalDensity.current
    val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
    val top = with(d) { WindowInsets.statusBars.getTop(this) + 46.dp.toPx() }
    val to = Rect(0f, top, w, h)
    val from = pill ?: Rect(w * 0.2f, h - 90f, w * 0.8f, h - 30f)
    val settle by rememberUpdatedState(onSettle)
    fun move(dy: Float) { val v = (p.value - dy / (h * 0.8f)).coerceIn(0f, 1f); scope.launch { p.snapTo(v) } }
    fun end(v: Float) { val s = (-v / (h * 0.8f)).coerceIn(-8f, 8f); settle(p.value + s * 0.14f > 0.72f, s) }
    val link = remember { object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || p.value >= 0.999f || available.y >= 0f) return Offset.Zero
            move(available.y); return Offset(0f, available.y)
        }
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
            move(available.y); return Offset(0f, available.y)
        }
        override suspend fun onPreFling(available: Velocity): Velocity { if (p.value >= 0.999f) return Velocity.Zero; end(available.y); return available }
    } }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { settle(false, 0f) } })
    Column(Modifier.offset { IntOffset(0, top.roundToInt()) }.fillMaxWidth().height(with(d) { (h - top).toDp() }).graphicsLayer {
        val q = p.value.coerceIn(0f, 1f)
        shape = Grown(from, to, q, from.height / 2f, 32.dp.toPx()); clip = true
        alpha = cut(q, 0f, 0.05f)
        translationY = (p.value - 1f).coerceAtLeast(0f) * -30.dp.toPx()
    }.drawBehind {
        drawRect(androidx.compose.ui.graphics.lerp(deep, Color(0xFF0B0A0D), 0.62f).copy(alpha = 0.97f))
        drawRect(Brush.verticalGradient(listOf(Color(0x24FFFFFF), Color.Transparent), endY = 260.dp.toPx()))
    }.nestedScroll(link).graphicsLayer { val q = cut(p.value, 0.18f, 0.5f); alpha = q; translationY = (1f - q) * 34.dp.toPx() }) {
        Column(Modifier.draggable(rememberDraggableState { move(it) }, Orientation.Vertical, onDragStopped = { end(it) })) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 9.dp).size(40.dp, 4.dp).clip(CircleShape).background(Color(0x66FFFFFF)))
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                SurfCover(t?.artworkURL, t?.title, t?.artist.orEmpty(), deep, Modifier.size(48.dp).clip(RoundedCornerShape(13.dp)), px = 226)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(t?.title.orEmpty(), fontSize = 15.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t?.artist.orEmpty(), fontSize = 12.5.sp, lineHeight = 17.sp, color = Color(0xB3FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.size(44.dp).press(0.86f) { MusicPlayer.toggle() }.clip(CircleShape).background(Color.White), Alignment.Center) { SurfPlayMark(playing, 24.dp, Color.Black) }
            }
            Box(Modifier.padding(horizontal = 18.dp)) { SurfTabs(Tabs, tab, onTab) }
        }
        Box(Modifier.weight(1f).padding(top = 8.dp)) {
            CompositionLocalProvider(LocalBarSpace provides 28.dp) {
                androidx.compose.animation.AnimatedContent(tab, transitionSpec = {
                    val way = if (targetState > initialState) 1 else -1
                    (androidx.compose.animation.slideInHorizontally(surfSpring(0.42f, 0.9f)) { way * it / 5 } + fadeIn(tween(220, 40))) togetherWith (androidx.compose.animation.slideOutHorizontally(surfSpring(0.42f)) { -way * it / 5 } + fadeOut(tween(140)))
                }, label = "sheetTabs") { k ->
                    when (k) { 0 -> MusicBits.Next(nav); 1 -> LyricsPro(vid, t) { settle(false, 0f) }; else -> MusicBits.Near(vid, nav) }
                }
            }
        }
    }
    BackHandler { settle(false, 0f) }
}
