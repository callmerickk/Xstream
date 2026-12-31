package com.example.streamnest

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.zIndex
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * Xstream Music — laid out like the YouTube Music app: Home / Samples / Explore / Library, a mini player above the bar,
 * Now playing with Song | Video in one player, Up next · Lyrics · Related, and a full-screen video player.
 */

private val MBg = Color(0xFF030303)
private val MCard = Color(0xFF1D1D1D)
private val MSub = Color(0xFFAAAAAA)

internal sealed interface MPage {
    data class Browse(val id: String, val title: String, val item: YtmItem?, val params: String? = null) : MPage
    data object Search : MPage
    data class Explore(val which: String) : MPage
    data class Local(val title: String, val items: List<YtmItem>) : MPage
}

private tailrec fun Context.musicActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.musicActivity()
    else -> null
}

/** One song / album / artist row or card was tapped. */
internal class MusicNav(
    val open: (YtmItem, List<YtmItem>, String?) -> Unit,
    val menu: (YtmItem) -> Unit,
    /** 0.9.59: a song held in Up next: its menu, with its place in the queue. */
    val queueMenu: (YtmItem, Int) -> Unit,
    val push: (MPage) -> Unit,
)

@Composable
fun MusicApp(
    profileId: String,
    profileName: String,
    profileVm: AppViewModel? = null,
    initiallyNowPlaying: Boolean = false,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf("home") }
    val stack = remember { mutableStateListOf<MPage>() }
    val nowOpenState = remember { mutableStateOf(initiallyNowPlaying) }
    var nowOpen by nowOpenState
    // 0.9.16: a tapped song keeps Now playing open until it really plays (it used to drop back to the pill for some).
    var openFor by remember { mutableStateOf<String?>(null) }
    var userClosedAt by remember { mutableLongStateOf(0L) }
    val closeNow: (String) -> Unit = { why -> if (nowOpen) { nowOpen = false; userClosedAt = System.currentTimeMillis(); openFor = null; MusicLog.add("Now playing closed: $why") } }
    val nowTick by MusicPlayer.openNowTick.collectAsStateWithLifecycle()
    LaunchedEffect(nowTick) { if (nowTick > 0 && MusicPlayer.now.value.track != null) nowOpen = true }
    // 0.9.23.1: the notification / Island / widget tap opens the full player even when the song isn't loaded yet
    // (Music was closed, or the song was started from the main app): wait up to 5 s for it.
    val wantPlayer by MusicPlayer.wantPlayer.collectAsStateWithLifecycle()
    LaunchedEffect(wantPlayer, now.track?.id) {
        if (!wantPlayer) return@LaunchedEffect
        if (now.track != null) { nowOpen = true; MusicPlayer.wantPlayer.value = false; MusicLog.add("full player opened from the notification / Island / widget") }
        else { delay(5_000); MusicPlayer.wantPlayer.value = false }
    }
    val ctxR = LocalContext.current
    LaunchedEffect(Unit) { MusicPlayer.restoreSession(ctxR) }   // 0.9.16: last queue back in the pill, paused
    var fullVideo by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<YtmItem?>(null) }
    var menuAt by remember { mutableStateOf<Int?>(null) }   // the place in Up next, when the menu was opened there
    // musicFix1: Up next / Lyrics / Related is a layer of its own in the back stack. It resets once Now playing has slid away.
    val nowSheet = remember { mutableStateOf<Int?>(null) }
    if (Feature.musicFix1) LaunchedEffect(nowOpen) { if (!nowOpen) { delay(350); nowSheet.value = null } }
    var libVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(profileId) { MusicPlayer.init(ctx); MusicLibraryStore.open(ctx, profileId); libVersion++; MusicAccountLibrary.open(ctx, profileId) }
    // 0.9.84 (B6): a guest's taste comes back after a new install; it is kept on the hub when Music goes to the background.
    LaunchedEffect(profileId) { MusicLibraryStore.open(ctx, profileId); GuestTaste.retry(ctx); if (GuestTaste.restore(ctx)) libVersion++ }
    LaunchedEffect(Unit) { MusicEarbuds.start(ctx) }   // 0.9.85 (Sound per earbuds, an extra)
    val tasteLife = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val tasteScope = rememberCoroutineScope()
    DisposableEffect(tasteLife) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) tasteScope.launch(kotlinx.coroutines.NonCancellable) { runCatching { GuestTaste.save(ctx) } } }
        tasteLife.lifecycle.addObserver(o); onDispose { tasteLife.lifecycle.removeObserver(o) }
    }
    // Music prompt 5 (musicLook2): this profile's colour look, Glass and Follow the song.
    if (Feature.musicLook2) LaunchedEffect(profileId) { MusicLook2.load(ctx, profileId) }
    LaunchedEffect(Unit) { while (true) { MusicPlayer.publish(); delay(500) } }

    val nav = remember {
        MusicNav(
            open = { item, list, label ->
                when (item.kind) {
                    YtmKind.SONG, YtmKind.VIDEO -> {
                        SurfTune.view.intValue = SurfTune.SONG   // Surf UI: always sound first
                        if (label == null) MusicPlayer.startRadio(ctx, item) else MusicPlayer.playList(ctx, list, list.indexOf(item), label)
                        scope.launch { MusicLibraryStore.recordPlay(ctx, item); libVersion++ }
                        nowOpen = true   // 0.9.13: tapping any song or video opens Now playing
                        openFor = item.id.removePrefix("yt:"); userClosedAt = 0L
                    }
                    else -> { if (Feature.musicFix1 && nowOpen) nowOpen = false; stack.add(MPage.Browse(item.id, item.title, item, item.params)) }
                }
            },
            menu = { menuAt = null; menuFor = it },
            queueMenu = { i, at -> menuAt = at; menuFor = i },
            push = { if (Feature.musicFix1 && nowOpen) nowOpen = false; stack.add(it) },
        )
    }

    val lifeNow = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(lifeNow) { lifeNow.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { SurfWant.item?.let { SurfWant.item = null; nowOpen = false; stack.add(MPage.Browse(it.id, it.title, it, it.params)) } } }
    val tappedNow = MusicPlayer.now.collectAsStateWithLifecycle().value.track?.id?.removePrefix("yt:")
    LaunchedEffect(tappedNow, openFor) {
        val want = openFor ?: return@LaunchedEffect
        if (tappedNow == want) {
            if (!nowOpen && userClosedAt == 0L) { nowOpen = true; MusicLog.add("Now playing: opened again for the tapped song") }
            openFor = null
        }
    }
    val surf = LocalSurf.current   // Surf UI: the tabs are in the app's own bar, and Music has its own pages and player
    SideEffect { SurfTune.set(ctx, surf) }
    LaunchedEffect(surf, profileId) { MusicWidget.look(ctx); if (surf) { SurfTune.profile(ctx, profileId); SurfRecs.offer(ctx) } }
    BackHandler {
        when {
            surf && SurfTune.sound.value -> SurfTune.sound.value = false
            fullVideo -> { fullVideo = false; if (Feature.musicFix1) MusicLog.add("back: full-screen video closed, now playing stays") }
            menuFor != null -> menuFor = null
            Feature.musicFix1 && nowSheet.value != null -> { nowSheet.value = null; MusicLog.add("back: sheet closed, now playing stays") }
            nowOpen -> closeNow("back")
            stack.isNotEmpty() -> stack.removeAt(stack.lastIndex)
            tab != "home" -> tab = "home"
            else -> onClose()
        }
    }

    // Music prompt 5 (musicLook2): page colour from the look (or the cover with Follow the song) + Glass backdrop.
    val theme = if (Feature.musicLook2) rememberMusicTheme(now.track?.artworkURL) else null
    val lookNow by MusicLook.current.collectAsStateWithLifecycle()
    val spatial = Spatial.on(lookNow)
    val tilt = if (spatial) rememberSpatialTilt() else null
    Box(Modifier.fillMaxSize().background(if (spatial) SpatialColors.Void else theme?.bg ?: MBg)) {
        if (surf) Box(Modifier.fillMaxSize().background(Color(0xFF0A080B)))   // Surf UI: one dark page everywhere
        else if (spatial) SpatialRoom(theme?.accent?.copy(alpha = 1f)?.let { androidx.compose.ui.graphics.lerp(SpatialColors.Navy, it, 0.35f) } ?: SpatialColors.Navy)
        else if (theme?.glass == true) MusicGlassBackdrop(now.track?.artworkURL, theme.bg)
        CompositionLocalProvider(LocalSpatialTilt provides tilt) {
        Column(Modifier.fillMaxSize().then(if (tilt != null) Modifier.spatialTilt(tilt, 0.25f) else Modifier)) {
            // 0.9.19 Spatial: the pages run on under the floating pill (no band behind it; the pill floats on the room).
            Box(Modifier.weight(1f).then(if (spatial && Feature.musicOrbit && !surf) Modifier.extendUnder(110.dp) else Modifier)) {
                if (Feature.musicFix1) {
                    // The tab under the pages stays alive (not drawn), and so does every page under the top one:
                    // Back finds Home, a playlist or the search results as they were.
                    // 0.9.81: each tab keeps its place too (Back from Library to Home finds Home where it was).
                    val tabPlaces = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                    KeptTab(stack.isNotEmpty()) { tabPlaces.SaveableStateProvider("tab:$tab") {
                        when (tab) {
                            "explore" -> if (surf) SurfExploreTab(nav) else ExploreTab(nav)
                            "library" -> if (surf) SurfLibraryTab(nav, libVersion) { libVersion++ } else LibraryTab(nav, libVersion) { libVersion++ }
                            "you" -> if (surf && profileVm != null) SurfYouTab(profileVm, profileName) else HomeTab(profileName, nav, libVersion)
                            else -> if (surf) SurfHomeTab(profileName, nav, libVersion, { val sp = remember(libVersion) { MusicLibraryStore.speedDial().let { if (it.size > 9) it.take(it.size / 9 * 9) else it } }; if (sp.isNotEmpty()) Box(Modifier.padding(top = 22.dp)) { SpeedDial(profileName, sp, nav) } }) { ListenTogetherCard() }
                                else HomeTab(profileName, nav, libVersion)
                        }
                    } }
                    stack.forEachIndexed { i, p ->
                        key(i) {
                            KeptTab(i != stack.lastIndex) {
                                when (p) {
                                    is MPage.Browse -> BrowsePage(p, nav) { stack.removeAt(stack.lastIndex) }
                                    is MPage.Search -> SearchPage(nav, libVersion) { stack.removeAt(stack.lastIndex) }
                                    is MPage.Explore -> ExplorePage(p.which, nav) { stack.removeAt(stack.lastIndex) }
                                    is MPage.Local -> LocalPage(p, nav) { stack.removeAt(stack.lastIndex) }
                                }
                            }
                        }
                    }
                } else when (val p = stack.lastOrNull()) {
                    is MPage.Browse -> BrowsePage(p, nav) { stack.removeAt(stack.lastIndex) }
                    is MPage.Search -> SearchPage(nav, libVersion) { stack.removeAt(stack.lastIndex) }
                    is MPage.Explore -> ExplorePage(p.which, nav) { stack.removeAt(stack.lastIndex) }
                    is MPage.Local -> LocalPage(p, nav) { stack.removeAt(stack.lastIndex) }
                    null -> when (tab) {
                        "samples" -> SamplesTab(nav) { nowOpen = true }
                        "explore" -> ExploreTab(nav)
                        "library" -> LibraryTab(nav, libVersion) { libVersion++ }
                        else -> HomeTab(profileName, nav, libVersion)
                    }
                }
            }
            // Shown while music plays (opening Music with a paused song keeps it hidden until something plays).
            if (Feature.musicOrbit && profileVm != null) {
                var profileOpen by rememberSaveable { mutableStateOf(false) }
                var shownProfile by rememberSaveable { mutableStateOf(profileId) }
                // A different profile was picked from the avatar's switcher: open that profile's Music home.
                LaunchedEffect(profileId) {
                    if (shownProfile != profileId) {
                        shownProfile = profileId
                        stack.clear(); tab = "home"; profileOpen = false
                        MusicLog.add("Orbit: switched profile, opening the Music home of \"$profileName\"")
                    }
                }
                MusicStatsTracker(profileId)
                if (surf) SurfPublish("music", listOf("home", "explore", "library", "you").indexOf(tab).coerceAtLeast(0), hidden = nowOpen || menuFor != null, openNow = { nowOpen = true }) { i ->
                    stack.clear(); tab = listOf("home", "explore", "library", "you")[i]
                }
                else MusicOrbitBar(
                    tab = tab, profileOpen = profileOpen, nowOpen = nowOpen, vm = profileVm,
                    onTab = { stack.clear(); profileOpen = false; tab = it },
                    onMe = { profileOpen = true },
                    onOpenNow = { nowOpen = true },
                )
                if (profileOpen) MusicProfilePage(profileVm, profileName) { profileOpen = false }
            } else {
                var showMini by remember { mutableStateOf(now.playing) }
                LaunchedEffect(now.playing) { if (now.playing) showMini = true }
                if (now.track != null && showMini) MiniPlayer(onOpen = { nowOpen = true })
                MusicBottomBar(tab) { stack.clear(); tab = it }
            }
        }
        // A dark band behind the clock and status icons, so lists never run under them unreadably.
        // 0.9.18: in Spatial the room runs under the clock (edge to edge, only a soft fade for readability).
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Brush.verticalGradient(
            if (spatial) listOf(Color(0x6605070C), Color.Transparent) else listOf(Color(0xF2000000), Color(0xB3000000)))))
        // 0.9.24: the player grows up out of the mini player with a spring, and settles back into it on close.
        AnimatedVisibility(nowOpen,
            // Surf UI: it comes up out of the bar and always goes all the way.
            enter = if (surf) slideInVertically(surfSpring(0.50f, 0.92f)) { it } + androidx.compose.animation.scaleIn(surfSpring(0.50f, 0.92f), initialScale = 0.90f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)) + fadeIn(tween(120)) else if (!Feature.lyrics24) slideInVertically(tween(320)) { it } + fadeIn() else
                slideInVertically(spring(dampingRatio = 0.88f, stiffness = 110f)) { it / 2 } +
                androidx.compose.animation.scaleIn(spring(dampingRatio = 0.88f, stiffness = 110f), initialScale = 0.86f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)) +
                fadeIn(tween(220, delayMillis = 60)),
            exit = if (surf) slideOutVertically(surfSpring(0.44f)) { it } + androidx.compose.animation.scaleOut(surfSpring(0.44f), targetScale = 0.90f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)) else if (!Feature.lyrics24) slideOutVertically(tween(280)) { it } + fadeOut() else
                slideOutVertically(spring(dampingRatio = 0.92f, stiffness = 95f)) { it / 2 } +
                androidx.compose.animation.scaleOut(spring(dampingRatio = 0.92f, stiffness = 95f), targetScale = 0.86f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)) +
                fadeOut(tween(200))) {
            val toArtist: (String) -> Unit = { name ->
                nowOpen = false
                scope.launch {
                    val a = runCatching { YtMusic.search(name, "artists").items.firstOrNull { it.kind == YtmKind.ARTIST } }.getOrNull()
                    if (a != null) stack.add(MPage.Browse(a.id, a.title, a))
                }
            }
            if (surf) SurfNowPlaying(nav, onClose = { closeNow("closed on the page") }, onArtist = toArtist, sheetState = nowSheet)
            else NowPlaying(nav, onClose = { closeNow("closed on the page") }, onFull = { fullVideo = true }, sheetState = nowSheet, onArtist = toArtist)
        }
        if (fullVideo) FullVideo { fullVideo = false }
        if (Feature.listenTogether) ListenRoomLayer(visible = nowOpen && !fullVideo && !(surf && SurfTune.view.intValue >= SurfTune.WIDE))
        val menuLast = xcLast(menuFor)   // still there while the sheet moves away
        MusicSheet(menuFor != null, { menuFor = null }) {
            menuLast?.let { m -> key(m.id) { ItemMenu(m, menuAt, nav, onDone = { menuFor = null; libVersion++ }) } }
        }
        if (surf) SoundSheet(SurfTune.sound.value) { SurfTune.sound.value = false }
        }   // LocalSpatialTilt
    }
}

/** 0.9.19: lays a page out [extra] taller than its slot, so it continues under what is drawn below it (the pill). */
private fun Modifier.extendUnder(extra: androidx.compose.ui.unit.Dp): Modifier = this.layout { m, c ->
    val e = extra.roundToPx()
    val p = m.measure(if (c.hasBoundedHeight) c.copy(minHeight = c.maxHeight + e, maxHeight = c.maxHeight + e) else c)
    layout(p.width, if (c.hasBoundedHeight) c.maxHeight else p.height) { p.place(0, 0) }
}

/** 0.9.17: the Spatial look's tilt for the pages under it (null = another look). */
private val LocalSpatialTilt = androidx.compose.runtime.compositionLocalOf<State<androidx.compose.ui.geometry.Offset>?> { null }

// ─────────────────────────── building blocks ───────────────────────────

/** Spatial ring colour: the cover's colour pushed towards the cool accent, so it always reads on the dark room. */
private fun lerpColor(a: Color, b: Color) = androidx.compose.ui.graphics.lerp(a, b, 0.5f)

@Composable
private fun Art(url: String?, size: Dp, round: Boolean = false, corner: Dp = 6.dp, modifier: Modifier = Modifier) {
    val shape = if (round) CircleShape else RoundedCornerShape(corner)
    Box(modifier.size(size).clip(shape).background(MCard), Alignment.Center) {
        Icon(Icons.Default.MusicNote, null, Modifier.size(size * 0.35f), tint = Color(0x44FFFFFF))
        if (!url.isNullOrBlank()) HdImage(url, null, Modifier.fillMaxSize(), px = if (size >= 200.dp) 1080 else 544)
    }
}

@Composable
private fun SongRow(item: YtmItem, current: Boolean, onMenu: (() -> Unit)?, number: Int? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (number != null) Text("$number", Modifier.width(28.dp), color = MSub, fontSize = 14.sp, textAlign = TextAlign.Center)
        Art(item.coverUrl(), 50.dp, round = item.kind == YtmKind.ARTIST)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(item.title, color = if (current) Color(0xFFFF4E45) else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.subtitle, color = MSub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onMenu != null) IconButton(onMenu) { Icon(Icons.Default.MoreVert, "More", tint = MSub) }
    }
}

@Composable
private fun SectionTitle(title: String, strap: String? = null, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            if (!strap.isNullOrBlank()) Text(strap.uppercase(), color = MSub, fontSize = 11.sp, letterSpacing = 0.8.sp)
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (action != null && onAction != null)
            Text(action, Modifier.clip(RoundedCornerShape(50)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(50)).clickable(onClick = onAction)
                .padding(horizontal = 12.dp, vertical = 5.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** One Home / Explore / Related shelf, drawn the way YouTube Music draws that kind of shelf. */
@Composable
private fun Shelf(shelf: YtmShelf, nav: MusicNav, currentId: String?) {
    if (LocalSurf.current) { SurfShelf(shelf, nav, currentId); return }
    val songs = shelf.items.filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }
    val ctx = LocalContext.current
    val ranked = shelf.style == YtmStyle.RANKED
    val listLike = ranked || shelf.style == YtmStyle.QUICK_PICKS || (shelf.style == YtmStyle.LIST && songs.size >= 4)
    SectionTitle(shelf.title, shelf.strapline, if (songs.size >= 3) "Play all" else null) { MusicPlayer.playList(ctx, songs, 0, shelf.title) }
    val w = LocalConfiguration.current.screenWidthDp.dp
    val spatial = LocalSpatialTilt.current != null
    val rowState = rememberLazyListState()
    when {
        listLike -> LazyHorizontalGrid(GridCells.Fixed(4), Modifier.then(if (spatial) Modifier.padding(horizontal = 12.dp, vertical = 4.dp).spatialGlass(RoundedCornerShape(26.dp)).padding(vertical = 6.dp) else Modifier)
            .height(256.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
            items(shelf.items.size) { i ->
                val it = shelf.items[i]
                Row(Modifier.width(w * 0.88f).spatialPress(spatial), verticalAlignment = Alignment.CenterVertically) {
                    // 0.9.19: "Trending" lists are numbered like YouTube Music.
                    if (ranked) Text("${i + 1}", Modifier.width(30.dp).padding(start = 8.dp), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = SpatialColors.Steel)
                    Box(Modifier.weight(1f)) { SongRow(it, it.id == currentId, { nav.menu(it) }) { nav.open(it, shelf.items, null) } }
                }
            }
        }
        shelf.style == YtmStyle.LIST -> Column(if (spatial) Modifier.padding(horizontal = 12.dp, vertical = 4.dp).spatialGlass(RoundedCornerShape(26.dp)).padding(vertical = 6.dp) else Modifier) {
            shelf.items.forEach { SongRow(it, it.id == currentId, { nav.menu(it) }) { nav.open(it, shelf.items, null) } } }
        else -> LazyRow(state = rowState, contentPadding = PaddingValues(horizontal = 16.dp, vertical = if (spatial) 10.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(shelf.items, key = { i, it -> "$i${it.id}" }) { idx, it ->
                val wide = it.kind == YtmKind.VIDEO || shelf.style == YtmStyle.WIDE_VIDEO_CAROUSEL
                val big = shelf.style == YtmStyle.BIG_DISCOVER || shelf.style == YtmStyle.COMMUNITY_PLAYLIST
                val cw = when { big -> 280.dp; wide -> 260.dp; else -> 150.dp }
                val ch = when { big -> 280.dp; wide -> 146.dp; else -> 150.dp }
                Column(Modifier.width(cw).then(if (spatial) Modifier.coverFlow(rowState, idx).spatialPress() else Modifier)
                    .combinedClickableCompat({ nav.open(it, shelf.items, null) }, { nav.menu(it) })) {
                    val coverShape = if (it.kind == YtmKind.ARTIST) CircleShape else RoundedCornerShape(if (spatial) 18.dp else if (big) 14.dp else 6.dp)
                    Box(Modifier.width(cw).height(ch).then(if (spatial) Modifier.shadow(18.dp, coverShape, ambientColor = Color.Black, spotColor = Color.Black) else Modifier)
                        .clip(coverShape).background(MCard)) {
                        // Community / user playlists: a mosaic of four of their songs' covers (YouTube Music style),
                        // never the uploader's photo.
                        if (it.kind == YtmKind.PLAYLIST && (big || it.id.startsWith("VLPL") || it.id.startsWith("PL"))) PlaylistMosaic(it, Modifier.fillMaxSize())
                        else if (it.coverUrl() != null) HdImage(it.coverUrl(), it.title, Modifier.fillMaxSize(), wide = wide, px = 544)
                        if (spatial) Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(Color(0x2EFFFFFF), Color.Transparent, Color.Transparent)))
                            .border(1.dp, Brush.verticalGradient(listOf(Color(0x4DFFFFFF), Color(0x0AFFFFFF))), coverShape))
                        if (big) Box(Modifier.align(Alignment.BottomEnd).padding(12.dp).size(44.dp).clip(CircleShape).background(Color(0xCCFFFFFF)), Alignment.Center) {
                            Icon(Icons.Default.PlayArrow, "Play", tint = Color.Black)
                        }
                    }
                    Text(it.title, Modifier.padding(top = 8.dp), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        textAlign = if (it.kind == YtmKind.ARTIST) TextAlign.Center else TextAlign.Start, modifier2 = Modifier.fillMaxWidth())
                    Text(it.subtitle, fontSize = 12.5.sp, color = MSub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Text with a second modifier (keeps call sites short). */
@Composable
private fun Text(text: String, modifier: Modifier = Modifier, fontSize: androidx.compose.ui.unit.TextUnit = 14.sp, fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip, textAlign: TextAlign? = null, modifier2: Modifier = Modifier,
    color: Color = Color.White, letterSpacing: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified) =
    androidx.compose.material3.Text(text, modifier.then(modifier2), color = color, fontSize = fontSize, fontWeight = fontWeight, maxLines = maxLines,
        overflow = overflow, textAlign = textAlign, letterSpacing = letterSpacing)

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLong: () -> Unit) = this.combinedClickable(onClick = onClick, onLongClick = onLong)

@Composable
private fun Loading() = Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp) }

@Composable
private fun TopBar(title: String?, onBack: (() -> Unit)?, nav: MusicNav, avatar: String? = null) {
    val dlCtx = LocalContext.current
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = if (onBack != null) 4.dp else 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
        if (title == null) {
            XMusicMark(30.dp)
            Text(Brand.NAME, Modifier.padding(start = 4.dp), fontSize = 21.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
            androidx.compose.material3.Text("Music", Modifier.padding(start = 4.dp), color = Color(0xFFFF8A80), fontSize = 21.sp,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Serif, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
        } else Text(title, Modifier.padding(start = 4.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
        IconButton({ nav.push(MPage.Search) }) { Icon(Icons.Default.Search, "Search", tint = Color.White) }
        // Music prompt 2 (musicOrbit): the profile lives in the orbit pill; top right = Search + Downloads.
        if (Feature.musicOrbit && title == null) IconButton({ MusicDownloads.load(dlCtx); nav.push(MPage.Local("Downloads", MusicDownloads.items.value)) }) { Icon(Icons.Default.Download, "Downloads", tint = Color.White) }
        else if (avatar != null) Box(Modifier.padding(start = 4.dp).size(30.dp).clip(CircleShape).background(Color(0xFF7C4DFF)), Alignment.Center) {
            Text(avatar.take(1).uppercase(), fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

// ─────────────────────────── Home ───────────────────────────

@Composable
private fun HomeTab(profileName: String, nav: MusicNav, libVersion: Int) {
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    var chip by rememberSaveable { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf<YtmPage?>(null) }
    var more by remember { mutableStateOf<List<YtmShelf>>(emptyList()) }
    var cont by remember { mutableStateOf<String?>(null) }
    var loadingMore by remember { mutableStateOf(false) }
    var chips by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    val account = YtmAuth.cacheScope()   // 0.9.14: signing in reloads Home with the account's own sections
    val acct by MusicAccountLibrary.data.collectAsStateWithLifecycle()
    LaunchedEffect(chip, account) {
        page = null; more = emptyList()
        val p = runCatching { YtMusic.home(params = chip) }.getOrNull() ?: YtmPage(emptyList())
        page = p; cont = p.continuation
        // 0.9.19: the rest of Home comes in right away (it used to wait for scrolling to the very end, so most
        // YouTube Music sections never appeared). Up to 8 more parts.
        var c = p.continuation; var n = 0
        while (c != null && n < 8) {
            n++
            val nx = runCatching { YtMusic.home(continuation = c) }.getOrNull() ?: break
            more = (more + nx.shelves).distinctBy { it.title + it.items.firstOrNull()?.id }
            c = nx.continuation?.takeIf { it != c }
        }
        cont = c
        // 0.9.16: the first songs on Home get their address ready (a tap then starts at once).
        YtDirect.prefetchMusic(p.shelves.take(2).flatMap { s -> s.items.filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }.take(2) }.map { it.id.removePrefix("yt:") })
        if (chip == null && p.chips.isNotEmpty()) chips = p.chips
    }
    val speed = remember(libVersion) { MusicLibraryStore.speedDial() }
    val list = rememberLazyListState()
    val nearEnd by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) > list.layoutInfo.totalItemsCount - 4 } }
    LaunchedEffect(nearEnd, cont) {
        val c = cont ?: return@LaunchedEffect
        if (!nearEnd || loadingMore) return@LaunchedEffect
        loadingMore = true
        val p = runCatching { YtMusic.home(continuation = c) }.getOrNull()
        more = more + p?.shelves.orEmpty(); cont = p?.continuation?.takeIf { it != c }
        loadingMore = false
    }
    val curId = now.track?.id?.removePrefix("yt:")
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = if (LocalSpatialTilt.current != null) 126.dp else 16.dp + LocalBarSpace.current)) {
        item { TopBar(null, null, nav, profileName) }
        // Music prompt 5 (musicLook2): "For you now" hero mix from this time of day's plays.
        if (Feature.musicLook2 && chip == null) item {
            val ctxH = LocalContext.current
            val slot by rememberHeroSlot()
            val songs = remember(slot, libVersion) {
                heroPick(MusicLibraryStore.active().history.filter { it.item.kind == YtmKind.SONG || it.item.kind == YtmKind.VIDEO }, { it.playedAt }, { it.item.id }, slot).map { it.item }
            }
            if (songs.isNotEmpty()) MusicHeroCard(slot, songs.first().thumb, heroArtistLine(songs.map { it.subtitle.substringBefore(" • ") }),
                onPlay = { nav.open(songs.first(), songs, slot.title) }, onOpen = { nav.open(songs.first(), songs, slot.title) },
                coverTitle = songs.first().title, coverArtist = songs.first().subtitle.substringBefore(" • "))   // 0.9.59: lets a deleted video's card find its album cover
        }
        // 0.9.26: Listen together right on Home.
        if (Feature.listenTogether && chip == null) item { ListenTogetherCard() }
        if (chips.isNotEmpty()) item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(chips) { _, (label, params) ->
                    val on = chip == params
                    val sp = LocalSpatialTilt.current != null
                    Text(label, Modifier.spatialPress(sp).then(if (sp && !on) Modifier.spatialGlass(RoundedCornerShape(14.dp)) else Modifier.clip(RoundedCornerShape(if (sp) 14.dp else 8.dp)).background(if (on) Color.White else Color(0x1FFFFFFF)))
                        .clickable { chip = if (on) null else params }.padding(horizontal = 13.dp, vertical = 8.dp),
                        fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = if (on) Color.Black else Color.White)
                }
            }
        }
        if (speed.isNotEmpty() && chip == null) item { SpeedDial(profileName, speed, nav) }
        if (chip == null && !BuildConfig.IS_TV) item(key = "scBanner") { MusicShortcutBanner() }   // 0.9.18: until it's on the home screen
        // 0.9.16: signed in: your YouTube Music library right on Home (liked songs first, then your playlists).
        if (chip == null && (acct.liked.isNotEmpty() || acct.playlists.isNotEmpty())) {
            if (acct.liked.isNotEmpty()) item(key = "acctLiked") { Shelf(YtmShelf("Liked songs", "YOUR LIBRARY", YtmStyle.QUICK_PICKS, acct.liked.take(20), null), nav, curId) }
            if (acct.playlists.isNotEmpty()) item(key = "acctPl") { Shelf(YtmShelf("Your playlists", null, YtmStyle.SQUARE_CAROUSEL, acct.playlists.take(20), null), nav, curId) }
        }
        val p = page
        if (p == null) item { Loading() }
        else {
            val shelves = p.shelves + more
            if (shelves.isEmpty()) item { Text("Music couldn't load. Check your connection and pull down to try again.", Modifier.padding(20.dp), color = MSub) }
            shelves.forEachIndexed { i, s -> item(key = "s$i${s.title}") { Shelf(s, nav, curId) } }
            item { ExploreTiles(nav) }
            if (loadingMore) item { Loading() }
        }
    }
}

/** Speed dial: your pinned and most played music, 3 × 3 per page. */
@Composable
private fun SpeedDial(profileName: String, items: List<YtmItem>, nav: MusicNav) {
    // 0.9.20: just the grid (like YouTube Music's first grid): no title above, shuffled on every Home open, and it
    // moves to the next page by itself every 20 s (not while a finger is on it).
    val shuffled = remember(items) { items.shuffled() }
    val pages = shuffled.chunked(9)
    val pager = rememberPagerState { pages.size }
    val dragging by pager.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(pages.size, dragging) {
        if (pages.size < 2 || dragging) return@LaunchedEffect
        while (true) {
            delay(20_000)
            pager.animateScrollToPage((pager.currentPage + 1) % pages.size, animationSpec = tween(700))
        }
    }
    Column(Modifier.padding(top = 10.dp)) {
        HorizontalPager(pager, contentPadding = PaddingValues(horizontal = 16.dp), pageSpacing = 12.dp) { pi ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                pages[pi].chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { it ->
                            val sp = LocalSpatialTilt.current != null
                            val tileShape = RoundedCornerShape(if (sp) 14.dp else 6.dp)
                            Box(Modifier.weight(1f).aspectRatio(1f).spatialPress(sp).then(if (sp) Modifier.shadow(14.dp, tileShape, ambientColor = Color.Black, spotColor = Color.Black) else Modifier)
                                .clip(tileShape).background(MCard).clickable { nav.open(it, pages[pi], null) }) {
                                if (it.coverUrl() != null) HdImage(it.coverUrl(), it.title, Modifier.fillMaxSize(), px = 720)
                                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color(0xCC000000))))
                                Text(it.title, Modifier.align(Alignment.BottomStart).padding(6.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (pages.size > 1) Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.Center) {
            repeat(pages.size) { i -> Box(Modifier.padding(3.dp).size(6.dp).clip(CircleShape).background(if (i == pager.currentPage) Color.White else Color(0x55FFFFFF))) }
        }
    }
}

@Composable
private fun ExploreTiles(nav: MusicNav) {
    SectionTitle("Explore")
    val tiles = listOf(Triple("New releases", Icons.Default.NewReleases, "new"), Triple("Charts", Icons.AutoMirrored.Filled.TrendingUp, "charts"),
        Triple("Moods & genres", Icons.Default.SentimentSatisfied, "moods"))
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (label, icon, which) ->
                    Column(Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF181818)).clickable { nav.push(MPage.Explore(which)) }.padding(14.dp),
                        verticalArrangement = Arrangement.SpaceBetween) {
                        Icon(icon, null, tint = Color.White)
                        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

// ─────────────────────────── Explore ───────────────────────────

@Composable
private fun ExploreTab(nav: MusicNav) {
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    var page by remember { mutableStateOf<YtmPage?>(null) }
    LaunchedEffect(Unit) { page = runCatching { YtMusic.explore() }.getOrNull() ?: YtmPage(emptyList()) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBarSpace.current)) {
        item { TopBar("Explore", null, nav) }
        item { ExploreTiles(nav) }
        val p = page
        if (p == null) item { Loading() } else p.shelves.forEachIndexed { i, s -> item(key = "e$i") { Shelf(s, nav, now.track?.id?.removePrefix("yt:")) } }
    }
}

@Composable
private fun ExplorePage(which: String, nav: MusicNav, onBack: () -> Unit) {
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    var page by remember(which) { mutableStateOf<YtmPage?>(null) }
    LaunchedEffect(which) {
        page = runCatching { when (which) { "charts" -> YtMusic.charts(); "moods" -> YtMusic.moods(); else -> YtMusic.newReleases() } }.getOrNull() ?: YtmPage(emptyList())
    }
    val title = when (which) { "charts" -> "Charts"; "moods" -> "Moods & genres"; else -> "New releases" }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBarSpace.current)) {
        item { TopBar(null, onBack, nav) }
        item { Text(title, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), fontSize = 32.sp, fontWeight = FontWeight.Bold) }
        val p = page
        when {
            p == null -> item { Loading() }
            which == "moods" -> {
                // Mood buttons with a coloured edge, two per row.
                val colors = listOf(0xFFE53935, 0xFF8E24AA, 0xFF1E88E5, 0xFF43A047, 0xFFFB8C00, 0xFFFDD835, 0xFF00ACC1, 0xFFD81B60)
                val all = p.items
                items(all.chunked(2).size) { r ->
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        all.chunked(2)[r].forEachIndexed { k, it ->
                            Row(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF1C1C1C)).clickable { nav.open(it, all, null) }) {
                                Box(Modifier.width(6.dp).fillMaxHeight().background(Color(colors[(r * 2 + k) % colors.size])))
                                Text(it.title, Modifier.align(Alignment.CenterVertically).padding(start = 12.dp), fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                            }
                        }
                        if (all.chunked(2)[r].size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            else -> p.shelves.forEachIndexed { i, s -> item(key = "x$i") { Shelf(s, nav, now.track?.id?.removePrefix("yt:")) } }
        }
    }
}

// ─────────────────────────── Album / playlist / artist ───────────────────────────

@Composable
private fun BrowsePage(p: MPage.Browse, nav: MusicNav, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    var page by remember(p.id) { mutableStateOf<YtmPage?>(null) }
    LaunchedEffect(p.id) { page = runCatching { if (p.params != null && p.id.startsWith("FEmusic_moods")) YtMusic.browseWith(p.id, p.params) else YtMusic.browse(p.id) }.getOrNull() ?: YtmPage(emptyList()) }
    val artist = p.id.startsWith("UC")
    val pg = page
    val head = pg?.header
    val songs = pg?.items.orEmpty().filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }
    val title = head?.title?.ifBlank { null } ?: p.title
    val art = head?.thumb ?: p.item?.thumb
    // Music prompt 3 (musicSearch2): YouTube Music style album and artist pages.
    if (Feature.musicSearch2 && pg != null && (artist || p.id.startsWith("MPRE") || p.item?.kind == YtmKind.ALBUM || p.item?.kind == YtmKind.SINGLE)) {
        val lib = MusicLibraryStore.active()
        if (artist) MusicArtistPage(
            page = pg, fallbackTitle = p.title, fallbackThumb = p.item?.thumb, onBack = onBack,
            onPlay = { s, list -> nav.open(s, list, p.title) }, onRadio = { nav.open(it, emptyList(), null) },
            onOpen = { nav.open(it, emptyList(), null) }, onMenu = { nav.menu(it) },
            subscribed = lib.subscriptions.any { it.id == p.id },
            onSubscribe = { p.item?.let { a -> kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch { MusicLibraryStore.toggleSubscription(ctx, a); Snack.show("Saved to your artists") } } },
            currentId = now.track?.id, modifier = Modifier.statusBarsPadding(),
        ) else MusicAlbumPage(
            page = pg, fallbackTitle = p.title, fallbackThumb = p.item?.thumb, onBack = onBack,
            onPlay = { s, list -> nav.open(s, list, title) }, onOpen = { nav.open(it, emptyList(), null) }, onMenu = { nav.menu(it) },
            saved = lib.liked.any { it.id == p.item?.id },
            onSave = { p.item?.let { i -> kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch { MusicLibraryStore.toggleLiked(ctx, i); Snack.show("Saved to library") } } },
            currentId = now.track?.id, modifier = Modifier.statusBarsPadding(),
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBarSpace.current)) {
        if (artist) item {
            Box(Modifier.fillMaxWidth().height(330.dp)) {
                if (art != null) HdImage(art, title, Modifier.fillMaxSize(), wide = true)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.3f to Color(0x33000000), 1f to if (LocalSpatialTilt.current != null) Color(0xFF070A12) else MBg)))
                Box(Modifier.statusBarsPadding()) { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) } }
                Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                    Text(title, fontSize = 38.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                    if (!head?.subtitle.isNullOrBlank()) Text(head!!.subtitle, color = MSub, fontSize = 13.sp, maxLines = 1)
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Subscribe", Modifier.clip(RoundedCornerShape(50)).background(Color.White).clickable {
                            p.item?.let { a -> kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch { MusicLibraryStore.toggleSubscription(ctx, a); Snack.show("Saved to your artists") } }
                        }.padding(horizontal = 16.dp, vertical = 8.dp), color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        IconButton({ songs.firstOrNull()?.let { MusicPlayer.startRadio(ctx, it) } }) { Icon(Icons.Default.Radio, "Radio", tint = Color.White) }
                        Box(Modifier.size(52.dp).clip(CircleShape).background(Color.White).clickable { MusicPlayer.playList(ctx, songs, 0, title) }, Alignment.Center) {
                            Icon(Icons.Default.PlayArrow, "Play", Modifier.size(30.dp), tint = Color.Black)
                        }
                    }
                }
            }
        } else {
            item { TopBar(null, onBack, nav) }
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Art(art, 240.dp, corner = 8.dp)
                    Text(title, Modifier.padding(top = 16.dp), fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2)
                    Text(head?.subtitle?.ifBlank { null } ?: p.item?.subtitle.orEmpty(), Modifier.padding(top = 4.dp), color = MSub, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 2)
                    Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                        IconButton({ p.item?.let { i -> kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch { MusicLibraryStore.toggleLiked(ctx, i); Snack.show("Saved to library") } } }) { Icon(Icons.Default.BookmarkBorder, "Save", tint = Color.White) }
                        Box(Modifier.size(64.dp).clip(CircleShape).background(Color.White).clickable { MusicPlayer.playList(ctx, songs, 0, title) }, Alignment.Center) {
                            Icon(Icons.Default.PlayArrow, "Play", Modifier.size(36.dp), tint = Color.Black)
                        }
                        IconButton({ MusicPlayer.playList(ctx, songs.shuffled(), 0, title) }) { Icon(Icons.Default.Shuffle, "Shuffle", tint = Color.White) }
                    }
                }
            }
        }
        when {
            pg == null -> item { Loading() }
            artist -> pg.shelves.forEachIndexed { i, s -> item(key = "a$i") { Shelf(s, nav, now.track?.id?.removePrefix("yt:")) } }
            else -> {
                itemsIndexed(songs, key = { i, s -> "t$i${s.id}" }) { i, s ->
                    SongRow(s, now.track?.id == "yt:" + s.id, { nav.menu(s) }, number = i + 1) { nav.open(s, songs, title) }
                }
                if (songs.isEmpty()) item { Text("No songs here.", Modifier.padding(20.dp), color = MSub) }
                pg.shelves.forEachIndexed { i, s -> item(key = "m$i") { Shelf(s, nav, now.track?.id?.removePrefix("yt:")) } }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun LocalPage(p: MPage.Local, nav: MusicNav, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBarSpace.current)) {
        item { TopBar(p.title, onBack, nav) }
        item {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Play all", Modifier.clip(RoundedCornerShape(50)).background(Color.White).clickable { MusicPlayer.playList(ctx, p.items, 0, p.title) }
                    .padding(horizontal = 18.dp, vertical = 9.dp), color = Color.Black, fontWeight = FontWeight.SemiBold)
                Text("Shuffle", Modifier.clip(RoundedCornerShape(50)).background(Color(0x22FFFFFF)).clickable { MusicPlayer.playList(ctx, p.items.shuffled(), 0, p.title) }
                    .padding(horizontal = 18.dp, vertical = 9.dp), fontWeight = FontWeight.SemiBold)
            }
        }
        if (p.items.isEmpty()) item { Text("Nothing here yet.", Modifier.padding(20.dp), color = MSub) }
        itemsIndexed(p.items, key = { i, s -> "l$i${s.id}" }) { _, s -> SongRow(s, now.track?.id == "yt:" + s.id, { nav.menu(s) }) { nav.open(s, p.items, p.title) } }
    }
}

// ─────────────────────────── Search ───────────────────────────

@Composable
private fun SearchPage(nav: MusicNav, libVersion: Int, onBack: () -> Unit) {
    // Music prompt 3 (musicSearch2): the YouTube Music style search screen.
    if (Feature.musicSearch2) {
        MusicSearchScreen(onBack, { i, l -> nav.open(i, l, null) }, { nav.menu(it) }, Modifier.statusBarsPadding())
        return
    }
    val ctx = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    var q by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf("all") }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var results by remember { mutableStateOf<YtmPage?>(null) }
    val recent = remember(libVersion) { MusicLibraryStore.active().recentSearches }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { focus.requestFocus() } }
    LaunchedEffect(q) {
        if (q.isBlank() || q == submitted) { suggestions = emptyList(); return@LaunchedEffect }
        delay(220); suggestions = runCatching { YtMusic.searchSuggestions(q) }.getOrDefault(emptyList())
    }
    LaunchedEffect(submitted, filter) {
        val s = submitted ?: return@LaunchedEffect
        results = null
        results = runCatching { YtMusic.search(s, filter) }.getOrNull() ?: YtmPage(emptyList())
    }
    fun go(text: String) {
        val t = text.trim(); if (t.isEmpty()) return
        q = t; submitted = t; keyboard?.hide()
        kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch { MusicLibraryStore.addRecentSearch(ctx, t) }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
            BasicTextField(q, { q = it; if (it != submitted) submitted = null }, Modifier.weight(1f).focusRequester(focus), singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 17.sp), cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go(q) }),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF212121)).padding(horizontal = 16.dp, vertical = 11.dp)) {
                        if (q.isEmpty()) Text("Search songs, artists, podcasts", color = MSub, fontSize = 16.sp)
                        inner()
                    }
                })
            if (q.isNotEmpty()) IconButton({ q = ""; submitted = null; results = null }) { Icon(Icons.Default.Close, "Clear", tint = Color.White) }
        }
        val res = results
        when {
            submitted != null -> {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(listOf("all" to "All", "songs" to "Songs", "videos" to "Videos", "albums" to "Albums", "artists" to "Artists", "playlists" to "Playlists")) { _, (k, label) ->
                        val on = filter == k
                        Text(label, Modifier.clip(RoundedCornerShape(8.dp)).background(if (on) Color.White else Color(0x1FFFFFFF)).clickable { filter = k }
                            .padding(horizontal = 13.dp, vertical = 7.dp), color = if (on) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
                if (res == null) Loading()
                else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBarSpace.current)) {
                    if (res.items.isEmpty()) item { Text("No results for “$submitted”", Modifier.padding(20.dp), color = MSub) }
                    itemsIndexed(res.items, key = { i, s -> "r$i${s.id}" }) { _, s ->
                        SongRow(s, now.track?.id == "yt:" + s.id, if (s.kind == YtmKind.SONG || s.kind == YtmKind.VIDEO) ({ nav.menu(s) }) else null) { nav.open(s, res.items, null) }
                    }
                }
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBarSpace.current)) {
                itemsIndexed(if (q.isBlank()) recent else suggestions) { _, s ->
                    Row(Modifier.fillMaxWidth().clickable { go(s) }.padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (q.isBlank()) Icons.Default.History else Icons.Default.Search, null, tint = MSub)
                        Text(s, Modifier.weight(1f).padding(start = 18.dp), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Default.NorthWest, "Use", Modifier.size(20.dp).clickable { q = s }, tint = MSub)
                    }
                }
            }
        }
    }
}


// ─────────────────────────── Library ───────────────────────────

@Composable
private fun LibraryTab(nav: MusicNav, libVersion: Int, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val data = remember(libVersion) { MusicLibraryStore.active() }
    val acct by MusicAccountLibrary.data.collectAsStateWithLifecycle()   // 0.9.16: the YouTube Music account's library
    val acctLoading by MusicAccountLibrary.loading.collectAsStateWithLifecycle()
    val likedAll = remember(data, acct) { (data.liked.filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO } + acct.liked).distinctBy { it.id.removePrefix("yt:") } }
    var chip by rememberSaveable { mutableStateOf("Playlists") }
    var newName by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = maxOf(90.dp, LocalBarSpace.current))) {
            item {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Library", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    IconButton({ nav.push(MPage.Local("History", data.history.map { it.item })) }) { Icon(Icons.Default.History, "History", tint = Color.White) }
                    IconButton({ nav.push(MPage.Search) }) { Icon(Icons.Default.Search, "Search", tint = Color.White) }
                }
            }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(listOf("Playlists", "Songs", "Albums", "Artists")) { _, c ->
                        val on = chip == c
                        Text(c, Modifier.clip(RoundedCornerShape(8.dp)).background(if (on) Color.White else Color(0x1FFFFFFF)).clickable { chip = c }
                            .padding(horizontal = 13.dp, vertical = 7.dp), color = if (on) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            item { Text("Recent activity", Modifier.padding(start = 16.dp, top = 18.dp, bottom = 6.dp), color = MSub, fontSize = 13.sp) }
            when (chip) {
                "Playlists" -> {
                    item { LibRow("Liked music", "Auto playlist · ${likedAll.size} songs", likedAll.firstOrNull()?.thumb, Icons.Default.ThumbUp) { nav.push(MPage.Local("Liked music", likedAll)) } }
                    itemsIndexed(data.playlists, key = { _, p -> p.id }) { _, pl ->
                        LibRow(pl.name, "Playlist · ${pl.items.size} songs", pl.items.firstOrNull()?.thumb, Icons.AutoMirrored.Filled.QueueMusic) { nav.push(MPage.Local(pl.name, pl.items)) }
                    }
                    if (acct.playlists.isNotEmpty()) item { Text("From your YouTube Music", Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp), color = MSub, fontSize = 13.sp) }
                    itemsIndexed(acct.playlists, key = { _, p -> "a" + p.id }) { _, pl ->
                        LibRow(pl.title, pl.subtitle.ifBlank { "Playlist" }, pl.thumb, Icons.AutoMirrored.Filled.QueueMusic) { nav.open(pl, emptyList(), null) }
                    }
                    if (acctLoading && acct.at == 0L) item { Text("Bringing your YouTube Music library…", Modifier.padding(16.dp), color = MSub, fontSize = 13.sp) }
                }
                "Songs" -> itemsIndexed((likedAll + data.history.map { it.item } + acct.history).filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }.distinctBy { it.id.removePrefix("yt:") }) { _, s ->
                    SongRow(s, false, { nav.menu(s) }) { nav.open(s, emptyList(), null) }
                }
                "Albums" -> itemsIndexed((acct.albums + data.liked + data.pinned).filter { it.kind == YtmKind.ALBUM || it.kind == YtmKind.SINGLE || it.kind == YtmKind.PLAYLIST }.distinctBy { it.id }) { _, s ->
                    SongRow(s, false, null) { nav.open(s, emptyList(), null) }
                }
                else -> itemsIndexed((acct.artists + data.subscriptions).distinctBy { it.id }) { _, s -> SongRow(s, false, null) { nav.open(s, emptyList(), null) } }
            }
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(18.dp).clip(RoundedCornerShape(50)).background(Color.White).clickable { newName = "" }
            .padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Add, null, tint = Color.Black); Text("New", Modifier.padding(start = 4.dp), color = Color.Black, fontWeight = FontWeight.SemiBold)
        }
        newName?.let { n ->
            NameDialog("New playlist", n, onDone = { name ->
                newName = null
                if (name != null) kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch { MusicLibraryStore.createPlaylist(ctx, name); onChanged() }
            })
        }
    }
}

@Composable
private fun LibRow(title: String, sub: String, art: String?, icon: ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(Brush.linearGradient(listOf(Color(0xFF7C4DFF), Color(0xFFE040FB)))), Alignment.Center) {
            if (art != null) HdImage(art, null, Modifier.fillMaxSize(), px = 544) else Icon(icon, null, tint = Color.White)
        }
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(sub, fontSize = 13.sp, color = MSub)
        }
    }
}

@Composable
private fun NameDialog(title: String, start: String, onDone: (String?) -> Unit) {
    var name by remember { mutableStateOf(start) }
    androidx.compose.ui.window.Dialog({ onDone(null) }) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF212121)).padding(20.dp)) {
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            BasicTextField(name, { name = it }, Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF303030)).padding(12.dp),
                singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(Color.White))
            Row(Modifier.align(Alignment.End).padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Cancel", Modifier.clickable { onDone(null) }.padding(8.dp), color = MSub)
                Text("Create", Modifier.clickable { onDone(name.trim().ifBlank { "New playlist" }) }.padding(8.dp), fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ─────────────────────────── Samples ───────────────────────────

/** Samples: music videos, one per screen, swiped up and down. "Play" plays the full song. */
@Composable
private fun SamplesTab(nav: MusicNav, onPlayed: () -> Unit) {
    val ctx = LocalContext.current
    var items by remember { mutableStateOf<List<YtmItem>>(emptyList()) }
    LaunchedEffect(Unit) {
        val home = runCatching { YtMusic.home() }.getOrNull()
        val ex = runCatching { YtMusic.explore() }.getOrNull()
        items = (home?.shelves.orEmpty() + ex?.shelves.orEmpty()).flatMap { it.items }.filter { it.kind == YtmKind.VIDEO || it.kind == YtmKind.SONG }
            .distinctBy { it.id }.sortedByDescending { it.kind == YtmKind.VIDEO }.take(60)
    }
    if (items.isEmpty()) { Loading(); return }
    val pager = rememberPagerState { items.size }
    VerticalPager(pager, Modifier.fillMaxSize()) { i ->
        val it = items[i]
        val zoom = remember { androidx.compose.animation.core.Animatable(1f) }
        LaunchedEffect(pager.currentPage == i) { if (pager.currentPage == i) zoom.animateTo(1.15f, tween(9000)) else zoom.snapTo(1f) }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HdImage(it.thumb, it.title, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value }, wide = it.kind == YtmKind.VIDEO, px = 1080)   // 0.9.16: was the small blurry picture
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x66000000), 0.5f to Color.Transparent, 1f to Color(0xCC000000))))
            Text("Samples", Modifier.statusBarsPadding().padding(16.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Column(Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 90.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                SideAction(Icons.Default.ThumbUp, "Like") { kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch { MusicLibraryStore.toggleLiked(ctx, it); Snack.show("Saved to Liked music") } }
                SideAction(Icons.AutoMirrored.Filled.PlaylistAdd, "Save") { nav.menu(it) }
                SideAction(Icons.Default.Share, "Share") { shareSong(ctx, it.id, it.title) }
                SideAction(Icons.Default.PlayArrow, "Play") { nav.open(it, items, null); onPlayed() }
            }
            Row(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 80.dp, bottom = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Art(it.coverUrl(), 44.dp)
                Column(Modifier.padding(start = 10.dp)) {
                    Text(it.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(it.subtitle, fontSize = 12.sp, color = Color(0xFFDDDDDD), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun SideAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0x33FFFFFF)), Alignment.Center) { Icon(icon, label, tint = Color.White) }
        Text(label, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
    }
}

private fun shareSong(ctx: Context, id: String, title: String) = runCatching {
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, "$title https://music.youtube.com/watch?v=$id"), "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

// ─────────────────────────── Mini player and bar ───────────────────────────

@Composable
private fun MiniPlayer(onOpen: () -> Unit) {
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    val t = now.track ?: return
    Column(Modifier.fillMaxWidth().then(if (Feature.musicFix1) Modifier.miniPlayerCard() else Modifier).background(Color(0xFF212121)).pointerInput(t.id) {
        var total = 0f
        detectVerticalDragGestures(onDragEnd = { if (total < -30f) onOpen() else if (total > 30f) MusicPlayer.stop(); total = 0f }) { _, dy -> total += dy }
    }.clickable(onClick = onOpen)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Art(t.artworkURL, 42.dp, corner = 4.dp)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(t.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(now.error ?: t.artist, fontSize = 12.sp, color = if (now.error != null) Color(0xFFFF8A80) else MSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (now.buffering) CircularProgressIndicator(Modifier.size(22.dp).padding(2.dp), color = Color.White, strokeWidth = 2.dp)
            else IconButton({ MusicPlayer.toggle() }) { Icon(if (now.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = Color.White) }
            IconButton({ MusicPlayer.next() }) { Icon(Icons.Default.SkipNext, "Next", tint = Color.White) }
        }
        val f = if (now.durMs > 0) (now.posMs.toFloat() / now.durMs).coerceIn(0f, 1f) else 0f
        Box(Modifier.fillMaxWidth().height(2.dp).background(Color(0x22FFFFFF))) { Box(Modifier.fillMaxWidth(f).height(2.dp).background(Color.White)) }
    }
}

@Composable
private fun MusicBottomBar(tab: String, onTab: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Color(0xFF0F0F0F)).navigationBarsPadding().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
        val items = listOf(Triple("home", "Home", Icons.Default.Home), Triple("samples", "Samples", Icons.Default.Slideshow),
            Triple("explore", "Explore", Icons.Default.Explore), Triple("library", "Library", Icons.Default.LibraryMusic))
        (if (Feature.musicFix1) items.filter { it.first != "samples" } else items).forEach { (k, label, icon) ->
            val on = tab == k
            Column(Modifier.weight(1f).clickable { onTab(k) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, label, tint = if (on) Color.White else MSub)
                Text(label, fontSize = 11.sp, color = if (on) Color.White else MSub, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

// ─────────────────────────── Now playing ───────────────────────────

/**
 * The song's colour, like YouTube Music: the most vivid colour in the cover, darkened so white text stays readable.
 */
private suspend fun coverColor(ctx: Context, url: String?): Color = withContext(Dispatchers.IO) {
    if (url == null) return@withContext Color(0xFF2A2A2A)
    runCatching {
        val req = coil.request.ImageRequest.Builder(ctx).data(url).size(48).allowHardware(false).build()
        val bmp = (coil.Coil.imageLoader(ctx).execute(req).drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return@runCatching null
        val buckets = DoubleArray(24); val sums = Array(24) { DoubleArray(3) }
        val hsv = FloatArray(3)
        for (y in 0 until bmp.height step 2) for (x in 0 until bmp.width step 2) {
            val p = bmp.getPixel(x, y)
            android.graphics.Color.colorToHSV(p, hsv)
            if (hsv[2] < 0.12f || (hsv[1] < 0.15f && hsv[2] > 0.9f)) continue
            val w = (hsv[1] * hsv[2]).toDouble() + 0.02
            val b = (hsv[0] / 15f).toInt().coerceIn(0, 23)
            buckets[b] += w
            sums[b][0] += android.graphics.Color.red(p) * w; sums[b][1] += android.graphics.Color.green(p) * w; sums[b][2] += android.graphics.Color.blue(p) * w
        }
        val best = buckets.indices.maxByOrNull { buckets[it] } ?: return@runCatching null
        if (buckets[best] <= 0) return@runCatching null
        val c = android.graphics.Color.rgb((sums[best][0] / buckets[best]).toInt(), (sums[best][1] / buckets[best]).toInt(), (sums[best][2] / buckets[best]).toInt())
        android.graphics.Color.colorToHSV(c, hsv)
        hsv[1] = hsv[1].coerceAtMost(0.75f); hsv[2] = 0.42f
        Color(android.graphics.Color.HSVToColor(hsv))
    }.getOrNull() ?: Color(0xFF2A2A2A)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NowPlaying(nav: MusicNav, onClose: () -> Unit, onFull: () -> Unit, onArtist: (String) -> Unit,
    sheetState: MutableState<Int?> = remember { mutableStateOf(null) }) {
    val ctx = LocalContext.current
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    val videoMode by MusicPlayer.videoMode.collectAsStateWithLifecycle()
    val t = now.track
    val vid = t?.id?.takeIf { it.startsWith("yt:") }?.removePrefix("yt:")
    val isVideo = t?.format == "ytv"
    val counterpart = vid?.let { MusicPlayer.counterparts[it] }
    val videoAvailable = isVideo || counterpart != null
    val showVideo = videoMode && isVideo
    var sheet by (if (Feature.musicFix1) sheetState else remember { mutableStateOf<Int?>(null) })
    var soundOpen by remember { mutableStateOf(false) }   // 0.9.32: the Sound panel
    var drag by remember { mutableStateOf<Float?>(null) }
    var liked by remember(vid) { mutableStateOf(MusicLibraryStore.active().liked.any { it.id == vid }) }
    val base by produceState(Color(0xFF2A2A2A), t?.artworkURL) { value = coverColor(ctx, t?.artworkURL) }
    val color by animateColorAsState(base, tween(700), label = "cover")
    LaunchedEffect(base) { ListenRoomUi.cover.value = base }   // 0.9.35: the Listen together windows use the song's colour
    val nowArt = rememberNowArt(t)   // 0.9.23: up to 1.2 s for the HD cover
    val wifi = remember { runCatching {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
    }.getOrDefault(false) }
    // The picture only downloads while it is on screen; Song = sound only.
    // 0.9.20: Auto quality from the start (the stream adapts by itself to the best the connection allows), so turning
    // to landscape changes nothing in the player: no reload, no buffering. Only picking a quality by hand re-selects.
    LaunchedEffect(showVideo) { MusicPlayer.setVideo(showVideo, Int.MAX_VALUE) }
    DisposableEffect(Unit) { onDispose { MusicPlayer.setVideo(false) } }
    // Turning the phone sideways while the video shows = full screen.
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    LaunchedEffect(landscape, showVideo) { if (landscape && showVideo) onFull() }
    val item = t?.let { YtmItem(if (isVideo) YtmKind.VIDEO else YtmKind.SONG, vid ?: it.id, it.title, it.artist, it.artworkURL) }

    val sTilt = LocalSpatialTilt.current
    // 0.9.24: the player follows a downward drag; the cover spins back in after "Now playing" on the lyrics screen.
    val follow = remember { androidx.compose.animation.core.Animatable(0f) }
    val followScope = rememberCoroutineScope()
    val spinBack = remember { androidx.compose.animation.core.Animatable(0f) }
    val backTick by LyricsHub.backToNow.collectAsStateWithLifecycle()
    LaunchedEffect(backTick) { if (backTick > 0) { spinBack.snapTo(-160f); spinBack.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 90f)) } }
    Box(Modifier.fillMaxSize().background(if (sTilt != null) Brush.verticalGradient(listOf(SpatialColors.Void, SpatialColors.Void)) else Brush.verticalGradient(listOf(color, color.copy(alpha = 0.55f).compositeOverBlack(), MBg)))
        .graphicsLayer { translationY = follow.value; val k = (follow.value / size.height).coerceIn(0f, 1f); scaleX = 1f - 0.06f * k; scaleY = scaleX }
        .pointerInput(Unit) { var total = 0f; detectVerticalDragGestures(onDragEnd = {
            // 0.9.23.1: with Up next / Lyrics / Related open, a swipe down only closes that tray (back to the player);
            // a second swipe down minimises the player.
            // 0.9.24: the player follows the finger and springs back, or closes with a spring.
            val closing = total > 120f && sheet == null
            if (total > 120f) { if (sheet != null) { sheet = null; MusicLog.add("tray swiped down: back to the player") } else onClose() }
            else if (total < -120f && showVideo && sheet == null) onFull()
            if (!closing && Feature.lyrics24) followScope.launch { follow.animateTo(0f, spring(dampingRatio = 0.88f, stiffness = 300f)) }
            total = 0f }, onDragCancel = { total = 0f; followScope.launch { follow.animateTo(0f, spring(dampingRatio = 0.88f, stiffness = 300f)) } }) { _, dy ->
                total += dy
                if (sheet == null && Feature.lyrics24) followScope.launch { follow.snapTo((follow.value + dy).coerceAtLeast(0f)) }
            } }) {
        // 0.9.17 Spatial: the dark room, lit by the cover's colour.
        if (sTilt != null) {
            // 0.9.20: the room takes the cover's colour, with a frosted glass layer over it.
            SpatialRoom(androidx.compose.ui.graphics.lerp(SpatialColors.Navy, color, 0.7f))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x14FFFFFF), Color(0x05FFFFFF), Color(0x26000000)))))
        }
        else if (Feature.musicLook2) MusicNowBackdrop(t?.artworkURL, MBg)   // Music prompt 5: slow blurred cover behind Now playing
        // 0.9.23.1: the tray is smoky glass: the player behind it is blurred (not on low-RAM phones / before Android 12).
        val lightGlass = remember { MusicPerf.lightGlass(ctx) }
        val behindBlur by androidx.compose.animation.core.animateDpAsState(if (sheet != null && sTilt != null && !lightGlass) 26.dp else 0.dp, tween(260), label = "trayBlur")
        Column(Modifier.fillMaxSize().then(if (behindBlur > 0.5.dp) Modifier.blur(behindBlur) else Modifier)
            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 22.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Icons.Default.KeyboardArrowDown, "Close", Modifier.size(30.dp), tint = Color.White) }
                Spacer(Modifier.weight(1f))
                if (vid != null) Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0x33000000)).padding(3.dp)) {
                    Seg("Song", !showVideo) { MusicPlayer.videoMode.value = false }
                    Seg("Video", showVideo, enabled = videoAvailable) {
                        if (isVideo) MusicPlayer.videoMode.value = true
                        else if (counterpart != null) MusicPlayer.swapVersion(ctx, counterpart, asVideo = true)
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton({ item?.let(nav.menu) }) { Icon(Icons.Default.MoreVert, "More", tint = Color.White) }
            }
            Box(Modifier.fillMaxWidth().weight(1f).graphicsLayer { rotationY = spinBack.value; cameraDistance = 14f * density }, Alignment.Center) {
                if (showVideo) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Color.Black), Alignment.Center) {
                        VideoSurface(Modifier.fillMaxSize())
                        if (MusicPlayer.videoSize().width == 0) CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 2.dp)
                        IconButton(onFull, Modifier.align(Alignment.BottomEnd)) { Icon(Icons.Default.Fullscreen, "Full screen", tint = Color.White) }
                    }
                } else if (sTilt != null) {
                    // Spatial (0.9.18): the queue as an endless 3D ring of covers, ringed by the visualiser. Spinning only
                    // chooses; tapping a cover plays it. The ring turns a little with the phone.
                    val q by MusicPlayer.queue.collectAsStateWithLifecycle()
                    // 0.9.60: a little lower and the ring a little smaller, so it stays clear of the Song / Video capsule.
                    Box(Modifier.fillMaxWidth().offset(y = 7.dp).spatialTilt(sTilt, 0.8f), Alignment.Center) {
                        VisualizerRing(now.playing, lerpColor(SpatialColors.Accent, color), Modifier.fillMaxWidth(0.94f).aspectRatio(1f))
                        if (q.isNotEmpty()) CoverRing(q.size, now.index.coerceIn(0, q.lastIndex), onPick = { i ->
                            if (i != now.index) { MusicLog.add("Cover ring: tapped \"${q.getOrNull(i)?.title}\""); MusicPlayer.jumpTo(i) }
                        }) { i, focused ->
                            Box(Modifier.fillMaxSize().background(MCard)) { (if (i == now.index) nowArt else q.getOrNull(i)?.artworkURL)?.let { HdImage(it, q.getOrNull(i)?.title, Modifier.fillMaxSize(), px = if (focused) 1080 else 544, artist = q.getOrNull(i)?.artist.orEmpty()) } }
                        }
                        else SpatialCover(Modifier.size(200.dp), corner = 22.dp) {
                            Box(Modifier.fillMaxSize().background(MCard)) { nowArt?.let { HdImage(it, t?.title.orEmpty(), Modifier.fillMaxSize(), px = 1080) } }
                        }
                    }
                } else {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(MCard)) {
                        nowArt?.let { HdImage(it, t?.title.orEmpty(), Modifier.fillMaxSize(), px = 1080) }
                    }
                }
            }
            // 0.9.26: the two synced lines sit right under the cover, above the song name.
            if (Feature.lyrics24 && !showVideo && t != null) MiniLyrics(t, vid, Modifier.padding(top = 14.dp)) { sheet = 1 }
            // 0.9.35: a small Lyrics button beside (and a little above) the song name: full lyrics even when the two lines are hidden.
            Row(Modifier.fillMaxWidth().padding(top = if (Feature.lyrics24 && !showVideo && t != null) 6.dp else 18.dp), verticalAlignment = Alignment.Top) {
                Text(t?.title ?: "Nothing playing", Modifier.weight(1f).basicMarquee(), fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                if (t != null) Box(Modifier.padding(start = 10.dp).offset(y = (-6).dp).size(34.dp).clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x0FFFFFFF))))
                    .border(1.dp, Brush.verticalGradient(listOf(Color(0x66FFFFFF), Color(0x14FFFFFF))), CircleShape)
                    .clickable { sheet = 1 }, Alignment.Center) {
                    Icon(Icons.Default.Lyrics, "Lyrics", Modifier.size(18.dp), tint = Color.White)
                }
            }
            Text(now.error ?: t?.artist.orEmpty(), Modifier.clickable { t?.artist?.let(onArtist) }, fontSize = 15.sp, color = if (now.error != null) Color(0xFFFF8A80) else Color(0xFFDDDDDD), maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Sound quality: 160 kbps on Wi-Fi (kept the whole song), auto on mobile data.
            if (t != null) Row(Modifier.padding(top = 6.dp).clip(RoundedCornerShape(50)).background(Color(0x33000000)).padding(horizontal = 9.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(if (wifi) Icons.Default.Wifi else Icons.Default.SignalCellularAlt, null, Modifier.size(12.dp), tint = Color(0xFFEEDDDD))
                Text(if (wifi || MusicQuality.hi) " 160 kbps" + (if (wifi) " · Wi-Fi" else " · auto") else " 128 kbps · auto", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFEEDDDD))
            }
            LazyRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Pill(if (liked) Icons.Default.ThumbUp else Icons.Default.ThumbUpOffAlt, if (liked) "Liked" else "Like") {
                    item?.let { i -> kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch { liked = MusicLibraryStore.toggleLiked(ctx, i); if (Feature.musicOrbit) MusicSync.rate(i.id.let { if (it.startsWith("yt:")) it else "yt:$it" }, if (liked) 1 else 0) } }
                } }
                item { Pill(Icons.Default.ThumbDownOffAlt, null) { MusicLog.add("tap: dislike → next song"); MusicPlayer.next(); Snack.show("You won't hear this one again for a while") } }
                // 0.9.26: Listen together, Download, Sleep and Artist (Save / Share / Mix live in the ⋮ menu).
                if (Feature.listenTogether) item {
                    val inRoom by ListenRoom.isMusicRoom.collectAsState()
                    Pill(Icons.Default.Groups, if (inRoom) "Room" else "Listen together") { ListenRoomUi.fromMenu(ctx) }
                }
                item {
                    val dl by MusicDownloads.progress.collectAsState()
                    val saved by MusicDownloads.items.collectAsState()
                    val vidNow = item?.id?.removePrefix("yt:")
                    val p = vidNow?.let { dl[it] }
                    val have = vidNow != null && saved.any { it.id.removePrefix("yt:") == vidNow }
                    Pill(if (have) Icons.Default.DownloadDone else Icons.Default.Download,
                        when { p != null -> "${(p * 100).toInt()}%"; have -> "Downloaded"; else -> "Download" }) {
                        item?.let { i -> if (have) Snack.show("Saved on this phone · Downloads") else MusicDownloads.download(ctx, i) }
                    }
                }
                item { Pill(Icons.Default.Bedtime, "Sleep 30 min") { MusicPlayer.sleepIn(30 * 60_000L); Snack.show("Music stops in 30 minutes") } }
                item { Pill(Icons.Default.Person, "Artist") { t?.artist?.let(onArtist) } }
            }
            val dur = now.durMs.coerceAtLeast(1)
            HeartbeatBar(drag ?: (now.posMs.toFloat() / dur).coerceIn(0f, 1f), now.playing, Modifier.padding(top = 14.dp),
                onDrag = { drag = it }, onDone = { drag?.let { MusicPlayer.seekTo((it * dur).toLong()) }; drag = null })
            Row(Modifier.fillMaxWidth()) {
                Text(clock(drag?.let { (it * dur).toLong() } ?: now.posMs), fontSize = 12.sp, color = Color(0xFFCCCCCC))
                Spacer(Modifier.weight(1f)); Text(clock(now.durMs), fontSize = 12.sp, color = Color(0xFFCCCCCC))
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton({ MusicPlayer.shuffle() }) { Icon(Icons.Default.Shuffle, "Shuffle", tint = if (now.shuffle) Color.White else Color(0x99FFFFFF)) }
                IconButton({ MusicPlayer.previous() }, Modifier.size(56.dp)) { Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(38.dp), tint = Color.White) }
                Box(Modifier.size(74.dp).clip(CircleShape).background(Color.White).clickable { MusicPlayer.toggle() }, Alignment.Center) {
                    if (now.buffering) CircularProgressIndicator(Modifier.size(30.dp), color = Color.Black, strokeWidth = 3.dp)
                    else Icon(if (now.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", Modifier.size(42.dp), tint = Color.Black)
                }
                IconButton({ MusicPlayer.next() }, Modifier.size(56.dp)) { Icon(Icons.Default.SkipNext, "Next", Modifier.size(38.dp), tint = Color.White) }
                IconButton({ MusicPlayer.cycleRepeat() }) {
                    Icon(if (now.repeat == androidx.media3.common.Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "Repeat",
                        tint = if (now.repeat == androidx.media3.common.Player.REPEAT_MODE_OFF) Color(0x99FFFFFF) else Color.White)
                }
            }
            if (sTilt != null) {
                // 0.9.19 Spatial: Up next · Lyrics · Related in one floating glass pill (like the preview).
                Box(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp), Alignment.Center) {
                    SpatialOrnament {
                        // 0.9.32: Lyrics open from the lines under the cover, so this slot is Sound.
                        listOf("Up next", "Sound", "Related").forEachIndexed { i, l ->
                            Text(l, Modifier.clip(RoundedCornerShape(50)).spatialPress().clickable { if (i == 1) soundOpen = true else sheet = i }.padding(horizontal = 16.dp, vertical = 10.dp),
                                fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xE6DDE6F7))
                        }
                    }
                }
            } else Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                listOf("UP NEXT", "SOUND", "RELATED").forEachIndexed { i, l ->
                    Text(l, Modifier.weight(1f).clickable { if (i == 1) soundOpen = true else sheet = i }.padding(vertical = 12.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center, color = Color(0xFFDDDDDD), letterSpacing = 0.8.sp)
                }
            }
        }
        // 0.9.59: the tray opens and closes with one movement and follows the finger.
        val trayTab = xcLast(sheet) ?: 0
        MusicSheet(sheet != null, { sheet = null }, fraction = 0.88f, glass = sTilt != null) {
            if (sTilt != null) SpatialNowSheet(trayTab, vid, t, nav, onTab = { sheet = it }, onClose = { sheet = null })
            else NowSheet(trayTab, vid, t, color, nav, onTab = { sheet = it }, onClose = { sheet = null })
        }
        SoundSheet(soundOpen) { soundOpen = false }
    }
}

/**
 * Xstream Music's progress bar: the part already played is a heartbeat line (it beats while the song plays), the rest a
 * thin line, and the small dot moves forward. Drag anywhere to seek.
 */
@Composable
private fun HeartbeatBar(value: Float, playing: Boolean, modifier: Modifier = Modifier, flat: Boolean = false, onDrag: (Float) -> Unit, onDone: () -> Unit) {
    val inf = rememberInfiniteTransition(label = "beat")
    val beat by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "beat")
    // One beat a second: a quick swell, then rest.
    val rest by androidx.compose.animation.core.animateFloatAsState(if (flat && !playing) 0f else 1f, tween(420), label = "rest")   // Surf UI: a paused song's line lies flat
    val amp = rest * if (!playing) 0.35f else (if (beat < 0.25f) 0.6f + 1.6f * beat else 1f - 0.4f * ((beat - 0.25f) / 0.75f)).coerceIn(0.35f, 1f)
    val cur by rememberUpdatedState(onDrag)
    val done by rememberUpdatedState(onDone)
    Canvas(modifier.fillMaxWidth().height(34.dp).pointerInput(Unit) {
        detectHorizontalDragGestures(onDragEnd = { done() }, onDragCancel = { done() }) { ch, _ -> ch.consume(); cur((ch.position.x / size.width).coerceIn(0f, 1f)) }
    }.pointerInput(Unit) { detectTapGestures { o -> cur((o.x / size.width).coerceIn(0f, 1f)); done() } }) {
        val w = size.width; val mid = size.height / 2f
        val x = (w * value).coerceIn(0f, w)
        drawLine(Color(0x44FFFFFF), androidx.compose.ui.geometry.Offset(x, mid), androidx.compose.ui.geometry.Offset(w, mid), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        val step = 34.dp.toPx(); val h = 11.dp.toPx() * amp
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(0f, mid)
            var s = 0f
            while (s < x) {
                // flat · small bump · spike up · spike down · back to the line
                fun to(fx: Float, fy: Float) { val px = (s + fx * step).coerceAtMost(x); lineTo(px, mid + fy) }
                to(0.30f, 0f); to(0.38f, -h * 0.25f); to(0.44f, 0f); to(0.52f, -h); to(0.60f, h * 0.7f); to(0.66f, 0f); to(1f, 0f)
                s += step
            }
            lineTo(x, mid)
        }
        drawPath(path, Color.White, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        if (Feature.musicFix1) {
            // 0.9.18: the dot is always Xstream red with a soft red glow (any look); the heartbeat line stays white.
            val c = androidx.compose.ui.geometry.Offset(x, mid)
            drawCircle(Color(0x40E50914), 11.dp.toPx(), c)
            drawCircle(Color(0xFFE50914), 6.dp.toPx(), c)
            drawCircle(Color.White.copy(alpha = 0.3f), 7.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
        } else {
            drawCircle(Color.White.copy(alpha = 0.25f * amp), 10.dp.toPx(), androidx.compose.ui.geometry.Offset(x, mid))
            drawCircle(Color.White, 6.dp.toPx(), androidx.compose.ui.geometry.Offset(x, mid))
        }
    }
}

private fun Color.compositeOverBlack(): Color = Color(red * alpha, green * alpha, blue * alpha, 1f)

@Composable
private fun Seg(label: String, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val ctx = LocalContext.current
    Text(label, Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else Color.Transparent)
        .clickable { if (enabled) onClick() else android.widget.Toast.makeText(ctx, "This song has no video", android.widget.Toast.LENGTH_SHORT).show() }
        .padding(horizontal = 18.dp, vertical = 7.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        color = when { on -> Color.Black; enabled -> Color.White; else -> Color(0x66FFFFFF) })
}

@Composable
private fun Pill(icon: ImageVector, label: String?, onClick: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0x26FFFFFF)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, label, Modifier.size(18.dp), tint = Color.White)
        if (label != null) Text(label, Modifier.padding(start = 6.dp), fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

private fun clock(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }

/** The player's picture (a TextureView fed by the music service's player). */
@Composable
private fun VideoSurface(modifier: Modifier) {
    AndroidView(factory = { c -> TextureView(c).also { MusicPlayer.attachVideo(it) } }, modifier = modifier,
        onRelease = { MusicPlayer.detachVideo(it) })
}

/** 0.9.20 Spatial: Up next · Lyrics · Related as a floating glass panel over the dimmed room. */
@Composable
private fun ColumnScope.SpatialNowSheet(tab: Int, vid: String?, t: LiveServer.Track?, nav: MusicNav, onTab: (Int) -> Unit, onClose: () -> Unit) {
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).shadow(10.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).background(MCard)) {
                    t?.artworkURL?.let { HdImage(it, t.title, Modifier.fillMaxSize(), px = 544) }
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(t?.title.orEmpty(), fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t?.artist.orEmpty(), fontSize = 12.sp, color = MSub, maxLines = 1)
                }
                Box(Modifier.size(42.dp).clip(CircleShape).background(Color.White).spatialPress().clickable { MusicPlayer.toggle() }, Alignment.Center) {
                    Icon(if (now.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = Color.Black)
                }
            }
            // Glass segmented pill; the white marker slides to the chosen tab.
            val slide by androidx.compose.animation.core.animateFloatAsState(tab.toFloat(), spring(dampingRatio = 0.8f, stiffness = 420f), label = "tab")
            BoxWithConstraints(Modifier.padding(horizontal = 14.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(50)).background(Color(0x14FFFFFF))
                .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(50)).padding(4.dp)) {
                val w = maxWidth / 3
                Box(Modifier.offset(x = w * slide).width(w).fillMaxHeight().clip(RoundedCornerShape(50)).background(Color.White))
                Row(Modifier.fillMaxSize()) {
                    listOf("Up next", "Lyrics", "Related").forEachIndexed { i, l ->
                        Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50)).clickable { onTab(i) }, Alignment.Center) {
                            Text(l, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (i == tab) Color.Black else Color(0xCCDDE6F7))
                        }
                    }
                }
            }
            Box(Modifier.weight(1f).padding(top = 8.dp)) {
                androidx.compose.animation.Crossfade(tab, label = "sheetTab") { tb ->
                    when (tb) { 0 -> UpNext(nav); 1 -> if (Feature.lyrics24) LyricsPro(vid, t, onClose) else Lyrics(vid, t); else -> Related(vid, nav) }
                }
            }
}

/** Up next · Lyrics · Related, over the player. */
@Composable
private fun NowSheet(tab: Int, vid: String?, t: LiveServer.Track?, color: Color, nav: MusicNav, onTab: (Int) -> Unit, onClose: () -> Unit) {
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(color.copy(alpha = 0.6f).compositeOverBlack(), Color(0xFF0E0E0E))))
        .statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClose).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Art(t?.artworkURL, 42.dp, corner = 4.dp)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(t?.title.orEmpty(), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t?.artist.orEmpty(), fontSize = 12.sp, color = MSub, maxLines = 1)
            }
            IconButton({ MusicPlayer.toggle() }) { Icon(if (now.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = Color.White) }
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("UP NEXT", "LYRICS", "RELATED").forEachIndexed { i, l ->
                Column(Modifier.weight(1f).clickable { onTab(i) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(l, Modifier.padding(vertical = 12.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (i == tab) Color.White else MSub, letterSpacing = 0.8.sp)
                    Box(Modifier.fillMaxWidth(0.7f).height(2.dp).background(if (i == tab) Color.White else Color.Transparent))
                }
            }
        }
        when (tab) {
            0 -> UpNext(nav)
            1 -> if (Feature.lyrics24) LyricsPro(vid, t, onClose) else Lyrics(vid, t)
            else -> Related(vid, nav)
        }
    }
}

/** The parts of this player that Surf UI's own player uses as they are. */
internal object MusicBits {
    @Composable fun Heartbeat(value: Float, playing: Boolean, modifier: Modifier, onDrag: (Float) -> Unit, onDone: () -> Unit) = HeartbeatBar(value, playing, modifier, flat = true, onDrag = onDrag, onDone = onDone)
    @Composable fun Next(nav: MusicNav) = UpNext(nav)
    @Composable fun Near(vid: String?, nav: MusicNav) = Related(vid, nav)
    @Composable fun Picture(modifier: Modifier) = VideoSurface(modifier)
    @Composable fun Row(item: YtmItem, current: Boolean, onMenu: (() -> Unit)?, number: Int? = null, onClick: () -> Unit) = SongRow(item, current, onMenu, number, onClick)
    @Composable fun Mosaic(item: YtmItem, modifier: Modifier) = PlaylistMosaic(item, modifier)
    @Composable fun Name(title: String, start: String, onDone: (String?) -> Unit) = NameDialog(title, start, onDone)
    @Composable fun Wait() = Loading()
}

/** One line of Up next. [key] stays with the song while it moves (the same song can be in the list twice). */
private data class QRow(val key: String, val t: LiveServer.Track, val at: Int)

/**
 * Up next. 0.9.59: drag the = handle to move a song (the others slide out of the way, the list scrolls at its edges);
 * hold a song for its menu. Holding used to take it out of the list.
 */
@Composable
private fun UpNext(nav: MusicNav) {
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    val queue by MusicPlayer.queue.collectAsStateWithLifecycle()
    val label by MusicPlayer.radioLabel.collectAsStateWithLifecycle()
    val chips by MusicPlayer.radioChips.collectAsStateWithLifecycle()
    val chip by MusicPlayer.radioChip.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val list = rememberLazyListState()
    LaunchedEffect(Unit) { list.scrollToItem((now.index).coerceAtLeast(0)) }

    val rows = remember(queue) {
        val seen = HashMap<String, Int>()
        queue.mapIndexed { i, t -> val n = (seen[t.id] ?: 0) + 1; seen[t.id] = n; QRow("${t.id}#$n", t, i) }
    }
    val rowsNow by rememberUpdatedState(rows)
    var local by remember { mutableStateOf<List<QRow>?>(null) }   // the order while a song is being moved
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragTop by remember { mutableFloatStateOf(0f) }           // where the finger holds the row, in the list's own place
    var dropKey by remember { mutableStateOf<String?>(null) }
    var dropY by remember { mutableFloatStateOf(0f) }
    var moved by remember { mutableStateOf(false) }
    val seenLayout = remember { arrayOfNulls<Any>(1) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val shown = local ?: rows
    val curKey = rows.getOrNull(now.index)?.key
    LaunchedEffect(rows) { if (dragKey == null) local = null }

    fun place(key: String) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
    fun step() {
        val k = dragKey ?: return
        val order = local ?: return
        if (seenLayout[0] === list.layoutInfo) return   // the last move isn't laid out yet
        val me = place(k) ?: return
        val mid = dragTop + me.size / 2f
        val over = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key != k && mid >= it.offset && mid < it.offset + it.size } ?: return
        val a = order.indexOfFirst { it.key == k }
        val b = order.indexOfFirst { it.key == over.key }
        if (a < 0 || b < 0 || a == b) return
        seenLayout[0] = list.layoutInfo
        // The list holds on to its first line by key: without this it would scroll along with it.
        val first = list.firstVisibleItemIndex
        if (me.index == first || over.index == first) list.requestScrollToItem(first, list.firstVisibleItemScrollOffset)
        local = order.toMutableList().apply { add(b, removeAt(a)) }
        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
    }
    fun lift(key: String) {
        val me = place(key) ?: return
        local = rowsNow; dragTop = me.offset.toFloat(); moved = false; dropKey = null; seenLayout[0] = null; dragKey = key
        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
    }
    fun drop() {
        val k = dragKey ?: return
        val to = local?.indexOfFirst { it.key == k } ?: -1
        val from = rowsNow.indexOfFirst { it.key == k }
        dropY = place(k)?.let { dragTop - it.offset } ?: 0f
        dropKey = k; dragKey = null
        scope.launch {
            androidx.compose.animation.core.animate(dropY, 0f, 0f, spring(dampingRatio = 0.86f, stiffness = 480f)) { v, _ -> if (dropKey == k) dropY = v }
            if (dropKey == k) dropKey = null
        }
        if (from < 0 || to < 0 || !MusicPlayer.moveItem(from, to)) local = null
    }
    // Near the top or bottom edge the list scrolls under the held song.
    LaunchedEffect(dragKey) {
        val k = dragKey ?: return@LaunchedEffect
        val density = ctx.resources.displayMetrics.density
        val edge = 72f * density
        while (true) {
            androidx.compose.runtime.withFrameNanos { }
            if (!moved) continue
            val size = place(k)?.size ?: continue
            val top = list.layoutInfo.viewportStartOffset + edge
            val bottom = list.layoutInfo.viewportEndOffset - edge
            val push = when {
                dragTop < top -> -((top - dragTop) / edge).coerceAtMost(1f)
                dragTop + size > bottom -> ((dragTop + size - bottom) / edge).coerceAtMost(1f)
                else -> 0f
            }
            if (push != 0f) { list.scroll { scrollBy(push * 12f * density) }; step() }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = LocalBarSpace.current)) {
        if (label.isNotBlank()) item(key = "label") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text("Playing from", fontSize = 12.sp, color = MSub)
                Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        // All · Familiar · Popular · Discover · Deep cuts (the radio's own chips).
        if (chips.isNotEmpty()) item(key = "chips") {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(chips) { _, (l, _) ->
                    val on = l == chip
                    Text(l, Modifier.clip(RoundedCornerShape(10.dp)).background(if (on) Color.White else Color(0x22FFFFFF))
                        .clickable { if (!on) MusicPlayer.pickChip(ctx, l) }.padding(horizontal = 14.dp, vertical = 8.dp),
                        fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = if (on) Color.Black else Color.White)
                }
            }
        }
        itemsIndexed(shown, key = { _, r -> r.key }) { _, r ->
            val q = r.t
            val cur = r.key == curKey
            val held = r.key == dragKey
            val landing = r.key == dropKey
            fun at() = rowsNow.firstOrNull { it.key == r.key }?.at ?: -1
            Row(Modifier.then(if (held || landing) Modifier else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null))
                .zIndex(if (held) 2f else if (landing) 1f else 0f)
                .graphicsLayer {
                    if (held) { translationY = place(r.key)?.let { dragTop - it.offset } ?: 0f; scaleX = 1.02f; scaleY = 1.02f }
                    else if (landing) translationY = dropY
                }
                .fillMaxWidth()
                .then(if (held || landing) Modifier.padding(horizontal = 6.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF2A2E3A)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))
                    else Modifier.background(if (cur) Color(0x22FFFFFF) else Color.Transparent))
                .combinedClickableCompat({ val i = at(); if (i >= 0) MusicPlayer.jumpTo(i) }, {
                    haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    nav.queueMenu(YtmItem(if (q.format == "ytv") YtmKind.VIDEO else YtmKind.SONG, q.id.removePrefix("yt:"), q.title, q.artist, q.artworkURL, durationMs = q.durationMs), at())
                }).padding(start = if (held || landing) 10.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.padding(vertical = 8.dp)) { Art(q.artworkURL, 48.dp, corner = 8.dp); if (cur && now.playing) Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x88000000)), Alignment.Center) { Icon(Icons.Default.GraphicEq, null, tint = Color.White) } }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(q.title, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(q.artist + if (q.durationMs > 0) " · " + clock(q.durationMs) else "", fontSize = 12.5.sp, color = MSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // The handle takes the touch at once, so neither the list, the tray nor the hold menu reacts to it.
                Box(Modifier.size(width = 60.dp, height = 64.dp).pointerInput(r.key) {
                    awaitEachGesture {
                        val d = awaitFirstDown(requireUnconsumed = false)
                        d.consume()
                        lift(r.key)
                        try {
                            while (true) {
                                val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                                if (!c.pressed) { c.consume(); break }
                                val dy = c.position.y - c.previousPosition.y
                                if (dy != 0f && dragKey == r.key) { dragTop += dy; if (!moved) moved = true; step() }
                                c.consume()
                            }
                        } finally { if (dragKey == r.key) drop() }
                    }
                }, Alignment.Center) { Icon(Icons.Default.DragHandle, "Drag to move", tint = if (held) Color.White else MSub) }
            }
        }
    }
}

/** Lyrics: time-synced from LRCLIB (the current line lights up), else YouTube Music's plain lyrics. */
@Composable
private fun Lyrics(vid: String?, t: LiveServer.Track?) {
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    var lines by remember(vid) { mutableStateOf<List<Pair<Long, String>>?>(null) }
    var plain by remember(vid) { mutableStateOf<String?>(null) }
    LaunchedEffect(vid) {
        if (t == null) { lines = emptyList(); return@LaunchedEffect }
        val synced = withContext(Dispatchers.IO) { runCatching { lrclib(t) }.getOrNull() }
        if (!synced.isNullOrEmpty()) { lines = synced; return@LaunchedEffect }
        lines = emptyList()
        if (vid != null) plain = runCatching { YtMusic.next(vid).lyricsBrowseId?.let { YtMusic.lyrics(it) } }.getOrNull()
    }
    val l = lines
    val ctx = LocalContext.current
    // Translate: English under every line (Google's free translation), remembered while the app is open.
    var mode by remember { mutableStateOf(if (Feature.musicFix1) LyricsRoman.savedMode(ctx) else "orig") }
    var tr by remember { mutableStateOf(if (Feature.musicFix1) mode == "en" else LyricsTr.on) }
    val texts = l?.map { it.second }?.takeIf { it.isNotEmpty() } ?: plain?.lines()
    val roman by produceState<List<String>?>(null, mode, vid, texts?.size) {
        value = null
        if (Feature.musicFix1 && mode == "roman" && !texts.isNullOrEmpty()) value = withContext(Dispatchers.IO) { LyricsRoman.lines(vid ?: "", texts) }
    }
    val scriptLabel = remember(texts?.size, vid) { if (Feature.musicFix1) LyricsRoman.scriptLabel(texts) else null }
    fun pick(m: String) { mode = m; tr = m == "en"; LyricsTr.on = tr; LyricsRoman.saveMode(ctx, m) }
    fun shown(i: Int, orig: String): String {
        val r = roman
        return if (mode == "roman" && r != null && r.size == texts?.size) (r.getOrNull(i)?.takeIf { it.isNotBlank() } ?: orig) else orig
    }
    val english by produceState<List<String>?>(null, tr, vid, texts?.size) {
        value = if (tr && !texts.isNullOrEmpty()) withContext(Dispatchers.IO) { LyricsTr.english(vid ?: "", texts) } else null
    }
    fun under(i: Int, orig: String): String? = english?.getOrNull(i)?.takeIf { it.isNotBlank() && !it.equals(orig.trim(), true) }
    Box(Modifier.fillMaxSize()) {
        when {
            l == null -> Loading()
            l.isNotEmpty() -> {
                val cur = l.indexOfLast { it.first <= now.posMs }.coerceAtLeast(0)
                val list = rememberLazyListState()
                LaunchedEffect(cur) { list.animateScrollToItem((cur - 2).coerceAtLeast(0)) }
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), state = list, contentPadding = PaddingValues(top = if (Feature.musicFix1) 64.dp else 20.dp, bottom = 96.dp)) {
                    itemsIndexed(l) { i, (at, text) ->
                        Column(Modifier.fillMaxWidth().clickable { MusicPlayer.seekTo(at) }.padding(vertical = 9.dp)) {
                            if (Feature.musicLook2) MusicLyricLine(shown(i, text).ifBlank { "♪" }, lit = i == cur, distance = i - cur, synced = true, accent = MusicLook.current.value.accent)
                            else Text(shown(i, text).ifBlank { "♪" }, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = if (i == cur) Color.White else Color(0x66FFFFFF))
                            under(i, text)?.let { e -> Text(e, Modifier.padding(top = 3.dp), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = if (i == cur) Color(0xFFFFE0D8) else Color(0x55FFFFFF)) }
                        }
                    }
                }
            }
            !plain.isNullOrBlank() -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), contentPadding = PaddingValues(top = if (Feature.musicFix1) 64.dp else 20.dp, bottom = 96.dp)) {
                itemsIndexed(plain!!.lines()) { i, line ->
                    Column(Modifier.padding(vertical = 3.dp)) {
                        Text(shown(i, line), fontSize = 18.sp, color = Color(0xFFDDDDDD))
                        under(i, line)?.let { e -> Text(e, fontSize = 15.sp, color = Color(0x99FFE0D8)) }
                    }
                }
            }
            else -> Text("Lyrics aren't available for this song.", Modifier.padding(24.dp), color = MSub)
        }
        if (Feature.musicFix1 && (!l.isNullOrEmpty() || !plain.isNullOrBlank())) LyricsModeBar(mode, scriptLabel, Modifier.align(Alignment.TopCenter)) { pick(it) }
        if (!l.isNullOrEmpty() || !plain.isNullOrBlank()) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF)).clickable {
                val body = (l?.joinToString("\n") { it.second } ?: plain.orEmpty()).take(1500)
                runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${t?.title} · ${t?.artist}\n\n$body"), "Share lyrics").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }.padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Share, null, Modifier.size(18.dp), tint = Color.White); Text("Share", Modifier.padding(start = 8.dp), fontWeight = FontWeight.SemiBold)
            }
            Row(Modifier.clip(RoundedCornerShape(50)).background(if (tr) Color.White else Color(0x33FFFFFF)).clickable { if (Feature.musicFix1) pick(if (tr) "roman" else "en") else { tr = !tr; LyricsTr.on = tr } }
                .padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Translate, null, Modifier.size(18.dp), tint = if (tr) Color.Black else Color.White)
                Text(if (tr && english == null) "Translating…" else "Translate", Modifier.padding(start = 8.dp), fontWeight = FontWeight.SemiBold, color = if (tr) Color.Black else Color.White)
            }
        }
    }
}

/** Lyrics in English, line by line (Google's free translation), cached per song. */
internal object LyricsTr {
    @Volatile var on = false
    private val cache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    fun english(key: String, lines: List<String>): List<String>? {
        cache[key]?.let { if (it.size == lines.size) return it }
        val out = ArrayList<String>()
        // In chunks (the service takes ~4,000 characters a request); one line per row so the lines stay matched.
        var chunk = ArrayList<String>()
        fun flush(): Boolean {
            if (chunk.isEmpty()) return true
            val q = chunk.joinToString("\n")
            val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=en&dt=t&q=" + java.net.URLEncoder.encode(q, "UTF-8")
            val body = runCatching { Api.http.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()).execute().use { it.body?.string() } }.getOrNull() ?: return false
            val arr = runCatching { (Api.json.parseToJsonElement(body) as JsonArray)[0] as JsonArray }.getOrNull() ?: return false
            val joined = arr.joinToString("") { seg -> ((seg as? JsonArray)?.getOrNull(0) as? JsonPrimitive)?.contentOrNull.orEmpty() }
            val parts = joined.split("\n")
            for (i in chunk.indices) out += parts.getOrNull(i)?.trim().orEmpty()
            chunk = ArrayList(); return true
        }
        var len = 0
        for (line in lines) {
            if (len + line.length > 3500) { if (!flush()) return null; len = 0 }
            chunk += line.ifBlank { "·" }; len += line.length + 1
        }
        if (!flush()) return null
        cache[key] = out
        return out
    }
}

private fun lrclib(t: LiveServer.Track): List<Pair<Long, String>>? {
    val name = t.title.replace(Regex("\\s*[(\\[].*?[)\\]]"), "").trim()
    val artist = t.artist.substringBefore(",").substringBefore("&").substringBefore(" • ").trim()
    val url = "https://lrclib.net/api/search?track_name=" + java.net.URLEncoder.encode(name, "UTF-8") + "&artist_name=" + java.net.URLEncoder.encode(artist, "UTF-8")
    val body = Api.http.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", "Xstream Music").build()).execute().use { it.body?.string() } ?: return null
    val arr = Api.json.parseToJsonElement(body) as? JsonArray ?: return null
    val synced = arr.mapNotNull { (it as? JsonObject)?.get("syncedLyrics") as? JsonPrimitive }.firstNotNullOfOrNull { it.contentOrNull?.takeIf { s -> s.isNotBlank() } } ?: return null
    val re = Regex("\\[(\\d+):(\\d+)(?:[.:](\\d+))?]\\s*(.*)")
    return synced.lines().mapNotNull { line ->
        re.matchEntire(line.trim())?.let { m ->
            val ms = m.groupValues[1].toLong() * 60_000 + m.groupValues[2].toLong() * 1000 + (m.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0)
            ms to m.groupValues[4]
        }
    }
}

@Composable
private fun Related(vid: String?, nav: MusicNav) {
    var page by remember(vid) { mutableStateOf<YtmPage?>(null) }
    LaunchedEffect(vid) {
        page = runCatching { vid?.let { YtMusic.next(it).relatedBrowseId }?.let { YtMusic.related(it) } }.getOrNull() ?: YtmPage(emptyList())
    }
    val p = page
    if (p == null) { Loading(); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = LocalBarSpace.current)) {
        if (p.shelves.isEmpty()) item { Text("Nothing related found.", Modifier.padding(20.dp), color = MSub) }
        p.shelves.forEachIndexed { i, s -> item(key = "rel$i") { Shelf(s, nav, vid) } }
    }
}

// ─────────────────────────── ⋮ menu ───────────────────────────

/** The menu of a song (or album, artist…). [at] = its place in Up next when it was held there. */
@Composable
private fun ColumnScope.ItemMenu(item: YtmItem, at: Int?, nav: MusicNav, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var pick by remember { mutableStateOf(false) }
    var sleep by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }   // the row that is looking something up
    val vid = item.id.removePrefix("yt:")
    val song = item.kind == YtmKind.SONG || item.kind == YtmKind.VIDEO
    var liked by remember { mutableStateOf(MusicLibraryStore.active().liked.any { it.id.removePrefix("yt:") == vid }) }
    val playingIt = MusicPlayer.now.collectAsStateWithLifecycle().value.track?.id?.removePrefix("yt:") == vid
    /** Its place in Up next now (the list may have changed since the hold). */
    fun place(): Int { val q = MusicPlayer.queue.value; return if (at != null && q.getOrNull(at)?.id?.removePrefix("yt:") == vid) at else q.indexOfFirst { it.id.removePrefix("yt:") == vid } }
    fun io(block: suspend () -> Unit) = kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch { block(); onDone() }
    Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Art(item.coverUrl(), 52.dp, round = item.kind == YtmKind.ARTIST, corner = 12.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(item.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White)
            Text(item.subtitle + if (at != null && item.durationMs > 0) " · " + clock(item.durationMs) else "", fontSize = 12.5.sp, color = MSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (song) IconButton({
            kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
                liked = MusicLibraryStore.toggleLiked(ctx, item)
                if (Feature.musicOrbit) MusicSync.rate("yt:$vid", if (liked) 1 else 0)
            }
        }) { Icon(if (liked) Icons.Default.ThumbUp else Icons.Default.ThumbUpOffAlt, if (liked) "Liked" else "Like", tint = Color.White) }
        IconButton(onDone) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
    }
    Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 10.dp)) {
        when {
            pick -> {
                val lists = MusicLibraryStore.active().playlists
                if (!liked) MenuRow(Icons.Default.ThumbUp, "Liked music") { io { MusicLibraryStore.toggleLiked(ctx, item); Snack.show("Saved to Liked music") } }
                lists.forEach { pl -> MenuRow(Icons.AutoMirrored.Filled.QueueMusic, pl.name) { io { MusicLibraryStore.addToPlaylist(ctx, pl.id, item); Snack.show("Saved to ${pl.name}") } } }
                MenuRow(Icons.Default.Add, "New playlist") { io { val p = MusicLibraryStore.createPlaylist(ctx, item.title + " mix"); MusicLibraryStore.addToPlaylist(ctx, p.id, item); Snack.show("Saved to ${p.name}") } }
            }
            sleep -> listOf(5, 10, 15, 30, 45, 60).forEach { m ->
                MenuRow(Icons.Default.Bedtime, "$m minutes") { MusicPlayer.sleepIn(m * 60_000L); Snack.show("Music stops in $m minutes"); onDone() }
            }
            else -> {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (at != null && playingIt) BigAction(Icons.Default.Radio, "Start mix", Modifier.weight(1f)) { MusicPlayer.startRadio(ctx, item); onDone() }
                    else BigAction(Icons.AutoMirrored.Filled.PlaylistAdd, "Play next", Modifier.weight(1f)) {
                        val i = if (at != null) place() else -1
                        if (i >= 0) MusicPlayer.moveToNext(i) else { MusicPlayer.addNext(ctx, item); Snack.show("Plays next") }
                        onDone()
                    }
                    BigAction(Icons.Default.BookmarkBorder, "Save to playlist", Modifier.weight(1f)) { pick = true }
                    BigAction(Icons.Default.Share, "Share", Modifier.weight(1f)) { shareSong(ctx, item.id, item.title); onDone() }
                }
                if (at != null && !playingIt && !ListenRoom.isMusicRoom.value)
                    MenuRow(Icons.Default.RemoveCircleOutline, "Remove from Up next", Color(0xFFFF6B66)) { place().let { if (it >= 0) MusicPlayer.removeAt(it) }; onDone() }
                if (at == null || !playingIt) MenuRow(Icons.Default.Radio, "Start mix") { MusicPlayer.startRadio(ctx, item); onDone() }
                if (at == null) MenuRow(Icons.AutoMirrored.Filled.QueueMusic, "Add to queue") { MusicPlayer.addToQueue(ctx, item); Snack.show("Added to queue"); onDone() }
                if (Feature.listenTogether && ListenRoomUi.menuApplies(item))
                    MenuRow(Icons.Default.Groups, if (ListenRoom.isMusicRoom.value) "Listen together · invite" else "Listen together") { ListenRoomUi.fromMenu(ctx); onDone() }
                if (song) {
                    val saved by MusicDownloads.items.collectAsState()
                    val have = saved.firstOrNull { it.id.removePrefix("yt:") == vid }
                    MenuRow(if (have != null) Icons.Default.DownloadDone else Icons.Default.Download, if (have != null) "Remove download" else "Download") {
                        if (have != null) { MusicDownloads.remove(ctx, have); Snack.show("Download removed") } else MusicDownloads.download(ctx, item)
                        onDone()
                    }
                    MenuRow(Icons.Default.Album, if (busy == "album") "Opening the album…" else "Go to album") {
                        if (busy == null) {
                            busy = "album"
                            kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
                                val al = runCatching { YtMusic.albumOf(item) }.getOrNull()
                                onDone()
                                if (al != null) nav.push(MPage.Browse(al.id, al.title, al)) else Snack.show("No album found for this song")
                            }
                        }
                    }
                } else MenuRow(Icons.Default.LibraryAdd, if (liked) "Remove from library" else "Save to library") { io { Snack.show(if (MusicLibraryStore.toggleLiked(ctx, item)) "Saved to library" else "Removed from library") } }
                if (item.kind != YtmKind.ARTIST) MenuRow(Icons.Default.Person, if (busy == "artist") "Opening the artist…" else "Go to artist") {
                    if (busy == null) {
                        busy = "artist"
                        kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
                            val name = item.subtitle.substringAfter("Song • ").substringAfter("Video • ").substringBefore(" • ").substringBefore(",").substringBefore(" & ")
                            val a = runCatching { YtMusic.search(name, "artists").items.firstOrNull { it.kind == YtmKind.ARTIST } }.getOrNull()
                            onDone()
                            if (a != null) nav.push(MPage.Browse(a.id, a.title, a)) else Snack.show("Couldn't open the artist")
                        }
                    }
                }
                // Surf UI: the player's pill holds the lyrics again, so its sound settings are here.
                if (LocalSurf.current && playingIt) MenuRow(Icons.Default.Equalizer, "Equaliser, song fade and speed") { onDone(); SurfTune.sound.value = true }
                MenuRow(Icons.Default.PushPin, "Pin to speed dial") { io { MusicLibraryStore.togglePinned(ctx, item); Snack.show("Pinned to Speed dial") } }
                MenuRow(Icons.Default.Bedtime, "Sleep timer") { sleep = true }
                MenuRow(Icons.Default.ClearAll, "Dismiss queue") { MusicPlayer.dismissQueue(); onDone() }
            }
        }
    }
}

@Composable
private fun BigAction(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(modifier.clip(shape).background(Color(0x1AFFFFFF)).border(1.dp, Color(0x1FFFFFFF), shape).clickable(onClick = onClick).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = Color.White)
        Text(label, Modifier.padding(top = 6.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
    }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, tint: Color = Color.White, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint)
        Text(label, Modifier.padding(start = 18.dp), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = tint)
    }
}

// ─────────────────────────── Full-screen video ───────────────────────────

/**
 * Full screen (landscape), the same look and gestures as Xstream's own player (0.9.13): title top-left, clock · lock ·
 * quality · close top-right, a big play / pause in the middle, a thin red seek bar with "Ends at" at the bottom.
 * Pinch = zoom, slide the left third = brightness, the right third = volume, slide up from the middle = Up next
 * (follows the finger, like YouTube), double-tap the sides = ±10 s. Same player: nothing reloads.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FullVideo(onExit: () -> Unit) {
    val ctx = LocalContext.current
    val act = ctx.musicActivity()
    val scope = rememberCoroutineScope()
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    var controls by remember { mutableStateOf(true) }
    var poke by remember { mutableIntStateOf(0) }
    var locked by remember { mutableStateOf(false) }
    var aspect by remember { mutableIntStateOf(0) }   // 0 original · 1 zoomed to fill (crops) · 2 cinematic zoom
    var pinchLive by remember { mutableFloatStateOf(1f) }
    var quality by remember { mutableStateOf<Int?>(null) }   // null = keep what plays (changing it re-buffers)
    var qualityMenu by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    var hintAt by remember { mutableLongStateOf(0L) }
    var seekAcc by remember { mutableIntStateOf(0) }
    var hud by remember { mutableStateOf<Pair<Boolean, Float>?>(null) }   // (brightness?, level)
    val sheet = remember { androidx.compose.animation.core.Animatable(0f) }
    var sheetDrag by remember { mutableFloatStateOf(-1f) }
    val sheetP = if (sheetDrag >= 0f) sheetDrag else sheet.value
    DisposableEffect(Unit) {
        act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        act?.window?.let { w -> WindowCompat.getInsetsController(w, w.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars()); systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE } }
        // Like Xstream: full screen starts at 50 % brightness; leaving it gives the phone its own brightness back.
        act?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = 0.5f } }
        onDispose {
            act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            act?.window?.let { w -> WindowCompat.getInsetsController(w, w.decorView).show(WindowInsetsCompat.Type.systemBars()) }
            act?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
        }
    }
    LaunchedEffect(quality) { quality?.let { MusicPlayer.setVideo(true, it) } }
    LaunchedEffect(controls, now.playing, poke) { if (controls && now.playing) { delay(3500); controls = false } }
    LaunchedEffect(hintAt) { if (hint != null) { delay(800); hint = null; seekAcc = 0 } }
    fun openSheet(open: Boolean) = scope.launch {
        if (open) controls = false
        sheet.animateTo(if (open) 1f else 0f, if (open) androidx.compose.animation.core.spring(dampingRatio = 0.86f, stiffness = 420f) else tween(200))
    }
    BackHandler(enabled = !Feature.musicFix1 || sheetP > 0f) { if (sheetP > 0f) openSheet(false) else onExit() }
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    val vs = MusicPlayer.videoSize()
    val ar = if (vs.width > 0 && vs.height > 0) vs.width * vs.pixelWidthHeightRatio / vs.height else 16f / 9f

    Box(Modifier.fillMaxSize().background(Color.Black)
        .pointerInput(locked) {
            var lastTapAt = 0L; var lastTapX = 0f
            var tapJob: kotlinx.coroutines.Job? = null
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (sheet.value > 0.01f) {   // Up next is open: swipes there scroll it, never brightness / volume
                    do { val e = awaitPointerEvent() } while (e.changes.any { it.pressed })
                    return@awaitEachGesture
                }
                val start = down.position
                val third = size.width / 3f
                val slop = viewConfiguration.touchSlop
                var mode = 0   // 0 tap · 1 level · 3 pinch · 5 up next
                var level = 0f
                val left = start.x < third
                val right = start.x > third * 2
                var lastY = start.y; var lastT = down.uptimeMillis; var vel = 0f
                while (true) {
                    val ev = awaitPointerEvent()
                    val pressed = ev.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    if (locked) continue
                    if (pressed.size >= 2) {
                        mode = 3
                        val a = pressed[0]; val b = pressed[1]
                        val d0 = (a.previousPosition - b.previousPosition).getDistance()
                        val d1 = (a.position - b.position).getDistance()
                        if (d0 > 0f) pinchLive = (pinchLive * d1 / d0).coerceIn(0.5f, 2f)
                        ev.changes.forEach { it.consume() }
                        continue
                    }
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: pressed.first()
                    val delta = c.position - start
                    when (mode) {
                        0 -> if (kotlin.math.abs(delta.y) > slop && kotlin.math.abs(delta.y) > kotlin.math.abs(delta.x)) {
                            if (!left && !right) { if (delta.y < 0) { mode = 5; controls = false } }
                            else {
                                mode = 1
                                level = if (left) act?.window?.attributes?.screenBrightness?.let { if (it < 0f) 0.5f else it } ?: 0.5f
                                else audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol
                            }
                        }
                        1 -> {
                            level = (level - (c.position.y - c.previousPosition.y) / (size.height * 0.8f)).coerceIn(0f, 1f)
                            if (left) act?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = level.coerceAtLeast(0.01f) } }
                            else audio.setStreamVolume(AudioManager.STREAM_MUSIC, (level * maxVol).toInt(), 0)
                            hud = left to level
                            c.consume()
                        }
                        5 -> {
                            sheetDrag = ((start.y - c.position.y) / (size.height * 0.55f)).coerceIn(0f, 1f)
                            val t = c.uptimeMillis
                            if (t > lastT) { vel = (lastY - c.position.y) / (t - lastT); lastY = c.position.y; lastT = t }
                            c.consume()
                        }
                    }
                }
                when (mode) {
                    0 -> {
                        val t = android.os.SystemClock.uptimeMillis()
                        if (locked) { controls = !controls; poke++ }
                        else if (sheet.value > 0.5f) openSheet(false)
                        else if (t - lastTapAt < 300 && kotlin.math.abs(start.x - lastTapX) < 120.dp.toPx()) {
                            tapJob?.cancel(); lastTapAt = 0L
                            when {
                                left || right -> {
                                    val step = if (right) 10 else -10
                                    MusicPlayer.seekTo((MusicPlayer.now.value.posMs + step * 1000L).coerceAtLeast(0))
                                    seekAcc = if ((seekAcc > 0) == (step > 0)) seekAcc + step else step
                                    hint = if (seekAcc > 0) "+$seekAcc s" else "−${-seekAcc} s"; hintAt = t
                                }
                                else -> { MusicPlayer.toggle(); hint = if (MusicPlayer.now.value.playing) "❚❚" else "▶"; hintAt = t }
                            }
                        } else {
                            lastTapAt = t; lastTapX = start.x
                            tapJob?.cancel()
                            tapJob = scope.launch { delay(260); controls = !controls; poke++ }
                        }
                    }
                    1 -> hud = null
                    3 -> {
                        // Like Xstream: spread = Zoomed to fill (crops, never stretches), again = Cinematic zoom; pinch = back.
                        val was = aspect
                        if (pinchLive > 1.12f) aspect = (aspect + 1).coerceAtMost(2) else if (pinchLive < 0.9f) aspect = (aspect - 1).coerceAtLeast(0)
                        pinchLive = 1f
                        if (aspect != was) { hint = listOf("Original", "Zoomed to fill", "Cinematic zoom")[aspect]; hintAt = android.os.SystemClock.uptimeMillis() }
                    }
                    5 -> {
                        val p = sheetDrag.coerceAtLeast(0f)
                        val open = p > 0.3f || (vel > 0.6f && p > 0.05f)
                        scope.launch { sheet.snapTo(p); sheetDrag = -1f; openSheet(open) }
                    }
                }
            }
        }, Alignment.Center) {
        BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
            val wr = maxWidth.value; val hr = maxHeight.value
            val cover = if (hr > 0f) maxOf(wr / (hr * ar), hr * ar / wr) else 1f
            val target = when (aspect) { 1 -> cover; 2 -> cover * 1.18f; else -> 1f }
            val sc by androidx.compose.animation.core.animateFloatAsState(target, tween(260), label = "aspect")
            val live = (sc * pinchLive).coerceIn(0.8f, cover * 1.4f)
            Box(Modifier.aspectRatio(ar).graphicsLayer { scaleX = live; scaleY = live }) { VideoSurface(Modifier.fillMaxSize()) }
        }
        if (now.buffering) CircularProgressIndicator(Modifier.size(40.dp), color = Color.White, strokeWidth = 3.dp)
        hint?.let { Text(it, Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x99000000)).padding(horizontal = 18.dp, vertical = 10.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        hud?.let { (bright, lv) ->
            Column(Modifier.align(if (bright) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 48.dp)
                .clip(RoundedCornerShape(24.dp)).background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(if (bright) Icons.Default.Brightness6 else Icons.AutoMirrored.Filled.VolumeUp, null, Modifier.size(22.dp), tint = Color.White)
                Box(Modifier.padding(vertical = 10.dp).size(6.dp, 120.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x40FFFFFF)), Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(lv).background(Color.White))
                }
                Text("${(lv * 100).toInt()}%", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        AnimatedVisibility(controls && locked, Modifier.align(Alignment.CenterStart), enter = fadeIn(tween(220)), exit = fadeOut(tween(260))) {
            Box(Modifier.padding(28.dp).size(52.dp).clip(CircleShape).background(Color(0x66000000)).clickable { locked = false; poke++ }, Alignment.Center) {
                Icon(Icons.Default.Lock, "Unlock", tint = Color.White)
            }
        }
        AnimatedVisibility(controls && !locked && sheetP == 0f, Modifier.fillMaxSize(), enter = fadeIn(tween(220)), exit = fadeOut(tween(260))) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xB3000000), 0.25f to Color(0x26000000), 0.6f to Color(0x33000000), 1f to Color(0xE6000000)))) {
                Column(Modifier.align(Alignment.TopStart).padding(start = 28.dp, top = 16.dp, end = 360.dp)) {
                    Text(now.track?.title.orEmpty(), fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(now.track?.artist.orEmpty(), Modifier.padding(top = 2.dp), fontSize = 14.sp, color = Color(0xFFD0D4DD), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(java.util.Date()), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFE6E8EE))
                    MvBtn(Icons.Default.LockOpen, null, "Lock") { locked = true; poke++ }
                    Box {
                        MvBtn(if (qualityMenu) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            quality?.takeIf { it != Int.MAX_VALUE }?.let { "${it}p" } ?: if (vs.height > 0) "${vs.height}p" else "Auto", "Quality", iconFirst = false) { qualityMenu = !qualityMenu; poke++ }
                        androidx.compose.material3.DropdownMenu(qualityMenu, { qualityMenu = false }, containerColor = Color(0xF21A1A20)) {
                            listOf(Int.MAX_VALUE to "Auto", 2160 to "2160p", 1440 to "1440p", 1080 to "1080p", 720 to "720p", 480 to "480p", 360 to "360p").forEach { (h, l) ->
                                androidx.compose.material3.DropdownMenuItem({ Text(if (h == quality) "$l  ✓" else l) }, { quality = h; qualityMenu = false })
                            }
                        }
                    }
                    MvBtn(Icons.Default.Close, null, "Close") { onExit() }
                }
                Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(56.dp)) {
                    MvBtn(Icons.Default.SkipPrevious, null, "Previous", big = true) { MusicPlayer.previous(); poke++ }
                    MvBtn(if (now.playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, if (now.playing) "Pause" else "Play", big = true) { MusicPlayer.toggle(); poke++ }
                    MvBtn(Icons.Default.SkipNext, null, "Next", big = true) { MusicPlayer.next(); poke++ }
                }
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 12.dp)) {
                    var scrub by remember { mutableStateOf<Float?>(null) }
                    val dur = now.durMs.coerceAtLeast(1)
                    val shown = scrub?.let { (it * dur).toLong() } ?: now.posMs
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${clock(shown)} / ${clock(now.durMs)}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        if (now.durMs > 0) Text("Ends at " + java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
                            .format(java.util.Date(System.currentTimeMillis() + (now.durMs - now.posMs).coerceAtLeast(0))), fontSize = 13.sp, color = Color(0xFFB6BDCC))
                    }
                    val frac = (shown.toFloat() / dur).coerceIn(0f, 1f)
                    Box(Modifier.fillMaxWidth().height(28.dp)
                        .pointerInput(dur) {
                            detectTapGestures { o -> MusicPlayer.seekTo(((o.x / size.width).coerceIn(0f, 1f) * dur).toLong()); poke++ }
                        }
                        .pointerInput(dur) {
                            detectHorizontalDragGestures(
                                onDragStart = { o -> scrub = (o.x / size.width).coerceIn(0f, 1f) },
                                onDragEnd = { scrub?.let { MusicPlayer.seekTo((it * dur).toLong()) }; scrub = null; poke++ },
                                onDragCancel = { scrub = null },
                            ) { ch, dx -> ch.consume(); scrub = ((scrub ?: frac) + dx / size.width).coerceIn(0f, 1f); poke++ }
                        }) {
                        Canvas(Modifier.fillMaxSize()) {
                            val y = size.height / 2f; val sw = 4.dp.toPx()
                            drawLine(Color(0x55FFFFFF), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), sw, StrokeCap.Round)
                            drawLine(Color(0xFFE50914), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width * frac, y), sw, StrokeCap.Round)
                            drawCircle(Color(0xFFE50914), (if (scrub != null) 8.dp else 6.dp).toPx(), androidx.compose.ui.geometry.Offset(size.width * frac, y))
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        MvBtn(Icons.AutoMirrored.Filled.QueueMusic, "Up next", "Up next") { openSheet(true) }
                        MvBtn(Icons.Default.AspectRatio, listOf("Original", "Fill", "Cinematic")[aspect], "Picture size") {
                            aspect = (aspect + 1) % 3; hint = listOf("Original", "Zoomed to fill", "Cinematic zoom")[aspect]; hintAt = android.os.SystemClock.uptimeMillis(); poke++ }
                    }
                }
            }
        }
        // Up next: pulled up from the middle (follows the finger) or opened from its button.
        if (sheetP > 0f) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f * sheetP)).pointerInput(Unit) { detectTapGestures { openSheet(false) } })
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().wrapContentHeight().padding(bottom = 0.dp)
                .graphicsLayer { translationY = (1f - sheetP) * size.height }
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(Color(0xF2101012))
                .pointerInput(Unit) { detectTapGestures { } }) {
                Column(Modifier.fillMaxWidth().pointerInput(Unit) {
                    var total = 0f
                    detectVerticalDragGestures(onDragStart = { total = 0f }, onDragEnd = { if (total > 60f) openSheet(false) else openSheet(true) }) { _, dy ->
                        total += dy; scope.launch { sheet.snapTo((1f - total / (size.height * 6f)).coerceIn(0f, 1f)) }
                    }
                }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.padding(top = 8.dp).size(40.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x66FFFFFF)))
                    Text("Up next", Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                UpNextRow()
            }
        }
    }
}

/** Full screen's Up next: wide video pictures in one row, left to right (tap = play it). */
@Composable
private fun UpNextRow() {
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    val queue by MusicPlayer.queue.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    LaunchedEffect(Unit) { list.scrollToItem((now.index).coerceAtLeast(0)) }
    LazyRow(state = list, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(queue, key = { i, q -> "r$i${q.id}" }) { i, q ->
            val cur = i == now.index
            val vid = q.id.removePrefix("yt:")
            Column(Modifier.width(220.dp).clickable { MusicPlayer.jumpTo(i) }) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color(0xFF1A1C23))
                    .then(if (cur) Modifier.border(2.dp, Color(0xFFE50914), RoundedCornerShape(12.dp)) else Modifier)) {
                    AsyncImage(if (q.id.startsWith("yt:")) "https://i.ytimg.com/vi/$vid/hqdefault.jpg" else q.artworkURL, q.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (cur) Box(Modifier.fillMaxSize().background(Color(0x66000000)), Alignment.Center) { Icon(Icons.Default.GraphicEq, "Playing", tint = Color.White) }
                    if (q.durationMs > 0) Text(clock(q.durationMs), Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xB3000000))
                        .padding(horizontal = 5.dp, vertical = 1.dp), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(q.title, Modifier.padding(top = 6.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(q.artist, fontSize = 12.sp, color = MSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Xstream's text-only player button: no fill, a soft shadow; pressed = white and a little bigger. */
@Composable
private fun MvBtn(icon: ImageVector, label: String?, desc: String, big: Boolean = false, iconFirst: Boolean = true, onClick: () -> Unit) {
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by androidx.compose.animation.core.animateFloatAsState(if (pressed) 1.1f else 1f, androidx.compose.animation.core.spring(dampingRatio = 0.55f, stiffness = 600f), label = "mvBtn")
    val tint = if (pressed) Color.White else Color(0xFFEDEFF4)
    val style = TextStyle(color = tint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        shadow = androidx.compose.ui.graphics.Shadow(if (pressed) Color(0xCCFFFFFF) else Color(0xCC000000), blurRadius = if (pressed) 18f else 8f))
    Row(Modifier.graphicsLayer { scaleX = sc; scaleY = sc }.clip(RoundedCornerShape(50)).clickable(src, null, onClick = onClick).padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (iconFirst) Icon(icon, desc, Modifier.size(if (big) 44.dp else 22.dp), tint = tint)
        label?.let { androidx.compose.material3.Text(it, style = style) }
        if (!iconFirst) Icon(icon, desc, Modifier.size(22.dp), tint = tint)
    }
}


/** Four covers of a playlist's first songs in a 2 × 2 grid (the playlist's own picture until they arrive). */
private val mosaicCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
@Composable
private fun PlaylistMosaic(item: YtmItem, modifier: Modifier) {
    val covers by produceState(mosaicCache[item.id].orEmpty(), item.id) {
        if (value.size >= 4) return@produceState
        val got = runCatching { YtMusic.browse(item.id).let { p -> (p.items + p.shelves.flatMap { it.items }) } }.getOrDefault(emptyList())
            .filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }.mapNotNull { it.thumb }.distinct().take(4)
        if (got.size >= 4) { mosaicCache[item.id] = got; value = got }
    }
    Box(modifier.background(MCard)) {
        if (covers.size < 4) { if (item.thumb != null) AsyncImage(item.thumb, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        else Column(Modifier.fillMaxSize()) {
            for (r in 0..1) Row(Modifier.weight(1f)) {
                for (c in 0..1) AsyncImage(covers[r * 2 + c], null, Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop)
            }
        }
    }
}


/** 0.9.26: Listen together on Music Home: start a room (friends join from your invite link), or open the room you're in. */
@Composable
private fun ListenTogetherCard() {
    val ctx = LocalContext.current
    val inRoom by ListenRoom.isMusicRoom.collectAsState()
    val code by Together.code.collectAsState()
    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp))
        .background(Brush.horizontalGradient(listOf(Color(0x66E50914), Color(0x33E50914), Color(0x14FFFFFF))))
        .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(22.dp))
        .clickable { ListenRoomUi.fromMenu(ctx) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0x33FFFFFF)), Alignment.Center) { Icon(Icons.Default.Groups, null, Modifier.size(24.dp), tint = Color.White) }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(if (inRoom) "Listening together · ${code.orEmpty()}" else "Listen together", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(if (inRoom) "Open the room: invite, queue, who controls" else "Same song, same second, with friends — they join from your invite link",
                fontSize = 12.5.sp, color = Color(0xCCFFFFFF), maxLines = 2)
        }
        Text(if (inRoom) "Open" else "Start", Modifier.clip(RoundedCornerShape(50)).background(Color.White).padding(horizontal = 16.dp, vertical = 8.dp),
            fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.Black)
    }
}
