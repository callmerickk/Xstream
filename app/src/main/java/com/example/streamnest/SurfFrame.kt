package com.example.streamnest

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/*
 * Xstream itself in Surf UI (0.9.77): what Home, a film's page, Search and Me share. Every other theme never comes here.
 */

internal val SurfNight = Color(0xFF0A080B)
internal val SurfInk = Color(0xFF141012)
internal val SurfRed = Color(0xFFFF2B38)
internal val SurfSoft = Color(0xA6FFFFFF)

internal fun surfMix(c: Color, part: Float) = androidx.compose.ui.graphics.lerp(SurfNight, c, part)

/** The page's light: the colour of the film in front, falling from the top. */
@Composable
internal fun SurfRoom(colour: Color, modifier: Modifier = Modifier, up: () -> Float = { 0f }) {
    val c by animateColorAsState(colour, tween(800), label = "room")
    Box(modifier.fillMaxSize().background(SurfNight)) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = -up() }.drawBehind {
            drawRect(Brush.verticalGradient(0f to surfMix(c, 0.74f), 0.26f to surfMix(c, 0.46f), 0.56f to surfMix(c, 0.18f), 0.9f to SurfNight))
        })
    }
}

/** The strong colour of a picture, or the last one while it is not known yet. */
@Composable
internal fun rememberSurfLight(url: String?, start: Color = Color(0xFF7A1B2A)): Color {
    val ctx = LocalContext.current
    var c by remember { mutableStateOf(start) }
    LaunchedEffect(url) { if (!url.isNullOrEmpty()) XpTint.of(ctx, url)?.let { c = it } }
    return c
}

/** A film's tall picture, best one first; the next one is tried when it doesn't load. */
@Composable
internal fun SurfArt(m: Meta, modifier: Modifier = Modifier, big: Boolean = false) {
    val list = remember(m.id, m.poster) { listOfNotNull(TmdbPosters.fallback(m), hiResArt(m.poster), m.background).distinct() }
    var n by remember(list) { mutableIntStateOf(0) }
    val url = list.getOrNull(n)
    if (url == null) Box(modifier.background(HomeSteady.cardBg(m)), Alignment.Center) { Text(m.name, Modifier.padding(10.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White) }
    else {
        val ctx = LocalContext.current
        val model: Any = if (!big) url else remember(url) { ImageRequest.Builder(ctx).data(url).size(1080, 1620).crossfade(180).build() }
        AsyncImage(model, m.name, modifier.background(HomeSteady.cardBg(m)), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, onError = { if (n < list.size) n++ })
    }
}

@Composable
internal fun SurfHead(text: String, why: String? = null, action: String? = null, side: Dp = 18.dp, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = side, end = side, top = 30.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            if (why != null) Text(why, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color(0xA8FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (action != null) Box(Modifier.padding(start = 10.dp).press(0.92f, onAction).height(34.dp).clip(RoundedCornerShape(17.dp)).background(Color(0x1FFFFFFF)).padding(horizontal = 14.dp), Alignment.Center) {
            Text(action, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}

/** The page's name at the top: large, and small once the page has moved. [k] = 0 at the top … 1 scrolled. */
@Composable
internal fun SurfTop(k: () -> Float, modifier: Modifier = Modifier, title: @Composable () -> Unit, actions: @Composable RowScope.() -> Unit) {
    Box(modifier.fillMaxWidth().drawBehind {
        val a = (k() * 3f).coerceIn(0f, 1f)
        if (a > 0f) drawRect(Brush.verticalGradient(0f to SurfNight.copy(alpha = 0.98f * a), 0.72f to SurfNight.copy(alpha = 0.95f * a), 1f to Color.Transparent), size = Size(size.width, size.height + 18.dp.toPx()))
    }.pointerInput(Unit) { detectTapGestures { } }.statusBarsPadding().padding(start = 18.dp, end = 14.dp, top = 6.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).graphicsLayer { val s = 1f - 0.24f * k().coerceIn(0f, 1f); scaleX = s; scaleY = s; transformOrigin = TransformOrigin(0f, 0.5f) }) { title() }
            actions()
        }
    }
}

/** How far a list has moved from its top, 0..1 over [over]. */
@Composable
internal fun rememberSurfTop(list: LazyListState, over: Dp = 70.dp): State<Float> {
    val px = with(LocalDensity.current) { over.toPx() }
    return remember(list, px) { derivedStateOf { if (list.firstVisibleItemIndex > 0) 1f else (list.firstVisibleItemScrollOffset / px).coerceIn(0f, 1f) } }
}

@Composable
internal fun SurfRound(icon: ImageVector, what: String, modifier: Modifier = Modifier, wide: Dp = 50.dp, on: Boolean = false, onClick: () -> Unit) {
    // A change of the sign (plus → tick) pops once.
    val pop = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(on) { if (first) first = false else { pop.snapTo(1.32f); pop.animateTo(1f, surfSpring(0.36f, 0.5f)) } }
    val bg by animateColorAsState(if (on) Color.White else Color(0x33FFFFFF), tween(220), label = "round")
    Box(modifier.size(wide).press(0.88f, onClick).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(CircleShape).background(bg).border(1.dp, Color(0x1FFFFFFF), CircleShape), Alignment.Center) {
        Icon(icon, what, Modifier.size(wide * 0.46f), tint = if (on) SurfInk else Color.White)
    }
}

@Composable
internal fun SurfPill(text: String, icon: ImageVector?, modifier: Modifier = Modifier, height: Dp = 50.dp, onClick: () -> Unit) {
    Row(modifier.height(height).press(0.96f, onClick).clip(RoundedCornerShape(height / 2)).background(Color.White).padding(horizontal = 18.dp), Arrangement.Center, Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, Modifier.size(22.dp), tint = SurfInk); Spacer(Modifier.width(6.dp)) }
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = SurfInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ───────────── a film opens out of its picture and goes back into it ─────────────

/** Where every film's picture was when it was tapped: its page goes back there. */
internal object SurfFlight { val from = HashMap<String, Rect>() }

@Stable
internal class SurfPage(val list: LazyListState) {
    /** The picture has turned into the video that plays in it (0..1). */
    var light by mutableStateOf(Color(0xFF7A1B2A))
    var wide = 1f; var high = 1f
}
internal val LocalSurfPage = staticCompositionLocalOf<SurfPage?> { null }

private class SurfWindow(val r: Rect, val round: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = Outline.Rounded(RoundRect(r, CornerRadius(round, round)))
}

/** Straight on three sides, round at the bottom ([k] = 0 flat … 1 round). */
private class SurfCurve(val k: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val deep = 62f * density.density * k; val p = androidx.compose.ui.graphics.Path()
        p.moveTo(0f, 0f); p.lineTo(size.width, 0f); p.lineTo(size.width, size.height - deep); p.quadraticBezierTo(size.width / 2, size.height + deep, 0f, size.height - deep); p.close()
        return Outline.Generic(p)
    }
}

/** The height of the picture at the top of a film's page. */
internal fun surfHero(high: Float, den: Float) = minOf(high * 0.68f, 600f * den)

/**
 * A film's page in Surf UI. It grows out of the picture that was tapped, hangs on the finger when it is pulled down from its
 * top, and goes back into the same picture. [born] = it was opened (not uncovered by going back); [gone] = it is being closed.
 */
@Composable
internal fun AnimatedVisibilityScope.SurfFilmFrame(m: Meta, born: Boolean, gone: () -> Boolean, onBack: () -> Unit, content: @Composable () -> Unit) {
    val starts = remember { born }
    val from0 = remember {
        if (System.currentTimeMillis() - PosterOrigin.at < 900 && PosterOrigin.rect.width > 0f) SurfFlight.from[m.id] = PosterOrigin.rect else if (starts) SurfFlight.from.remove(m.id)
        PosterOrigin.at = 0L
        SurfFlight.from[m.id]
    }
    val v by transition.animateFloat({ if (targetState == EnterExitState.PostExit) spring(0.95f, 190f, 0.0008f) else spring(0.84f, 165f, 0.0008f) }, label = "film") {
        when (it) { EnterExitState.PreEnter -> if (starts) 0f else 1f; EnterExitState.Visible -> 1f; EnterExitState.PostExit -> if (gone()) 0f else 1f }
    }
    val list = rememberLazyListState()
    val page = remember(list) { SurfPage(list) }
    val scope = rememberCoroutineScope()
    val pull = remember { Animatable(0f) }
    val back by rememberUpdatedState(onBack)
    val den = LocalDensity.current.density
    val light = rememberSurfLight(TmdbPosters.fallback(m) ?: m.poster)
    page.light = light
    // The finger is read on this layer, which stands still; the list only says when it has nothing left to scroll.
    val link = remember { object : NestedScrollConnection {
        var y = 0f; var from = 0f; var on = false; var letGo = false
        fun go() = (y - from).coerceAtLeast(0f)
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (!on || source != NestedScrollSource.UserInput) return Offset.Zero
            if (y <= from) { on = false; scope.launch { pull.snapTo(0f) }; return Offset.Zero }
            return Offset(0f, available.y)
        }
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (on || letGo || available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
            on = true; from = y - available.y - pull.value
            scope.launch { pull.snapTo(go()) }
            return Offset(0f, available.y)
        }
        override suspend fun onPreFling(available: Velocity): Velocity = if (letGo) { letGo = false; available } else Velocity.Zero
        fun end(speed: Float) {
            if (!on) return
            on = false; letGo = true
            val far = go()
            if (far > 110f * den || (speed > 700f * den && far > 16f * den)) back() else scope.launch { pull.animateTo(0f, surfSpring(0.42f, 0.78f), speed) }
        }
    } }
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val vt = VelocityTracker(); link.y = d.position.y; link.letGo = false; vt.addPosition(d.uptimeMillis, d.position)
            var speed = 0f
            try {
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == d.id } ?: break
                    link.y = c.position.y; vt.addPosition(c.uptimeMillis, c.position)
                    if (link.on) { val to = link.go(); scope.launch { pull.snapTo(to) } }
                    if (!c.pressed) { speed = vt.calculateVelocity().y; break }
                }
            } finally { link.end(speed) }
        }
    }.nestedScroll(link)) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        page.wide = w; page.high = h
        val from = from0 ?: Rect(w * 0.08f, h * 0.55f, w * 0.92f, h * 1.1f)
        val hero = surfHero(h, den)
        /** The page's window now. */
        fun window(): Rect {
            val p = v.coerceAtMost(1.03f); val q = pull.value
            val s = 1f - (q / (900f * den)).coerceIn(0f, 0.3f)
            val x = (w - w * s) / 2f; val y = q * 0.6f
            return Rect(lerp(from.left, x, p), lerp(from.top, y, p), lerp(from.right, x + w * s, p), lerp(from.bottom, y + h * s, p))
        }
        // What is behind gets darker as the page arrives.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = v.coerceIn(0f, 1f) * (1f - (pull.value / (520f * den)).coerceIn(0f, 0.75f)) }.background(SurfNight))
        Box(Modifier.fillMaxSize().graphicsLayer {
            val p = v.coerceIn(0f, 1f)
            alpha = if (from0 == null) (v * 2.2f).coerceIn(0f, 1f) else (v * 14f).coerceIn(0f, 1f)
            val still = v >= 0.999f && pull.value == 0f
            clip = !still
            if (!still) shape = SurfWindow(window(), lerp(24f * den, if (pull.value > 0f) 34f * den else 0f, p))
        }) {
            SurfRoom(light)
            // The picture: the same one that was tapped, growing to the top of the page. Tablet look (lying): it flies into
            // the left pane and stays there while the right pane scrolls.
            val twoPane = SurfWide.rail()
            Box(Modifier.layout { me, _ ->
                val r = window(); val p = v.coerceAtMost(1.03f)
                val ww = if (twoPane) lerp(from.width, r.width * SurfWide.PANE, p) else r.width
                val hh = lerp(from.height, if (twoPane) r.height else hero * (r.width / w), p)
                val pl = me.measure(Constraints.fixed(ww.roundToInt().coerceAtLeast(1), hh.roundToInt().coerceAtLeast(1)))
                layout(w.roundToInt(), h.roundToInt()) { pl.place((if (twoPane) lerp(from.left, r.left, p) else r.left).roundToInt(), r.top.roundToInt()) }
            }.graphicsLayer {
                val y = if (twoPane) 0f else if (list.firstVisibleItemIndex > 0) 900f * den else list.firstVisibleItemScrollOffset.toFloat()
                translationY = -y; alpha = if (y > size.height) 0f else 1f
                shape = if (twoPane) androidx.compose.foundation.shape.RoundedCornerShape(lerp(24f * den, 0f, v.coerceIn(0f, 1f))) else SurfCurve(v.coerceIn(0f, 1f)); clip = true
            }) {
                Box(Modifier.fillMaxSize().graphicsLayer { translationY = if (twoPane) 0f else (if (list.firstVisibleItemIndex > 0) 0 else list.firstVisibleItemScrollOffset) * 0.34f }) {
                    SurfArt(m, Modifier.fillMaxSize())
                    SurfArt(m, Modifier.fillMaxSize(), big = true)
                }
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = ((v - 0.35f) / 0.5f).coerceIn(0f, 1f) }.drawBehind {
                    drawRect(Brush.verticalGradient(0f to Color(0x59000000), 0.16f to Color.Transparent, 0.46f to Color.Transparent, 0.78f to Color(0xC206070A), 1f to Color(0xF206070A)))
                    if (twoPane) return@drawBehind
                    // A fine light along the curve.
                    val deep = 62f * den; val e = androidx.compose.ui.graphics.Path(); e.moveTo(0f, size.height - deep); e.quadraticBezierTo(size.width / 2, size.height + deep, size.width, size.height - deep)
                    drawPath(e, Brush.horizontalGradient(listOf(Color(0x59FFFFFF), Color(0x1FFFFFFF), Color(0x59FFFFFF))), style = androidx.compose.ui.graphics.drawscope.Stroke(1.6.dp.toPx()))
                })
            }
            Box(Modifier.fillMaxSize().graphicsLayer {
                val r = window(); val s = r.width / w
                scaleX = s; scaleY = s; transformOrigin = TransformOrigin(0f, 0f); translationX = r.left; translationY = r.top + (1f - v.coerceIn(0f, 1f)) * 70f * den
                alpha = ((v - 0.42f) / 0.5f).coerceIn(0f, 1f) * (1f - (pull.value / (300f * den)).coerceIn(0f, 0.6f))
            }) { CompositionLocalProvider(LocalSurfPage provides page) { content() } }
        }
    }
}
