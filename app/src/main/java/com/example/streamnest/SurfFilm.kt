package com.example.streamnest

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage

/** Everything a film's page in Surf UI shows and does; [DetailScreen] fills it (the finding and starting of links stays there). */
internal class SurfFilmData(
    val meta: Meta, val words: String?, val facts: String, val cert: String?, val rating: String?, val playLabel: String, val playPart: Float,
    val saved: Boolean, val downloadLabel: String, val downloadOn: Boolean, val trailer: Boolean, val inRoom: Boolean,
    val seasons: List<Int>, val season: Int, val episodes: List<Video>, val cast: List<TmCast>, val more: List<Meta>, val moreWhy: String,
    val onBack: () -> Unit, val onPlay: () -> Unit, val onHoldPlay: () -> Unit, val onList: () -> Unit, val onTogether: (() -> Unit)?, val onTrailer: () -> Unit, val onTrailers: () -> Unit,
    val onDownload: () -> Unit, val onShare: () -> Unit, val onSeason: (Int) -> Unit, val onPerson: (TmCast) -> Unit, val onMore: (Meta) -> Unit,
    val playAt: (Rect) -> Unit, val light: @Composable () -> Unit, val note: String?, val ratings: @Composable () -> Unit,
    val episode: @Composable (Video) -> Unit, val clip: SurfClip?,
    /** 0.9.78 */
    val card: @Composable (Video) -> Unit, val scores: List<Rating>, val clips: List<TmVideo>, val onClip: (TmVideo) -> Unit, val loved: Boolean, val onLove: () -> Unit, val nextId: String?,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SurfFilmPage(d: SurfFilmData) {
    val page = LocalSurfPage.current ?: return
    val den = LocalDensity.current
    val panels = remember { SurfPanels() }
    val hap = LocalHapticFeedback.current
    val tabs = remember(d.seasons.isNotEmpty(), d.more.isNotEmpty(), d.cast.isNotEmpty()) { buildList { if (d.seasons.isNotEmpty()) add("Episodes"); if (d.more.isNotEmpty()) add("More like this"); if (d.cast.isNotEmpty()) add("Cast") } }
    var tabName by rememberSaveable { mutableStateOf("") }
    val tab = tabs.indexOf(tabName).coerceAtLeast(0)
    var all by rememberSaveable { mutableStateOf(false) }
    var lines by rememberSaveable { mutableStateOf(false) }   // episodes as a list with their stories
    val hero = with(den) { surfHero(page.high, density).toDp() }
    val why = rememberSurfWhy(d.meta)
    val trailer = d.clip?.let { rememberSurfTrailer(it) }
    val surface = trailer?.let { rememberTrailerSurface(it) }
    // Full screen turns the phone and moves the page: afterwards it stands where it was.
    val stood = remember { intArrayOf(0, 0, 0) }; val wide = trailer?.st?.full == true
    if (wide && stood[2] == 0) { stood[0] = page.list.firstVisibleItemIndex; stood[1] = page.list.firstVisibleItemScrollOffset; stood[2] = 1 }   // before the phone turns
    val conf = androidx.compose.ui.platform.LocalConfiguration.current
    LaunchedEffect(wide, conf.orientation) {
        if (!wide && stood[2] == 1 && conf.screenHeightDp > conf.screenWidthDp) { kotlinx.coroutines.delay(90); page.list.scrollToItem(stood[0], stood[1]); stood[2] = 0 }
    }
    // Tablet look (lying): two panes. Left, fixed: the picture, the title, Play and its buttons. Right: everything else.
    val twoPane = SurfWide.rail()
    val paneW = with(den) { (page.wide * SurfWide.PANE).toDp() }
    @Composable fun headBlock(inPane: Boolean) {
                Column(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().then(if (inPane) Modifier else Modifier.height(hero - 34.dp)).padding(start = 24.dp, end = 24.dp, bottom = 24.dp), Arrangement.Bottom, if (inPane) Alignment.Start else Alignment.CenterHorizontally) {
                        val n = d.meta.name; val big = if (n.length > 30) 29.sp else if (n.length > 18) 36.sp else 45.sp
                        Text(n, fontSize = big, lineHeight = big * 1.0f, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.9).sp, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color(0x99000000), androidx.compose.ui.geometry.Offset(0f, 3f), 26f)))
                        Row(Modifier.padding(top = 9.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                            Text(d.facts, Modifier.weight(1f, fill = false), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xEBFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (d.cert != null) Text(d.cert, Modifier.border(1.dp, Color(0x80FFFFFF), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        }
                    }
                    // ── on its curved edge ──
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                        SurfEdgeButton(if (d.saved) Icons.Default.Check else Icons.Default.Add, if (d.saved) "Take off my list" else "Add to my list", d.saved, onClick = d.onList)
                        val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState()
                        val k by androidx.compose.animation.core.animateFloatAsState(if (down) 0.95f else 1f, surfSpring(0.26f, 0.6f), label = "play")
                        Box(Modifier.weight(1f, fill = false).widthIn(min = 170.dp, max = 230.dp).fillMaxWidth().height(68.dp).onGloballyPositioned { d.playAt(it.boundsInRoot()) }.graphicsLayer { scaleX = k; scaleY = k; shadowElevation = 16.dp.toPx(); shape = CircleShape; clip = true }.background(Color.White)
                            .combinedClickable(src, null, onClick = d.onPlay, onLongClick = { hap.performHapticFeedback(HapticFeedbackType.LongPress); d.onHoldPlay() })) {
                            Row(Modifier.align(Alignment.Center).padding(horizontal = 16.dp).padding(bottom = if (d.playPart > 0f) 7.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.PlayArrow, null, Modifier.size(26.dp), tint = SurfInk)
                                Text(d.playLabel, Modifier.padding(start = 6.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = SurfInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (d.playPart > 0f) Box(Modifier.align(Alignment.BottomCenter).padding(start = 42.dp, end = 42.dp, bottom = 12.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Color(0x24141012))) { Box(Modifier.fillMaxHeight().fillMaxWidth(d.playPart).clip(CircleShape).background(Color(0xFFE5141F))) }
                            Box(Modifier.align(Alignment.CenterEnd).padding(end = 7.dp)) { d.light() }
                        }
                        Box(Modifier.surfSource(panels, "clips")) {
                            SurfEdgeButton(Icons.Default.Movie, "Trailer, hold for all videos", d.clip != null, Modifier.graphicsLayer { alpha = if (d.trailer) 1f else 0.45f }, onHold = {
                                if (d.clips.size < 2) d.onTrailers() else { hap.performHapticFeedback(HapticFeedbackType.LongPress); panels.show("clips", 330.dp) { SurfClips(d.clips) { panels.close(); d.onClip(it) } } }
                            }, onClick = d.onTrailer)
                        }
                    }
                }
    }
    Box(Modifier.fillMaxSize()) {
        if (twoPane) Box(Modifier.width(paneW).fillMaxHeight().navigationBarsPadding().padding(bottom = 12.dp), Alignment.BottomStart) { headBlock(true) }
        LazyColumn(Modifier.fillMaxSize().then(if (twoPane) Modifier.padding(start = paneW).statusBarsPadding() else Modifier), state = page.list, contentPadding = PaddingValues(top = if (twoPane) 52.dp else 0.dp, bottom = 60.dp)) {
            // ── on the picture ──
            if (!twoPane) item(key = "head") { headBlock(false) }
            item(key = "clip") {
                AnimatedVisibility(d.clip != null, enter = expandVertically(surfSpring(0.46f, 0.78f)) + fadeIn(), exit = shrinkVertically(surfSpring(0.36f)) + fadeOut()) {
                    if (trailer != null && surface != null) SurfTrailerCard(trailer, surface)
                    else Box(Modifier.padding(start = 14.dp, end = 14.dp, top = 18.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(26.dp)).background(Color.Black))
                }
            }
            // ── the second part ──
            item(key = "about") {
                Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (d.note != null) Text(d.note, Modifier.padding(bottom = 14.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x1FFFFFFF)).padding(horizontal = 13.dp, vertical = 9.dp), fontSize = 13.sp, lineHeight = 17.sp, color = Color(0xFFE6E0E4))
                    d.words?.takeIf { it.isNotBlank() }?.let { Text(it, Modifier.animateContentSize(surfSpring(0.4f, 0.9f)).quietClick { all = !all }, fontSize = 16.sp, lineHeight = 24.sp, color = Color(0xF0FFFFFF), maxLines = if (all) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                    if (why != null) Row(Modifier.padding(top = 18.dp).fillMaxWidth().press(0.97f) { VoiceAskBus.pending.value = "Tell me about ${d.meta.name}, without spoilers" }.clip(CircleShape).background(Color(0x1CFFFFFF)).border(1.dp, Color(0x21FFFFFF), CircleShape).padding(start = 9.dp, end = 20.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        FriendFace(50.dp)
                        Column(Modifier.padding(start = 12.dp)) { Text(why.first, fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(why.second, fontSize = 13.5.sp, color = Color(0xC9FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    SurfGauges(d.scores, d.rating)
                }
            }
            item(key = "quick") {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 24.dp), Arrangement.SpaceEvenly) {
                    if (d.onTogether != null) SurfDo(Icons.Default.Groups, "Together", Modifier.width(78.dp), d.inRoom, onClick = d.onTogether)
                    SurfDo(if (d.downloadLabel == "Saved") Icons.Default.DownloadDone else Icons.Default.Download, d.downloadLabel, Modifier.width(78.dp), d.downloadOn, onClick = d.onDownload)
                    SurfDo(Icons.Default.Share, "Share", Modifier.width(78.dp), onClick = d.onShare)
                    SurfDo(if (d.loved) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (d.loved) "Loved" else "Love", Modifier.width(78.dp), d.loved, onClick = d.onLove)
                }
            }
            if (tabs.isEmpty()) return@LazyColumn
            item(key = "tabs") {
                Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 32.dp, bottom = 14.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
                    tabs.forEachIndexed { i, n ->
                        val c by androidx.compose.animation.animateColorAsState(if (i == tab) Color.White else Color(0x80FFFFFF), label = "tab")
                        Text(n, Modifier.quietClick { tabName = n }, fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, color = c, maxLines = 1)
                    }
                }
            }
            when (tabs[tab]) {
                "Episodes" -> {
                    item(key = "season") {
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 14.dp).animateItem(fadeOutSpec = null), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.surfSource(panels, "season").press(0.95f) {
                                panels.show("season", 220.dp) {
                                    Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, top = 14.dp, bottom = 22.dp)) {
                                        d.seasons.forEach { s ->
                                            val on = s == d.season
                                            Box(Modifier.fillMaxWidth().height(50.dp).press(0.97f) { panels.close(); d.onSeason(s) }.clip(RoundedCornerShape(19.dp)).background(if (on) Color.White else Color.Transparent).padding(horizontal = 16.dp), Alignment.CenterStart) {
                                                Text(if (s == 0) "Specials" else "Season $s", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (on) SurfInk else Color.White)
                                            }
                                        }
                                    }
                                }
                            }.height(42.dp).clip(CircleShape).background(Color(0x24FFFFFF)).padding(start = 17.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (d.season == 0) "Specials" else "Season ${d.season}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                Icon(Icons.Default.KeyboardArrowDown, null, Modifier.padding(start = 5.dp).size(20.dp), tint = Color.White)
                            }
                            Spacer(Modifier.weight(1f))
                            Text("${d.episodes.size} episodes", fontSize = 13.sp, color = SurfSoft)
                            SurfRound(if (lines) Icons.Default.ViewCarousel else Icons.AutoMirrored.Filled.ViewList, if (lines) "Episodes as cards" else "Episodes as a list", Modifier.padding(start = 12.dp), wide = 42.dp) { lines = !lines }
                        }
                    }
                    if (lines) items(d.episodes, key = { "e" + it.id }, contentType = { "ep" }) { ep -> Box(Modifier.animateItem(fadeOutSpec = null)) { d.episode(ep) } }
                    else if (twoPane) {
                        val pairs = d.episodes.chunked(2)
                        items(pairs.size, key = { "ep2$it" }) { r -> Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).animateItem(fadeOutSpec = null), Arrangement.spacedBy(16.dp)) { pairs[r].forEach { d.card(it) } } }
                    }
                    else item(key = "cards") {
                        // Starts at the one you go on with.
                        val at = d.episodes.indexOfFirst { it.id == d.nextId }.coerceAtLeast(0)
                        val row = key(d.season) { androidx.compose.foundation.lazy.rememberLazyListState(at) }
                        LazyRow(Modifier.animateItem(fadeOutSpec = null), state = row, contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(d.episodes, key = { it.id }, contentType = { "ec" }) { ep -> d.card(ep) } }
                    }
                }
                "Cast" -> {
                    val rows = d.cast.chunked(3)
                    items(rows.size, key = { "c$it" }) { i ->
                        Row(Modifier.fillMaxWidth().animateItem(fadeOutSpec = null).padding(start = 20.dp, end = 20.dp, bottom = 18.dp), Arrangement.spacedBy(14.dp)) {
                            rows[i].forEach { c -> SurfFace(c, Modifier.weight(1f)) { d.onPerson(c) } }
                            repeat(3 - rows[i].size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                else -> {
                    if (d.moreWhy.isNotBlank()) item(key = "why") { Text(d.moreWhy, Modifier.padding(start = 22.dp, bottom = 12.dp).animateItem(fadeOutSpec = null), fontSize = 13.sp, color = SurfSoft) }
                    surfGrid(d.more, "m", if (twoPane) 4 else SurfWide.gridCols.intValue, d.onMore)
                }
            }
        }
        Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 16.dp, top = 6.dp).size(44.dp).press(0.86f, d.onBack).clip(CircleShape).background(Color(0x8C140E12)).border(1.dp, Color(0x33FFFFFF), CircleShape), Alignment.Center) {
            Icon(Icons.Default.Close, "Close", Modifier.size(22.dp), tint = Color.White)
        }
        SurfPanelHost(panels)
        if (trailer != null && surface != null) SurfTrailerOver(trailer, surface)
    }
}

/** Why this film suits you, from what you loved; null when there is nothing true to say. */
@Composable
private fun rememberSurfWhy(m: Meta): Pair<String, String>? {
    val vm = Public.vm ?: return null
    val votes by vm.votes.collectAsStateWithLifecycle()
    return remember(votes, m.genres) {
        val g = m.genres.orEmpty().map { it.lowercase() }.toSet(); if (g.isEmpty()) return@remember null
        val near = votes.values.filter { it.v > 0 && it.id != m.id }.map { it to it.genres.count { x -> x.lowercase() in g } }.filter { it.second > 0 }.sortedWith(compareByDescending<Pair<Vote, Int>> { it.second }.thenByDescending { it.first.at }).take(2)
        if (near.isEmpty()) null else (if (near[0].second >= 2) "You\u2019ll love this one" else "This could be for you") to ("Like " + near.joinToString(" and ") { it.first.name })
    }
}

/** A dark round button that stands on the picture's curved edge. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SurfEdgeButton(icon: ImageVector, what: String, on: Boolean, modifier: Modifier = Modifier, onHold: (() -> Unit)? = null, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState()
    val k by androidx.compose.animation.core.animateFloatAsState(if (down) 0.88f else 1f, surfSpring(0.26f, 0.56f), label = "edge")
    val bg by androidx.compose.animation.animateColorAsState(if (on) Color.White else Color(0xF024262D), label = "edgeBg")
    Box(modifier.size(58.dp).graphicsLayer { scaleX = k; scaleY = k }.clip(CircleShape).background(bg).border(1.dp, Color(0x38FFFFFF), CircleShape).combinedClickable(src, null, onClick = onClick, onLongClick = onHold), Alignment.Center) {
        Icon(icon, what, Modifier.size(25.dp), tint = if (on) SurfInk else Color.White)
    }
}

/** Every trailer and video, in the panel that grows out of the Trailer button. */
@Composable
private fun SurfClips(list: List<TmVideo>, onPick: (TmVideo) -> Unit) {
    LazyColumn(Modifier.heightIn(max = 470.dp), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 40.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(list, key = { it.key }) { v ->
            Row(Modifier.fillMaxWidth().press(0.97f) { onPick(v) }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(118.dp, 66.dp).clip(RoundedCornerShape(18.dp)).background(Color(0x1FFFFFFF)), Alignment.Center) {
                    AsyncImage("https://i.ytimg.com/vi/${v.key}/mqdefault.jpg", null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0xCCFFFFFF)), Alignment.Center) { Icon(Icons.Default.PlayArrow, null, Modifier.size(20.dp), tint = SurfInk) }
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(v.name, fontSize = 14.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(v.type, v.year).joinToString(", "), Modifier.padding(top = 1.dp), fontSize = 13.sp, color = SurfSoft, maxLines = 1)
                }
            }
        }
    }
}

/** The scores as rings that fill up. */
@Composable
private fun SurfGauges(list: List<Rating>, imdb: String?) {
    fun v(s: String) = list.firstOrNull { it.source == s }?.value?.trim()?.takeIf { it.isNotEmpty() }
    val rows = listOfNotNull((v("IMDb") ?: imdb)?.let { Triple("IMDb", it, Color(0xFFF5C518)) }, v("TMDB")?.let { Triple("TMDB", it, Color(0xFF3FC6D6)) }, v("Metacritic")?.let { Triple("Critics", it, Color(0xFFFF5A4A)) },
        v("Letterboxd")?.let { Triple("Letterboxd", it, Color(0xFF46D483)) }, v("Trakt")?.let { Triple("Trakt", it, Color(0xFFFF7A5C)) }).take(4)
    if (rows.isEmpty()) return
    val k = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(rows.size) { k.animateTo(1f, surfSpring(0.9f, 0.9f)) }
    Row(Modifier.fillMaxWidth().padding(top = 24.dp), Arrangement.SpaceEvenly) {
        rows.forEach { (n, t, c) ->
            val num = Regex("[0-9]+(\\.[0-9]+)?").find(t)?.value?.toFloatOrNull() ?: 0f
            val part = (num / (if (n == "Letterboxd" && num <= 5f) 5f else if (num > 10f || t.contains("%")) 100f else 10f)).coerceIn(0f, 1f)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(66.dp).drawBehind {
                    val st = androidx.compose.ui.graphics.drawscope.Stroke(4.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round); val o = st.width / 2; val z = androidx.compose.ui.geometry.Size(size.width - st.width, size.height - st.width)
                    drawArc(Color(0x1FFFFFFF), 0f, 360f, false, androidx.compose.ui.geometry.Offset(o, o), z, style = st); drawArc(c, -90f, 360f * part * k.value, false, androidx.compose.ui.geometry.Offset(o, o), z, style = st)
                }, Alignment.Center) { Text(t.substringBefore("/").removeSuffix("%").trim(), fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp, color = Color.White, maxLines = 1) }
                Text(n, Modifier.padding(top = 6.dp), fontSize = 13.sp, color = Color(0xC9FFFFFF), maxLines = 1)
            }
        }
    }
}

/** One episode as a card with its number on the picture. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SurfEpisodeCard(ep: Video, watched: Boolean, frac: Float, isNext: Boolean, tag: String?, onClick: () -> Unit, onHold: () -> Unit) {
    val hap = LocalHapticFeedback.current
    val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState()
    val k by androidx.compose.animation.core.animateFloatAsState(if (down) 0.96f else 1f, surfSpring(0.26f, 0.62f), label = "ec")
    val airs = airsIn(ep.released)
    Column(Modifier.width(226.dp).graphicsLayer { scaleX = k; scaleY = k }.combinedClickable(src, null, onClick = onClick, onLongClick = { hap.performHapticFeedback(HapticFeedbackType.LongPress); onHold() })) {
        Box(Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(26.dp)).background(Color(0x1FFFFFFF)).border(if (isNext) 2.5.dp else 1.dp, if (isNext) Color.White else Color(0x2EFFFFFF), RoundedCornerShape(26.dp))) {
            if (airs != null) SoftImage(ep.thumbnail, Modifier.fillMaxSize()) else AsyncImage(ep.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color(0xB3000000))))
            Text("${ep.episode ?: ""}", Modifier.align(Alignment.BottomStart).padding(start = 15.dp, bottom = 5.dp), fontSize = 42.sp, lineHeight = 44.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-2).sp, color = Color.White)
            if (watched) Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(25.dp).clip(CircleShape).background(Color.White), Alignment.Center) { Icon(Icons.Default.Check, "Watched", Modifier.size(16.dp), tint = SurfInk) }
            if (frac > 0f && !watched) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(5.dp).background(Color(0x40FFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(Color.White)) }
        }
        Text(ep.title ?: ep.name ?: "Episode ${ep.episode}", Modifier.padding(start = 4.dp, end = 4.dp, top = 9.dp), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val line = airs ?: if (isNext) (if (frac > 0f) "Go on here" else "Up next") else tag?.lowercase()?.replaceFirstChar { it.uppercase() } ?: ep.released?.take(10)?.let { r -> runCatching { java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.ENGLISH).format(java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ENGLISH).parse(r)!!) }.getOrNull() }
        if (line != null) Text(line, Modifier.padding(start = 4.dp, top = 1.dp), fontSize = 13.sp, color = if (isNext) Color.White else SurfSoft, maxLines = 1)
    }
}

@Composable
private fun SurfFace(c: TmCast, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.press(0.95f, onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(88.dp).clip(CircleShape).background(Color(0x26FFFFFF)), Alignment.Center) {
            Text(c.name.split(" ").mapNotNull { it.firstOrNull()?.uppercase() }.take(2).joinToString(""), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color(0xCCFFFFFF))
            if (c.photo != null) AsyncImage(c.photo, c.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Text(c.name, Modifier.padding(top = 9.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (c.role.isNotBlank()) Text(c.role, fontSize = 12.5.sp, color = SurfSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One episode in Surf UI. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SurfEpisode(ep: Video, watched: Boolean, frac: Float, isNext: Boolean, tag: String?, onClick: () -> Unit, onHold: () -> Unit) {
    val hap = LocalHapticFeedback.current
    val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState()
    val k by androidx.compose.animation.core.animateFloatAsState(if (down) 0.97f else 1f, surfSpring(0.26f, 0.62f), label = "ep")
    val airs = airsIn(ep.released)
    Row(Modifier.fillMaxWidth().graphicsLayer { scaleX = k; scaleY = k; alpha = if (watched) 0.6f else 1f }.combinedClickable(src, null, onClick = onClick, onLongClick = { hap.performHapticFeedback(HapticFeedbackType.LongPress); onHold() })
        .padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Box(Modifier.size(132.dp, 78.dp).clip(RoundedCornerShape(19.dp)).background(Color(0x1FFFFFFF))) {
            // Not out yet: nothing is given away.
            if (airs != null) SoftImage(ep.thumbnail, Modifier.fillMaxSize()) else AsyncImage(ep.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (watched) Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(23.dp).clip(CircleShape).background(Color.White), Alignment.Center) { Icon(Icons.Default.Check, "Watched", Modifier.size(15.dp), tint = SurfInk) }
            if (frac > 0f && !watched) Box(Modifier.align(Alignment.BottomCenter).padding(start = 10.dp, end = 10.dp, bottom = 8.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Color(0x66FFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(SurfRed)) }
        }
        Column(Modifier.weight(1f)) {
            Text("${ep.episode}. ${ep.title ?: ep.name ?: "Episode ${ep.episode}"}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp)
            val line = airs ?: if (isNext) (if (frac > 0f) "Go on here" else "Up next") else tag?.lowercase()?.replaceFirstChar { it.uppercase() }
            if (line != null) Text(line, Modifier.padding(top = 2.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFFF7A82))
            (ep.overview ?: ep.description)?.takeIf { it.isNotBlank() && airs == null }?.let { Text(it, Modifier.padding(top = 2.dp), fontSize = 13.sp, lineHeight = 17.sp, color = SurfSoft, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}
