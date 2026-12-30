package com.example.streamnest

// Xstream Live 1.0.11: the Live TV section, drawn in the Surf UI style (owner, 31 Dec 2026): navy page, glass capsules
// and round glass buttons, springs everywhere, a Groups panel that grows out of its button (the side group list of a
// TV guide), rows that rise and fade in. Placement ideas from a TV-guide style IPTV app (GPL-3: ideas only, no code):
// favourites and recent first, groups on the side, an info card with the channel's sources.

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlin.math.PI

private val Glass = Color(0x1FFFFFFF)
private val GlassEdge = Color(0x40FFFFFF)
private val Soft = Color(0xFFB9BED0)
private val LiveRed = Color(0xFFFF3B47)

/** A spring by feel (as Surf UI): [response] = seconds to arrive, [damping] 1 = no bounce. */
private fun <T> feel(response: Float = 0.42f, damping: Float = 1f) = spring<T>(damping, (2f * PI.toFloat() / response).let { it * it })

private fun Modifier.glass(shape: androidx.compose.ui.graphics.Shape = CircleShape) =
    this.clip(shape).background(Glass).border(1.dp, GlassEdge, shape)

@Composable
private fun RoundGlass(icon: ImageVector, desc: String, onClick: () -> Unit) =
    Box(Modifier.size(44.dp).glass().clickable(onClick = onClick), Alignment.Center) { Icon(icon, desc, Modifier.size(22.dp), tint = Color.White) }

/** Fades in, rises ~26 dp and settles with a spring, like Surf UI rows. */
@Composable
private fun Rise(index: Int, content: @Composable () -> Unit) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay((index.coerceAtMost(8) * 35).toLong()); a.animateTo(1f, feel(0.55f, 0.85f)) }
    val d = LocalDensity.current.density
    Box(Modifier.graphicsLayer { alpha = a.value.coerceIn(0f, 1f); translationY = (1f - a.value) * 26f * d }) { content() }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LiveTvScreen(vm: AppViewModel, onBack: () -> Unit, onPlay: (Screen.Player) -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { LiveTv.refresh(ctx) }
    val all by LiveTv.channels.collectAsStateWithLifecycle()
    val reading by LiveTv.reading.collectAsStateWithLifecycle()
    val favs by LiveTv.favourites.collectAsStateWithLifecycle()
    val recent by LiveTv.recent.collectAsStateWithLifecycle()
    val trying by LiveTv.trying.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var group by rememberSaveable { mutableStateOf("All") }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var groupsOpen by remember { mutableStateOf(false) }
    var card by remember { mutableStateOf<LiveTv.Channel?>(null) }
    var playlist by rememberSaveable { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    if (playlist) { BackHandler { playlist = false }; Box(Modifier.fillMaxSize().background(Bg)) { LivePlaylistScreen(vm, { playlist = false }, onPlay) }; return }
    BackHandler(groupsOpen || card != null || searching) { when { card != null -> card = null; groupsOpen -> groupsOpen = false; else -> { searching = false; query = "" } } }

    val byId = remember(all) { all.associateBy { it.id } }
    val langs = remember(all) { all.mapNotNull { LiveTv.langName(it.lang) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val sources = remember(all) { all.flatMap { c -> c.sources.map { it.pluginName } }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val groups = remember(all, favs, recent) {
        buildList {
            add("All"); if (favs.isNotEmpty()) add("Favourites"); if (recent.isNotEmpty()) add("Recent")
            LiveTv.GROUPS.filter { g -> all.any { it.group == g } }.forEach { add(it) }
            langs.forEach { add(it) }
        }
    }
    val shown = remember(all, group, query, favs, recent) {
        val base = when (group) {
            "All" -> all
            "Favourites" -> favs.mapNotNull { byId[it] }
            "Recent" -> recent.mapNotNull { byId[it] }
            in LiveTv.GROUPS -> all.filter { it.group == group }
            in sources -> all.filter { c -> c.sources.any { it.pluginName == group } }
            else -> all.filter { LiveTv.langName(it.lang) == group }
        }
        if (query.isBlank()) base else base.filter { it.name.contains(query.trim(), true) }
    }

    fun play(c: LiveTv.Channel, only: LiveTv.Src? = null) {
        if (trying.containsKey(c.id)) return
        card = null
        scope.launch {
            val links = if (only != null) LiveTv.resolveOne(c, only) else LiveTv.resolve(c)
            if (links.isEmpty()) { note = "Couldn't play ${c.name}: ${if (only != null) "this source" else "all ${c.sources.size} sources"} gave no link. Try again later."; return@launch }
            val first = links.first()
            onPlay(Screen.Player(c.name, first.stream.url!!, emptyList(), image = c.logo, source = first.stream.name ?: first.addonName,
                addon = first.addonName, candidates = links.drop(1)))
        }
    }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xFF16204A), 0.3f to Bg, 1f to Bg))) {
        val list = rememberLazyListState()
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = 8.dp, bottom = 140.dp)) {
            item(key = "head") {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundGlass(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
                    Spacer(Modifier.width(12.dp))
                    if (searching) {
                        Row(Modifier.weight(1f).height(44.dp).glass(RoundedCornerShape(22.dp)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Search, null, Modifier.size(20.dp), tint = Soft)
                            Spacer(Modifier.width(8.dp))
                            Box(Modifier.weight(1f)) {
                                if (query.isEmpty()) Text("Search channels", color = Soft, fontSize = 15.sp)
                                BasicTextField(query, { query = it }, singleLine = true, textStyle = TextStyle(Color.White, 15.sp), cursorBrush = SolidColor(Color.White), modifier = Modifier.fillMaxWidth())
                            }
                            Icon(Icons.Default.Close, "Close search", Modifier.size(20.dp).clickable { searching = false; query = "" }, tint = Soft)
                        }
                    } else {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Live TV", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                Spacer(Modifier.width(8.dp)); LiveDot()
                            }
                            Text(if (all.isEmpty()) "Every live source in one list" else "${all.size} channels · ${all.sumOf { it.sources.size }} sources", fontSize = 12.sp, color = Soft)
                        }
                        RoundGlass(Icons.Default.Search, "Search channels") { searching = true }
                        Spacer(Modifier.width(8.dp))
                        RoundGlass(Icons.Default.Refresh, "Read all sources again") { LiveTv.refresh(ctx, force = true) }
                    }
                }
            }
            if (reading.running) item(key = "reading") { ReadingPill(reading) }
            reading.note.takeIf { !reading.running && it.isNotBlank() }?.let { n -> item(key = "readnote") { Text(n, color = Color(0xFFFF8A80), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) } }

            // Continue: the last channel that played, big, with one tap to watch again.
            val last = recent.firstNotNullOfOrNull { byId[it] }
            if (last != null && query.isBlank() && group == "All") item(key = "last") { Rise(0) { LastCard(last, trying[last.id]) { play(last) } } }
            val favList = favs.mapNotNull { byId[it] }
            if (favList.isNotEmpty() && query.isBlank() && group == "All") item(key = "favs") {
                Rise(1) {
                    Column {
                        Text("Favourites", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 8.dp))
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(favList, key = { it.id }) { c -> FavBubble(c, trying.containsKey(c.id), { play(c) }, { card = c }) }
                        }
                    }
                }
            }
            // Groups: capsules, plus the round button that opens the full side list.
            stickyHeader(key = "groups") {
                Row(Modifier.fillMaxWidth().background(Bg.copy(alpha = 0.92f)).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(16.dp))
                    RoundGlass(Icons.Default.ViewList, "All groups") { groupsOpen = true }
                    LazyRow(contentPadding = PaddingValues(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(groups, key = { it }) { g -> Capsule(g, g == group) { group = g } }
                    }
                }
            }
            if (shown.isEmpty() && !reading.running) item(key = "empty") {
                Text(if (all.isEmpty()) "No channels yet. Tap the refresh button to read every live source again." else "Nothing here yet.",
                    color = Soft, fontSize = 14.sp, modifier = Modifier.padding(24.dp))
            }
            itemsIndexed(shown, key = { _, it -> it.id }) { i, c ->
                Rise(i) {
                    ChannelRow(c, c.id in favs, trying[c.id], onPlay = { play(c) }, onInfo = { card = c }, onFav = { LiveTv.toggleFavourite(c.id) })
                }
            }
            item(key = "m3u") {
                Row(Modifier.padding(16.dp).fillMaxWidth().glass(RoundedCornerShape(20.dp)).clickable { playlist = true }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.PlaylistPlay, null, tint = Color.White); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("My M3U playlist", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("Your own playlist link, as before", color = Soft, fontSize = 12.sp)
                    }
                }
            }
        }

        GroupsPanel(groupsOpen, groups, sources, group, all, favs, recent, { group = it; groupsOpen = false; scope.launch { list.animateScrollToItem(0) } }) { groupsOpen = false }
        card?.let { c -> InfoCard(c, c.id in favs, trying[c.id], { card = null }, { play(c) }, { s -> play(c, s) }, { LiveTv.toggleFavourite(c.id) }) }
        note?.let { n ->
            LaunchedEffect(n) { kotlinx.coroutines.delay(4_000); note = null }
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).glass(RoundedCornerShape(18.dp)).background(Color(0xCC1A1F33)).padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(n, color = Color.White, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun LiveDot() {
    val t = rememberInfiniteTransition(label = "live")
    val a by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "dot")
    Row(Modifier.clip(RoundedCornerShape(6.dp)).background(LiveRed.copy(alpha = 0.18f)).padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).graphicsLayer { alpha = a }.clip(CircleShape).background(LiveRed))
        Spacer(Modifier.width(4.dp)); Text("LIVE", color = LiveRed, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ReadingPill(r: LiveTv.Reading) {
    val part by animateFloatAsState(if (r.total > 0) r.done / r.total.toFloat() else 0f, feel(0.5f), label = "read")
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().glass(RoundedCornerShape(18.dp)).padding(14.dp)) {
        Text(if (r.total == 0) r.note.ifBlank { "Finding live sources…" } else "Reading sources: ${r.done} of ${r.total}" + if (r.failed > 0) " · ${r.failed} gave nothing" else "",
            color = Color.White, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color(0x22FFFFFF))) {
            Box(Modifier.fillMaxWidth(part.coerceIn(0.02f, 1f)).fillMaxHeight().clip(CircleShape).background(Color.White))
        }
    }
}

@Composable
private fun Logo(c: LiveTv.Channel, size: androidx.compose.ui.unit.Dp, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(14.dp)) =
    Box(Modifier.size(size).clip(shape).background(Color(0xFF1B2035)).border(1.dp, Color(0x22FFFFFF), shape), Alignment.Center) {
        if (c.logo != null) AsyncImage(c.logo, null, Modifier.fillMaxSize().padding(6.dp), contentScale = ContentScale.Fit)
        else Text(c.name.take(2).uppercase(), color = Soft, fontWeight = FontWeight.Bold, fontSize = (size.value / 3).sp)
    }

@Composable
private fun LastCard(c: LiveTv.Channel, trying: String?, onPlay: () -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().glass(RoundedCornerShape(26.dp)).clickable(onClick = onPlay).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Logo(c, 72.dp, RoundedCornerShape(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Watch again", color = Soft, fontSize = 12.sp)
            Text(c.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(trying ?: "${c.group} · ${c.sources.size} source${if (c.sources.size == 1) "" else "s"}", color = Soft, fontSize = 12.sp, maxLines = 1)
        }
        Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White), Alignment.Center) {
            if (trying != null) CircularProgressIndicator(Modifier.size(22.dp), color = Color(0xFF0F1014), strokeWidth = 2.dp)
            else Icon(Icons.Default.PlayArrow, "Play", tint = Color(0xFF0F1014))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavBubble(c: LiveTv.Channel, busy: Boolean, onPlay: () -> Unit, onInfo: () -> Unit) {
    Column(Modifier.width(76.dp).combinedClickable(onClick = onPlay, onLongClick = onInfo), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center) {
            Logo(c, 64.dp, CircleShape)
            if (busy) CircularProgressIndicator(Modifier.size(64.dp), color = Color.White, strokeWidth = 2.dp)
        }
        Text(c.name, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun Capsule(text: String, on: Boolean, onClick: () -> Unit) {
    val k by animateFloatAsState(if (on) 1f else 0f, feel(0.35f, 0.8f), label = "cap")
    Box(Modifier.height(36.dp).graphicsLayer { scaleX = 1f + 0.04f * k; scaleY = 1f + 0.04f * k }
        .clip(RoundedCornerShape(18.dp)).background(if (on) Color.White else Glass).border(1.dp, if (on) Color.White else GlassEdge, RoundedCornerShape(18.dp))
        .clickable(onClick = onClick).padding(horizontal = 16.dp), Alignment.Center) {
        Text(text, color = if (on) Color(0xFF0F1014) else Color.White, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelRow(c: LiveTv.Channel, fav: Boolean, trying: String?, onPlay: () -> Unit, onInfo: () -> Unit, onFav: () -> Unit) {
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = onPlay, onLongClick = onInfo).padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Logo(c, 54.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(c.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(trying ?: listOfNotNull(c.group, LiveTv.langName(c.lang), "${c.sources.size} source${if (c.sources.size == 1) "" else "s"}").joinToString(" · "),
                color = if (trying != null) Color.White else Soft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trying != null) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
        else Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onFav), Alignment.Center) {
            Icon(if (fav) Icons.Default.Star else Icons.Default.StarBorder, if (fav) "Remove from favourites" else "Add to favourites", tint = if (fav) Color(0xFFFFD24A) else Soft)
        }
    }
}

/** The side group list of a TV guide: grows out of the Groups button (top left) with a spring, folds back into it. */
@Composable
private fun GroupsPanel(open: Boolean, groups: List<String>, sources: List<String>, on: String, all: List<LiveTv.Channel>, favs: List<String>, recent: List<String>,
                        pick: (String) -> Unit, close: () -> Unit) {
    val p by animateFloatAsState(if (open) 1f else 0f, feel(if (open) 0.45f else 0.32f, if (open) 0.82f else 1f), label = "groups")
    if (p < 0.01f) return
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f * p.coerceIn(0f, 1f))).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = close))
    Column(Modifier.statusBarsPadding().padding(start = 12.dp, top = 64.dp, bottom = 24.dp).width(270.dp).fillMaxHeight(0.82f)
        .graphicsLayer { transformOrigin = TransformOrigin(0.05f, 0f); scaleX = 0.2f + 0.8f * p; scaleY = 0.1f + 0.9f * p; alpha = p.coerceIn(0f, 1f) }
        .clip(RoundedCornerShape(28.dp)).background(Color(0xF0151A2E)).border(1.dp, GlassEdge, RoundedCornerShape(28.dp)).padding(vertical = 12.dp)) {
        Text("Groups", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp))
        LazyColumn {
            items(groups, key = { "g$it" }) { g -> GroupLine(g, countOf(g, all, favs, recent), g == on) { pick(g) } }
            item(key = "srcHead") { Text("By source", color = Soft, fontSize = 12.sp, modifier = Modifier.padding(start = 18.dp, top = 14.dp, bottom = 4.dp)) }
            items(sources, key = { "s$it" }) { s -> GroupLine(s, all.count { c -> c.sources.any { it.pluginName == s } }, s == on) { pick(s) } }
        }
    }
}

private fun countOf(g: String, all: List<LiveTv.Channel>, favs: List<String>, recent: List<String>) = when (g) {
    "All" -> all.size; "Favourites" -> favs.size; "Recent" -> recent.size
    in LiveTv.GROUPS -> all.count { it.group == g }
    else -> all.count { LiveTv.langName(it.lang) == g }
}

@Composable
private fun GroupLine(name: String, n: Int, on: Boolean, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp)).background(if (on) Color(0x33FFFFFF) else Color.Transparent)
        .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = Color.White, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("$n", color = Soft, fontSize = 12.sp)
    }

/** The channel's card: rises from the bottom with a spring; its sources in the order Play tries them. */
@Composable
private fun InfoCard(c: LiveTv.Channel, fav: Boolean, trying: String?, close: () -> Unit, playAll: () -> Unit, playOne: (LiveTv.Src) -> Unit, onFav: () -> Unit) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(c.id) { a.snapTo(0f); a.animateTo(1f, feel(0.45f, 0.82f)) }
    val d = LocalDensity.current.density
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f * a.value.coerceIn(0f, 1f))).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = close), Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().graphicsLayer { translationY = (1f - a.value) * 420f * d }
            .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(Color(0xFF151A2E)).border(1.dp, GlassEdge, RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}.navigationBarsPadding().padding(20.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).clip(CircleShape).background(Color(0x55FFFFFF)))
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo(c, 72.dp, RoundedCornerShape(20.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                    Text(listOfNotNull(c.group, LiveTv.langName(c.lang)).joinToString(" · "), color = Soft, fontSize = 13.sp)
                }
                Box(Modifier.size(44.dp).glass().clickable(onClick = onFav), Alignment.Center) {
                    Icon(if (fav) Icons.Default.Star else Icons.Default.StarBorder, null, tint = if (fav) Color(0xFFFFD24A) else Color.White)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp)).background(Color.White).clickable(onClick = playAll), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                if (trying != null) CircularProgressIndicator(Modifier.size(20.dp), color = Color(0xFF0F1014), strokeWidth = 2.dp)
                else Icon(Icons.Default.PlayArrow, null, tint = Color(0xFF0F1014))
                Spacer(Modifier.width(8.dp))
                Text(trying ?: "Play · tries ${c.sources.size} source${if (c.sources.size == 1) "" else "s"} in turn", color = Color(0xFF0F1014), fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            Text("Sources", color = Soft, fontSize = 12.sp, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
            LazyColumn(Modifier.heightIn(max = 260.dp)) {
                items(c.sources, key = { it.plugin + it.url }) { s ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { playOne(s) }.padding(horizontal = 6.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.LiveTv, null, Modifier.size(18.dp), tint = Soft); Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.pluginName, color = Color.White, fontSize = 14.sp, maxLines = 1)
                            if (s.page.isNotBlank()) Text(s.page, color = Soft, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Default.PlayArrow, "Play from ${s.pluginName}", Modifier.size(20.dp), tint = Color.White)
                    }
                }
            }
        }
    }
}
