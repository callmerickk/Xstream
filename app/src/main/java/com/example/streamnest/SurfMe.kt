package com.example.streamnest

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Me and the parts of Search in Surf UI (0.9.77).
 */

@Composable
internal fun SurfMe(
    vm: AppViewModel, profile: Profile?, tracked: String, finished: Int, loved: Int, streak: Int, tags: List<String>, news: Int,
    onSettings: () -> Unit, onProfile: () -> Unit, onSwitch: () -> Unit, onOpen: (Meta) -> Unit, onLibrary: () -> Unit, onTogether: () -> Unit, onWatchlist: () -> Unit, onCalendar: () -> Unit, onNotes: () -> Unit, onDownloads: () -> Unit,
    onStat: (String) -> Unit, onClear: () -> Unit,
) {
    val list = rememberLazyListState(); val top = rememberSurfTop(list)
    val votes by vm.votes.collectAsStateWithLifecycle(); val progress by vm.progress.collectAsStateWithLifecycle()
    val myList by vm.myList.collectAsStateWithLifecycle(); val profiles by vm.profiles.collectAsStateWithLifecycle()
    val saved by Downloads.list.collectAsStateWithLifecycle()
    val love = remember(votes) { votes.values.filter { it.v > 0 }.sortedByDescending { it.at }.take(20).map { Meta(id = it.id, type = it.type, name = it.name, poster = it.poster, genres = it.genres) } }
    val lately = remember(progress) { progress.sortedByDescending { it.updated }.map { it.asMeta() }.distinctBy { it.id }.take(20) }
    val light = rememberSurfLight((love.firstOrNull() ?: lately.firstOrNull())?.let { TmdbPosters.fallback(it) ?: it.poster }, Color(0xFFA02B3C))
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val den = LocalDensity.current.density
    val bar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxSize()) {
        SurfRoom(light, up = { (if (list.firstVisibleItemIndex > 1) 700f * den else list.firstVisibleItemScrollOffset.toFloat()).coerceAtMost(700f * den) * 0.35f })
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(top = bar + 64.dp, bottom = 180.dp)) {
            item(key = "card") {
                val shape = RoundedCornerShape(34.dp)
                Column(Modifier.padding(horizontal = 18.dp).fillMaxWidth().surfEdge(34.dp, 24.dp).clip(shape).background(Brush.linearGradient(listOf(surfMix(light, 0.78f), Color(0xFF1A1219), surfMix(light, 0.4f)))).border(1.dp, Color(0x33FFFFFF), shape).padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ProfileAvatar(vm, profile, 76.dp, Modifier.press(0.94f, onProfile))
                        Column(Modifier.weight(1f).padding(start = 16.dp)) {
                            Text(profile?.name.orEmpty(), fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(tags.take(2).joinToString(" · "), Modifier.padding(top = 2.dp), fontSize = 13.5.sp, color = Color(0xC4FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (profiles.size > 1) Box(Modifier.press(0.92f, onSwitch).height(36.dp).clip(CircleShape).background(Color(0x26FFFFFF)).padding(horizontal = 14.dp), Alignment.Center) { Text("Switch", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 20.dp), Arrangement.SpaceBetween) {
                        listOf(Triple(tracked, "Watched", "time"), Triple("$finished", "Finished", "done"), Triple("$loved", "Loved", "love"), Triple("$streak", if (streak == 1) "Day in a row" else "Days in a row", "time")).forEach { (n, t, k) ->
                            Column(Modifier.press(0.93f) { onStat(k) }) { Text(n, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White); Text(t, fontSize = 13.sp, color = Color(0xC4FFFFFF)) }
                        }
                    }
                }
            }
            item(key = "tiles") {
                Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp), Arrangement.spacedBy(12.dp)) {
                    val friends by Social.friends.collectAsStateWithLifecycle(); val shared by Social.items.collectAsStateWithLifecycle()
                    val going = remember(saved) { saved.filter { !java.io.File(it.file).exists() || Downloads.status(ctx, it).let { s -> !s.done && !s.failed } } }
                    val part = going.lastOrNull()?.let { d -> Downloads.status(ctx, d).let { if (it.total > 0) it.bytes.toFloat() / it.total else 0f } } ?: if (saved.isEmpty()) 0f else 1f
                    val plan = remember(shared) { shared.flatMap { i -> i.plans.map { i to it } }.filter { it.second.at > System.currentTimeMillis() - 3_600_000L }.minByOrNull { it.second.at } }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SurfTile("My list", if (myList.isEmpty()) "Nothing yet" else "${myList.size} titles", Modifier.weight(1f), onWatchlist) {
                            if (myList.isEmpty()) TileIcon(Icons.Default.FavoriteBorder) else myList.take(3).forEachIndexed { i, m -> SurfArt(m, Modifier.padding(top = 4.dp).graphicsLayer { translationX = i * 35.dp.toPx(); rotationZ = floatArrayOf(-7f, 3f, 11f)[i] }.size(52.dp, 76.dp).clip(RoundedCornerShape(14.dp))) }
                        }
                        SurfTile("Downloads", if (saved.isEmpty()) "Nothing yet" else if (going.isNotEmpty()) "${going.size} on its way, ${saved.size - going.size} ready" else "${saved.size} ready", Modifier.weight(1f), onDownloads) {
                            Box(Modifier.size(76.dp).drawBehind { val st = androidx.compose.ui.graphics.drawscope.Stroke(8.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round); val o = st.width / 2; val z = androidx.compose.ui.geometry.Size(size.width - st.width, size.height - st.width)
                                drawArc(Color(0x2BFFFFFF), 0f, 360f, false, androidx.compose.ui.geometry.Offset(o, o), z, style = st); if (part > 0f) drawArc(Color.White, -90f, 360f * part, false, androidx.compose.ui.geometry.Offset(o, o), z, style = st) }, Alignment.Center) { Icon(Icons.Default.ArrowDownward, null, Modifier.size(32.dp), tint = Color.White) }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SurfTile("Calendar", plan?.let { java.text.SimpleDateFormat("EEE, h:mm a", java.util.Locale.ENGLISH).format(java.util.Date(it.second.at)) } ?: "New episodes, plans", Modifier.weight(1f), onCalendar) {
                            val c = remember { java.util.Calendar.getInstance() }; val today = c.get(java.util.Calendar.DAY_OF_MONTH)
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) { for (r in 0..1) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { for (d in 0..3) { val n = r * 4 + d; val m = (lately + myList).getOrNull(listOf(9, 9, 0, 9, 9, 1, 9, 2)[n])
                                Box(Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(11.dp)).background(if (n == 0) Color.White else Color(0x1CFFFFFF)), Alignment.Center) { if (m != null) SurfArt(m, Modifier.fillMaxSize()) else if (n == 0) Text("$today", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = SurfInk) } } } }
                        }
                        SurfTile("Watch together", if (friends.isEmpty()) "Invite someone" else friends.take(2).joinToString(", ") { it.name.substringBefore(" ") } + if (friends.size > 2) " and ${friends.size - 2} more" else "", Modifier.weight(1f), onTogether) {
                            if (friends.isEmpty()) TileIcon(Icons.Default.Groups) else Row(Modifier.padding(top = 14.dp)) { friends.take(3).forEachIndexed { i, f -> Box(Modifier.offset(x = (-9 * i).dp).clip(CircleShape).background(Color(0xFF2A262B)).padding(2.5.dp)) { XcAvatar(f.name, XcSurf.lights[(f.uid.hashCode() and 0x7fffffff) % XcSurf.lights.size], false, 46.dp, f.uid) } } }
                        }
                    }
                }
            }
            if (love.isNotEmpty()) item(key = "love") { SurfHead("Titles you love"); SurfRow(love, onOpen) }
            if (lately.isNotEmpty()) item(key = "late") { SurfHead("Watched lately"); SurfRow(lately, onOpen) }
            item(key = "rows") {
                Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 28.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0x14FFFFFF)).border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(28.dp)).padding(vertical = 6.dp)) {
                    SurfLine(Icons.Default.Notifications, "Notifications", if (news > 0) "$news" else "", onNotes)
                    SurfLine(Icons.Default.VideoLibrary, "Library", "", onLibrary)
                    SurfLine(Icons.Default.Settings, t("helpSettings"), "", onSettings)
                    SurfLine(Icons.Default.DeleteSweep, "Clear Continue Watching", "", onClear)
                }
            }
        }
        SurfTop({ top.value }, title = { Text("Me", fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.2).sp, color = Color.White) }) {
            Box(Modifier.size(42.dp).press(0.88f, onSettings).clip(CircleShape).background(Color(0x99101420)).border(1.dp, Color(0x33FFFFFF), CircleShape), Alignment.Center) { Icon(Icons.Default.Settings, "Settings", Modifier.size(22.dp), tint = Color.White) }
        }
    }
}

@Composable private fun TileIcon(i: ImageVector) = Box(Modifier.padding(top = 4.dp).size(64.dp).clip(CircleShape).background(Color(0x1FFFFFFF)), Alignment.Center) { Icon(i, null, Modifier.size(30.dp), tint = Color.White) }

@Composable
private fun SurfTile(name: String, line: String, modifier: Modifier, onClick: () -> Unit, picture: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(34.dp)
    Column(modifier.height(166.dp).press(0.96f, onClick).surfEdge(34.dp, 20.dp).clip(shape).background(Color(0x17FFFFFF)).border(1.dp, Color(0x17FFFFFF), shape).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 15.dp)) {
        Box(Modifier.fillMaxWidth().weight(1f), content = picture)
        Text(name, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, color = Color.White, maxLines = 1); Text(line, fontSize = 13.sp, color = Color(0xC2FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SurfLine(icon: ImageVector, name: String, end: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().press(0.98f, onClick).padding(horizontal = 18.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint = Color.White)
        Text(name, Modifier.weight(1f).padding(start = 15.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        if (end.isNotEmpty()) Box(Modifier.clip(CircleShape).background(SurfRed).padding(horizontal = 8.dp, vertical = 2.dp)) { Text(end, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White) }
        Icon(Icons.Default.ChevronRight, null, Modifier.padding(start = 8.dp).size(20.dp), tint = Color(0x80FFFFFF))
    }
}

// ───────────── Search ─────────────

internal class SurfMood(val name: String, val colour: Color, private val kinds: Set<String>) {
    fun from(shelves: List<Shelf>, pool: List<Meta>): List<Meta> = (pool + shelves.flatMap { it.items }).distinctBy { it.id.substringBefore(":") }
        .filter { m -> m.genres.orEmpty().any { it.lowercase() in kinds } }.sortedByDescending { it.imdbRating?.toDoubleOrNull() ?: 0.0 }.take(45)
}
internal val SurfMoods = listOf(
    SurfMood("Edge of my seat", Color(0xFFA03448), setOf("thriller", "crime", "action", "mystery", "war")),
    SurfMood("Make me laugh", Color(0xFFB87D16), setOf("comedy")),
    SurfMood("Rainy evening", Color(0xFF3D6F94), setOf("romance", "drama", "music")),
    SurfMood("With the family", Color(0xFF3F8F5A), setOf("family", "animation", "adventure")),
    SurfMood("Mind-bending", Color(0xFF6D55B8), setOf("science fiction", "sci-fi", "sci-fi & fantasy", "fantasy", "mystery")),
    SurfMood("Something true", Color(0xFF2F8A86), setOf("documentary", "biography", "history")),
)

@Composable
internal fun SurfMoodTiles(onPick: (Int) -> Unit) {
    Column(Modifier.padding(horizontal = 18.dp), Arrangement.spacedBy(11.dp)) {
        SurfMoods.indices.chunked(2).forEach { two ->
            Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                two.forEach { i ->
                    val m = SurfMoods[i]
                    Box(Modifier.weight(1f).height(88.dp).press(0.95f) { onPick(i) }.surfEdge(26.dp, 18.dp).clip(RoundedCornerShape(26.dp)).background(Brush.linearGradient(listOf(m.colour, surfMix(m.colour, 0.38f)))).border(1.dp, Color(0x2BFFFFFF), RoundedCornerShape(26.dp)).padding(horizontal = 16.dp, vertical = 14.dp), Alignment.BottomStart) {
                        Text(m.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, lineHeight = 19.sp)
                    }
                }
            }
        }
    }
}

/** "Can't decide?": the pictures deal themselves, slower and slower, and the last one opens. */
@Composable
internal fun SurfSpin(vm: AppViewModel, pool: List<Meta>, onLight: (Meta) -> Unit, onOpen: (Meta) -> Unit) {
    val scope = rememberCoroutineScope()
    var shown by remember(pool) { mutableStateOf(pool.first()) }
    var busy by remember { mutableStateOf(false) }
    val drop = remember { Animatable(1f) }
    val at = remember { arrayOf(androidx.compose.ui.geometry.Rect.Zero) }
    val hap = androidx.compose.ui.platform.LocalHapticFeedback.current
    val light = rememberSurfLight(TmdbPosters.fallback(shown) ?: shown.poster, Color(0xFF3D6F94))
    fun deal() {
        if (busy) return
        val end = Surprise.pick(vm, pool) ?: return
        busy = true
        scope.launch {
            try {
                val run = pool.filter { it.id != end.id }.shuffled().take(12) + end
                var wait = 70.0
                run.forEach { m ->
                    shown = m; hap.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                    drop.snapTo(0f); launch { drop.animateTo(1f, surfSpring((wait / 260.0).toFloat().coerceIn(0.2f, 0.44f), 0.62f)) }
                    delay(wait.toLong()); wait *= 1.17
                }
                onLight(end); delay(340)
                PosterOrigin.rect = at[0]; PosterOrigin.at = System.currentTimeMillis(); onOpen(end)
            } finally { busy = false }
        }
    }
    val shape = RoundedCornerShape(32.dp)
    Box(Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp).fillMaxWidth().height(180.dp).press(0.98f) { deal() }.surfEdge(32.dp, 24.dp).clip(shape).background(Brush.linearGradient(listOf(surfMix(light, 0.85f), Color(0xFF1A1219)))).border(1.dp, Color(0x2BFFFFFF), shape)) {
        Text("Can't\ndecide?", Modifier.padding(start = 20.dp, top = 20.dp), fontSize = 25.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.9).sp, color = Color.White)
        Row(Modifier.align(Alignment.BottomStart).padding(20.dp).height(42.dp).clip(CircleShape).background(Color.White).padding(horizontal = 17.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Casino, null, Modifier.size(20.dp), tint = SurfInk); Text("Surprise me", Modifier.padding(start = 7.dp), fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = SurfInk)
        }
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 20.dp).size(100.dp, 146.dp).onGloballyPositioned { at[0] = it.boundsInRoot() }.graphicsLayer {
            val v = drop.value; translationY = (v - 1f) * 46.dp.toPx(); rotationZ = (v - 1f) * 9f; alpha = (0.3f + 0.7f * v).coerceIn(0f, 1f)
        }.clip(RoundedCornerShape(20.dp)).background(Color(0x33000000))) { key(shown.id) { SurfArt(shown, Modifier.fillMaxSize()) } }
    }
}
