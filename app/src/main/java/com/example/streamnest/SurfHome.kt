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
    val lean = rememberRowLean(state)
    LazyRow(state = state, contentPadding = PaddingValues(start = start, end = 18.dp), horizontalArrangement = Arrangement.spacedBy(gap)) { content(lean) }
}

private fun Modifier.leans(lean: State<Float>): Modifier = graphicsLayer { val v = lean.value; rotationZ = v * 1.6f; val s = 1f - abs(v) * 0.035f; scaleX = s; scaleY = s }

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
internal fun SurfRow(list: List<Meta>, onOpen: (Meta) -> Unit, wide: Dp = 132.dp) = SurfLane { lean ->
    itemsIndexed(list, key = { i, m -> "$i${m.type}${m.id}" }, contentType = { _, _ -> "p" }) { _, m -> SurfPoster(m, Modifier.width(wide).leans(lean), onOpen = onOpen) }
}

/** The ten of today: a big outlined number that the picture stands in front of. */
@Composable
internal fun SurfTen(list: List<Meta>, state: LazyListState, onOpen: (Meta) -> Unit) = SurfLane(state, gap = 4.dp, start = 10.dp) { lean ->
    itemsIndexed(list, key = { _, m -> "n" + m.type + m.id }, contentType = { _, _ -> "n" }) { i, m ->
        val two = i >= 9
        Box(Modifier.width(if (two) 216.dp else 178.dp).height(194.dp).leans(lean)) {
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
private fun SurfDeck(vm: AppViewModel, items: List<DeckItem>, onScreen: State<Boolean>, onOpen: (Meta) -> Unit, onFront: (Meta) -> Unit) {
    val n = items.size
    if (n == 0) return
    val cfg = LocalConfiguration.current; val den = LocalDensity.current.density
    val wide = minOf(cfg.screenWidthDp - 74f, cfg.screenHeightDp * 0.54f / 1.44f, 420f)
    val high = wide * 1.44f
    val side = (cfg.screenWidthDp - wide) / 2f
    var at by rememberSaveable(items.firstOrNull()?.meta?.id) { mutableIntStateOf(0) }
    val x = remember { Animatable(0f) }; val y = remember { Animatable(0f) }
    /** How far the ones behind have come forward (0..1 while the front one leaves; springs to 0 after the change). */
    val rise = remember { Animatable(0f) }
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
        at = (at + 1).mod(n)
        scope.launch { x.snapTo(0f); y.snapTo(0f) }
        scope.launch { rise.snapTo(r); rise.animateTo(0f, surfSpring(0.5f, 0.8f)) }
        scope.launch { f.x.animateTo(dir * (cfg.screenWidthDp + 160f) * den, surfSpring(0.46f, 1f), speed); flies -= f }
    }
    LaunchedEffect(onScreen.value, held, at) { if (onScreen.value && !held && n > 1) { delay(6_500); away(-1f, 0f) } }

    Box(Modifier.fillMaxWidth().padding(top = 46.dp).height((high + 6).dp).pointerInput(n) {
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
            scope.launch { x.snapTo(to); y.snapTo(lift.coerceIn(-40 * den, 40 * den)); rise.snapTo(maxOf((abs(to) / (210 * den)).coerceIn(0f, 1f), rise.value.coerceAtMost(0f))) }
        }
    }) {
        @Composable fun card(it: DeckItem, depth: () -> Float, px: () -> Float, py: () -> Float, z: Float) {
            Box(Modifier.zIndex(z).offset(x = side.dp).width(wide.dp).height(high.dp).graphicsLayer {
                val d = depth().coerceIn(-0.4f, 4f); val k = d.coerceIn(0f, 3f)
                translationX = px(); translationY = py() - k * 25.dp.toPx(); rotationZ = px() / (17f * density)
                val s = 1f - k * 0.065f - (d.coerceAtMost(0f) * 0.03f); scaleX = s; scaleY = s
                alpha = (3.3f - d).coerceIn(0f, 1f)
            }) { SurfCard(vm, it, it.meta.id in myList.mapTo(HashSet()) { l -> l.id }, z >= 20f, depth, px) { m -> held = true; scope.launch { delay(4_000); held = false }; onOpen(m) }   // the hand stands still while a film opens out of it
             }
        }
        for (k in minOf(n - 1, 3) downTo 0) {
            val i = (at + k).mod(n)
            key(items[i].meta.id + items[i].meta.type) { card(items[i], { k - rise.value }, { if (k == 0) x.value else 0f }, { if (k == 0) y.value else 0f }, 20f - k) }
        }
        flies.forEach { f -> key(f.id) { card(f.item, { 0f }, { f.x.value }, { f.y.value }, 40f) } }
    }
}

@Composable
private fun SurfCard(vm: AppViewModel, item: DeckItem, inList: Boolean, front: Boolean, depth: () -> Float, px: () -> Float, onOpen: (Meta) -> Unit) {
    val m = item.meta
    Box(Modifier.fillMaxSize().then(if (front) Modifier.surfEdge(34.dp, 30.dp).surfTap(m) { onOpen(m) } else Modifier).clip(RoundedCornerShape(34.dp)).background(SurfNight)) {
        SurfArt(m, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.08f; scaleY = 1.08f; translationX = -px() * 0.08f })
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.42f to Color.Transparent, 1f to Color(0xEB000000))).border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(34.dp)))
        val why = when { item.catalog == AIDEN_PICK -> "Picked for you"; m.releaseInfo?.take(4) == java.util.Calendar.getInstance().get(java.util.Calendar.YEAR).toString() -> "New this year"; item.catalog.isNotBlank() -> rowName(item.catalog) ?: item.catalog; else -> "For you" }
        Box(Modifier.padding(16.dp).height(32.dp).clip(CircleShape).background(Color(0x8C0A080B)).padding(horizontal = 13.dp), Alignment.Center) { Text(why, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1) }
        Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
            val big = if (m.name.length > 26) 25.sp else if (m.name.length > 16) 29.sp else 33.sp
            Text(m.name, fontSize = big, lineHeight = big * 1.04f, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.2).sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text((listOfNotNull(m.releaseInfo?.take(4)) + m.genres.orEmpty().take(2)).joinToString(" · ").ifBlank { if (m.type == "series") "Series" else "Film" }, Modifier.padding(top = 6.dp, bottom = 15.dp), fontSize = 13.5.sp, color = Color(0xD4FFFFFF), maxLines = 1)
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
    val den = LocalDensity.current.density
    val bar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxSize()) {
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
                else { item(key = "lt") { SurfHead("My list", "${myList.size} titles") }; surfGrid(myList, "l", onOpen) }
                return@LazyColumn
            }
            if (rows.isEmpty() && deck.isEmpty()) item(key = "empty") {
                Box(Modifier.fillMaxWidth().height(420.dp), Alignment.Center) { if (loading) CircularProgressIndicator(color = Color.White) else Text(t("emptyMsg"), Modifier.padding(32.dp), color = Color.White) }
            }
            if (deck.isNotEmpty()) item(key = "deck") { key(filter) { SurfDeck(vm, deck, onScreen, onOpen) { frontMeta = it } } }
            if (progress.isNotEmpty() && filter == null) {
                item(key = "cwT") { SurfHead(cwTitle, action = "See all", onAction = onAll) }
                item(key = "cwR") { SurfLane { lean -> items(progress.take(30), key = { it.key }) { p -> Box(Modifier.animateItem().leans(lean)) { cw(p) } } } }
            }
            rows.forEachIndexed { i, r ->
                if (i == 2 && filter == null && collections != null) item(key = "cols") { collections() }
                item(key = r.key, contentType = "row") {
                    Column {
                        SurfHead(r.title, r.why)
                        when (r.style) {
                            "numbered" -> NumberedRow(r.shelf.items, onOpen, rowKey = r.shelf.title, surf = true)
                            "landscape" -> LandscapeRow(r.shelf.items, onOpen)
                            "addon" -> ShelfRow(r.shelf.items, onOpen)
                            else -> SurfRow(r.shelf.items, onOpen)
                        }
                    }
                }
            }
        }
        SurfTop({ top.value }, title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppLogo(vm, 34.dp)
                val name = t("appName")
                Text(androidx.compose.ui.text.buildAnnotatedString {
                    val i = name.indexOfFirst { it == 'X' }
                    append(name); if (i >= 0) addStyle(androidx.compose.ui.text.SpanStyle(color = Color(0xFFFF3B46), fontWeight = FontWeight.ExtraBold), i, i + 1)
                }, Modifier.padding(start = 10.dp), fontSize = 29.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.2).sp, color = Color.White, maxLines = 1)
            }
        }) { downloads(); Spacer(Modifier.width(10.dp)); bell() }
    }
}

/** Three pictures in a line, as lines of a list. */
internal fun androidx.compose.foundation.lazy.LazyListScope.surfGrid(list: List<Meta>, k: String, onOpen: (Meta) -> Unit) {
    val lines = list.distinctBy { it.type + it.id }.chunked(3)
    itemsIndexed(lines, key = { i, l -> "$k$i${l.first().id}" }, contentType = { _, _ -> "g" }) { _, l ->
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            l.forEach { m -> SurfPoster(m, Modifier.weight(1f), onOpen = onOpen) }
            repeat(3 - l.size) { Spacer(Modifier.weight(1f)) }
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
