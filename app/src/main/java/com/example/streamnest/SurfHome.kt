package com.example.streamnest

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.animation.togetherWith
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/*
 * Home in Surf UI (0.9.77): a hand of big pictures, the one in front lights the whole page, and everything below it opens out
 * of its own picture.
 */

/** Tap opens the film out of this picture, a hold lifts it out with its menu. */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.surfTap(m: Meta, onOpen: () -> Unit): Modifier = composed {
    val hold = LocalTitleHold.current
    val hap = LocalHapticFeedback.current
    val at = remember { arrayOf(Rect.Zero) }
    val den = LocalDensity.current.density
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val k by androidx.compose.animation.core.animateFloatAsState(if (down) 0.96f else 1f, surfSpring(0.26f, 0.62f), label = "tap")
    val far = remember { floatArrayOf(0f) }
    onGloballyPositioned { at[0] = it.boundsInRoot() }.graphicsLayer { scaleX = k; scaleY = k }
        // A quick swipe that ends on the picture is not a tap, also when the phone was busy and saw only its start and end.
        .pointerInput(Unit) { awaitEachGesture { val d = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); far[0] = 0f
            while (true) { val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == d.id } ?: break; far[0] = maxOf(far[0], (c.position - d.position).getDistance()); if (!c.pressed) break } } }
        .combinedClickable(src, null, onClick = { if (far[0] < 24.dp.value * den) { PosterOrigin.rect = at[0]; PosterOrigin.at = System.currentTimeMillis(); onOpen() } },
            onLongClick = if (hold == null) null else ({ hap.performHapticFeedback(HapticFeedbackType.LongPress); hold(m, at[0]) }))
}

/** A row leans a little while it runs, as if the pictures had weight. */
@Composable
private fun SurfLane(state: LazyListState = rememberLazyListState(), gap: Dp = 12.dp, start: Dp = 18.dp, content: androidx.compose.foundation.lazy.LazyListScope.(State<Float>) -> Unit) {
    val lean = if (SurfWide.weakNow) remember { mutableFloatStateOf(0f) } else rememberRowLean(state)   // weak tablets: no lean
    LazyRow(state = state, contentPadding = PaddingValues(start = start, end = 18.dp), horizontalArrangement = Arrangement.spacedBy(gap)) { content(lean) }
}

/** 0.9.81: like Music: a card rises into its place when it first shows, one after another, and turns a little while the row runs. */
private fun Modifier.leans(lean: State<Float>, state: LazyListState, index: Int): Modifier = composed { arrives(rememberArrive(state, index), lean) }
/** A title or a whole row on its way in while the page runs down. */
private fun Modifier.rises(late: Int = 0): Modifier = composed { arrives(rememberArrive(null, 0, late), rise = 22.dp) }
private object HomeSeen { var on = false }

@Composable
internal fun SurfPoster(m: Meta, modifier: Modifier, words: Boolean = true, onOpen: (Meta) -> Unit) {
    Column(modifier) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.69f).surfEdge(24.dp, 20.dp).surfTap(m) { onOpen(m) }.clip(RoundedCornerShape(24.dp)).border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(24.dp))) {
            SurfArt(m, Modifier.fillMaxSize())
        }
        if (words) {
            Text(m.name, Modifier.padding(start = 4.dp, end = 2.dp, top = 9.dp), fontSize = 14.5.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.1).sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = m.genres?.firstOrNull() ?: m.releaseInfo?.take(4) ?: if (m.type == "series") "Series" else "Film"
            Text(sub, Modifier.padding(start = 4.dp, top = 1.dp), fontSize = 13.sp, color = SurfSoft, maxLines = 1)
        }
    }
}

@Composable
internal fun SurfRow(list: List<Meta>, onOpen: (Meta) -> Unit, wide: Dp = 132.dp, state: LazyListState = rememberLazyListState()) {
    // Tablet look: 6 to 8 posters fit the width (SurfWide); the phone keeps its 132 dp.
    val tab = SurfWide.size(); val free = LocalConfiguration.current.screenWidthDp - (if (tab == 2) SurfWide.RAIL_SPACE.value else 0f) - 18f
    val w = if (tab == 0) wide else ((free - 12f * (if (tab == 2) 7.5f else 5.5f)) / (if (tab == 2) 7.5f else 5.5f)).dp
    SurfLane(state) { lean ->
        itemsIndexed(list, key = { i, m -> "$i${m.type}${m.id}" }, contentType = { _, _ -> "p" }) { i, m -> SurfPoster(m, Modifier.width(w).leans(lean, state, i), onOpen = onOpen) }
    }
}

/** The ten of today: a big outlined number that the picture stands in front of. */
@Composable
internal fun SurfTen(list: List<Meta>, state: LazyListState, onOpen: (Meta) -> Unit) = SurfLane(state, gap = 4.dp, start = 10.dp) { lean ->
    itemsIndexed(list, key = { _, m -> "n" + m.type + m.id }, contentType = { _, _ -> "n" }) { i, m ->
        val two = i >= 9
        Box(Modifier.width(if (two) 216.dp else 178.dp).height(194.dp).leans(lean, state, i)) {
            val st = TextStyle(fontSize = 124.sp, lineHeight = 124.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-10).sp)
            Box(Modifier.align(Alignment.BottomStart).offset(x = 2.dp, y = 18.dp)) {
                Text("${i + 1}", style = st.copy(color = Color(0xE6FFFFFF), drawStyle = Stroke(5f, join = StrokeJoin.Round)), softWrap = false)
                Text("${i + 1}", style = st.copy(color = SurfNight.copy(alpha = 0.86f)), softWrap = false)
            }
            SurfPoster(m, Modifier.align(Alignment.TopEnd).width(if (two) 124.dp else 132.dp), words = false, onOpen = onOpen)
        }
    }
}

// ───────────── the hand of pictures ─────────────

private class SurfFly(val item: DeckItem, val id: Long, x: Float, y: Float) { val x = Animatable(x); val y = Animatable(y) }

@Composable
private fun SurfDeck(vm: AppViewModel, items: List<DeckItem>, fan: Boolean, onScreen: State<Boolean>, onOpen: (Meta) -> Unit, onFront: (Meta) -> Unit) {
    val n = items.size
    if (n == 0) return
    val cfg = LocalConfiguration.current; val den = LocalDensity.current.density
    // Tablet look, lying: the fan gets a stage. Title, rating, story, Play and + stand on the left; on the right 7 cards,
    // each about 46 % of the height. Same springs, same swipe.
    val stage = fan && SurfWide.rail()
    val room = cfg.screenWidthDp - (if (stage) SurfWide.RAIL_SPACE.value else 0f)
    val wide = if (stage) cfg.screenHeightDp * 0.46f / 1.44f else minOf(cfg.screenWidthDp - (if (fan) 82f else 74f), cfg.screenHeightDp * 0.54f / 1.44f, 420f)
    val high = wide * 1.44f
    val side = if (stage) room * 0.42f + (room * 0.58f - wide) / 2f else (cfg.screenWidthDp - wide) / 2f
    var at by rememberSaveable(items.firstOrNull()?.meta?.id) { mutableIntStateOf(0) }
    val x = remember { Animatable(0f) }; val y = remember { Animatable(0f) }
    /** How far the ones behind have come forward (0..1 while the front one leaves; springs to 0 after the change). */
    val rise = remember { Animatable(0f) }
    /** Fan: which way it turns now (1 = the next one, -1 = the one before). */
    var way by remember { mutableIntStateOf(1) }
    val flies = remember { mutableStateListOf<SurfFly>() }
    var held by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val hap = LocalHapticFeedback.current
    val myList by vm.myList.collectAsStateWithLifecycle()
    val front = items[at.mod(n)]
    LaunchedEffect(front.meta.id) { onFront(front.meta); if (onScreen.value) LookAhead.peek(vm, front.meta, 1_500) }

    fun away(dir: Float, speed: Float) {
        val f = SurfFly(items[at.mod(n)], System.nanoTime(), x.value, y.value)
        if (n > 1) flies += f
        val r = rise.value - 1f
        way = if (fan && dir > 0f) -1 else 1
        at = (at + way).mod(n)
        scope.launch { x.snapTo(0f); y.snapTo(0f) }
        scope.launch { rise.snapTo(r); rise.animateTo(0f, surfSpring(0.5f, 0.8f)) }
        scope.launch { f.x.animateTo(dir * (cfg.screenWidthDp + 160f) * den, surfSpring(0.46f, 1f), speed); flies -= f }
    }
    LaunchedEffect(onScreen.value, held, at) { if (onScreen.value && !held && n > 1) { delay(6_500); away(-1f, 0f) } }

    Box(Modifier.fillMaxWidth().padding(top = if (fan) 20.dp else 46.dp).height((high + 6).dp).pointerInput(n) {
        val vt = VelocityTracker()
        detectHorizontalDragGestures(
            onDragStart = { held = true; vt.resetTracking(); scope.launch { x.stop() }; scope.launch { rise.stop() } },
            onDragEnd = {
                held = false
                val v = vt.calculateVelocity().x
                if (abs(x.value) > 92 * den || abs(v) > 620 * den) { hap.performHapticFeedback(HapticFeedbackType.TextHandleMove); away(sign(if (abs(v) > 620 * den) v else x.value), v) }
                else { scope.launch { x.animateTo(0f, surfSpring(0.46f, 0.74f), v) }; scope.launch { y.animateTo(0f, surfSpring(0.46f, 0.74f)) }; scope.launch { rise.animateTo(0f, surfSpring(0.5f, 0.8f)) } }
            },
            onDragCancel = { held = false; scope.launch { x.animateTo(0f, surfSpring(0.46f, 0.74f)) }; scope.launch { y.animateTo(0f, surfSpring(0.46f, 0.74f)) }; scope.launch { rise.animateTo(0f, surfSpring(0.5f, 0.8f)) } },
        ) { c, dx ->
            c.consume(); vt.addPosition(c.uptimeMillis, c.position)
            val to = x.value + dx; val lift = y.value + (c.position.y - c.previousPosition.y) * 0.2f
            if (fan) way = if (to > 0f) -1 else 1
            scope.launch { x.snapTo(to); y.snapTo(lift.coerceIn(-40 * den, 40 * den)); rise.snapTo(maxOf((abs(to) / (210 * den)).coerceIn(0f, 1f), rise.value.coerceAtMost(0f))) }
        }
    }) {
        @Composable fun card(it: DeckItem, depth: () -> Float, px: () -> Float, py: () -> Float, z: Float, k0: Int = 0) {
            Box(Modifier.zIndex(z).offset(x = side.dp).width(wide.dp).height(high.dp).graphicsLayer {
                if (fan) {
                    val r = if (k0 == 0 && px() != 0f && rise.value >= 0f) 0f else rise.value
                    fun p(i: Int, w: Int): Float { val a = fanAt(i, stage)[w]; val b = fanAt(if (r >= 0f) i - way else i + way, stage)[w]; return a + (b - a) * abs(r) }
                    translationX = px() + p(k0, 0) * density; translationY = py() + p(k0, 1) * density; rotationZ = p(k0, 2) + px() / (20f * density)
                    val s = p(k0, 3); scaleX = s; scaleY = s; alpha = p(k0, 4).coerceIn(0f, 1f)
                    return@graphicsLayer
                }
                val d = depth().coerceIn(-0.4f, 4f); val k = d.coerceIn(0f, 3f)
                translationX = px(); translationY = py() - k * 25.dp.toPx(); rotationZ = px() / (17f * density)
                val s = 1f - k * 0.065f - (d.coerceAtMost(0f) * 0.03f); scaleX = s; scaleY = s
                alpha = (3.3f - d).coerceIn(0f, 1f)
            }) { SurfCard(vm, it, it.meta.id in myList.mapTo(HashSet()) { l -> l.id }, z >= 20f, depth, px, bare = stage) { m -> held = true; scope.launch { delay(4_000); held = false }; onOpen(m) }   // the hand stands still while a film opens out of it
             }
        }
        if (fan) for (k in if (stage) listOf(-3, 3, -2, 2, -1, 1, 0) else listOf(-2, 2, -1, 1, 0)) {
            // Few films: one picture never stands in two places.
            if (k != 0 && (abs(k) * 2 > n || (abs(k) * 2 == n && k < 0))) continue
            val i = (at + k).mod(n)
            key(items[i].meta.id + items[i].meta.type) { card(items[i], { 0f }, { if (k == 0) x.value else 0f }, { if (k == 0) y.value else 0f }, if (k == 0) 20f else 12f - abs(k), k) }
        } else for (k in minOf(n - 1, 3) downTo 0) {
            val i = (at + k).mod(n)
            key(items[i].meta.id + items[i].meta.type) { card(items[i], { k - rise.value }, { if (k == 0) x.value else 0f }, { if (k == 0) y.value else 0f }, 20f - k) }
        }
        flies.forEach { f -> key(f.id) { card(f.item, { 0f }, { f.x.value }, { f.y.value }, 40f) } }
        if (stage) SurfStage(vm, front.meta, front.meta.id in myList.mapTo(HashSet()) { l -> l.id }, Modifier.width((room * 0.42f).dp).height(high.dp).padding(start = 32.dp, end = 8.dp)) { m -> held = true; scope.launch { delay(4_000); held = false }; onOpen(m) }
    }
}

/** Tablet look: the front film's words beside the fan; they change with the same spring when the fan turns. */
@Composable
private fun SurfStage(vm: AppViewModel, m: Meta, inList: Boolean, modifier: Modifier, onOpen: (Meta) -> Unit) {
    androidx.compose.animation.AnimatedContent(m, modifier, transitionSpec = {
        (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220, 60)) + androidx.compose.animation.slideInVertically(surfSpring(0.46f, 0.86f)) { it / 10 })
            .togetherWith(androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(140)))
    }, contentKey = { it.id + it.type }, label = "surfStage") { f ->
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            val big = if (f.name.length > 26) 34.sp else if (f.name.length > 16) 40.sp else 46.sp
            Text(f.name, fontSize = big, lineHeight = big * 1.04f, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.4).sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            SurfFacts(f, Modifier.padding(top = 12.dp))
            f.description?.takeIf { it.isNotBlank() }?.let { Text(it, Modifier.padding(top = 14.dp).widthIn(max = SurfWide.TEXT), fontSize = 16.sp, lineHeight = 23.sp, color = Color(0xCCFFFFFF), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                SurfPill("Play", Icons.Default.PlayArrow, Modifier.width(180.dp)) { pendingDetailPlay.value = f.id; onOpen(f) }
                SurfRound(if (inList) Icons.Default.Check else Icons.Default.Add, if (inList) "Take off my list" else "Add to my list", on = inList) { vm.toggleList(f) }
            }
        }
    }
}

/** The fan: x, y, turn, size, seen. */
private val FanFront = floatArrayOf(0f, 0f, 0f, 1f, 1f); private val FanRight = floatArrayOf(34f, 5f, 5f, 0.92f, 1f); private val FanLeft = floatArrayOf(-34f, 5f, -5f, 0.92f, 1f); private val FanGone = floatArrayOf(0f, 4f, 0f, 0.86f, 0f)
private fun fanAt(i: Int, stage: Boolean = false) = if (stage) when (if (SurfWide.weakNow && (i >= 3 || i <= -3)) 99 else i) { 0 -> FanFront; 1 -> FanRight2; -1 -> FanLeft2; 2 -> FanRight3; -2 -> FanLeft3; 3 -> FanRight4; -3 -> FanLeft4; else -> FanGone }
    else when (i) { 0 -> FanFront; 1 -> FanRight; -1 -> FanLeft; else -> FanGone }
/** The fan on a tablet's stage: 7 cards, wider apart. */
private val FanRight2 = floatArrayOf(70f, 8f, 6f, 0.92f, 1f); private val FanLeft2 = floatArrayOf(-70f, 8f, -6f, 0.92f, 1f)
private val FanRight3 = floatArrayOf(132f, 22f, 11f, 0.84f, 1f); private val FanLeft3 = floatArrayOf(-132f, 22f, -11f, 0.84f, 1f)
private val FanRight4 = floatArrayOf(186f, 42f, 16f, 0.76f, 0.9f); private val FanLeft4 = floatArrayOf(-186f, 42f, -16f, 0.76f, 0.9f)

@Composable
private fun SurfCard(vm: AppViewModel, item: DeckItem, inList: Boolean, front: Boolean, depth: () -> Float, px: () -> Float, bare: Boolean = false, onOpen: (Meta) -> Unit) {
    val m = item.meta
    Box(Modifier.fillMaxSize().then(if (front) Modifier.surfEdge(34.dp, 30.dp).surfTap(m) { onOpen(m) } else Modifier).clip(RoundedCornerShape(34.dp)).background(SurfNight)) {
        SurfArt(m, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.08f; scaleY = 1.08f; translationX = -px() * 0.08f })
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.42f to Color.Transparent, 1f to Color(0xEB000000))).border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(34.dp)))
        val why = when { item.catalog == AIDEN_PICK -> "Picked for you"; m.releaseInfo?.take(4) == java.util.Calendar.getInstance().get(java.util.Calendar.YEAR).toString() -> "New this year"; item.catalog.isNotBlank() -> Brand.clean(rowName(item.catalog) ?: item.catalog); else -> "For you" }
        if (front) Box(Modifier.padding(16.dp).height(32.dp).clip(CircleShape).background(Color(0x8C0A080B)).padding(horizontal = 13.dp), Alignment.Center) { Text(why, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1) }
        if (!bare) Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
            val big = if (m.name.length > 26) 25.sp else if (m.name.length > 16) 29.sp else 33.sp
            Text(m.name, fontSize = big, lineHeight = big * 1.04f, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.2).sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            SurfFacts(m, Modifier.padding(top = 9.dp, bottom = 16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                SurfPill("Play", Icons.Default.PlayArrow, Modifier.weight(1f)) { pendingDetailPlay.value = m.id; onOpen(m) }
                SurfRound(if (inList) Icons.Default.Check else Icons.Default.Add, if (inList) "Take off my list" else "Add to my list", on = inList) { vm.toggleList(m) }
            }
        }
        // The ones behind stand in the shade.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = (depth() * 0.2f).coerceIn(0f, 0.7f) }.background(SurfNight))
    }
}

// ───────────── the page ─────────────

/** IMDb's number and what kind of film it is; both are looked up when the list came without them. */
@Composable
internal fun SurfFacts(m: Meta, modifier: Modifier = Modifier) {
    var full by remember(m.id) { mutableStateOf(m) }
    LaunchedEffect(m.id) { if ((m.imdbRating.isNullOrBlank() || m.genres.isNullOrEmpty()) && m.id.startsWith("tt")) SurfKnown.of(m)?.let { full = it } }
    val r = full.imdbRating?.toFloatOrNull()?.takeIf { it > 0f }
    Row(modifier.height(26.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        if (r != null) Text("IMDb " + "%.1f".format(java.util.Locale.ENGLISH, r), Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFFF5C518)).padding(horizontal = 8.dp, vertical = 3.dp), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = SurfInk, maxLines = 1)
        full.genres.orEmpty().take(2).ifEmpty { listOf(if (m.type == "series") "Series" else "Film") }.forEach { g ->
            Text(g, Modifier.weight(1f, fill = false).clip(RoundedCornerShape(12.dp)).background(Color(0x33FFFFFF)).padding(horizontal = 10.dp, vertical = 3.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A film's full card, asked for once. */
internal object SurfKnown {
    private val map = java.util.concurrent.ConcurrentHashMap<String, Meta>()
    suspend fun of(m: Meta): Meta? = map[m.id] ?: (Public.vm?.let { vm -> runCatching { vm.fullMeta(m) }.getOrNull() })?.let { f -> f.copy(genres = f.genres?.ifEmpty { null } ?: m.genres).also { map[m.id] = it } }
}

internal class SurfShelf(val key: String, val title: String, val why: String?, val style: String, val shelf: Shelf)

@Composable
internal fun SurfHome(
    vm: AppViewModel, list: LazyListState, deck: List<DeckItem>, rows: List<SurfShelf>, loading: Boolean, progress: List<Progress>, cwTitle: String,
    filter: String?, onFilter: (String?) -> Unit, onOpen: (Meta) -> Unit, onAll: () -> Unit, cw: @Composable (Progress) -> Unit, bell: @Composable () -> Unit, downloads: @Composable () -> Unit,
    collections: (@Composable () -> Unit)?,
) {
    val top = rememberSurfTop(list)
    var frontMeta by remember { mutableStateOf<Meta?>(null) }
    val light = rememberSurfLight(frontMeta?.let { TmdbPosters.fallback(it) ?: it.poster })
    LaunchedEffect(light) { Liquid.tint.value = light }
    val onScreen = remember(list) { derivedStateOf { list.layoutInfo.visibleItemsInfo.any { it.key == "deck" && it.offset + it.size / 2 > 0 } } }
    val myList by vm.myList.collectAsStateWithLifecycle()
    val texts by vm.texts.collectAsStateWithLifecycle()
    val fan = (texts["surfCards"] ?: "fan") != "stack"
    val picsCtx = androidx.compose.ui.platform.LocalContext.current
    // What the opening shows next time.
    LaunchedEffect(deck) { OpenPics.save(picsCtx, FamApp.MAIN.key, deck.mapNotNull { TmdbPosters.fallback(it.meta) ?: it.meta.poster }.distinct()) }
    val den = LocalDensity.current.density
    val bar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // Coming back from a film: everything simply stands there, nothing arrives again.
    val still = remember { Still(HomeSeen.on) }
    LaunchedEffect(Unit) { HomeSeen.on = true; delay(1_200); still.on = false }
    CompositionLocalProvider(LocalStill provides still) { Box(Modifier.fillMaxSize()) {
        SurfRoom(light, up = { (if (list.firstVisibleItemIndex > 1) 700f * den else list.firstVisibleItemScrollOffset.toFloat()).coerceAtMost(700f * den) * 0.35f })
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(top = bar + 62.dp, bottom = 180.dp)) {
            item(key = "chips") {
                val names = listOf("For you" to null, "Films" to "movie", "Series" to "series", "New" to "new", "My list" to "list")
                LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(names, key = { it.first }) { (t, k) ->
                        val on = filter == k
                        val a by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, surfSpring(0.3f), label = "chip")
                        Box(Modifier.height(38.dp).press(0.93f) { onFilter(k) }.clip(CircleShape).background(androidx.compose.ui.graphics.lerp(Color(0x24FFFFFF), Color.White, a)).padding(horizontal = 17.dp), Alignment.Center) {
                            Text(t, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = androidx.compose.ui.graphics.lerp(Color.White, SurfInk, a))
                        }
                    }
                }
            }
            if (filter == "list") {
                if (myList.isEmpty()) item(key = "none") { Text("Nothing here yet. Tap + on a film to keep it.", Modifier.padding(horizontal = 18.dp, vertical = 40.dp), fontSize = 15.sp, color = SurfSoft) }
                else { item(key = "lt") { Box(Modifier.rises()) { SurfHead("My list", "${myList.size} titles") } }; surfGrid(myList, "l", onOpen = onOpen) }
                return@LazyColumn
            }
            if (rows.isEmpty() && deck.isEmpty()) item(key = "empty") {
                Box(Modifier.fillMaxWidth().height(420.dp), Alignment.Center) { if (loading) CircularProgressIndicator(color = Color.White) else Text(t("emptyMsg"), Modifier.padding(32.dp), color = Color.White) }
            }
            if (deck.isNotEmpty()) item(key = "deck") { key(filter, fan) { SurfDeck(vm, deck, fan, onScreen, onOpen) { frontMeta = it } } }
            if (progress.isNotEmpty() && filter == null) {
                item(key = "cwT") { Box(Modifier.rises()) { SurfHead(cwTitle, action = "See all", onAction = onAll) } }
                item(key = "cwR") { val run = rememberLazyListState(); SurfLane(run) { lean -> itemsIndexed(progress.take(30), key = { _, it -> it.key }) { n, p -> Box(Modifier.animateItem().leans(lean, run, n)) { cw(p) } } } }
            }
            rows.forEachIndexed { i, r ->
                if (i == 2 && filter == null && collections != null) item(key = "cols") { collections() }
                item(key = r.key, contentType = "row") {
                    Column {
                        Box(Modifier.rises()) { SurfHead(r.title, r.why) }
                        when (r.style) {
                            "numbered" -> NumberedRow(r.shelf.items, onOpen, rowKey = r.shelf.title, surf = true)
                            "landscape" -> Box(Modifier.rises(60)) { LandscapeRow(r.shelf.items, onOpen) }
                            "addon" -> Box(Modifier.rises(60)) { ShelfRow(r.shelf.items, onOpen) }
                            else -> SurfRow(r.shelf.items, onOpen)
                        }
                    }
                }
            }
        }
        SurfTop({ top.value }, title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Always the brand's own letters, never the phone's font.
                Row(Modifier.height(46.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(Color(0xE626262D), Color(0xE6141418)))).border(1.dp, Color(0x33FFFFFF), CircleShape).surfShine().padding(start = 8.dp, end = 17.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppLogo(vm, 36.dp)
                    val name = t("appName")
                    if (name == Brand.NAME) SurfOwnName(23.sp, Modifier.padding(start = 8.dp))
                    else Text(name, Modifier.padding(start = 8.dp), fontSize = 23.sp, fontFamily = BrandFont, fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp, color = Color.White, maxLines = 1)
                }
            }
        }) { downloads(); Spacer(Modifier.width(10.dp)); bell() }
    } }
}

/** A light runs over the name now and then. */
private fun Modifier.surfShine(): Modifier = composed {
    val k = remember { Animatable(0f) }
    LaunchedEffect(Unit) { while (true) { delay(6_000); k.snapTo(0f); k.animateTo(1f, androidx.compose.animation.core.tween(1_300)) } }
    drawWithContent { drawContent(); val v = k.value; if (v > 0f && v < 1f) { val w = 46.dp.toPx(); val x = -w * 2 + (size.width + w * 4) * v
        drawRect(Brush.linearGradient(listOf(Color.Transparent, Color(0x42FFFFFF), Color.Transparent), Offset(x, 0f), Offset(x + w, size.height * 0.3f))) } }
}

/** Three pictures in a line, as lines of a list. */
internal fun androidx.compose.foundation.lazy.LazyListScope.surfGrid(list: List<Meta>, k: String, cols: Int = SurfWide.gridCols.intValue, onOpen: (Meta) -> Unit) {
    val lines = list.distinctBy { it.type + it.id }.chunked(cols)
    itemsIndexed(lines, key = { i, l -> "$k$i${l.first().id}" }, contentType = { _, _ -> "g" }) { _, l ->
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            l.forEachIndexed { k, m -> SurfPoster(m, Modifier.weight(1f).rises(k * 60), onOpen = onOpen) }
            repeat(cols - l.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** A title you started, in Surf UI (the picture, the time that is left, a white play button). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SurfGoOn(img: String?, title: String, left: String, frac: Float, tag: String?, onClick: () -> Unit, onHold: () -> Unit) {
    val hap = LocalHapticFeedback.current
    Column(Modifier.width(246.dp)) {
        Box(Modifier.fillMaxWidth().height(140.dp).surfEdge(26.dp, 22.dp).clip(RoundedCornerShape(26.dp)).background(Surface1).border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(26.dp))
            .combinedClickable(remember { MutableInteractionSource() }, null, onClick = onClick, onLongClick = { hap.performHapticFeedback(HapticFeedbackType.LongPress); onHold() })) {
            AsyncImage(img, title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xB3000000))))
            if (tag != null) Box(Modifier.padding(12.dp).height(26.dp).clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 10.dp), Alignment.Center) { Text(tag, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color.White) }
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 26.dp).size(42.dp).clip(CircleShape).background(Color.White), Alignment.Center) { Icon(Icons.Default.PlayArrow, "Play", Modifier.size(25.dp), tint = SurfInk) }
            if (frac > 0f) Box(Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = 12.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Color(0x4DFFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(frac).clip(CircleShape).background(SurfRed)) }
        }
        Text(title, Modifier.padding(start = 4.dp, top = 9.dp), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(left, Modifier.padding(start = 4.dp, top = 1.dp), fontSize = 13.sp, color = SurfSoft, maxLines = 1)
    }
}
