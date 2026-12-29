package com.example.streamnest

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

// Xpress' look (approved 29 Dec 2026): a nearly black page lit by the video in front, big round pictures, light glass on top,
// red only for play, progress and the chosen tab. Everything moves on springs and can be caught halfway.

internal val XpBg = Color(0xFF0B0809)
internal val XpCard = Color(0xFF241B1D)
internal val XpHole = Color(0xFF1B1416)
internal val XpInk = Color(0xFFF6F0F0)
internal val XpSub = Color(0xFFB5A7A9)
internal val XpRed = Color(0xFFE50914)
internal val XpPlay = Brush.verticalGradient(listOf(Color(0xFFFF4450), Color(0xFFD30812)))

/** A spring by feel: [response] = seconds to arrive, [damping] 1 = no bounce. */
internal fun <T> xpSpring(response: Float = 0.38f, damping: Float = 0.86f): SpringSpec<T> = spring(damping, (2f * PI.toFloat() / response).let { it * it })

/** Light glass: a soft fill, a bright top edge and a thin rim. No blur, so it stays smooth on every phone. */
internal fun Modifier.xpGlass(shape: Shape = CircleShape, base: Color = Color(0xB81A1214)): Modifier = this.clip(shape)
    .drawBehind { drawRect(base); drawRect(Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x12FFFFFF)))) }
    .border(1.dp, Brush.verticalGradient(listOf(Color(0x73FFFFFF), Color(0x1FFFFFFF), Color(0x24FFFFFF))), shape)

/** A tap that answers at the touch: the thing presses in a little and springs back. */
internal fun Modifier.press(scaleTo: Float = 0.97f, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val k by animateFloatAsState(if (down) scaleTo else 1f, spring(dampingRatio = 0.6f, stiffness = 700f), label = "press")
    graphicsLayer { scaleX = k; scaleY = k }.clickable(src, null, onClick = onClick)
}

@Composable
internal fun XpRoundIcon(icon: ImageVector, what: String, size: Dp = 24.dp, tint: Color = Color.White, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).press(0.85f, onClick), Alignment.Center) { Icon(icon, what, Modifier.size(size), tint = tint) }
}

@Composable
internal fun GlassIcon(icon: ImageVector, what: String, modifier: Modifier = Modifier, size: Dp = 44.dp, onClick: () -> Unit) {
    Box(modifier.size(size).press(0.88f, onClick).xpGlass(), Alignment.Center) { Icon(icon, what, Modifier.size(size * 0.5f)) }
}

@Composable
internal fun GlassPill(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier, height: Dp = 42.dp, onClick: () -> Unit) {
    Row(modifier.height(height).press(0.93f, onClick).xpGlass().padding(horizontal = 15.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp))
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

// ───────────── the colour of the video in front ─────────────

internal object XpTint {
    private val known = ConcurrentHashMap<String, Color>()
    /** The picture's own strong colour, dark enough for white words on it. */
    suspend fun of(ctx: android.content.Context, url: String): Color? {
        known[url]?.let { return it }
        return try {
            val r = coil.Coil.imageLoader(ctx).execute(coil.request.ImageRequest.Builder(ctx).data(url).size(64).allowHardware(false).build())
            val b = (r.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return null
            val hsv = FloatArray(3)
            val v = posterColors(b).vibrant
            android.graphics.Color.RGBToHSV((v.red * 255).toInt(), (v.green * 255).toInt(), (v.blue * 255).toInt(), hsv)
            Color.hsv(hsv[0], hsv[1].coerceIn(0f, 0.85f), hsv[2].coerceIn(0.28f, 0.52f)).also { if (known.size > 300) known.clear(); known[url] = it }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
    }
}

/** The page's light: falls from the top and fades out. */
@Composable
internal fun Ambient(url: String?, strength: Float = 0.62f, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var want by remember { mutableStateOf(Color(0xFF4A1420)) }
    LaunchedEffect(url) { if (!url.isNullOrEmpty()) XpTint.of(ctx, url)?.let { want = it } }
    val c by animateColorAsState(want, tween(700), label = "tint")
    val a by animateFloatAsState(strength, tween(400), label = "tintA")
    Box(modifier.fillMaxWidth().height(560.dp).drawBehind {
        drawRect(Brush.radialGradient(listOf(c.copy(alpha = a), c.copy(alpha = a * 0.45f), Color.Transparent), center = Offset(size.width / 2f, 0f), radius = size.height * 0.86f))
    })
}

// ───────────── panels that grow out of their button ─────────────

/** One open panel at a time. It starts as its button, grows into the panel and folds back into the same button. */
@Stable
internal class Morph(private val scope: CoroutineScope) {
    var key by mutableStateOf<String?>(null); private set
    var going by mutableStateOf(false); private set
    val p = Animatable(0f)
    internal val rects = HashMap<String, Rect>()
    private var job: Job? = null
    fun toggle(k: String) { if (going && key == k) close() else open(k) }
    fun open(k: String) {
        job?.cancel()
        job = scope.launch { if (key != k) p.snapTo(0f); key = k; going = true; p.animateTo(1f, xpSpring(0.36f, 0.82f)) }
    }
    fun close() {
        if (key == null || !going) return
        going = false; job?.cancel()
        job = scope.launch { p.animateTo(0f, xpSpring(0.30f, 1f)); key = null }
    }
    fun drop() { job?.cancel(); going = false; key = null }
}

/** The button panel [k] grows out of. It hides while its panel is open: the panel IS the button. */
internal fun Modifier.grows(m: Morph, k: String): Modifier = onGloballyPositioned { m.rects[k] = it.boundsInRoot() }.graphicsLayer { alpha = if (m.key == k) (1f - m.p.value * 6f).coerceIn(0f, 1f) else 1f }

@Composable
internal fun MorphHost(m: Morph, widthOf: (String) -> Dp, content: @Composable (String) -> Unit) {
    val k = m.key ?: return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val den = LocalDensity.current
        val fw = constraints.maxWidth.toFloat(); val fh = constraints.maxHeight.toFloat()
        val pad = with(den) { 12.dp.toPx() }
        val w = with(den) { widthOf(k).toPx() }.coerceAtMost(fw - pad * 2)
        var h by remember(k) { mutableFloatStateOf(0f) }
        // The panel's own height springs too, when its content changes (Speed inside More).
        val hNow by animateFloatAsState(h, if (m.p.value < 0.5f) tween(0) else xpSpring(0.34f, 0.86f), label = "panelH")
        if (m.going) Box(Modifier.fillMaxSize().pointerInput(k) { detectTapGestures { m.close() } })
        val from = m.rects[k] ?: Rect(fw / 2 - 1, fh / 2 - 1, fw / 2 + 1, fh / 2 + 1)
        val up = from.center.y > fh / 2
        val left = if (from.center.x < fw / 2) from.left.coerceIn(pad, (fw - w - pad).coerceAtLeast(pad)) else (from.right - w).coerceIn(pad, (fw - w - pad).coerceAtLeast(pad))
        val round = with(den) { 26.dp.toPx() }
        Box(
            Modifier.layout { measurable, _ ->
                val p = m.p.value
                val hh = (if (hNow > 0f) hNow else from.height).coerceAtMost(fh - pad * 2)
                val top = if (up) (from.bottom - hh).coerceAtLeast(pad) else from.top.coerceAtMost(fh - hh - pad).coerceAtLeast(pad)
                val cw = lerp(from.width, w, p).roundToInt().coerceAtLeast(1); val ch = lerp(from.height, hh, p).roundToInt().coerceAtLeast(1)
                val pl = measurable.measure(Constraints.fixed(cw, ch))
                layout(constraints0(fw), constraints0(fh)) { pl.place(lerp(from.left, left, p).roundToInt(), lerp(from.top, top, p).roundToInt()) }
            }.graphicsLayer {
                alpha = (m.p.value * 8f).coerceIn(0f, 1f)
                shape = RoundedCornerShape(lerp(from.height / 2f, round, m.p.value.coerceIn(0f, 1f))); clip = true
            }.xpGlass(RectangleShape, Color(0xFA1B1215)),
        ) {
            Box(Modifier.wrapContentSize(if (up) Alignment.BottomCenter else Alignment.TopCenter, unbounded = true)
                .width(with(den) { w.toDp() }).heightIn(max = with(den) { (fh - pad * 2).toDp() }).onSizeChanged { h = it.height.toFloat() }
                .graphicsLayer { alpha = ((m.p.value - 0.35f) / 0.5f).coerceIn(0f, 1f) }
                .pointerInput(Unit) { detectTapGestures { } }) { content(k) }
        }
    }
}
private fun constraints0(v: Float) = v.roundToInt().coerceAtLeast(0)

// ───────────── the floating bar ─────────────

/** Tabs on glass. The red marker springs to the tab, and follows the finger when you slide along the bar. */
@Composable
internal fun GlassNav(icons: List<Pair<ImageVector, String>>, on: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    val pick by rememberUpdatedState(onPick)
    val now by rememberUpdatedState(on)
    val x = remember { Animatable(on.coerceAtLeast(0).toFloat()) }
    LaunchedEffect(on) { if (on >= 0) x.animateTo(on.toFloat(), xpSpring(0.34f, 0.8f)) }
    val seen by animateFloatAsState(if (on >= 0) 1f else 0f, xpSpring(), label = "marker")
    Box(modifier.width(268.dp).height(60.dp).xpGlass(RoundedCornerShape(30.dp), Color(0xEB1A1214)).padding(7.dp).pointerInput(Unit) {
        val each = size.width / icons.size.toFloat()
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false)
            var moved = false
            while (true) {
                val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                if (!c.pressed) {
                    val i = (c.position.x / each).toInt().coerceIn(0, icons.size - 1)
                    if (moved || !c.isConsumed) { pick(i); if (i == now) scope.launch { x.animateTo(i.toFloat(), xpSpring(0.34f, 0.8f)) } }
                    break
                }
                if (!moved && abs(c.position.x - d.position.x) > viewConfiguration.touchSlop) moved = true
                if (moved) { c.consume(); val to = (c.position.x / each - 0.5f).coerceIn(-0.05f, icons.size - 0.95f); scope.launch { x.snapTo(to) } }
            }
        }
    }) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(1f / icons.size).graphicsLayer { translationX = x.value * size.width; alpha = seen; scaleX = 0.9f + 0.1f * seen; scaleY = scaleX }
            .clip(RoundedCornerShape(23.dp)).background(XpPlay).border(1.dp, Brush.verticalGradient(listOf(Color(0x80FFFFFF), Color(0x10FFFFFF))), RoundedCornerShape(23.dp)))
        Row(Modifier.fillMaxSize()) { icons.forEach { (i, name) -> Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) { Icon(i, name, Modifier.size(23.dp)) } } }
    }
}

// ───────────── the deck on Home ─────────────

/** Big cards on top of each other. The front one follows the finger and flies off with its own speed; the rest move up. */
@Composable
internal fun XpDeck(list: List<XpItem>, at: Int, onAt: (Int) -> Unit, onOpen: (XpItem) -> Unit, card: @Composable BoxScope.(XpItem) -> Unit) {
    if (list.isEmpty()) return
    val scope = rememberCoroutineScope()
    val dx = remember { Animatable(0f) }
    val n = list.size
    val front by rememberUpdatedState(at.mod(n))
    val setAt by rememberUpdatedState(onAt)
    val den = LocalDensity.current.density
    var leaving by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(300.dp).pointerInput(n) {
        val vt = VelocityTracker()
        detectHorizontalDragGestures(
            onDragStart = { vt.resetTracking(); scope.launch { if (leaving) { leaving = false; dx.snapTo(0f); setAt((front + 1) % n) } else dx.stop() } },
            onDragCancel = { scope.launch { dx.animateTo(0f, xpSpring(0.38f, 0.75f)) } },
            onDragEnd = {
                val v = vt.calculateVelocity().x
                val end = dx.value + v * 0.2f
                scope.launch {
                    if (n > 1 && abs(end) > 110 * den) {
                        leaving = true
                        dx.animateTo(sign(end) * size.width * 1.25f, xpSpring(0.42f, 1f), v)
                        if (leaving) { leaving = false; dx.snapTo(0f); setAt((front + 1) % n) }
                    } else dx.animateTo(0f, xpSpring(0.38f, 0.75f), v)
                }
            },
        ) { c, d -> c.consume(); vt.addPosition(c.uptimeMillis, c.position); val to = dx.value + d; scope.launch { dx.snapTo(to) } }
    }) {
        for (k in (minOf(n, 3) - 1) downTo 0) {
            val v = list[(front + k) % n]
            key(v.id) {
                Box(Modifier.fillMaxSize().padding(end = 30.dp).graphicsLayer {
                    if (k == 0) { translationX = dx.value; rotationZ = dx.value / den / 40f }
                    else {
                        val q = (k - (abs(dx.value) / (300 * den)).coerceIn(0f, 1f)).coerceAtLeast(0f)
                        transformOrigin = TransformOrigin(1f, 0.5f)
                        translationX = q * 14 * den; scaleX = 1f - q * 0.07f; scaleY = scaleX
                    }
                }.press(0.985f) { if (k == 0) onOpen(v) }.clip(RoundedCornerShape(28.dp)).background(XpHole).drawWithContent {
                    // Depth is a plain shade, not see-through layers: light on every phone.
                    drawContent()
                    if (k > 0) drawRect(Color.Black.copy(alpha = ((k - (abs(dx.value) / (300 * den)).coerceIn(0f, 1f)) * 0.2f).coerceIn(0f, 0.7f)))
                }) { card(v) }
            }
        }
    }
}

/** A round "thumb over the picture" shade, so white words read on any thumbnail. */
internal val XpShade = Brush.verticalGradient(0f to Color(0x99000000), 0.34f to Color.Transparent, 0.45f to Color(0x14000000), 1f to Color(0xE6000000))

@Composable
internal fun XpSectionTitle(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null) Text(action, Modifier.press(0.93f, onAction).padding(vertical = 6.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = XpSub)
    }
}
