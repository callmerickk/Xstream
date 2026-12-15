package com.example.streamnest

import android.content.Context
import android.content.pm.ActivityInfo
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/*
 * Batch 2 B1 (Liquid glass theme only): Watch together inside the video player as a split screen.
 * Landscape: the video on the left (~65 %) and the room panel on the right (~35 %). Portrait: the video on top and the
 * panel below. The panel has People · Chat · Queue and a reactions row, on the Up next tray's smoky glass, and slides in
 * from the right with a spring. A button on the player turns split on or off (remembered on this phone). Other themes
 * keep the overlays over the video, exactly as before.
 */

/** Split on / off, kept on this phone. */
object WtSplit {
    val on = MutableStateFlow(true)
    private var sp: android.content.SharedPreferences? = null
    fun init(ctx: Context) {
        if (sp != null) return
        val p = ctx.applicationContext.getSharedPreferences("wtSplit", Context.MODE_PRIVATE); sp = p
        on.value = p.getBoolean("on", true)
    }
    fun set(v: Boolean) { on.value = v; sp?.edit()?.putBoolean("on", v)?.apply() }
}

/** One row of the Queue tab: what plays now and next ([onPlay] null = shown only). */
data class WtQueueEntry(val title: String, val line: String, val image: String?, val now: Boolean, val onPlay: (() -> Unit)? = null)

/**
 * Lays the player and the room panel out. The player is always the same child (only its size changes), so the video
 * view is never rebuilt when split turns on or off. [show] false = the player fills the screen, as before.
 */
@Composable
fun WtSplitHost(show: Boolean, panel: @Composable (land: Boolean) -> Unit, player: @Composable (Modifier) -> Unit) {
    val prog = remember { Animatable(if (show) 1f else 0f) }
    LaunchedEffect(show) { prog.animateTo(if (show) 1f else 0f, spring(dampingRatio = 0.82f, stiffness = 320f)) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val land = maxWidth >= maxHeight
        val p = prog.value.coerceIn(0f, 1.05f)
        val videoH: Dp = if (land) maxHeight else (maxWidth * 9f / 16f).coerceAtMost(maxHeight * 0.45f)
        val playerMod = when {
            p <= 0f -> Modifier.fillMaxSize()
            land -> Modifier.fillMaxHeight().width(lerp(maxWidth, maxWidth * 0.65f, p.coerceAtMost(1f)))
            else -> Modifier.fillMaxWidth().height(lerp(maxHeight, videoH, p.coerceAtMost(1f)))
        }
        player(playerMod)
        if (p > 0.001f) {
            val m = if (land) Modifier.align(Alignment.TopEnd).width(maxWidth * 0.35f).fillMaxHeight()
                    else Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(maxHeight - videoH)
            // Slides in from the right with the same spring.
            Box(m.graphicsLayer { translationX = (1f - p) * size.width; alpha = (p * 1.6f).coerceIn(0f, 1f) }) { panel(land) }
        }
    }
}

/** The player's split button (top right, with the controls). */
@Composable
fun WtSplitButton(on: Boolean, modifier: Modifier) {
    val unread by Together.unread.collectAsState()
    Box(modifier.size(44.dp).clip(CircleShape).background(if (on) Color(0x66E50914) else Color(0x99000000))
        .border(1.dp, Color(0x33FFFFFF), CircleShape).clickable { WtSplit.set(!on) }, Alignment.Center) {
        Icon(Icons.Filled.VerticalSplit, if (on) "Hide the room panel" else "Show the room panel", Modifier.size(22.dp), tint = Color.White)
        if (!on && unread > 0) Text(if (unread > 9) "9+" else "$unread", Modifier.align(Alignment.TopEnd).offset(x = (-2).dp, y = 2.dp).clip(RoundedCornerShape(50))
            .background(Color(0xFFE50914)).padding(horizontal = 5.dp, vertical = 1.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

/** While split is on the phone can turn to portrait (video on top, panel below); otherwise the player stays landscape. */
@Composable
fun WtSplitOrientation(show: Boolean) {
    val ctx = LocalContext.current
    DisposableEffect(show) {
        val a = generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()
        if (show) a?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
        onDispose { if (show) a?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
    }
}

private val Grey = Color(0xFF9AA3B5)
private val Red = Color(0xFFE50914)

/** The room panel: People · Chat · Queue, and the reactions row. */
@Composable
fun WtSplitPanel(land: Boolean, queue: List<WtQueueEntry>, onClose: () -> Unit) {
    val ctx = LocalContext.current
    remember { WtEmoji.init(ctx) }
    val code by Together.code.collectAsState()
    val unread by Together.unread.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val shape = if (land) RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp) else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    // The chat counts as open while its tab shows: no unread count, no toasts over the video.
    DisposableEffect(tab) {
        if (tab == 1) { Together.chatOpen = true; Together.unread.value = 0 }
        onDispose { if (tab == 1) Together.chatOpen = false }
    }
    LaunchedEffect(tab, unread) { if (tab == 1 && unread > 0) Together.unread.value = 0 }
    Column(
        Modifier.fillMaxSize().padding(start = if (land) 6.dp else 0.dp, top = if (land) 6.dp else 4.dp, bottom = if (land) 6.dp else 0.dp)
            .smokyGlass(shape, MusicPerf.lightGlass(ctx))
            .pointerInput(Unit) { detectTapGestures { } }   // taps on the panel don't reach the video
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        // Header: room code, invite, close
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Watch together", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(code?.let { "Room $it" } ?: "Room", fontSize = 11.5.sp, color = Grey, letterSpacing = 1.sp)
            }
            code?.let { c ->
                Text("Invite", Modifier.clip(RoundedCornerShape(50)).background(Color(0x1FFFFFFF)).clickable { Invites.shareNow(ctx, c, Together.remote.value?.title.orEmpty()) }
                    .padding(horizontal = 12.dp, vertical = 6.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Text("✕", Modifier.padding(start = 6.dp).clip(CircleShape).clickable(onClick = onClose).padding(8.dp), fontSize = 15.sp, color = Color.White)
        }
        // Tabs with a sliding pill
        WtTabs(tab, unread) { tab = it }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AnimatedContent(tab, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(110)) }, label = "wtTab") { t ->
                when (t) {
                    0 -> WtPeople()
                    1 -> WtChat()
                    else -> WtQueue(queue)
                }
            }
        }
        WtReactRow()
    }
}

@Composable
private fun WtTabs(tab: Int, unread: Int, onTab: (Int) -> Unit) {
    val names = listOf("People", "Chat", "Queue")
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(50)).background(Color(0x14FFFFFF)).padding(3.dp)) {
        val w = maxWidth / 3
        val x by animateDpAsState(w * tab, spring(dampingRatio = 0.7f, stiffness = 420f), label = "wtTabX")
        Box(Modifier.offset(x = x).width(w).height(32.dp).clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF)))
        Row(Modifier.fillMaxWidth()) {
            names.forEachIndexed { i, n ->
                Box(Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(50)).clickable { onTab(i) }, Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(n, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (i == tab) Color.White else Grey)
                        if (i == 1 && unread > 0 && tab != 1) Text(if (unread > 9) "9+" else "$unread", Modifier.padding(start = 5.dp).clip(RoundedCornerShape(50))
                            .background(Red).padding(horizontal = 5.dp, vertical = 1.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }
        }
    }
}

/** People: everyone here with mic and camera state (talking glows), your own mic / camera, per-friend sound, raise hand. */
@Composable
private fun WtPeople() {
    val ctx = LocalContext.current
    val mem by Together.members.collectAsState()
    val muted by Call.peerMuted.collectAsState()
    val talking by Call.talking.collectAsState()
    val mic by Call.micOn.collectAsState()
    val cam by Call.camOn.collectAsState()
    var askFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { Call.init(ctx) }
    fun granted(p: String) = androidx.core.content.ContextCompat.checkSelfPermission(ctx, p) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        val what = askFor; askFor = null
        if (ok) { if (what == "mic") Call.setMic(true) else if (what == "cam") Call.setCam(true) }
        else Snack.show("${if (what == "mic") "Microphone" else "Camera"} is off for ${Brand.NAME}. Allow it in the app's settings › Permissions.", millis = 5000)
    }
    fun want(kind: String, on: Boolean) {
        val perm = if (kind == "mic") android.Manifest.permission.RECORD_AUDIO else android.Manifest.permission.CAMERA
        if (on && !granted(perm)) { askFor = kind; ask.launch(perm); return }
        if (kind == "mic") Call.setMic(on) else Call.setCam(on)
    }
    val now = Together.serverNow()
    val here = mem.filter { (uid, m) -> now - m.seen < 40_000 && Social.visible(uid) }.entries.sortedBy { if (it.key == Together.me) 0 else 1 }
    val hidden = mem.count { (uid, m) -> now - m.seen < 40_000 && !Social.visible(uid) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WtToggle(if (mic) Icons.Filled.Mic else Icons.Filled.MicOff, if (mic) "Mic on" else "Mic off", mic, Modifier.weight(1f)) { want("mic", !mic) }
            WtToggle(if (cam) Icons.Filled.Videocam else Icons.Filled.VideocamOff, if (cam) "Camera on" else "Camera off", cam, Modifier.weight(1f)) { want("cam", !cam) }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(here, key = { it.key }) { (uid, m) ->
                val mine = uid == Together.me
                val talk = uid in talking
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x0FFFFFFF)).padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val name = if (mine) "You" else m.name.ifBlank { "Guest" }
                    Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF2A2D36))
                        .border(2.dp, if (talk) Color(0xFF3CCF7A) else Color.Transparent, CircleShape), Alignment.Center) {
                        Text(name.take(1).uppercase(), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(when { talk -> "Talking"; m.hand > 0 && now - m.hand < 60_000 -> "✋ Raised a hand"; else -> if (Together.remote.value?.host == uid) "Host" else "Watching" },
                            fontSize = 11.5.sp, color = if (talk) Color(0xFF3CCF7A) else Grey)
                    }
                    Icon(if (m.mic) Icons.Filled.Mic else Icons.Filled.MicOff, if (m.mic) "Mic on" else "Mic off", Modifier.size(18.dp), tint = if (m.mic) Color.White else Grey)
                    Spacer(Modifier.width(8.dp))
                    Icon(if (m.cam) Icons.Filled.Videocam else Icons.Filled.VideocamOff, if (m.cam) "Camera on" else "Camera off", Modifier.size(18.dp), tint = if (m.cam) Color.White else Grey)
                    if (!mine) {
                        val mu = uid in muted
                        Text(if (mu) "🔇" else "🔊", Modifier.padding(start = 4.dp).clip(CircleShape).clickable { Call.setPeerMuted(uid, !mu) }.padding(6.dp), fontSize = 15.sp)
                    }
                }
            }
            if (hidden > 0) item { Text("+$hidden more in the room", Modifier.padding(6.dp), fontSize = 12.sp, color = Grey) }
            if (here.size <= 1) item { Text("Waiting for friends. Tap Invite to share the room.", Modifier.padding(6.dp), fontSize = 12.5.sp, color = Grey) }
        }
        Text("✋ Raise hand", Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(50)).background(Color(0x1FFFFFFF)).clickable { Together.raiseHand() }
            .padding(vertical = 9.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun WtToggle(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.clip(RoundedCornerShape(50)).background(if (on) Color(0x33E50914) else Color(0x14FFFFFF))
        .border(1.dp, if (on) Color(0x66E50914) else Color(0x14FFFFFF), RoundedCornerShape(50)).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = Color.White)
        Text(label, Modifier.padding(start = 6.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
    }
}

/** Chat: the room's messages; the box sits right on the keyboard. */
@Composable
private fun WtChat() {
    val ctx = LocalContext.current
    val msgs by Together.chat.collectAsState()
    var text by remember { mutableStateOf("") }
    val shown = msgs.filter { Social.approved(it.by) }
    val list = rememberLazyListState()
    LaunchedEffect(shown.size) { if (shown.isNotEmpty()) { delay(40); list.animateScrollToItem(shown.size - 1) } }
    // The box must sit on the keyboard: while the chat shows, the window resizes for the keyboard (as in the Chats tab).
    DisposableEffect(Unit) {
        val w = generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()?.window
        val before = w?.attributes?.softInputMode
        w?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose { if (w != null && before != null) w.setSoftInputMode(before) }
    }
    fun send() { val t = text.trim(); if (t.isNotEmpty()) { Together.say(t); text = "" } }
    Column(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            if (shown.isEmpty()) item { Text("No messages yet. Say hi 👋", Modifier.padding(6.dp), fontSize = 12.5.sp, color = Grey) }
            items(shown.size) { i ->
                val m = shown[i]
                val mine = m.by == Together.me
                val first = i == 0 || shown[i - 1].by != m.by
                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                    if (!mine && first) Text(m.name.ifBlank { "Friend" }, Modifier.padding(start = 4.dp, bottom = 1.dp), fontSize = 11.sp, color = Color(0xFFFF9AA1), fontWeight = FontWeight.Bold)
                    Text(m.text, Modifier.widthIn(max = 260.dp).clip(RoundedCornerShape(14.dp)).background(if (mine) Color(0x4DE50914) else Color(0x1AFFFFFF))
                        .padding(horizontal = 10.dp, vertical = 6.dp), fontSize = 13.5.sp, color = Color.White)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(Color(0x1AFFFFFF)).padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (text.isEmpty()) Text("Message", color = Grey, fontSize = 14.sp)
                BasicTextField(text, { text = it.take(500) }, singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 14.sp), cursorBrush = SolidColor(Red),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }), modifier = Modifier.fillMaxWidth())
            }
            Text("Send", Modifier.padding(start = 6.dp).clip(RoundedCornerShape(50)).background(Red).clickable { send() }.padding(horizontal = 13.dp, vertical = 9.dp),
                fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}

/** Queue: what plays now and what comes next. */
@Composable
private fun WtQueue(queue: List<WtQueueEntry>) {
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (queue.isEmpty()) item { Text("Nothing queued. The host picks what plays next.", Modifier.padding(6.dp), fontSize = 12.5.sp, color = Grey) }
        items(queue.size) { i ->
            val q = queue[i]
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (q.now) Color(0x1FE50914) else Color(0x0FFFFFFF))
                .then(if (q.onPlay != null) Modifier.clickable { q.onPlay.invoke() } else Modifier).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 64.dp, height = 38.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF22252D))) {
                    if (q.image != null) AsyncImage(q.image, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                }
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(if (q.now) "Now playing" else "Up next", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = if (q.now) Color(0xFFFF9AA1) else Grey)
                    Text(q.title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (q.line.isNotBlank()) Text(q.line, fontSize = 11.5.sp, color = Grey, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (q.onPlay != null) Text("Play", Modifier.clip(RoundedCornerShape(50)).background(Color(0x26FFFFFF)).padding(horizontal = 11.dp, vertical = 5.dp),
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}

/** Reactions: favourites, tap one and it floats up the video for everyone. */
@Composable
private fun WtReactRow() {
    val favs by WtEmoji.favs.collectAsState()
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(50)).background(Color(0x14FFFFFF)).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        favs.ifEmpty { QuickEmoji }.forEach { e ->
            Box(Modifier.size(40.dp).clip(CircleShape).clickable { Together.react(e); WtEmoji.note(e) }, Alignment.Center) { Text(e, fontSize = 21.sp) }
        }
    }
}
