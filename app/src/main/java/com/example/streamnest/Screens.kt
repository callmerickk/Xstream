package com.example.streamnest

import kotlinx.coroutines.flow.first
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.blur
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.CompositingStrategy
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

sealed interface Screen {
    /** [sourcesFor] = open the sources page for this video id straight away ("Play manually"). */
    data class Detail(val meta: Meta, val sourcesFor: String? = null) : Screen
    data class Player(
        val title: String, val url: String, val subs: List<Subtitle>, val key: String = "", val image: String? = null, val resumeMs: Long = 0L,
        val type: String = "", val meta: Meta? = null, val source: String? = null,
        /** addon that gave this link */
        val addon: String? = null,
        /** other streams to fall back to if this one fails before it starts */
        val candidates: List<StreamItem> = emptyList(),
        /** true = no link yet; the player finds one itself ("Finding stream source") using Auto Stream Selection */
        val find: Boolean = false,
        /** find from the Quick Start addons (quality selector + language versions) */
        val quick: Boolean = false,
        /** the title page already saved the start of [url]: play straight from storage, no loading screen */
        val instant: Boolean = false,
        /** picked by hand (Play manually): never swapped for another stream */
        val manual: Boolean = false,
    ) : Screen
    data class Settings(val start: String = "root") : Screen
    /** 0.9.78, Surf UI: Downloads has its own page. */
    data object Downloads : Screen
    data object Live : Screen
    /** Actor page (TMDB person id). */
    data class Person(val personId: String, val name: String, val photo: String?) : Screen
    /** Full-screen trailer player: YouTube [videos] keys with their [titles], starting at [start]. */
    data class Trailer(val videos: List<String>, val titles: List<String>, val start: Int, val title: String, val meta: Meta?) : Screen
    /** A Nuvio-style collection, opened on one of its folders. */
    data class Collection(val collectionId: String, val folderId: String) : Screen
    /** Watch together page (optionally straight into a chat or a shared title). */
    data class Together(val chat: String? = null, val item: String? = null) : Screen
    data object Library : Screen
    data class Watchlist(val calendar: Boolean = false) : Screen
    data object Notes : Screen
}

@Composable
fun App(vm: AppViewModel = viewModel()) {
    // Kept in the ViewModel: if a phone rebuilds the screen (vivo turning to landscape for the player), the open
    // screen — the player — stays instead of falling back to the page underneath.
    val stack = vm.navStack
    // Coming from another app of the family (the X in its bar): the profile is set before the first frame, so nothing asks for it.
    val came = remember { if (BuildConfig.IS_TV) null else OpenTab.arrive(vm) }
    var tab by rememberSaveable { mutableIntStateOf(came?.coerceAtLeast(0) ?: 0) }
    // 0.9.74: not saved across a screen rebuild (it re-opened the AI by itself after rotation / theme change / app restore).
    var voiceOpen by remember { mutableStateOf(false) }
    val pop = { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex); Unit }
    val profile by vm.current.collectAsStateWithLifecycle()
    val texts by vm.texts.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        vm.setText("streamMode", "regular"); vm.setText("splash", "no")
        val p = vm.profiles.value.firstOrNull() ?: Profile(id = "p1", name = "Test")
        vm.selectProfile(p); val liquidWas = vm.texts.value["liquid"]; val s77Was = vm.texts.value["surf0977"]; delay(300)
        vm.setText("allLive0975", "1"); vm.setText("liquid", SurfTest.theme); vm.setText("guideDone", "1"); vm.setText("tasteDone", "1")
        android.util.Log.i("SURFT", "after select liquid=$liquidWas s77=$s77Was"); val scope0 = kotlinx.coroutines.MainScope(); SurfTest.app = { c -> when { c == "gkey" -> { vm.setText("aiKey_groq", "test"); vm.setText("aiOn", "yes"); vm.setText("geminiLive", "yes") }
             c.startsWith("win") -> SurfTest.win?.play(c.drop(3).toInt())
             c == "pals" -> Social.friends.value = listOf(Person("u1", "Meera"), Person("u2", "Sam"))
             c == "song" -> { SurfTune.set(vm.appContext, true); val l = (1..5).map { LiveServer.Track(id = "t$it", title = "Tone $it", artist = "Test") }; l.forEach { MusicPlayer.resolved[it.id] = "http://10.0.2.2:8077/${it.id}.wav" }; MusicPlayer.play(vm.appContext, l, 0) }
             c == "nx" -> MusicPlayer.next()
             c == "vin" -> SurfTest.voiceIn = !SurfTest.voiceIn
             c.startsWith("ask") -> VoiceAskBus.pending.value = if (c == "ask") "Is this film calm?" else "Tell me a fun fact number ${c.drop(3)}"
             c == "guide" -> GuideFilms.again(); c == "splash" -> SurfTest.splash?.invoke(); c == "who" -> vm.leaveProfile(); c == "me1" -> vm.selectProfile(vm.profiles.value.first()); c == "two" -> { vm.addProfile("Meera", false); vm.addProfile("Kids", true) }; c == "ai" -> voiceOpen = !voiceOpen; c == "june" -> vm.setText("friend", "june"); c == "aiden" -> vm.setText("friend", "aiden"); c == "stack" -> vm.setText("surfCards", "stack"); c == "fan" -> vm.setText("surfCards", "fan"); c == "cal" -> stack.add(Screen.Watchlist(true)); c == "sett" -> stack.add(Screen.Settings()); c == "detail" -> stack.add(Screen.Detail(Meta("tt0111161", "movie", "The Shawshank Redemption"))); c == "list" -> stack.add(Screen.Watchlist()); c == "down" -> stack.add(Screen.Downloads); c == "wt" -> stack.add(Screen.Together()); c == "got" -> stack.add(Screen.Detail(Meta(id = "tt0944947", type = "series", name = "Game of Thrones", poster = "https://images.metahub.space/poster/medium/tt0944947/img"))); c == "inter" -> stack.add(Screen.Detail(Meta(id = "tt0816692", type = "movie", name = "Interstellar", poster = "https://images.metahub.space/poster/medium/tt0816692/img"))); c.startsWith("set-") -> stack.add(Screen.Settings(c.drop(4))); c == "pop" -> if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex);
             c == "hist" -> { val now = System.currentTimeMillis(); listOf(Triple("tt0944947:1:2", "Game of Thrones  S1E2", 0.4), Triple("tt0903747:2:3", "Breaking Bad  S2E3", 0.7), Triple("tt1375666", "Inception", 0.3)).forEachIndexed { i, (k, n, f) -> vm.saveProgress(Progress(k, n, "https://images.metahub.space/background/medium/${k.substringBefore(":")}/img", "http://x/y.mp4", emptyList(), (f * 3_000_000).toLong(), 3_000_000, now - i * 60_000)) }; listOf("tt0816692" to "Interstellar", "tt0468569" to "The Dark Knight", "tt6751668" to "Parasite").forEach { (k, n) -> vm.vote(Meta(id = k, name = n, poster = hdPoster(Meta(id = k))), 1); vm.toggleList(Meta(id = k, name = n, poster = hdPoster(Meta(id = k)), genres = listOf("Drama"))) } }
            c == "reset" -> { FamApp.entries.forEach { if (it != FamApp.MAIN && FamilyIcons.chosen(vm.appContext, it) != it.own) FamilyIcons.set(vm.appContext, it, it.own) }; AppIcons.setPending(vm.appContext, null); SurfTest.act?.let { AppIcons.applyAndRestart(it, FamApp.MAIN.own) } }
            c.startsWith("pick") -> FamilyIcons.set(vm.appContext, FamApp.valueOf(c.split("-")[1]), c.split("-")[2])
             c == "name" -> { vm.setText("appName", "StreamX"); android.util.Log.i("SURFT", "appName saved=${vm.texts.value["appName"]} shown=${vm.texts.value["appName"] ?: Brand.NAME}") }; c == "layout" -> stack.add(Screen.Settings("homeLayout")); c == "hide" -> { val s = vm.shelves.value.first(); vm.setText("rowsHidden", HomeHide.toggled(s, HomeHide.set(vm.texts.value["rowsHidden"]), false)); vm.setText("showRecs", "no"); vm.setText("svcRows", "off"); vm.refresh() }; c == "say" -> android.util.Log.i("SURFT", "hidden=${vm.texts.value["rowsHidden"]} recs=${vm.texts.value["showRecs"]} svc=${vm.texts.value["svcRows"]} first=${vm.shelves.value.firstOrNull()?.title}"); c == "merge" -> android.util.Log.i("SURFT", "merge " + listOf(HomeHide.merged("cwShow", "no", "yes", "no"), HomeHide.merged("cwShow", "no", "yes", null), HomeHide.merged("rowsHidden", "A|B", "C", "B"), DevDefaults.privateLink("https://v3-cinemeta.strem.io/catalog/movie/top.json"), DevDefaults.privateLink("https://x.y/eyJrIjoi/catalog/movie/a.json")).joinToString(" / ")); c == "film" -> stack.add(Screen.Player("Big Buck Bunny", "https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4", emptyList(), key = "tt0944947:1:2", type = "series")); c.startsWith("tab") -> { stack.clear(); tab = c.drop(3).toInt() }; c == "together" -> { WtSplit.set(true); Together.code.value = "XK42" }; c.startsWith("theme") -> vm.setText("liquid", c.drop(5)) } }
    }
    // Music (Live server): its pages open from the Home chip, the mini bar and the notification.
    // Account-level terms must be accepted before the rest of the app can be used.
    LegalNoticeGate(vm)
    // 0.9.7 (glassPlus): Glass applied once again after an update; the backdrop never starts black.
    LaunchedEffect(Unit) { GlassUpdate.run(vm) }
    LaunchedEffect(Unit) { GlassHealth.watch() }
    // The room's video opens in the player (Join a room dialog, and 0.9.8: a title-page room whose host just started it).
    val playRoom: (RoomState) -> Unit = { st ->
        val expected = st.pos + if (st.playing) (System.currentTimeMillis() - st.receivedAt + 300) else 0L
        stack.add(Screen.Player(st.title, st.url, emptyList(), key = st.key, image = st.image, resumeMs = expected, type = st.type))
    }
    LaunchedEffect(Unit) { if (Feature.wt2) Together.videoReady.collect { st -> stack.removeAll { it is Screen.Player }; playRoom(st) } }
    // 0.9.75: everyone starts on "All Live" (Live Home + Orbit bar + Midnight) once per profile; changeable in Settings › Layout.
    LaunchedEffect(profile?.id) {
        if (BuildConfig.IS_TV || profile == null || vm.texts.value["allLive0975"] == "1") return@LaunchedEffect
        vm.setText("homeStyle", "live"); vm.setText("navBar", "orbit")
        Themes.firstOrNull { it.name == "Midnight" }?.let { applyThemeOpt(vm, it) }
        vm.setText("allLive0975", "1")
        ActLog.add("APP", "look: All Live set (once)")
    }
    // The bar in the Xpress app asked for one of the tabs here.
    if (!BuildConfig.IS_TV) LaunchedEffect(Unit) { OpenTab.want.collect { w -> if (w != null) OpenTab.arrive(vm)?.let { t -> if (t >= 0) { stack.clear(); tab = t } } } }
    // Activity log: which screen is open.
    LaunchedEffect(stack.lastOrNull(), tab, profile?.id) {
        val top = stack.lastOrNull()
        ActLog.screen = if (profile == null) "Who's watching" else top?.let { it::class.simpleName } ?: listOf("Home", "Search", "My Space", "Profile", "Live").getOrElse(tab) { "Tab $tab" }
        ActLog.add("SCREEN", ActLog.screen + (top?.let { " · " + it.toString().take(80) } ?: ""))
        // 0.9.77: memory lines for a minute after each screen change (and relief above 75 %).
        MemWatch.currentId = (top as? Screen.Detail)?.meta?.id ?: (top as? Screen.Player)?.key
        MemWatch.onScreen(vm.appContext, ActLog.screen)
        FrameStats.onScreen(ActLog.screen)
    }

    // Hotstar-style: scrolling down hides the filter pill and shrinks the bar, scrolling up restores both.
    // The state only flips after a clear scroll in one direction, and the animation runs in the draw phase
    // (graphicsLayer), so scrolling stays smooth.
    // [scrolledDown] is NEVER read during composition: it is only observed by the two coroutines below, which
    // drive Animatables. So flipping it (each time the scroll direction changes) recomposes nothing — before, it
    // recomposed all of App() (and re-ran animateFloatAsState) right in the middle of a scroll.
    var scrolledDown by remember { mutableStateOf(false) }
    val navStyle = texts["navStyle"] ?: "adaptive"
    val capsuleAnimatable = remember { Animatable(0f) }
    val barAnimatable = remember { Animatable(0f) }
    LaunchedEffect(navStyle) {
        launch { capsuleAnimatable.follow { if ((navStyle != "expanded" || Surf.on(texts)) && scrolledDown) 1f else 0f } }
        launch {
            barAnimatable.follow {
                val compact = when (navStyle) { "expanded" -> false; "compact" -> true; else -> scrolledDown }
                if (compact) 1f else 0f
            }
        }
    }
    val capsuleAnim: State<Float> = remember(capsuleAnimatable) { capsuleAnimatable.asState() }
    val barAnim: State<Float> = remember(barAnimatable) { barAnimatable.asState() }
    val scrollWatcher = remember {
        object : NestedScrollConnection {
            var acc = 0f
            /** Surf UI: only real scrolling hides the bar (not a swipe on a page that has nothing to scroll). */
            var surf = false
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!surf) moved(available.y)
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (surf && SurfChrome.sections["xpress"]?.on != 1) moved(if (available.y > 0f) consumed.y + available.y else consumed.y)   // pulling down at the top brings it back too
                return Offset.Zero
            }
            private fun moved(dy: Float) {
                if (dy == 0f || SurfChrome.sections["xconnect"]?.hidden == true) return   // scrolling inside a chat leaves the bar alone
                acc = if ((acc < 0f && dy > 0f) || (acc > 0f && dy < 0f)) dy else acc + dy
                if (acc < -60f && !scrolledDown) { scrolledDown = true; acc = 0f }
                else if (acc > 40f && scrolledDown) { scrolledDown = false; acc = 0f }
            }
        }
    }
    SideEffect { scrollWatcher.surf = Surf.on(texts) }
    val surfCtx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(texts["liquid"], profile?.id) { if (profile != null) { XcSurf.set(surfCtx, Surf.on(texts)); XcNow.start(surfCtx) } }   // Xconnect's calls and private space open on their own
    val homeList = rememberLazyListState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { XcInside.goHome.collect { stack.clear(); tab = 0 } }   // 0.9.65: a friend's Home button in a call
    BackHandler(stack.isNotEmpty() || (profile != null && tab != 0)) { if (stack.isNotEmpty()) pop() else tab = 0 }
    // Phones: Back on Home asks "Exit StreamX?" — Yes clears the temporary video data (saved starts, first frames,
    // old logs and downloads) so the phone stays light; posters, settings and sign-ins stay.
    var askExit by remember { mutableStateOf(false) }
    val exitCtx = androidx.compose.ui.platform.LocalContext.current
    BackHandler(!BuildConfig.IS_TV && stack.isEmpty() && profile != null && tab == 0) { askExit = true }
    if (askExit) {
        val used = remember { StreamCache.usedBytes(exitCtx) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { askExit = false },
            containerColor = Color(0xFF1A1720),
            title = { Text("Exit ${Brand.NAME}?", fontWeight = FontWeight.Bold) },
            text = { Text("Leaving also clears temporary video data" + (if (used > 1_000_000) " (${used / 1_000_000} MB)" else "") +
                " so your phone stays light. Posters, your settings and sign-ins are kept.", color = Color(0xFFBDB7C3)) },
            confirmButton = { androidx.compose.material3.TextButton({
                askExit = false
                val act = exitCtx as? android.app.Activity
                Preloader.release()
                Thread {
                    runCatching { StreamCache.clearAll(exitCtx) }
                    listOf("logs", "avatar_dl", "updates", "xs-hls-thumbs").forEach { d -> runCatching { java.io.File(exitCtx.cacheDir, d).deleteRecursively() } }
                    exitCtx.cacheDir.listFiles()?.filter { it.isFile && (it.name.endsWith(".ts") || it.name.endsWith(".tmp") || it.name.startsWith("seg")) }?.forEach { runCatching { it.delete() } }
                }.start()
                act?.finishAndRemoveTask()
            }) { Text("Yes, exit", color = Color(0xFFFF4D57), fontWeight = FontWeight.Bold) } },
            dismissButton = { androidx.compose.material3.TextButton({ askExit = false }) { Text("Stay", color = Color.White) } },
        )
    }

    // Startup animation: once per app start (Help & Settings > Advanced > Startup animation).
    var voteFor by remember { mutableStateOf<Meta?>(null) }
    LaunchedEffect(Unit) { SurfTest.splash = { StartupTest.n.intValue++ } }
    var showSplash by remember(StartupTest.n.intValue) { mutableStateOf(StartupTest.n.intValue > 0 || !StartupState.splashShown && isOn(texts["splash"] ?: "yes")) }
    // First start: "Sign in to StreamX" (or Skip) before "Who's watching?".
    var gateOpen by rememberSaveable { mutableStateOf(!Cloud.decided.value) }
    // Right after signing in, wait for the account (profiles, pictures, addons) before "Who's watching?".
    val restoringCloud by Cloud.restoring.collectAsState()
    val restoredN by Cloud.restoredProfiles.collectAsState()
    var emptyAccount by remember { mutableStateOf(false) }
    var sawRestore by remember { mutableStateOf(false) }
    LaunchedEffect(restoringCloud, restoredN) {
        if (restoringCloud) sawRestore = true
        else if (sawRestore) { sawRestore = false; emptyAccount = restoredN == 0 }
    }

    CompositionLocalProvider(LocalTexts provides texts) {
        LaunchedEffect(profile == null) { if (profile == null) stack.clear() }
        // Titles from collections / search groups carry TMDB ids ("tmdb:movie:299536"): they are turned into the IMDb id
        // first, so the title page loads (they opened with the TMDB id and every source answered "not found").
        // 0.9.73 (from Xstream): VR › Browse picked a title: leave this player, open its page, which starts it (again in VR).
        val vrPick by VrState.openTitle.collectAsState()
        LaunchedEffect(vrPick) {
            val m = vrPick ?: return@LaunchedEffect
            VrState.openTitle.value = null
            while (stack.lastOrNull() is Screen.Player) stack.removeAt(stack.lastIndex)
            pendingDetailPlay.value = m.id
            stack.add(Screen.Detail(m))
        }
        val open: (Meta) -> Unit = { m ->
            if (!m.id.startsWith("tmdb:")) stack.add(Screen.Detail(m))
            else scope.launch {
                val r = runCatching { vm.resolveForOpen(m) }.getOrNull()
                if (r != null) stack.add(Screen.Detail(r))
                else Snack.show(if (vm.tmdbKey().isEmpty()) "Add a TMDB key in Integrations to open this title" else "Couldn't open this title")
            }
        }
        // "Hey Aiden": the offline wake word opens the AI card (anywhere in the app, also during a movie).
        val buddyCtx = androidx.compose.ui.platform.LocalContext.current
        val callMic by Call.micOn.collectAsState()
        val life = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        var appResumed by remember { mutableStateOf(true) }
        DisposableEffect(life) {
            val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
                if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) appResumed = true
                else if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) appResumed = false
            }
            life.addObserver(o); onDispose { life.removeObserver(o); WakeWord.stop() }
        }
        val onPlayer = stack.lastOrNull() is Screen.Player
        // 0.9.2: Glass backdrop off while the player (or a full-screen trailer) is open.
        val fullVideo = onPlayer || stack.lastOrNull() is Screen.Trailer
        SideEffect {
            if (GlassBg.paused != fullVideo) GlassBg.paused = fullVideo
            // 0.9.7 (glassPlus): what the Glass health check needs (the page shown, video open or not).
            if (Feature.glassPlus) { GlassHealth.fullVideo = fullVideo; GlassHealth.screen = stack.lastOrNull()?.let { it::class.simpleName } ?: "tab $tab" }
        }
        val aiBusy = voiceOpen || VoiceAskBus.pending.collectAsState().value != null
        LaunchedEffect(onPlayer) { WakeWord.strict = onPlayer }
        LaunchedEffect(aiBusy) { if (!aiBusy) WakeWord.quietUntil = System.currentTimeMillis() + 3000 }
        // 0.8: AIDEN only listens in the video app — not while Xstream Music is open or a song is playing (songs said
        // its name), and not while voice search has the microphone.
        val musicLib by MusicPlayer.openLibrary.collectAsState()
        val musicNow by MusicPlayer.openNow.collectAsState()
        val songOn = MusicPlayer.now.collectAsState().value.playing
        val micHeld by MicHold.n.collectAsState()
        LaunchedEffect(profile?.id, aiBusy, callMic, appResumed, texts["wakeOn"], musicLib, musicNow, songOn, micHeld, onPlayer) {
            WakeWord.onName = { if (!voiceOpen) { AiPlayerBus.duck(); voiceOpen = true } }
            // Not during a video either: the listening microphone showed Android's green privacy dot over the film.
            // "Hey Aiden" is switched off for now (0.9.65): it didn't hear the name reliably and woke when not called.
            val on = WakeWordOff.not() && !BuildConfig.IS_TV && profile != null && !onPlayer && !aiBusy && !callMic && appResumed && !musicLib && !musicNow && !songOn && micHeld == 0 && isOn(texts["wakeOn"] ?: "yes")
            if (on) { delay(700); WakeWord.start(buddyCtx) } else WakeWord.stop()
        }
        if (profile == null && gateOpen) CloudGate(onDone = { gateOpen = false })
        else if (profile == null && (restoringCloud || emptyAccount)) RestoreScreen(restoringCloud, onDifferent = { Cloud.signOut(); Cloud.restoring.value = false; emptyAccount = false; gateOpen = true }) { Cloud.restoring.value = false; emptyAccount = false }
        else if (profile == null && texts["streamMode"] == null) ModeChooser(vm) {}
        // 0.9.74: phones get the Horizon profile page (from Xstream, with "no lift"); TV keeps its own.
        else if (profile == null && !BuildConfig.IS_TV) HorizonWhoIsWatching(vm, !showSplash, onPicked = { tab = 0; scrolledDown = false },
            onPlay = { stack.add(it) }, onOpen = open)
        else if (profile == null) WhoIsWatchingScreen(vm, active = !showSplash) { tab = 0; scrolledDown = false }
        else {
            // 0.9.31: pages open and close with a spring: a new page grows in from slightly smaller and fades in, the one
            // behind sinks back a little; going back does the reverse. The video player and trailers open instantly.
            val target = stack.lastOrNull()
            // Surf UI: pages keep their place (rows, scrolling) while another one is open above them.
            val surfAll = Surf.on(texts)
            val places = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            val depth = stack.size
            // 0.9.81 (Surf UI): every page keeps its place while another is open above it, not only a film's page.
            val keep: @Composable (Screen, @Composable () -> Unit) -> Unit = { s, page ->
                if (surfAll) PageKeep(places, "page${stack.size}:${s::class.simpleName}:${s.hashCode()}", { stack.any { it === s || it == s } }, page) else page()
            }
            var lastDepth by remember { mutableIntStateOf(depth) }
            val forward = depth >= lastDepth
            SideEffect { lastDepth = depth }
            androidx.compose.animation.AnimatedContent(target,
                transitionSpec = {
                    val instant = !Feature.motion31 || initialState is Screen.Player || targetState is Screen.Player || initialState is Screen.Trailer || targetState is Screen.Trailer
                    if (!instant && surfAll && (if (forward) targetState else initialState) is Screen.Detail)
                        // A film's page moves by itself: out of its picture, or back into it. The page behind stays where it is.
                        (androidx.compose.animation.EnterTransition.None togetherWith (if (forward) androidx.compose.animation.ExitTransition.KeepUntilTransitionsFinished else androidx.compose.animation.ExitTransition.KeepUntilTransitionsFinished)).apply { targetContentZIndex = depth.toFloat() }
                    else if (instant) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                    else if (forward) (androidx.compose.animation.fadeIn(tween(220)) + androidx.compose.animation.scaleIn(spring(dampingRatio = 0.82f, stiffness = 380f), initialScale = 0.92f) +
                            androidx.compose.animation.slideInHorizontally(spring(dampingRatio = 0.9f, stiffness = 380f)) { it / 6 }) togetherWith
                        (androidx.compose.animation.fadeOut(tween(180)) + androidx.compose.animation.scaleOut(tween(220), targetScale = 0.96f))
                    else (androidx.compose.animation.fadeIn(tween(200)) + androidx.compose.animation.scaleIn(spring(dampingRatio = 0.85f, stiffness = 380f), initialScale = 0.96f)) togetherWith
                        (androidx.compose.animation.fadeOut(tween(160)) + androidx.compose.animation.scaleOut(spring(dampingRatio = 0.9f, stiffness = 420f), targetScale = 0.9f) +
                            androidx.compose.animation.slideOutHorizontally(tween(220)) { it / 5 })
                }, label = "pages") { top ->
        when (top) {
            is Screen.Player -> key(top) {
                // A saved link to the app's own relay (127.0.0.1:port) is dead after a restart (its port changes): the
                // title is looked up fresh instead (Continue Watching used to fail first, then recover after 15–20 s).
                val local = top.url.startsWith("http://127.0.0.1") || top.url.startsWith("http://localhost") ||
                    (top.url.isBlank() && !top.find)   // a place that came from another device without a link: looked up
                val start = if (local && top.key.isNotEmpty()) top.copy(url = "", find = true, instant = false) else top
                PlayerScreen(vm, start, onBack = pop, onReplace = { next -> if (stack.isNotEmpty()) stack[stack.lastIndex] = next }, onProgress = { pos, dur, url, subs ->
                    if (top.key.isNotEmpty() && url.isNotEmpty()) vm.saveProgress(Progress(top.key, top.title, top.image, url, subs, pos, dur, System.currentTimeMillis(),
                        source = PlayingSrc.source.takeIf { PlayingSrc.url == url }, addon = PlayingSrc.addon.takeIf { PlayingSrc.url == url }))
                    // "How was it?" once you've really watched something (10 min or 30%).
                    val base = top.key.substringBefore(":")
                    val prev = vm.votes.value[base]
                    val watchedEnough = pos >= 10 * 60_000L || (dur > 0 && pos >= dur * 0.3)
                    val askAgain = prev == null || (prev.v == 0 && System.currentTimeMillis() - prev.at > 3L * 24 * 3600_000)
                    if (base.isNotEmpty() && watchedEnough && askAgain && isOn(texts["askVote"] ?: "yes")) {
                        voteFor = top.meta?.copy(id = base) ?: Meta(id = base, type = top.type.ifBlank { if (top.key.contains(":")) "series" else "movie" },
                            name = top.title.substringBefore("  S"), poster = top.image)
                    }
                })
            }
            is Screen.Detail -> key(top) {
                val film: @Composable () -> Unit = {
                    DetailScreen(vm, top.meta, onBack = pop, onOpen = open, sourcesFor = top.sourcesFor, onPlay = { stack.add(it) },
                        onPerson = { c -> stack.add(Screen.Person(c.id, c.name, c.photo)) },
                        onTrailer = { stack.add(it) })
                }
                val me = remember { "film${stack.size}:${top.meta.id}" }
                DisposableEffect(me) { onDispose { if (stack.none { it == top }) places.removeState(me) } }   // closed: it opens at its top again
                if (surfAll) places.SaveableStateProvider(me) { SurfFilmFrame(top.meta, born = forward, gone = { stack.none { it === top || it == top } }, onBack = pop) { film() } }
                else PosterZoomIn { film() }
            }
            is Screen.Person -> key(top) { keep(top) { PersonScreen(vm, top, onBack = pop, onOpen = open) } }
            is Screen.Trailer -> key(top) {
                // "Play the movie": back to the title page, which then presses Play by itself.
                TrailerScreen(top, onBack = pop, onPlayMovie = { pendingDetailPlay.value = top.meta?.id; pop() })
            }
            // 0.9.7 (glassPlus): full pages on the smoky Glass sheet (a plain Box otherwise).
            is Screen.Settings -> key(top) { keep(top) { GlassSheet { Box(Modifier.fillMaxSize().background(Bg)) { SettingsHost(vm, top.start, onClose = pop) } } } }
            Screen.Live -> key(top) { keep(top) { Box(Modifier.fillMaxSize().background(Bg)) { LiveTvScreen(vm, onBack = pop) { stack.add(it) } } } }
            is Screen.Collection -> key(top) {
                keep(top) { GlassSheet { Box(Modifier.fillMaxSize().background(Bg)) { CollectionScreen(vm, top.collectionId, top.folderId, onBack = pop, onOpen = open) } } }
            }
            is Screen.Together -> if (surfAll) key(top) { keep(top) { SurfMiddle(Bg) { SurfTogether(vm, onBack = pop, onOpen = open, onPlayRoom = playRoom, startItem = top.item) } } } else key(top) {
                WatchTogetherPage(vm, onBack = pop, onOpen = open, startChat = top.chat, startItem = top.item, onPlayRoom = playRoom)
            }
            Screen.Library -> key(top) { keep(top) { GlassSheet { LibraryPage(vm, onBack = pop, onOpen = open, onPlay = { stack.add(it) }) } } }
            Screen.Downloads -> key(top) { keep(top) { SurfMiddle(Bg) { SurfDownloads(vm, onBack = pop, onPlay = { stack.add(it) }) } } }
            is Screen.Watchlist -> if (surfAll) key(top) { keep(top) { if (top.calendar) SurfMiddle(Bg) { SurfCalendar(vm, pop, open) } else SurfMyList(vm, pop, open) } } else key(top) { GlassSheet { WatchlistPage(vm, onBack = pop, onOpen = open, startCalendar = top.calendar) } }
            Screen.Notes -> key(top) { keep(top) { GlassSheet { if (SurfWide.size() > 0) Box(Modifier.fillMaxSize().background(Bg)); SurfMiddle { NotificationsPage(onBack = pop, onTogether = { stack.add(Screen.Together()) }, onOpen = open) } } } }
            null -> places.SaveableStateProvider("tabs") {
            // 0.9.25 Liquid glass: the tab pages are recorded once, and the bar and the Island bend them.
            val liquid = Liquid.on(texts)
            val surf = Surf.on(texts)
            val surfPanels = if (surf) remember { SurfPanels() } else null
            val liquidBd = rememberBackdrop()
            val liquidCtx = androidx.compose.ui.platform.LocalContext.current
            val openMusic: () -> Unit = {
                if (Feature.music) runCatching { liquidCtx.startActivity(android.content.Intent(liquidCtx, MusicActivity::class.java).apply {
                    action = android.content.Intent.ACTION_VIEW
                    flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra("musicHome", true)
                    putExtra("skipIntro", true)   // 0.9.31: from inside Xstream: no opening animation or profile picker
                    MusicLibraryStore.currentProfileId()?.let { putExtra("profileId", it) }
                }) } else tab = 2
            }
            CompositionLocalProvider(LocalLiquidBackdrop provides if (liquid) liquidBd else null, LocalSurfPanels provides surfPanels) {
            Box(Modifier.fillMaxSize().background(Bg).nestedScroll(scrollWatcher)) {
                Box(Modifier.fillMaxSize().then(if (liquid) Modifier.backdropSource(liquidBd) else Modifier).then(if (voiceOpen && !surf) Modifier.blur(10.dp) else Modifier)
                    .then(if (surf && SurfWide.rail()) Modifier.padding(start = SurfWide.RAIL_SPACE) else Modifier)) {
                val tabPage: @Composable (Int) -> Unit = { shownTab ->
                when (shownTab) {
                    4 -> if (liquid) Box(Modifier.fillMaxSize()) { LiquidPageTint(); if (Feature.connect32) CompositionLocalProvider(LocalSurf provides surf) { ConnectTab(onExit = { tab = 0 }, onTogether = { stack.add(Screen.Together()) }) } else LiquidChatsTab(onTogether = { stack.add(Screen.Together()) }) }
                         else LaunchedEffect(Unit) { tab = 0 }
                    0 -> HomeScreen(
                        vm, homeList, capsuleAnim, open, { stack.add(it) },
                        onLive = { stack.add(Screen.Live) },
                        onAi = { voiceOpen = true },
                        onManual = { m, k -> stack.add(Screen.Detail(m, k)) },
                        onOpenCollection = { c, f -> stack.add(Screen.Collection(c.id, f.id)) },
                        onNotes = { stack.add(Screen.Notes) },
                        onTogether = { stack.add(Screen.Together()) },
                    )
                    Surf.MUSIC -> if (surf) SurfMusic(vm) { tab = 0 } else LaunchedEffect(Unit) { tab = 0 }
                    Surf.XPRESS -> if (surf) SurfXpress(vm) { tab = 0 } else LaunchedEffect(Unit) { tab = 0 }
                    1 -> GlassSheet { SearchScreen(vm, "", open) }
                    2 -> GlassSheet { LibraryPage(vm, onBack = { tab = 0 }, onOpen = open, onPlay = { stack.add(it) }) }
                    else -> MySpaceScreen(
                        vm,
                        onSettings = { stack.add(Screen.Settings()) },
                        onProfile = { stack.add(Screen.Settings("profileEdit")) },
                        onSwitchProfile = { vm.leaveProfile() },
                        onOpen = open,
                        onPlay = { stack.add(it) },
                        onManual = { m, k -> stack.add(Screen.Detail(m, k)) },
                        onLibrary = { stack.add(Screen.Library) }, onDownloads = { stack.add(Screen.Downloads) },
                        onTogether = { stack.add(Screen.Together()) },
                        onWatchlist = { stack.add(Screen.Watchlist()) },
                        onCalendar = { stack.add(Screen.Watchlist(true)) },
                        onNotifications = { stack.add(Screen.Notes) },
                    )
                }
                }
                // 0.9.78: Music, Xpress and Xconnect keep their saved state (scroll places, picked tabs) between visits;
                // the pages themselves still leave when another tab opens, so a hidden tab plays nothing, keeps the
                // screen on for nothing, locks no rotation and reads no chat.
                val keepTabs = rememberSaveableStateHolder()
                // Surf UI: the old page drifts away and fades, the new one follows it in, the same way as the bar.
                if (surf) androidx.compose.animation.AnimatedContent(tab, Modifier.fillMaxSize(), transitionSpec = {
                    val way = if (Surf.place(targetState) >= Surf.place(initialState)) 1 else -1
                    val move = surfSpring<androidx.compose.ui.unit.IntOffset>(0.42f)
                    (androidx.compose.animation.slideInHorizontally(move) { way * it / 4 } + androidx.compose.animation.fadeIn(tween(210, 40)) + androidx.compose.animation.scaleIn(surfSpring(0.42f), initialScale = 0.97f)) togetherWith
                        (androidx.compose.animation.slideOutHorizontally(move) { -way * it / 4 } + androidx.compose.animation.fadeOut(tween(150)) + androidx.compose.animation.scaleOut(surfSpring(0.42f), targetScale = 0.97f))
                }, label = "surfPages") { t -> Box(Modifier.fillMaxSize()) { if (t == Surf.MUSIC || t == Surf.XPRESS || t == 4) keepTabs.SaveableStateProvider("tab$t:${profile?.id}") { tabPage(t) } else tabPage(t) } }
                else tabPage(tab)
                }
                val navHidden by NavHide.on.collectAsState()
                val onNavTab: (Int) -> Unit = {
                    scrolledDown = false
                    if (it == 0 && tab == 0) { scope.launch { homeList.animateScrollToItem(0) }; vm.refresh() } else tab = it
                }
                // 0.9.75: Settings › Layout › Bottom bar — Orbit (Live), Horizon (StreamX) or Capsule.
                if (surf) {
                    LaunchedEffect(tab) { surfPanels?.close() }
                    // Tablet look: the bar stands upright at the left from 840 dp on (SurfWide).
                    val wideSize = SurfWide.size(); val weakCtx = androidx.compose.ui.platform.LocalContext.current; val weakOne = remember { SurfWide.weak(weakCtx) }; SideEffect { SurfWide.weakNow = weakOne && wideSize > 0; SurfWide.gridCols.intValue = when (wideSize) { 2 -> 6; 1 -> 4; else -> 3 } }
                    if (SurfWide.rail()) {
                        SurfRail(vm, tab, capsuleAnim, onTab = onNavTab, modifier = Modifier.align(Alignment.CenterStart).tourTarget("nav"))
                        SurfWideSectionTabs(tab, Modifier.align(Alignment.BottomStart).padding(start = SurfWide.RAIL_SPACE + 16.dp, bottom = 20.dp))
                        SurfWideMini(tab, Modifier.align(Alignment.BottomEnd))
                    } else SurfBar(vm, tab, capsuleAnim, onTab = onNavTab, modifier = Modifier.align(Alignment.BottomCenter).tourTarget("nav"))
                }
                else if (liquid) {
                    LiquidTabBar(tab, capsuleAnim, profile?.name.orEmpty(), onTab = onNavTab, onMusic = openMusic, modifier = Modifier.align(Alignment.BottomCenter).tourTarget("nav"))
                    // 0.9.29: no app-drawn Island (owner): phones have their own.
                }
                else if (!(navHidden && tab == 2)) when (barKindOf(texts)) {
                    "orbit" -> PhoneOrbitBar(tab, vm, compact = capsuleAnim, onTab = onNavTab, modifier = Modifier.align(Alignment.BottomCenter).tourTarget("nav"))
                    "capsule" -> PhoneCapsuleBar(tab, vm, compact = barAnim, onTab = onNavTab, modifier = Modifier.align(Alignment.BottomCenter).tourTarget("nav"))
                    else -> BottomNav(tab, vm, compact = barAnim, onTab = onNavTab, modifier = Modifier.align(Alignment.BottomCenter).tourTarget("nav"))
                }
                if (surf) SurfMeFan(vm)
                // 0.9.82: Aiden comes out of his window when you can't choose (only Home, nothing open).
                if (surf && profile != null) { val asking by VoiceAskBus.pending.collectAsState()
                    GenieHost(vm, free = tab == 0 && stack.isEmpty() && !voiceOpen && asking == null) { m -> pendingDetailPlay.value = m.id; open(m) } }
                val bellTogether by BellNav.together.collectAsState()
                LaunchedEffect(bellTogether) { if (bellTogether) { BellNav.together.value = false; stack.add(Screen.Together()) } }
                surfPanels?.let { SurfPanelHost(it) }
            }
            }   // LocalLiquidBackdrop
            }   // null ->
        }
            }
        }
        if (profile != null && stack.lastOrNull() !is Screen.Player && stack.lastOrNull() !is Screen.Trailer) voteFor?.let { m ->
            key(m.id) { VoteCapsule(m, onVote = { v -> vm.vote(m, v) }, onDismiss = { voteFor = null }) }
        }
        // The AI card: over any screen (the wake word can call it during a movie). Playing a title leaves the player.
        // A question from the search or a film's page. On top of that page too (it used to open behind it).
        val voiceAsk by VoiceAskBus.pending.collectAsState()
        // 0.9.82: a video Aiden found opens in the Xpress tab.
        val goVideo by XpressGo.video.collectAsState()
        LaunchedEffect(goVideo) { if (goVideo != null && Surf.on(texts) && Feature.xpress) { voiceOpen = false; VoiceAskBus.pending.value = null; stack.clear(); tab = Surf.XPRESS } }
        val called by FriendCall.wants.collectAsState()
        LaunchedEffect(called) { if (called) { FriendCall.wants.value = false; voiceOpen = true } }
        DisposableEffect(profile != null) { FriendCall.host = profile != null; onDispose { FriendCall.host = false } }
        LaunchedEffect(profile?.id) { if (profile != null && !BuildConfig.IS_TV) { delay(8_000); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { FriendPost.due(vm.appContext) } } } }
        if (profile != null) voiceAsk?.let { said -> key(said) { VoiceAssistant(vm, onClose = { VoiceAskBus.pending.value = null }, onOpen = { VoiceAskBus.pending.value = null; open(it) }, firstAsk = said) } }
        if (profile != null && voiceOpen) VoiceAssistant(vm, onClose = { voiceOpen = false; AiPlayerBus.unduck() }, onOpen = { m ->
            voiceOpen = false
            if (pendingDetailPlay.value != null) while (stack.lastOrNull() is Screen.Player) stack.removeAt(stack.lastIndex) else AiPlayerBus.unduck()
            open(m)
        })
        // Watch together invite (🔔 notification or a link): "Who's watching?" first, then join the room and open its video.
        val joinAsk by JoinIntent.code.collectAsState()
        LaunchedEffect(joinAsk, profile) {
            val c = joinAsk ?: return@LaunchedEffect
            if (!JoinIntent.asked) {
                JoinIntent.asked = true
                StartupState.autoPickDone = true
                if (profile != null) { vm.leaveProfile(); return@LaunchedEffect }
            }
            if (profile == null) return@LaunchedEffect
            // Joined in its own job: clearing the code restarts this effect, which used to cancel the join halfway.
            JoinIntent.code.value = null
            scope.launch {
                Snack.show("Joining the watch party…")
                // Right after a cold start the account can still be loading: wait for it briefly.
                var waited = 0
                while (Cloud.user.value == null && waited < 10_000) { delay(250); waited += 250 }
                var res: Pair<RoomState?, String?> = null to null
                for (attempt in 0 until 3) {
                    res = Together.join(c)
                    if (res.first != null || res.second?.startsWith("No room") == true || res.second == Together.WAITING_HOST) break
                    delay(1200)
                }
                val st = res.first
                ActLog.add("TOGETHER", if (st != null) "invite: joined $c" else "invite: $c failed (${res.second})")
                if (st == null) { Snack.show(res.second ?: "Couldn't join the room"); return@launch }
                val expected = st.pos + if (st.playing) (System.currentTimeMillis() - st.receivedAt + 300) else 0L
                stack.removeAll { it is Screen.Player }
                stack.add(Screen.Player(st.title, st.url, emptyList(), key = st.key, image = st.image, resumeMs = expected, type = st.type))
            }
        }
        if (profile == null && joinAsk != null) InviteBanner()
        // Watch together: your name card and lists, and what a notification asked to open (a chat, a plan).
        val joinCtxForName = androidx.compose.ui.platform.LocalContext.current
        LaunchedEffect(profile?.id, profile?.ver) {
            if (profile == null || BuildConfig.IS_TV) return@LaunchedEffect
            Together.myName = profile?.name ?: ""
            ConnectLocal.init(joinCtxForName); ConnectLocal.myName = Together.myName   // 0.9.41: Xconnect's own shortcut uses this name too
            profile?.let { p -> runCatching { XcFaces.mine(joinCtxForName, vm.avatarFile(p), p.avatar, p.ver) } }   // 0.9.43: the picture friends see
            Social.publishCard(); runCatching { Social.refresh() }
            if (Feature.xconnect) runCatching { SocialXcStore.warm(joinCtxForName) }   // 0.9.77: the chats are up to date before you open them
        }
        val socialChat by SocialIntent.chat.collectAsState()
        val socialPlan by SocialIntent.plan.collectAsState()
        val socialOpen by SocialIntent.open.collectAsState()
        LaunchedEffect(socialChat, socialPlan, socialOpen, profile?.id) {
            if (profile == null || BuildConfig.IS_TV || (!socialOpen && socialChat == null && socialPlan == null)) return@LaunchedEffect
            val c = socialChat; val pl = socialPlan
            SocialIntent.chat.value = null; SocialIntent.plan.value = null; SocialIntent.open.value = false
            // 0.9.42: a message opens in Xconnect, never on the Watch together page.
            if (c != null && Feature.xconnect) {
                joinCtxForName.startActivity(XconnectSetup.intent(joinCtxForName).putExtra("chatId", c)); return@LaunchedEffect
            }
            // A plan reminder without a room yet: you start it (opens the title and plays; the room starts by itself).
            if (pl != null) {
                val it0 = Social.item(pl.first)
                val p = it0?.plans?.firstOrNull { it.id == pl.second }
                if (it0 != null && p != null && p.room == null && p.at - System.currentTimeMillis() < 3 * 3600_000L) {
                    Social.watchNow(it0, p); pendingDetailPlay.value = it0.meta.id; stack.add(Screen.Detail(it0.meta)); return@LaunchedEffect
                }
            }
            stack.add(Screen.Together(chat = c, item = pl?.first))
        }
        // Home screen widget: open the title and press Play (it resumes where you stopped).
        val widgetAsk = WidgetOpen.pending.value
        LaunchedEffect(widgetAsk, profile) {
            val (k, title) = widgetAsk ?: return@LaunchedEffect
            if (profile == null) return@LaunchedEffect
            WidgetOpen.pending.value = null
            val base = k.substringBefore(":")
            val series = k.contains(":")
            stack.clear()
            stack.add(Screen.Detail(Meta(id = base, type = if (series) "series" else "movie", name = title.substringBefore("  S"))))
            pendingDetailPlay.value = base
        }
        // First-time visual tour, one screen at a time (after the short start guide). 0.9.77: not with Surf UI, which shows its film instead.
        if (!Surf.EVERYONE && profile != null && !texts["guideDone"].isNullOrEmpty() && !showSplash && !BuildConfig.IS_TV) {
            val topScreen = stack.lastOrNull()
            when {
                topScreen == null && tab == 0 -> TourOverlay("home", HomeTour)
                topScreen == null && tab == 3 -> TourOverlay("myspace", MySpaceTour)
                topScreen is Screen.Detail -> TourOverlay("detail", DetailTour)
                topScreen is Screen.Player -> TourOverlay("player", PlayerTour)
            }
        }
        if (Surf.EVERYONE && profile != null && !showSplash) GuideGate(stack.isEmpty() && (!Feature.tasteRows || !texts["tasteDone"].isNullOrEmpty()) && !tasteTitlesDue(texts, profile))
        // 0.9.86: after Who's watching and after the guide film, never over a film, a call or another page.
        if (Surf.EVERYONE && profile != null && !showSplash) CallsReadyGate(stack.isEmpty() && !GuideFilms.show && !GuideFilms.due(androidx.compose.ui.platform.LocalContext.current) && (!Feature.tasteRows || !texts["tasteDone"].isNullOrEmpty()) && !tasteTitlesDue(texts, profile))
        if (!Surf.EVERYONE && profile != null && texts["guideDone"].isNullOrEmpty()) QuickGuide { vm.setText("guideDone", "1") }
        // First start on a profile: Turbo or Classic (each profile chooses once; Settings › Sources & Extensions later).
        // 0.9.9 (addonFirst): no Turbo / Classic question — one merged pipeline.
        if (!BuildConfig.IS_TV && !Feature.addonFirst && profile != null && texts["srcMode"].isNullOrEmpty()) FirstWatchChooser(vm)
        // 0.9.1 (tasteRows): then once — what do you like to watch, and in which languages (Home is personalised from it).
        else if (!BuildConfig.SMOKE && Feature.tasteRows && !BuildConfig.IS_TV && profile != null && !texts["guideDone"].isNullOrEmpty() && texts["tasteDone"].isNullOrEmpty() && !showSplash) TasteOnboarding(vm) {}
        // 0.9.1 (tastePick): then once — titles you love (tap posters or search any title).
        else if (!BuildConfig.SMOKE && profile != null && !texts["guideDone"].isNullOrEmpty() && tasteTitlesDue(texts, profile) && !showSplash && stack.lastOrNull() !is Screen.Player)
            androidx.compose.ui.window.Dialog({}, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) { TasteTitlesScreen(vm) {} }
        // 0.9.76: "Choose your look" once per profile (new and existing): Home style + theme (Glass first, NEW). Skip = All Live.
        else if (!BuildConfig.SMOKE && profile != null && !texts["guideDone"].isNullOrEmpty() && lookDue(texts, profile) && !showSplash && stack.lastOrNull() !is Screen.Player)
            androidx.compose.ui.window.Dialog({}, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
                FirstLookScreen(vm) {}
            }
        // Built-in servers (CNCVerse / HdHub links published from Developer's Corner) and the Connect PenguPlay card.
        // The look everyone shares (app logo, AI logo, X's voice) first — it's quick, and it used to wait behind the rest.
        // 0.9.78: the profile's music account is read once here, so the Music and Xpress tabs start ready.
        LaunchedEffect(profile?.id) { val pid = profile?.id; if (pid != null && Feature.music && !BuildConfig.IS_TV) {
            runCatching { MusicAccount.use(vm.appContext, pid) }
            // Music's first page is fetched once Home has settled, so the first visit doesn't start with a wait either.
            if (Surf.on(vm.texts.value) && Feature.musicOrbit && MusicAccount.current.value.mode.isNotEmpty()) { kotlinx.coroutines.delay(6_000); runCatching { YtMusic.home() } }
        } }
        LaunchedEffect(profile?.id) { if (profile != null) { Public.vm = vm; runCatching { AppLook.fetch(vm.appContext) }; runCatching { BuiltIns.sync(vm) }; runCatching { DevDefaults.sync(vm) }; runCatching { Official.apply(vm, vm.appContext) } } }
        // Back in front: the shared look (AI logo) and the developer's defaults (row names…) again, so changes show without a restart.
        val lo = androidx.lifecycle.compose.LocalLifecycleOwner.current
        LaunchedEffect(lo, profile?.id) {
            if (profile == null) return@LaunchedEffect
            lo.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                runCatching { AppLook.refresh(vm.appContext) }
                runCatching { DevDefaults.sync(vm) }
            }
        }
        // CloudStream plugins "kept warm" (Source Test › CloudStream): loaded and woken in the background.
        // Plugin mode: every switched-on plugin is loaded and woken at start, so a title page gets its links at once.
        LaunchedEffect(profile?.id) {
            if (profile == null || BuildConfig.IS_TV) return@LaunchedEffect
            // Warm-up starts a few seconds after Home is up (the app opens smoothly first). A title played before then
            // starts its own plugins at once, so playing is never slower. Plugins are checked (repaired, updated) and
            // woken on every start whenever any are switched on.
            // 0.9.56 (owner): MovieBox first, 2 s after Home; the others are only loaded, later.
            delay(2_000)
            if (vm.pluginMode()) runCatching { CsPlugins.warmMovieBox(vm.appContext) }
            delay(2_000)
            // 0.9.79: quiet start — not while you are scrolling (at most 15 s more).
            if (!BuildConfig.IS_TV) TvIdle.waitQuiet(1_500, 15_000)
            runCatching { CsPlugins.init(vm.appContext); CsPlugins.upkeep(); if (CsPlugins.enabled.value.isNotEmpty()) CsPlugins.loadRest(); MbApis.soon() }
            if (!(vm.store("csWarm") == "yes" || vm.pluginMode())) return@LaunchedEffect
            // Plugin mode: the first two Continue Watching titles get their Quick Play links fetched now (kept 10 minutes),
            // so tapping them starts at once.
            suspend fun cwAhead() {
                if (!vm.pluginMode() || vm.qsAddons().isEmpty()) return
                vm.progress.value.filter { !(it.durationMs > 0 && it.positionMs >= it.durationMs * 0.95) }.take(2).forEach { pr ->
                    val type = if (pr.key.contains(":")) "series" else "movie"
                    runCatching { kotlinx.coroutines.withTimeoutOrNull(40_000) { PluginSources.modeStreams(vm, type, pr.key, setOf(MB_ANY), null).first { (l, d) -> d || l.isNotEmpty() } } }
                }
            }
            cwAhead()
            // Kept warm: woken again every 9 minutes while the app is open (sites close idle connections; links expire).
            // Quick Play's plugins stay warm the whole time the app is open: a tiny search every 3 minutes keeps their
            // sites' connections and cookies alive (that's why CloudStream with Netflix open starts everything at once).
            var tick = 0
            while (true) {
                kotlinx.coroutines.delay(3 * 60_000L); tick++
                if (!vm.pluginMode()) continue
                if (PlayingSrc.open > 0 || !AppFront.on.value) continue
                runCatching { CsPlugins.warmMovieBox(vm.appContext) }
                if (tick % 3 == 0) cwAhead()
            }
        }
        // 0.9.78: the next episodes come by themselves, when that is switched on.
        LaunchedEffect(profile?.id) { if (profile != null && !BuildConfig.IS_TV) { delay(45_000); runCatching { FriendNext.run(vm, vm.appContext) } } }
        // StreamX: no "Connect PenguPlay" prompt — servers come from Developer's Corner.
        val askWl by WatchlistAsk.pending.collectAsState()
        askWl?.let { m -> AddToWatchlistSheet(vm, m) { WatchlistAsk.pending.value = null } }
        val rmWl by WatchlistAsk.removing.collectAsState()
        rmWl?.let { (m, r) -> RemoveFriendPickSheet(vm, m, r) { WatchlistAsk.removing.value = null } }
        if (profile != null && stack.isEmpty() && !showSplash && !texts["guideDone"].isNullOrEmpty()) PenguConnectPrompt(vm)
        if (showSplash) StartupSplash { showSplash = false }
        if (!BuildConfig.IS_TV) profile?.let { p -> MusicHost(vm, p.id, p.name) }
        SnackHost()
    }
}

/**
 * Animates towards [target] whenever it changes. [target] is read inside snapshotFlow (not in composition), so the
 * state it reads can flip as often as it likes without recomposing anything. The first value is applied instantly.
 */
private suspend fun Animatable<Float, AnimationVector1D>.follow(target: () -> Float) {
    var first = true
    snapshotFlow(target).distinctUntilChanged().collectLatest { v ->
        if (first) { first = false; snapTo(v) } else animateTo(v, tween(260))
    }
}

/** Hotstar-style bottom bar: 3 items, dark base with a glowing curved top edge. Shrinks while scrolling down. */
@Composable
fun BottomNav(tab: Int, vm: AppViewModel, compact: State<Float>, onTab: (Int) -> Unit, modifier: Modifier = Modifier) {
    var switcher by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    // The compact animation is a pure layer translation (draw phase): the bar's contents are not re-laid-out,
    // recomposed or redrawn while it moves.
    Box(modifier.fillMaxWidth().graphicsLayer { translationY = compact.value * 16.dp.toPx() }) {
        Spacer(Modifier.matchParentSize().drawWithCache {
            // Paths, brushes and strokes are built once per size / theme colour, not on every draw.
            // A planet-like horizon: rises from the left, peaks a little right of centre, falls gently on the right.
            val glow = Accent
            val glow2 = Palette.accent2
            val yl = 26.dp.toPx(); val yr = 18.dp.toPx(); val peak = (-6).dp.toPx()
            val surface = Path().apply {
                moveTo(0f, yl); quadraticBezierTo(size.width * 0.5f, peak, size.width, yr)
                lineTo(size.width, size.height); lineTo(0f, size.height); close()
            }
            val base = Brush.verticalGradient(listOf(Color(0xFA120E18), Color(0xFF07080C)))
            val edge = Path().apply { moveTo(0f, yl); quadraticBezierTo(size.width * 0.5f, peak, size.width, yr) }
            // Light is strongest on the left and fades towards the right, like sunrise on a horizon.
            val light = Brush.horizontalGradient(listOf(glow2, glow, glow.copy(alpha = 0.35f), glow.copy(alpha = 0.08f)))
            val wide = Stroke(width = 14.dp.toPx())
            val mid = Stroke(width = 7.dp.toPx())
            val thin = Stroke(width = 2.2.dp.toPx())
            onDrawBehind {
                drawPath(surface, base)
                drawPath(edge, light, style = wide, alpha = 0.10f)
                drawPath(edge, light, style = mid, alpha = 0.22f)
                drawPath(edge, light, style = thin)
            }
        })
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 14.dp).height(66.dp),
            horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically,
        ) {
            NavItem(tab == 0, t("navHome"), compact, { onTab(0) }) { c -> Icon(Icons.Default.Home, t("navHome"), Modifier.size(26.dp), tint = c) }
            NavItem(tab == 1, t("navSearch"), compact, { onTab(1) }) { c -> Icon(Icons.Default.Search, t("navSearch"), Modifier.size(26.dp), tint = c) }
            NavItem(tab == 2, "Library", compact, { onTab(2) }) { c -> Icon(Icons.Default.VideoLibrary, "Library", Modifier.size(26.dp), tint = c) }
            Box {
                val profiles by vm.profiles.collectAsStateWithLifecycle()
                var hover by remember { mutableIntStateOf(-1) }
                var adding by remember { mutableStateOf(false) }
                val density = LocalDensity.current
                val itemPx = with(density) { 72.dp.toPx() }
                val gapPx = with(density) { 34.dp.toPx() }
                val sel = tab == 3
                val accent = BtnColor
                val glow = remember(accent) { Brush.radialGradient(listOf(accent.copy(alpha = 0.42f), accent.copy(alpha = 0.10f), Color.Transparent)) }
                Box(
                    Modifier.width(96.dp).fillMaxHeight().clip(RoundedCornerShape(22.dp))
                        .pointerInput(profiles.size) {
                            // Tap = Profile tab. Hold = the profiles capsule opens above; slide up and let go on a profile to switch.
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                    while (true) { val e = awaitPointerEvent(); if (e.changes.all { !it.pressed }) return@withTimeoutOrNull false }
                                    @Suppress("UNREACHABLE_CODE") false
                                } == null
                                if (!held) { onTab(3); return@awaitEachGesture }
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress); switcher = true; hover = -1
                                while (true) {
                                    val e = awaitPointerEvent()
                                    val c = e.changes.firstOrNull() ?: break
                                    if (!c.pressed) break
                                    c.consume()
                                    // Slots from the top: "+ Add profile", then the profiles; the finger is measured from the bar.
                                    val up = -(c.position.y) - gapPx
                                    val total = profiles.size + 1
                                    val fromBottom = if (up < 0f) -1 else (up / itemPx).toInt()
                                    val idx = if (fromBottom in 0 until total) { val top = total - 1 - fromBottom; if (top == 0) profiles.size else top - 1 } else -1
                                    if (idx != hover) { hover = idx; if (idx >= 0) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                                }
                                val wantsAdd = hover == profiles.size
                                val pick = profiles.getOrNull(hover)
                                hover = -1
                                if (wantsAdd) { switcher = false; adding = true }
                                if (pick != null) {
                                    switcher = false
                                    if (pick.id == vm.current.value?.id) onTab(3) else ProfileLock.ask(pick) { vm.selectProfile(pick); onTab(3) }
                                }
                            }
                        }
                        .then(if (sel) Modifier.background(glow) else Modifier),
                    Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Avatar(vm, 30.dp, if (sel) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
                        if (sel) Text("Profile", Modifier.graphicsLayer { alpha = 1f - compact.value; compositingStrategy = CompositingStrategy.ModulateAlpha },
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
                    }
                }
                if (switcher) ProfileSwitcher(vm, hover, onDismiss = { switcher = false }, onPicked = { switcher = false; onTab(3) }, onAdd = { switcher = false; adding = true })
                if (adding) ProfileEditor(vm, null) { adding = false }
            }
        }
    }
}

@Composable
private fun NavItem(
    selected: Boolean, label: String, compact: State<Float>, onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null, icon: @Composable (Color) -> Unit,
) {
    val c = if (selected) Color.White else Color(0xFF8A94A8)
    val click by rememberUpdatedState(onClick)
    val longClick by rememberUpdatedState(onLongClick)
    val hasLong = onLongClick != null
    val accent = BtnColor
    val selectedGlow = remember(accent) { Brush.radialGradient(listOf(accent.copy(alpha = 0.42f), accent.copy(alpha = 0.10f), Color.Transparent)) }
    Box(
        Modifier.width(96.dp).fillMaxHeight().clip(RoundedCornerShape(22.dp))
            .pointerInput(hasLong) {
                detectTapGestures(onTap = { click() }, onLongPress = if (hasLong) { _: Offset -> longClick?.invoke() } else null)
            }
            .then(if (selected) Modifier.background(selectedGlow) else Modifier),
        Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            icon(c)
            // Fade in the draw phase; ModulateAlpha avoids an offscreen buffer for the label on every frame.
            if (selected) Text(label, Modifier.graphicsLayer {
                alpha = 1f - compact.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c, maxLines = 1)
        }
    }
}

/** Quick profile switcher: a vertical capsule of avatars above the Profile button (slide a finger to pick, or tap). */
@Composable
private fun ProfileSwitcher(vm: AppViewModel, hover: Int, onDismiss: () -> Unit, onPicked: () -> Unit, onAdd: () -> Unit) {
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val current by vm.current.collectAsStateWithLifecycle()
    val above = remember {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val x = (anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2).coerceIn(16, maxOf(16, windowSize.width - popupContentSize.width - 16))
                val y = (anchorBounds.top - popupContentSize.height - 8).coerceAtLeast(0)
                return IntOffset(x, y)
            }
        }
    }
    Popup(popupPositionProvider = above, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        val shape = RoundedCornerShape(40.dp)
        val pop = remember { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(Unit) { pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = 420f)) }
        Column(
            Modifier.graphicsLayer {
                val v = pop.value
                alpha = v.coerceIn(0f, 1f); scaleX = 0.88f + 0.12f * v; scaleY = scaleX
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
            }.shadow(18.dp, shape).clip(shape).background(Color(0xF21A1820)).border(1.dp, Color(0x26FFFFFF), shape)
                .padding(horizontal = 8.dp, vertical = 13.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // "+ Add profile" at the top of the capsule.
            run {
                val hot = hover == profiles.size
                val grow by androidx.compose.animation.core.animateFloatAsState(if (hot) 1.18f else 1f, label = "hovAdd")
                Column(
                    Modifier.width(66.dp).height(72.dp).graphicsLayer { scaleX = grow; scaleY = grow }
                        .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onAdd),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.size(52.dp), Alignment.Center) {
                        if (hot) WaterRipple(Modifier.matchParentSize())
                        Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0x22FFFFFF)).border(2.dp, if (hot) Color.White else Color(0x44FFFFFF), CircleShape), Alignment.Center) {
                            Icon(Icons.Default.Add, "Add profile", Modifier.size(24.dp), tint = Color.White)
                        }
                    }
                    Text("Add", Modifier.padding(top = 2.dp), fontSize = 11.sp, color = Color(0xFFB6BDCC), maxLines = 1)
                }
            }
            profiles.forEachIndexed { i, pr ->
                val on = pr.id == current?.id
                val hot = i == hover
                val grow by androidx.compose.animation.core.animateFloatAsState(if (hot) 1.18f else 1f, label = "hov")
                Column(
                    Modifier.width(66.dp).height(72.dp).graphicsLayer { scaleX = grow; scaleY = grow }
                        .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { if (!on) ProfileLock.ask(pr) { vm.selectProfile(pr); onPicked() } else onPicked() },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    // A round ring that hugs the avatar (red = this profile, white = under your finger), with water rings spreading.
                    Box(Modifier.size(52.dp), Alignment.Center) {
                        if (hot) WaterRipple(Modifier.matchParentSize())
                        ProfileAvatar(vm, pr, 44.dp, if (hot) Modifier.border(2.dp, Color.White, CircleShape) else if (on) Modifier.border(2.dp, Accent, CircleShape) else Modifier, animate = false)
                    }
                    Text(pr.name, Modifier.padding(top = 4.dp), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) Color.White else Color(0xFFB6BDCC))
                }
            }
        }
    }
}

@Composable
fun Poster(m: Meta, modifier: Modifier = Modifier, onClick: (Meta) -> Unit) {
    AsyncImage(
        model = m.poster, contentDescription = m.name, contentScale = ContentScale.Crop,
        modifier = modifier.aspectRatio(2f / 3f).clip(RoundedCornerShape(posterCorner())).background(Surface1).clickable { onClick(m) },
    )
}

// ───────────── Search ─────────────
@Composable
fun SearchScreen(vm: AppViewModel, initial: String, onOpen: (Meta) -> Unit) {
    PremiumSearch(vm, initial, onOpen)
}

/** StreamX: "Bringing everything over from your account" after signing in, and a clear note if the account is empty. */
@Composable
private fun RestoreScreen(busy: Boolean, onDifferent: () -> Unit, onContinue: () -> Unit) {
    val status by Cloud.status.collectAsState()
    val user by Cloud.user.collectAsState()
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(busy) { slow = false; if (busy) { kotlinx.coroutines.delay(20_000); slow = true } }
    Box(Modifier.fillMaxSize().background(Color(0xFF0B0B10)).statusBarsPadding().navigationBarsPadding().padding(28.dp), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppMark(40.dp)
                Spacer(Modifier.width(10.dp)); Wordmark("${Brand.NAME}", 26.sp)
            }
            if (busy) {
                Text("Bringing your profiles, pictures and settings from your account", fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                androidx.compose.material3.CircularProgressIndicator(color = Accent, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                Text(status.ifBlank { "Connecting…" }, fontSize = 13.sp, color = Color(0xFF9AA3B5))
                if (slow) {
                    Text("This is taking longer than usual. Signed in as ${user?.email.orEmpty()}.", fontSize = 13.sp, color = Color(0xFFFFC27A),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    androidx.compose.material3.TextButton(onContinue) { Text("Continue without waiting") }
                    androidx.compose.material3.TextButton(onDifferent) { Text("Use a different account") }
                }
            } else {
                Text("This account has no profiles saved yet", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("You're signed in as ${user?.email.orEmpty()}. If ${Brand.NAME} uses a different email, sign in with that one to bring your profiles over.",
                    fontSize = 13.sp, color = Color(0xFF9AA3B5), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                androidx.compose.material3.TextButton(onDifferent) { Text("Use a different account") }
                androidx.compose.material3.TextButton(onContinue) { Text("Continue with this account") }
            }
        }
    }
}


/** Soft rings spreading out like water under the profile your finger is on. */
@Composable
private fun WaterRipple(modifier: Modifier) {
    val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "water")
    val t by inf.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1200, easing = androidx.compose.animation.core.LinearEasing)), label = "w")
    Spacer(modifier.drawBehind {
        for (k in 0..2) {
            val p = (t + k / 3f) % 1f
            drawCircle(Color(0xFF9FD8FF), radius = size.minDimension / 2f * (0.8f + 0.7f * p), alpha = 0.7f * (1f - p), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }
    })
}

/** "Hey Aiden" hands-free wake word: off in this version (the setting is hidden). */
const val WakeWordOff = true
