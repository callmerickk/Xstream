package com.example.streamnest

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/*
 * My list, Downloads, Calendar and Watch together in Surf UI (0.9.78): each one has its own page.
 */

@Composable
private fun SurfPlain(light: Color, title: String, onBack: () -> Unit, more: @Composable RowScope.() -> Unit = {}, over: @Composable BoxScope.() -> Unit = {}, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    BackHandler { onBack() }
    val bar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxSize()) {
        SurfRoom(light)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = bar + 12.dp, bottom = 60.dp)) {
            item(key = "title") { Box(Modifier.padding(horizontal = 18.dp)) { SurfTitle(title, onBack, more) } }
            content()
        }
        over()
    }
}

/** One big film at the top of a page. */
@Composable
private fun SurfHero(m: Meta?, pic: String?, a: String, b: String, c: String, sign: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onTap: () -> Unit) {
    val shape = RoundedCornerShape(38.dp)
    Box(modifier.padding(horizontal = 18.dp).fillMaxWidth().height(216.dp).then(if (m != null) Modifier.surfTap(m, onTap) else Modifier.press(0.97f, onTap)).clip(shape).background(Color(0x1FFFFFFF)).border(1.dp, Color(0x2EFFFFFF), shape)) {
        AsyncImage(pic, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.2f to Color.Transparent, 1f to Color(0xD9000000))))
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(18.dp), Arrangement.spacedBy(10.dp), Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(a, fontSize = 13.5.sp, color = Color(0xD4FFFFFF), maxLines = 1)
                Text(b, fontSize = 24.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.9).sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (c.isNotBlank()) Text(c, fontSize = 13.5.sp, color = Color(0xD4FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(52.dp).clip(CircleShape).background(Color.White), Alignment.Center) { Icon(sign, null, Modifier.size(27.dp), tint = SurfInk) }
        }
    }
}

@Composable
private fun SurfNothing(text: String) = Text(text, Modifier.padding(horizontal = 24.dp, vertical = 26.dp).fillMaxWidth(), fontSize = 15.sp, lineHeight = 21.sp, color = SurfSoft, textAlign = TextAlign.Center)

// ───────────── My list ─────────────

@Composable
internal fun SurfMyList(vm: AppViewModel, onBack: () -> Unit, onOpen: (Meta) -> Unit) {
    val all by vm.myList.collectAsStateWithLifecycle(); val progress by vm.progress.collectAsStateWithLifecycle(); val votes by vm.votes.collectAsStateWithLifecycle()
    val texts by vm.texts.collectAsStateWithLifecycle(); val friends by Social.friends.collectAsStateWithLifecycle(); val shared by Social.items.collectAsStateWithLifecycle()
    var kind by remember { mutableIntStateOf(0) }
    var short by remember { mutableStateOf<Set<String>?>(null) }
    val news = rememberCalendar(vm, true); val today = remember { localDay(System.currentTimeMillis()) }
    val fresh = remember(news) { news.filter { it.kind == "EPISODE" && it.day in (today - 6)..today }.mapNotNull { it.meta?.id }.toSet() }
    var hold by remember { mutableStateOf<Meta?>(null) }; var plan by remember { mutableStateOf<Meta?>(null) }; var share by remember { mutableStateOf<Meta?>(null) }
    LaunchedEffect(kind, all) { if (kind == 3 && short == null) { val gate = Semaphore(5)
        short = coroutineScope { all.filter { it.type != "series" }.take(80).map { m -> async { gate.withPermit { val t = (m.runtime ?: SurfKnown.of(m)?.runtime).orEmpty(); val h = Regex("(\\d+)\\s*h").find(t)?.groupValues?.get(1)?.toIntOrNull() ?: 0; val mi = Regex("(\\d+)\\s*m").find(t)?.groupValues?.get(1)?.toIntOrNull() ?: 0; m.id.takeIf { h * 60 + mi in 1..100 } } } }.awaitAll().filterNotNull().toSet() } } }
    // Tonight: something you have not started, the best rated first, of a kind you love.
    val pick = remember(all, votes, progress) {
        val love = votes.values.filter { it.v > 0 }.flatMap { it.genres }.groupingBy { it }.eachCount(); val on = progress.map { it.key.substringBefore(":") }.toSet()
        all.filter { it.id !in on }.maxByOrNull { m -> (m.imdbRating?.toFloatOrNull() ?: 6f) + m.genres.orEmpty().sumOf { minOf(love[it] ?: 0, 5) } * 0.15f }
    }
    val light = rememberSurfLight(pick?.let { TmdbPosters.fallback(it) ?: it.poster }, Color(0xFF3D6F94))
    val list = when (kind) { 1 -> all.filter { it.type != "series" }; 2 -> all.filter { it.type == "series" }; 3 -> all.filter { it.id in short.orEmpty() }; else -> all }
    CompositionLocalProvider(LocalTitleHold provides { m, _ -> hold = m }) {
        SurfPlain(light, "My list", onBack) {
            if (all.isEmpty()) { item { SurfNothing("Nothing here yet. Tap + on a film to keep it.") }; return@SurfPlain }
            if (pick != null) item(key = "pick") { SurfHero(pick, pick.background ?: hiResArt(pick.poster), "${if (Friend.june(texts)) "June" else "Aiden"} says tonight", pick.name, listOfNotNull(pick.genres?.firstOrNull(), pick.imdbRating?.takeIf { it.isNotBlank() }?.let { "IMDb $it" }).joinToString(", "), Icons.Default.PlayArrow) { pendingDetailPlay.value = pick.id; onOpen(pick) } }
            item(key = "chips") { LazyRow(Modifier.padding(top = 14.dp, bottom = 14.dp), contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { itemsIndexed(listOf("All", "Films", "Series", "Under 100 min")) { i, n -> SurfChip(n, kind == i) { kind = i } } } }
            if (list.isEmpty()) item { SurfNothing(if (kind == 3 && short == null) "Looking at how long they are\u2026" else "Nothing of this kind in your list.") }
            itemsIndexed(list.distinctBy { it.type + it.id }.chunked(SurfWide.gridCols.intValue), key = { i, l -> "$i${l.first().id}" }, contentType = { _, _ -> "g" }) { _, l ->
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 16.dp), Arrangement.spacedBy(11.dp)) {
                    l.forEach { m -> Box(Modifier.weight(1f)) {
                        SurfPoster(m, Modifier.fillMaxWidth(), onOpen = onOpen)
                        if (m.id in fresh) Text("New", Modifier.padding(8.dp).clip(RoundedCornerShape(11.dp)).background(Color.White).padding(horizontal = 9.dp, vertical = 2.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = SurfInk)
                    } }
                    repeat(SurfWide.gridCols.intValue - l.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    hold?.let { m -> SurfAsk(m.name, "", { hold = null }) {
        SurfAskRow(Icons.Default.Event, "Plan a watch") { hold = null; plan = m }
        SurfAskRow(Icons.Default.Share, "Share with friends") { hold = null; share = m }
        SurfAskRow(Icons.Default.Remove, "Take off my list", bad = true) { hold = null; vm.toggleList(m) }
    } }
    plan?.let { m -> PlanFlow(m, shared.firstOrNull { it.meta.id == m.id && it.by == Social.me }, friends, null, onDone = { plan = null }) }
    share?.let { m -> ShareWithFriends(m, friends) { share = null } }
}

/** A small question that rises from the bottom. */
@Composable
internal fun SurfAsk(title: String, line: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = SurfDialog(onClose, 0.55f) {
    val k = remember { androidx.compose.animation.core.Animatable(0f) }; LaunchedEffect(Unit) { k.animateTo(1f, surfSpring(0.42f, 0.78f)) }
    XcType { Box(Modifier.fillMaxSize().quietClick(onClose), Alignment.BottomCenter) {
        Column(Modifier.navigationBarsPadding().padding(10.dp).fillMaxWidth().graphicsLayer { translationY = (1f - k.value) * size.height; }.clip(RoundedCornerShape(38.dp)).background(Color(0xFF221C22)).border(1.dp, Color(0x29FFFFFF), RoundedCornerShape(38.dp)).quietClick {}.padding(start = 18.dp, end = 18.dp, top = 20.dp, bottom = 16.dp)) {
            Text(title, fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (line.isNotEmpty()) Text(line, Modifier.padding(top = 3.dp), fontSize = 14.sp, lineHeight = 19.sp, color = Color(0xB8FFFFFF))
            Spacer(Modifier.height(10.dp)); content()
        }
    } }
}

@Composable
internal fun SurfAskRow(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, bad: Boolean = false, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().height(54.dp).press(0.98f, onClick), verticalAlignment = Alignment.CenterVertically) { val c = if (bad) Color(0xFFFF9A95) else Color.White; Icon(icon, null, Modifier.size(23.dp), tint = c); Text(name, Modifier.padding(start = 15.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c) }

// ───────────── Downloads ─────────────

private fun gb(b: Long) = if (b >= 1_000_000_000L) "%.1f GB".format(Locale.ENGLISH, b / 1_073_741_824.0) else "${b / 1_048_576} MB"

@Composable
internal fun SurfDownloads(vm: AppViewModel, onBack: () -> Unit, onPlay: (Screen.Player) -> Unit) {
    val ctx = LocalContext.current; LaunchedEffect(Unit) { Downloads.init(ctx) }
    val all by Downloads.list.collectAsStateWithLifecycle(); val live by DlEngine.live.collectAsState(); val texts by vm.texts.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle(); val done by vm.doneKeys.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }; LaunchedEffect(all.size) { while (true) { delay(1_000); tick++ } }
    var ask by remember { mutableStateOf<Dl?>(null) }; var near by remember { mutableStateOf<Dl?>(null) }; var join by remember { mutableStateOf(false) }
    val now = remember(all, tick, live) { all.asReversed().map { it to Downloads.status(ctx, it) } }
    val way = now.filter { !it.second.done }; val ready = now.filter { it.second.done }
    fun seen(d: Dl) = d.key in done || progress.any { it.key == d.key && it.durationMs > 0 && it.positionMs > it.durationMs * 0.93 }
    fun play(d: Dl) = onPlay(Screen.Player(d.title + (d.epLabel?.let { "  $it" } ?: ""), Uri.fromFile(File(d.file)).toString(), emptyList(), key = d.key, image = d.image, type = d.type, source = "Downloaded \u00b7 ${d.quality}", addon = "Downloads"))
    SurfPlain(rememberSurfLight(all.lastOrNull()?.image, Color(0xFF3D6F94)), "Downloads", onBack) {
        item(key = "room") {
            val used = remember(all, tick / 5) { Downloads.usedBytes() }; val old = remember(all, done, progress) { ready.filter { seen(it.first) }.sumOf { File(it.first.file).length() } }
            val st = remember(tick / 10) { runCatching { android.os.StatFs(ctx.filesDir.path).let { it.availableBytes to it.totalBytes } }.getOrDefault(0L to 1L) }
            Column(Modifier.padding(horizontal = 18.dp).fillMaxWidth().clip(RoundedCornerShape(34.dp)).background(Color(0x14FFFFFF)).padding(18.dp)) {
                Row(verticalAlignment = Alignment.Bottom) { Text(gb(used), fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp, color = Color.White); Text("  on this phone, ${gb(st.first)} free", Modifier.padding(bottom = 4.dp), fontSize = 13.sp, color = Color(0xB8FFFFFF)) }
                val room = (used + st.first).coerceAtLeast(1L).toFloat()
                Row(Modifier.padding(vertical = 11.dp).fillMaxWidth().height(14.dp).clip(CircleShape).background(Color(0x1FFFFFFF)), Arrangement.spacedBy(3.dp)) {
                    val a = ((used - old) / room).coerceIn(0f, 1f); val b = (old / room).coerceIn(0f, 1f)
                    if (a > 0.004f) Box(Modifier.fillMaxHeight().weight(a).background(Color.White)); if (b > 0.004f) Box(Modifier.fillMaxHeight().weight(b).background(Color(0x80FFFFFF))); if (a + b < 0.996f) Spacer(Modifier.weight(1f - a - b))
                }
                Text(if (old > 0) "The lighter part, ${gb(old)}, is what you have watched already." else "Films and series that play without internet.", fontSize = 13.sp, color = Color(0xB8FFFFFF))
            }
        }
        if (all.isEmpty()) item { SurfNothing("Nothing downloaded yet. Tap Download on a film.") }
        if (way.isNotEmpty()) item(key = "wayT") { SurfHead("On its way") }
        items(way, key = { "w" + it.first.dmId }) { (d, st) ->
            val f = if (st.total > 0) st.bytes.toFloat() / st.total else 0f; val speed = live[d.dmId]?.speed ?: 0L; val left = if (speed > 0 && st.total > 0) (st.total - st.bytes) / speed else -1L
            DlRow(d, listOfNotNull(d.epLabel, "${(f * 100).toInt()}%", if (st.failed) "failed" else if (st.paused) "paused" else if (left > 0) (if (left >= 3600) "${left / 3600} h ${left % 3600 / 60} min left" else "${(left / 60).coerceAtLeast(1)} min left") else null).joinToString(", "), f, onHold = { ask = d }) {
                if (d.dmId < 0) SurfRound(if (st.paused || st.failed) Icons.Default.PlayArrow else Icons.Default.Pause, if (st.paused || st.failed) "Go on" else "Pause", wide = 46.dp) { if (st.paused || st.failed) DlEngine.start(ctx, d) else DlEngine.pause(ctx, d); tick++ }
            }
        }
        if (ready.isNotEmpty()) item(key = "readyT") { SurfHead("Ready to watch") }
        items(ready, key = { "r" + it.first.dmId }) { (d, st) ->
            DlRow(d, listOfNotNull(d.epLabel ?: if (d.type == "series") null else "Film", gb(st.total.coerceAtLeast(st.bytes)), d.quality.ifBlank { null }, if (seen(d)) "watched" else null).joinToString(", "), null, onTap = { play(d) }, onHold = { ask = d }) { SurfRound(Icons.Default.PlayArrow, "Play", wide = 46.dp) { play(d) } }
        }
        item(key = "more") {
            SurfBox(Modifier.padding(start = 18.dp, end = 18.dp, top = 20.dp)) {
                SurfSwitchRow("Next episode comes by itself", "On Wi-Fi, when you open the app. The one you watched goes.", texts["friendNext"] == "yes", first = true) { vm.setText("friendNext", if (it) "yes" else "no") }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
                Row(Modifier.fillMaxWidth().height(56.dp).press(0.98f) { join = true }, verticalAlignment = Alignment.CenterVertically) { Text("Join a friend\u2019s phone nearby", Modifier.weight(1f), fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White); Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp), tint = Color(0x8CFFFFFF)) }
            }
        }
    }
    ask?.let { d -> SurfAsk(d.title + (d.epLabel?.let { " $it" } ?: ""), "", { ask = null }) {
        if (Downloads.status(ctx, d).done) SurfAskRow(Icons.Default.Groups, "Watch together without internet") { ask = null; near = d }
        SurfAskRow(Icons.Default.DeleteOutline, "Delete it from this phone", bad = true) { ask = null; Downloads.remove(ctx, d); Snack.show("Deleted") }
    } }
    near?.let { d -> OfflineHostSheet(File(d.file), d.title, onClose = { near = null }, onStart = { near = null; onPlay(Screen.Player(d.title + (d.epLabel?.let { "  $it" } ?: ""), Uri.fromFile(File(d.file)).toString(), emptyList(), key = d.key, image = d.image, type = d.type, source = "Watch together (offline)", addon = "Downloads")) }) }
    if (join) OfflineJoinSheet(onClose = { join = false }, onJoined = { url, title -> join = false; onPlay(Screen.Player(title, url, emptyList(), source = "Watch together (offline)", addon = "Nearby")) })
}

@Composable
private fun DlRow(d: Dl, line: String, part: Float?, onTap: (() -> Unit)? = null, onHold: () -> Unit, end: @Composable () -> Unit) {
    Row(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0x12FFFFFF)).tapHold(onTap = { (onTap ?: onHold)() }, onHold = onHold).padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(d.image, null, Modifier.size(58.dp, 80.dp).clip(RoundedCornerShape(17.dp)).background(Color(0x1FFFFFFF)), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
            Text(d.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, Modifier.padding(top = 1.dp), fontSize = 13.sp, color = Color(0xB0FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (part != null) Box(Modifier.padding(top = 9.dp).fillMaxWidth().height(5.dp).clip(CircleShape).background(Color(0x24FFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(part.coerceIn(0f, 1f)).clip(CircleShape).background(Color.White)) }
        }
        end()
    }
}

// ───────────── Calendar ─────────────

@Composable
internal fun SurfCalendar(vm: AppViewModel, onBack: () -> Unit, onOpen: (Meta) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val events = rememberCalendar(vm, true); val today = remember { localDay(System.currentTimeMillis()) }
    val friends by Social.friends.collectAsStateWithLifecycle(); val shared by Social.items.collectAsStateWithLifecycle(); val myList by vm.myList.collectAsStateWithLifecycle()
    var month by remember { mutableStateOf(Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 12) }.timeInMillis) }
    var day by remember { mutableLongStateOf(today) }
    var choose by remember { mutableStateOf(false) }; var plan by remember { mutableStateOf<Meta?>(null) }; var sheet by remember { mutableStateOf<SharedItem?>(null) }; var hold by remember { mutableStateOf<CalEvent?>(null) }
    val byDay = remember(events) { events.groupBy { it.day } }
    val cal = Calendar.getInstance().apply { timeInMillis = month }
    fun move(n: Int) { month = Calendar.getInstance().apply { timeInMillis = month; add(Calendar.MONTH, n) }.timeInMillis }
    val name = SimpleDateFormat(if (cal.get(Calendar.YEAR) == Calendar.getInstance().get(Calendar.YEAR)) "MMMM" else "MMM yyyy", Locale.ENGLISH).format(Date(month))
    val here = byDay[day].orEmpty().sortedBy { if (it.kind == "PLANNED") 0 else 1 }
    SurfPlain(rememberSurfLight(here.firstOrNull()?.poster, Color(0xFF6D55B8)), name, onBack, more = { SurfRound(Icons.Default.ChevronLeft, "Month before", wide = 44.dp) { move(-1) }; SurfRound(Icons.Default.ChevronRight, "Next month", Modifier.padding(start = 8.dp), wide = 44.dp) { move(1) } }) {
        item(key = "month") {
            val first = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7; val days = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
            Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(5.dp)) {
                Row { listOf("M", "T", "W", "T", "F", "S", "S").forEach { Text(it, Modifier.weight(1f), fontSize = 13.sp, color = Color(0xA0FFFFFF), textAlign = TextAlign.Center) } }
                (List(first) { 0 } + (1..days).toList()).chunked(7).forEach { w ->
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        w.forEach { d ->
                            if (d == 0) Spacer(Modifier.weight(1f)) else {
                                val k = localDay(Calendar.getInstance().apply { timeInMillis = month; set(Calendar.DAY_OF_MONTH, d) }.timeInMillis); val e = byDay[k].orEmpty(); val on = k == day; val r = RoundedCornerShape(16.dp)
                                Box(Modifier.weight(1f).height(62.dp).press(0.92f) { day = k }.clip(r).background(Color(0x0DFFFFFF)).border(if (on) 3.dp else if (k == today) 1.5.dp else 0.dp, if (on) Color.White else if (k == today) Color(0x80FFFFFF) else Color.Transparent, r), Alignment.Center) {
                                    if (e.isNotEmpty()) { AsyncImage(e.first().poster, null, Modifier.fillMaxSize().graphicsLayer { alpha = 0.85f }, contentScale = ContentScale.Crop); Box(Modifier.fillMaxSize().background(Color(0x4D000000))) }
                                    Text("$d", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (e.isEmpty() && k < today) Color(0x80FFFFFF) else Color.White)
                                    if (e.size > 1) Text("${e.size}", Modifier.align(Alignment.TopEnd).padding(4.dp).clip(CircleShape).background(Color.White).padding(horizontal = 5.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = SurfInk)
                                }
                            }
                        }
                        repeat(7 - w.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        item(key = "day") { SurfHead(SimpleDateFormat("EEEE d MMMM", Locale.ENGLISH).format(Date(day * 86_400_000L + 1L)).let { if (day == today) "Today, " + it.substringAfter(" ") else it }) }
        if (here.isEmpty()) item { SurfNothing("Nothing on this day.") }
        itemsIndexed(here) { _, e ->
            Box(Modifier.padding(bottom = 10.dp)) { SurfHero(null, e.meta?.background ?: e.poster, when (e.kind) { "PLANNED" -> "Your plan"; "RELEASE" -> "Release"; else -> if (e.day > today) "New episode" else "Episode" }, e.title, e.sub, if (e.kind == "PLANNED") Icons.Default.Groups else Icons.Default.PlayArrow) { if (e.item != null) sheet = e.item else if (e.meta != null) hold = e } }
        }
        item(key = "plan") { SurfBig("Plan a watch on this day", Modifier.padding(start = 18.dp, end = 18.dp, top = 8.dp), Icons.Default.Add) { choose = true } }
    }
    hold?.let { e -> val m = e.meta!!; SurfAsk(e.title, e.sub, { hold = null }) {
        SurfAskRow(Icons.Default.PlayArrow, "Open") { hold = null; onOpen(m) }
        SurfAskRow(Icons.Default.Event, "Plan a watch") { hold = null; plan = m }
        if (myList.any { it.id == m.id }) SurfAskRow(Icons.Default.Remove, "Take off my list", bad = true) { hold = null; vm.toggleList(m) }
    } }
    if (choose) SurfTitlePick(vm, "Plan which film?", { choose = false }) { choose = false; plan = it }
    plan?.let { m -> val at = Calendar.getInstance().apply { timeInMillis = day * 86_400_000L; set(Calendar.HOUR_OF_DAY, 21); set(Calendar.MINUTE, 0) }.timeInMillis.takeIf { it > System.currentTimeMillis() }
        PlanFlow(m, shared.firstOrNull { it.meta.id == m.id && it.by == Social.me }, friends, at, onDone = { plan = null }) }
    sheet?.let { s -> SharedItemSheet(vm, s, friends, onClose = { sheet = null }, onOpen = { m -> sheet = null; onOpen(m) }, onJoin = { c -> sheet = null; JoinIntent.asked = true; JoinIntent.code.value = c }) }
}

/** Search a film or take one of your list. */
@Composable
internal fun SurfTitlePick(vm: AppViewModel, title: String, onClose: () -> Unit, onPick: (Meta) -> Unit) {
    val mine by vm.myList.collectAsStateWithLifecycle(); var q by remember { mutableStateOf("") }; var hits by remember { mutableStateOf<List<Meta>>(emptyList()) }; var busy by remember { mutableStateOf(false) }
    LaunchedEffect(q) { if (q.trim().length < 2) { hits = emptyList(); return@LaunchedEffect }; delay(350); busy = true; hits = runCatching { vm.searchNow(q.trim()) }.getOrDefault(emptyList()).take(30); busy = false }
    val shown = if (q.trim().length >= 2) hits else mine
    SurfOver(Color(0xFF3D6F94), onClose) { close ->
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().padding(top = 12.dp)) {
            Box(Modifier.padding(horizontal = 18.dp)) { SurfTitle(title, { close(onClose) }) }
            Box(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 14.dp)) { SurfField(q, "Search any film or series", Icons.Default.Search, go = androidx.compose.ui.text.input.ImeAction.Search) { q = it } }
            if (shown.isEmpty()) SurfNothing(if (busy) "Searching\u2026" else if (q.isBlank()) "Your list is empty. Search a film above." else "Nothing found.")
            LazyColumn(contentPadding = PaddingValues(bottom = 60.dp)) { itemsIndexed(shown.distinctBy { it.type + it.id }.chunked(SurfWide.gridCols.intValue), key = { i, l -> "$i${l.first().id}" }) { _, l ->
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 16.dp), Arrangement.spacedBy(11.dp)) { l.forEach { m -> SurfPoster(m, Modifier.weight(1f)) { close { onPick(m) } } }; repeat(SurfWide.gridCols.intValue - l.size) { Spacer(Modifier.weight(1f)) } }
            } }
        }
    }
}

// ───────────── Watch together ─────────────

/** A film whose page should open a room as soon as it stands. */
internal object SurfRoomFor { val id = mutableStateOf<String?>(null) }

@Composable
internal fun SurfTogether(vm: AppViewModel, onBack: () -> Unit, onOpen: (Meta) -> Unit, onPlayRoom: (RoomState) -> Unit, startItem: String? = null) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val friends by Social.friends.collectAsStateWithLifecycle(); val asks by Social.pending.collectAsStateWithLifecycle(); val items by Social.items.collectAsStateWithLifecycle()
    val user by Cloud.user.collectAsStateWithLifecycle(); val room by Together.code.collectAsStateWithLifecycle(); val me by vm.current.collectAsStateWithLifecycle()
    val myList by vm.myList.collectAsStateWithLifecycle(); val progress by vm.progress.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf<SharedItem?>(null) }; var friend by remember { mutableStateOf<Person?>(null) }; var code by remember { mutableStateOf(false) }; var who by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf("") }   // "room" | "plan" | "share"
    var plan by remember { mutableStateOf<Meta?>(null) }; var share by remember { mutableStateOf<Meta?>(null) }; var intro by remember { mutableStateOf<Person?>(null) }; var gone by remember { mutableStateOf<Person?>(null) }
    LaunchedEffect(Unit) { runCatching { Social.check(ctx) }; while (true) { delay(if (Feature.smallSync) 120_000L else 15_000L); runCatching { Social.refresh() } } }
    LaunchedEffect(startItem, items) { if (startItem != null && sheet == null) items.firstOrNull { it.id == startItem }?.let { sheet = it } }
    val now = System.currentTimeMillis()
    val plans = remember(items) { items.flatMap { i -> i.plans.map { i to it } }.filter { it.second.at > now - 4 * 3600_000L }.sortedBy { it.second.at } }
    val live = plans.firstOrNull { it.second.room != null }
    val start = remember(progress, myList) { (progress.sortedByDescending { it.updated }.map { it.asMeta() } + myList).distinctBy { it.id }.take(14) }
    val light = rememberSurfLight((live?.first?.meta ?: start.firstOrNull())?.poster, Color(0xFF8566C9))
    fun begin(m: Meta) { SurfRoomFor.id.value = m.id; onOpen(m) }
    SurfPlain(light, "Watch together", onBack) {
        item(key = "cinema") {
            SurfCinema(light, live?.first?.meta?.let { it.background ?: hiResArt(it.poster) } ?: start.firstOrNull()?.let { it.background ?: hiResArt(it.poster) }, live?.second?.with.orEmpty(), vm, me)
            Row(Modifier.padding(start = 20.dp, end = 18.dp, top = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(when { live != null -> "${live.second.byName}\u2019s room"; room != null -> "Your room $room"; else -> "The seats are free" }, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(live?.first?.meta?.name ?: "Same film, same second, same language", fontSize = 13.5.sp, color = Color(0xB8FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                SurfPill(if (live != null) "Take a seat" else "Start a room", Icons.Default.PlayArrow, height = 46.dp) { if (live != null) { JoinIntent.asked = true; JoinIntent.code.value = live.second.room } else pick = "room" }
            }
        }
        if (user == null) item { SurfNothing("Sign in to see your friends here: Settings, then your name at the top.") }
        items(asks, key = { "a" + it.first }) { (id, m) ->
            Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Color(0x1FFFFFFF)).border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(32.dp)).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Face(m.from, m.fromName, 50); Column(Modifier.padding(start = 13.dp)) {
                    Text(if (m.t == "freq") "${m.fromName} wants to be your friend here" else "${m.fromName} introduces ${m.aboutName}", fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(if (m.t == "freq") "You can plan films and ring each other." else "If you say yes, ${m.aboutName} can see you in a room. They are asked too. You can take it back.", Modifier.padding(top = 2.dp), fontSize = 13.sp, lineHeight = 17.sp, color = Color(0xC2FFFFFF))
                } }
                Row(Modifier.padding(top = 13.dp), Arrangement.spacedBy(9.dp)) { SurfPill("Yes", Icons.Default.Check, Modifier.weight(1f), 46.dp) { Social.answer(id, m, true) }; Box(Modifier.weight(1f).height(46.dp).press(0.95f) { Social.answer(id, m, false) }.clip(CircleShape).background(Color(0x26FFFFFF)), Alignment.Center) { Text("No", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White) } }
            }
        }
        if (start.isNotEmpty()) item(key = "start") {
            SurfHead("Start a room with", action = "Search") { pick = "room" }
            LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(start, key = { it.type + it.id }) { m -> Box(Modifier.width(104.dp).height(152.dp).surfTap(m) { begin(m) }.clip(RoundedCornerShape(24.dp)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(24.dp))) { SurfArt(m, Modifier.fillMaxSize()) } } }
        }
        item(key = "people") {
            SurfHead("Your people")
            LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(friends, key = { it.uid }) { f -> Column(Modifier.width(76.dp).press(0.93f) { friend = f }, horizontalAlignment = Alignment.CenterHorizontally) { Face(f.uid, f.name, 70); Text(f.name.substringBefore(" "), Modifier.padding(top = 6.dp), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                item(key = "inv") { Column(Modifier.width(76.dp).press(0.93f) { if (room != null) Invites.shareNow(ctx, room!!, Brand.NAME) else pick = "room" }, horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.size(70.dp).clip(CircleShape).background(Color(0x1FFFFFFF)), Alignment.Center) { Icon(Icons.Default.Add, null, Modifier.size(28.dp), tint = Color.White) }; Text("Invite", Modifier.padding(top = 6.dp), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White) } }
            }
            if (friends.isEmpty()) Text("Start a room and send the invite. Who comes in is your friend here from then on.", Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp), fontSize = 13.5.sp, lineHeight = 19.sp, color = SurfSoft)
        }
        item(key = "plansT") { SurfHead("Planned", action = "Plan one") { pick = "plan" } }
        if (plans.isEmpty()) item { Text("No plans yet.", Modifier.padding(horizontal = 20.dp), fontSize = 14.sp, color = SurfSoft) }
        items(plans, key = { "p" + it.second.id }) { (i, p) ->
            Row(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp).fillMaxWidth().press(0.98f) { sheet = i }.clip(RoundedCornerShape(28.dp)).background(Color(0x12FFFFFF)).padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(i.meta.poster, null, Modifier.size(58.dp, 80.dp).clip(RoundedCornerShape(17.dp)), contentScale = ContentScale.Crop)
                Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
                    Text(i.meta.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(SimpleDateFormat("EEE d MMM, h:mm a", Locale.ENGLISH).format(Date(p.at)), fontSize = 13.sp, color = Color(0xB0FFFFFF))
                    Row(Modifier.padding(top = 7.dp)) { p.with.entries.take(5).forEachIndexed { n, w -> Box(Modifier.offset(x = (-8 * n).dp).clip(CircleShape).background(SurfNight).padding(2.dp)) { Face(w.key, w.value, 30, vm, me) } } }
                }
                Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp), tint = Color(0x8CFFFFFF))
            }
        }
        val rest = items.filter { i -> plans.none { it.first.id == i.id } }
        if (rest.isNotEmpty()) item(key = "shared") {
            SurfHead("Shared between you", action = "Share one") { pick = "share" }
            LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(rest, key = { it.id }) { i -> Column(Modifier.width(118.dp).press(0.95f) { sheet = i }) { SurfArt(i.meta, Modifier.fillMaxWidth().aspectRatio(0.69f).clip(RoundedCornerShape(24.dp))); Text(i.meta.name, Modifier.padding(start = 4.dp, top = 8.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${i.members.size} people", Modifier.padding(start = 4.dp), fontSize = 13.sp, color = SurfSoft) } } }
        }
        item(key = "rows") {
            SurfBox(Modifier.padding(start = 18.dp, end = 18.dp, top = 24.dp)) {
                listOf(Triple("Join with a code", "") { code = true }, Triple("Share a film with friends", "") { pick = "share" }, Triple("Who can see me in a room", "Friends, and people you said yes to") { who = true }).forEachIndexed { i, (a, b, go) ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
                    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).press(0.98f, go).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(a, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White); if (b.isNotEmpty()) Text(b, fontSize = 13.sp, color = Color(0xADFFFFFF)) }; Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp), tint = Color(0x8CFFFFFF)) }
                }
            }
        }
    }
    if (pick.isNotEmpty()) SurfTitlePick(vm, when (pick) { "room" -> "Pick a film"; "plan" -> "Plan which film?"; else -> "Share which film?" }, { pick = "" }) { m -> val p = pick; pick = ""; when (p) { "room" -> begin(m); "plan" -> plan = m; else -> share = m } }
    plan?.let { m -> PlanFlow(m, items.firstOrNull { it.meta.id == m.id && it.by == Social.me }, friends, null, onDone = { plan = null }) }
    share?.let { m -> ShareWithFriends(m, friends) { share = null } }
    sheet?.let { s -> SharedItemSheet(vm, s, friends, onClose = { sheet = null }, onOpen = { m -> sheet = null; onOpen(m) }, onJoin = { c -> sheet = null; JoinIntent.asked = true; JoinIntent.code.value = c }) }
    friend?.let { f -> SurfAsk(f.name, "", { friend = null }) {
        SurfAskRow(Icons.Default.PlayArrow, "Watch something now") { friend = null; pick = "room" }
        SurfAskRow(Icons.Default.Event, "Plan a film") { friend = null; pick = "plan" }
        if (Feature.xconnect) SurfAskRow(Icons.Default.ChatBubbleOutline, "Write in Xconnect") { friend = null; scope.launch { Social.dm(f)?.let { c -> runCatching { ctx.startActivity(XconnectSetup.intent(ctx).putExtra("chatId", c.id)) } } } }
        if (friends.size > 1) SurfAskRow(Icons.Default.Groups, "Introduce to another friend") { friend = null; intro = f }
        SurfAskRow(Icons.Default.PersonRemove, "Remove", bad = true) { friend = null; gone = f }
    } }
    gone?.let { f -> SurfAsk("Remove ${f.name}?", "No rings, plans or chats between you any more. A new invite makes you friends again.", { gone = null }) { SurfAskRow(Icons.Default.PersonRemove, "Remove ${f.name}", bad = true) { Social.removeFriend(f); gone = null } } }
    intro?.let { to -> PeoplePicker("Introduce friends to ${to.name}", "Each person is asked first. They decide who can see them.", friends.filter { it.uid != to.uid }, "Ask them") { l -> intro = null; if (l.isNotEmpty()) Social.introduce(to, l) } }
    if (code) JoinRoomDialog(onJoined = { st -> code = false; onPlayRoom(st) }, onDismiss = { code = false })
    if (who) SurfSeen { who = false }
}

@Composable
private fun Face(uid: String, name: String, size: Int, vm: AppViewModel? = null, me: Profile? = null) {
    if (vm != null && me != null && uid == Social.me) ProfileAvatar(vm, me, size.dp, animate = false)
    else XcAvatar(name, XcSurf.lights[(uid.hashCode() and 0x7fffffff) % XcSurf.lights.size], false, size.dp, uid)
}

/** Who may see you in a room, and whom you may see. Taken back with one tap. */
@Composable
private fun SurfSeen(onClose: () -> Unit) {
    val a by Social.seeMe.collectAsStateWithLifecycle(); val b by Social.iCanSee.collectAsStateWithLifecycle(); val friends by Social.friends.collectAsStateWithLifecycle()
    SurfOver(Color(0xFF6D55B8), onClose) { close ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().padding(top = 12.dp, bottom = 30.dp)) {
            Box(Modifier.padding(horizontal = 18.dp)) { SurfTitle("Who can see me", { close(onClose) }) }
            Text("Your friends, and people you said yes to when a friend introduced them.", Modifier.padding(horizontal = 20.dp), fontSize = 14.sp, lineHeight = 20.sp, color = SurfSoft)
            @Composable fun row(p: Person, line: String, act: String?, go: () -> Unit) = Row(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 9.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0x12FFFFFF)).padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
                Face(p.uid, p.name, 48); Column(Modifier.weight(1f).padding(horizontal = 13.dp)) { Text(p.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1); Text(line, fontSize = 13.sp, color = Color(0xB0FFFFFF)) }
                if (act != null) Box(Modifier.height(40.dp).press(0.93f, go).clip(CircleShape).background(Color(0x26FFFFFF)).padding(horizontal = 15.dp), Alignment.Center) { Text(act, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White) }
            }
            SurfHead("They can see you")
            if (a.isEmpty() && friends.isEmpty()) SurfNothing("Nobody yet.")
            friends.forEach { row(it, "Friend", null) {} }
            a.filter { x -> friends.none { it.uid == x.uid } }.forEach { p -> row(p, "You said yes", "Take back") { Social.revoke(p) } }
            if (b.isNotEmpty()) { SurfHead("You can see them"); b.forEach { p -> row(p, if (Social.isFriend(p.uid)) "Friend" else "They said yes", if (Social.isFriend(p.uid)) null else "Add friend") { Social.requestFriend(p) } } }
        }
    }
}

/** A small cinema: the film on the screen, its light on the seats, faces in them. */
@Composable
private fun SurfCinema(light: Color, pic: String?, inside: Map<String, String>, vm: AppViewModel, me: Profile?) {
    Box(Modifier.padding(horizontal = 18.dp).fillMaxWidth().height(246.dp).clip(RoundedCornerShape(38.dp)).background(Color.Black)) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.radialGradient(listOf(light.copy(alpha = 0.55f), Color.Transparent), Offset(size.width / 2, size.height * 0.34f), size.width * 0.62f))
            drawRect(Brush.verticalGradient(listOf(surfMix(light, 0.34f), SurfNight), startY = size.height * 0.56f, endY = size.height), Offset(0f, size.height * 0.56f), Size(size.width, size.height * 0.44f))
            for (r in 0..1) { val y = size.height * (0.63f + 0.07f * r); val n = 7 + r; val w = size.width / (n + 1.4f); for (i in 0 until n) drawRoundRect(Color(0xFF160E12).copy(alpha = 0.7f), Offset(size.width / 2 + (i - n / 2f) * w + w * 0.08f, y), Size(w * 0.84f, 30.dp.toPx()), CornerRadius(9.dp.toPx())) }
        }
        Box(Modifier.align(Alignment.TopCenter).padding(top = 16.dp).fillMaxWidth(0.76f).height(132.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF15161C))) { AsyncImage(pic, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp), Arrangement.spacedBy(10.dp)) {
            val here = inside.entries.take(4).toList()
            for (i in 0 until 4) { val p = here.getOrNull(i)
                Box(Modifier.size(62.dp).clip(RoundedCornerShape(24.dp, 24.dp, 16.dp, 16.dp)).background(if (p != null || (here.isEmpty() && i == 0)) Color(0xFF7E1230) else Color(0x33FFFFFF)).border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(24.dp, 24.dp, 16.dp, 16.dp)), Alignment.Center) {
                    if (p != null) Face(p.key, p.value, 46, vm, me) else if (here.isEmpty() && i == 0) ProfileAvatar(vm, me, 46.dp, animate = false) else Icon(Icons.Default.Add, null, Modifier.size(22.dp), tint = Color(0x99FFFFFF))
                }
            }
        }
    }
}

// ───────────── the next episode comes by itself ─────────────

/** Once a day on Wi-Fi, some time after the start: the next episode of the last two series; what was watched goes again. */
internal object FriendNext {
    suspend fun run(vm: AppViewModel, ctx: android.content.Context) {
        if (vm.texts.value["friendNext"] != "yes" || BuildConfig.IS_TV) return
        val cm = ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        Downloads.init(ctx)
        // Only files this fetched itself are ever taken away again.
        val mine = vm.store("friend_dl").orEmpty().split("|").filter { it.isNotBlank() }.toMutableSet()
        Downloads.list.value.filter { it.key in mine }.forEach { d ->
            val p = vm.progress.value.firstOrNull { it.key == d.key }
            if (d.key in vm.doneKeys.value || (p != null && p.durationMs > 0 && p.positionMs > p.durationMs * 0.95)) { Downloads.remove(ctx, d); mine -= d.key; ActLog.add("AI", "next episodes: watched one removed") }
        }
        val at = vm.store("friend_dl_at")?.toLongOrNull() ?: 0L
        if (cm == null || cm.activeNetwork == null || cm.isActiveNetworkMetered || System.currentTimeMillis() - at < 20 * 3600_000L) { vm.storePut("friend_dl", mine.joinToString("|")); return }
        if (runCatching { android.os.StatFs(ctx.filesDir.path).availableBytes }.getOrDefault(0L) < 4_000_000_000L) { ActLog.add("AI", "next episodes: too little room"); return }
        vm.storePut("friend_dl_at", System.currentTimeMillis().toString())
        val shows = vm.progress.value.filter { it.isSeries() && System.currentTimeMillis() - it.updated < 30L * 24 * 3600_000L }.sortedByDescending { it.updated }.distinctBy { it.key.substringBefore(":") }.take(2)
        for (p in shows) {
            val m = runCatching { vm.seriesMeta(p.key.substringBefore(":")) }.getOrNull() ?: continue
            val eps = m.videos.orEmpty().filter { (it.season ?: 0) > 0 && airsIn(it.released) == null }.sortedWith(compareBy({ it.season }, { it.episode }))
            val i = eps.indexOfFirst { it.id == p.key }; val over = p.durationMs > 0 && p.positionMs > p.durationMs * 0.93
            val next = eps.getOrNull(if (over) i + 1 else i)?.takeIf { i >= 0 } ?: continue
            if (Downloads.has(next.id)) continue
            val say = runCatching { Downloads.start(vm, ctx, m, SourceTarget(next.id, m.name, "S${next.season} E${next.episode}", next.title ?: next.name, next.thumbnail ?: m.poster)) }.getOrDefault("")
            if (say.startsWith("Downloading")) mine += next.id
            ActLog.add("AI", "next episodes: S${next.season}E${next.episode} ${if (say.startsWith("Downloading")) "on its way" else "not found"}")
        }
        vm.storePut("friend_dl", mine.joinToString("|"))
    }
}
