package com.example.streamnest

// The film player in Surf UI: Episodes as a compact panel that grows out of its button, and Watch together in the same look as
// the bar and the other panels. The old look of both stays for every other theme (PlayerScreen.kt, WtSplit.kt).

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

private val Dim = Color(0xFFBDB4B8)
private val Live = Color(0xFF3CCF7A)

/** A row's way in: rises and fades, one after another. */
@Composable
private fun Modifier.risen(i: Int): Modifier {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(i.coerceIn(0, 7) * 40L); a.animateTo(1f, surfSpring(0.46f, 0.84f)) }
    return graphicsLayer { alpha = a.value.coerceIn(0f, 1f); translationY = (1f - a.value) * 20.dp.toPx() }
}

// ───────────── Episodes ─────────────

@Composable
internal fun SurfEpisodes(open: Boolean, from: Rect?, episodes: List<Video>, currentId: String, showName: String, watched: (String) -> Float?, onClose: () -> Unit, onPick: (Video) -> Unit) {
    SurfPop(open, from, 430.dp, onClose, maxHeight = 420.dp) {
        val seasons = remember(episodes) { episodes.mapNotNull { it.season }.distinct().sorted() }
        val mine = episodes.firstOrNull { it.id == currentId }?.season ?: seasons.firstOrNull() ?: 1
        var season by remember(mine) { mutableIntStateOf(mine) }
        Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
            Row(Modifier.padding(start = 20.dp, end = 20.dp), verticalAlignment = Alignment.Bottom) {
                Text("Episodes", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Color.White, letterSpacing = (-0.3).sp)
                Text(showName, Modifier.weight(1f).padding(start = 9.dp, bottom = 1.dp), fontSize = 12.5.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (seasons.size > 1) {
                val row = rememberLazyListState((seasons.indexOf(season) - 1).coerceAtLeast(0))
                LazyRow(Modifier.padding(top = 12.dp), row, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(seasons) { s ->
                        val on = s == season
                        Box(Modifier.height(34.dp).press(0.92f) { season = s }.clip(CircleShape).background(if (on) Color.White else Color(0x1AFFFFFF)).padding(horizontal = 15.dp), Alignment.Center) {
                            Text("Season $s", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (on) Color(0xFF141012) else Color(0xFFE2DEE0))
                        }
                    }
                }
            }
            AnimatedContent(season, transitionSpec = {
                val way = if (targetState > initialState) 1 else -1
                (slideInHorizontally(surfSpring(0.40f, 0.9f)) { way * it / 4 } + fadeIn(tween(200, 40))) togetherWith (slideOutHorizontally(surfSpring(0.40f)) { -way * it / 4 } + fadeOut(tween(130)))
            }, label = "season") { s ->
                val list = remember(episodes, s) { episodes.filter { it.season == s } }
                val at = list.indexOfFirst { it.id == currentId }
                val state = rememberLazyListState((at - 1).coerceAtLeast(0))
                LazyColumn(Modifier.heightIn(max = 330.dp), state, contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 46.dp)) {
                    itemsIndexed(list, key = { _, e -> e.id }) { i, ep ->
                        val now = ep.id == currentId
                        val seen = watched(ep.id)?.takeIf { it > 0.01f }
                        Row(Modifier.fillMaxWidth().risen(i - (at - 1).coerceAtLeast(0)).press(0.97f) { onPick(ep) }.clip(RoundedCornerShape(20.dp)).background(if (now) Color(0x1FFFFFFF) else Color.Transparent).padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(118.dp, 67.dp).clip(RoundedCornerShape(15.dp)).background(Color(0xFF2B2226))) {
                                AsyncImage(ep.thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                if (now) Box(Modifier.fillMaxSize().background(Color(0x73000000)), Alignment.Center) { Icon(Icons.Default.GraphicEq, "Playing", Modifier.size(24.dp), tint = Color.White) }
                                if (seen != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(7.dp).height(3.dp).clip(CircleShape).background(Color(0x59FFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(seen).clip(CircleShape).background(XpRed)) }
                            }
                            Column(Modifier.weight(1f).padding(start = 12.dp, end = 6.dp)) {
                                Text("${ep.episode ?: i + 1}. ${ep.title ?: ep.name ?: "Episode ${ep.episode}"}", fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val note = when { now -> "Playing now"; seen == null -> null; seen >= 0.95f -> "Watched"; else -> "${(seen * 100).toInt()}% watched" }
                                Text(note ?: (ep.overview ?: ep.description).orEmpty(), Modifier.padding(top = 2.dp), fontSize = 12.sp, lineHeight = 15.5.sp, color = if (now) Color(0xFFFF8A80) else Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ───────────── Watch together ─────────────

/** The room beside the film: People · Chat · Queue and the reactions, in the bar's own dark glass. */
@Composable
internal fun SurfRoomPanel(land: Boolean, queue: List<WtQueueEntry>, onClose: () -> Unit) {
    val ctx = LocalContext.current
    remember { WtEmoji.init(ctx) }
    val code by Together.code.collectAsState()
    val unread by Together.unread.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    DisposableEffect(tab) {
        if (tab == 1) { Together.chatOpen = true; Together.unread.value = 0 }
        onDispose { if (tab == 1) Together.chatOpen = false }
    }
    LaunchedEffect(tab, unread) { if (tab == 1 && unread > 0) Together.unread.value = 0 }
    val shape = RoundedCornerShape(30.dp)
    Column(Modifier.fillMaxSize().then(if (land) Modifier.padding(start = 4.dp, top = 8.dp, end = 8.dp, bottom = 8.dp) else Modifier.navigationBarsPadding().padding(8.dp))
        .clip(shape).background(Color(0xFF1B1417)).border(1.dp, Brush.verticalGradient(listOf(Color(0x59FFFFFF), Color(0x1AFFFFFF))), shape)
        .pointerInput(Unit) { detectTapGestures { } }.padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text("Watch together", fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, color = Color.White, letterSpacing = (-0.3).sp, maxLines = 1)
                Text(code?.let { "Room $it" } ?: "Room", fontSize = 12.sp, lineHeight = 16.sp, color = Dim)
            }
            code?.let { c -> Box(Modifier.height(36.dp).press(0.92f) { Invites.shareNow(ctx, c, Together.remote.value?.title.orEmpty()) }.clip(CircleShape).background(Color.White).padding(horizontal = 16.dp), Alignment.Center) { Text("Invite", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF141012)) } }
            Box(Modifier.padding(start = 8.dp).size(36.dp).press(0.86f, onClose).clip(CircleShape).background(Color(0x1FFFFFFF)), Alignment.Center) { Icon(Icons.Default.Close, "Close the room panel", Modifier.size(19.dp), tint = Color.White) }
        }
        Box(Modifier.padding(top = 11.dp, bottom = 9.dp)) { SurfTabs(listOf("People", if (unread > 0 && tab != 1) "Chat · ${if (unread > 9) "9+" else "$unread"}" else "Chat", "Queue"), tab) { tab = it } }
        AnimatedContent(tab, Modifier.weight(1f).fillMaxWidth(), transitionSpec = {
            val way = if (targetState > initialState) 1 else -1
            (slideInHorizontally(surfSpring(0.40f, 0.9f)) { way * it / 4 } + fadeIn(tween(200, 40))) togetherWith (slideOutHorizontally(surfSpring(0.40f)) { -way * it / 4 } + fadeOut(tween(130)))
        }, label = "roomTab") { t -> when (t) { 0 -> People(); 1 -> Chat(); else -> Queue(queue) } }
        val favs by WtEmoji.favs.collectAsState()
        Row(Modifier.fillMaxWidth().padding(top = 9.dp).clip(CircleShape).background(Color(0x14FFFFFF)).horizontalScroll(rememberScrollState()).padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            favs.ifEmpty { QuickEmoji }.forEach { e -> Box(Modifier.size(42.dp).press(1.28f) { Together.react(e); WtEmoji.note(e) }, Alignment.Center) { Text(e, fontSize = 21.sp) } }
        }
    }
}

@Composable
private fun Switch(icon: ImageVector, label: String, on: Boolean, modifier: Modifier, go: () -> Unit) {
    val k by animateFloatAsState(if (on) 1f else 0f, surfSpring(0.3f, 0.8f), label = "switch")
    val ink = androidx.compose.ui.graphics.lerp(Color.White, Color(0xFF141012), k.coerceIn(0f, 1f))
    Row(modifier.height(42.dp).press(0.94f, go).clip(CircleShape).background(androidx.compose.ui.graphics.lerp(Color(0x1AFFFFFF), Color.White, k.coerceIn(0f, 1f))), Arrangement.Center, Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = ink); Text(label, Modifier.padding(start = 7.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
    }
}

@Composable
private fun People() {
    val ctx = LocalContext.current
    val mem by Together.members.collectAsState(); val muted by Call.peerMuted.collectAsState(); val talking by Call.talking.collectAsState()
    val mic by Call.micOn.collectAsState(); val cam by Call.camOn.collectAsState()
    var askFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { Call.init(ctx) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        val what = askFor; askFor = null
        if (ok) { if (what == "mic") Call.setMic(true) else if (what == "cam") Call.setCam(true) }
        else Snack.show("${if (what == "mic") "Microphone" else "Camera"} is off for ${Brand.NAME}. Allow it in the app's settings › Permissions.", millis = 5000)
    }
    fun want(kind: String, on: Boolean) {
        val perm = if (kind == "mic") android.Manifest.permission.RECORD_AUDIO else android.Manifest.permission.CAMERA
        if (on && androidx.core.content.ContextCompat.checkSelfPermission(ctx, perm) != android.content.pm.PackageManager.PERMISSION_GRANTED) { askFor = kind; ask.launch(perm); return }
        if (kind == "mic") Call.setMic(on) else Call.setCam(on)
    }
    val now = Together.serverNow()
    val here = mem.filter { (uid, m) -> now - m.seen < 40_000 && Social.visible(uid) }.entries.sortedBy { if (it.key == Together.me) 0 else 1 }
    val hidden = mem.count { (uid, m) -> now - m.seen < 40_000 && !Social.visible(uid) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
            Switch(if (mic) Icons.Filled.Mic else Icons.Filled.MicOff, "Mic", mic, Modifier.weight(1f)) { want("mic", !mic) }
            Switch(if (cam) Icons.Filled.Videocam else Icons.Filled.VideocamOff, "Camera", cam, Modifier.weight(1f)) { want("cam", !cam) }
            Switch(Icons.Filled.PanTool, "Hand", false, Modifier.weight(1f)) { Together.raiseHand() }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            itemsIndexed(here, key = { _, e -> e.key }) { i, (uid, m) ->
                val mine = uid == Together.me; val talk = uid in talking; val name = if (mine) "You" else m.name.ifBlank { "Guest" }
                Row(Modifier.fillMaxWidth().risen(i).padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val glow by animateFloatAsState(if (talk) 1f else 0f, surfSpring(0.3f, 0.7f), label = "talk")
                    Box(Modifier.size(42.dp).border(2.5.dp, Live.copy(alpha = glow.coerceIn(0f, 1f)), CircleShape).padding(3.dp).clip(CircleShape).background(Color(0xFF3A2D33)), Alignment.Center) { Text(name.take(1).uppercase(), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                    Column(Modifier.weight(1f).padding(start = 11.dp)) {
                        Text(name, fontSize = 14.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(when { talk -> "Talking"; m.hand > 0 && now - m.hand < 60_000 -> "Raised a hand ✋"; Together.remote.value?.host == uid -> "Host"; else -> "Watching" }, fontSize = 12.sp, lineHeight = 15.sp, color = if (talk) Live else Dim)
                    }
                    Icon(if (m.mic) Icons.Filled.Mic else Icons.Filled.MicOff, if (m.mic) "Mic on" else "Mic off", Modifier.size(18.dp), tint = if (m.mic) Color.White else Color(0x80FFFFFF))
                    if (m.cam) Icon(Icons.Filled.Videocam, "Camera on", Modifier.padding(start = 9.dp).size(18.dp), tint = Color.White)
                    if (!mine) { val mu = uid in muted; XpRoundIcon(if (mu) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, if (mu) "Hear $name" else "Mute $name", 20.dp, if (mu) Color(0xFFFF8A80) else Color.White) { Call.setPeerMuted(uid, !mu) } }
                }
            }
            if (hidden > 0) item { Text("+$hidden more in the room", Modifier.padding(6.dp), fontSize = 12.sp, color = Dim) }
            if (here.size <= 1) item { Text("Waiting for friends. Tap Invite to share the room.", Modifier.padding(6.dp), fontSize = 13.sp, lineHeight = 18.sp, color = Dim) }
        }
    }
}

@Composable
private fun Chat() {
    val ctx = LocalContext.current
    val msgs by Together.chat.collectAsState()
    var text by remember { mutableStateOf("") }
    val shown = msgs.filter { Social.approved(it.by) }
    val list = rememberLazyListState()
    LaunchedEffect(shown.size) { if (shown.isNotEmpty()) { delay(40); list.animateScrollToItem(shown.size - 1) } }
    DisposableEffect(Unit) {
        val w = generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()?.window
        w?.let { KeyFit.hold(it) }; onDispose { w?.let { KeyFit.free(it) } }
    }
    fun send() { val t = text.trim(); if (t.isNotEmpty()) { Together.say(t); text = "" } }
    Column(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, contentPadding = PaddingValues(vertical = 4.dp)) {
            if (shown.isEmpty()) item { Text("No messages yet. Say hi 👋", Modifier.padding(6.dp), fontSize = 13.sp, color = Dim) }
            items(shown.size) { i ->
                val m = shown[i]; val mine = m.by == Together.me; val first = i == 0 || shown[i - 1].by != m.by
                val a = remember { Animatable(0f) }; LaunchedEffect(Unit) { a.animateTo(1f, surfSpring(0.40f, 0.72f)) }
                Column(Modifier.fillMaxWidth().padding(top = if (first) 9.dp else 3.dp).graphicsLayer { alpha = a.value.coerceIn(0f, 1f); val s = 0.8f + 0.2f * a.value; scaleX = s; scaleY = s; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (mine) 1f else 0f, 1f) }, horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                    if (!mine && first) Text(m.name.ifBlank { "Friend" }, Modifier.padding(start = 12.dp, bottom = 2.dp), fontSize = 11.5.sp, color = Color(0xFFFF9AA1), fontWeight = FontWeight.Bold)
                    Text(m.text, Modifier.widthIn(max = 260.dp).clip(RoundedCornerShape(20.dp, 20.dp, if (mine) 7.dp else 20.dp, if (mine) 20.dp else 7.dp)).background(if (mine) SolidColor(Color(0xFFB9121B)) else SolidColor(Color(0x24FFFFFF))).padding(horizontal = 13.dp, vertical = 8.dp), fontSize = 14.sp, lineHeight = 18.sp, color = Color.White)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(44.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).padding(horizontal = 17.dp), Alignment.CenterStart) {
                if (text.isEmpty()) Text("Message", color = Dim, fontSize = 14.sp)
                BasicTextField(text, { text = it.take(500) }, singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 14.sp), cursorBrush = SolidColor(XpRed), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }), modifier = Modifier.fillMaxWidth())
            }
            val k by animateFloatAsState(if (text.isBlank()) 0.86f else 1f, surfSpring(0.3f, 0.6f), label = "send")
            Box(Modifier.padding(start = 8.dp).size(44.dp).graphicsLayer { scaleX = k; scaleY = k; alpha = if (text.isBlank()) 0.55f else 1f }.press(0.86f) { send() }.clip(CircleShape).background(XpPlay), Alignment.Center) { Icon(Icons.AutoMirrored.Filled.Send, "Send", Modifier.size(20.dp), tint = Color.White) }
        }
    }
}

@Composable
private fun Queue(queue: List<WtQueueEntry>) {
    LazyColumn(Modifier.fillMaxSize()) {
        if (queue.isEmpty()) item { Text("Nothing queued. The host picks what plays next.", Modifier.padding(6.dp), fontSize = 13.sp, color = Dim) }
        items(queue.size) { i ->
            val q = queue[i]
            Row(Modifier.fillMaxWidth().risen(i).then(if (q.onPlay != null) Modifier.press(0.97f) { q.onPlay.invoke() } else Modifier).clip(RoundedCornerShape(20.dp)).background(if (q.now) Color(0x1FFFFFFF) else Color.Transparent).padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(92.dp, 52.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF2B2226))) { if (q.image != null) AsyncImage(q.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop); if (q.now) Icon(Icons.Default.GraphicEq, null, Modifier.align(Alignment.Center).size(22.dp), tint = Color.White) }
                Column(Modifier.weight(1f).padding(start = 11.dp)) {
                    Text(q.title, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (q.now) "Playing now" else q.line.ifBlank { "Up next" }, fontSize = 12.sp, lineHeight = 16.sp, color = if (q.now) Color(0xFFFF8A80) else Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (q.onPlay != null) Icon(Icons.Default.PlayArrow, "Play", Modifier.padding(end = 6.dp).size(24.dp), tint = Color.White)
            }
        }
    }
}
