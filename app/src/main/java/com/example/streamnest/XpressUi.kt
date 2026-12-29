package com.example.streamnest

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val XpBg = Color(0xFF0F0F0F)
private val XpCard = Color(0xFF272727)
private val XpSub = Color(0xFFAAAAAA)
private val XpRed = Color(0xFFE50914)

// ───────────── state ─────────────

/** One scrolling list and what it has loaded; it outlives its screen, so Back returns to the same place. */
private class Feed(private val scope: CoroutineScope, private val first: suspend () -> XpPage?, private val moreOf: suspend (String) -> XpPage?) {
    val list = LazyListState()
    var items by mutableStateOf<List<XpItem>>(emptyList()); private set
    var title by mutableStateOf(""); private set
    var avatar by mutableStateOf(""); private set
    var loading by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set
    var loaded by mutableStateOf(false); private set
    private var next: String? = null
    private var emptyPages = 0

    fun start() { if (!loaded && !loading) reload() }
    fun reload() {
        if (loading) return
        loading = true; failed = false
        scope.launch {
            val p = first()
            loading = false
            if (p == null) { failed = true; return@launch }
            items = p.items; next = p.next; title = p.title; avatar = p.avatar; loaded = true; emptyPages = 0
        }
    }
    fun more() {
        val t = next ?: return
        if (loading) return
        loading = true
        scope.launch {
            val p = moreOf(t)
            loading = false
            if (p == null) return@launch   // asked again at the next scroll
            val have = items.mapTo(HashSet()) { it.kind.name + it.id }
            val fresh = p.items.filter { have.add(it.kind.name + it.id) }
            emptyPages = if (fresh.isEmpty()) emptyPages + 1 else 0
            next = if (emptyPages >= 3) null else p.next
            items = items + fresh
        }
    }
    val hasMore get() = next != null
}

private sealed interface Page {
    data class Search(val q: String) : Page
    data class Channel(val id: String, val name: String) : Page
    data class Playlist(val id: String, val name: String) : Page
    data object Find : Page
    data object SignIn : Page
}

private class XpState(val scope: CoroutineScope, val store: XpressStore, val play: XpressPlayer) {
    var tab by mutableIntStateOf(0)
    val pages = mutableStateListOf<Page>()
    var big by mutableStateOf(false)     // the watch page is open (false + a video = mini player)
    var full by mutableStateOf(false)
    private val feeds = HashMap<String, Feed>()

    fun feed(key: String, moreOf: suspend (String) -> XpPage? = { XpressApi.more(it) }, first: suspend () -> XpPage?): Feed = feeds.getOrPut(key) { Feed(scope, first, moreOf) }
    fun forget() { feeds.clear() }

    /** The mix or playlist being played: its videos follow each other by themselves. */
    var queue by mutableStateOf<Feed?>(null); private set
    var queueName by mutableStateOf(""); private set
    fun openFrom(f: Feed, name: String, v: XpItem) { open(v); if (v.kind == XpKind.VIDEO) { queue = f; queueName = name } }
    fun upNext(): XpItem? { val l = queue?.items ?: return null; val i = l.indexOfFirst { it.id == play.item?.id }; return if (i < 0) null else l.drop(i + 1).firstOrNull { it.kind == XpKind.VIDEO } }
    fun playNext() { val n = upNext() ?: return; play.open(n); queue?.let { q -> if (q.items.size - q.items.indexOfFirst { it.id == n.id } < 5) q.more() } }

    fun open(v: XpItem) {
        if (v.kind == XpKind.VIDEO || v.kind == XpKind.SHORT) queue = null
        when (v.kind) {
            XpKind.CHANNEL -> go(Page.Channel(v.id, v.title))
            XpKind.PLAYLIST -> go(Page.Playlist(v.id, v.title))
            else -> { play.open(v); big = true }
        }
    }
    fun go(p: Page) { if (pages.lastOrNull() != p) pages.add(p); big = false; full = false }
    fun watchedChannels(): List<String> = store.seen.value.map { it.item.channel }.filter { it.isNotBlank() }.distinct()

    fun home(topic: String): Feed = if (topic == "All") feed("home", moreOf = { t -> if (t.startsWith("mix|")) XpressApi.mix(t.substringAfter('|').toInt(), watchedChannels()) else XpressApi.more(t) }) {
        // Signed in: the account's own Home. If YouTube sends nothing, the mix.
        (if (MusicAccount.activeCookie() != null) XpressApi.browse("FEwhat_to_watch")?.takeIf { it.items.isNotEmpty() } else null) ?: XpressApi.mix(0, watchedChannels())
    } else feed("topic:$topic") { if (topic == "Live") XpressApi.search("live now", XpressApi.LIVE) else XpressApi.weekTop(topic.lowercase()) }
}

// ───────────── the app ─────────────

@Composable
fun XpressApp(profileId: String, profileName: String, vm: AppViewModel?, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ready by remember(profileId) { mutableStateOf(false) }
    LaunchedEffect(profileId) { MusicAccount.use(ctx.applicationContext, profileId); ready = true }
    if (!ready) { Box(Modifier.fillMaxSize().background(XpBg)); return }
    val st = remember(profileId) { XpressStore(ctx.applicationContext, profileId).let { XpState(scope, it, XpressPlayer(ctx.applicationContext, scope, it)) } }
    DisposableEffect(st) { onDispose { st.play.release() } }
    // Pressing Home pauses the video (background play isn't in this version).
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, st) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) st.play.pause() }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    val act = ctx as? Activity
    LaunchedEffect(st.full) {
        act ?: return@LaunchedEffect
        act.requestedOrientation = if (st.full && st.play.ratio > 1f) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        WindowCompat.getInsetsController(act.window, act.window.decorView).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (st.full) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
        }
    }
    // A mix or playlist goes on by itself.
    LaunchedEffect(st.play.ended) { if (st.play.ended && st.queue != null) { delay(1_200); if (st.play.ended) st.playNext() } }
    val view = LocalView.current
    LaunchedEffect(st.play.playing) { view.keepScreenOn = st.play.playing }
    // ONE picture surface, moved between the watch page, the mini player and Shorts without a reload.
    val surface = remember(st) { movableContentOf { XpSurface(st.play) } }
    val shortsOpen = st.tab == 1 && st.pages.isEmpty() && !st.big

    BackHandler(enabled = true) {
        when {
            st.full -> st.full = false
            st.big -> st.big = false
            st.pages.isNotEmpty() -> st.pages.removeAt(st.pages.lastIndex)
            st.tab != 0 -> { if (st.tab == 1) st.play.close(); st.tab = 0 }
            else -> onExit()
        }
    }

    Box(Modifier.fillMaxSize().background(XpBg)) {
        if (!st.full) Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (val p = st.pages.lastOrNull()) {
                    null -> when (st.tab) {
                        0 -> HomeTab(st)
                        1 -> ShortsTab(st, active = !st.big, surface = surface)
                        2 -> SubsTab(st)
                        else -> YouTab(st, profileName, vm)
                    }
                    is Page.Search -> SearchPage(st, p.q)
                    is Page.Channel -> ChannelPage(st, p)
                    is Page.Playlist -> PlaylistPage(st, p)
                    Page.Find -> FindPage(st)
                    Page.SignIn -> SignInPage(st, profileId)
                }
            }
            if (st.pages.lastOrNull() != Page.SignIn) {
                val v = st.play.item
                if (v != null && !st.big && !shortsOpen) MiniPlayer(st, v, surface)
                BottomBar(st)
            }
        }
        AnimatedVisibility(st.big && st.play.item != null, enter = fadeIn(), exit = fadeOut()) {
            st.play.item?.let { WatchPage(st, it, if (st.big) surface else XpNoSurface) }
        }
    }
}

private val XpNoSurface: @Composable () -> Unit = {}

@Composable
private fun XpSurface(play: XpressPlayer) {
    AndroidView(
        factory = { c -> TextureView(c).also { play.attach(it) } },
        onRelease = { play.detach(it) },
        modifier = Modifier.fillMaxSize(),
    )
}

/** A tap that answers: the thing shrinks a little under the finger (springs back). */
private fun Modifier.press(scaleTo: Float = 0.97f, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val k by animateFloatAsState(if (down) scaleTo else 1f, spring(dampingRatio = 0.6f, stiffness = 700f), label = "press")
    graphicsLayer { scaleX = k; scaleY = k }.clickable(src, null, onClick = onClick)
}

@Composable
private fun RoundIcon(icon: ImageVector, what: String, size: Dp = 24.dp, tint: Color = Color.White, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).press(0.85f, onClick), Alignment.Center) { Icon(icon, what, Modifier.size(size), tint = tint) }
}

// ───────────── bars ─────────────

@Composable
private fun TopBar(st: XpState) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().height(54.dp).padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        XpressLogo(32.dp)
        Spacer(Modifier.width(8.dp))
        Text(androidx.compose.ui.text.buildAnnotatedString {
            pushStyle(androidx.compose.ui.text.SpanStyle(color = XpRed)); append("X"); pop(); append("press")
        }, Modifier.weight(1f), fontFamily = BrandFont, fontWeight = FontWeight.Bold, fontSize = 21.sp, letterSpacing = (-0.8).sp)
        RoundIcon(Icons.Default.Search, "Search") { st.go(Page.Find) }
    }
}

@Composable
private fun BackBar(st: XpState, title: String, onTitle: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().height(54.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back") { st.pages.removeLastOrNull2() }
        Text(title, Modifier.weight(1f).padding(horizontal = 6.dp).then(if (onTitle != null) Modifier.clickable(onClick = onTitle) else Modifier), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        RoundIcon(Icons.Default.Search, "Search") { st.go(Page.Find) }
    }
}
/** Kotlin's removeLastOrNull on old Androids. */
private fun <T> MutableList<T>.removeLastOrNull2() { if (isNotEmpty()) removeAt(lastIndex) }

@Composable
private fun BottomBar(st: XpState) {
    Row(Modifier.fillMaxWidth().background(XpBg).navigationBarsPadding().height(54.dp)) {
        listOf("Home" to Icons.Default.Home, "Shorts" to Icons.Default.Bolt, "Subscriptions" to Icons.Default.Subscriptions, "You" to Icons.Default.AccountCircle).forEachIndexed { i, (name, icon) ->
            val on = st.tab == i && st.pages.isEmpty()
            Column(Modifier.weight(1f).fillMaxHeight().press(0.9f) {
                if (on) { if (i == 0) st.scope.launch { st.home("All").list.animateScrollToItem(0) } }
                else { if (st.tab == 1 && !st.big) st.play.close(); st.pages.clear(); st.tab = i }
            }, Arrangement.Center, Alignment.CenterHorizontally) {
                Icon(icon, name, Modifier.size(24.dp), tint = if (on) Color.White else XpSub)
                Text(name, fontSize = 10.sp, color = if (on) Color.White else XpSub, maxLines = 1)
            }
        }
    }
}

// ───────────── lists ─────────────

/** Videos full width; Shorts that follow each other sit together in one row. */
private sealed interface Block { class One(val v: XpItem) : Block; class Shorts(val list: List<XpItem>) : Block }
private fun blocks(items: List<XpItem>): List<Block> {
    val out = ArrayList<Block>(); var run = ArrayList<XpItem>()
    fun flush() { if (run.isNotEmpty()) { run.chunked(24).forEach { out += Block.Shorts(it) }; run = ArrayList() } }
    items.forEach { if (it.kind == XpKind.SHORT) run += it else { flush(); out += Block.One(it) } }
    flush()
    return out
}

@Composable
private fun FeedList(st: XpState, f: Feed, small: Boolean = false, listName: String? = null, empty: String = "Nothing here yet.", header: (@Composable () -> Unit)? = null) {
    LaunchedEffect(f) { f.start() }
    val rows = remember(f.items) { blocks(f.items) }
    val nearEnd by remember(f) { derivedStateOf { val i = f.list.layoutInfo; (i.visibleItemsInfo.lastOrNull()?.index ?: 0) >= i.totalItemsCount - 5 } }
    LaunchedEffect(f, nearEnd, f.items.size) { if (nearEnd && f.loaded) f.more() }
    LazyColumn(Modifier.fillMaxSize(), state = f.list, contentPadding = PaddingValues(bottom = 24.dp)) {
        if (header != null) item(key = "header") { header() }
        itemsIndexed(rows, key = { i, b -> when (b) { is Block.One -> b.v.kind.name + b.v.id; is Block.Shorts -> "shorts$i" + b.list[0].id } }) { _, b ->
            when (b) {
                is Block.One -> when {
                    b.v.kind == XpKind.CHANNEL -> ChannelRow(b.v) { st.open(b.v) }
                    small -> SmallCard(b.v, st) { if (listName != null) st.openFrom(f, listName, b.v) else st.open(b.v) }
                    else -> BigCard(st, b.v)
                }
                is Block.Shorts -> ShortsShelf(st, b.list)
            }
        }
        when {
            f.failed && rows.isEmpty() -> item { Message("Couldn't load this page.", "Try again") { f.reload() } }
            f.loading && rows.isEmpty() -> items(4) { Skeleton() }
            f.loading || (f.hasMore && rows.isNotEmpty()) -> item { Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(26.dp), color = XpRed, strokeWidth = 2.5.dp) } }
            f.loaded && rows.isEmpty() -> item { Message(empty) }
        }
    }
}

@Composable
private fun Message(text: String, button: String? = null, onClick: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, fontSize = 15.sp, color = XpSub, textAlign = TextAlign.Center)
        if (button != null) { Spacer(Modifier.height(18.dp)); Pill(button, true, onClick) }
    }
}

@Composable
private fun Pill(text: String, strong: Boolean, onClick: () -> Unit) {
    Box(Modifier.press(0.94f, onClick).clip(CircleShape).background(if (strong) Color.White else XpCard).padding(horizontal = 18.dp, vertical = 10.dp)) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (strong) Color.Black else Color.White, maxLines = 1)
    }
}

@Composable
private fun Skeleton() {
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color(0xFF1C1C1C)))
        Row(Modifier.padding(12.dp)) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF1C1C1C)))
            Column(Modifier.padding(start = 12.dp)) {
                Box(Modifier.fillMaxWidth(0.9f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF1C1C1C)))
                Box(Modifier.padding(top = 8.dp).fillMaxWidth(0.55f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF1C1C1C)))
            }
        }
    }
}

@Composable
private fun Thumb(st: XpState?, v: XpItem, modifier: Modifier) {
    Box(modifier.background(Color(0xFF1C1C1C))) {
        AsyncImage(v.thumb.ifEmpty { "https://i.ytimg.com/vi/${v.id}/hqdefault.jpg" }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (v.badge.isNotEmpty()) Text(v.badge, Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(if (v.live) XpRed else Color(0xCC000000)).padding(horizontal = 5.dp, vertical = 2.dp),
            fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        val seen = st?.store?.seen?.collectAsState()?.value?.firstOrNull { it.item.id == v.id }
        if (seen != null && seen.dur > 0 && seen.pos > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth((seen.pos.toFloat() / seen.dur).coerceIn(0.02f, 1f)).height(3.dp).background(XpRed))
    }
}

@Composable
private fun BigCard(st: XpState, v: XpItem) {
    Column(Modifier.fillMaxWidth().press(0.985f) { st.open(v) }.padding(bottom = 14.dp)) {
        Thumb(st, v, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp)) {
            if (v.avatar.isNotEmpty()) AsyncImage(v.avatar, v.channel, Modifier.padding(end = 12.dp).size(38.dp).clip(CircleShape).background(XpCard)
                .clickable(enabled = v.channelId.isNotEmpty()) { st.go(Page.Channel(v.channelId, v.channel)) }, contentScale = ContentScale.Crop)
            Column {
                Text(v.title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOf(v.channel, v.meta).filter { it.isNotEmpty() }.joinToString(" · "), Modifier.padding(top = 3.dp), fontSize = 12.sp, lineHeight = 16.sp, color = XpSub, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SmallCard(v: XpItem, st: XpState? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().press(0.98f, onClick).padding(horizontal = 12.dp, vertical = 6.dp)) {
        Thumb(st, v, Modifier.width(158.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)))
        Column(Modifier.padding(start = 12.dp, top = 2.dp)) {
            Text(v.title, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (v.channel.isNotEmpty()) Text(v.channel, Modifier.padding(top = 3.dp), fontSize = 12.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (v.meta.isNotEmpty()) Text(v.meta, fontSize = 12.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ChannelRow(v: XpItem, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().press(0.98f, onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(v.thumb, null, Modifier.size(64.dp).clip(CircleShape).background(XpCard), contentScale = ContentScale.Crop)
        Column(Modifier.padding(start = 16.dp)) {
            Text(v.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(v.meta, fontSize = 12.sp, color = XpSub)
        }
    }
}

@Composable
private fun ShortsShelf(st: XpState, list: List<XpItem>) {
    Column(Modifier.padding(bottom = 18.dp)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Bolt, null, Modifier.size(22.dp), tint = XpRed)
            Text("Shorts", Modifier.padding(start = 6.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it.id }) { v ->
                Box(Modifier.width(152.dp).aspectRatio(9f / 16f).press { st.open(v) }.clip(RoundedCornerShape(12.dp)).background(Color(0xFF1C1C1C))) {
                    AsyncImage(v.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))).padding(8.dp)) {
                        Text(v.title, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(v.meta, fontSize = 11.sp, color = Color(0xFFDDDDDD))
                    }
                }
            }
        }
    }
}

@Composable
private fun Chips(names: List<String>, on: String, onPick: (String) -> Unit) {
    LazyRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(names) { n ->
            Box(Modifier.press(0.92f) { onPick(n) }.clip(RoundedCornerShape(8.dp)).background(if (n == on) Color.White else XpCard).padding(horizontal = 12.dp, vertical = 7.dp)) {
                Text(n, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (n == on) Color.Black else Color.White)
            }
        }
    }
}

// ───────────── tabs ─────────────

@Composable
private fun HomeTab(st: XpState) {
    var topic by rememberSaveableTopic()
    Column {
        TopBar(st)
        Chips(listOf("All", "Music", "Live", "Movies", "Comedy", "Gaming", "Cricket", "News", "Tech", "Podcasts"), topic) { topic = it }
        FeedList(st, st.home(topic))
    }
}
@Composable private fun rememberSaveableTopic() = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("All") }

@Composable
private fun SignInCard(st: XpState, text: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
        Text("Your sign-in stays on this phone. Xstream Music uses the same one.", Modifier.padding(top = 8.dp, bottom = 20.dp), fontSize = 13.sp, color = XpSub, textAlign = TextAlign.Center)
        Pill("Sign in with Google", true) { st.go(Page.SignIn) }
    }
}

@Composable
private fun SubsTab(st: XpState) {
    val acct by MusicAccount.current.collectAsState()
    Column {
        TopBar(st)
        if (!acct.signedIn) SignInCard(st, "Sign in to see new videos from the channels you follow.")
        else FeedList(st, st.feed("subs") { XpressApi.browse("FEsubscriptions") }, empty = "No new videos from your channels.")
    }
}

@Composable
private fun YouTab(st: XpState, name: String, vm: AppViewModel?) {
    val acct by MusicAccount.current.collectAsState()
    val seen by st.store.seen.collectAsState()
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        TopBar(st)
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                val p = vm?.current?.collectAsState()?.value
                if (vm != null && p != null) ProfileAvatar(vm, p, 64.dp) else Icon(Icons.Default.AccountCircle, null, Modifier.size(64.dp), tint = XpSub)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(name, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(if (acct.signedIn) acct.label.ifBlank { "Signed in with Google" } else "Not signed in", fontSize = 13.sp, color = XpSub)
                }
            }
            if (!acct.signedIn) SignInCard(st, "Sign in to bring your Home, subscriptions, playlists, liked videos and history.")
            else {
                Shelf(st, "History", st.feed("history") { XpressApi.browse("FEhistory") }, "FEhistory")
                Shelf(st, "Playlists", st.feed("lists") { XpressApi.browse("FEplaylist_aggregation") }, null)
                Shelf(st, "Watch later", st.feed("later") { XpressApi.browse("VLWL") }, "VLWL")
                Shelf(st, "Liked videos", st.feed("liked") { XpressApi.browse("VLLL") }, "VLLL")
            }
            if (seen.isNotEmpty()) {
                Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Watched in Xpress", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("Clear", Modifier.press { st.store.clear() }.padding(8.dp), fontSize = 13.sp, color = XpSub)
                }
                seen.take(30).forEach { s -> SmallCard(s.item, st) { st.open(s.item) } }
            }
            if (acct.signedIn) Box(Modifier.padding(16.dp)) {
                Pill("Sign out", false) { st.scope.launch { st.play.close(); MusicAccount.activeId?.let { MusicAccount.signOut(ctx.applicationContext, it) }; YtMusic.clearCache(); st.forget() } }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Shelf(st: XpState, title: String, f: Feed, all: String?) {
    LaunchedEffect(f) { f.start() }
    if (f.loaded && f.items.isEmpty()) return
    Row(Modifier.fillMaxWidth().then(if (all != null) Modifier.press { st.go(Page.Playlist(all, title)) } else Modifier).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (all != null) Text("View all", fontSize = 13.sp, color = XpSub)
    }
    if (f.failed) Text("Couldn't load. Tap to try again.", Modifier.clickable { f.reload() }.padding(horizontal = 16.dp, vertical = 8.dp), fontSize = 13.sp, color = XpSub)
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(f.items.take(20), key = { it.kind.name + it.id }) { v ->
            Column(Modifier.width(156.dp).press { st.open(v) }) {
                Thumb(st, v, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)))
                Text(v.title, Modifier.padding(top = 6.dp), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(v.channel.ifEmpty { v.meta }, fontSize = 11.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShortsTab(st: XpState, active: Boolean, surface: @Composable () -> Unit) {
    val f = st.feed("shorts") { XpressApi.search("trending shorts", XpressApi.SHORTS)?.let { p -> p.copy(items = p.items.filter { it.kind == XpKind.SHORT }) } }
    LaunchedEffect(f) { f.start() }
    if (f.items.isEmpty()) {
        Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) { if (f.failed) Message("Couldn't load Shorts.", "Try again") { f.reload() } else CircularProgressIndicator(color = XpRed) }
        return
    }
    val pager = rememberPagerState { f.items.size }
    LaunchedEffect(pager.settledPage, active, f.items.size) {
        if (!active) return@LaunchedEffect
        f.items.getOrNull(pager.settledPage)?.let { st.play.open(it, repeat = true) }
        if (pager.settledPage >= f.items.size - 4) f.more()
    }
    VerticalPager(pager, Modifier.fillMaxSize().background(Color.Black)) { i ->
        val v = f.items.getOrNull(i) ?: return@VerticalPager
        val now = st.play.item?.id == v.id && active && pager.settledPage == i
        Box(Modifier.fillMaxSize().clickable { if (now) st.play.toggle() }, Alignment.Center) {
            AsyncImage(v.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (now) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (st.play.firstFrame) 1f else 0f }.background(Color.Black), Alignment.Center) { FitVideo(st.play.ratio) { surface() } }
                if (st.play.loading && st.play.error == null) CircularProgressIndicator(color = Color.White)
                if (!st.play.playing && !st.play.loading && st.play.firstFrame) Icon(Icons.Default.PlayArrow, "Play", Modifier.size(72.dp), tint = Color(0xCCFFFFFF))
                st.play.error?.let { e -> Box(Modifier.background(Color(0xB3000000))) { Message(e, "Try again") { st.play.again() } } }
            }
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)))).padding(16.dp)) {
                Text(v.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(v.meta, fontSize = 12.sp, color = Color(0xFFDDDDDD))
            }
        }
    }
}

/** The picture at its own shape, as big as fits. */
@Composable
private fun FitVideo(ratio: Float, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
        val wide = maxWidth / maxHeight > ratio
        Box(if (wide) Modifier.fillMaxHeight().width(maxHeight * ratio) else Modifier.fillMaxWidth().height(maxWidth / ratio)) { content() }
    }
}

// ───────────── pages ─────────────

@Composable
private fun FindPage(st: XpState) {
    var q by remember { mutableStateOf((st.pages.getOrNull(st.pages.lastIndex - 1) as? Page.Search)?.q.orEmpty()) }
    var hints by remember { mutableStateOf<List<String>>(emptyList()) }
    val focus = remember { FocusRequester() }
    val fm = LocalFocusManager.current
    fun go(text: String) {
        val t = text.trim(); if (t.isEmpty()) return
        fm.clearFocus(); st.pages.removeLastOrNull2(); if (st.pages.lastOrNull() is Page.Search) st.pages.removeLastOrNull2(); st.go(Page.Search(t))
    }
    LaunchedEffect(Unit) { delay(80); runCatching { focus.requestFocus() } }
    LaunchedEffect(q) { if (q.isBlank()) { hints = emptyList(); return@LaunchedEffect }; delay(180); hints = XpressApi.suggestions(q) }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(end = 12.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back") { st.pages.removeLastOrNull2() }
            Row(Modifier.weight(1f).height(42.dp).clip(CircleShape).background(XpCard).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (q.isEmpty()) Text("Search Xpress", fontSize = 15.sp, color = XpSub)
                    BasicTextField(q, { q = it }, Modifier.fillMaxWidth().focusRequester(focus), textStyle = TextStyle(color = Color.White, fontSize = 15.sp), singleLine = true, cursorBrush = SolidColor(XpRed),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go(q) }))
                }
                if (q.isNotEmpty()) RoundIcon(Icons.Default.Close, "Clear", 20.dp) { q = "" }
            }
        }
        LazyColumn { items(hints) { h ->
            Row(Modifier.fillMaxWidth().press { go(h) }.padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null, Modifier.size(20.dp), tint = XpSub)
                Text(h, Modifier.padding(start = 18.dp), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } }
    }
}

private val SearchFilters = listOf("All" to "", "Videos" to XpressApi.VIDEOS, "Shorts" to XpressApi.SHORTS, "Channels" to XpressApi.CHANNELS, "Playlists" to XpressApi.PLAYLISTS, "Live" to XpressApi.LIVE)

@Composable
private fun SearchPage(st: XpState, q: String) {
    var filter by androidx.compose.runtime.saveable.rememberSaveable(q) { mutableStateOf("All") }
    Column {
        BackBar(st, q) { st.go(Page.Find) }
        Chips(SearchFilters.map { it.first }, filter) { filter = it }
        FeedList(st, st.feed("search:$filter:$q") { XpressApi.search(q, SearchFilters.first { it.first == filter }.second) }, empty = "No results for \"$q\".")
    }
}

@Composable
private fun ChannelPage(st: XpState, p: Page.Channel) {
    var tab by androidx.compose.runtime.saveable.rememberSaveable(p.id) { mutableStateOf("Videos") }
    val videos = st.feed("channel:${p.id}") { XpressApi.channel(p.id) }
    Column {
        BackBar(st, p.name.ifEmpty { videos.title })
        FeedList(st, if (tab == "Videos") videos else st.feed("channel-shorts:${p.id}") { XpressApi.channel(p.id, shorts = true) }, empty = "This channel has none.") {
            Column {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(videos.avatar, null, Modifier.size(72.dp).clip(CircleShape).background(XpCard), contentScale = ContentScale.Crop)
                    Text(videos.title.ifEmpty { p.name }, Modifier.padding(start = 16.dp), fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                }
                Chips(listOf("Videos", "Shorts"), tab) { tab = it }
            }
        }
    }
}

@Composable
private fun PlaylistPage(st: XpState, p: Page.Playlist) {
    Column {
        BackBar(st, p.name)
        FeedList(st, st.feed("list:${p.id}") { if (p.id.startsWith("FE")) XpressApi.browse(p.id) else XpressApi.playlist(p.id) }, small = true, listName = p.name, empty = "This playlist is empty.")
    }
}

@Composable
private fun SignInPage(st: XpState, profileId: String) {
    val ctx = LocalContext.current.applicationContext
    GoogleSignInWeb(title = "Sign in to YouTube", onBack = { st.pages.removeLastOrNull2() }, onCookie = { cookie ->
        st.scope.launch {
            MusicSync.refreshLabel(ctx, profileId, cookie)
            clearWebCookies()   // the browser must not carry this account into another profile
            YtMusic.clearCache()
            MusicAccount.signIn(ctx, profileId, cookie)
            ActLog.add("XPRESS", "signed in with Google (same sign-in as Music)")
            st.forget(); st.pages.clear(); st.tab = 0
        }
    })
}

// ───────────── watching ─────────────

@Composable
private fun MiniPlayer(st: XpState, v: XpItem, surface: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Color(0xFF212121))) {
        Row(Modifier.height(60.dp).press(0.985f) { st.big = true }, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(107.dp).fillMaxHeight().background(Color.Black), Alignment.Center) {
                FitVideo(st.play.ratio) { surface() }
                if (!st.play.firstFrame) AsyncImage(v.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(v.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(v.channel, fontSize = 12.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            RoundIcon(if (st.play.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause") { st.play.toggle() }
            RoundIcon(Icons.Default.Close, "Close") { st.play.close() }
        }
        val p = if (st.play.durMs > 0) st.play.posMs.toFloat() / st.play.durMs else 0f
        Box(Modifier.fillMaxWidth().height(2.dp).background(Color(0x33FFFFFF))) { Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).fillMaxHeight().background(XpRed)) }
    }
}

@Composable
private fun WatchPage(st: XpState, v: XpItem, surface: @Composable () -> Unit) {
    var info by remember(v.id) { mutableStateOf<XpInfo?>(null) }
    var triedInfo by remember(v.id) { mutableStateOf(false) }
    LaunchedEffect(v.id) { info = XpressApi.info(v.id); triedInfo = true }
    Column(Modifier.fillMaxSize().background(if (st.full) Color.Black else XpBg).pointerInput(Unit) { detectTapGestures { } }) {
        if (!st.full) Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Color.Black))
        VideoBox(st, v, if (st.full) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(st.play.ratio.coerceIn(0.8f, 16f / 9f)), surface)
        if (!st.full) LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
            item { About(st, v, info) }
            if (st.queue != null) item(key = "queue") {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(XpCard).padding(vertical = 8.dp)) {
                    Text("Next in ${st.queueName}", Modifier.padding(horizontal = 14.dp, vertical = 4.dp), fontSize = 13.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    st.upNext()?.let { n -> SmallCard(n, st) { st.playNext() } } ?: Text("That was the last one.", Modifier.padding(14.dp), fontSize = 14.sp)
                }
            }
            if (info == null && !triedInfo) items(2) { Skeleton() }
            blocks(info?.related.orEmpty()).forEachIndexed { i, b ->
                item(key = "r$i") { when (b) { is Block.One -> if (b.v.kind == XpKind.VIDEO) BigCard(st, b.v) else SmallCard(b.v) { st.open(b.v) }; is Block.Shorts -> ShortsShelf(st, b.list) } }
            }
        }
    }
}

@Composable
private fun About(st: XpState, v: XpItem, info: XpInfo?) {
    val ctx = LocalContext.current
    var more by remember(v.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Column(Modifier.fillMaxWidth().clickable { more = !more }.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(info?.title?.ifEmpty { null } ?: v.title, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = if (more) 6 else 2, overflow = TextOverflow.Ellipsis)
            Text((info?.let { listOf(it.views, it.date).filter { s -> s.isNotEmpty() }.joinToString(" · ") } ?: v.meta) + if (more) "" else "  …more", Modifier.padding(top = 5.dp), fontSize = 12.sp, color = XpSub)
            if (more && !info?.about.isNullOrBlank()) Text(info!!.about, Modifier.padding(top = 10.dp), fontSize = 13.sp, lineHeight = 19.sp, color = Color(0xFFE0E0E0))
        }
        val name = info?.channel?.ifEmpty { null } ?: v.channel
        val id = info?.channelId?.ifEmpty { null } ?: v.channelId
        if (name.isNotEmpty()) Row(Modifier.fillMaxWidth().press(0.985f) { if (id.isNotEmpty()) st.go(Page.Channel(id, name)) }.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(info?.avatar?.ifEmpty { null } ?: v.avatar, null, Modifier.size(38.dp).clip(CircleShape).background(XpCard), contentScale = ContentScale.Crop)
            Text(name, Modifier.padding(start = 12.dp).weight(1f, fill = false), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(info?.subs.orEmpty().substringBefore(' '), Modifier.padding(start = 8.dp), fontSize = 12.sp, color = XpSub)
        }
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Pill("Share", false) {
                runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://youtu.be/${v.id}"), "Share")) }
            }
        }
    }
}

private fun clock(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

@Composable
private fun VideoBox(st: XpState, v: XpItem, modifier: Modifier, surface: @Composable () -> Unit) {
    val p = st.play
    var shown by remember(v.id) { mutableStateOf(false) }
    var touch by remember { mutableIntStateOf(0) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var menu by remember { mutableStateOf(false) }
    var jumped by remember { mutableIntStateOf(0) }
    LaunchedEffect(shown, touch, p.playing, drag != null) { if (shown && p.playing && drag == null) { delay(3_000); shown = false } }
    LaunchedEffect(jumped) { if (jumped != 0) { delay(600); jumped = 0 } }
    Box(modifier.background(Color.Black)) {
        FitVideo(p.ratio) { surface() }
        if (!p.firstFrame) AsyncImage(v.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        Box(Modifier.fillMaxSize().pointerInput(v.id) {
            detectTapGestures(onTap = { shown = !shown }, onDoubleTap = { o -> val back = o.x < size.width / 2; p.jump(if (back) -10_000 else 10_000); jumped = if (back) -1 else 1 })
        })
        if (jumped != 0) Text(if (jumped < 0) "−10 s" else "+10 s", Modifier.align(if (jumped < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 40.dp).clip(CircleShape).background(Color(0x99000000)).padding(12.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold)
        val err = p.error
        if (err != null) Column(Modifier.fillMaxSize().background(Color(0xD9000000)).padding(20.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Text(err, fontSize = 14.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(14.dp)); Pill("Try again", true) { p.again() }
        }
        else if (p.loading && !shown) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White, strokeWidth = 3.dp)
        AnimatedVisibility(shown && err == null, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Color(0x73000000)).then(if (st.full) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier)) {
                Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundIcon(Icons.Default.KeyboardArrowDown, "Close", 30.dp) { if (st.full) st.full = false else st.big = false }
                    if (st.full) Text(v.title, Modifier.weight(1f).padding(horizontal = 8.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) else Spacer(Modifier.weight(1f))
                    RoundIcon(Icons.Default.Settings, "Quality and speed") { menu = true; touch++ }
                }
                Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(34.dp), Alignment.CenterVertically) {
                    RoundIcon(Icons.Default.Replay10, "Back 10 seconds", 32.dp) { p.jump(-10_000); touch++ }
                    Box(Modifier.size(64.dp).press(0.88f) { p.toggle(); touch++ }.clip(CircleShape).background(Color(0x66000000)), Alignment.Center) {
                        if (p.loading) CircularProgressIndicator(Modifier.size(40.dp), color = Color.White, strokeWidth = 3.dp)
                        else Icon(when { p.ended -> Icons.Default.Replay; p.playing -> Icons.Default.Pause; else -> Icons.Default.PlayArrow }, "Play or pause", Modifier.size(44.dp))
                    }
                    RoundIcon(Icons.Default.Forward10, "Forward 10 seconds", 32.dp) { p.jump(10_000); touch++ }
                }
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val at = drag?.let { (it * p.durMs).toLong() } ?: p.posMs
                        Text(if (v.live) "LIVE" else "${clock(at)} / ${clock(p.durMs)}", Modifier.weight(1f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        if (p.size > 0) Text(if (p.quality == XpressPlayer.AUTO) "Auto ${p.size}p" else "${p.size}p", Modifier.press { menu = true }.padding(8.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        RoundIcon(if (st.full) Icons.Default.FullscreenExit else Icons.Default.Fullscreen, "Full screen", 26.dp) { st.full = !st.full; touch++ }
                    }
                    if (!v.live) XpSlider(drag ?: if (p.durMs > 0) p.posMs.toFloat() / p.durMs else 0f, { drag = it }) { drag?.let { p.seekTo((it * p.durMs).toLong()) }; drag = null; touch++ }
                }
            }
        }
    }
    if (menu) PlayMenu(p) { menu = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XpSlider(value: Float, onChange: (Float) -> Unit, onDone: () -> Unit) {
    Slider(value.coerceIn(0f, 1f), onChange, Modifier.fillMaxWidth().height(28.dp), onValueChangeFinished = onDone,
        thumb = { Box(Modifier.size(20.dp), Alignment.Center) { Box(Modifier.size(13.dp).clip(CircleShape).background(XpRed)) } },
        track = { s -> Box(Modifier.fillMaxWidth().height(3.dp).background(Color(0x59FFFFFF))) { Box(Modifier.fillMaxWidth(s.value.coerceIn(0f, 1f)).fillMaxHeight().background(XpRed)) } },
        colors = SliderDefaults.colors(thumbColor = XpRed))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayMenu(p: XpressPlayer, onClose: () -> Unit) {
    ModalBottomSheet(onClose, containerColor = Color(0xFF212121)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Head("Quality")
            if (p.autoWorks) Choice("Auto", "Follows your internet speed", p.quality == XpressPlayer.AUTO) { p.chooseQuality(XpressPlayer.AUTO); onClose() }
            Choice("Highest", "The best your screen can show", p.quality == XpressPlayer.MAX) { p.chooseQuality(XpressPlayer.MAX); onClose() }
            p.sizes.forEach { s -> Choice("${s}p", if (s >= 2160) "4K" else "", p.quality == s) { p.chooseQuality(s); onClose() } }
            if (p.langs.size > 1) { Head("Audio language"); p.langs.forEach { (l, n) -> Choice(n, "", p.lang == l) { p.chooseLang(l); onClose() } } }
            Head("Speed")
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)) { s -> Pill(if (s == 1f) "Normal" else "${s}x", p.speed == s) { p.chooseSpeed(s) } }
            }
        }
    }
}
@Composable private fun Head(t: String) = Text(t, Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp), fontSize = 13.sp, color = XpSub)
@Composable
private fun Choice(name: String, note: String, on: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().press(0.98f, onClick).padding(horizontal = 20.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, fontSize = 16.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
        if (note.isNotEmpty()) Text(note, Modifier.padding(start = 10.dp), fontSize = 12.sp, color = XpSub)
        Spacer(Modifier.weight(1f))
        if (on) Icon(Icons.Default.Check, "Chosen", tint = XpRed)
    }
}
