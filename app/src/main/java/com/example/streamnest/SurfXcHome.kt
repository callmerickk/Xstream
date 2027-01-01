package com.example.streamnest

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import com.example.streamnest.xconnect.XcCall
import com.example.streamnest.xconnect.XcChat
import com.example.streamnest.xconnect.XcStore
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/* 0.9.76: Xconnect's Chats, Calls, Rooms and You in Surf UI. */

private val Soft = Color(0xA6FFFFFF)

/** Pieces of a page come in one after another, only the first time it is there. */
@Composable
private fun Modifier.xcIn(i: Int, on: Boolean): Modifier {
    val a = remember { Animatable(if (on) 0f else 1f) }
    LaunchedEffect(Unit) { if (a.value < 1f) { delay(30L + i.coerceAtMost(10) * 38L); a.animateTo(1f, surfSpring(0.55f, 0.78f)) } }
    return graphicsLayer { val v = a.value; alpha = v.coerceIn(0f, 1f); translationY = (1f - v) * 28.dp.toPx(); val z = 0.96f + 0.04f * v; scaleX = z; scaleY = z }
}

/** Three little sticks that move while something plays. */
@Composable
internal fun XcSticks(modifier: Modifier = Modifier, colour: Color = Color.White) {
    val t = rememberInfiniteTransition(label = "sticks").animateFloat(0f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "s")
    Canvas(modifier.size(13.dp, 11.dp)) {
        val w = 2.6.dp.toPx(); val gap = (size.width - 3 * w) / 2
        for (i in 0..2) { val k = when (i) { 0 -> t.value; 1 -> 1f - t.value * 0.8f; else -> 0.3f + 0.6f * abs(t.value * 2 - 1f) }; val h = size.height * (0.28f + 0.72f * k.coerceIn(0f, 1f)); drawRoundRect(colour, Offset(i * (w + gap), size.height - h), Size(w, h), CornerRadius(w / 2)) }
    }
}

@Composable
internal fun XcHead(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(start = 20.dp, top = 20.dp, bottom = 10.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp, color = Color.White)

@Composable
internal fun XcChips(names: List<Pair<String, String>>, on: String, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEach { (k, label) ->
            val bg by animateColorAsState(if (k == on) Color.White else Color(0x17FFFFFF), tween(220), label = "chip")
            val fg by animateColorAsState(if (k == on) Color(0xFF141012) else Color.White, tween(220), label = "chipT")
            Box(Modifier.height(37.dp).xcPress { onPick(k) }.clip(CircleShape).background(bg).padding(horizontal = 16.dp), Alignment.Center) { Text(label, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = fg) }
        }
    }
}

// ───────────── Chats ─────────────

@Composable
internal fun SurfChats(
    store: XcStore, query: String, onQuery: (String) -> Unit, filter: String, onFilter: (String) -> Unit, archived: Boolean, onArchived: (Boolean) -> Unit,
    state: LazyListState, onExit: (() -> Unit)?, onNew: () -> Unit, onCalls: () -> Unit, onRooms: () -> Unit, onYou: () -> Unit, onOpen: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val chats by store.chats.collectAsState()
    val now by XcNow.list.collectAsState()
    val nowN by XcNow.changed.collectAsState()
    val fresh = remember(nowN) { !XcNow.asked(ctx) }
    val panels = LocalSurfPanels.current
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { XcNow.start(ctx); launch { delay(900); first = false }; while (true) { XcNow.tidy(); delay(60_000) } }
    var finding by remember { mutableStateOf(query.isNotEmpty()) }
    // 0.9.84 (C): choose several chats ("Select" in a chat's menu); then a tap adds or takes away.
    var chosen by remember { mutableStateOf<List<String>>(emptyList()) }
    var askDel by remember { mutableStateOf<List<String>>(emptyList()) }
    androidx.activity.compose.BackHandler(chosen.isNotEmpty()) { chosen = emptyList() }
    fun flip(id: String) { chosen = if (id in chosen) chosen - id else chosen + id }
    val stored = chats.filter { it.archived }
    val unread = chats.count { it.unread > 0 && !it.archived }
    val pinned = if (archived) emptyList() else chats.filter { it.pinned && !it.archived }.sortedByDescending { it.last?.at ?: 0L }.take(9)
    val shown = chats.filter { c ->
        val q = query.trim()
        c.archived == archived && (q.isEmpty() || c.name.contains(q, true) || c.last?.summary()?.contains(q, true) == true) && when (filter) { "Unread" -> c.unread > 0; "Groups" -> c.group; "Favourites" -> c.favourite; else -> true }
    }.sortedWith(compareByDescending<XcChat> { it.pinned && !archived }.thenByDescending { it.last?.at ?: 0L })
    val plain = !archived && !finding && query.isBlank()
    val rooms = rememberLiveRooms()
    val people = remember(chats) { chats.filter { !it.group }.associateBy { it.peer } }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val glow = pinned.firstOrNull()?.let { XcLights.of(it) } ?: XcSurf.mine
    fun fold() = if (state.firstVisibleItemIndex > 0) 1f else (state.firstVisibleItemScrollOffset / 190f).coerceIn(0f, 1f)

    Box(Modifier.fillMaxSize()) {
        // The light of the friend at the top, faint, only behind the head of the page.
        Box(Modifier.fillMaxWidth().height(420.dp).graphicsLayer { translationY = -fold() * 60.dp.toPx(); alpha = 1f - 0.5f * fold() }.drawBehind {
            drawRect(Brush.radialGradient(listOf(glow.copy(alpha = 0.42f), Color.Transparent), Offset(size.width * 0.08f, 0f), size.width * 0.85f))
            drawRect(Brush.radialGradient(listOf(XcSurf.mine.copy(alpha = 0.26f), Color.Transparent), Offset(size.width, -40f), size.width * 0.7f))
        })
        LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(top = top + 74.dp, bottom = 130.dp)) {
            item(key = "asks") { XcFriendAsks() }
            if (finding || query.isNotEmpty()) item(key = "find") {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { if (query.isEmpty()) runCatching { focus.requestFocus() } }
                Row(Modifier.animateItem().padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().xcIn(0, true).xcGlass(RoundedCornerShape(26.dp)).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Search, null, Modifier.size(21.dp), tint = Soft)
                    Box(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 15.dp)) {
                        if (query.isEmpty()) Text("Names and last messages", color = Soft, fontSize = 16.sp)
                        BasicTextField(query, { onQuery(it.take(60)) }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(XcSurf.mine))
                    }
                    Box(Modifier.size(42.dp).xcPress { onQuery(""); finding = false }, Alignment.Center) { Icon(Icons.Filled.Close, "Close search", Modifier.size(20.dp), tint = Color.White) }
                }
            }
            // ── Right now ──
            val live = if (plain) now.filter { !XcPriv.hiddenPeer(it.uid) } else emptyList()
            val ask = plain && fresh
            if (plain && (live.isNotEmpty() || rooms.isNotEmpty() || ask)) item(key = "now") {
                Column(Modifier.animateItem()) {
                    XcHead("Right now", Modifier.xcIn(0, first))
                    val rs = rememberLazyListState()
                    val lean = rememberRowLean(rs)
                    LazyRow(state = rs, contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), flingBehavior = rememberSnapFlingBehavior(rs)) {
                        val tilt = Modifier.graphicsLayer { rotationY = -6f * lean.value; cameraDistance = 16f * density }
                        items(live, key = { it.uid }) { e ->
                            NowCard(if (e.song) "https://i.ytimg.com/vi/${e.id}/hqdefault.jpg" else "https://images.metahub.space/background/medium/${e.id}/img", e.title, if (e.song) "${e.name} is listening" else "${e.name} is watching", e.song, if (e.song) Icons.Outlined.MusicNote else Icons.Outlined.ChatBubbleOutline,
                                XcLights.of(e.uid, connectColor(e.uid)), listOf(Triple(e.name, connectColor(e.uid), e.uid)), tilt.xcIn(1, first),
                                onIcon = { if (e.song) playSong(ctx, e.id, e.title, e.by) else people[e.uid]?.let { onOpen(it.id) } }) { people[e.uid]?.let { onOpen(it.id) } }
                        }
                        items(rooms.take(6), key = { "r" + it.code }) { r ->
                            NowCard(null, r.title.ifBlank { "A room" }, "${r.who} is waiting in a room", false, Icons.Filled.PlayArrow, XcSurf.mine, listOf(Triple(r.who, connectColor(r.who), "")), tilt.xcIn(2, first), onIcon = { r.join() }) { r.join() }
                        }
                        if (ask) item(key = "ask") {
                            Column(tilt.xcIn(2, first).size(258.dp, 132.dp).clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(listOf(XcSurf.deep(XcSurf.mine, 0.5f), Color(0xFF1D161B)))).border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(28.dp)).padding(16.dp)) {
                                Text("Show friends what you play?", fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                Text("Songs and films, while they play", Modifier.weight(1f), fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Soft)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.height(38.dp).xcPress { XcNow.setSharing(ctx, true); XcToast.show("On. You can change it in You") }.clip(CircleShape).background(Color.White).padding(horizontal = 18.dp), Alignment.Center) { Text("Yes", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFF141012)) }
                                    Box(Modifier.height(38.dp).xcPress { XcNow.setSharing(ctx, false) }.clip(CircleShape).background(Color(0x26FFFFFF)).padding(horizontal = 18.dp), Alignment.Center) { Text("No", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                                }
                            }
                        }
                    }
                }
            }
            // ── The faces you pinned ──
            if (plain && pinned.isNotEmpty()) item(key = "pins") {
                Column(Modifier.animateItem()) {
                    pinned.chunked(3).forEachIndexed { n, l ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = if (n == 0) 26.dp else 20.dp)) {
                            l.forEachIndexed { i, c -> PinFace(c, Modifier.weight(1f).xcIn(3 + i, first)) { onOpen(c.id) } }
                            repeat(3 - l.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            if (!archived) item(key = "chips") {
                XcChips(listOf("All" to "All", "Unread" to if (unread > 0) "Unread $unread" else "Unread", "Favourites" to "Favourites", "Groups" to "Groups"), filter, Modifier.animateItem().padding(top = 10.dp).xcIn(6, first)) { onFilter(it) }
            }
            if (!archived && stored.isNotEmpty() && filter == "All" && query.isBlank()) item(key = "stored") {
                Row(Modifier.animateItem().fillMaxWidth().xcIn(6, first).xcPress { onArchived(true) }.padding(horizontal = 18.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0x14FFFFFF)), Alignment.Center) { Icon(Icons.Outlined.Archive, null, Modifier.size(21.dp), tint = Color.White) }
                    Text("Archived", Modifier.weight(1f).padding(start = 14.dp), fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp, color = Color.White)
                    Text("${stored.size}", fontSize = 13.sp, color = Soft)
                }
            }
            if (shown.isEmpty()) item(key = "none") {
                Text(when { archived -> "No archived chats"; query.isNotBlank() -> "No chats match \"${query.trim()}\""; filter == "Unread" -> "All read"; filter == "Groups" -> "No groups yet"; filter == "Favourites" -> "No favourites yet. Hold a chat to add it."; else -> "No chats yet. Tap + to start one." },
                    Modifier.animateItem().fillMaxWidth().padding(36.dp), color = Soft, fontSize = 15.sp, textAlign = TextAlign.Center)
            }
            items(shown, key = { it.id }) { c ->
                Box(Modifier.animateItem(placementSpec = surfSpring(0.46f, 0.82f)).xcIn(7 + shown.indexOf(c), first).background(if (c.id in chosen) Color(0x2EE8323F) else Color.Transparent)) {
                    ChatRow(c, store, XcNow.of(now, c.peer), archived, onOpen = { if (chosen.isNotEmpty()) flip(c.id) else onOpen(c.id) }) { r ->
                        if (chosen.isNotEmpty()) { flip(c.id); return@ChatRow }
                        panels?.let { p -> p.places["xcRow"] = r
                            p.show("xcRow", 252.dp) {
                                SurfMenu(*listOfNotNull<Triple<ImageVector, String, () -> Unit>>(
                                    Triple(Icons.Outlined.CheckCircle, "Select") { chosen = listOf(c.id) },
                                    if (c.archived) null else Triple(Icons.Outlined.PushPin, if (c.pinned) "Unpin" else "Pin") { store.togglePin(c.id) },
                                    Triple(Icons.Outlined.StarOutline, if (c.favourite) "Remove from Favourites" else "Add to Favourites") { store.toggleFavourite(c.id) },
                                    Triple(Icons.AutoMirrored.Outlined.VolumeOff, if (c.muted) "Unmute" else "Mute") { store.toggleMute(c.id) },
                                    Triple(Icons.Outlined.Archive, if (c.archived) "Unarchive" else "Archive") { store.toggleArchive(c.id) },
                                ).toTypedArray(), panels = p)
                            } }
                    }
                    if (c.id in chosen) Box(Modifier.align(Alignment.CenterStart).padding(start = 52.dp, top = 24.dp).size(22.dp).clip(CircleShape).background(Color(0xFFE8323F)).border(2.dp, XcSurf.Night, CircleShape), Alignment.Center) { Icon(Icons.Filled.Check, "Chosen", Modifier.size(14.dp), tint = Color.White) }
                }
            }
        }
        // ── The head: large at the top, small once you scroll ──
        Box(Modifier.fillMaxWidth().drawBehind { val k = fold(); if (k > 0f) drawRect(Brush.verticalGradient(0f to XcSurf.Night.copy(alpha = 0.96f * k), 0.6f to XcSurf.Night.copy(alpha = 0.82f * k), 1f to Color.Transparent)) }.statusBarsPadding().padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 18.dp)) {
            Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.CenterVertically) {
                if (chosen.isNotEmpty()) {
                    val on = chats.filter { it.id in chosen }
                    XcGlassIcon(Icons.Filled.Close, "Stop choosing") { chosen = emptyList() }
                    Text("${chosen.size}", Modifier.weight(1f).padding(start = 12.dp), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    val allPinned = on.isNotEmpty() && on.all { it.pinned }
                    if (!archived) { XcGlassIcon(Icons.Outlined.PushPin, if (allPinned) "Unpin" else "Pin") { on.filter { it.pinned == allPinned }.forEach { store.togglePin(it.id) }; XcToast.show(if (allPinned) "Unpinned" else "Pinned"); chosen = emptyList() }; Spacer(Modifier.width(7.dp)) }
                    val allMuted = on.isNotEmpty() && on.all { it.muted }
                    XcGlassIcon(Icons.AutoMirrored.Outlined.VolumeOff, if (allMuted) "Unmute" else "Mute") { on.filter { it.muted == allMuted }.forEach { store.toggleMute(it.id) }; XcToast.show(if (allMuted) "Notifications on" else "Muted"); chosen = emptyList() }
                    Spacer(Modifier.width(7.dp))
                    XcGlassIcon(Icons.Outlined.DoneAll, "Mark as read") { on.forEach { store.markRead(it.id) }; XcToast.show("Marked as read"); chosen = emptyList() }
                    Spacer(Modifier.width(7.dp))
                    XcGlassIcon(Icons.Outlined.Archive, if (archived) "Unarchive" else "Archive") { on.forEach { store.toggleArchive(it.id) }; XcToast.show(if (archived) "Back in your chats" else "Archived"); chosen = emptyList() }
                    Spacer(Modifier.width(7.dp))
                    XcGlassIcon(Icons.Outlined.Delete, "Delete") { askDel = chosen }
                } else if (archived) { XcGlassIcon(Icons.AutoMirrored.Outlined.ArrowBack, "Back to chats") { onArchived(false) }; Spacer(Modifier.width(12.dp)); Text("Archived", Modifier.weight(1f), fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp, color = Color.White) }
                else {
                    Box(Modifier.weight(1f)) { Box(Modifier.graphicsLayer { val z = 1f - 0.24f * fold(); scaleX = z; scaleY = z; transformOrigin = TransformOrigin(0f, 0.5f) }) { XcBrand(31.sp) } }
                    com.example.streamnest.FriendHere("chat")
                    XcGlassIcon(Icons.Outlined.Search, "Search") { finding = !finding; if (!finding) onQuery("") }
                    Spacer(Modifier.width(9.dp))
                    XcGlassIcon(Icons.Filled.Add, "New", Modifier.surfSource(panels, "xcNew")) {
                        panels?.show("xcNew", 224.dp) { SurfMenu(Triple(Icons.Outlined.ChatBubbleOutline, "New chat", onNew), Triple(Icons.Outlined.Call, "New call", onCalls), Triple(Icons.Outlined.Groups, "New room", onRooms), Triple(Icons.Outlined.Edit, "Your profile", onYou), panels = panels) } ?: onNew()
                    }
                }
            }
        }
    }
    if (askDel.isNotEmpty()) {
        val n = askDel.size
        androidx.compose.material3.AlertDialog(onDismissRequest = { askDel = emptyList() }, containerColor = Color(0xFF241B21),
            title = { Text(if (n == 1) "Delete this chat?" else "Delete $n chats?", color = Color.White) },
            text = { Text("Only on this phone: ${if (n == 1) "the other side keeps it" else "the others keep theirs"}. A new message brings a chat back.", color = Soft) },
            confirmButton = { androidx.compose.material3.TextButton({ store.deleteChats(askDel); XcToast.show(if (n == 1) "Chat deleted on this phone" else "$n chats deleted on this phone"); askDel = emptyList(); chosen = emptyList() }) { Text("Delete", color = Color(0xFFFF6B6B)) } },
            dismissButton = { androidx.compose.material3.TextButton({ askDel = emptyList() }) { Text("Cancel", color = Color.White) } })
    }
}

internal fun playSong(ctx: android.content.Context, id: String, title: String, by: String) {
    MusicPlayer.init(ctx.applicationContext)
    MusicPlayer.playList(ctx, listOf(YtmItem(YtmKind.SONG, id, title, by, null)), 0, "Xconnect")
}

@Composable
private fun NowCard(art: String?, title: String, line: String, song: Boolean, icon: ImageVector, light: Color, faces: List<Triple<String, Long, String>>, modifier: Modifier, onIcon: () -> Unit, onClick: () -> Unit) {
    Box(modifier.size(216.dp, 132.dp).xcPress(onClick).clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(listOf(light, XcSurf.deep(light, 0.3f))))) {
        if (art != null) AsyncImage(art, null, Modifier.fillMaxSize().graphicsLayer { scaleX = if (song) 1.36f else 1f; scaleY = scaleX }, contentScale = ContentScale.Crop)
        else Icon(Icons.Outlined.Movie, null, Modifier.align(Alignment.Center).size(54.dp).graphicsLayer { alpha = 0.25f }, tint = Color.White)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x33000000), 0.4f to Color.Transparent, 1f to Color(0xD9000000))))
        Row(Modifier.padding(11.dp)) { faces.forEach { (n, c, u) -> Box(Modifier.size(34.dp).clip(CircleShape).background(Color.White).padding(2.dp)) { XcAvatar(n, Color(c), false, 30.dp, u) } } }
        if (song) XcSticks(Modifier.align(Alignment.TopEnd).padding(15.dp))
        Column(Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 60.dp, bottom = 12.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, fontSize = 12.5.sp, lineHeight = 16.sp, color = Color(0xD9FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(10.dp).size(40.dp).xcPress(onIcon).clip(CircleShape).background(Color.White), Alignment.Center) { Icon(icon, if (song) "Play it too" else "Open", Modifier.size(21.dp), tint = Color(0xFF141012)) }
    }
}

/** A pinned friend: a big face in its light, with the last words above it. */
@Composable
private fun PinFace(c: XcChat, modifier: Modifier, onClick: () -> Unit) {
    val light = XcLights.of(c)
    val key = "pin" + c.id
    DisposableEffect(key) { onDispose { XcFly.forget(key) } }
    Column(modifier.onGloballyPositioned { XcFly.rowAt(key, it) }.xcPress { XcFly.take(key, XcFly.Who(c.name, Color(c.color), if (c.group) "" else c.peer)); onClick() }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(92.dp), Alignment.Center) {
            Box(Modifier.requiredSize(124.dp).drawBehind { drawCircle(Brush.radialGradient(0.6f to light.copy(alpha = 0.40f), 1f to Color.Transparent)) })
            Box(Modifier.onGloballyPositioned { XcFly.faceAt(key, it) }) { XcAvatar(c.name, Color(c.color), c.online && !c.group, 92.dp, if (c.group) "" else c.peer) }
            val words = when { c.typing.isNotEmpty() -> ""; c.unread > 0 -> c.last?.summary()?.replace('\n', ' '); else -> null }
            androidx.compose.animation.AnimatedVisibility(words != null, Modifier.align(Alignment.TopCenter).offset(y = (-17).dp), enter = androidx.compose.animation.scaleIn(surfSpring(0.36f, 0.6f), 0.3f, TransformOrigin(0.5f, 1f)) + fadeIn(), exit = androidx.compose.animation.scaleOut(tween(140), 0.6f) + fadeOut(tween(140))) {
                val w = xcLast(words).orEmpty()
                Box(Modifier.widthIn(max = 116.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFFF7F1F4)).padding(horizontal = 11.dp, vertical = 6.dp)) {
                    if (w.isEmpty()) XcDots(Color(0xFF5B5156)) else Text(w, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF141012), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Text(c.name, Modifier.padding(top = 8.dp, start = 6.dp, end = 6.dp), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun XcDots(colour: Color, size: Dp = 6.dp) {
    val t = rememberInfiniteTransition(label = "dots").animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = androidx.compose.animation.core.LinearEasing)), label = "d")
    Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (i in 0..2) Box(Modifier.size(size).graphicsLayer { val p = ((t.value - i * 0.14f + 1f) % 1f); val k = if (p < 0.5f) kotlin.math.sin(p * 2 * Math.PI.toFloat()) else 0f; translationY = -4.dp.toPx() * k; alpha = 0.45f + 0.55f * k }.clip(CircleShape).background(colour))
    }
}

/** A chat: tap opens it, right pins it, left mutes it, hold for more, hold and move to take it along (to the title: private). */
@Composable
private fun ChatRow(c: XcChat, store: XcStore, now: XcNow.Entry?, archived: Boolean, onOpen: () -> Unit, onMenu: (Rect) -> Unit) {
    val light = XcLights.of(c)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val x = remember { Animatable(0f) }
    val press = remember { Animatable(0f) }
    var spot by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val open by rememberUpdatedState(onOpen); val menu by rememberUpdatedState(onMenu); val cur by rememberUpdatedState(c)
    DisposableEffect(c.id) { onDispose { XcFly.forget(c.id) } }
    fun go() { XcFly.take(c.id, XcFly.Who(c.name, Color(c.color), if (c.group) "" else c.peer)); open() }
    Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 1.dp).onGloballyPositioned { spot = it; XcFly.rowAt(c.id, it) }) {
        // What a swipe does shows behind the row.
        Row(Modifier.matchParentSize().graphicsLayer { alpha = (abs(x.value) / 24.dp.toPx()).coerceIn(0f, 1f) }.clip(RoundedCornerShape(26.dp)).drawBehind { drawRect(if (x.value >= 0f) XcSurf.deep(light, 0.7f) else Color(0xFF453A42)) }.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            @Composable fun side(icon: ImageVector, text: String, left: Boolean) = Row(Modifier.graphicsLayer { val k = ((if (left) x.value else -x.value) / 76.dp.toPx()).coerceIn(0f, 1f); alpha = k; val z = 0.6f + 0.4f * k; scaleX = z; scaleY = z }, verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(20.dp), tint = Color.White); Text("  $text", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Color.White) }
            if (archived) side(Icons.Outlined.Archive, "Unarchive", true) else side(Icons.Outlined.PushPin, if (c.pinned) "Unpin" else "Pin", true)
            Spacer(Modifier.weight(1f)); side(Icons.AutoMirrored.Outlined.VolumeOff, if (c.muted) "Unmute" else "Mute", false)
        }
        Row(
            Modifier.fillMaxWidth().graphicsLayer { translationX = x.value; val z = 1f - 0.025f * press.value; scaleX = z; scaleY = z; alpha = if (XcDrop.id == c.id) 0.3f else 1f }
                .clip(RoundedCornerShape(26.dp)).drawBehind { if (abs(x.value) > 0.5f) drawRect(XcSurf.Night); if (press.value > 0.01f) drawRect(Color.White.copy(alpha = 0.06f * press.value.coerceIn(0f, 1f))) }
                .semantics(mergeDescendants = true) { onClick("Open") { go(); true }; onLongClick("Options") { spot?.takeIf { it.isAttached }?.let { menu(it.boundsInRoot()) }; true } }
                .pointerInput(c.id) {
                    val slop = viewConfiguration.touchSlop; val hot = 78.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        scope.launch { press.animateTo(1f, surfSpring(0.2f)) }
                        fun up() { scope.launch { press.animateTo(0f, surfSpring(0.36f, 0.7f)) } }
                        var side = false; var left = false; var tapped = false
                        try { withTimeout(viewConfiguration.longPressTimeoutMillis) { while (true) {
                            val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: run { left = true; return@withTimeout }
                            if (ch.isConsumed) { left = true; return@withTimeout }
                            if (!ch.pressed) { ch.consume(); tapped = true; return@withTimeout }
                            val d = ch.position - down.position
                            if (abs(d.y) > slop && abs(d.y) >= abs(d.x)) { left = true; return@withTimeout }
                            if (abs(d.x) > slop) { ch.consume(); side = true; return@withTimeout }
                        } } } catch (_: PointerEventTimeoutCancellationException) {}
                        if (left) { up(); return@awaitEachGesture }
                        if (tapped) { up(); go(); return@awaitEachGesture }
                        if (side) {
                            up(); var sum = 0f; var on = false
                            while (true) {
                                val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) { ch.consume(); break }
                                sum += ch.position.x - ch.previousPosition.x; ch.consume()
                                val a = abs(sum); val v = if (a <= hot) a else hot + (a - hot) * 0.34f
                                val o = a > hot; if (o != on) { on = o; haptic.performHapticFeedback(if (o) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove) }
                                scope.launch { x.snapTo(if (sum < 0) -v else v) }
                            }
                            if (on) { val k = cur; if (sum > 0) { if (k.archived) store.toggleArchive(k.id) else { store.togglePin(k.id); XcToast.show(if (k.pinned) "Unpinned" else "Pinned to the top") } } else { store.toggleMute(k.id); XcToast.show(if (k.muted) "Notifications on" else "Muted") } }
                            scope.launch { x.animateTo(0f, surfSpring(0.44f, 0.72f)) }
                            return@awaitEachGesture
                        }
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        var moved = false
                        while (true) {
                            val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) { ch.consume(); break }
                            if (!moved && (ch.position - down.position).getDistance() > slop) { moved = true; val k = cur; XcDrop.start(k.id, k.name, k.color, if (k.group) "" else k.peer) }
                            if (moved) spot?.takeIf { it.isAttached }?.let { XcDrop.move(it.localToRoot(ch.position)) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
                            ch.consume()
                        }
                        up()
                        if (!moved) spot?.takeIf { it.isAttached }?.let { menu(it.boundsInRoot()) } else XcDrop.end()
                    }
                }.padding(horizontal = 9.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(56.dp).drawBehind { if (c.typing.isNotEmpty()) drawCircle(Brush.radialGradient(0.55f to light.copy(alpha = 0.6f), 1f to Color.Transparent, radius = size.width * 0.72f), size.width * 0.72f) }.onGloballyPositioned { XcFly.faceAt(c.id, it) }) {
                XcAvatar(c.name, Color(c.color), c.online, 56.dp, if (c.group) "" else c.peer) }
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.name, Modifier.weight(1f, fill = false), fontWeight = FontWeight.Bold, fontSize = 16.sp, letterSpacing = (-0.1).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White)
                    if (c.favourite) Text("  ★", fontSize = 11.sp, color = light)
                    if (c.muted) Icon(Icons.AutoMirrored.Outlined.VolumeOff, "Muted", Modifier.padding(start = 6.dp).size(14.dp), tint = Soft)
                    if (c.pinned && !archived) Icon(Icons.Outlined.PushPin, "Pinned", Modifier.padding(start = 5.dp).size(14.dp).graphicsLayer { rotationZ = 45f }, tint = Soft)
                }
                Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    val l = c.last
                    when {
                        c.typing.isNotEmpty() -> { Text(if (c.group) "${c.typing} is typing " else "typing ", fontSize = 14.sp, color = androidx.compose.ui.graphics.lerp(light, Color.White, 0.35f), maxLines = 1); XcDots(androidx.compose.ui.graphics.lerp(light, Color.White, 0.35f), 5.dp) }
                        now != null && c.unread == 0 -> { if (now.song) XcSticks(colour = androidx.compose.ui.graphics.lerp(light, Color.White, 0.35f)) else Icon(Icons.Outlined.Movie, null, Modifier.size(15.dp), tint = androidx.compose.ui.graphics.lerp(light, Color.White, 0.35f)); Text("  ${now.title}", fontSize = 14.sp, color = Color(0xCCFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        l == null -> Text(if (c.group) "Say hello to the group 👋" else "Say hello 👋", fontSize = 14.sp, color = Soft, maxLines = 1)
                        else -> {
                            if (l.mine) { Ticks(l.tick, 13); Spacer(Modifier.width(5.dp)) }
                            Text((when { c.group && l.mine -> "You: "; c.group -> "${l.fromName}: "; else -> "" }) + l.summary().replace('\n', ' '), fontSize = 14.sp, color = if (c.unread > 0) Color(0xE6FFFFFF) else Soft, fontWeight = if (c.unread > 0) FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Column(Modifier.padding(start = 10.dp), horizontalAlignment = Alignment.End) {
                Text(c.last?.let { xcListTime(it.at) } ?: "", fontSize = 12.sp, color = Soft)
                if (c.unread > 0) {
                    val pop = remember(c.unread) { Animatable(0.4f) }
                    LaunchedEffect(c.unread) { pop.animateTo(1f, surfSpring(0.34f, 0.5f)) }
                    Box(Modifier.padding(top = 6.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.defaultMinSize(minWidth = 22.dp).height(22.dp).clip(CircleShape).background(if (c.muted) Color(0xFF6B6168) else XcSurf.deep(light, 0.8f)).padding(horizontal = 7.dp), Alignment.Center) { Text("${c.unread}", fontSize = 11.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                } else Spacer(Modifier.height(20.dp))
            }
        }
    }
}

// ───────────── Calls: big faces ─────────────

@Composable
internal fun SurfCallFaces(calls: List<XcCall>, onCall: (XcCall) -> Unit) {
    val who = remember(calls) { calls.filter { it.peer.isNotBlank() }.distinctBy { it.peer }.take(10) }
    if (who.isEmpty()) return
    val rs = rememberLazyListState(); val lean = rememberRowLean(rs)
    LazyRow(Modifier.padding(top = 6.dp, bottom = 6.dp), state = rs, contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), flingBehavior = rememberSnapFlingBehavior(rs)) {
        items(who, key = { it.peer }) { c ->
            val light = XcLights.of(c.peer, c.color)
            Box(Modifier.xcIn(who.indexOf(c), true).graphicsLayer { rotationY = -7f * lean.value; cameraDistance = 16f * density }.size(118.dp, 158.dp).xcPress { onCall(c) }.clip(RoundedCornerShape(30.dp)).background(Brush.linearGradient(listOf(light, XcSurf.deep(light, 0.35f))))) {
                Text(c.name.take(1), Modifier.align(Alignment.Center).padding(bottom = 26.dp), fontSize = 52.sp, fontWeight = FontWeight.Black, color = Color(0x59FFFFFF))
                XcFace(c.peer)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xCC000000))))
                Text(c.name, Modifier.align(Alignment.BottomStart).padding(start = 13.dp, bottom = 15.dp, end = 50.dp), fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.align(Alignment.BottomEnd).padding(9.dp).size(36.dp).clip(CircleShape).background(Color.White), Alignment.Center) { Icon(if (c.video) Icons.Outlined.Videocam else Icons.Outlined.Call, "Call ${c.name}", Modifier.size(19.dp), tint = Color(0xFF141012)) }
            }
        }
    }
}

// ───────────── Rooms ─────────────

@Composable
internal fun SurfRooms(onTogether: () -> Unit, onJoin: () -> Unit) {
    val mine by Together.code.collectAsState()
    val music by ListenRoom.isMusicRoom.collectAsState()
    val remote by Together.remote.collectAsState()
    val members by Together.members.collectAsState()
    val rooms = rememberLiveRooms(onJoin)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 130.dp)) {
        item { TopBar("Rooms", brand = false) {} }
        if (mine != null) item(key = "mine") {
            val names = remember(members) { listOf(Social.myName to Social.me) + members.entries.filter { it.key != Social.me }.map { it.value.name to it.key } }
            Cinema(remote?.title?.takeIf { it.isNotBlank() } ?: if (music) "Listen together" else "Watch together", "You're in this room, code $mine", remote?.image, music, XcSurf.mine, names, "Open", Modifier.xcIn(0, true), onTogether)
        }
        items(rooms, key = { it.code }) { r -> Cinema(r.title.ifBlank { "A room" }, (if (r.planned) "Plan by ${r.who}, " else "${r.who} rang you, ") + xcListTime(r.at), r.image, false, XcLights.of("", connectColor(r.who)), listOf(r.who to ""), "Join", Modifier.animateItem().xcIn(1, true)) { r.join() } }
        item(key = "start") {
            XcHead(if (mine == null && rooms.isEmpty()) "Start a room" else "Start another", Modifier.xcIn(2, true))
            Row(Modifier.padding(horizontal = 16.dp).xcIn(3, true), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                @Composable fun big(t: String, l: String, i: ImageVector, a: Color) = Column(Modifier.weight(1f).height(142.dp).xcPress(onTogether).clip(RoundedCornerShape(30.dp)).background(Brush.linearGradient(listOf(XcSurf.deep(a, 0.62f), Color(0xFF1D161B)))).border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(30.dp)).padding(16.dp)) {
                    Icon(i, null, Modifier.size(30.dp), tint = Color.White); Spacer(Modifier.weight(1f)); Text(t, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, color = Color.White); Text(l, fontSize = 12.5.sp, color = Soft) }
                big("Watch together", "Films and series", Icons.Outlined.Movie, XcSurf.mine); big("Listen together", "One queue for all", Icons.Outlined.Headphones, Color(0xFF2F73C9))
            }
            if (rooms.isEmpty() && mine == null) Text("When a friend rings you or a watch plan starts, their room shows here.", Modifier.padding(horizontal = 22.dp, vertical = 18.dp), fontSize = 14.sp, color = Soft)
        }
    }
}

/** A room: a small cinema in the light of what plays, with everyone in their seats. */
@Composable
private fun Cinema(title: String, line: String, art: String?, music: Boolean, light: Color, seats: List<Pair<String, String>>, button: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 7.dp).fillMaxWidth().xcPress(onClick).clip(RoundedCornerShape(34.dp)).background(Color(0xFF120D12)).drawBehind { drawRect(Brush.radialGradient(listOf(light.copy(alpha = 0.55f), Color.Transparent), Offset(size.width / 2, size.height * 0.22f), size.width * 0.8f)) }.border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(34.dp)).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(158.dp).shadow(18.dp, RoundedCornerShape(22.dp), ambientColor = light, spotColor = light).clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(XcSurf.deep(light, 0.7f), Color(0xFF17121C)))), Alignment.Center) {
            Icon(if (music) Icons.Outlined.Headphones else Icons.Outlined.Movie, null, Modifier.size(50.dp), tint = Color(0x66FFFFFF))
            if (!art.isNullOrBlank()) AsyncImage(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            seats.take(5).forEachIndexed { i, (n, u) ->
                val sit = remember(u, n) { Animatable(0f) }; LaunchedEffect(Unit) { delay(180L + i * 70L); sit.animateTo(1f, surfSpring(0.5f, 0.62f)) }
                Box(Modifier.graphicsLayer { translationY = (1f - sit.value) * 60.dp.toPx(); alpha = sit.value.coerceIn(0f, 1f) }.size(52.dp).clip(CircleShape).background(Color(0xFF120D12)).padding(3.dp)) { XcAvatar(n.ifBlank { "Friend" }, Color(connectColor(u.ifBlank { n })), false, 46.dp, u) }
            }
            repeat((4 - seats.size).coerceAtLeast(0)) { Box(Modifier.size(52.dp).padding(3.dp).drawBehind { drawCircle(Color(0x59FFFFFF), size.minDimension / 2 - 1.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(1.6.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))) }) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(line, fontSize = 13.sp, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Box(Modifier.padding(start = 10.dp).height(42.dp).clip(CircleShape).background(Color.White).padding(horizontal = 20.dp), Alignment.Center) { Text(button, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF141012)) }
        }
    }
}

// ───────────── You ─────────────

/** Your card: it tilts under the finger and springs back. */
@Composable
internal fun SurfCard(name: String, nick: String?, email: String?, onNick: () -> Unit) {
    val x = remember { Animatable(0f) }; val scope = rememberCoroutineScope()
    val c by animateColorAsState(XcSurf.mine, tween(500), label = "mine")
    Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().height(196.dp).xcIn(0, true)
        .pointerInput(Unit) { detectHorizontalDragGestures(onDragEnd = { scope.launch { x.animateTo(0f, surfSpring(0.6f, 0.45f)) } }, onDragCancel = { scope.launch { x.animateTo(0f, surfSpring(0.6f, 0.45f)) } }) { ch, dx -> ch.consume(); scope.launch { x.snapTo((x.value + dx / 14f).coerceIn(-22f, 22f)) } } }
        .graphicsLayer { rotationY = x.value; cameraDistance = 14f * density }.clip(RoundedCornerShape(34.dp)).drawBehind {
            drawRect(Brush.linearGradient(listOf(XcSurf.deep(c, 0.62f), Color(0xFF1A1219), XcSurf.deep(c, 0.34f)), Offset.Zero, Offset(size.width, size.height)))
            val s = size.width * (0.72f + x.value / 26f); drawRect(Brush.linearGradient(0f to Color.Transparent, 0.5f to Color(0x2EFFFFFF), 1f to Color.Transparent, start = Offset(s - 130f, 0f), end = Offset(s + 130f, 60f)))
        }.border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(34.dp)).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            XcAvatar(name, Color(connectColor(Social.me)), false, 76.dp, Social.me)
            Column(Modifier.padding(start = 16.dp)) {
                Text(name, fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                nick?.let { Text(if (it.isBlank()) "Set your username" else "@$it", Modifier.xcPress(onNick).padding(vertical = 4.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xE6FFFFFF)) }
            }
        }
        Text(email.orEmpty(), Modifier.align(Alignment.BottomStart), fontSize = 13.sp, color = Color(0xB3FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!nick.isNullOrBlank()) Box(Modifier.align(Alignment.BottomEnd).size(38.dp).xcPress(onNick).clip(CircleShape).background(Color(0x26FFFFFF)), Alignment.Center) { Icon(Icons.Outlined.Edit, "Change your username", Modifier.size(18.dp), tint = Color.White) }
    }
}

@Composable
internal fun SurfLights() {
    val ctx = LocalContext.current
    XcHead("Your light")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        XcSurf.lights.forEach { l ->
            val on = l == XcSurf.mine
            val k by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else 0f, surfSpring(0.36f, 0.55f), label = "light")
            Box(Modifier.size(46.dp).xcPress { XcSurf.light(ctx, l) }.drawBehind { drawCircle(Color.White, size.minDimension / 2, alpha = k.coerceIn(0f, 1f)); drawCircle(XcSurf.Night, size.minDimension / 2 - 2.4.dp.toPx() * k); drawCircle(l, size.minDimension / 2 * (1f - 0.12f * k)) })
        }
    }
}
