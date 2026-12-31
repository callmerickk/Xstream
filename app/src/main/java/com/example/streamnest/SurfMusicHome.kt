package com.example.streamnest

// Xstream Music's Home, Explore and Library in Surf UI (approved 30 Dec 2026), and how every row of cards moves: a card that
// comes in from the side rises into its place and gets sharp, its words follow a moment later, the row settles on a card and
// leans a little with the speed of the finger.

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

private val Soft = Color(0xB3FFFFFF)
private val Night = Color(0xFF0A080B)
private val Tint = Color(0xFF2B2026)

// ───────────── how rows move ─────────────

/** Speed of a row under the finger, -1..1, smoothed; it springs back to 0 when the row stops. */
@Composable
internal fun rememberRowLean(state: LazyListState): State<Float> {
    val v = remember { Animatable(0f) }
    val den = androidx.compose.ui.platform.LocalDensity.current.density
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { on ->
            if (!on) { launch { v.animateTo(0f, surfSpring(0.42f, 0.6f)) }; return@collect }
            var i0 = state.firstVisibleItemIndex; var o0 = state.firstVisibleItemScrollOffset; var smooth = v.value
            while (state.isScrollInProgress) {
                withFrameNanos { }
                val i = state.firstVisibleItemIndex; val o = state.firstVisibleItemScrollOffset
                val step = if (i == i0) (o - o0).toFloat() else (if (i > i0) 1f else -1f) * 14f * den
                i0 = i; o0 = o
                smooth += ((step / (26f * den)).coerceIn(-1f, 1f) - smooth) * 0.22f
                v.snapTo(smooth)
            }
        }
    }
    return v.asState()
}

/** 0.9.78: coming back to a page that is whole already: its cards are simply there, nothing arrives again. */
internal class Still(var on: Boolean)
internal val LocalStill = staticCompositionLocalOf<Still?> { null }

/** 0 → 1 once item [index] of [state] really shows. Cards that are there together arrive one after another. */
@Composable
internal fun rememberArrive(state: LazyListState?, index: Int, late: Int = 0): State<Float> {
    val still = LocalStill.current
    val a = remember { Animatable(if (still?.on == true) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (a.value == 1f) return@LaunchedEffect
        if (state != null) {
            snapshotFlow { state.layoutInfo.visibleItemsInfo.any { it.index == index } }.first { it }
            if (!state.isScrollInProgress) delay((index - state.firstVisibleItemIndex).coerceIn(0, 5) * 55L)
        }
        if (late > 0) delay(late.toLong())
        a.animateTo(1f, surfSpring(0.62f, 0.9f))
    }
    return a.asState()
}

/** A card's way in: fades, rises 26 dp and gets sharp. */
internal fun Modifier.arrives(a: State<Float>, lean: State<Float>? = null, blur: Boolean = false, rise: Dp = 26.dp): Modifier = graphicsLayer {
    val v = a.value; val l = lean?.value ?: 0f
    alpha = v.coerceIn(0f, 1f); translationY = (1f - v) * rise.toPx()
    val s = 0.94f + 0.06f * v
    scaleX = s * (1f + 0.03f * abs(l)); scaleY = s
    rotationY = -7f * l; rotationZ = -0.9f * l; cameraDistance = 16f * density
    renderEffect = if (blur && v < 0.97f) ((1f - v) * 9.dp.toPx()).let { if (it > 0.5f) BlurEffect(it, it, TileMode.Decal) else null } else null
}

/** The same way in for rows drawn by other pages (artist, search); nothing changes outside Surf UI. */
internal fun Modifier.surfIn(state: LazyListState, index: Int): Modifier = composed {
    if (!LocalSurf.current) this else arrives(rememberArrive(state, index), rememberRowLean(state))
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.held(shape: Shape? = null, onLong: () -> Unit, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val k by androidx.compose.animation.core.animateFloatAsState(if (down) 0.955f else 1f, surfSpring(0.28f, 0.62f), label = "held")
    graphicsLayer { scaleX = k; scaleY = k }.then(if (shape != null) Modifier.clip(shape) else Modifier).combinedClickable(src, null, onClick = onClick, onLongClick = onLong)
}

/** A row of cards that settles on a card. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun <T> CardRow(items: List<T>, key: (Int, T) -> Any, gap: Dp = 14.dp, card: @Composable (Int, T, State<Float>, State<Float>, State<Float>) -> Unit) {
    val state = rememberLazyListState()
    val lean = rememberRowLean(state)
    LazyRow(state = state, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(gap), flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Start)) {
        itemsIndexed(items, key = key) { i, it -> card(i, it, rememberArrive(state, i), rememberArrive(state, i, 130), lean) }
    }
}

// ───────────── sections ─────────────

/** What "See all" shows, and the button it grew out of. */
internal class SeeAll { var title by mutableStateOf(""); var items by mutableStateOf<List<YtmItem>>(emptyList()); var from by mutableStateOf<Rect?>(null); var open by mutableStateOf(false) }
internal val LocalSeeAll = staticCompositionLocalOf<SeeAll?> { null }

@Composable
private fun Title(text: String, small: String?, items: List<YtmItem>, play: Boolean) {
    val ctx = LocalContext.current
    val all = LocalSeeAll.current
    val songs = remember(items) { items.filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO } }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 26.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            if (!small.isNullOrBlank()) Text(small, fontSize = 12.5.sp, lineHeight = 16.sp, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(text, fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White)
        }
        if (play && songs.size >= 3) Box(Modifier.padding(end = 8.dp).size(34.dp).press(0.86f) { MusicPlayer.playList(ctx, songs, 0, text) }.clip(CircleShape).background(Color(0x1FFFFFFF)), Alignment.Center) { Icon(Icons.Default.PlayArrow, "Play $text", Modifier.size(20.dp), tint = Color.White) }
        if (all != null && items.size > 4) {
            var r by remember { mutableStateOf<Rect?>(null) }
            Box(Modifier.height(34.dp).onGloballyPositioned { r = it.boundsInRoot() }.press(0.92f) { all.title = text; all.items = items; all.from = r; all.open = true }.clip(CircleShape).background(Color(0x1FFFFFFF)).padding(horizontal = 14.dp), Alignment.Center) {
                Text("See all", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

/** One card: picture and two lines. */
@Composable
private fun Card(item: YtmItem, w: Dp, h: Dp, a: State<Float>, words: State<Float>, lean: State<Float>, blur: Boolean, number: Int? = null, onLong: () -> Unit, onClick: () -> Unit) {
    val shape = if (item.kind == YtmKind.ARTIST) CircleShape else RoundedCornerShape(20.dp)
    val mid = item.kind == YtmKind.ARTIST
    Column(Modifier.width(w).held(null, onLong, onClick)) {
        Box(Modifier.size(w, h).arrives(a, lean, blur)) {
            Box(Modifier.fillMaxSize().clip(shape)) {
                if (item.kind == YtmKind.PLAYLIST && (item.id.startsWith("VLPL") || item.id.startsWith("PL"))) MusicBits.Mosaic(item, Modifier.fillMaxSize())
                else SurfCover(item.coverUrl(), item.title, item.subtitle.substringBefore(" • "), shadeOf(item.title), Modifier.fillMaxSize(), px = 544, wide = w > h)
                if (number != null) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xB3000000))))
            }
            Box(Modifier.fillMaxSize().border(1.dp, Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x0AFFFFFF))), shape))
            if (number != null) Text("$number", Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 2.dp), fontSize = 46.sp, lineHeight = 50.sp, fontWeight = FontWeight.Black, color = Color.White)
        }
        Column(Modifier.fillMaxWidth().padding(top = 9.dp).arrives(words, rise = 14.dp), horizontalAlignment = if (mid) Alignment.CenterHorizontally else Alignment.Start) {
            Text(item.title, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = if (mid) 1 else 2, overflow = TextOverflow.Ellipsis, color = Color.White, textAlign = if (mid) TextAlign.Center else TextAlign.Start)
            if (!mid && item.subtitle.isNotBlank()) Text(item.subtitle, fontSize = 12.5.sp, lineHeight = 17.sp, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 0.9.81: Home's sections in the owner's order are big posters scrolling to the right, whatever their kind: this size. */
internal class Poster(val w: Dp, val h: Dp = w, val numbers: Boolean = false)
private val Square = Poster(156.dp)
private val Wide = Poster(252.dp, 158.dp)
private val Mid = Poster(204.dp)
private val Numbered = Poster(156.dp, numbers = true)

/** A shelf of Home, Explore, an artist or Related, in Surf UI's look. */
@Composable
internal fun SurfShelf(shelf: YtmShelf, nav: MusicNav, currentId: String?, open: ((YtmItem) -> Unit)? = null, poster: Poster? = null) {
    if (shelf.items.isEmpty()) return
    val ctx = LocalContext.current
    val blur = remember { android.os.Build.VERSION.SDK_INT >= 31 && !MusicPerf.lightGlass(ctx) }
    val songs = remember(shelf) { shelf.items.count { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO } }
    val ranked = if (poster != null) poster.numbers else shelf.style == YtmStyle.RANKED
    val listLike = poster == null && (shelf.style == YtmStyle.QUICK_PICKS || (ranked && songs == shelf.items.size && songs > 10) || (shelf.style == YtmStyle.LIST && songs >= 4))
    val here = rememberArrive(null, 0)
    Column {
        Box(Modifier.arrives(here, rise = 18.dp)) { Title(shelf.title, shelf.strapline, shelf.items, listLike) }
        if (listLike) {
            val w = LocalConfiguration.current.screenWidthDp.coerceAtMost(520).dp * 0.86f
            CardRow(shelf.items.chunked(4), { i, l -> "$i${l[0].id}" }, 6.dp) { c, col, a, _, lean ->
                Column(Modifier.width(w).arrives(a, lean, false)) {
                    col.forEachIndexed { r, it -> LineRow(it, it.id == currentId, if (ranked) c * 4 + r + 1 else null, { nav.menu(it) }) { open?.invoke(it) ?: nav.open(it, shelf.items, null) } }
                }
            }
        } else CardRow(shelf.items, { i, it -> "$i${it.id}" }) { i, it, a, words, lean ->
            val wide = it.kind == YtmKind.VIDEO || shelf.style == YtmStyle.WIDE_VIDEO_CAROUSEL
            val big = shelf.style == YtmStyle.BIG_DISCOVER || shelf.style == YtmStyle.COMMUNITY_PLAYLIST
            val w = when { poster != null -> poster.w; big -> 236.dp; wide -> 252.dp; it.kind == YtmKind.ARTIST -> 124.dp; else -> 154.dp }
            val h = when { poster != null -> poster.h; big -> 236.dp; wide -> 142.dp; it.kind == YtmKind.ARTIST -> 124.dp; else -> 154.dp }
            Card(it, w, h, a, words, lean, blur, if (ranked) i + 1 else null, { nav.menu(it) }) { open?.invoke(it) ?: nav.open(it, shelf.items, null) }
        }
    }
}

@Composable
private fun LineRow(item: YtmItem, current: Boolean, number: Int?, onMenu: () -> Unit, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().held(RoundedCornerShape(16.dp), onMenu, onClick).padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (number != null) Text("$number", Modifier.width(30.dp), fontSize = 17.sp, fontWeight = FontWeight.Black, color = Soft, textAlign = TextAlign.Center)
        SurfCover(item.coverUrl(), item.title, item.subtitle, Tint, Modifier.size(52.dp).clip(if (item.kind == YtmKind.ARTIST) CircleShape else RoundedCornerShape(13.dp)), px = 226)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(item.title, fontSize = 14.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = if (current) Color(0xFFFF6B63) else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.subtitle, fontSize = 12.5.sp, lineHeight = 17.sp, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        XpRoundIcon(Icons.Default.MoreVert, "More", 20.dp, Soft, onMenu)
    }
}

/** The page around Home, Explore and Library: the big title shrinks into a slim bar as you scroll. */
@Composable
private fun SurfPage(title: String?, nav: MusicNav, state: LazyListState, tint: String?, extra: @Composable RowScope.() -> Unit = {}, still: Still? = null, content: LazyListScope.() -> Unit) {
    val all = remember { SeeAll() }
    CompositionLocalProvider(LocalSeeAll provides all, LocalStill provides still, androidx.compose.material3.LocalContentColor provides Color.White) {
        Box(Modifier.fillMaxSize().background(Night)) {
            // A breath of the song's colours behind the top of the page.
            Box(Modifier.fillMaxWidth().height(420.dp).graphicsLayer {
                val o = if (state.firstVisibleItemIndex == 0) state.firstVisibleItemScrollOffset.toFloat() else 2000f
                translationY = -o * 0.45f; alpha = (0.75f - o / 1400f).coerceIn(0f, 1f)
            }) { SurfMelt(tint); Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x59000000), 1f to Night))) }
            LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = 24.dp + LocalBarSpace.current)) {
                item(key = "top") { Spacer(Modifier.statusBarsPadding().height(64.dp)) }
                content()
            }
            fun c() = if (state.firstVisibleItemIndex > 0) 1f else (state.firstVisibleItemScrollOffset / 240f).coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().height(120.dp).graphicsLayer { alpha = c() }.background(Brush.verticalGradient(0f to Night, 0.70f to Night.copy(alpha = 0.97f), 1f to Color.Transparent)))
            Row(Modifier.fillMaxWidth().statusBarsPadding().height(58.dp).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).graphicsLayer { val s = 1f - 0.20f * c(); scaleX = s; scaleY = s; transformOrigin = TransformOrigin(0f, 0.5f) }, verticalAlignment = Alignment.CenterVertically) {
                    if (title == null) {
                        XMusicMark(32.dp)
                        Text(Brand.NAME, Modifier.padding(start = 6.dp), fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
                        Text("Music", Modifier.padding(start = 5.dp), color = Color(0xFFFF8A80), fontSize = 24.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Serif, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
                    } else Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp)
                }
                extra()
                FriendHere("music")
                XpRoundIcon(Icons.Default.Search, "Search") { nav.push(MPage.Search) }
            }
            // See all: grows out of its own button.
            SurfPop(all.open, all.from, LocalConfiguration.current.screenWidthDp.dp - 24.dp, { all.open = false }, maxHeight = 640.dp, dim = 0.45f) {
                Column(Modifier.padding(top = 20.dp)) {
                    Text(all.title, Modifier.padding(horizontal = 20.dp), fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val songs = all.items.count { it.kind == YtmKind.SONG } > all.items.size * 2 / 3
                    if (songs) { val st = rememberLazyListState(); LazyColumn(Modifier.heightIn(max = 560.dp), st, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 40.dp)) {
                        itemsIndexed(all.items, key = { i, it -> "$i${it.id}" }) { i, it -> Box(Modifier.arrives(rememberArrive(st, i), rise = 18.dp)) { LineRow(it, false, null, { nav.menu(it) }) { all.open = false; nav.open(it, all.items, null) } } }
                    } } else LazyVerticalGrid(GridCells.Adaptive(140.dp), Modifier.heightIn(max = 560.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 44.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(all.items.size) { i -> val it = all.items[i]
                            val a = rememberArrive(null, 0, (i % 6) * 40); val shape = if (it.kind == YtmKind.ARTIST) CircleShape else RoundedCornerShape(18.dp)
                            Column(Modifier.arrives(a).held(null, { nav.menu(it) }) { all.open = false; nav.open(it, all.items, null) }) {
                                SurfCover(it.coverUrl(), it.title, it.subtitle, Tint, Modifier.fillMaxWidth().aspectRatio(1f).clip(shape), px = 544)
                                Text(it.title, Modifier.padding(top = 7.dp), fontSize = 13.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White)
                                Text(it.subtitle, fontSize = 12.sp, lineHeight = 16.sp, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ───────────── Home ─────────────

/** Rows made from what this profile plays. Each one is only looked up once per visit, one after another. */
private class Mine {
    val rows = mutableStateMapOf<String, YtmShelf>()
    var done = false
}
private object SurfMine { var at = ""; var mine = Mine() }

private fun artistOf(i: YtmItem) = i.subtitle.substringAfter("Song • ").substringAfter("Video • ").substringBefore(" • ").substringBefore(",").substringBefore(" & ").trim()

private suspend fun lookUp(m: Mine) {
    if (m.done) return
    m.done = true
    val lib = MusicLibraryStore.active(); val stats = MusicStats.data.value
    val played = lib.history.map { it.item }.filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }
    val heard = played.map { it.id }.toHashSet()
    val names = (stats.artists.entries.sortedByDescending { it.value }.map { it.key } + played.map(::artistOf)).filter { it.length > 1 }.distinctBy { it.lowercase() }.take(9)
    suspend fun put(key: String, title: String, small: String?, style: YtmStyle, find: suspend () -> List<YtmItem>) {
        val l = try { find() } catch (e: kotlinx.coroutines.CancellationException) { m.done = false; throw e } catch (e: Exception) { emptyList() }
        if (l.size >= 3) m.rows[key] = YtmShelf(title, small, style, l.distinctBy { it.id }.take(24), null)
    }
    // Artists, with their pictures.
    val artists = ArrayList<YtmItem>()
    names.getOrNull(0)?.let { n ->
        put("more", "More like $n", "You play this a lot", YtmStyle.SQUARE_CAROUSEL) { YtMusic.search(n, "songs").items.filter { it.kind == YtmKind.SONG && it.id !in heard } }
    }
    put("artists", "Artists for you", null, YtmStyle.SQUARE_CAROUSEL) {
        for (n in names) { YtMusic.search(n, "artists").items.firstOrNull { it.kind == YtmKind.ARTIST }?.let { artists += it.copy(subtitle = "") } }
        (artists + lib.subscriptions).distinctBy { it.id }
    }
    val song = lib.playCounts.entries.sortedByDescending { it.value }.firstNotNullOfOrNull { e -> played.firstOrNull { it.id == e.key } } ?: played.firstOrNull()
    if (song != null) put("because", "Because you listen to ${artistOf(song).ifBlank { song.title }}", "From “${song.title}”", YtmStyle.QUICK_PICKS) { YtMusic.next(song.id.removePrefix("yt:")).queue.filter { it.id !in heard } }
    put("new", "New from your artists", null, YtmStyle.SQUARE_CAROUSEL) {
        artists.take(4).flatMap { a -> YtMusic.browse(a.id).shelves.filter { s -> s.title.contains("Single", true) || s.title.contains("Album", true) }.flatMap { it.items.take(3) } }
    }
    names.getOrNull(1)?.let { n -> put("live", "Live shows", "$n and more", YtmStyle.WIDE_VIDEO_CAROUSEL) { YtMusic.search("$n live concert", "videos").items.filter { it.kind == YtmKind.VIDEO } } }
    names.getOrNull(0)?.let { n -> put("clips", "Music videos", n, YtmStyle.WIDE_VIDEO_CAROUSEL) { YtMusic.search("$n official video", "videos").items.filter { it.kind == YtmKind.VIDEO } } }
    val old = played.drop(4).firstOrNull { artistOf(it) !in names.take(2) } ?: played.lastOrNull()
    if (old != null) put("try", "Try something new", "Songs you haven't played here", YtmStyle.SQUARE_CAROUSEL) {
        val r = YtMusic.next(old.id.removePrefix("yt:")).relatedBrowseId?.let { YtMusic.related(it).shelves }.orEmpty()
        r.flatMap { it.items }.filter { it.kind == YtmKind.SONG && it.id !in heard && artistOf(it) !in names }.shuffled()
    }
}

/** 0.9.81: "Your quick ones" are dealt again each time Music is opened (not while it stays open). */
private object SurfQuick { var seed = System.nanoTime() }

/** 0.9.78: Music's Home as it was last shown, so coming back to the tab finds it whole and at the same place. */
private object SurfHomeKeep { var who = ""; var at = 0L; var shelves: List<YtmShelf>? = null; var chips: List<Pair<String, String>> = emptyList(); var whole = false }

@Composable
internal fun SurfHomeTab(profileName: String, nav: MusicNav, libVersion: Int, speed: @Composable () -> Unit, room: @Composable () -> Unit) {
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    val account = YtmAuth.cacheScope()
    val acct by MusicAccountLibrary.data.collectAsStateWithLifecycle()
    var chip by rememberSaveable { mutableStateOf<String?>(null) }
    val who = MusicLibraryStore.currentProfileId().orEmpty() + account
    val kept = remember(who) { SurfHomeKeep.takeIf { it.who == who } }
    var chips by remember { mutableStateOf(kept?.chips.orEmpty()) }
    var shelves by remember { mutableStateOf(if (chip == null) kept?.shelves else null) }
    val mine = remember(who) { if (SurfMine.at != who) { SurfMine.at = who; SurfMine.mine = Mine() }; SurfMine.mine }
    LaunchedEffect(chip, account) {
        // Shown a short while ago: it stays as it is. If it wasn't whole yet, only the rest is added.
        val k = SurfHomeKeep.takeIf { chip == null && it.who == who && !it.shelves.isNullOrEmpty() && System.currentTimeMillis() - it.at < 30 * 60_000L }
        if (k != null) { shelves = k.shelves; chips = k.chips; if (k.whole) return@LaunchedEffect } else shelves = null
        fun show(l: List<YtmShelf>, whole: Boolean) {
            if (l.size >= shelves.orEmpty().size) shelves = l
            if (chip == null && l.isNotEmpty()) SurfHomeKeep.let { if (k == null || it.who != who) it.at = System.currentTimeMillis(); it.who = who; it.shelves = shelves; it.chips = chips; it.whole = whole }
        }
        var p = runCatching { YtMusic.home(params = chip) }.getOrNull() ?: YtmPage(emptyList())
        if (chip == null && p.chips.isNotEmpty()) chips = p.chips
        var all = p.shelves; show(all, false)
        YtDirect.prefetchMusic(p.shelves.take(2).flatMap { s -> s.items.filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }.take(2) }.map { it.id.removePrefix("yt:") })
        var n = 0
        while (n++ < 12) {
            val c = p.continuation ?: break
            val nx = runCatching { YtMusic.home(continuation = c) }.getOrNull() ?: break
            all = (all + nx.shelves).distinctBy { it.title + it.items.firstOrNull()?.id }; show(all, false)
            if (nx.continuation == c) break
            p = nx
        }
        show(all, true)
    }
    LaunchedEffect(mine, libVersion) { if (!mine.done && MusicLibraryStore.active().history.isNotEmpty()) { delay(900); lookUp(mine) } }
    var seed by remember { mutableLongStateOf(SurfQuick.seed) }
    val life = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(life) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> when (e) { androidx.lifecycle.Lifecycle.Event.ON_STOP -> SurfQuick.seed = System.nanoTime(); androidx.lifecycle.Lifecycle.Event.ON_START -> seed = SurfQuick.seed; else -> Unit } }
        life.lifecycle.addObserver(o); onDispose { life.lifecycle.removeObserver(o) }
    }
    val own = remember(libVersion, acct, seed) { ownRows(acct, seed) }
    val list = rememberLazyListState()
    val cur = now.track?.id?.removePrefix("yt:")
    val slot by rememberHeroSlot()
    val mix = remember(slot, libVersion) { heroPick(MusicLibraryStore.active().history.filter { it.item.kind == YtmKind.SONG || it.item.kind == YtmKind.VIDEO }, { it.playedAt }, { it.item.id }, slot).map { it.item } }
    val still = remember { Still(kept?.shelves != null && chip == null) }
    LaunchedEffect(Unit) { delay(700); still.on = false }
    SurfPage(null, nav, list, now.track?.artworkURL ?: mix.firstOrNull()?.coverUrl(), still = still, extra = {
        val ctx = LocalContext.current
        XpRoundIcon(Icons.Default.Download, "Downloads") { MusicDownloads.load(ctx); nav.push(MPage.Local("Downloads", MusicDownloads.items.value)) }
    }) {
        if (chip == null && mix.isNotEmpty()) item(key = "hero") { SurfHero(slot, mix) { nav.open(mix.first(), mix, slot.title) } }
        if (chips.isNotEmpty()) item(key = "chips") {
            LazyRow(Modifier.padding(top = 14.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(chips) { _, (label, params) ->
                    val on = chip == params
                    Box(Modifier.height(36.dp).press(0.92f) { chip = if (on) null else params }.clip(CircleShape).background(if (on) Color.White else Color(0x1FFFFFFF)).padding(horizontal = 15.dp), Alignment.Center) { Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) Color.Black else Color.White) }
                }
            }
        }
        val yt = shelves
        if (chip != null) {
            if (yt == null) item { MusicBits.Wait() } else yt.forEachIndexed { i, s -> item(key = "c$i${s.title}") { SurfShelf(s, nav, cur) } }
            return@SurfPage
        }
        fun mine(k: String) {
            val s = own[k] ?: mine.rows[k] ?: return
            // A mix is the song's radio: it opens with the song itself.
            val go: ((YtmItem) -> Unit)? = if (k == "mixes") { m -> nav.open(m.copy(title = m.title.removeSuffix(" mix"), subtitle = m.subtitle.removePrefix("Mix · ")), emptyList(), null) } else null
            item(key = "o$k") { SurfShelf(s, nav, cur, go) }
        }
        // 0.9.81, the owner's order (the look stays as it was): Night mix and chips, Your quick ones, Song mixes, Covers and
        // remixes, History, Trending songs for you, Recommended for you, Listen together, Forgotten favourites, Recently
        // played: all big posters scrolling to the right. Then the other sections as before, and last the column lists
        // (Liked songs, More songs). Guests get the same: these come from what was played on this phone and from YouTube
        // Music's own Home, which needs no account.
        val rest = ArrayDeque(yt.orEmpty())
        fun theirs(n: Int = 1) = repeat(n) { rest.removeFirstOrNull()?.let { s -> item(key = "y${s.title}${s.items.firstOrNull()?.id}") { SurfShelf(s, nav, cur) } } }
        /** YouTube Music's own section with one of these words in its name, as posters. */
        fun named(p: Poster, vararg words: String): Boolean {
            val s = rest.firstOrNull { sh -> words.any { sh.title.contains(it, true) } } ?: return false
            rest.remove(s); item(key = "y${s.title}${s.items.firstOrNull()?.id}") { SurfShelf(s, nav, cur, poster = p) }; return true
        }
        fun poster(k: String, p: Poster): Boolean {
            val s = own[k] ?: mine.rows[k] ?: return false
            val go: ((YtmItem) -> Unit)? = if (k == "mixes") { m -> nav.open(m.copy(title = m.title.removeSuffix(" mix"), subtitle = m.subtitle.removePrefix("Mix · ")), emptyList(), null) } else null
            item(key = "o$k") { SurfShelf(s, nav, cur, go, poster = p) }; return true
        }
        poster("quick", Wide); poster("mixes", Square)
        named(Mid, "cover", "remix")
        poster("history", Square)
        named(Numbered, "trending")
        val ownRec = !named(Wide, "recommended") && poster("because", Wide)
        if (Feature.listenTogether) item(key = "room") { room() }
        poster("forgot", Square); poster("recent", Square)
        mine("most"); item(key = "speed") { speed() }
        theirs(); mine("artists"); if (!ownRec) mine("because"); theirs()
        mine("new"); theirs(); mine("lists"); theirs()
        mine("clips"); mine("live"); mine("try")
        theirs(rest.size)
        // The column lists come last.
        mine("liked"); (own["more"] ?: mine.rows["more"])?.let { s -> item(key = "omore") { SurfShelf(s.copy(style = YtmStyle.QUICK_PICKS), nav, cur) } }
        if (yt == null) item { MusicBits.Wait() }
        else if (yt.isEmpty() && own.isEmpty()) item { Text("Music couldn't load. Check your connection and open Home again.", Modifier.padding(20.dp), color = Soft) }
        item(key = "tiles") { Tiles3(nav) }
    }
}

/** The widget's "Expand": every section made for this profile, looked for only once the panel is open. */
@Composable
internal fun SurfForYou(first: List<YtmItem>, onClose: () -> Unit, play: (YtmItem, List<YtmItem>) -> Unit) {
    val ctx = LocalContext.current
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    val acct by MusicAccountLibrary.data.collectAsStateWithLifecycle()
    val mine = remember { SurfMine.mine }
    val nav = remember { MusicNav({ i, l, _ -> if (i.kind == YtmKind.SONG || i.kind == YtmKind.VIDEO) play(i, l) else { SurfWant.item = i; ctx.startActivity(MusicOpen.playerIntent(ctx).putExtra("openNow", false)); onClose() } }, {}, { _, _ -> }, {}) }
    LaunchedEffect(Unit) { delay(520); lookUp(mine) }
    val own = remember(acct) { ownRows(acct) }
    val cur = now.track?.id?.removePrefix("yt:")
    Column(Modifier.fillMaxWidth().height((LocalConfiguration.current.screenHeightDp * 0.84f).dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("For you", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White); XpRoundIcon(Icons.Default.Close, "Close", onClick = onClose)
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 50.dp)) {
            if (first.isNotEmpty()) item(key = "rec") { SurfShelf(YtmShelf("Recommended", null, YtmStyle.SQUARE_CAROUSEL, first, null), nav, cur) }
            listOf("recent", "most", "more", "artists", "because", "new", "forgot", "clips", "live", "try", "lists").forEach { k -> (own[k] ?: mine.rows[k])?.let { s -> item(key = k) { SurfShelf(s, nav, cur) } } }
        }
    }
}
/** An album or artist picked in the widget's panel: Music opens on it. */
internal object SurfWant { @Volatile var item: YtmItem? = null }

/** Rows that need no internet: they are there at once. */
private fun ownRows(acct: MusicAccountLibrary.Data, seed: Long = 0L): Map<String, YtmShelf> {
    val lib = MusicLibraryStore.active()
    val songs = lib.history.filter { it.item.kind == YtmKind.SONG || it.item.kind == YtmKind.VIDEO }
    val byId = songs.associateBy { it.item.id }
    val out = LinkedHashMap<String, YtmShelf>()
    fun put(k: String, t: String, small: String?, st: YtmStyle, l: List<YtmItem>, least: Int = 3) { if (l.size >= least) out[k] = YtmShelf(t, small, st, l, null) }
    put("recent", "Recently played", null, YtmStyle.SQUARE_CAROUSEL, songs.map { it.item }.take(30))
    val counts = lib.playCounts.entries.sortedByDescending { it.value }
    val top = counts.filter { it.value >= 2 }.mapNotNull { byId[it.key]?.item }.take(10)
    put("most", "Most played", "Your top songs", YtmStyle.RANKED, top)
    put("mixes", "Song mixes", "One song, and what goes with it", YtmStyle.SQUARE_CAROUSEL, top.take(8).map { it.copy(title = "${it.title} mix", subtitle = "Mix · ${artistOf(it)}") })
    val month = System.currentTimeMillis() - 21L * 86_400_000L
    put("forgot", "Forgotten favourites", "You used to play these", YtmStyle.SQUARE_CAROUSEL, counts.filter { it.value >= 3 }.mapNotNull { byId[it.key] }.filter { it.playedAt < month }.map { it.item }.take(20))
    put("liked", "Liked songs", null, YtmStyle.QUICK_PICKS, (lib.liked.filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO } + acct.liked).distinctBy { it.id.removePrefix("yt:") }.take(40))
    put("lists", "Your playlists", null, YtmStyle.SQUARE_CAROUSEL, acct.playlists.take(30), 1)
    put("history", "History", "Earlier", YtmStyle.QUICK_PICKS, songs.map { it.item }.drop(30).take(60), 4)
    // 0.9.81: songs this profile knows (played or liked), mixed anew each time Music is opened.
    put("quick", "Your quick ones", "Shuffled for you", YtmStyle.SQUARE_CAROUSEL, (songs.map { it.item } + lib.liked.filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }).distinctBy { it.id.removePrefix("yt:") }.shuffled(kotlin.random.Random(seed)).take(24))
    return out
}

/** The mix for this time of day: its first covers fan out and sway, with the reason it is there. */
@Composable
private fun SurfHero(slot: HeroSlot, songs: List<YtmItem>, onPlay: () -> Unit) {
    val a = rememberArrive(null, 0)
    val inf = rememberInfiniteTransition(label = "crate")
    val sway by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(9_000, easing = LinearEasing), RepeatMode.Restart), label = "sway")
    BoxWithConstraints(Modifier.padding(horizontal = 16.dp).padding(top = 6.dp).fillMaxWidth().height(214.dp).arrives(a).press(0.975f, onPlay).clip(RoundedCornerShape(30.dp))) {
        // 0.9.82: the words keep their own space on the left (they ran into the posters): the fan opens less far, the
        // words stop where the last poster begins, the name takes two lines at most.
        val words = (maxWidth - 214.dp).coerceAtLeast(128.dp)
        SurfMelt(songs.first().coverUrl(), dim = 0.55f)
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 20.dp).size(150.dp), Alignment.Center) {
            songs.take(5).forEachIndexed { i, s ->
                Box(Modifier.zIndex(5f - i).graphicsLayer {
                    val v = a.value; val w = sin(sway * 6.2832f + i * 0.7f)
                    translationX = -i * 15.dp.toPx() * v; rotationZ = (-7f * i + w * 1.6f) * v; translationY = (i * 5f + w * 3f).dp.toPx()
                    val k = 1f - 0.09f * i; scaleX = k; scaleY = k; alpha = 1f - 0.16f * i
                }.size(132.dp)) {
                    SurfCover(s.coverUrl(), s.title, artistOf(s), Tint, Modifier.fillMaxSize().clip(RoundedCornerShape(22.dp)), px = 544)
                    Box(Modifier.fillMaxSize().border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(22.dp)))
                }
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xA6000000), 0.62f to Color.Transparent)))
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp).width(words)) {
            Text(slot.reason, fontSize = 13.sp, color = Color(0xD9FFFFFF), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(slot.title, fontSize = 25.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(heroArtistLine(songs.map(::artistOf), 3), Modifier.padding(top = 3.dp), fontSize = 12.5.sp, lineHeight = 16.sp, color = Color(0xCCFFFFFF), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 12.dp).height(42.dp).clip(CircleShape).background(Color.White).padding(start = 13.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.PlayArrow, null, Modifier.size(24.dp), tint = Color.Black); Text("Play", Modifier.padding(start = 5.dp), fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = Color.Black)
            }
        }
    }
}

@Composable
private fun Tiles3(nav: MusicNav) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 26.dp), Arrangement.spacedBy(10.dp)) {
        listOf(Triple("New releases", Icons.Default.NewReleases, "new"), Triple("Charts", Icons.AutoMirrored.Filled.TrendingUp, "charts"), Triple("Moods", Icons.Default.SentimentSatisfied, "moods")).forEach { (n, ic, k) ->
            Column(Modifier.weight(1f).height(86.dp).press(0.94f) { nav.push(MPage.Explore(k)) }.clip(RoundedCornerShape(22.dp)).background(Color(0x17FFFFFF)).border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(22.dp)).padding(13.dp), Arrangement.SpaceBetween) {
                Icon(ic, null, Modifier.size(24.dp), tint = Color.White); Text(n, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, color = Color.White)
            }
        }
    }
}

// ───────────── Explore ─────────────

private val Moods = listOf(0xFFB3261E, 0xFF6A3FC4, 0xFF1C63C7, 0xFF1F8A4C, 0xFFC96A12, 0xFF0B8794, 0xFFB52B62, 0xFF7A6A10).map { Color(it) }

@Composable
internal fun SurfExploreTab(nav: MusicNav) {
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    var page by remember { mutableStateOf<YtmPage?>(null) }
    var moods by remember { mutableStateOf<List<YtmItem>>(emptyList()) }
    LaunchedEffect(Unit) {
        page = runCatching { YtMusic.explore() }.getOrNull() ?: YtmPage(emptyList())
        moods = runCatching { YtMusic.moods() }.getOrNull()?.items.orEmpty()
    }
    val arts = remember(page) { page?.shelves.orEmpty().flatMap { it.items }.mapNotNull { it.coverUrl() }.distinct() }
    val list = rememberLazyListState()
    SurfPage("Explore", nav, list, now.track?.artworkURL ?: arts.firstOrNull()) {
        item(key = "t") { Tiles3(nav) }
        if (moods.isNotEmpty()) {
            item(key = "mt") { Title("Moods & genres", null, emptyList(), false) }
            val rows = moods.take(12).chunked(2)
            items(rows.size, key = { "m$it" }) { r ->
                Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp), Arrangement.spacedBy(10.dp)) {
                    rows[r].forEachIndexed { k, m ->
                        val i = r * 2 + k; val a = rememberArrive(null, 0, k * 70)
                        Box(Modifier.weight(1f).height(96.dp).arrives(a).press(0.95f) { nav.open(m, moods, null) }.clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Moods[i % 8], androidx.compose.ui.graphics.lerp(Moods[i % 8], Color.Black, 0.55f))))) {
                            Text(m.title, Modifier.padding(13.dp).fillMaxWidth(0.62f), fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Color.White)
                            // Two covers lean out of the corner.
                            if (arts.size > 1) for (c in 1 downTo 0) Box(Modifier.align(Alignment.BottomEnd).graphicsLayer { translationX = (10 - c * 26).dp.toPx() * 1f; translationY = (14 + c * 4).dp.toPx(); rotationZ = 16f - c * 22f }.size(62.dp).clip(RoundedCornerShape(14.dp))) {
                                SurfCover(arts[(i * 2 + c) % arts.size], null, "", Tint, Modifier.fillMaxSize(), px = 226)
                            }
                        }
                    }
                    if (rows[r].size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        val p = page
        if (p == null) item { MusicBits.Wait() } else p.shelves.filter { s -> s.style != YtmStyle.EXPLORE_TILES && s.items.any { it.coverUrl() != null } }.forEachIndexed { i, s -> item(key = "e$i") { SurfShelf(s, nav, now.track?.id?.removePrefix("yt:")) } }
    }
}

// ───────────── Library ─────────────

@Composable
internal fun SurfLibraryTab(nav: MusicNav, libVersion: Int, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    val lib = remember(libVersion) { MusicLibraryStore.active() }
    val acct by MusicAccountLibrary.data.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { MusicDownloads.load(ctx) }
    val saved by MusicDownloads.items.collectAsState()
    fun song(i: YtmItem) = i.kind == YtmKind.SONG || i.kind == YtmKind.VIDEO
    val liked = remember(lib, acct) { (lib.liked.filter(::song) + acct.liked).distinctBy { it.id.removePrefix("yt:") } }
    val history = remember(lib, acct) { (lib.history.map { it.item } + acct.history).filter(::song).distinctBy { it.id.removePrefix("yt:") } }
    val albums = remember(lib, acct) { (acct.albums + lib.liked + lib.pinned).filter { it.kind == YtmKind.ALBUM || it.kind == YtmKind.SINGLE }.distinctBy { it.id } }
    val artists = remember(lib, acct) { (acct.artists + lib.subscriptions).distinctBy { it.id } }
    var name by remember { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        SurfPage("Library", nav, list, now.track?.artworkURL ?: liked.firstOrNull()?.coverUrl(), extra = { XpRoundIcon(Icons.Default.Add, "New playlist") { name = "" } }) {
            val cards = listOf(
                Stack("Liked songs", liked, Icons.Default.Favorite, Color(0xFFB3261E)), Stack("Downloads", saved, Icons.Default.Download, Color(0xFF1F8A4C)),
                Stack("History", history, Icons.Default.History, Color(0xFF1C63C7)), Stack("Most played", lib.playCounts.entries.sortedByDescending { it.value }.mapNotNull { e -> history.firstOrNull { it.id == e.key } }.take(50), Icons.AutoMirrored.Filled.TrendingUp, Color(0xFF6A3FC4)))
            cards.chunked(2).forEachIndexed { r, row -> item(key = "cards$r") {
                Row(Modifier.padding(horizontal = 16.dp).padding(top = if (r == 0) 10.dp else 0.dp, bottom = 10.dp), Arrangement.spacedBy(10.dp)) { row.forEachIndexed { k, c -> StackCard(c, (r * 2 + k) * 60, Modifier.weight(1f)) { nav.push(MPage.Local(c.name, c.items)) } } }
            } }
            if (lib.playlists.isNotEmpty()) {
                item(key = "plt") { Title("Your playlists", "Made here", emptyList(), false) }
                itemsIndexed(lib.playlists, key = { _, p -> "p" + p.id }) { i, p ->
                    Row(Modifier.padding(horizontal = 10.dp).fillMaxWidth().arrives(rememberArrive(null, 0, i.coerceAtMost(6) * 45), rise = 16.dp).press(0.97f) { nav.push(MPage.Local(p.name, p.items)) }.padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        SurfCover(p.items.firstOrNull()?.coverUrl(), p.name, "", Tint, Modifier.size(56.dp).clip(RoundedCornerShape(15.dp)), px = 226)
                        Column(Modifier.weight(1f).padding(start = 13.dp)) { Text(p.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(if (p.items.size == 1) "1 song" else "${p.items.size} songs", fontSize = 12.5.sp, color = Soft) }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Soft)
                    }
                }
            }
            if (acct.playlists.isNotEmpty()) item(key = "apl") { SurfShelf(YtmShelf("Playlists", "From your YouTube Music", YtmStyle.SQUARE_CAROUSEL, acct.playlists, null), nav, null) }
            if (artists.isNotEmpty()) item(key = "ar") { SurfShelf(YtmShelf("Artists", null, YtmStyle.SQUARE_CAROUSEL, artists, null), nav, null) }
            if (albums.isNotEmpty()) item(key = "al") { SurfShelf(YtmShelf("Albums", null, YtmStyle.SQUARE_CAROUSEL, albums, null), nav, null) }
            if (liked.size > 3) item(key = "li") { SurfShelf(YtmShelf("Liked songs", null, YtmStyle.QUICK_PICKS, liked.take(40), null), nav, now.track?.id?.removePrefix("yt:")) }
            if (liked.isEmpty() && history.isEmpty()) item { Text("Songs you play and like are kept here.", Modifier.padding(20.dp), color = Soft, fontSize = 14.sp) }
        }
        name?.let { n -> MusicBits.Name("New playlist", n) { got -> name = null; if (got != null) CoroutineScope(Dispatchers.Main).launch { MusicLibraryStore.createPlaylist(ctx, got); onChanged() } } }
    }
}

private class Stack(val name: String, val items: List<YtmItem>, val icon: ImageVector, val color: Color)
/** A count card: its newest covers fan out of the corner. */
@Composable
private fun StackCard(c: Stack, late: Int, modifier: Modifier, onClick: () -> Unit) {
    val a = rememberArrive(null, 0, late)
    Box(modifier.height(132.dp).arrives(a).press(0.95f, onClick).clip(RoundedCornerShape(26.dp)).background(Brush.linearGradient(listOf(c.color.copy(alpha = 0.72f), Color(0xFF17131A)))).border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(26.dp))) {
        for (i in minOf(3, c.items.size) - 1 downTo 0) Box(Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 14.dp).graphicsLayer { val v = a.value; translationX = -i * 20.dp.toPx() * v; rotationZ = (8f - 12f * i) * v; val s = 1f - 0.1f * i; scaleX = s; scaleY = s }.size(62.dp).clip(RoundedCornerShape(14.dp))) {
            SurfCover(c.items[i].coverUrl(), null, "", c.color, Modifier.fillMaxSize(), px = 226)
        }
        if (c.items.isEmpty()) Icon(c.icon, null, Modifier.align(Alignment.TopEnd).padding(18.dp).size(30.dp), tint = Color(0x66FFFFFF))
        Column(Modifier.align(Alignment.BottomStart).padding(15.dp)) {
            Text(c.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White); Text(if (c.items.size == 1) "1 song" else "${c.items.size} songs", fontSize = 12.5.sp, color = Color(0xCCFFFFFF))
        }
    }
}
