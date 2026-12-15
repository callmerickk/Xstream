package com.example.streamnest

// 0.9.25 Liquid glass theme: the glass tab bar, the endless Home deck, the Island and the Chats tab.
// Only used when Settings › Layout › Theme › Liquid glass is on; every other theme is unchanged.

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** The screen-wide backdrop that the bars, the Island and sheets bend. null = not in the Liquid glass theme. */
val LocalLiquidBackdrop = staticCompositionLocalOf<Backdrop?> { null }

// ───────────────────────────── tab bar ─────────────────────────────

private data class LiquidSlot(val tab: Int, val label: String, val icon: ImageVector?)

/**
 * Home · Search · Music · Chats · Me. The glass lens follows your finger and the tab is chosen when you lift it.
 * Music opens Xstream Music. Hides while you scroll down ([hide] 0 = shown, 1 = hidden).
 */
@Composable
fun LiquidTabBar(tab: Int, hide: State<Float>, initial: String, onTab: (Int) -> Unit, onMusic: () -> Unit, modifier: Modifier = Modifier) {
    val backdrop = LocalLiquidBackdrop.current
    val slots = remember {
        listOf(LiquidSlot(0, "Home", Icons.Outlined.Home), LiquidSlot(1, "Search", Icons.Outlined.Search), LiquidSlot(-1, "Music", Icons.Outlined.MusicNote),
            LiquidSlot(4, "Chats", Icons.Outlined.ChatBubbleOutline), LiquidSlot(3, "Me", null))
    }
    val selected = slots.indexOfFirst { it.tab == tab }.coerceAtLeast(0)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
        .graphicsLayer { translationY = hide.value * (size.height + 48.dp.toPx()) }) {
        val slotW = with(density) { (maxWidth / slots.size).toPx() }
        val lens = remember { Animatable(selected * slotW) }
        var dragging by remember { mutableStateOf(false) }
        LaunchedEffect(selected, slotW) { if (!dragging) lens.animateTo(selected * slotW, spring(dampingRatio = 0.72f, stiffness = 380f)) }
        val squash by animateFloatAsState(if (dragging) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "lensSquash")
        fun lift() {
            val i = (lens.value / slotW).roundToInt().coerceIn(0, slots.lastIndex)
            val s = slots[i]
            if (s.tab == -1) { onMusic(); scope.launch { lens.animateTo(selected * slotW, spring(dampingRatio = 0.72f, stiffness = 380f)) } }
            else { onTab(s.tab); scope.launch { lens.animateTo(i * slotW, spring(dampingRatio = 0.72f, stiffness = 380f)) } }
        }
        Box(Modifier.fillMaxWidth().height(66.dp).clip(RoundedCornerShape(33.dp))
            .liquidGlass(backdrop, 33.dp, tint = Color(0x66101018), level = 0.8f, blur = 6.dp)
            .pointerInput(slotW) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> dragging = true; scope.launch { lens.snapTo((o.x - slotW / 2).coerceIn(0f, slotW * slots.lastIndex)) } },
                    onDragEnd = { dragging = false; lift() },
                    onDragCancel = { dragging = false; lift() },
                ) { ch, dx -> ch.consume(); scope.launch { lens.snapTo((lens.value + dx).coerceIn(0f, slotW * slots.lastIndex)) } }
            }
            .pointerInput(slotW) {
                detectTapGestures { o ->
                    val i = (o.x / slotW).toInt().coerceIn(0, slots.lastIndex)
                    scope.launch { lens.snapTo(lens.value) }
                    if (slots[i].tab == -1) onMusic() else { onTab(slots[i].tab); scope.launch { lens.animateTo(i * slotW, spring(dampingRatio = 0.72f, stiffness = 380f)) } }
                }
            }) {
            // The lens: the picture under it bends more, and it squashes and stretches while you drag it.
            Box(Modifier.width(with(density) { slotW.toDp() }).fillMaxHeight().padding(5.dp)
                .graphicsLayer { translationX = lens.value; scaleX = 1f + 0.14f * squash; scaleY = 1f - 0.08f * squash }
                .liquidGlass(backdrop, 28.dp, tint = Color(0x26FFFFFF), level = 1f, blur = 1.dp))
            Row(Modifier.fillMaxSize()) {
                slots.forEachIndexed { i, s ->
                    val on = i == selected
                    Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        if (s.icon != null) Icon(s.icon, s.label, Modifier.size(24.dp), tint = if (on) Color.White else Color(0xB3FFFFFF))
                        else Box(Modifier.size(26.dp).clip(CircleShape).background(Color(0xFFD81B60)), Alignment.Center) {
                            Text(initial.take(1).uppercase(), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                        Text(s.label, fontSize = 10.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) Color.White else Color(0x99FFFFFF))
                    }
                }
            }
        }
    }
}

// ───────────────────────────── Home deck ─────────────────────────────

private const val PEEK = 15

/**
 * The endless deck: cards behind peek out on the right; a swiped card slides left, fades and goes to the back.
 * The page is tinted by the front poster. Watch Now is real glass with jelly physics.
 */
@Composable
internal fun LiquidDeck(vm: AppViewModel, items: List<DeckItem>, onScreen: State<Boolean>, onOpen: (Meta) -> Unit) {
    if (items.isEmpty()) return
    val n = items.size
    val p = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var held by remember { mutableStateOf(false) }
    val myList by vm.myList.collectAsState()
    val front = (((p.value.roundToInt() % n) + n) % n)
    val frontArt = items[front].meta.let { backdropOf(it) ?: it.poster }
    val cover by rememberMusicCover(frontArt)
    LaunchedEffect(cover) { if (cover.found) Liquid.tint.value = cover.deep }
    fun go(k: Float) { scope.launch { p.animateTo(k, spring(dampingRatio = 0.86f, stiffness = 260f)) } }
    LaunchedEffect(onScreen.value, held, n) {
        if (!onScreen.value || n < 2) return@LaunchedEffect
        while (true) { delay(6500); if (!held) go(p.value.roundToInt() + 1f) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        val density = LocalDensity.current
        val cardWdp = maxWidth - (PEEK * 2.4f).dp
        val cardW = with(density) { cardWdp.toPx() }
        val cardHdp = cardWdp * 1.3f
        val peekPx = with(density) { PEEK.dp.toPx() }
        Box(Modifier.fillMaxWidth().height(cardHdp)
            .pointerInput(n, cardW) {
                val vt = VelocityTracker()
                var start = 0f
                detectHorizontalDragGestures(
                    onDragStart = { held = true; start = p.value; vt.resetTracking(); scope.launch { p.stop() } },
                    onDragEnd = {
                        held = false
                        val v = vt.calculateVelocity().x
                        val projected = p.value - (v * 0.18f) / (cardW * 0.85f)
                        go(projected.coerceIn(start - 1f, start + 1f).roundToInt().toFloat())
                    },
                    onDragCancel = { held = false; go(p.value.roundToInt().toFloat()) },
                ) { ch, dx ->
                    ch.consume(); vt.addPosition(ch.uptimeMillis, ch.position)
                    scope.launch { p.snapTo(p.value - dx / (cardW * 0.85f)) }
                }
            }) {
            for (i in 0 until n) {
                // d: 0 = in front, 1.. = behind (peeking right), -1 = slid off to the left.
                var d = ((i - p.value) % n + n) % n
                if (d > n - 1) d -= n
                if (d < -1.15f || d > 3.2f) continue
                val item = items[i]
                Box(Modifier.zIndex(20f - abs(d) * 4f - if (d < 0) 1f else 0f).width(cardWdp).height(cardHdp)
                    .graphicsLayer {
                        translationX = if (d < 0) d * (cardW - 8f) else d.coerceAtMost(3f) * peekPx
                        val s = if (d < 0) 1f + d * 0.06f else 1f - d.coerceAtMost(3f) * 0.075f
                        scaleX = s; scaleY = s
                        alpha = if (d < 0) (1f + d).coerceIn(0f, 1f) else 1f
                        transformOrigin = TransformOrigin(1f, 0.5f)
                    }) {
                    DeckCard(item, d, item.meta.id in myList.map { it.id }, onOpen, onList = { vm.toggleList(item.meta) })
                }
            }
        }
        // Dots under the deck.
        Row(Modifier.align(Alignment.BottomCenter).offset(y = 18.dp).width(cardWdp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
            for (i in 0 until n.coerceAtMost(8)) {
                val on = i == front % 8
                val w by animateFloatAsState(if (on) 16f else 5f, spring(dampingRatio = 0.8f, stiffness = 400f), label = "dot")
                Box(Modifier.size(w.dp, 5.dp).clip(CircleShape).background(Color.White.copy(alpha = if (on) 0.9f else 0.3f)))
            }
        }
    }
    Spacer(Modifier.height(24.dp))
}

@Composable
private fun DeckCard(item: DeckItem, d: Float, inList: Boolean, onOpen: (Meta) -> Unit, onList: () -> Unit) {
    val m = item.meta
    val art = remember(m.id) { backdropOf(m)?.takeIf { m.posterShape == "landscape" } ?: m.poster ?: backdropOf(m) }
    val cardBackdrop = rememberBackdrop()
    val words = m.name.uppercase().split(" ").filter { it.isNotBlank() }
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(26.dp)).border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(26.dp)).clickable { onOpen(m) }) {
        // What the glass buttons bend: the poster and its shading.
        Box(Modifier.fillMaxSize().backdropSource(cardBackdrop)) {
            AsyncImage(hiResArt(art), m.name, Modifier.fillMaxSize().graphicsLayer { translationX = d.coerceIn(-1f, 1f) * -28.dp.toPx(); scaleX = 1.12f; scaleY = 1.12f },
                contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x33000000), 0.45f to Color.Transparent, 1f to Color(0xCC000000))))
        }
        Row(Modifier.padding(14.dp).clip(RoundedCornerShape(50)).background(Color(0x8C000000)).border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AutoAwesome, null, Modifier.size(13.dp), tint = Color.White)
            Text(if (item.catalog == AIDEN_PICK) "Aiden picked for you" else item.catalog.ifBlank { "Picked for you" },
                Modifier.padding(start = 6.dp), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp)) {
            val big = if (words.size > 2) 38.sp else 50.sp
            words.take(4).forEach { w ->
                Text(w, fontSize = big, lineHeight = big * 0.9f, fontWeight = FontWeight.Black, color = Color.White, maxLines = 1,
                    style = TextStyle(shadow = Shadow(Color(0x99000000), blurRadius = 30f)))
            }
            val info = listOfNotNull(m.releaseInfo?.take(4), m.genres?.take(2)?.joinToString(" · ")).joinToString(" · ")
            if (info.isNotBlank()) Text(info, Modifier.padding(top = 8.dp), fontSize = 12.sp, color = Color(0xBFFFFFFF), fontWeight = FontWeight.Medium)
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Watch Now: real glass that bends the poster, with jelly physics.
                Row(Modifier.weight(1f).height(52.dp)
                    .jelly { pendingDetailPlay.value = m.id; onOpen(m) }
                    .liquidGlass(cardBackdrop, 26.dp, tint = Color(0x1FFFFFFF), level = 1f, blur = 2.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.PlayArrow, null, Modifier.size(22.dp), tint = Color.White)
                    Text("Watch Now", Modifier.padding(start = 6.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
                Box(Modifier.size(52.dp).jelly(onList).liquidGlass(cardBackdrop, 26.dp, tint = Color(0x1FFFFFFF), level = 0.6f, blur = 2.dp), Alignment.Center) {
                    Icon(if (inList) Icons.Default.Check else Icons.Default.Add, if (inList) "Remove from My List" else "Add to My List", Modifier.size(24.dp), tint = Color.White)
                }
            }
        }
        // Cards behind are darker.
        if (d != 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (d < 0) (-d * 0.55f).coerceAtMost(0.55f) else (d * 0.3f).coerceAtMost(0.62f))))
    }
}

/** The page colour taken from the front poster, as a soft gradient behind Home. */
@Composable
fun LiquidPageTint(modifier: Modifier = Modifier) {
    val t by Liquid.tint.collectAsState()
    val c by animateColorAsState(t, tween(900), label = "pageTint")
    Box(modifier.fillMaxSize().background(Brush.verticalGradient(0f to c, 0.55f to c.copy(alpha = 0.35f).compositeOverBlack(), 1f to Color(0xFF07070B))))
}

private fun Color.compositeOverBlack(): Color = Color(red * alpha, green * alpha, blue * alpha, 1f)

// ───────────────────────────── Island ─────────────────────────────

/** The Island at the top: hello when the app opens, then what is playing or the room you are in. */
@Composable
fun LiquidIsland(name: String, onMusic: () -> Unit, onRoom: () -> Unit, modifier: Modifier = Modifier) {
    val backdrop = LocalLiquidBackdrop.current
    val now by MusicPlayer.now.collectAsState()
    val room by Together.code.collectAsState()
    val roomTitle = Together.remote.collectAsState().value?.title
    var hello by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(3200); hello = false }
    val state = when {
        hello -> "hello"
        room != null -> "room"
        now.track != null -> "music"
        else -> "idle"
    }
    Box(modifier.fillMaxWidth().padding(top = 4.dp), Alignment.TopCenter) {
        AnimatedContent(state, transitionSpec = {
            (fadeIn(tween(220)) + scaleIn(spring(dampingRatio = 0.7f, stiffness = 380f), initialScale = 0.85f)) togetherWith
                (fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.9f))
        }, label = "island") { s ->
            val pill = Modifier.height(30.dp).clip(RoundedCornerShape(15.dp)).liquidGlass(backdrop, 15.dp, tint = Color(0xCC000000), level = 1f, blur = 4.dp)
            when (s) {
                "hello" -> Row(pill.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Hello, ${name.ifBlank { "there" }}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
                "room" -> Row(pill.clickable(onClick = onRoom).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Groups, null, Modifier.size(16.dp), tint = Color(0xFF7CFFB2))
                    Text("Room ${room.orEmpty()}" + (roomTitle?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), Modifier.padding(start = 7.dp).width(200.dp),
                        fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                "music" -> Row(pill.clickable(onClick = onMusic).padding(start = 5.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(now.track?.artworkURL, null, Modifier.size(26.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                    Text(now.track?.title.orEmpty(), Modifier.padding(start = 8.dp).width(170.dp), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                        color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(if (now.playing) Icons.Default.PlayArrow else Icons.Outlined.MusicNote, null, Modifier.size(16.dp), tint = Color(0xFFFF6B6B))
                }
                else -> Box(Modifier.size(width = 110.dp, height = 30.dp).clip(RoundedCornerShape(15.dp)).background(Color.Black))
            }
        }
    }
}

// ───────────────────────────── Chats ─────────────────────────────

/** The Chats tab: live rooms on top, then your chats with filters; a chat opens the existing chat screen. */
@Composable
fun LiquidChats(onOpenChat: (ChatInfo) -> Unit, onTogether: () -> Unit) {
    val chats by Social.chats.collectAsState()
    val room by Together.code.collectAsState()
    val roomTitle = Together.remote.collectAsState().value?.title
    var filter by remember { mutableStateOf("All") }
    LaunchedEffect(Unit) { runCatching { Social.refresh() } }
    val unread = remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    val last = remember { mutableStateOf<Map<String, SocialLine>>(emptyMap()) }
    LaunchedEffect(chats) {
        val u = HashMap<String, Int>(); val l = HashMap<String, SocialLine>()
        chats.forEach { c ->
            val lines = runCatching { Social.lines(c) }.getOrNull().orEmpty()
            u[c.id] = lines.count { !it.seen && it.from != Social.me }
            lines.maxByOrNull { it.at }?.let { l[c.id] = it }
        }
        unread.value = u; last.value = l
    }
    val shown = chats.filter { c ->
        when (filter) { "Unread" -> (unread.value[c.id] ?: 0) > 0; "Groups" -> c.group; "Rooms" -> false; else -> true }
    }.sortedByDescending { last.value[it.id]?.at ?: 0L }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 52.dp, bottom = 120.dp)) {
        item { Text("Chats", Modifier.padding(horizontal = 20.dp, vertical = 6.dp), fontSize = 30.sp, fontWeight = FontWeight.Black, color = Color.White) }
        item {
            LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("All", "Unread", "Groups", "Rooms")) { f ->
                    Text(f, Modifier.clip(RoundedCornerShape(50)).background(if (f == filter) Color.White else Color(0x1FFFFFFF)).clickable { filter = f }
                        .padding(horizontal = 14.dp, vertical = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (f == filter) Color.Black else Color.White)
                }
            }
        }
        if (room != null && (filter == "All" || filter == "Rooms")) item {
            Row(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Brush.horizontalGradient(listOf(Color(0x5534C759), Color(0x2234C759))))
                .clickable(onClick = onTogether).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFF34C759)))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Live room ${room.orEmpty()}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(roomTitle?.takeIf { it.isNotBlank() } ?: "Watching together now", fontSize = 12.sp, color = Color(0xB3FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("Join", Modifier.clip(RoundedCornerShape(50)).background(Color.White).padding(horizontal = 14.dp, vertical = 7.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.Black)
            }
        }
        if (filter == "Rooms" && room == null) item { Text("No live rooms right now.", Modifier.padding(20.dp), color = Color(0x99FFFFFF)) }
        if (shown.isEmpty() && filter != "Rooms") item {
            Column(Modifier.padding(20.dp)) {
                Text(if (chats.isEmpty()) "No chats yet." else "Nothing here.", color = Color(0xB3FFFFFF))
                Text("Start one from Watch together.", Modifier.padding(top = 10.dp).clip(RoundedCornerShape(50)).background(Color(0x1FFFFFFF)).clickable(onClick = onTogether)
                    .padding(horizontal = 14.dp, vertical = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
        items(shown, key = { it.id }) { c ->
            val l = last.value[c.id]
            val u = unread.value[c.id] ?: 0
            val title = if (c.group) c.name else c.members.filterKeys { it != Social.me }.values.firstOrNull() ?: c.name
            Row(Modifier.fillMaxWidth().clickable { onOpenChat(c) }.padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Initial(Person(c.members.keys.firstOrNull { it != Social.me } ?: c.id, title), 48)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val mine = l?.from == Social.me
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (mine) Text(if (l?.seen == true) "✓✓ " else "✓ ", fontSize = 13.sp, color = if (l?.seen == true) Color(0xFF53BDEB) else Color(0x99FFFFFF))
                        Text(when { l == null -> if (c.group) "${c.members.size} people" else "Say hello"; l.img -> "Photo"; else -> l.text },
                            fontSize = 13.sp, color = if (u > 0) Color.White else Color(0x99FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (u > 0) Box(Modifier.size(22.dp).clip(CircleShape).background(Color(0xFFE50914)), Alignment.Center) {
                    Text(if (u > 9) "9+" else "$u", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
    }
}

/** Chats tab with the chat itself on top; swipe from the left edge (or Back) to return to the list. */
@Composable
fun LiquidChatsTab(onTogether: () -> Unit) {
    var open by remember { mutableStateOf<ChatInfo?>(null) }
    Box(Modifier.fillMaxSize()) {
        LiquidChats(onOpenChat = { open = it }, onTogether = onTogether)
        open?.let { c ->
            androidx.activity.compose.BackHandler { open = null }
            val drag = remember(c.id) { Animatable(0f) }
            val scope = rememberCoroutineScope()
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = drag.value }.background(Color(0xFF0B0B10))
                .pointerInput(c.id) {
                    var fromEdge = false
                    detectHorizontalDragGestures(
                        onDragStart = { o -> fromEdge = o.x < 32.dp.toPx() },
                        onDragEnd = {
                            if (fromEdge && drag.value > size.width * 0.33f) scope.launch { drag.animateTo(size.width.toFloat(), spring(dampingRatio = 1f, stiffness = 500f)); open = null }
                            else scope.launch { drag.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 400f)) }
                        },
                    ) { ch, dx -> if (fromEdge) { ch.consume(); scope.launch { drag.snapTo((drag.value + dx).coerceAtLeast(0f)) } } }
                }) {
                ChatScreen(c) { open = null }
            }
        }
    }
}
