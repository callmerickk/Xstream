package com.example.streamnest

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the big Play button will do. */
private data class PlayTarget(val target: SourceTarget, val label: String, val resumeMs: Long, val frac: Float)

/**
 * Set to a title id (e.g. by the trailer player's "Play the movie") to make that title page press Play
 * as soon as it is shown again.
 */
val pendingDetailPlay = mutableStateOf<String?>(null)

// 0.9.78: with Glass (phones) the title card is a light frost on the same backdrop as the page (it was a second, darker
// block, so the card and the page beside it showed two different colours).
private val TitleCardBg: Color get() = if (Palette.glass && !BuildConfig.IS_TV) Color(0x1AFFFFFF) else glassy(Color(0xFF0E0F14))
private val CardRim = Color(0xFF1D1E25)
private val RoundBg: Color get() = glassy(Color(0xFF15161C))
private val TitleMuted = Color(0xFF8A94A8)
private val LinkRed = Color(0xFFFF3B45)

/** Tap and long-press without a ripple. */
internal fun Modifier.tapHold(onTap: () -> Unit, onHold: () -> Unit): Modifier = composed {
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val haptics = LocalHapticFeedback.current
    pointerInput(Unit) {
        detectTapGestures(onTap = { tap() }, onLongPress = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); hold() })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    vm: AppViewModel, meta0: Meta, onBack: () -> Unit, onOpen: (Meta) -> Unit = {}, sourcesFor: String? = null,
    onPlay: (Screen.Player) -> Unit,
    /** Tap on a cast member (opens the actor page). */
    onPerson: (TmCast) -> Unit = {},
    /** Unused now (trailers open TrailerActivity directly); kept so existing callers compile. */
    @Suppress("UNUSED_PARAMETER") onTrailer: (Screen.Trailer) -> Unit = {},
) {
    // 0.9.76: Glass theme — this title's picture behind the page.
    if (Palette.glass) LaunchedEffect(meta0.id) { GlassBg.url = meta0.background ?: meta0.poster }
    // 0.9.71 (from Xstream 0.8.12): a show's episode list saved on the phone shows at once (also offline), then is refreshed.
    var meta by remember { mutableStateOf(if (meta0.type == "series") vm.savedShow(meta0.id)?.takeIf { !it.videos.isNullOrEmpty() }
        ?.copy(poster = meta0.poster ?: vm.savedShow(meta0.id)?.poster) ?: meta0 else meta0) }
    // The audio language you last chose for this title goes first when its links are ranked here too.
    remember(meta0.id) { OrigLang.open(meta0.id); LangPick.current = vm.titleLang(meta0.id); 0 }
    var metaLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(meta0.id) { vm.fullMeta(meta0)?.let { meta = it }; metaLoaded = true }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val progress0 by vm.progress.collectAsStateWithLifecycle()
    val epProg by vm.epProgress.collectAsStateWithLifecycle()
    // StreamX: Continue Watching's entries plus every episode's own saved place.
    val progress = remember(progress0, epProg) { progress0 + epProg.values.filter { e -> progress0.none { it.key == e.key } } }
    val done by vm.doneKeys.collectAsStateWithLifecycle()
    val myList by vm.myList.collectAsStateWithLifecycle()
    val texts by vm.texts.collectAsStateWithLifecycle()
    val imdb = meta.id.substringBefore(":")

    var art by remember(imdb) { mutableStateOf<Art?>(null) }
    var tm by remember(imdb) { mutableStateOf<TmdbInfo?>(null) }
    LaunchedEffect(imdb) { tm = vm.tmdbInfo(imdb, meta.type) }
    var ratings by remember(imdb) { mutableStateOf<List<Rating>>(emptyList()) }
    var more by remember(imdb) { mutableStateOf<List<Meta>>(emptyList()) }
    var trailer by remember(imdb) { mutableStateOf<String?>(null) }
    // No extra artwork is downloaded: the page shows the poster Home already showed (it's in the image cache), so the
    // connection is free for readying the stream.
    LaunchedEffect(imdb) { ratings = vm.mdbRatings(imdb) }
    LaunchedEffect(imdb) { trailer = runCatching { vm.trailerId(meta) }.getOrNull() }
    LaunchedEffect(imdb, meta.genres) {
        val g = meta.genres.orEmpty().take(2)
        if (g.isNotEmpty() && isOn(texts["detailMore"] ?: "yes")) more = runCatching { vm.genreTitles(g, listOf(meta.type)) }.getOrDefault(emptyList()).filter { it.id != meta.id }.take(20)
    }
    // "If you liked": TMDB recommendations first, then (when an AI key is set) the AI's ranking.
    var picks by remember(imdb) { mutableStateOf<List<LikedPick>>(emptyList()) }
    var aiPicked by remember(imdb) { mutableStateOf(false) }
    LaunchedEffect(imdb, tm) {
        val info = tm ?: return@LaunchedEffect
        if (!isOn(texts["detailMore"] ?: "yes")) return@LaunchedEffect
        val cands = runCatching { vm.likedCandidates(imdb, info) }.getOrDefault(emptyList())
        picks = tmdbPicks(info, cands)
        // Their IMDb ids are looked up now, in the background: tapping a poster then opens its page at once (it waited
        // for this lookup before — the lag you felt).
        cands.take(12).forEach { r -> launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { vm.tmdbToImdb(r) } } }
        val ai = runCatching { vm.aiLikedPicks(imdb, meta.name, (info.release ?: meta.releaseInfo)?.take(4), meta.type, cands) }.getOrNull()
        if (!ai.isNullOrEmpty()) { picks = ai; aiPicked = true }
    }

    var pick by remember { mutableStateOf<SourceTarget?>(null) }
    var notOutAsk by remember { mutableStateOf(false) }
    // 0.9.70 (from Xstream): "In cinemas only" — Remind me · Play cinema copy · Close.
    var pendingCinema by remember { mutableStateOf<SourceTarget?>(null) }
    var playCinema by remember { mutableStateOf<SourceTarget?>(null) }
    if (notOutAsk) {
        var followed by remember { mutableStateOf(AvailableNow.following(ctx, meta.id)) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { notOutAsk = false },
            title = { Text("In cinemas only — not online yet") },
            text = { Text("${meta.name} is only in cinemas so far. A cinema recording may exist, but the picture and sound are poor. " +
                if (followed) "You'll get a notification the day it's out at home." else "Want a notification the day it's out at home?") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    followed = !followed; AvailableNow.follow(ctx, vm, meta, followed)
                    Snack.show(if (followed) "We'll tell you when ${meta.name} is out" else "Reminder off"); notOutAsk = false
                }) { Text(if (followed) "Stop reminding me" else "Remind me") }
            },
            dismissButton = {
                Row {
                    androidx.compose.material3.TextButton(onClick = { notOutAsk = false; playCinema = pendingCinema }) { Text("Play cinema copy") }
                    androidx.compose.material3.TextButton(onClick = { notOutAsk = false }) { Text("Close") }
                }
            },
        )
    }
    var actions by remember { mutableStateOf(false) }
    // 0.9.82 (A2): when the page goes away (a player, another app, the screen turning) the lifted Play closes with it,
    // so it can't be left standing on the poster when you come back.
    val lifeA = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifeA) { val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) actions = false }; lifeA.lifecycle.addObserver(o); onDispose { lifeA.lifecycle.removeObserver(o); actions = false } }
    var showVideos by remember { mutableStateOf(false) }
    var shareFriends by remember { mutableStateOf(false) }
    var planWatch by remember { mutableStateOf(false) }
    var openedSources by remember { mutableStateOf(false) }
    val subsJob = remember(pick?.videoId) { pick?.let { pk -> scope.async { runCatching { vm.subtitles(meta.type, pk.videoId) }.getOrDefault(emptyList()) } } }

    val episodes = remember(meta) { meta.videos.orEmpty().filter { it.season != null && it.episode != null }.sortedWith(compareBy({ it.season }, { it.episode })) }
    val seasons = remember(episodes) { episodes.mapNotNull { it.season }.distinct().sorted().let { s -> s.filter { it > 0 } + s.filter { it == 0 } } }

    val autoMode = t("autoPlayMode")
    val external = t("playerChoice") == "external"
    val quick = vm.qsActive()
    fun resumeFor(vid: String): Long = progress.firstOrNull { it.key == vid }
        ?.takeIf { it.durationMs <= 0 || it.positionMs < it.durationMs * 0.95 }?.positionMs ?: 0L
    fun target(ep: Video) = SourceTarget(ep.id, "${meta.name}  S${ep.season}E${ep.episode}", "S${ep.season} E${ep.episode}", ep.title ?: ep.name, ep.thumbnail)

    // The big button: resume where you left off, or the next episode / start.
    val playRect = remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val playTarget = remember(meta, progress, done, episodes) {
        if (episodes.isEmpty()) {
            val p = progress.firstOrNull { it.key == meta.id }
            val r = resumeFor(meta.id)
            PlayTarget(SourceTarget(meta.id, meta.name, null, null, null), if (r > 0) "Resume ${fmtTime(r)}" else "Play", r,
                if (p != null && p.durationMs > 0) (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) else 0f)
        } else {
            val mine = progress.filter { it.key.startsWith(meta.id + ":") }.maxByOrNull { it.updated }
            val ep = mine?.let { m -> episodes.firstOrNull { it.id == m.key } }
                ?: episodes.lastOrNull { it.id in done }?.let { last -> episodes.getOrNull(episodes.indexOf(last) + 1) }
                ?: episodes.firstOrNull { (it.season ?: 0) > 0 } ?: episodes.first()
            val r = resumeFor(ep.id)
            val p = progress.firstOrNull { it.key == ep.id }
            PlayTarget(target(ep), (if (r > 0) "Resume" else "Play") + " S${ep.season} E${ep.episode}", r,
                if (p != null && p.durationMs > 0) (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) else 0f)
        }
    }
    var season by remember(seasons, playTarget.target.videoId) {
        mutableIntStateOf(episodes.firstOrNull { it.id == playTarget.target.videoId }?.season ?: seasons.firstOrNull() ?: 1)
    }
    val shown = remember(episodes, season) { episodes.filter { it.season == season }.distinctBy { it.id } }
    // 0.9.10 (askAhead): the next 3 unwatched episodes after the Play target + the first 2 of the open season are asked ahead.
    if (Feature.askAhead && !BuildConfig.IS_TV && meta.type == "series") LaunchedEffect(playTarget.target.videoId, season, episodes.size) {
        if (episodes.isEmpty()) return@LaunchedEffect
        AfterPlayer.settled()
        kotlinx.coroutines.delay(2_000)   // the page's own preparing goes first
        val at = episodes.indexOfFirst { it.id == playTarget.target.videoId }
        val next = if (at < 0) emptyList() else episodes.drop(at + 1)
            .filter { (it.season ?: 0) > 0 && it.id !in done && airsIn(it.released) == null }.take(3)
        val open = shown.filter { (it.season ?: 0) > 0 && airsIn(it.released) == null }.take(2)
        CwAhead.ask(ctx, meta.id, (next + open).map { it.id }, "$season")
    }

    // Instant play: as soon as the page opens, find the streams and save the start of the best link to storage
    // (Prepare.kt). The line under the Play button says what happened.
    val level = vm.playerPref("quality").ifEmpty { texts["qsQuality"] ?: "auto" }
    val instantOn = !external && (quick || autoMode != "manual")
    LaunchedEffect(playTarget.target.videoId, quick, level) {
        AppFront.await()
        AfterPlayer.settled()   // just back from the video: the page first
        // CNCVerse (Vegamovies…) is asked from the moment the page opens, alongside MovieBox: its server needs time to
        // collect the links, so they are there for the HD upgrade once the video plays.
        SlowAddons.watch(vm, meta.type, playTarget.target.videoId)
        // 0.9.71 (from Xstream 0.8.16): the plugins get this title's name + year at once (they asked Cinemeta first).
        PluginSources.noteMeta(meta)
        // 0.9.1 (detailTiming): the title page's timing lines start here (nothing when the switch is off).
        if (Feature.detailTiming) DetailTiming.begin(meta.name, playTarget.target.videoId)
        if (!instantOn) { runCatching { if (quick) vm.quickStreams(meta.type, playTarget.target.videoId) else vm.allStreams(meta.type, playTarget.target.videoId) }; return@LaunchedEffect }
        Prepare.start(vm, ctx, meta.type, playTarget.target.videoId, playTarget.resumeMs, runtimeMs(meta.runtime), quick, level, meta)
    }
    // 0.9.77: searches still running for titles you already left are stopped (memory: browsing fast stacked them up).
    LaunchedEffect(playTarget.target.videoId) { LookAhead.opened(playTarget.target.videoId); PluginSources.focus(playTarget.target.videoId) }
    // Plugin mode: the Upgrade to 4K plugins are asked as soon as the page opens (their answers are kept), so the player
    // can ready the 4K file the moment the first picture of Quick Play is on.
    LaunchedEffect(playTarget.target.videoId) {
        if (!vm.pluginMode()) return@LaunchedEffect
        AfterPlayer.settled()
        PluginSources.noteMeta(meta)
        val names = vm.qs4kNames()
        if (names.isNotEmpty()) runCatching { vm.streamsFlow(meta.type, playTarget.target.videoId, only = names).collect { } }
    }
    val prep by Prepare.state.collectAsStateWithLifecycle()
    if (Feature.detailTiming) LaunchedEffect(prep) { DetailTiming.on(prep) }   // 0.9.1: timing lines only
    // Play pressed while it is still saving: stay here; start as soon as enough is saved (or fall back).
    var waitingFor by remember { mutableStateOf<SourceTarget?>(null) }
    var waitingResume by remember { mutableLongStateOf(0L) }
    var showPrepInfo by remember { mutableStateOf(false) }
    // Play pressed while Quick Play's CloudStream plugins are still getting their best link ready (≤ 20 s from the page
    // opening): wait for them, then play whatever is ready (CloudStream, else MovieBox).
    var csWait by remember { mutableStateOf<SourceTarget?>(null) }
    // A ready, paused player made for this page: freed when you leave without playing (Play takes it over first).
    val prepKey by rememberUpdatedState(playTarget.target.videoId)
    DisposableEffect(Unit) { onDispose { Preloader.release(prepKey) } }

    /** Play button / episode tap: Quick Start or auto modes go straight to the player, manual opens the sources page. */
    fun start(t: SourceTarget, forceSources: Boolean = false, fromStart: Boolean = false, cinemaOk: Boolean = false) {
        actions = false   // 0.9.82 (A2): the lifted Play never stays open over the poster while a video starts
        // Not out online yet (only in cinemas, or not released): no searching for links that would be the wrong film.
        // 0.9.70 (from Xstream): a clean copy (web / Blu-ray) already found on this page just plays; only without one comes
        // "In cinemas only", with Remind me · Play cinema copy · Close.
        if (meta.type == "movie" && !forceSources && !cinemaOk && meta.id.substringBefore(":") in CinemaOnly.hidden.value) {
            val st = Prepare.state.value
            val clean = st != null && st.key == t.videoId && st.ready && st.item?.let { !isCinemaCopy(it) } == true
            if (!clean) { notOutAsk = true; pendingCinema = t; return }
        }
        // Not out yet: say when it airs instead of searching every server for nothing.
        episodes.firstOrNull { it.id == t.videoId }?.let { ep -> airsIn(ep.released)?.let { Snack.show("${t.epLabel ?: "This episode"} · $it"); return } }
        // Downloaded: play the file on the phone (no internet needed).
        if (!forceSources) Downloads.readyFile(ctx, t.videoId)?.let { f ->
            onPlay(Screen.Player(t.title, android.net.Uri.fromFile(f).toString(), emptyList(), key = t.videoId, image = t.image ?: meta.background ?: meta.poster,
                resumeMs = if (fromStart) 0L else resumeFor(t.videoId), type = meta.type, meta = meta, source = "Downloaded", addon = "Downloads"))
            return
        }
        if (fromStart) {
            // Start from the beginning: drop any video prepared at the resume point and play from 0.
            Preloader.release(t.videoId)
            if (!forceSources) {
                onPlay(Screen.Player(t.title, "", emptyList(), key = t.videoId, image = t.image ?: meta.background ?: meta.poster,
                    resumeMs = 0L, type = meta.type, meta = meta, find = true, quick = quick))
                return
            }
        }
        when {
            forceSources -> pick = t
            instantOn && !fromStart && Prepare.csPendingFor(t.videoId) -> csWait = t
            instantOn && !fromStart -> {
                // Instant: the prepared link plays straight from storage; if it isn't ready yet, wait here.
                val st = Prepare.state.value
                PlayTiming.begin(t.title, "Play pressed · light: " + when {
                    st == null || st.key != t.videoId -> "not prepared yet"
                    st.ready -> "green"; st.failed -> "amber/red"; else -> "grey (still preparing)"
                } + (st?.takeIf { it.key == t.videoId }?.status?.let { " · $it" } ?: ""))
                // No waiting here any more: the player opens at once.
                // A Turbo link prepared long ago has probably expired (plugin links last a few minutes): looked up again.
                val stale = st != null && st.key == t.videoId && vm.pluginMode() && System.currentTimeMillis() - st.at > 8 * 60_000L
                if (stale) { PlayTiming.mark("prepared link is ${(System.currentTimeMillis() - st!!.at) / 60_000} min old — looking it up again"); Prepare.cancel(); Preloader.release(t.videoId); forgetStreams(t.videoId) }
                val mine = st?.takeIf { it.key == t.videoId && !stale }
                val item = mine?.item
                val url = item?.stream?.url
                val img = t.image ?: meta.background ?: meta.poster
                if (mine != null && item != null && url != null) {
                    // A checked link (paused player waiting, saved, or still saving): play it now — the rest streams.
                    PlayTiming.mark("opening the player · ${Ranker.labelOf(Ranker.groupKey(item))} · ${Prepare.qualityName(item.resolution())}" +
                        (if (Preloader.has(t.videoId)) " · ready paused player waiting" else " · no paused player") +
                        " · saved before Play: ${"%.1f".format(mine.saved / 1_048_576f)} MB")
                    Prepare.stopSaving()
                    onPlay(Screen.Player(t.title, url, mine.subs, key = t.videoId, image = img, resumeMs = resumeFor(t.videoId), type = meta.type, meta = meta,
                        source = item.stream.name ?: item.addonName, addon = item.addonName,
                        candidates = mine.list.filter { it.stream.url != url && (!quick || vm.isQuick(it)) }, quick = quick, instant = true))
                } else {
                    // Nothing checked yet: the player takes the links found so far and races the best ones itself.
                    PlayTiming.mark("player opens now — it races the best links itself" + (mine?.list?.size?.takeIf { it > 0 }?.let { " ($it links already found)" } ?: ""))
                    Prepare.cancel()
                    onPlay(Screen.Player(t.title, "", mine?.subs.orEmpty(), key = t.videoId, image = img, resumeMs = resumeFor(t.videoId), type = meta.type, meta = meta,
                        find = true, quick = quick, candidates = mine?.list.orEmpty()))
                }
            }
            quick && !external -> onPlay(Screen.Player(t.title, "", emptyList(), key = t.videoId, image = t.image ?: meta.background ?: meta.poster,
                resumeMs = resumeFor(t.videoId), type = meta.type, meta = meta, find = true, quick = true))
            quick && external -> scope.launch {
                val list = runCatching { vm.quickStreams(meta.type, t.videoId) }.getOrDefault(emptyList())
                val s = vm.pickQuick(list, texts["qsQuality"] ?: "auto")
                if (s != null) openExternal(ctx, s.stream.url!!, t.title) else pick = t
            }
            !external && autoMode != "manual" -> onPlay(Screen.Player(t.title, "", emptyList(), key = t.videoId, image = t.image ?: meta.background ?: meta.poster,
                resumeMs = resumeFor(t.videoId), type = meta.type, meta = meta, find = true))
            else -> pick = t
        }
    }

    LaunchedEffect(csWait) {
        val t = csWait ?: return@LaunchedEffect
        PlayTiming.mark("Play pressed — waiting for CloudStream (at most 20 s from the page opening)")
        withTimeoutOrNull(21_000) { Prepare.csPending.first { it != t.videoId } }
        csWait = null
        start(t)
    }
    LaunchedEffect(waitingFor) {
        val t = waitingFor ?: return@LaunchedEffect
        val t0 = android.os.SystemClock.elapsedRealtime()
        while (true) {
            val st = Prepare.state.value
            val waited = android.os.SystemClock.elapsedRealtime() - t0
            val item = st?.item
            val url = item?.stream?.url
            when {
                // Ready (enough saved), or still saving after 8 s but the link is known: play it (the rest streams).
                st != null && st.key == t.videoId && item != null && url != null && (st.ready || waited > 8_000) -> {
                    waitingFor = null
                    PlayTiming.mark("opening the player · ${Ranker.labelOf(Ranker.groupKey(item))} · ${Prepare.qualityName(item.resolution())}" +
                        (if (Preloader.has(t.videoId)) " · ready paused player waiting" else " · no paused player") +
                        (if (st.ready) "" else " · not fully saved yet (waited ${waited / 1000} s)") +
                        " · saved before Play: ${"%.1f".format(st.saved / 1_048_576f)} MB")
                    Prepare.stopSaving()
                    onPlay(Screen.Player(t.title, url, st.subs, key = t.videoId, image = t.image ?: meta.background ?: meta.poster,
                        resumeMs = waitingResume, type = meta.type, meta = meta, source = item.stream.name ?: item.addonName, addon = item.addonName,
                        candidates = st.list.filter { it.stream.url != url && (!quick || vm.isQuick(it)) }, quick = quick, instant = true))
                    return@LaunchedEffect
                }
                // Nothing could be prepared (or it takes too long): the normal search inside the player.
                // Nothing to play after 8 s (addons slow / every link refused): the player takes over at once.
                st == null || st.key != t.videoId || st.failed || (waited > 8_000 && item == null) || waited > 25_000 -> {
                    waitingFor = null
                    Prepare.cancel()
                    PlayTiming.mark("nothing prepared → the player searches by itself" + (st?.status?.let { " (was: $it)" } ?: ""))
                    onPlay(Screen.Player(t.title, "", emptyList(), key = t.videoId, image = t.image ?: meta.background ?: meta.poster,
                        resumeMs = waitingResume, type = meta.type, meta = meta, find = true, quick = quick))
                    return@LaunchedEffect
                }
            }
            delay(150)
        }
    }

    fun play(s: StreamItem, all: List<StreamItem>, resume: Long) {
        val tg = pick ?: return
        scope.launch {
            val extra = withTimeoutOrNull(1500) { subsJob?.await() }.orEmpty()
            val subs = s.stream.subtitles.orEmpty() + extra
            pick = null
            if (external) openExternal(ctx, s.stream.url!!, tg.title)
            else onPlay(Screen.Player(tg.title, s.stream.url!!, subs, key = tg.videoId, image = tg.image ?: meta.background ?: meta.poster,
                resumeMs = resume, type = meta.type, meta = meta, source = s.stream.name ?: s.addonName, addon = s.addonName,
                // If this link fails, the player tries the same source's other links first.
                candidates = all.filter { it !== s }.sortedBy { if (it.addonName == s.addonName) 0 else 1 }, manual = true))
        }
    }

    // "Play manually" from Continue Watching: open the sources page for that video.
    LaunchedEffect(sourcesFor, episodes) {
        val id = sourcesFor ?: return@LaunchedEffect
        if (openedSources) return@LaunchedEffect
        if (id.contains(":") && episodes.isEmpty()) return@LaunchedEffect // wait for the episode list
        openedSources = true
        pick = episodes.firstOrNull { it.id == id }?.let { target(it) } ?: SourceTarget(id, meta.name, null, null, null)
    }

    // "Play the movie" from the trailer player: press Play once the page (and, for series, the episode list) is ready.
    LaunchedEffect(pendingDetailPlay.value, episodes, metaLoaded) {
        val want = pendingDetailPlay.value ?: return@LaunchedEffect
        if (want.substringBefore(":") != imdb) return@LaunchedEffect
        if (meta.type == "series" && episodes.isEmpty() && !metaLoaded) return@LaunchedEffect
        pendingDetailPlay.value = null
        // A voice request for one episode ("season 1 episode 4"): that episode; otherwise Continue / the first.
        val ep = if (want.count { it == ':' } >= 2) episodes.firstOrNull { it.id == want } else null
        start(ep?.let { target(it) } ?: playTarget.target)
    }

    // ── Trailers & videos (TMDB): official uploads only when there are any, newest first ──
    val allVideos = remember(meta.id) { listOf(TmVideo("bbb", "Official Trailer (English)", "Trailer", "2026", true, "2026-02-02", "en"), TmVideo("aaa", "Official Trailer (Hindi)", "Trailer", "2026", true, "2026-01-01", "hi"), TmVideo("ccc", "Tamil Teaser", "Teaser", "2026", true, "2026-01-05", "ta")) }
    val anyOfficial = allVideos.any { it.official }
    val videos = remember(allVideos) {
        (if (anyOfficial) allVideos.filter { it.official } else allVideos).sortedByDescending { it.publishedAt ?: it.year ?: "" }
    }
    val hasTrailer = videos.isNotEmpty() || trailer != null
    // Trailers play in TrailerActivity (a plain Activity: the WebView video is never black there).
    // "Play the movie" there = press Play here (same path as the trailer route used: pendingDetailPlay).
    val launchTrailer = rememberTrailerLauncher { pendingDetailPlay.value = meta.id }
    // Trailers in your language first (Hindi before English…), then the original; a dubbed track inside a YouTube
    // video counts too (YtDirect picks it).
    val tLangs = remember { vm.userLangs().mapNotNull { YtDirect.langCode(it) } }
    LaunchedEffect(tLangs) { YtDirect.prefLangs = tLangs }
    fun yourOrder(v: TmVideo) = v.lang?.let { tLangs.indexOf(it) }?.takeIf { it >= 0 } ?: tLangs.size
    fun openTrailers(list: List<TmVideo>, start: Int) {
        showVideos = false
        TrailerActivity.nextLangs = list.map { it.lang.orEmpty() }
        launchTrailer(list.map { it.key }, list.map { it.name }, start, meta.name)
    }
    // 0.9.78 (from Xstream): trailers play inside the title card (nothing plays on its own; the Trailer button starts it).
    var cardTrailer by remember(meta.id) { mutableStateOf<TmVideo?>(null) }
    var cardMuted by remember { mutableStateOf(false) }
    var cardPlaying by remember(meta.id) { mutableStateOf(false) }
    var trailerTip by remember(meta.id) { mutableStateOf<String?>(null) }
    fun tipOnce(text: String) { trailerTip = null; trailerTip = text }
    val ownLang: String? = "hi"
    val surfTrailer = LocalSurfPage.current != null
    /** Surf UI: the film's original language first, the others are under the player. Other themes: your languages first. */
    fun langOrder(v: TmVideo): Int = if (surfTrailer && ownLang != null && v.lang?.lowercase() == ownLang) -1 else yourOrder(v)
    fun trailerChain(): List<TmVideo> = (videos.filter { it.type == "Trailer" }.sortedBy { langOrder(it) } + videos.filter { it.type == "Teaser" }.sortedBy { langOrder(it) }).ifEmpty { videos }
    fun playInCard(v: TmVideo) {
        showVideos = false
        cardTrailer = v; cardPlaying = false
        if (videos.size > 1) tipOnce("Hold for more trailers")
    }
    /** Trailer button tap: the newest official trailer in your language (then the other trailers and teasers). */
    fun playTrailer() {
        if (TrailerInCard) {
            val v = trailerChain().firstOrNull() ?: trailer?.let { TmVideo(it, "Trailer", "Trailer", null) }
            if (v == null) Snack.show("No trailer found for this title") else if (cardTrailer?.key == v.key) { cardTrailer = null; cardPlaying = false } else playInCard(v)
            return
        }
        val chain = videos.filter { it.type == "Trailer" }.sortedBy { langOrder(it) } + videos.filter { it.type == "Teaser" }.sortedBy { langOrder(it) }
        val list = chain.ifEmpty { videos }
        val fallback = trailer
        when {
            list.isNotEmpty() -> openTrailers(list, 0)
            fallback != null -> launchTrailer(listOf(fallback), listOf("Trailer"), 0, meta.name)
            else -> Snack.show("No trailer found for this title")
        }
    }
    /** Trailer button long-press: every trailer & video, or a short note when there's nothing to list. */
    fun holdTrailer() {
        if (videos.isNotEmpty()) showVideos = true
        else if (trailer != null) Snack.show("Only one trailer for this title. Tap to play it.")
        else Snack.show("No trailers found for this title")
    }
    fun share() {
        runCatching {
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "${meta.name}${if (imdb.startsWith("tt")) " https://www.imdb.com/title/$imdb/" else ""}"), "Share"))
        }
    }

    LaunchedEffect(playCinema) { playCinema?.let { t -> playCinema = null; start(t, cinemaOk = true) } }
    val saved = myList.any { it.id == meta.id }
    var expanded by remember { mutableStateOf(false) }
    var castOpen by remember { mutableStateOf(false) }
    val backdrop = art?.backdrop ?: meta.poster ?: backdropOf(meta)
    val artwork = meta.poster ?: backdrop

    // 0.9.77: Glass (phones) — the page itself is see-through, like Home, so the blurred backdrop shows (it was a second
    // dark layer on top of the app's own, and looked plain black). Every other theme: exactly as before.
    val surfPage = LocalSurfPage.current
    Box(Modifier.fillMaxSize().background(if (surfPage != null || Palette.glass && !BuildConfig.IS_TV) Color.Transparent else Bg)) {
        // 0.9.77: Surf UI has a page of its own (SurfFilm.kt); what is found, readied and started is the same.
        if (surfPage != null) {
            val dls by Downloads.list.collectAsStateWithLifecycle()
            val dl = dls.lastOrNull { it.key == playTarget.target.videoId }
            var dlPct by remember(dl?.dmId) { mutableIntStateOf(-1) }
            LaunchedEffect(dl?.dmId) { while (dl != null) { val st = Downloads.status(ctx, dl); dlPct = if (st.done) 100 else if (st.total > 0) (st.bytes * 100 / st.total).toInt() else 0; if (st.done || st.failed) break; delay(1500) } }
            val startWt = if (Feature.wt2) rememberWatchTogether(key = playTarget.target.videoId, title = meta.name, image = meta.poster, type = meta.type) else null
            val inRoom by Together.code.collectAsStateWithLifecycle()
            LaunchedEffect(showPrepInfo) { if (showPrepInfo) { delay(8000); showPrepInfo = false } }
            val lastInSeason = shown.filter { (it.season ?: 0) > 0 }.maxByOrNull { it.episode ?: 0 }?.id
            val ended = remember(meta.releaseInfo) { Regex("\\d{4}\\s*[–-]\\s*\\d{4}").containsMatchIn(meta.releaseInfo ?: "") }
            val pickMetas = remember(picks, more) { if (picks.isNotEmpty()) picks.map { val r = it.rec; Meta(id = "tmdb:${if (r.kind == "tv") "tv" else "movie"}:${r.tmdbId}", type = if (r.kind == "tv") "series" else "movie", name = r.title, poster = r.poster, genres = listOf("${it.match}% match")) } else more }
            val ct = cardTrailer
            val myVotes by vm.votes.collectAsStateWithLifecycle()
            // Chosen on Watch together: its room opens at once.
            LaunchedEffect(meta.id, episodes.size) { if (SurfRoomFor.id.value == meta.id && startWt != null && (meta.type != "series" || episodes.isNotEmpty())) { SurfRoomFor.id.value = null; startWt() } }
            SurfFilmPage(SurfFilmData(
                meta = meta, words = tm?.overview ?: meta.description,
                facts = listOfNotNull((tm?.release ?: meta.releaseInfo)?.take(4), meta.genres?.firstOrNull(), if (seasons.isNotEmpty()) seasons.count { it > 0 }.let { if (it == 1) "1 season" else "$it seasons" } else (tm?.runtime ?: meta.runtime)).joinToString(" · "),
                cert = tm?.certification?.takeIf { it.isNotBlank() }, rating = (ratings.firstOrNull { it.source == "IMDb" }?.value ?: meta.imdbRating)?.takeIf { it.isNotBlank() && it != "0" && it != "0.0" },
                playLabel = if (waitingFor != null) "Getting ready… ${((prep?.progress ?: 0f) * 100).toInt()}%" else playTarget.label, playPart = playTarget.frac,
                saved = saved, downloadLabel = if (dl == null) "Download" else if (dlPct >= 100) "Saved" else "${dlPct.coerceAtLeast(0)}%", downloadOn = dl != null, trailer = hasTrailer, inRoom = inRoom != null,
                seasons = seasons, season = season, episodes = shown,
                cast = if (isOn(texts["detailCast"] ?: "yes")) tm?.cast?.takeIf { it.isNotEmpty() } ?: meta.cast.orEmpty().take(21).map { TmCast(it, "", null) } else emptyList(),
                more = if (isOn(texts["detailMore"] ?: "yes")) pickMetas else emptyList(), moreWhy = if (picks.isEmpty()) "In the same genres" else if (aiPicked) "Chosen for you from what you watch" else "People who liked this also liked",
                onBack = onBack, onPlay = { if (waitingFor == null) start(playTarget.target) }, onHoldPlay = { actions = true }, onList = { WatchlistAsk.toggle(vm, meta) }, onTogether = startWt, onTrailer = { playTrailer() }, onTrailers = { holdTrailer() },
                onDownload = {
                    if (dl == null) { val tg = playTarget.target; Snack.show("Finding the best file to download…"); scope.launch { Snack.show(Downloads.start(vm, ctx, meta, tg), millis = 4500) } }
                    else if (dlPct >= 100) Snack.show("Downloaded: plays without internet. Remove it in Downloads.") else Snack.show("Downloading… ${dlPct.coerceAtLeast(0)}%")
                },
                onShare = { share() }, onSeason = { season = it }, onPerson = { c -> if (c.id.isNotEmpty()) onPerson(c) else Snack.show("Add a TMDB key in Integrations to see actor pages") },
                onMore = { m ->
                    val r = picks.firstOrNull { m.id.endsWith(":" + it.rec.tmdbId) }?.rec
                    if (r == null) onOpen(m) else { val at = PosterOrigin.rect
                        scope.launch { val id = vm.tmdbToImdb(r); if (id.isNullOrBlank()) Snack.show("This title isn't available to open yet") else { PosterOrigin.rect = at; PosterOrigin.at = System.currentTimeMillis(); onOpen(Meta(id = id, type = m.type, name = r.title, poster = r.poster)) } } }
                },
                playAt = { playRect.value = it },
                light = { val st = prep; val playerUp by TrailerHold.on.collectAsStateWithLifecycle(); if (instantOn && !playerUp && st != null && st.key == playTarget.target.videoId) PrepDot(st, Modifier) { showPrepInfo = !showPrepInfo } },
                note = prep?.takeIf { showPrepInfo && it.key == playTarget.target.videoId }?.let { Public.say(it.status) },
                ratings = { if (isOn(texts["detailRatings"] ?: "yes") && ratings.size > 1) RatingsRow(ratings, meta.imdbRating) },
                episode = { ep ->
                    val p = progress.firstOrNull { it.key == ep.id }; val watched = ep.id in done
                    if (Feature.askAhead && !watched) LaunchedEffect(ep.id) { kotlinx.coroutines.delay(1_000); if (airsIn(ep.released) == null) CwAhead.ask(ctx, meta.id, listOf(ep.id), null) }
                    SurfEpisode(ep, watched, if (p != null && p.durationMs > 0) (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) else 0f, ep.id == playTarget.target.videoId,
                        when { ep.season == 1 && ep.episode == 1 -> "PILOT"; ep.id == lastInSeason && ended && ep.season == seasons.maxOrNull() -> "SERIES FINALE"; ep.id == lastInSeason -> "SEASON FINALE"; else -> null },
                        onClick = { start(target(ep)) }, onHold = { start(target(ep), forceSources = true) })
                },
                card = { ep ->
                    val p = progress.firstOrNull { it.key == ep.id }; val watched = ep.id in done
                    if (Feature.askAhead && !watched) LaunchedEffect(ep.id) { kotlinx.coroutines.delay(1_000); if (airsIn(ep.released) == null) CwAhead.ask(ctx, meta.id, listOf(ep.id), null) }
                    SurfEpisodeCard(ep, watched, if (p != null && p.durationMs > 0) (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) else 0f, ep.id == playTarget.target.videoId,
                        when { ep.season == 1 && ep.episode == 1 -> "PILOT"; ep.id == lastInSeason && ended && ep.season == seasons.maxOrNull() -> "SERIES FINALE"; ep.id == lastInSeason -> "SEASON FINALE"; else -> null },
                        onClick = { start(target(ep)) }, onHold = { start(target(ep), forceSources = true) })
                },
                scores = if (isOn(texts["detailRatings"] ?: "yes")) ratings else emptyList(), clips = videos, onClip = { v -> if (TrailerInCard) playInCard(v) else openTrailers(videos, videos.indexOf(v).coerceAtLeast(0)) },
                loved = myVotes[meta.id.substringBefore(":")]?.v == 1, onLove = { val m0 = meta.copy(id = meta.id.substringBefore(":")); vm.vote(m0, if (myVotes[m0.id]?.v == 1) 0 else 1) }, nextId = playTarget.target.videoId,
                // 0.9.81: Xpress' own player (SurfTrailer.kt), the film's own language first.
                clip = ct?.let { now -> SurfClip(now, videos, meta.name, ownLang, { v -> cardTrailer = v }) { cardTrailer = null; cardPlaying = false } },
            ))
        } else Column(Modifier.fillMaxSize()) {
            // ── Top bar (stays put while the page scrolls) ──
            val glassPage = Palette.glass && !BuildConfig.IS_TV
            // 0.9.2: Glass — the top bar's own small shade, behind the bar only (it never reaches the poster card).
            Box(Modifier.fillMaxWidth().background(if (glassPage) Brush.verticalGradient(listOf(Color(0x40000000), Color.Transparent)) else androidx.compose.ui.graphics.SolidColor(Bg)).statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 14.dp)) {
                TopRound(Modifier.align(Alignment.CenterStart), onBack) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Back", Modifier.size(26.dp), tint = Color.White)
                }
                Box(Modifier.align(Alignment.Center)) { Wordmark(t("appName"), 22.sp) }
                Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TopRound(Modifier, { WatchlistAsk.toggle(vm, meta) }) {
                        Icon(if (saved) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (saved) "Remove from Watchlist" else "Add to Watchlist",
                            Modifier.size(20.dp), tint = if (saved) BrandRed else Color.White)
                    }
                    TopRound(Modifier, { share() }) { Icon(Icons.Default.Share, "Share", Modifier.size(19.dp), tint = Color.White) }
                }
            }

            // 0.9.78: Glass — the page softly fades out as it scrolls under the top bar (no hard "folding" edge).
            // 0.9.2: only once the page has scrolled (it dimmed the top of the poster while the page was at rest).
            val detailList = androidx.compose.foundation.lazy.rememberLazyListState()
            val scrolled by remember { derivedStateOf { detailList.firstVisibleItemIndex > 0 || detailList.firstVisibleItemScrollOffset > 0 } }
            LazyColumn(Modifier.fillMaxSize().then(if (glassPage && scrolled) Modifier.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = 36.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(size.width, 36.dp.toPx()), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                } else Modifier), state = detailList, contentPadding = PaddingValues(bottom = 40.dp)) {
                // ── Poster card: artwork, title, description, year · runtime · rating, scores ──
                item {
                    val shape = RoundedCornerShape(28.dp)
                    // Trailer mode: the trailer (your language first) starts in the picture after a moment; once it plays
                    // the picture grows and the title, text and ratings slide down, so the whole frame is the trailer.
                    val heroId = remember(videos, trailer) { videos.filter { it.type == "Trailer" }.sortedBy { langOrder(it) }.firstOrNull()?.key ?: trailer }
                    var tArm by remember(meta.id) { mutableStateOf(false) }
                    var tPlay by remember(meta.id) { mutableStateOf(false) }
                    // 0.8: the trailer plays once per title while the app is open; coming back shows the picture
                    // (with a small Replay button). Trailers start muted (tap the speaker for sound).
                    var tStop by remember(meta.id) { mutableStateOf(meta.id in HeroSound.played) }
                    var tMuted by remember { mutableStateOf(true) }
                    LaunchedEffect(heroId) { tArm = false; if (heroId != null) { delay(1_800); tArm = true } }
                    val grow by animateFloatAsState(if ((tPlay && !tStop) || (TrailerInCard && cardPlaying && cardTrailer != null)) 1f else 0f, tween(650, easing = FastOutSlowInEasing), label = "trailerMode")
                    val extra = 170f * grow
                    // 0.9.2: Glass — the card is a clean frosted panel (light frost over the blurred backdrop + a thin highlight
                    // edge); the poster shows at full brightness and melts into the panel at its bottom (no grey band, no
                    // hard line). Other looks: exactly as before.
                    Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(shape)
                        .then(if (glassPage) Modifier.background(Brush.verticalGradient(listOf(Color(0x1FFFFFFF), Color(0x12FFFFFF))))
                            .border(1.dp, Brush.verticalGradient(listOf(Color(0x47FFFFFF), Color(0x14FFFFFF))), shape)
                        else Modifier.background(TitleCardBg).border(1.dp, CardRim, shape))) {
                        AsyncImage(artwork, meta.name, Modifier.fillMaxWidth().height((300f + extra).dp)
                            .then(if (glassPage) Modifier.graphicsLayer { alpha = 1f - grow; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    // Fully bright down to 70 %, then fades into the frosted panel.
                                    drawRect(Brush.verticalGradient(0.7f to Color.Black, 1f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                                }
                            else Modifier.background(Surface1).graphicsLayer { alpha = 1f - grow }),
                            alignment = BiasAlignment(0f, -0.4f), contentScale = ContentScale.Crop)
                        if (!TrailersPaused.on && heroId != null && tArm && !tStop && !TrailerInCard && isOn(texts["cardTrailers"] ?: "yes")) {
                            TrailerVideo(heroId, tMuted, Modifier.fillMaxWidth().height((300f + extra).dp), fitWhole = false, backdrop = backdrop,
                                onPlaying = { tPlay = true; HeroSound.played += meta.id }, onEnded = { tStop = true; tPlay = false }, onError = { tStop = true; tPlay = false })
                        }
                        val ct = cardTrailer
                        if (TrailerInCard && ct != null) key(ct.key) {
                            TrailerVideo(ct.key, cardMuted, Modifier.fillMaxWidth().height((300f + extra).dp), fitWhole = false, backdrop = backdrop,
                                onPlaying = { cardPlaying = true }, onEnded = { cardTrailer = null; cardPlaying = false },
                                onError = { cardTrailer = null; cardPlaying = false; Snack.show("This trailer couldn't play") })
                        }
                        // Glass: a soft dark shade only where the title sits (it fades out again into the panel); other looks as before.
                        if (glassPage) Box(Modifier.padding(top = (190f + extra).dp).fillMaxWidth().height(130.dp)
                            .background(Brush.verticalGradient(0f to Color.Transparent, 0.55f to Color(0x59000000), 1f to Color.Transparent)))
                        else Box(Modifier.padding(top = (150f + extra).dp).fillMaxWidth().height(160.dp).background(Brush.verticalGradient(listOf(Color.Transparent, TitleCardBg))))
                        if (TrailerInCard && ct != null) {
                            // Sound, full screen and stop on the card; which trailer is playing.
                            Row(Modifier.align(Alignment.TopEnd).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0x88000000)).clickable { cardMuted = !cardMuted }, Alignment.Center) {
                                    Icon(if (cardMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, if (cardMuted) "Sound on" else "Sound off", Modifier.size(20.dp), tint = Color.White)
                                }
                                Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0x88000000)).clickable {
                                    val chain = trailerChain(); val i = chain.indexOfFirst { it.key == ct.key }
                                    cardTrailer = null; cardPlaying = false
                                    if (i >= 0) openTrailers(chain, i) else launchTrailer(listOf(ct.key), listOf(ct.name), 0, meta.name)
                                }, Alignment.Center) { Icon(Icons.Default.Fullscreen, "Full screen", Modifier.size(22.dp), tint = Color.White) }
                                Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0x88000000)).clickable { cardTrailer = null; cardPlaying = false }, Alignment.Center) {
                                    Icon(Icons.Default.Close, "Stop trailer", Modifier.size(20.dp), tint = Color.White)
                                }
                            }
                            if (cardPlaying) Text(ct.name + (ct.lang?.let { l -> " · " + java.util.Locale(l).getDisplayLanguage(java.util.Locale.ENGLISH) } ?: ""),
                                Modifier.padding(start = 14.dp, top = (252f + extra).dp).clip(RoundedCornerShape(10.dp)).background(Color(0x77000000)).padding(horizontal = 8.dp, vertical = 3.dp),
                                fontSize = 11.sp, color = Color(0xFFE6E9F2), maxLines = 1)
                        }
                        if (!TrailersPaused.on && !TrailerInCard && tStop && heroId != null && isOn(texts["cardTrailers"] ?: "yes")) Row(
                            Modifier.align(Alignment.TopEnd).padding(12.dp).clip(RoundedCornerShape(50)).background(Color(0x88000000))
                                .clickable { tStop = false; tPlay = false; tArm = true }.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.Replay, null, Modifier.size(16.dp), tint = Color.White)
                            Text("Trailer", Modifier.padding(start = 6.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (tPlay && !tStop) Row(Modifier.align(Alignment.TopEnd).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0x88000000)).clickable { tMuted = !tMuted; HeroSound.muted = tMuted }, Alignment.Center) {
                                Icon(if (tMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, if (tMuted) "Unmute" else "Mute", Modifier.size(20.dp), tint = Color.White)
                            }
                            Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0x88000000)).clickable { tStop = true; tPlay = false }, Alignment.Center) {
                                Icon(Icons.Default.Close, "Stop trailer", Modifier.size(20.dp), tint = Color.White)
                            }
                        }
                        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = (248f + extra * 1.2f).dp, bottom = 20.dp)) {
                            Text(meta.name, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
                            (tm?.overview ?: meta.description)?.takeIf { it.isNotBlank() }?.let { d ->
                                Text(d, Modifier.padding(top = 8.dp).quietClick { expanded = !expanded }, fontSize = 15.sp, lineHeight = 22.sp,
                                    color = Color(0xFFD7DAE2), maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
                            }
                            val year = tm?.release?.take(4) ?: meta.releaseInfo
                            val runtime = tm?.runtime ?: meta.runtime
                            val cert = tm?.certification
                            if (year != null || runtime != null || cert != null) {
                                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    year?.let { Text(it, fontSize = 19.sp, fontWeight = FontWeight.Bold) }
                                    runtime?.let { Text(it, fontSize = 19.sp, fontWeight = FontWeight.Bold) }
                                    cert?.let {
                                        Text(it, Modifier.border(1.5.dp, Color(0xFF4A4D57), RoundedCornerShape(8.dp)).padding(horizontal = 9.dp, vertical = 4.dp),
                                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFAAB0BD))
                                    }
                                }
                            }
                            if (isOn(texts["detailRatings"] ?: "yes")) RatingsRow(ratings, meta.imdbRating)
                            if (Liquid.on(texts)) Text("Powered by TMDB", Modifier.padding(top = 8.dp), fontSize = 11.sp, color = Color.White.copy(alpha = 0.45f))
                        }
                    }
                }
                // ── Play + Trailer / Library / More ──
                item {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                        val waitingHere = waitingFor != null
                        val pillLabel = if (waitingHere) "Preparing… ${((prep?.progress ?: 0f) * 100).toInt()}%" else playTarget.label
                        Box(Modifier.weight(1f).tourTarget("play").onGloballyPositioned { playRect.value = it.boundsInRoot() }) {
                            RedPill(pillLabel, Modifier.fillMaxWidth(), fontSize = if (pillLabel.length > 9) 19 else 22,
                                onClick = { if (!waitingHere) start(playTarget.target) }, onLongClick = { actions = true }) {
                                if (playTarget.frac > 0f) Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 28.dp, vertical = 7.dp).fillMaxWidth().height(3.dp)
                                    .clip(RoundedCornerShape(2.dp)).background(Color(0x4DFFFFFF))) {
                                    Box(Modifier.fillMaxHeight().fillMaxWidth(playTarget.frac).background(Color.White))
                                }
                            }
                            // Status light on the Play button's corner (long-press it for the details).
                            val st = prep
                            // Only on the title page: never while the player is open on top.
                            val playerUp by TrailerHold.on.collectAsStateWithLifecycle()
                            if (instantOn && !playerUp && st != null && st.key == playTarget.target.videoId)
                                PrepDot(st, Modifier.align(Alignment.TopEnd).offset(x = (-4).dp, y = (-10).dp).tourTarget("light")) { showPrepInfo = !showPrepInfo }
                        }
                        // Play · Watchlist · Download · Trailers (long-press Play: play manually, share, friends & plans)
                        LabeledRound("Watchlist", Modifier.quietClick { WatchlistAsk.toggle(vm, meta) }, rim = if (saved) Color(0x8CE50914) else Color(0xFF23252D)) {
                            Icon(if (saved) Icons.Default.Check else Icons.Default.Add, if (saved) "In Watchlist" else "Add to Watchlist", Modifier.size(24.dp), tint = Color.White)
                        }
                        if (!BuildConfig.IS_TV) {
                            val dls by Downloads.list.collectAsStateWithLifecycle()
                            val dl = dls.lastOrNull { it.key == playTarget.target.videoId }
                            var dlPct by remember(dl?.dmId) { mutableIntStateOf(-1) }
                            LaunchedEffect(dl?.dmId) {
                                while (dl != null) {
                                    val st = Downloads.status(ctx, dl)
                                    dlPct = if (st.done) 100 else if (st.total > 0) (st.bytes * 100 / st.total).toInt() else 0
                                    if (st.done || st.failed) break
                                    delay(1500)
                                }
                            }
                            val dlDone = dlPct >= 100
                            LabeledRound(if (dl == null) "Download" else if (dlDone) "Saved" else "${dlPct.coerceAtLeast(0)}%", Modifier.quietClick {
                                if (dl == null) {
                                    val tg = playTarget.target
                                    Snack.show("Finding the best file to download…")
                                    scope.launch { Snack.show(Downloads.start(vm, ctx, meta, tg), millis = 4500) }
                                } else if (dlDone) Snack.show("Downloaded: plays without internet. Remove it in Downloads.")
                                else Snack.show("Downloading… ${dlPct.coerceAtLeast(0)}%")
                            }, rim = if (dl != null) Color(0x8CE50914) else Color(0xFF23252D)) {
                                Icon(if (dlDone) Icons.Default.DownloadDone else Icons.Default.Download, "Download", Modifier.size(24.dp), tint = Color.White)
                            }
                        }
                        // 0.9.8 (wt2): Watch together straight from the title page (room for this title, share sheet at once).
                        if (Feature.wt2 && !BuildConfig.IS_TV) {
                            val startWt = rememberWatchTogether(key = playTarget.target.videoId, title = meta.name, image = meta.poster, type = meta.type)
                            val inRoom by Together.code.collectAsStateWithLifecycle()
                            LabeledRound("Together", Modifier.quietClick { startWt() }, rim = if (inRoom != null) Color(0x8CE50914) else Color(0xFF23252D)) {
                                Icon(Icons.Default.Groups, "Watch together", Modifier.size(24.dp), tint = Color.White)
                            }
                        }
                        if (TrailerInCard) Box {
                            // 0.9.78 (from Xstream): tap = trailer in the card · hold = every trailer; a small bubble explains it.
                            LaunchedEffect(hasTrailer) { if (hasTrailer) { delay(700); tipOnce(if (videos.size > 1) "Play trailer · hold for more" else "Play trailer") } }
                            val on = cardTrailer != null
                            LabeledRound("Trailer", Modifier.tourTarget("trailer").alpha(if (hasTrailer) 1f else 0.45f).tapHold(onTap = { trailerTip = null; playTrailer() }, onHold = { trailerTip = null; holdTrailer() }),
                                rim = if (on) BrandRed else Color(0x8CE50914)) { ClapperGlyph(22.dp) }
                            TrailerTip(trailerTip, Modifier.align(Alignment.TopCenter)) { trailerTip = null }
                        } else
                        LabeledRound("Trailers", Modifier.tourTarget("trailer").alpha(if (hasTrailer) 1f else 0.45f).tapHold(onTap = { if (videos.size > 1) showVideos = true else playTrailer() }, onHold = { holdTrailer() }), rim = Color(0x8CE50914)) { ClapperGlyph(22.dp) }
                    }
                }
                // The status light's details (long-press the light), for screenshots.
                item {
                    val st = prep
                    LaunchedEffect(showPrepInfo) { if (showPrepInfo) { delay(8000); showPrepInfo = false } }
                    if (showPrepInfo && st != null && st.key == playTarget.target.videoId) Text(
                        Public.say(st.status), Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF1E2027))
                            .border(1.dp, Color(0xFF3A3D48), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                        fontSize = 12.sp, lineHeight = 16.sp, color = Color(0xFFE6E8EE),
                    )
                }
                // ── Cast (actors only) ──
                if (isOn(texts["detailCast"] ?: "yes")) {
                    val cast = tm?.cast?.takeIf { it.isNotEmpty() } ?: meta.cast.orEmpty().take(20).map { TmCast(it, "", null) }
                    if (cast.isNotEmpty()) {
                        val collapsed = 10
                        item {
                            SectionHeader("Cast", if (cast.size > collapsed) (if (castOpen) "Show Less" else "Show More") else null) { castOpen = !castOpen }
                        }
                        val tapCast: (TmCast) -> Unit = { c ->
                            if (c.id.isNotEmpty()) onPerson(c) else Snack.show("Add a TMDB key in Integrations to see actor pages")
                        }
                        if (!castOpen) item {
                            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                items(cast.take(collapsed)) { c -> CastItem(c) { tapCast(c) } }
                            }
                        } else item {
                            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                                val cols = ((maxWidth + 16.dp) / (84.dp + 16.dp)).toInt().coerceAtLeast(3)
                                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                                    cast.chunked(cols).forEach { row ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                            row.forEach { c -> CastItem(c) { tapCast(c) } }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                // ── Episodes (series) ──
                if (seasons.isNotEmpty()) {
                    item { SectionHeader("Episodes") }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(seasons) { sn ->
                                val on = sn == season
                                Text(if (sn == 0) "Specials" else "Season $sn",
                                    Modifier.clip(RoundedCornerShape(20.dp)).background(if (on) Color.White else RoundBg).quietClick { season = sn }
                                        .padding(horizontal = 16.dp, vertical = 9.dp),
                                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (on) Color.Black else Color(0xFFC9CED9))
                            }
                        }
                    }
                    // 0.9.70 (from Xstream): Pilot / Season Finale / Series Finale tags in red.
                    val lastInSeason = shown.filter { (it.season ?: 0) > 0 }.maxByOrNull { it.episode ?: 0 }?.id
                    val ended = Regex("\\d{4}\\s*[–-]\\s*\\d{4}").containsMatchIn(meta.releaseInfo ?: "")
                    val lastSeason = seasons.maxOrNull()
                    items(shown, key = { it.id }) { ep ->
                        val p = progress.firstOrNull { it.key == ep.id }
                        val watched = ep.id in done
                        val frac = if (p != null && p.durationMs > 0) (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) else 0f
                        val tag = when {
                            ep.season == 1 && ep.episode == 1 -> "PILOT"
                            ep.id == lastInSeason && ended && ep.season == lastSeason -> "SERIES FINALE"
                            ep.id == lastInSeason -> "SEASON FINALE"
                            else -> null
                        }
                        // 0.9.10 (askAhead): a row held in view for 1 s is asked ahead (leaving the screen cancels this).
                        if (Feature.askAhead && !BuildConfig.IS_TV && !watched) LaunchedEffect(ep.id) {
                            kotlinx.coroutines.delay(1_000)
                            if (airsIn(ep.released) == null) CwAhead.ask(ctx, meta.id, listOf(ep.id), null)
                        }
                        EpisodeRow(ep, watched, frac, isNext = ep.id == playTarget.target.videoId, tag = tag,
                            onClick = { start(target(ep)) }, onLongClick = { start(target(ep), forceSources = true) })
                    }
                }
                // ── If you liked … ──
                if (isOn(texts["detailMore"] ?: "yes") && (picks.isNotEmpty() || more.isNotEmpty())) {
                    item {
                        Column {
                            Text("If you liked ${meta.name}", Modifier.padding(start = 16.dp, end = 16.dp, top = 28.dp), fontSize = 22.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val sub = when {
                                picks.isNotEmpty() && aiPicked -> "Picked for you by AI from what you're watching"
                                picks.isNotEmpty() -> "Similar titles from TMDB"
                                else -> "More in the same genres"
                            }
                            Text(sub,
                                Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp), fontSize = 13.sp, color = TitleMuted)
                        }
                    }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (picks.isNotEmpty()) items(picks, key = { it.rec.kind + it.rec.tmdbId }) { pk ->
                                val r = pk.rec
                                LikedCard(r.poster, r.title, pk.match, pk.why) {
                                    scope.launch {
                                        val id = vm.tmdbToImdb(r)
                                        if (id.isNullOrBlank()) Snack.show("This title isn't available to open yet")
                                        else onOpen(Meta(id = id, type = if (r.kind == "tv") "series" else "movie", name = r.title, poster = r.poster))
                                    }
                                }
                            } else items(more, key = { it.id }) { m ->
                                val g = m.genres.orEmpty().firstOrNull { it in meta.genres.orEmpty() }
                                LikedCard(m.poster, m.name, null, g?.let { "Same genre: $it" } ?: (m.releaseInfo?.take(4) ?: "")) { onOpen(m) }
                            }
                        }
                    }
                }
                if (tm != null) item {
                    Text("Powered by TMDB", Modifier.fillMaxWidth().padding(16.dp), fontSize = 13.sp, color = TitleMuted, textAlign = TextAlign.End)
                }
            }
        }

        if (actions) {
          val actionList = if (!BuildConfig.IS_TV) buildList {
                // Phone: only what isn't already beside the Play button.
                add(TitleAction("Play manually", Icons.Default.PlayArrow) { start(playTarget.target, forceSources = true) })
                add(TitleAction("Share", Icons.Default.Share) { share() })
                add(TitleAction("Share with friends & plan a watch", Icons.Default.Groups) { shareFriends = true })
            } else buildList {
                add(TitleAction("Play manually", Icons.Default.PlayArrow) { start(playTarget.target, forceSources = true) })
                if (playTarget.resumeMs > 0) add(TitleAction("Start from beginning", Icons.Default.Replay) { start(playTarget.target, fromStart = true) })
                add(TitleAction(if (saved) "Remove from Watchlist" else "Add to Watchlist", if (saved) Icons.Default.Check else Icons.Default.Add) { WatchlistAsk.toggle(vm, meta) })
                if (hasTrailer) add(TitleAction("Watch trailer", Icons.Default.Movie) { playTrailer() })
                if (videos.size > 1) add(TitleAction("All trailers & videos", Icons.Default.VideoLibrary) { showVideos = true })
                if (!BuildConfig.IS_TV) {
                    val dl = Downloads.list.value.lastOrNull { it.key == playTarget.target.videoId }
                    if (dl == null) add(TitleAction("Download" + (playTarget.target.epLabel?.let { " $it" } ?: ""), Icons.Default.Download) {
                        val tg = playTarget.target
                        Snack.show("Finding the best file to download…")
                        scope.launch { Snack.show(Downloads.start(vm, ctx, meta, tg), millis = 4500) }
                    }) else add(TitleAction("Remove download", Icons.Default.Delete) { Downloads.remove(ctx, dl); Snack.show("Download removed") })
                }
                add(TitleAction("Share", Icons.Default.Share) { share() })
                if (!BuildConfig.IS_TV) {
                    add(TitleAction("Share with friends", Icons.Default.Groups) { shareFriends = true })
                    add(TitleAction("Plan a watch", Icons.Default.Event) { planWatch = true })
                }
            }
          // StreamX phone: the Play button lifts out like a poster — trailer playing in the card, ratings, then every action.
          if (!BuildConfig.IS_TV) androidx.compose.ui.window.Dialog({ actions = false }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
              TitleLiftMenu(vm, meta, playRect.value, onDetails = {}, onManual = {}, onWatchlist = {}, onClose = { actions = false },
                  actions = actionList, subtitle = playTarget.target.epLabel)
          } else TitleActionsSheet(
            meta.name, playTarget.target.epLabel ?: if (meta.type == "series") "Series" else "Movie",
            playTarget.target.image ?: backdrop, playTarget.frac, progress.firstOrNull { it.key == playTarget.target.videoId }?.let { timeLeft(it) },
            actionList,
            onDismiss = { actions = false },
          )
        }
        if (shareFriends) ShareWithFriends(meta, Social.friends.collectAsState().value) { shareFriends = false }
        if (planWatch) PlanFlow(meta, null, Social.friends.collectAsState().value, null, onDone = { planWatch = false })

        if (showVideos) VideosSheet(meta.name, videos, anyOfficial, onDismiss = { showVideos = false }) { list, i -> openTrailers(list, i) }

        // Full-screen sources page slides up over the details.
        val tgt = pick
        AnimatedVisibility(
            tgt != null, Modifier.fillMaxSize(),
            enter = slideInVertically(spring(dampingRatio = 0.9f, stiffness = 380f)) { it / 3 } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(220)) { it / 3 } + fadeOut(tween(180)),
        ) {
            var last by remember { mutableStateOf(tgt) }
            if (tgt != null) last = tgt
            last?.let { tg ->
                BackHandler { pick = null }
                SourcesScreen(vm, meta, tg, resumeFor(tg.videoId), onBack = { pick = null }) { s, all, resume -> play(s, all, resume) }
            }
        }
    }
}

// ───────────── Pieces ─────────────

@Composable
private fun TopRound(modifier: Modifier, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.size(42.dp).clip(CircleShape).background(RoundBg).quietClick(onClick), Alignment.Center, content = content)

/** 52dp round button with a small label under it. [modifier] carries the click handling. */
@Composable
private fun LabeledRound(label: String, modifier: Modifier, rim: Color = Color(0xFF23252D), content: @Composable BoxScope.() -> Unit) =
    Column(Modifier.padding(top = 4.dp).width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(modifier.size(52.dp).clip(CircleShape).background(RoundBg).border(1.dp, rim, CircleShape), Alignment.Center, content = content)
        Text(label, Modifier.padding(top = 6.dp), fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Color(0xFF9AA3B5), maxLines = 1)
    }

@Composable
private fun SectionHeader(text: String, action: String? = null, onAction: () -> Unit = {}) =
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null) Text(action, Modifier.quietClick(onAction), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = LinkRed)
    }

/** Clapperboard with a red play triangle (the Trailer button). */
@Composable
private fun ClapperGlyph(dp: Dp) = Canvas(Modifier.size(dp)) {
    val u = size.width / 24f
    val sw = 1.9f * u
    drawRoundRect(Color.White, topLeft = Offset(3 * u, 6 * u), size = Size(18 * u, 13 * u), cornerRadius = CornerRadius(2.5f * u),
        style = Stroke(width = sw, join = StrokeJoin.Round))
    drawLine(Color.White, Offset(3 * u, 10 * u), Offset(21 * u, 10 * u), strokeWidth = sw)
    listOf(7f, 12f, 17f).forEach { x -> drawLine(Color.White, Offset(x * u, 6 * u), Offset((x + 2) * u, 10 * u), strokeWidth = sw, cap = StrokeCap.Round) }
    val tri = Path().apply { moveTo(10.5f * u, 12.6f * u); lineTo(10.5f * u, 16.8f * u); lineTo(14.1f * u, 14.7f * u); close() }
    drawPath(tri, Color(0xFFE50914))
}

@Composable
private fun CastItem(c: TmCast, onClick: () -> Unit) =
    Column(Modifier.width(84.dp).quietClick(onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(84.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF2A2F3D), Color(0xFF1B1E28)))).border(2.dp, Color(0xFF1F2027), CircleShape),
            Alignment.Center,
        ) {
            Text(c.name.split(" ").mapNotNull { it.firstOrNull()?.uppercase() }.take(2).joinToString(""), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TitleMuted)
            if (c.photo != null) AsyncImage(c.photo, c.name, Modifier.fillMaxSize().padding(2.dp).clip(CircleShape), contentScale = ContentScale.Crop)
        }
        Text(c.name, Modifier.padding(top = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        if (c.role.isNotBlank()) Text(c.role, Modifier.padding(top = 2.dp), fontSize = 11.5.sp, color = TitleMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }

@Composable
private fun LikedCard(poster: String?, title: String, match: Int?, why: String, onClick: () -> Unit) =
    Column(Modifier.width(118.dp).quietClick(onClick)) {
        Box(Modifier.fillMaxWidth().height(176.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Color(0xFF1F2433), Color(0xFF0B0D14))))) {
            Text(title, Modifier.align(Alignment.BottomStart).padding(10.dp), fontSize = 15.sp, lineHeight = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 4)
            if (poster != null) AsyncImage(poster, title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (match != null) Text("$match% match",
                Modifier.padding(8.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x99000000)).border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(10.dp))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        if (why.isNotBlank()) Text(why, Modifier.padding(top = 7.dp), fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = Color(0xFF9AA3B5), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

// ───────────── Ratings row ─────────────

@Composable
private fun RatingsRow(ratings: List<Rating>, imdbRating: String?) {
    fun v(src: String) = ratings.firstOrNull { it.source == src }?.value?.trim()?.takeIf { it.isNotEmpty() }
    val items = listOfNotNull(
        (v("IMDb") ?: imdbRating?.trim()?.takeIf { it.isNotEmpty() && it != "0" && it != "0.0" })?.let { "IMDb" to it },
        v("TMDB")?.let { "TMDB" to it },
        v("Trakt")?.let { "Trakt" to it },
        v("Letterboxd")?.let { "Letterboxd" to it },
        v("Metacritic")?.let { "Metacritic" to it },
    )
    if (items.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp),
        horizontalArrangement = if (items.size >= 4) Arrangement.SpaceBetween else Arrangement.spacedBy(22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { (src, value) ->
            val color = when (src) {
                "IMDb" -> Color(0xFFF5C518); "TMDB" -> Color(0xFF01B4E4); "Trakt" -> LinkRed
                "Letterboxd" -> Color(0xFF2BD67B); else -> Color(0xFFFFC145)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                RatingBadge(src)
                Text(value, Modifier.padding(start = 6.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
            }
        }
    }
}

@Composable
private fun RatingBadge(src: String) {
    when (src) {
        "IMDb" -> Text("IMDb", Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0xFFF5C518)).padding(horizontal = 5.dp, vertical = 2.dp),
            fontSize = 13.sp, lineHeight = 15.sp, fontWeight = FontWeight.Black, color = Color.Black, letterSpacing = (-0.3).sp)
        "TMDB" -> Column(Modifier.width(28.dp)) {
            val c = Color(0xFF90CEA1)
            Text("THE", fontSize = 7.5.sp, lineHeight = 7.5.sp, fontWeight = FontWeight.Black, color = c)
            Text("MOVIE", fontSize = 7.5.sp, lineHeight = 7.5.sp, fontWeight = FontWeight.Black, color = c, maxLines = 1)
            Box(Modifier.padding(vertical = 1.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                .background(Brush.horizontalGradient(listOf(c, Color(0xFF01B4E4)))))
            Text("DB", fontSize = 7.5.sp, lineHeight = 7.5.sp, fontWeight = FontWeight.Black, color = c)
        }
        "Trakt" -> Box(Modifier.size(22.dp).clip(CircleShape).background(Color(0xFFED1C24)), Alignment.Center) {
            Canvas(Modifier.size(13.dp)) {
                val u = size.width / 24f
                val sw = 3f * u
                drawLine(Color.White, Offset(7 * u, 7 * u), Offset(17 * u, 17 * u), strokeWidth = sw)
                drawLine(Color.White, Offset(17 * u, 7 * u), Offset(11 * u, 13 * u), strokeWidth = sw)
            }
        }
        "Letterboxd" -> Box(Modifier.size(22.dp).clip(CircleShape).background(Color.White), Alignment.Center) {
            Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                listOf(Color(0xFFFF8000), Color(0xFF00E054), Color(0xFF40BCF4)).forEach { Box(Modifier.size(5.dp).clip(CircleShape).background(it)) }
            }
        }
        else -> Box(Modifier.size(22.dp).clip(CircleShape).background(Color.Black).border(2.dp, Color(0xFFFFC145), CircleShape), Alignment.Center) {
            Text("m", fontSize = 12.sp, lineHeight = 12.sp, fontWeight = FontWeight.Black, color = Color.White)
        }
    }
}

// ───────────── Trailers & videos sheet ─────────────

/** "3 days ago" for an ISO date ("2024-05-01T16:00:05.000Z"). */
private fun relativeDate(iso: String?): String? {
    val d = iso?.take(10)?.takeIf { it.length == 10 } ?: return null
    val at = runCatching {
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(d)?.time
    }.getOrNull() ?: return null
    val days = ((System.currentTimeMillis() - at) / 86_400_000L).coerceAtLeast(0L)
    fun ago(n: Long, unit: String) = if (n == 1L) "1 $unit ago" else "$n ${unit}s ago"
    return when {
        days == 0L -> "Today"
        days == 1L -> "Yesterday"
        days < 7 -> ago(days, "day")
        days < 30 -> ago(days / 7, "week")
        days < 365 -> ago(days / 30, "month")
        else -> ago(days / 365, "year")
    }
}

@Composable
private fun VideosSheet(title: String, videos: List<TmVideo>, official: Boolean, onDismiss: () -> Unit, onPlay: (List<TmVideo>, Int) -> Unit) =
    PremiumSheet(onDismiss) { _ ->
        var filter by remember { mutableStateOf("All") }
        val groups = listOf("All" to null, "Trailers" to "Trailer", "Teasers" to "Teaser", "Clips" to "Clip")
        val shown = remember(filter, videos) {
            val ty = groups.firstOrNull { it.first == filter }?.second
            if (ty == null) videos else videos.filter { it.type == ty }
        }
        val newest = videos.firstOrNull()
        Text("Trailers & videos", fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text("$title · ${if (official) "official channels only · " else ""}newest first", Modifier.padding(top = 2.dp),
            fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = TitleMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        LazyRow(Modifier.padding(top = 14.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(groups.filter { (_, ty) -> ty == null || videos.any { it.type == ty } }) { (label, _) ->
                val on = filter == label
                Text(if (label == "All") "All ${videos.size}" else label,
                    Modifier.clip(RoundedCornerShape(18.dp)).background(if (on) Color.White else Color(0xFF1A1B22)).quietClick { filter = label }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) Color.Black else Color(0xFFC9CED9))
            }
        }
        LazyColumn(Modifier.weight(1f, fill = false)) {
            itemsIndexed(shown, key = { _, v -> v.key }) { i, v ->
                Column {
                    Row(Modifier.fillMaxWidth().quietClick { onPlay(shown, i) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(150.dp, 84.dp).clip(RoundedCornerShape(12.dp)).background(Surface1)) {
                            AsyncImage("https://i.ytimg.com/vi/${v.key}/hqdefault.jpg", v.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (v == newest) Text("NEW", Modifier.padding(6.dp).clip(RoundedCornerShape(6.dp)).background(BrandRed).padding(horizontal = 6.dp, vertical = 2.dp),
                                fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                            Box(Modifier.align(Alignment.Center).size(32.dp).clip(CircleShape).background(Color(0x8C000000)).border(1.dp, Color(0x4DFFFFFF), CircleShape), Alignment.Center) {
                                Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp), tint = Color.White)
                            }
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(v.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (v.official) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Official channel", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = Color(0xFFC9CED9))
                                Box(Modifier.padding(start = 4.dp).size(14.dp).clip(CircleShape).background(Color(0xFF9AA3B5)), Alignment.Center) {
                                    Icon(Icons.Default.Check, "Verified", Modifier.size(10.dp), tint = Color.Black)
                                }
                            }
                            Text(listOfNotNull(v.type, relativeDate(v.publishedAt) ?: v.year).joinToString(" · "), Modifier.padding(top = 3.dp),
                                fontSize = 12.sp, fontWeight = FontWeight.Medium, color = TitleMuted, maxLines = 1)
                        }
                    }
                    HorizontalDivider(color = Color(0xFF17181E))
                }
            }
        }
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeRow(ep: Video, watched: Boolean, frac: Float, isNext: Boolean, tag: String? = null, onClick: () -> Unit, onLongClick: () -> Unit) {
    val alpha by animateFloatAsState(if (watched) 0.6f else 1f, label = "w")
    // Spoiler-free: an episode that hasn't aired yet shows a blurred picture and no description.
    val unaired = remember(ep.released) { ep.released?.take(10)?.let { it > java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) } == true }
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 16.dp, vertical = 8.dp)
            .graphicsLayer { this.alpha = alpha },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(150.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Surface1)) {
            // 0.9.2: unaired = a cheap soft copy (the episode list scrolls; a per-frame blur cost every frame).
            if (unaired) SoftImage(ep.thumbnail, Modifier.fillMaxSize())
            else AsyncImage(ep.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (watched) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape).background(Color(0xCC000000)), Alignment.Center) {
                Icon(Icons.Default.Check, "Watched", Modifier.size(14.dp))
            } else Icon(Icons.Default.PlayCircle, null, Modifier.align(Alignment.Center).size(30.dp), tint = Color(0xD9FFFFFF))
            if (frac > 0f && !watched) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x55FFFFFF))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(Accent))
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("E${ep.episode}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF9AA3B5))
                if (tag != null && !(isNext && frac > 0f)) Text(tag, Modifier.padding(start = 8.dp).clip(RoundedCornerShape(5.dp)).background(Color(0x33E50914))
                    .border(1.dp, Color(0x99E50914), RoundedCornerShape(5.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFF5A62), letterSpacing = 0.5.sp)
                if (isNext && !(tag == "PILOT" && frac == 0f)) Text(if (frac > 0f) "CONTINUE" else "UP NEXT", Modifier.padding(start = 8.dp).clip(RoundedCornerShape(5.dp)).background(Accent.copy(alpha = 0.2f))
                    .padding(horizontal = 5.dp, vertical = 1.dp), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Accent, letterSpacing = 0.5.sp)
            }
            Text(ep.title ?: ep.name ?: "Episode ${ep.episode}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            (ep.overview ?: ep.description)?.takeIf { it.isNotBlank() && !unaired }?.let {
                Text(it, fontSize = 12.sp, color = Color(0xFF9AA3B5), maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
            }
            airsIn(ep.released)?.let { Text(it, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Accent) }
        }
    }
}

/**
 * Status light on the Play button: grey blinking = finding / saving · green = saved, plays instantly ·
 * amber = couldn't pre-save (plays the normal way) · red = no stream at all. Long-press = details.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PrepDot(st: Prepared, modifier: Modifier, onLong: () -> Unit) {
    val color = when {
        // Green = a paused player has the video open (instant). Saved but not opened yet: still the grey blink.
        st.ready && (st.playerReady || BuildConfig.IS_TV) -> Color(0xFF3DDC6B)
        st.failed && st.list.isEmpty() -> Color(0xFFFF3B3B)
        st.failed -> Color(0xFFFFB020)
        else -> Color(0xFFB9BEC9)
    }
    val busy = !(st.ready && (st.playerReady || BuildConfig.IS_TV)) && !st.failed
    val blink = androidx.compose.animation.core.rememberInfiniteTransition(label = "prepDot")
    val a by blink.animateFloat(
        initialValue = 0.25f, targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(600), androidx.compose.animation.core.RepeatMode.Reverse),
        label = "blink",
    )
    // 28 dp touch area, 11 dp light.
    Box(modifier.size(28.dp).combinedClickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null,
        onClick = {}, onLongClick = onLong), Alignment.Center) {
        Box(Modifier.size(11.dp).graphicsLayer { alpha = if (busy) a else 1f }.clip(CircleShape).background(Color(0x8C000000)).padding(1.5.dp).clip(CircleShape).background(color))
    }
}

/**
 * "Airs in 3 days" / "Airs in 5 h" / "Airs in 40 min" for an episode that isn't out yet (null once it is out).
 * The release time is used when the catalogue gives one, else the start of that day.
 */
fun airsIn(released: String?): String? {
    val r = released?.trim()?.takeIf { it.length >= 10 } ?: return null
    val at = (if (r.length >= 19) runCatching { java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(r.take(19))?.time }.getOrNull() else null)
        ?: runCatching { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(r.take(10))?.time }.getOrNull()
        ?: return null
    val left = at - System.currentTimeMillis()
    if (left <= 0) return null
    val mins = left / 60_000
    return when {
        mins < 60 -> "Airs in ${mins.coerceAtLeast(1)} min"
        mins < 24 * 60 -> "Airs in ${mins / 60} h"
        else -> { val d = ((mins + 24 * 60 - 1) / (24 * 60)); if (d == 1L) "Airs tomorrow" else "Airs in $d days" }
    }
}

/** 0.9.70 (from Xstream): a cinema recording, by its name (CAM, HDCAM, TS, HDTS, TC, HDTC, PreDVD). */
private val cinemaRx = Regex("(?i)(^|[^a-z0-9])(cam|camrip|hdcam|hd-cam|ts|hdts|hd-ts|telesync|tc|hdtc|telecine|pre-?dvd|predvdrip)([^a-z0-9]|$)")
internal fun isCinemaCopy(s: StreamItem): Boolean = listOfNotNull(s.stream.name, s.stream.title, s.stream.description, s.stream.behaviorHints?.filename)
    .any { cinemaRx.containsMatchIn(it) }

/**
 * 0.9.78 (from Xstream): a small bubble that pops out of the Trailer button for ~3 s, then shrinks back into it (with one soft
 * red pulse ring round the button).
 */
@Composable
private fun TrailerTip(text: String?, modifier: Modifier, onGone: () -> Unit) {
    val pop = remember { androidx.compose.animation.core.Animatable(0f) }
    val ring = remember { androidx.compose.animation.core.Animatable(0f) }
    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(text) {
        if (text == null) { pop.animateTo(0f, tween(200)); shown = null; return@LaunchedEffect }
        shown = text
        pop.snapTo(0f)
        pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 420f))
        delay(3_000)
        pop.animateTo(0f, tween(260, easing = FastOutSlowInEasing))
        ring.snapTo(0f); ring.animateTo(1f, tween(700))
        shown = null
        onGone()
    }
    Box(modifier.offset(y = 4.dp).size(52.dp).graphicsLayer {
        val v = ring.value
        alpha = if (v in 0.001f..0.999f) 1f - v else 0f
        scaleX = 1f + v * 0.35f; scaleY = scaleX
    }.border(2.dp, BrandRed, CircleShape))
    val t = shown ?: return
    Box(
        // Takes no room in the row (the Play button and the others never shrink): it floats above the Trailer button.
        modifier.layout { m, _ ->
            val pl = m.measure(androidx.compose.ui.unit.Constraints())
            // Grows out to the left of the Trailer button (it sits at the right edge, so a centred bubble was cut off).
            layout(0, 0) { pl.place(-pl.width + 30.dp.roundToPx(), -pl.height - 6.dp.roundToPx()) }
        }.graphicsLayer {
            val v = pop.value
            alpha = v.coerceIn(0f, 1f); scaleX = 0.3f + 0.7f * v; scaleY = scaleX
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.9f, 1f)
        },
    ) {
        Text(buildAnnotatedString {
            val i = t.indexOf("trailer")
            if (i >= 0) { append(t.substring(0, i)); withStyle(SpanStyle(color = Color(0xFFFF4D55))) { append(t.substring(i)) } } else append(t)
        }, Modifier.shadow(10.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(Color(0xF01E2232))
            .border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 9.dp),
            fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, softWrap = false)
    }
}

/** Trailers play inside the title card when you tap Trailer (phones; Xstream and Xstream Live). */
private val TrailerInCard: Boolean get() = !BuildConfig.IS_TV

