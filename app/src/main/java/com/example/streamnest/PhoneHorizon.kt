package com.example.streamnest

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.viewModelScope
import java.util.Calendar

/**
 * Profile page "Horizon" (0.9.74, from Xstream 0.8.6): a night sky over the glowing curved ground of the StreamX bar. The last profile used
 * is already chosen, so its Continue watching floats above the horizon at once (tap a poster: it plays straight away).
 * No Continue watching (new, or cleared): "Picked for you" from the profile's taste (picked titles, genres, languages,
 * what it finished). Profiles sit on the ground, two per row, the main profile bottom-right where the right thumb rests.
 * The chosen profile opens by itself after 10 s; touching the page stops the timer; tapping another profile shows its
 * posters (tap it again to open it).
 */

internal data class HzItem(val key: String, val title: String, val sub: String, val poster: String?, val wide: String?, val progress: Float?,
                         val cw: Progress? = null, val meta: Meta? = null, val song: YtmItem? = null, val video: XpItem? = null)

private fun hzSongItem(y: YtmItem): HzItem {
    val big = MusicImages.hd(y.thumb, false, 544) ?: y.thumb
    return HzItem(y.id, y.title, y.subtitle, big, big, null, song = y)
}

internal fun hzGreeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; in 17..21 -> "Good evening"; else -> "Late night"
}

private fun hzCwItem(p: Progress): HzItem {
    val imdb = p.key.substringBefore(":")
    val show = p.title.substringBefore("  S").trim()
    val ep = Regex("S(\\d+)E(\\d+)").find(p.title.substringAfter("  ", ""))?.let { "S${it.groupValues[1]} E${it.groupValues[2]} · " } ?: ""
    val left = if (p.durationMs > 0) ((p.durationMs - p.positionMs) / 60_000).coerceAtLeast(1) else null
    return HzItem(p.key, show, ep + (left?.let { "$it min left" } ?: "Continue"),
        if (imdb.startsWith("tt")) "https://images.metahub.space/poster/medium/$imdb/img" else p.image, p.image,
        if (p.durationMs > 0) (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) else null, cw = p)
}

private fun hzPickItem(m: Meta): HzItem = HzItem(m.id, m.name,
    listOfNotNull(m.releaseInfo?.take(4), m.genres?.firstOrNull(), if (m.type == "series") "Series" else "Movie").joinToString(" · "),
    hdPoster(m) ?: m.poster, m.background ?: m.poster, null, meta = m)

@Composable
fun HorizonWhoIsWatching(vm: AppViewModel, active: Boolean, onPicked: () -> Unit, onPlay: (Screen.Player) -> Unit, onOpen: (Meta) -> Unit,
                         music: Boolean = false, onSong: (List<YtmItem>, Int) -> Unit = { _, _ -> },
                         xpress: Boolean = false, onVideo: (XpItem) -> Unit = {}) {
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val texts by vm.texts.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val lastId = texts["lastProfile"] ?: ""
    var selId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(profiles, lastId) { if (selId == null || profiles.none { it.id == selId }) selId = (profiles.firstOrNull { it.id == lastId } ?: profiles.firstOrNull())?.id }
    val sel = profiles.firstOrNull { it.id == selId }
    var editMode by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Profile?>(null) }
    var adding by remember { mutableStateOf(false) }
    var stopped by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf<String?>(null) }
    var after by remember { mutableStateOf<(() -> Unit)?>(null) }
    val allowAuto = remember { !StartupState.autoPickDone && JoinIntent.code.value == null }
    LaunchedEffect(Unit) { StartupState.autoPickDone = true }
    val secs = (texts["autoProfileSecs"] ?: Defaults["autoProfileSecs"] ?: "5").toIntOrNull() ?: 5
    val countdown = remember { Animatable(0f) }
    val leave = remember { Animatable(0f) }
    val enter = remember { Animatable(0f) }
    var restart by remember { mutableIntStateOf(0) }

    fun go(p: Profile, then: (() -> Unit)? = null) {
        if (leaving != null) return
        stopped = true
        ProfileLock.ask(p) { after = then; leaving = p.id }
    }
    LaunchedEffect(leaving) {
        val id = leaving ?: return@LaunchedEffect
        leave.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        profiles.firstOrNull { it.id == id }?.let { vm.selectProfile(it) }
        onPicked()
        after?.invoke(); after = null
    }
    LaunchedEffect(active) { if (active) enter.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
    LaunchedEffect(active, selId, stopped, editMode, secs, restart) {
        countdown.snapTo(0f)
        if (!allowAuto || !active || stopped || editMode || secs <= 0 || sel == null || leaving != null) return@LaunchedEffect
        delay(900)
        countdown.animateTo(1f, tween(secs * 1000, easing = LinearEasing))
        sel.let { go(it) }
    }
    val left = (secs - (countdown.value * secs).toInt()).coerceAtLeast(1)

    // What floats above the horizon for the chosen profile.
    val locked = sel != null && ProfileLock.hasPin(sel.id)
    val fallback = remember { mutableStateMapOf<String, List<Meta>>() }
    // StreamX: a profile's Continue watching is read off the screen's thread.
    val cwOf = remember { mutableStateMapOf<String, List<Progress>>() }
    LaunchedEffect(selId, texts) { selId?.let { id -> cwOf[id] = runCatching { vm.progressOf(id).filter { it.durationMs <= 0 || it.positionMs < it.durationMs * 0.95 } }.getOrDefault(emptyList()) } }
    // 0.9.14: Xstream Music uses this same page: the profile's recent songs (Jump back in), else today's picks.
    val ctxM = androidx.compose.ui.platform.LocalContext.current
    val songsOf = remember { mutableStateMapOf<String, List<YtmItem>>() }
    var musicPicks by remember { mutableStateOf<List<YtmItem>>(emptyList()) }
    if (music) LaunchedEffect(selId) {
        val id = selId ?: return@LaunchedEffect
        songsOf[id] = MusicLibraryStore.peek(ctxM, id).history.map { it.item }.filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }.take(7)
        if (songsOf[id].isNullOrEmpty() && musicPicks.isEmpty()) musicPicks = runCatching { YtMusic.home().shelves.flatMap { it.items } }.getOrDefault(emptyList())
            .filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }.distinctBy { it.id }.take(7)
    }
    val songList: List<YtmItem> = if (music) songsOf[selId].orEmpty().ifEmpty { musicPicks } else emptyList()
    // Xpress: what this profile watched last there.
    val videosOf = remember { mutableStateMapOf<String, List<HzItem>>() }
    if (xpress) LaunchedEffect(selId) {
        val id = selId ?: return@LaunchedEffect
        videosOf[id] = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { XpressStore.peek(ctxM, id) }.filter { it.item.kind == XpKind.VIDEO }.sortedByDescending { it.dur > 0 && it.pos > 10_000 && it.pos < it.dur * 0.95 }.take(7)
            .map { s -> HzItem(s.item.id, s.item.title, s.item.channel, s.item.thumb, s.item.thumb, if (s.dur > 0) (s.pos.toFloat() / s.dur).coerceIn(0f, 1f) else null, video = s.item) }
    }
    val items: List<HzItem> = if (xpress) videosOf[selId].orEmpty() else if (music) remember(songList) { songList.map(::hzSongItem) } else remember(selId, texts, fallback[selId], cwOf[selId]) {
        val id = selId ?: return@remember emptyList()
        val cw = cwOf[id].orEmpty().take(7).map(::hzCwItem)
        cw.ifEmpty { (vm.pickedOf(id).ifEmpty { fallback[id].orEmpty() }).filter { it.type == "movie" || it.type == "series" }.take(7).map(::hzPickItem) }
    }
    val isCw = items.firstOrNull()?.cw != null
    val isRecent = music && !songsOf[selId].isNullOrEmpty()
    LaunchedEffect(selId) {
        if (music || xpress) return@LaunchedEffect
        val p = sel ?: return@LaunchedEffect
        if (runCatching { vm.progressOf(p.id) }.getOrDefault(emptyList()).isNotEmpty() || vm.pickedOf(p.id).isNotEmpty() || fallback.containsKey(p.id)) return@LaunchedEffect
        // Nothing yet: popular titles in the profile's genres (kids: animation and family).
        val g = if (p.kids) listOf("Animation", "Family") else vm.textOf(p.id, "tasteGenres")?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        fallback[p.id] = runCatching {
            if (g.isNotEmpty()) vm.genreTitles(g, listOf("movie", "series"))
            else Api.fetch<CatalogResponse>("$CINEMETA/catalog/movie/top.json").metas
        }.getOrDefault(emptyList())
    }
    var center by remember(selId) { mutableIntStateOf(0) }
    val cur = items.getOrNull(center) ?: items.firstOrNull()

    fun play(it: HzItem) {
        val p = sel ?: return
        val c = it.cw; val m = it.meta
        it.video?.let { v -> go(p) { onVideo(v) }; return }
        it.song?.let { s -> val i = songList.indexOfFirst { x -> x.id == s.id }.coerceAtLeast(0); go(p) { onSong(songList, i) }; return }
        go(p) {
            when {
                c != null -> onPlay(Screen.Player(c.title, c.url, c.subs, c.key, c.image, c.positionMs, source = c.source, addon = c.addon))
                m != null && m.type == "series" -> vm.viewModelScope.launch {
                    val full = vm.fullMeta(m) ?: m
                    val first = full.videos.orEmpty().filter { (it.season ?: 0) > 0 && it.episode != null }.sortedWith(compareBy({ it.season }, { it.episode })).firstOrNull()
                    if (first == null) onOpen(full)
                    else onPlay(Screen.Player("${full.name}  S${first.season}E${first.episode}", "", emptyList(), key = first.id,
                        image = first.thumbnail ?: full.background ?: full.poster, type = "series", meta = full, find = true))
                }
                m != null -> onPlay(Screen.Player(m.name, "", emptyList(), key = m.id, image = m.background ?: m.poster, type = "movie", meta = m, find = true))
            }
        }
    }
    fun info(it: HzItem) {
        val p = sel ?: return
        val m = it.meta ?: it.cw?.let { c -> Meta(id = c.key.substringBefore(":"), type = if (c.key.contains(":")) "series" else "movie", name = it.title, poster = it.poster) }
        if (m != null) go(p) { onOpen(m) }
    }

    // 0.9.78: Surf UI has its own page; what it knows and does is the same.
    if (XcSurf.look) {
        XcType { SurfWho(vm, if (music) FamApp.MUSIC else if (xpress) FamApp.XPRESS else FamApp.MAIN, profiles, selId, items, center.coerceIn(0, items.lastIndex.coerceAtLeast(0)), locked, isCw || (xpress && items.isNotEmpty()),
            { countdown.value }, left, countdown.value > 0f && !stopped, { enter.value }, { leave.value },
            onSelect = { p -> selId = p.id; stopped = false; restart++ }, onGo = { go(it) }, onCenter = { center = it; stopped = true }, onPlay = ::play, onInfo = if (music || xpress) null else ::info,
            onAdd = { stopped = true; adding = true }, onEdit = { stopped = true; editing = it }, onStop = { if (countdown.value > 0f) stopped = true }) }
        editing?.let { p -> ProfileEditor(vm, p) { editing = null } }
        if (adding) ProfileEditor(vm, null) { adding = false }
        return
    }
    BackHandler(editMode) { editMode = false }
    val accent = Palette.accent
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF0B0D18), Color(0xFF0F1014))))
            .graphicsLayer { alpha = 1f - leave.value }
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false); if (countdown.value > 0f) stopped = true } },
    ) {
        val h = maxHeight
        val groundH = (h * 0.36f).coerceIn(250.dp, 330.dp)
        // Stars and the red glow rising from behind the horizon.
        Canvas(Modifier.fillMaxSize()) {
            val r = java.util.Random(7)
            repeat(40) { drawCircle(Color.White.copy(alpha = 0.15f + r.nextFloat() * 0.35f), 0.6f + r.nextFloat() * 1.3f, Offset(r.nextFloat() * size.width, r.nextFloat() * size.height * 0.55f)) }
            val gy = size.height - groundH.toPx()
            drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.26f), Color.Transparent), center = Offset(size.width / 2, gy), radius = size.width * 0.75f),
                radius = size.width * 0.75f, center = Offset(size.width / 2, gy))
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = groundH - 12.dp).graphicsLayer { alpha = enter.value; translationY = (1f - enter.value) * 14.dp.toPx() }) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (xpress) Text(androidx.compose.ui.text.buildAnnotatedString { pushStyle(androidx.compose.ui.text.SpanStyle(color = BrandRed)); append("X"); pop(); append("press") }, fontFamily = BrandFont, fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = (-1).sp)
                else Wordmark(if (music) "${Brand.NAME} Music" else "${Brand.NAME}", 22.sp)
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text(hzGreeting(), fontSize = 11.sp, color = Muted)
                    Text((if (isCw || locked) "" else "Welcome, ") + (sel?.name ?: ""), fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            Text(when { locked -> "LOCKED PROFILE"; music && isRecent -> "JUMP BACK IN"; music && items.isNotEmpty() -> "LISTEN NOW"; isCw || (xpress && items.isNotEmpty()) -> "CONTINUE WATCHING"; items.isEmpty() -> ""; else -> "PICKED FOR YOU" },
                Modifier.padding(start = 20.dp, top = 16.dp), fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFF6A5C))
            AnimatedContent(selId to locked, Modifier.weight(1f).fillMaxWidth(), transitionSpec = { fadeIn(tween(320)) togetherWith fadeOut(tween(200)) }, label = "stage") { (_, lk) ->
                if (lk) Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Lock, null, Modifier.size(42.dp), tint = Color(0x99FFFFFF))
                        Text("Unlock to see what's playing", Modifier.padding(top = 10.dp), fontSize = 13.sp, color = Muted)
                    }
                } else if (items.isEmpty()) Box(Modifier.fillMaxSize())
                else HzStage(items, center, { center = it; stopped = true }, { play(it) }, square = music, land = xpress)
            }
            // Title, details and the buttons.
            if (!locked && cur != null) Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(cur.title, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Text(cur.sub, fontSize = 12.sp, color = Color(0xFFC3C7D6), maxLines = 1)
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.clip(RoundedCornerShape(22.dp)).background(Color.White).clickable { play(cur) }.padding(horizontal = 22.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp), tint = Color.Black)
                        Text(if (isCw) "Resume" else "Play", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    if (!music && !xpress) Row(Modifier.clip(RoundedCornerShape(22.dp)).background(Color(0x1FFFFFFF)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(22.dp))
                        .clickable { info(cur) }.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Info, null, Modifier.size(16.dp), tint = Color.White)
                        Text(" Info", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        // The ground with the profiles.
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(groundH)) {
            PhoneHorizonGround(Modifier.matchParentSize(), edgeTop = 0.08f)
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp, top = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(BrandRed))
                Text(if (editMode) "  Tap a profile to edit" else if (music) "  Who's listening?" else "  Who's watching?", fontSize = 13.sp, color = Color(0xFFC6C9D4))
                Spacer(Modifier.weight(1f))
                // 0.9.74 "no lift": the countdown sits in a small pill here (it used to push the profile up).
                val ringing = countdown.value > 0f && !stopped && !editMode
                if (ringing && sel != null) Text("Opening ${sel.name} in ${left}s", Modifier.clip(RoundedCornerShape(12.dp)).background(BrandRed.copy(alpha = 0.22f))
                    .border(1.dp, BrandRed.copy(alpha = 0.5f), RoundedCornerShape(12.dp)).clickable { stopped = true }.padding(horizontal = 10.dp, vertical = 4.dp),
                    fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
                Row(Modifier.clip(RoundedCornerShape(12.dp)).clickable { editMode = !editMode; stopped = true }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Edit, null, Modifier.size(14.dp), tint = Muted)
                    Text(if (editMode) " Done" else " Edit", fontSize = 12.sp, color = Muted)
                }
            }
            HzProfileGround(vm, profiles, selId, editMode, countdown.value.takeIf { it > 0f && !stopped }, left,
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 14.dp, top = 76.dp),
                onAdd = { stopped = true; adding = true },
            ) { p ->
                when {
                    editMode -> editing = p
                    p.id == selId -> go(p)
                    else -> { selId = p.id; stopped = false; restart++ }
                }
            }
        }
    }
    editing?.let { p -> ProfileEditor(vm, p) { editing = null } }
    if (adding) ProfileEditor(vm, null) { adding = false }
}

/** The fan of posters: the centre one big with its progress; the next two tilted at its sides; up to four more below. */
@Composable
private fun HzStage(items: List<HzItem>, center: Int, onCenter: (Int) -> Unit, onPlay: (HzItem) -> Unit, square: Boolean = false, land: Boolean = false) {
    val c = center.coerceIn(0, items.lastIndex)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // [land]: videos (Xpress), whole 16:9 pictures.
        val bigH = if (land) minOf(maxWidth * 0.76f * 9f / 16f, maxHeight - 64.dp).coerceAtLeast(110.dp) else (maxHeight - 64.dp).coerceIn(150.dp, if (square) 250.dp else 290.dp)
        val bigW = if (land) bigH * 16f / 9f else if (square) bigH else bigH * 0.68f
        val sideH = bigH * 0.66f; val sideW = if (land) sideH * 16f / 9f else if (square) sideH else sideH * 0.7f
        @Composable fun Card(i: Int, w: Dp, h: Dp, x: Dp, y: Dp, rot: Float, big: Boolean) {
            val it = items[i]
            val pop = remember(it.key) { Animatable(0.85f) }
            LaunchedEffect(it.key) { pop.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 300f)) }
            Box(Modifier.offset(x, y).size(w, h).graphicsLayer { rotationZ = rot; scaleX = pop.value; scaleY = pop.value }
                .clip(RoundedCornerShape(if (big) 16.dp else 12.dp)).background(Color(0xFF1A1C23))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(if (big) 16.dp else 12.dp))
                .clickable { if (big) onPlay(it) else onCenter(i) }) {
                AsyncImage(it.poster, it.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (big) Box(Modifier.align(Alignment.Center).size(46.dp).clip(CircleShape).background(Color(0x66000000)).border(1.5.dp, Color(0xCCFFFFFF), CircleShape), Alignment.Center) {
                    Icon(Icons.Default.PlayArrow, "Play", Modifier.size(26.dp), tint = Color.White)
                }
                it.progress?.let { p ->
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp).background(Color(0x55FFFFFF))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(p).background(BrandRed))
                    }
                }
            }
        }
        val cx = maxWidth / 2
        val top = if (land) ((maxHeight - 64.dp - bigH) / 2).coerceAtLeast(10.dp) else 10.dp
        val l = if (c > 0) c - 1 else if (items.size > 2) items.lastIndex else -1
        val r = if (c + 1 <= items.lastIndex) c + 1 else if (items.size > 2) 0 else -1
        if (l >= 0 && l != c) Card(l, sideW, sideH, cx - bigW / 2 - sideW * 0.62f, top + bigH * 0.16f, -9f, false)
        if (r >= 0 && r != c && r != l) Card(r, sideW, sideH, cx + bigW / 2 - sideW * 0.38f, top + bigH * 0.16f, 9f, false)
        Card(c, bigW, bigH, cx - bigW / 2, top, 0f, true)
        // The rest, small, under the fan.
        val rest = items.indices.filter { it != c && it != l && it != r }.take(4)
        if (rest.isNotEmpty()) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            rest.forEach { i ->
                val it = items[i]
                Box(Modifier.size(62.dp, 38.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF1A1C23)).border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(8.dp)).clickable { onCenter(i) }) {
                    AsyncImage(it.wide ?: it.poster, it.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
        }
    }
}

/** Profiles on the ground: two per row, the main profile bottom-right (right-thumb reach), Add bottom-left. */
@Composable
private fun HzProfileGround(vm: AppViewModel, profiles: List<Profile>, selId: String?, editMode: Boolean, ring: Float?, left: Int, modifier: Modifier,
                          onAdd: () -> Unit, onTap: (Profile) -> Unit) {
    val main = profiles.firstOrNull() ?: return
    val others = profiles.drop(1)
    val canAdd = profiles.size < 5
    // Cells before the main one; with an even count, "Add" moves to a small line below so main stays bottom-right.
    var before: List<Profile?> = others + (if (canAdd) listOf(null) else emptyList())
    var addLine = false
    if (before.size % 2 == 0 && canAdd) { before = others; addLine = true }
    val rows: List<List<Profile?>> = before.chunked(2).let { ch ->
        if (before.size % 2 == 1) ch.dropLast(1) + listOf(ch.last() + main) else ch + listOf(listOf<Profile?>(null, main).let { if (canAdd && !addLine) it else listOf(main) })
    }
    val avD = when (rows.size) { 1 -> 96.dp; 2 -> 72.dp; else -> 60.dp }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Column(verticalArrangement = Arrangement.spacedBy(if (rows.size > 2) 4.dp else 8.dp)) {
            rows.forEach { row ->
                Row(Modifier.width(300.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    if (row.size == 1) Spacer(Modifier.width(avD + 30.dp))
                    row.forEach { p ->
                        Column(Modifier.width(avD + 30.dp).clickable(remember { MutableInteractionSource() }, null) { if (p == null) onAdd() else onTap(p) },
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            val selected = p != null && p.id == selId && !editMode
                            // 0.9.74 "no lift": the chosen profile keeps its size and place (its ring shows it).
                            val d = avD
                            Box(Modifier.size(avD + 22.dp), Alignment.Center) {
                                if (p == null) Box(Modifier.size(avD * 0.85f).clip(CircleShape).background(Color(0xFF24262F)).border(1.dp, Color(0x33FFFFFF), CircleShape), Alignment.Center) {
                                    Icon(Icons.Default.Add, "Add profile", Modifier.size(28.dp), tint = Color(0xFFCFD2DC))
                                } else {
                                    ProfileAvatar(vm, p, d, Modifier.graphicsLayer { alpha = if (selected || editMode || selId == null) 1f else 0.6f })
                                    if (selected) Canvas(Modifier.size(d + 14.dp)) {
                                        val sw = 3.dp.toPx()
                                        drawArc(Color(0x22FFFFFF), 0f, 360f, false, Offset(sw / 2, sw / 2), Size(size.width - sw, size.height - sw), style = Stroke(sw))
                                        drawArc(BrandRed, -90f, 360f * (ring ?: 1f), false, Offset(sw / 2, sw / 2), Size(size.width - sw, size.height - sw), style = Stroke(sw, cap = StrokeCap.Round))
                                    }
                                    if (editMode) Box(Modifier.size(d).clip(CircleShape).background(Color(0x88000000)), Alignment.Center) { Icon(Icons.Default.Edit, "Edit ${p.name}", Modifier.size(20.dp)) }
                                    if (p.id == main.id) Box(Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 6.dp).size(22.dp).clip(CircleShape).background(BrandRed)
                                        .border(2.dp, Color(0xFF0F1014), CircleShape), Alignment.Center) { Icon(Icons.Default.Star, "Main profile", Modifier.size(12.dp), tint = Color.White) }
                                }
                            }
                            Text(p?.name ?: "Add", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (p == null) Muted else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (p?.kids == true) Text("KIDS", fontSize = 9.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF7DA2FF))
                        }
                    }
                }
            }
        }
        if (addLine) Text("＋ Add profile", Modifier.padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onAdd).padding(8.dp), fontSize = 12.sp, color = Muted)
    }
}


/** The StreamX bar's "earth": a dark curved ground with a glowing edge (accent colours), used under the profile page. */
@Composable
fun PhoneHorizonGround(modifier: Modifier, edgeTop: Float = 0.12f) {
    val a = Palette.accent; val a2 = Palette.accent2
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val yl = h * (edgeTop + 0.07f); val peak = h * (edgeTop - 0.06f).coerceAtLeast(0f); val yr = h * (edgeTop + 0.05f)
        val surface = androidx.compose.ui.graphics.Path().apply { moveTo(0f, yl); quadraticBezierTo(w / 2, peak, w, yr); lineTo(w, h); lineTo(0f, h); close() }
        drawPath(surface, Brush.verticalGradient(listOf(Color(0xFA120E18), Color(0xFF07080C)), startY = peak, endY = h))
        val edge = androidx.compose.ui.graphics.Path().apply { moveTo(0f, yl); quadraticBezierTo(w / 2, peak, w, yr) }
        val light = Brush.horizontalGradient(listOf(a2, a, a.copy(alpha = 0.35f), a.copy(alpha = 0.08f)))
        drawPath(edge, light, style = androidx.compose.ui.graphics.drawscope.Stroke(16.dp.toPx()), alpha = 0.10f)
        drawPath(edge, light, style = androidx.compose.ui.graphics.drawscope.Stroke(7.dp.toPx()), alpha = 0.22f)
        drawPath(edge, light, style = androidx.compose.ui.graphics.drawscope.Stroke(2.2.dp.toPx()))
    }
}
