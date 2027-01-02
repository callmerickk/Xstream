package com.example.streamnest

// Surf UI theme (owner approved, 29 Dec 2026): one bottom bar for the whole app. Music, Xpress and Xconnect open like any
// other tab: the main bar folds into a round X button and the section's own tabs open beside it. Panels grow out of the
// button that opened them and can be slid closed by the mark in their corner. Only used when Settings › Layout › Theme ›
// Surf UI is on; every other theme keeps its own bars and panels.

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

object Surf {
    /** 0.9.77: on phones Surf UI is the theme everybody starts with; whoever had another one is moved over once. */
    val EVERYONE = Feature.surf && Brand.IS_BETA && !BuildConfig.IS_TV
    /** Once per profile, before its first frame. After that the theme is the person's own choice. */
    fun startWith(vm: AppViewModel) {
        if (!EVERYONE || vm.texts.value["surf0977"] == "1") return
        vm.setText("liquid", "surf"); vm.setText("surf0977", "1"); vm.setText("guideDone", "1")
        ActLog.add("APP", "look: Surf UI set (once)")
    }

    /** Surf UI keeps the Liquid glass Home, Me and player glass ([Liquid.on] is true for it too) and replaces the bar and the panels. */
    fun on(texts: Map<String, String>?): Boolean = Feature.surf && !BuildConfig.IS_TV && texts?.get("liquid") == "surf"
    const val MUSIC = 5
    const val XPRESS = 6
    /** Where a tab sits in the bar, so pages move the same way as the bar. */
    fun place(tab: Int): Int = when (tab) { 0 -> 0; 1 -> 1; MUSIC -> 2; XPRESS -> 3; 4 -> 4; else -> 5 }
}

/** True inside a section shown under the Surf bar: it hands its tabs to the bar and draws no bar of its own. */
val LocalSurf = staticCompositionLocalOf { false }
/** Room a list leaves at its end for the Surf bar (0 in every other theme). */
val LocalBarSpace = staticCompositionLocalOf { 0.dp }

/** A spring by feel: [response] = seconds to arrive, [damping] 1 = no bounce. */
internal fun <T> surfSpring(response: Float = 0.42f, damping: Float = 1f): SpringSpec<T> = spring(damping, (2f * PI.toFloat() / response).let { it * it })

private fun part(v: Float, from: Float, len: Float) = ((v - from) / len).coerceIn(0f, 1f)

// ───────────── what a section tells the bar ─────────────

/** What the open section shows now: its tab [on], and [hidden] while a page of its own covers the bar. */
class SurfSection(val on: Int, val hidden: Boolean, val pick: (Int) -> Unit, val openNow: (() -> Unit)?)

object SurfChrome { val sections = mutableStateMapOf<String, SurfSection>() }

@Composable
fun SurfPublish(key: String, on: Int, hidden: Boolean, openNow: (() -> Unit)? = null, pick: (Int) -> Unit) {
    val p by rememberUpdatedState(pick)
    val o by rememberUpdatedState(openNow)
    // The same section can be open twice (its own app and the tab in Xstream): the one on the screen speaks to the bar.
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val mine = remember { arrayOfNulls<SurfSection>(1) }
    LaunchedEffect(on, hidden, life) {
        life.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { mine[0] = SurfSection(on, hidden, { p(it) }, { o?.invoke() }).also { SurfChrome.sections[key] = it } }
    }
    DisposableEffect(Unit) { onDispose { if (SurfChrome.sections[key] === mine[0]) SurfChrome.sections.remove(key) } }
}

// ───────────── icons: white line art, bold ─────────────

/** [line] is drawn as strokes, [full] is the filled look on the white pill, [hole] is cut out of it. 24 × 24. */
internal class SurfIcon(private val line: String, private val full: String = "", private val hole: String = "", private val extra: String = "", private val fullLine: Boolean = false) {
    private fun p(s: String): Path? = if (s.isEmpty()) null else PathParser().parsePathString(s).toPath()
    private val a by lazy { p(line) }
    private val b by lazy { p(full) }
    private val c by lazy { p(hole) }
    private val d by lazy { p(extra) }
    fun draw(s: DrawScope, at: Offset, size: Float, color: Color, on: Boolean, paper: Color) = with(s) {
        withTransform({ translate(at.x - size / 2f, at.y - size / 2f); scale(size / 24f, size / 24f, Offset.Zero) }) {
            fun st(w: Float) = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
            if (!on || b == null) { a?.let { drawPath(it, color, style = st(if (on) 3f else BOLD)) }; return@withTransform }
            b?.let { drawPath(it, color); drawPath(it, color, style = st(1.8f)) }
            if (fullLine) a?.let { drawPath(it, color, style = st(2.7f)) }
            d?.let { drawPath(it, color, style = st(2.5f)) }
            c?.let { drawPath(it, paper, style = st(2.2f)) }
        }
    }
    private companion object { const val BOLD = 2.5f }
}

internal object SurfIcons {
    private fun circle(x: Float, y: Float, r: Float) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"
    private const val BUBBLE = "M6 4h12a3 3 0 0 1 3 3v7a3 3 0 0 1 -3 3h-6l-5 4v-4H6a3 3 0 0 1 -3 -3V7a3 3 0 0 1 3 -3z"
    private const val HOUSE = "M4 11l8 -7l8 7v8.5a0.5 0.5 0 0 1 -0.5 0.5H15v-6H9v6H4.5a0.5 0.5 0 0 1 -0.5 -0.5z"
    private const val PHONE = "M6 4h3l1.5 4.5l-2 1.5a11 11 0 0 0 5.5 5.5l1.5 -2L20 15v3a2 2 0 0 1 -2 2A14 14 0 0 1 4 6a2 2 0 0 1 2 -2z"
    private const val CUPS = "M5.6 11.9a1.3 1.3 0 0 1 1.3 1.3v3.2a1.3 1.3 0 0 1 -2.6 0v-3.2a1.3 1.3 0 0 1 1.3 -1.3z M18.4 11.9a1.3 1.3 0 0 1 1.3 1.3v3.2a1.3 1.3 0 0 1 -2.6 0v-3.2a1.3 1.3 0 0 1 1.3 -1.3z"
    /** Xstream Music's logo (headphones, sound waves, the X) as line art. */
    private const val PHONES = "M5.5 11.5a6.5 6.5 0 0 1 13 0 M10 10.7l4 5 M14 10.7l-4 5 M1.5 12.4a5 5 0 0 0 0 4.4 M22.5 12.4a5 5 0 0 1 0 4.4"
    private fun box(x: Float, y: Float, w: Float, h: Float, r: Float) =
        "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}h${-(w - 2 * r)}a$r $r 0 0 1 ${-r} ${-r}v${-(h - 2 * r)}a$r $r 0 0 1 $r ${-r}z"
    val home = SurfIcon(HOUSE, HOUSE)
    val search = SurfIcon(circle(11f, 11f, 6.5f) + " M16 16l4.5 4.5", circle(11f, 11f, 6.5f), extra = "M16 16l4.5 4.5")
    val music = SurfIcon("$PHONES $CUPS", CUPS, fullLine = true)
    val xpress = SurfIcon("M10 5l10 14 M20 5L10 19 M3 8.5h4.5 M2 12h7 M3 15.5h4.5")
    val xconnect = SurfIcon("$BUBBLE M9.7 8.2l4.6 4.6 M14.3 8.2l-4.6 4.6", BUBBLE, "M9.7 8.2l4.6 4.6 M14.3 8.2l-4.6 4.6")
    val explore = SurfIcon(circle(12f, 12f, 8.5f) + " M15.5 8.5l-2 5l-5 2l2 -5z", circle(12f, 12f, 8.8f), "M15 9l-1.6 4.2l-4.4 1.8l1.8 -4.4z")
    val library = SurfIcon(box(7f, 4f, 13f, 13f, 2.5f) + " M4 8v9.5A2.5 2.5 0 0 0 6.5 20H16 M12.2 13V7.8l3.6 -0.6 " + circle(11f, 13f, 1.2f), box(7f, 4f, 13f, 13f, 2.5f),
        "M12.6 13V7.8l3.4 -0.6 " + circle(11.4f, 13f, 1.1f), "M4 8v9.5A2.5 2.5 0 0 0 6.5 20H16")
    val chats = SurfIcon("M4 5h16v11.5H9.5L5 20v-3.5H4z", "M4 5h16v11.5H9.5L5 20v-3.5H4z", "M8 9.3h8 M8 12.3h5")
    val calls = SurfIcon(PHONE, PHONE)
    val rooms = SurfIcon(circle(9f, 8.5f, 3f) + " M3.5 19c0.5 -3.5 2.5 -5 5.5 -5s5 1.5 5.5 5 M15.5 5.7a3 3 0 0 1 0 5.6 M17.5 14.5c1.7 0.6 2.7 2 3 4.5",
        circle(9f, 8.5f, 3f) + " M3.5 19c0.5 -3.5 2.5 -5 5.5 -5s5 1.5 5.5 5z", extra = "M15.5 5.7a3 3 0 0 1 0 5.6 M17.5 14.5c1.7 0.6 2.7 2 3 4.5")
    val you = SurfIcon(circle(12f, 8.5f, 3.5f) + " M5 19.5c0.7 -4 3 -5.5 7 -5.5s6.3 1.5 7 5.5", circle(12f, 8.5f, 3.5f) + " M5 19.5c0.7 -4 3 -5.5 7 -5.5s6.3 1.5 7 5.5z")
    val shorts = SurfIcon(box(6.5f, 3.5f, 11f, 17f, 3f) + " M10.7 9.6v4.8l3.8 -2.4z", box(6.5f, 3.5f, 11f, 17f, 3f), "M10.7 9.6v4.8l3.8 -2.4z")
    val subs = SurfIcon(box(3.5f, 9f, 17f, 11f, 2.5f) + " M6 6h12 M8.5 3.2h7 M10.7 12.4v4.2l3.6 -2.1z", box(3.5f, 9f, 17f, 11f, 2.5f), "M10.7 12.4v4.2l3.6 -2.1z", "M6 6h12 M8.5 3.2h7")
}

/** [icon] null = your own profile picture (a GIF or video keeps playing). */
internal class SurfTab(val name: String, val icon: SurfIcon?)
internal class MainTab(val tab: Int, val look: SurfTab, val section: String? = null)

internal val SurfSections: Map<String, List<SurfTab>> = mapOf(
    "music" to listOf(SurfTab("Home", SurfIcons.home), SurfTab("Explore", SurfIcons.explore), SurfTab("Library", SurfIcons.library), SurfTab("You", SurfIcons.you)),
    "xpress" to listOf(SurfTab("Home", SurfIcons.home), SurfTab("Shorts", SurfIcons.shorts), SurfTab("Subs", SurfIcons.subs), SurfTab("You", SurfIcons.you)),
    "xconnect" to listOf(SurfTab("Chats", SurfIcons.chats), SurfTab("Calls", SurfIcons.calls), SurfTab("Rooms", SurfIcons.rooms), SurfTab("You", SurfIcons.you)),
)

// ───────────── the bar ─────────────

/** Where every tab and the white pill are, for a pill at [f] (0..n-1, between tabs while it moves). Pixels. */
private class BarShape(val x: FloatArray, val w: FloatArray, val left: Float, val pill: Float)

private fun shapeOf(f0: Float, width: Float, pills: FloatArray, pad: Float): BarShape {
    val n = pills.size
    val f = f0.coerceIn(0f, (n - 1).toFloat())
    val i = f.toInt().coerceAtMost(n - 1); val j = (i + 1).coerceAtMost(n - 1); val t = f - i
    val pill = lerp(pills[i], pills[j], t)
    val base = if (n > 1) (width - 2 * pad - pill) / (n - 1) else pill
    val w = FloatArray(n) { k -> lerp(base, pill, (1f - abs(k - f)).coerceIn(0f, 1f)) }
    val x = FloatArray(n); var at = pad
    for (k in 0 until n) { x[k] = at; at += w[k] }
    return BarShape(x, w, pad + f * base + (f0 - f) * base * 0.35f, pill)
}

private val Ink = Color(0xFF141012)
private val Grey = Color(0xFFE2DEE0)

@Composable
fun SurfBar(vm: AppViewModel, tab: Int, hide: State<Float>, onTab: (Int) -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val ctx = LocalContext.current
    val den = LocalDensity.current
    val d = den.density
    val main = remember {
        buildList {
            add(MainTab(0, SurfTab("Home", SurfIcons.home))); add(MainTab(1, SurfTab("Search", SurfIcons.search)))
            if (Feature.music) add(MainTab(Surf.MUSIC, SurfTab("Music", SurfIcons.music), "music"))
            if (Feature.xpress) add(MainTab(Surf.XPRESS, SurfTab("Xpress", SurfIcons.xpress), "xpress"))
            if (Feature.connect32) add(MainTab(4, SurfTab("Xconnect", SurfIcons.xconnect), "xconnect"))
            add(MainTab(3, SurfTab("Me", null)))
        }
    }
    val at = main.indexOfFirst { it.tab == tab }.coerceAtLeast(0)
    val section = main[at].section
    var merged by remember(section) { mutableStateOf(false) }   // the X was tapped: the main bar is back, the page stays
    var shown by remember { mutableStateOf(section ?: "music") }   // which section's tabs the second capsule holds
    if (section != null && shown != section) shown = section
    val info = section?.let { SurfChrome.sections[it] }

    val split = remember { Animatable(0f) }
    LaunchedEffect(section, merged) { split.animateTo(if (section != null && !merged) 1f else 0f, surfSpring(0.46f)) }
    val f = remember { Animatable(at.toFloat()) }
    LaunchedEffect(at) { f.animateTo(at.toFloat(), surfSpring(0.40f, 0.86f)) }
    val g = remember { Animatable(0f) }
    LaunchedEffect(section, info?.on) {
        val to = (info?.on ?: 0).toFloat()
        if (section == null) return@LaunchedEffect
        if (split.value < 0.2f) g.snapTo(to) else g.animateTo(to, surfSpring(0.38f, 0.86f))
    }

    // Music: the turning cover at the end of the tabs; tapped, it rolls across and becomes the small player.
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    val hasSong = shown == "music" && now.track != null
    var songSide by remember { mutableStateOf(false) }
    val song = remember { Animatable(0f) }
    var lastId by remember { mutableStateOf(now.track?.id) }
    LaunchedEffect(now.track?.id) { val id = now.track?.id; if (id != null && id != lastId) songSide = true; if (id == null) songSide = false; lastId = id }
    LaunchedEffect(songSide, hasSong) { song.animateTo(if (songSide && hasSong) 1f else 0f, surfSpring(0.46f, 0.92f)) }

    // Away: a page of the section covers the bar, or the keyboard is open.
    val ime = WindowInsets.ime.getBottom(den) > 0
    val away by animateFloatAsState(if (ime || info?.hidden == true) 1f else 0f, surfSpring(0.40f), label = "surfAway")

    val measurer = rememberTextMeasurer()
    val style = remember { TextStyle(fontFamily = InterFont, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.1).sp) }
    fun words(l: List<SurfTab>) = l.map { measurer.measure(it.name, style, maxLines = 1) }
    val mainW = remember(measurer, den) { words(main.map { it.look }) }
    val tabs = SurfSections.getValue(shown)
    val secW = remember(shown, measurer, den) { words(tabs) }
    // One pill width for all tabs of a bar: the icons keep their places and their gaps while it slides.
    val mainPills = remember(mainW) { val w = maxOf(118f * d, (mainW.maxOf { it.size.width }) + 54f * d); FloatArray(mainW.size) { w } }
    val secPills = remember(secW) { val w = maxOf(106f * d, (secW.maxOf { it.size.width }) + 52f * d); FloatArray(secW.size) { w } }
    val glass = LocalLiquidBackdrop.current
    val light = remember { !Liquid.real(ctx) }
    val profile by vm.current.collectAsStateWithLifecycle()

    fun choose(i: Int) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (i == at && section != null) merged = false
        scope.launch { f.animateTo(i.toFloat(), surfSpring(0.40f, 0.86f)) }
        onTab(main[i].tab)
    }
    fun chooseSub(i: Int) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch { g.animateTo(i.toFloat(), surfSpring(0.38f, 0.86f)) }
        info?.pick?.invoke(i)
    }

    // Scrolling down folds the bar into a small circle round the icon you are on, and the circle drops away. Scrolling up
    // unrolls it again. [hide] only says which way; the fold has its own spring, so it is always seen through to the end.
    val fold = remember { Animatable(if (hide.value > 0.5f) 1f else 0f) }
    LaunchedEffect(Unit) {
        var last = hide.value; var goal = if (last > 0.5f) 1f else 0f
        snapshotFlow { hide.value }.collect { h ->
            val to = when { h >= 0.99f -> 1f; h <= 0.01f -> 0f; h > last + 0.0005f -> 1f; h < last - 0.0005f -> 0f; else -> goal }
            last = h
            if (to != goal) { goal = to; launch { fold.animateTo(to, if (to == 1f) surfSpring(0.62f) else surfSpring(0.52f, 0.86f)) } }
        }
    }
    fun z() = part(fold.value, 0f, 0.62f)          // 1 = a circle
    fun fall() = part(fold.value, 0.52f, 0.48f)    // 1 = gone
    var circle by remember { mutableFloatStateOf(0.5f) }   // where the circle is, across the bar
    BoxWithConstraints(
        modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 14.dp).height(60.dp).graphicsLayer {
            val v = away; val q = fall()
            translationY = v * 140.dp.toPx() + q * q * 110.dp.toPx(); alpha = (1f - part(v, 0.45f, 0.5f)) * (1f - part(q, 0.55f, 0.45f))
            val s = (1f - 0.05f * v.coerceIn(0f, 1f)) * (1f - 0.45f * q); scaleX = s; scaleY = s
            transformOrigin = TransformOrigin(circle, 0.5f)
        },
    ) {
        Box(Modifier.fillMaxSize().onGloballyPositioned { android.util.Log.i("SURFT", "barY ${it.positionInRoot().y + it.size.height / 2}") })
        val full = constraints.maxWidth.toFloat()
        val edge = maxOf(14f * d, (full - 480f * d) / 2f)   // wide phones and tablets: the bar stays in the middle
        val barW = full - 2 * edge
        val gap = 8f * d; val round = 60f * d; val pad = 6f * d
        val secWide = barW - round - gap
        fun mainWide() = lerp(barW, round, split.value.coerceIn(0f, 1f))
        fun secLeft() = edge + mainWide() + gap
        fun disc() = if (hasSong) 50f * d else 0f          // the turning cover sits before the section's tabs
        fun mainShape() = shapeOf(f.value, barW, mainPills, pad)
        fun secShape() = shapeOf(g.value, secWide - disc(), secPills, pad)
        fun Modifier.capsule(left: () -> Float, wide: () -> Float) = layout { m, _ ->
            val w = wide().roundToInt().coerceAtLeast(0)
            val pl = m.measure(Constraints.fixed(w, round.roundToInt()))
            layout(full.roundToInt(), round.roundToInt()) { if (w > 24 * d) pl.place(left().roundToInt(), 0) }
        }
        val skin = Modifier.clip(RoundedCornerShape(30.dp)).then(
            // Phones without real glass get the same dark bar, plain: nothing to blur, nothing that stutters.
            if (light) Modifier.background(Color(0xF2171214)).border(1.dp, Brush.verticalGradient(listOf(Color(0x4DFFFFFF), Color(0x1AFFFFFF))), RoundedCornerShape(30.dp))
            else Modifier.liquidGlass(glass, 30.dp, tint = Color(0xB8140F11), level = 0.5f, blur = 22.dp, chroma = 0.02f))
        /** The middle of the icon the bar folds round. */
        fun heart(): Float = if (split.value < 0.5f) { val s = mainShape(); edge + s.left + s.pill / 2 }
            else if (hasSong && song.value > 0.5f) secLeft() + 30f * d
            else { val s = secShape(); edge + round + gap + disc() + s.left + s.pill / 2 }
        LaunchedEffect(full, hasSong, shown, at) { snapshotFlow { heart() }.collect { circle = (it / full).coerceIn(0f, 1f) } }
        val a1 = { lerp(edge, heart() - round / 2, z()) }; val w1 = { lerp(mainWide(), round, z()) }
        val a2 = { lerp(secLeft(), heart() - round / 2, z()) }; val w2 = { lerp((edge + barW - secLeft()).coerceAtLeast(0f), if (split.value > 0.5f) round else 0f, z()) }
        Box(Modifier.capsule(a1, w1).graphicsLayer { alpha = if (split.value > 0.5f) 1f - part(z(), 0.2f, 0.4f) else 1f }) { Box(Modifier.fillMaxSize().then(skin)) }
        Box(Modifier.capsule(a2, w2)) { Box(Modifier.fillMaxSize().then(skin)) }

        val touch = rememberUpdatedState<(Offset, Boolean) -> Unit> { p, _ ->
            if (split.value < 0.5f) { val s = mainShape(); val i = s.x.indices.lastOrNull { p.x - edge >= s.x[it] } ?: 0; choose(i) }
            else if (p.x < edge + round + gap / 2) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); merged = true }
            else if (hasSong && p.x < edge + round + gap + disc()) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); songSide = true }
            else { val s = secShape(); val i = s.x.indices.lastOrNull { p.x - (edge + round + gap + disc()) >= s.x[it] } ?: 0; chooseSub(i) }
        }
        val pickAt = rememberUpdatedState<(Int, Boolean) -> Unit> { i, second -> if (second) chooseSub(i) else choose(i) }
        val canvasAt = remember { arrayOf(Offset.Zero) }
        Canvas(Modifier.fillMaxSize().onGloballyPositioned { canvasAt[0] = it.positionInRoot() }.pointerInput(full, hasSong, shown) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val second = split.value > 0.5f
                // Hold Me: the profiles rise, the finger chooses.
                if (!second && fold.value < 0.3f && down.position.x - edge >= mainShape().x.last()) {
                    var gone = false
                    val e = withTimeoutOrNull(300L) { while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }; if (c == null || !c.pressed) { gone = true; break }; if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) break }; true }
                    if (gone) { touch.value(down.position, second); return@awaitEachGesture }
                    if (e == null) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        val s = mainShape(); val i = s.x.size - 1
                        SurfMeHold.finger = null; SurfMeHold.from = canvasAt[0] + Offset(edge + s.x[i] + s.w[i] / 2, size.height / 2f)
                        while (true) { val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break; c.consume(); if (!c.pressed) break; SurfMeHold.finger = canvasAt[0] + c.position }
                        SurfMeHold.let++
                        return@awaitEachGesture
                    }
                }
                val x0 = if (second) edge + round + gap + disc() else edge
                val wide = if (second) secWide - disc() else barW
                val pills = if (second) secPills else mainPills
                val pos = if (second) g else f
                var moved = false
                val canSlide = down.position.x >= x0 && down.position.x <= x0 + wide
                val here = shapeOf(pos.value, wide, pills, pad)
                // Music: a slide to the right that doesn't start on the white pill pulls the small player out of the cover.
                val onPill = down.position.x - x0 in here.left..(here.left + here.pill)
                val canPull = second && hasSong && shown == "music" && !onPill && down.position.x > edge + round + gap
                val vt = androidx.compose.ui.input.pointer.util.VelocityTracker(); var pulling = false
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    vt.addPosition(c.uptimeMillis, c.position)
                    if (!c.pressed) {
                        if (pulling) { val vx = vt.calculateVelocity().x; val yes = song.value > 0.35f || vx > 500 * d; songSide = yes; scope.launch { song.animateTo(if (yes) 1f else 0f, surfSpring(0.42f, 0.84f), (vx / secWide).coerceIn(-9f, 9f)) } }
                        else if (moved) pickAt.value(pos.value.roundToInt().coerceIn(0, pills.size - 1), second) else touch.value(down.position, second)
                        break
                    }
                    if (!moved && !pulling && canPull && c.position.x - down.position.x > viewConfiguration.touchSlop) pulling = true
                    if (pulling) { c.consume(); val to = ((c.position.x - down.position.x) / (secWide * 0.7f)).coerceIn(0f, 1f); scope.launch { song.snapTo(to) }; continue }
                    if (!moved && canSlide && abs(c.position.x - down.position.x) > viewConfiguration.touchSlop) moved = true
                    if (moved) {
                        c.consume()
                        val pill = shapeOf(pos.value, wide, pills, pad).pill
                        val base = (wide - 2 * pad - pill) / (pills.size - 1)
                        val raw = (c.position.x - x0 - pad - pill / 2) / base
                        val last = pills.size - 1f
                        val to = when { raw < 0f -> raw * 0.18f; raw > last -> last + (raw - last) * 0.18f; else -> raw }
                        scope.launch { pos.snapTo(to) }
                    }
                }
            }
        }) {
            val p = split.value.coerceIn(0f, 1f)
            val m = song.value.coerceIn(0f, 1f)
            val rest = p < 0.002f; val opened = p > 0.985f
            val ms = mainShape(); val ss = secShape()
            val k = z(); val hx = heart()
            val sx = edge + round + gap + disc()
            if (k > 0.001f) {
                // Folding: the others fade, the one you are on stays in the middle of the circle.
                val second = p > 0.5f
                val l0 = if (second) sx + ss.left else edge + ms.left; val w0 = if (second) ss.pill else ms.pill
                val gone = 1f - part(k, 0f, 0.5f)
                val songUp = second && hasSong && m > 0.5f
                clipRect(a1().coerceAtMost(a2()), 0f, maxOf(a1() + w1(), a2() + w2()), size.height) {
                    if (second) row(tabs, secW, ss, g.value, sx, gone * (1f - m), 0f) else row(main.map { it.look }, mainW, ms, f.value, edge, gone, 0f)
                    if (!songUp) {
                        val wide = lerp(w0, 48f * d, k); val l = lerp(l0, hx - 24f * d, k)
                        pillAt(l, wide, 1f)
                        val i = (if (second) g.value else f.value).roundToInt().coerceIn(0, (if (second) tabs.size else main.size) - 1)
                        val word = if (second) secW[i] else mainW[i]; val icon = if (second) tabs[i].icon else main[i].look.icon
                        val x = lerp(l0 + firstOf(w0, word), hx, k)
                        icon?.draw(this, Offset(x, size.height / 2), 24 * d, Ink, true, Color.White)
                        val ta = 1f - part(k, 0f, 0.35f)
                        if (ta > 0f) drawText(word, Ink.copy(alpha = ta), Offset(x + 18 * d, (size.height - word.size.height) / 2))
                    }
                }
                return@Canvas
            }
            clipRect(edge, 0f, edge + mainWide(), size.height) {
                row(main.map { it.look }, mainW, ms, f.value, edge, 1f - part(p, 0f, 0.38f), if (rest) 1f else 0f)
                val xa = part(p, 0.55f, 0.45f)
                if (xa > 0f) {
                    val c = Offset(edge + round / 2, size.height / 2); val r = 7.5f * d
                    for (q in listOf(-1f, 1f)) drawLine(Color.White.copy(alpha = xa), Offset(c.x - r * 0.86f, c.y - r * q), Offset(c.x + r * 0.86f, c.y + r * q), 5.2f * d, StrokeCap.Round)
                }
            }
            if (p > 0.05f) clipRect(secLeft(), 0f, edge + barW, size.height) {
                // The small player pushes the tabs out to the right.
                row(tabs, secW, ss, g.value, sx + m * 60f * d, part(p, 0.5f, 0.5f) * (1f - part(m, 0f, 0.5f)), if (opened) 1f - part(m, 0f, 0.5f) else 0f)
            }
            // The white pill travels from the section's icon in the main bar to its first tab, and back. It is only seen
            // inside the two capsules, never in the gap between them.
            if (!rest && !opened && m < 0.3f) {
                val l = lerp(edge + ms.left, sx + ss.left, p); val w = lerp(ms.pill, ss.pill, p)
                val a = 1f - part(p, 0f, 0.42f); val b = part(p, 0.58f, 0.42f)
                val from = main[at]; val si = g.value.roundToInt().coerceIn(0, tabs.size - 1)
                fun travel() {
                    pillAt(l, w, 1f)
                    val x1 = l + firstOf(w, mainW[at]); val x2 = l + firstOf(w, secW[si])
                    if (a > 0f) { from.look.icon?.draw(this, Offset(x1, size.height / 2), 24 * d, Ink.copy(alpha = a), true, Color.White); drawText(mainW[at], Ink.copy(alpha = a), Offset(x1 + 18 * d, (size.height - mainW[at].size.height) / 2)) }
                    if (b > 0f) { tabs[si].icon?.draw(this, Offset(x2, size.height / 2), 24 * d, Ink.copy(alpha = b), true, Color.White); drawText(secW[si], Ink.copy(alpha = b), Offset(x2 + 18 * d, (size.height - secW[si].size.height) / 2)) }
                }
                clipRect(edge, 0f, edge + mainWide(), size.height) { travel() }
                clipRect(secLeft(), 0f, edge + barW, size.height) { travel() }
            }
        }
        // Me: your own picture, still moving.
        val me = main.lastIndex
        Box(Modifier.graphicsLayer {
            val s = mainShape(); val near = (1f - abs(me - f.value)).coerceIn(0f, 1f)
            val x = edge + s.x[me] + lerp(s.w[me] / 2, firstOf(s.pill, mainW[me]), near)
            translationX = (if (near > 0.5f) lerp(x, heart(), z()) else x) - 14f * d; translationY = 16f * d
            alpha = (1f - part(split.value, 0f, 0.3f)) * (if (near > 0.5f) 1f else 1f - part(z(), 0f, 0.5f))
        }.size(28.dp)) { ProfileAvatar(vm, profile, 28.dp, Modifier.border(1.5.dp, Color(0x66FFFFFF), CircleShape), animate = true) }

        if (hasSong) SurfSong(now, song, { split.value }, { fold.value < 0.3f }, { z() }, { heart() - (edge + round + gap) }, Modifier.padding(start = ((edge + round + gap) / d).dp).size((secWide / d).dp, 60.dp), secWide,
            live = songSide && section == "music" && !merged, onTabs = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); songSide = false }, onOpen = { info?.openNow?.invoke() })

        // For screen readers and tests: the tabs as real buttons (no touch of their own).
        Row(Modifier.fillMaxSize().padding(horizontal = (edge / d).dp)) {
            if (section != null && !merged) {
                Box(Modifier.width(68.dp).fillMaxHeight().semantics { contentDescription = "Back to Xstream's tabs"; role = Role.Button; onClick { merged = true; true } })
                if (hasSong) Spacer(Modifier.width(50.dp))
                tabs.forEachIndexed { i, t -> Box(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = t.name; role = Role.Tab; selected = i == (info?.on ?: 0); onClick { chooseSub(i); true } }) }
            } else main.forEachIndexed { i, t -> Box(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = t.look.name; role = Role.Tab; selected = i == at; onClick { choose(i); true } }) }
        }
    }
}

/** The icon's middle in a pill [wide], so that icon and word together sit in its middle. */
private fun androidx.compose.ui.unit.Density.firstOf(wide: Float, word: TextLayoutResult) = (wide - 30.dp.toPx() - word.size.width) / 2f + 12.dp.toPx()

private fun DrawScope.pillAt(left: Float, wide: Float, a: Float) =
    drawRoundRect(Color.White.copy(alpha = a.coerceIn(0f, 1f)), Offset(left, 6.dp.toPx()), Size(wide, size.height - 12.dp.toPx()), CornerRadius(24.dp.toPx()))

/** One row of tabs: white line icons, and what is under the white pill drawn again in dark, cut to the pill. */
private fun DrawScope.row(tabs: List<SurfTab>, words: List<TextLayoutResult>, s: BarShape, f: Float, ox: Float, a: Float, pa: Float) {
    if (a <= 0f && pa <= 0f) return
    val y = size.height / 2; val ic = 24.dp.toPx()
    tabs.forEachIndexed { i, t ->
        val near = (1f - abs(i - f)).coerceIn(0f, 1f)
        val aa = a * (1f - (near * 2.4f).coerceAtMost(1f))
        if (aa > 0f) t.icon?.draw(this, Offset(ox + s.x[i] + lerp(s.w[i] / 2, firstOf(s.pill, words[i]), near), y), ic, Grey.copy(alpha = aa), false, Color.White)
    }
    if (pa <= 0f) return
    val l = ox + s.left
    pillAt(l, s.pill, pa)
    val cut = Path().apply { addRoundRect(RoundRect(Rect(l, 6.dp.toPx(), l + s.pill, size.height - 6.dp.toPx()), CornerRadius(24.dp.toPx()))) }
    clipPath(cut) {
        tabs.forEachIndexed { i, t ->
            val near = (1f - abs(i - f)).coerceIn(0f, 1f)
            if (near > 0f) {
                val x = ox + s.x[i] + lerp(s.w[i] / 2, firstOf(s.pill, words[i]), near)
                val c = Ink.copy(alpha = pa * (near * 1.6f).coerceAtMost(1f))
                t.icon?.draw(this, Offset(x, y), ic, c, true, Color.White)
                drawText(words[i], c, Offset(x + 18.dp.toPx(), y - words[i].size.height / 2f))
            }
        }
    }
}

/**
 * Xstream Music's small player inside the bar. [m] 0 = only the turning cover, 1 = the whole player. It follows the finger:
 * left = the tabs, a short pull down closes the music, a pull up opens the player, and every spring runs to its end.
 */
@Composable
private fun SurfSong(now: MusicPlayer.Now, m: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>, split: () -> Float, there: () -> Boolean, z: () -> Float, home: () -> Float, modifier: Modifier, wide: Float, live: Boolean, onTabs: () -> Unit, onOpen: () -> Unit) {
    val t = now.track ?: return
    val scope = rememberCoroutineScope()
    val d = LocalDensity.current.density
    val turn = remember { Animatable(0f) }
    LaunchedEffect(now.playing) {
        if (now.playing) while (true) { val s = turn.value % 360f; turn.snapTo(s); turn.animateTo(s + 360f, tween(16_000, easing = LinearEasing)) }
    }
    val drop = remember { Animatable(0f) }
    val open by rememberUpdatedState(onOpen); val tabs by rememberUpdatedState(onTabs)
    Box(modifier.graphicsLayer { translationY = drop.value; alpha = (part(split(), 0.5f, 0.5f) * (1f - drop.value / (90f * d))).coerceIn(0f, 1f) }) {
        Box(Modifier.graphicsLayer {
            val k = z(); val mine = m.value > 0.5f
            translationX = if (mine) lerp(8f * d, home() - 22f * d, k) else 8f * d; translationY = 8f * d
            alpha = if (mine) 1f else 1f - part(k, 0f, 0.5f)
            rotationZ = turn.value + m.value * 180f
        }.size(44.dp).clip(CircleShape).background(Color(0xFF232B3A)).border(1.dp, Color(0x40FFFFFF), CircleShape), Alignment.Center) {
            if (!t.artworkURL.isNullOrBlank()) HdImage(t.artworkURL, null, Modifier.fillMaxSize(), px = 226)
            Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF0F1014)))
        }
        if (live) Row(Modifier.fillMaxSize().graphicsLayer { alpha = part(m.value, 0.3f, 0.6f) * (1f - part(z(), 0f, 0.4f)); translationX = (m.value - 1f) * 46f * d }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val vt = androidx.compose.ui.input.pointer.util.VelocityTracker(); vt.addPosition(down.uptimeMillis, down.position)
                var way = 0   // 1 sideways · 2 up / down
                var dx = 0f; var dy = 0f
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    vt.addPosition(c.uptimeMillis, c.position)
                    dx = c.position.x - down.position.x; dy = c.position.y - down.position.y
                    if (!c.pressed) { if (way != 0) c.consume(); break }
                    if (way == 0) { if (abs(dx) > viewConfiguration.touchSlop && abs(dx) > abs(dy)) way = 1 else if (abs(dy) > viewConfiguration.touchSlop) way = 2 }
                    if (way == 1) { c.consume(); val to = (1f + dx / (wide * 0.7f)).coerceIn(0f, 1f); scope.launch { m.snapTo(to) } }
                    if (way == 2) { c.consume(); val to = if (dy > 0f) dy * 0.8f else -14f * d * (1f - 1f / (1f - dy / (40f * d))); scope.launch { drop.snapTo(to) } }
                }
                val v = vt.calculateVelocity()
                when (way) {
                    1 -> if (m.value < 0.72f || v.x < -500 * d) { tabs(); scope.launch { m.animateTo(0f, surfSpring(0.42f, 0.9f), (v.x / wide).coerceIn(-9f, 0f)) } } else scope.launch { m.animateTo(1f, surfSpring(0.4f, 0.8f)) }
                    2 -> when {
                        dy < -14 * d || v.y < -300 * d -> { open(); scope.launch { drop.animateTo(0f, surfSpring(0.3f, 0.7f)) } }
                        dy > 26 * d || v.y > 450 * d -> scope.launch { drop.animateTo(90f * d, surfSpring(0.28f), v.y.coerceIn(0f, 3000f)); MusicLog.add("Surf bar: swiped down, music closed"); MusicPlayer.stop(); drop.snapTo(0f) }
                        else -> scope.launch { drop.animateTo(0f, surfSpring(0.3f, 0.7f)) }
                    }
                }
            }
        }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).fillMaxHeight()
                .clickable(remember { MutableInteractionSource() }, null) { if (there()) open() }.padding(start = 62.dp, end = 6.dp),
                verticalArrangement = Arrangement.Center) {
                Text(t.title, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(now.error ?: t.artist, fontSize = 12.sp, lineHeight = 16.sp, color = if (now.error != null) Color(0xFFFF8A80) else Color(0xFFBDB4B8), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(42.dp).clip(CircleShape).clickable { MusicPlayer.toggle() }, Alignment.Center) {
                val part = if (now.durMs > 0) (now.posMs.toFloat() / now.durMs).coerceIn(0f, 1f) else 0f
                Canvas(Modifier.size(38.dp)) {
                    val s = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round); val i = 1.25.dp.toPx()
                    drawArc(Color(0x33FFFFFF), 0f, 360f, false, Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), style = s)
                    drawArc(Color.White, -90f, 360f * part, false, Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), style = s)
                }
                if (now.buffering) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                else Icon(if (now.playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (now.playing) "Pause" else "Play", Modifier.size(22.dp), tint = Color.White)
            }
            Box(Modifier.size(40.dp).clip(CircleShape).clickable { MusicPlayer.next() }, Alignment.Center) { Icon(Icons.Default.SkipNext, "Next song", Modifier.size(24.dp), tint = Color.White) }
            Box(Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onTabs), Alignment.Center) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Show tabs", Modifier.size(24.dp), tint = Color.White) }
        }
    }
}

// ───────────── panels that grow out of their button ─────────────

/**
 * A panel that starts as the button at [from], grows into its place and folds back into the same button. The curved mark in
 * the far corner can be held and slid toward the button: the panel hangs on the finger, and springs open again or closes
 * when it is let go. It stays drawn until it is fully back in the button.
 */
@Composable
fun SurfPop(open: Boolean, from: Rect?, width: Dp, onClose: () -> Unit, modifier: Modifier = Modifier, maxHeight: Dp = 560.dp, dim: Float = 0f, grip: Boolean = true, content: @Composable () -> Unit) {
    val p = remember { Animatable(0f) }
    var there by remember { mutableStateOf(false) }
    val side = remember { Animatable(0f) }
    var held by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val edge = rememberSurfEdge()
    val hap = androidx.compose.ui.platform.LocalHapticFeedback.current
    val shut by rememberUpdatedState(onClose)
    LaunchedEffect(open) {
        if (open) { there = true; if (!held) p.animateTo(1f, surfSpring(0.40f, 0.84f)) }
        else if (there) { p.animateTo(0f, surfSpring(0.34f)); there = false }
    }
    if (!there && !open) return
    var origin by remember { mutableStateOf(Offset.Zero) }
    val src = remember { arrayOfNulls<Rect>(1) }
    if (from != null && from.width > 0f) src[0] = from
    BoxWithConstraints(modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        val den = LocalDensity.current
        val fw = constraints.maxWidth.toFloat(); val fh = constraints.maxHeight.toFloat()
        val pad = with(den) { 12.dp.toPx() }
        val safe = WindowInsets.safeDrawing.getTop(den).toFloat()
        val w = with(den) { width.toPx() }.coerceAtMost(fw - 2 * pad)
        val b = (src[0] ?: Rect(fw / 2 - 2, fh - 4, fw / 2 + 2, fh)).translate(-origin.x, -origin.y)
        val up = b.center.y > fh / 2
        val right = b.center.x > fw / 2
        val most = minOf(with(den) { maxHeight.toPx() }, if (up) b.bottom - safe - pad else fh - b.top - pad, fh - 2 * pad)
        val left = (if (right) b.right - w else b.left).coerceIn(pad, (fw - w - pad).coerceAtLeast(pad))
        var tall by remember { mutableFloatStateOf(0f) }
        // A row was removed or a page inside changed: the panel's height springs to the new size.
        val high by animateFloatAsState(tall, if (p.value < 0.6f) tween(0) else surfSpring(0.34f, 0.9f), label = "surfPanelH")
        /** From the panel's far corner to the same corner of its button: direction and length. */
        fun way(): Triple<Float, Float, Float> {
            val x0 = if (right) left else left + w; val y0 = if (up) b.bottom - high else b.top + high
            val x1 = if (right) b.left else b.right; val y1 = if (up) b.top else b.bottom
            val l = hypot(x1 - x0, y1 - y0).coerceAtLeast(1f)
            return Triple((x1 - x0) / l, (y1 - y0) / l, l)
        }
        /** The panel's far corner on this layer, for a panel [v] open and pulled [e] sideways. */
        fun corner(v: Float, e: Float): Offset {
            val n = way(); val k = (v * 1.5f).coerceIn(0f, 1f)
            val hh = lerp(b.height, high, v)
            return Offset(lerp(if (right) b.left else b.right, if (right) left else left + w, v) - n.second * e * k, (if (up) b.bottom - hh else b.top + hh) + n.first * e * k)
        }
        /** The open panel on this layer. */
        fun place(): Rect { val y = if (up) b.bottom - high else b.top; return Rect(left, y, left + w, y + high) }
        val cornerNow by rememberUpdatedState(::corner); val wayNow by rememberUpdatedState(::way); val placeNow by rememberUpdatedState(::place)
        // The finger is read on this still layer (the mark itself moves with the panel).
        Box(Modifier.fillMaxSize().then(if (!grip || !open) Modifier else Modifier.pointerInput(right, up) {
            val reach = 50.dp.toPx(); val px = density
            awaitEachGesture {
                val d0 = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val at = cornerNow(p.value, side.value)
                val dx = if (right) d0.position.x - at.x else at.x - d0.position.x
                val dy = if (up) d0.position.y - at.y else at.y - d0.position.y
                if (dx < -14 * px || dy < -14 * px || dx > reach || dy > reach || (dx > 34 * px && dy > 34 * px)) {
                    // Any other place on the panel's edge: a light under the finger, and the edge hangs on it.
                    val r = placeNow(); val l = d0.position - r.topLeft; val rim = 18 * px
                    val out = l.x < -12 * px || l.y < -12 * px || l.x > r.width + 12 * px || l.y > r.height + 12 * px
                    if (out || p.value < 0.9f || minOf(l.x, r.width - l.x, l.y, r.height - l.y) > rim) return@awaitEachGesture
                    edge.grab(l, r.size, rim); hap.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                    var mine = false
                    try {
                        while (true) {
                            val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == d0.id } ?: break
                            if (!c.pressed) { if (mine) c.consume(); break }
                            val g = c.position - d0.position
                            if (!mine && g.getDistance() > viewConfiguration.touchSlop) mine = true
                            if (mine) c.consume()
                            edge.pull(g, c.position - r.topLeft, 64 * px)
                        }
                    } finally { edge.drop() }
                    return@awaitEachGesture
                }
                d0.consume(); held = true
                val n = wayNow(); val v0 = p.value; val e0 = side.value
                var v = v0; var far = 0f; var last = v0; var lastAt = d0.uptimeMillis; var speed = 0f
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == d0.id } ?: break
                    if (!c.pressed) { if (c.uptimeMillis - lastAt > 90) speed = 0f; c.consume(); break }
                    val gx = c.position.x - d0.position.x; val gy = c.position.y - d0.position.y
                    far = maxOf(far, hypot(gx, gy))
                    v = v0 - (gx * n.first + gy * n.second) / n.third
                    if (v > 1f) v = 1f + soft((v - 1f) * n.third, 80f * px) / n.third
                    v = v.coerceAtLeast(0.04f)
                    val e = e0 + soft(-gx * n.second + gy * n.first, 46f * px)
                    val dt = (c.uptimeMillis - lastAt).coerceAtLeast(1L) / 1000f
                    speed = speed * 0.55f + (v - last) / dt * 0.45f; last = v; lastAt = c.uptimeMillis
                    c.consume()
                    val to = v
                    scope.launch { p.snapTo(to); side.snapTo(e) }
                }
                held = false
                val vel = speed.coerceIn(-9f, 9f)
                scope.launch { side.animateTo(0f, surfSpring(0.34f, 0.7f)) }
                if (far < 8f * px || v + vel * 0.16f < 0.62f) shut() else scope.launch { p.animateTo(1f, surfSpring(0.40f, 0.68f), vel) }
            }
        })) {
        if (open) Box(Modifier.fillMaxSize().graphicsLayer { alpha = p.value.coerceIn(0f, 1f) }.background(Color.Black.copy(alpha = dim)).pointerInput(Unit) { detectTapGestures { shut() } })
        Box(
            Modifier.layout { m, _ ->
                val v = p.value.coerceAtLeast(0f)
                val cw = lerp(b.width, w, v).roundToInt().coerceAtLeast(1)
                val ch = lerp(b.height, if (high > 0f) high else b.height, v).roundToInt().coerceAtLeast(1)
                val x = lerp(b.left, left, v)
                val y = if (up) b.bottom - ch else b.top
                val n = way(); val e = side.value * (v * 1.5f).coerceAtMost(1f)
                val pl = m.measure(Constraints.fixed(cw, ch))
                layout(fw.roundToInt(), fh.roundToInt()) { pl.place((x - n.second * e).roundToInt(), (y + n.first * e).roundToInt()) }
            }.graphicsLayer {
                val v = p.value.coerceIn(0f, 1f)
                alpha = (p.value * 9f).coerceIn(0f, 1f)
                shape = RoundedCornerShape(lerp(b.height / 2f, 28f * den.density, v)); clip = true
                shadowElevation = 18f * den.density * v
                edge.shape(this)
            }.background(Color(0xFF221A1D)),
        ) {
            // Laid out once at its full size and scaled with the panel: nothing re-wraps while it moves.
            Box(Modifier.layout { m, c ->
                val pl = m.measure(Constraints(minWidth = w.roundToInt(), maxWidth = w.roundToInt(), maxHeight = most.roundToInt().coerceAtLeast(1)))
                if (tall != pl.height.toFloat()) tall = pl.height.toFloat()
                val cw = c.maxWidth; val ch = c.maxHeight
                layout(cw, ch) {
                    pl.placeWithLayer(if (right) cw - pl.width else 0, if (up) ch - pl.height else 0) {
                        val s = (cw / w).coerceAtLeast(0.01f); scaleX = s; scaleY = s
                        transformOrigin = TransformOrigin(if (right) 1f else 0f, if (up) 1f else 0f)
                        alpha = part(p.value, 0.18f, 0.5f)
                    }
                }
            }.pointerInput(Unit) { detectTapGestures { } }) { content() }
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = p.value.coerceIn(0f, 1f) }.border(1.dp, Brush.verticalGradient(listOf(Color(0x66FFFFFF), Color(0x1FFFFFFF))), RoundedCornerShape(28.dp)).drawBehind { edge.light(this, 28.dp.toPx()) })
            if (grip) {
                Box(Modifier.align(if (up) (if (right) Alignment.TopStart else Alignment.TopEnd) else if (right) Alignment.BottomStart else Alignment.BottomEnd).size(46.dp)
                    .graphicsLayer { alpha = part(p.value, 0.4f, 0.3f) }
                    .semantics { contentDescription = "Slide or tap to close"; role = Role.Button; onClick { shut(); true } }) {
                    Canvas(Modifier.fillMaxSize()) {
                        // A quarter circle that follows the panel's own round corner.
                        val i = 8.dp.toPx(); val r = 20.dp.toPx()
                        val x = if (right) i else size.width - i - 2 * r; val y = if (up) i else size.height - i - 2 * r
                        val from0 = when { right && !up -> 100f; !right && !up -> 10f; right -> 190f; else -> 280f }
                        drawArc(Color.White.copy(alpha = if (held) 1f else 0.72f), from0, 70f, false, Offset(x, y), Size(2 * r, 2 * r), style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round))
                    }
                }
            }
        }
        }
    }
    BackHandler(open) { shut() }
}

/** Rubber: follows less and less the further it is pulled, never more than [most]. */
private fun soft(v: Float, most: Float) = v * most * 0.55f / (most + 0.55f * abs(v))

/** The panels of the app's main screen: one open at a time, drawn above the page and the bar. */
@Stable
class SurfPanels {
    var key by mutableStateOf<String?>(null); private set
    var open by mutableStateOf(false); private set
    internal val places = androidx.compose.runtime.mutableStateMapOf<String, Rect>()   // seen by the open panel: it goes along when its button moves (the keyboard closes)
    internal var width by mutableStateOf(346.dp)
    internal var body by mutableStateOf<(@Composable () -> Unit)?>(null)
    fun show(k: String, wide: Dp = 346.dp, content: @Composable () -> Unit) {
        if (open && key == k) { close(); return }
        key = k; width = wide; body = content; open = true
    }
    fun close() { open = false }
}
val LocalSurfPanels = staticCompositionLocalOf<SurfPanels?> { null }

/** The button panel [k] grows out of. It hides while its panel is there: the panel is the button. */
fun Modifier.surfSource(s: SurfPanels?, k: String): Modifier = if (s == null) this else
    onGloballyPositioned { val r = it.boundsInRoot(); if (s.places[k] != r) s.places[k] = r }.graphicsLayer { alpha = if (s.open && s.key == k) 0f else 1f }

@Composable
fun SurfPanelHost(s: SurfPanels) {
    val k = s.key ?: return
    key(k) { SurfPop(s.open, s.places[k], s.width, onClose = { s.close() }) { s.body?.invoke() } }
}

/** A row in a small Surf menu. */
@Composable
fun SurfMenu(vararg rows: Triple<ImageVector, String, () -> Unit>, panels: SurfPanels) {
    Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 14.dp, bottom = 14.dp)) {
        rows.forEach { (icon, name, go) ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { panels.close(); go() }.padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(22.dp), tint = Color.White)
                Text(name, Modifier.padding(start = 14.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
    }
}

// ───────────── the sections as tabs of the app ─────────────

@Composable
fun SurfMusic(vm: AppViewModel, onExit: () -> Unit) {
    val p by vm.current.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    remember { MusicPlayer.init(ctx.applicationContext); true }
    val id = p?.id ?: "p1"; val name = p?.name ?: "Music"
    CompositionLocalProvider(LocalSurf provides true, LocalBarSpace provides 96.dp) {
        MusicSignInGate(id, name) { MusicApp(profileId = id, profileName = name, profileVm = vm, onClose = onExit) }
    }
}

@Composable
fun SurfXpress(vm: AppViewModel, onExit: () -> Unit) {
    val p by vm.current.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    // Xpress keeps the phone upright; the rest of the app gets its own rule back when you leave.
    DisposableEffect(Unit) {
        val a = generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()
        val before = a?.requestedOrientation
        ActLog.add("APP", "Xpress opened as a tab")
        val c = a as? androidx.activity.ComponentActivity
        val l = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { XpressPip.on.value = it.isInPictureInPictureMode }
        c?.addOnPictureInPictureModeChangedListener(l)
        onDispose { c?.removeOnPictureInPictureModeChangedListener(l); XpressPip.on.value = false; if (a != null && before != null) a.requestedOrientation = before }
    }
    val go by XpressGo.video.collectAsState()   // 0.9.82: a video Aiden found
    CompositionLocalProvider(LocalSurf provides true) { XpressApp(p?.id ?: "p1", p?.name ?: "You", vm, start = go, onStarted = { XpressGo.video.value = null }, onExit = onExit) }
}

/** Small tabs inside a panel: the white pill springs to the one you tap. */
@Composable
fun SurfTabs(names: List<String>, on: Int, onPick: (Int) -> Unit) {
    val at by animateFloatAsState(on.toFloat(), surfSpring(0.34f, 0.84f), label = "surfTabs")
    Box(Modifier.fillMaxWidth().height(38.dp).clip(CircleShape).background(Color(0x1AFFFFFF)).padding(3.dp)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(1f / names.size).graphicsLayer { translationX = at * size.width }.clip(CircleShape).background(Color.White))
        Row(Modifier.fillMaxSize()) {
            names.forEachIndexed { i, n ->
                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).clickable(remember { MutableInteractionSource() }, null) { onPick(i) }, Alignment.Center) {
                    Text(n, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (i == on) Color(0xFF141012) else Color(0xFFE2DEE0), maxLines = 1)
                }
            }
        }
    }
}
