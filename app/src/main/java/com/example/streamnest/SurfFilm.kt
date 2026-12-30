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
import coil.compose.AsyncImage

/** Everything a film's page in Surf UI shows and does; [DetailScreen] fills it (the finding and starting of links stays there). */
internal class SurfFilmData(
    val meta: Meta, val words: String?, val facts: String, val cert: String?, val rating: String?, val playLabel: String, val playPart: Float,
    val saved: Boolean, val downloadLabel: String, val downloadOn: Boolean, val trailer: Boolean, val inRoom: Boolean,
    val seasons: List<Int>, val season: Int, val episodes: List<Video>, val cast: List<TmCast>, val more: List<Meta>, val moreWhy: String,
    val onBack: () -> Unit, val onPlay: () -> Unit, val onHoldPlay: () -> Unit, val onList: () -> Unit, val onTogether: (() -> Unit)?, val onTrailer: () -> Unit, val onTrailers: () -> Unit,
    val onDownload: () -> Unit, val onShare: () -> Unit, val onSeason: (Int) -> Unit, val onPerson: (TmCast) -> Unit, val onMore: (Meta) -> Unit,
    val playAt: (Rect) -> Unit, val light: @Composable () -> Unit, val note: String?, val ratings: @Composable () -> Unit,
    val episode: @Composable (Video) -> Unit, val clip: (@Composable () -> Unit)?,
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
    val headAt = with(den) { (surfHero(page.high, density) * 0.60f).toDp() }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = page.list, contentPadding = PaddingValues(top = headAt, bottom = 60.dp)) {
            item(key = "head") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                    val n = d.meta.name; val big = if (n.length > 30) 28.sp else if (n.length > 18) 34.sp else 42.sp
                    Text(n, fontSize = big, lineHeight = big * 1.0f, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1.6).sp, color = Color.White, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        if (d.rating != null) Text(d.rating, Modifier.clip(RoundedCornerShape(7.dp)).background(Color(0xFFF5C518)).padding(horizontal = 7.dp, vertical = 1.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = SurfInk)
                        Text(d.facts, Modifier.weight(1f, fill = false), fontSize = 14.sp, color = Color(0xD9FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (d.cert != null) Text(d.cert, Modifier.border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xCCFFFFFF))
                    }
                    Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                        val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState()
                        val k by androidx.compose.animation.core.animateFloatAsState(if (down) 0.96f else 1f, surfSpring(0.26f, 0.6f), label = "play")
                        Box(Modifier.weight(1f).height(56.dp).onGloballyPositioned { d.playAt(it.boundsInRoot()) }.graphicsLayer { scaleX = k; scaleY = k }.clip(CircleShape).background(Color.White)
                            .combinedClickable(src, null, onClick = d.onPlay, onLongClick = { hap.performHapticFeedback(HapticFeedbackType.LongPress); d.onHoldPlay() })) {
                            Row(Modifier.align(Alignment.Center).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.PlayArrow, null, Modifier.size(25.dp), tint = SurfInk)
                                Text(d.playLabel, Modifier.padding(start = 6.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = SurfInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (d.playPart > 0f) Box(Modifier.align(Alignment.BottomCenter).padding(start = 30.dp, end = 30.dp, bottom = 7.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Color(0x33141012))) { Box(Modifier.fillMaxHeight().fillMaxWidth(d.playPart).background(SurfRed)) }
                            Box(Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)) { d.light() }
                        }
                        SurfRound(if (d.saved) Icons.Default.Check else Icons.Default.Add, if (d.saved) "Take off my list" else "Add to my list", wide = 56.dp, on = d.saved, onClick = d.onList)
                    }
                    if (d.note != null) Text(d.note, Modifier.padding(top = 10.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x1FFFFFFF)).padding(horizontal = 13.dp, vertical = 9.dp), fontSize = 12.5.sp, lineHeight = 17.sp, color = Color(0xFFE6E0E4))
                    d.words?.takeIf { it.isNotBlank() }?.let { Text(it, Modifier.padding(top = 18.dp).animateContentSize(surfSpring(0.4f, 0.9f)).quietClick { all = !all }, fontSize = 15.sp, lineHeight = 22.5.sp, color = Color(0xD1FFFFFF), maxLines = if (all) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis) }
                    d.ratings()
                }
            }
            item(key = "quick") {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp), Arrangement.spacedBy(9.dp)) {
                    if (d.onTogether != null) SurfQuick(Icons.Default.Groups, "Together", d.inRoom, Modifier.weight(1f), onClick = d.onTogether)
                    SurfQuick(Icons.Default.Movie, "Trailer", d.clip != null, Modifier.weight(1f).graphicsLayer { alpha = if (d.trailer) 1f else 0.45f }, onHold = d.onTrailers, onClick = d.onTrailer)
                    SurfQuick(if (d.downloadLabel == "Saved") Icons.Default.DownloadDone else Icons.Default.Download, d.downloadLabel, d.downloadOn, Modifier.weight(1f), onClick = d.onDownload)
                    SurfQuick(Icons.Default.Share, "Share", false, Modifier.weight(1f), onClick = d.onShare)
                }
            }
            item(key = "clip") {
                var last by remember { mutableStateOf(d.clip) }
                if (d.clip != null) last = d.clip
                AnimatedVisibility(d.clip != null, enter = expandVertically(surfSpring(0.42f, 0.86f)) + fadeIn(), exit = shrinkVertically(surfSpring(0.36f)) + fadeOut()) {
                    Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(28.dp)).background(Color.Black)) { last?.invoke() }
                }
            }
            if (tabs.isEmpty()) return@LazyColumn
            if (tabs.size > 1) item(key = "tabs") { Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = 14.dp)) { SurfTabs(tabs, tab) { tabName = tabs[it] } } }
            else item(key = "tabs") { SurfHead(tabs[0], side = 20.dp) }
            when (tabs[tab]) {
                "Episodes" -> {
                    item(key = "season") {
                        Row(Modifier.padding(start = 20.dp, bottom = 6.dp).animateItem(fadeOutSpec = null).surfSource(panels, "season").press(0.95f) {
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
                    }
                    items(d.episodes, key = { "e" + it.id }, contentType = { "ep" }) { ep -> Box(Modifier.animateItem(fadeOutSpec = null)) { d.episode(ep) } }
                }
                "Cast" -> {
                    val lines = d.cast.chunked(3)
                    items(lines.size, key = { "c$it" }) { i ->
                        Row(Modifier.fillMaxWidth().animateItem(fadeOutSpec = null).padding(start = 20.dp, end = 20.dp, bottom = 18.dp), Arrangement.spacedBy(14.dp)) {
                            lines[i].forEach { c -> SurfFace(c, Modifier.weight(1f)) { d.onPerson(c) } }
                            repeat(3 - lines[i].size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                else -> {
                    if (d.moreWhy.isNotBlank()) item(key = "why") { Text(d.moreWhy, Modifier.padding(start = 20.dp, bottom = 12.dp).animateItem(fadeOutSpec = null), fontSize = 13.sp, color = SurfSoft) }
                    surfGrid(d.more, "m", d.onMore)
                }
            }
        }
        Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 16.dp, top = 6.dp).size(44.dp).press(0.86f, d.onBack).clip(CircleShape).background(Color(0x8C140E12)).border(1.dp, Color(0x33FFFFFF), CircleShape), Alignment.Center) {
            Icon(Icons.Default.Close, "Close", Modifier.size(22.dp), tint = Color.White)
        }
        SurfPanelHost(panels)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SurfQuick(icon: ImageVector, text: String, on: Boolean, modifier: Modifier, onHold: (() -> Unit)? = null, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState()
    val k by androidx.compose.animation.core.animateFloatAsState(if (down) 0.94f else 1f, surfSpring(0.26f, 0.6f), label = "quick")
    val bg by androidx.compose.animation.animateColorAsState(if (on) Color.White else Color(0x1CFFFFFF), label = "quickBg")
    Column(modifier.height(72.dp).graphicsLayer { scaleX *= k; scaleY *= k }.surfEdge(24.dp, 16.dp).clip(RoundedCornerShape(24.dp)).background(bg).combinedClickable(src, null, onClick = onClick, onLongClick = onHold), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(23.dp), tint = if (on) SurfInk else Color.White)
        Text(text, Modifier.padding(top = 5.dp), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = if (on) SurfInk else Color.White, maxLines = 1)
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

/** The trailer inside the film's page: sound, full screen, stop. */
@Composable
internal fun BoxScope.SurfClipButtons(muted: Boolean, onMute: () -> Unit, onFull: () -> Unit, onStop: () -> Unit) {
    Row(Modifier.align(Alignment.TopEnd).padding(12.dp), Arrangement.spacedBy(8.dp)) {
        listOf(Triple(if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, if (muted) "Sound on" else "Sound off", onMute), Triple(Icons.Default.Fullscreen, "Full screen", onFull), Triple(Icons.Default.Close, "Stop the trailer", onStop)).forEach { (i, n, go) ->
            Box(Modifier.size(38.dp).press(0.86f, go).clip(CircleShape).background(Color(0x99000000)), Alignment.Center) { Icon(i, n, Modifier.size(20.dp), tint = Color.White) }
        }
    }
}
