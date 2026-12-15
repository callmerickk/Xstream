package com.example.streamnest

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.streamnest.xconnect.Xc
import com.example.streamnest.xconnect.XcChat
import com.example.streamnest.xconnect.XcMessage
import com.example.streamnest.xconnect.XcQuote
import com.example.streamnest.xconnect.XcStore
import com.example.streamnest.xconnect.XcTick
import com.example.streamnest.xconnect.XcVoice
import com.example.streamnest.xconnect.durationLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

/*
 * Xconnect X2 (duet-xconnect.md): the chat list and the chat screen, UI only, on [XcStore] (FakeXcStore in this build).
 * List: search, filters, online dot, unread badges, ticks. Chat: encryption notice, date chips, grouped bubbles with
 * tails, replies (swipe right or long-press), reactions, photo and voice-note bubbles, typing dots, the safety-number
 * sheet, and a composer that sits on the keyboard (WindowInsets.ime.union(navigationBars), reverseLayout list,
 * adjustResize in the manifest) whose button is a mic when the box is empty (hold to record, slide to cancel) and send
 * when there is text.
 */

private val Mine = Color(0xFF0F3B36)
private val Their = Color(0xFF1A1E26)
private val NoticeYellow = Color(0xFFF3D88A)

// ───────────────────────────── Toast (the preview's white pill) ─────────────────────────────

object XcToast {
    var text by mutableStateOf<String?>(null); private set
    private var n by mutableIntStateOf(0)
    val stamp get() = n
    fun show(msg: String) { text = msg; n++ }
    fun clear() { text = null }
}

@Composable
fun XcToastHost(modifier: Modifier = Modifier) {
    val msg = XcToast.text
    LaunchedEffect(XcToast.stamp) { if (msg != null) { delay(1700); XcToast.clear() } }
    Box(modifier.fillMaxWidth().statusBarsPadding().padding(top = 56.dp), Alignment.TopCenter) {
        AnimatedVisibility(msg != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(250))) {
            Text(msg.orEmpty(), Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White).padding(horizontal = 14.dp, vertical = 8.dp),
                color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}

// ───────────────────────────── Times ─────────────────────────────

private fun dayKey(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.let { it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR) }
private fun dayLabel(t: Long): String {
    val k = dayKey(t)
    return when (k) {
        dayKey(System.currentTimeMillis()) -> "Today"
        dayKey(System.currentTimeMillis() - 86_400_000L) -> "Yesterday"
        else -> SimpleDateFormat("d MMMM yyyy", Locale.getDefault()).format(Date(t))
    }
}
private fun clock(t: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))
private fun listTime(t: Long): String = when (dayLabel(t)) {
    "Today" -> clock(t)
    "Yesterday" -> "Yesterday"
    else -> if (System.currentTimeMillis() - t < 6 * 86_400_000L) SimpleDateFormat("EEE", Locale.getDefault()).format(Date(t))
            else SimpleDateFormat("dd/MM/yy", Locale.getDefault()).format(Date(t))
}
private fun lastSeen(t: Long): String = when (dayLabel(t)) {
    "Today" -> "last seen today at ${clock(t)}"
    "Yesterday" -> "last seen yesterday at ${clock(t)}"
    else -> "last seen ${SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(t))}"
}

// ───────────────────────────── Small pieces ─────────────────────────────

@Composable
internal fun XcAvatar(name: String, color: Color, online: Boolean, size: androidx.compose.ui.unit.Dp = 50.dp) {
    Box(Modifier.size(size)) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(color), Alignment.Center) {
            Text(name.take(1), fontWeight = FontWeight.ExtraBold, color = Color(0xFF0B0D11), fontSize = (size.value * 0.36f).sp)
        }
        val dot = if (size < 44.dp) 10.dp else 12.dp
        if (online) Box(Modifier.align(Alignment.BottomEnd).padding(1.dp).size(dot).clip(CircleShape).background(XcColors.Bg).padding(2.dp).clip(CircleShape).background(XcColors.Accent))
    }
}

@Composable
private fun Ticks(t: XcTick, size: Int = 12) {
    when (t) {
        XcTick.Pending -> Text("🕓", fontSize = (size - 2).sp, color = XcColors.Sub)
        XcTick.Sent -> Text("✓", fontSize = size.sp, color = XcColors.Sub)
        XcTick.Delivered -> Text("✓✓", fontSize = size.sp, color = XcColors.Sub, letterSpacing = (-2).sp)
        XcTick.Read -> Text("✓✓", fontSize = size.sp, color = XcColors.Seen, letterSpacing = (-2).sp)
    }
}

private fun chatColor(c: XcChat) = Color(c.color)

// ───────────────────────────── Chat list ─────────────────────────────

/** The Chats tab: brand bar is drawn by the shell; this is search, filters and the list. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun XcChatList(store: XcStore, query: String, onQuery: (String) -> Unit, filter: String, onFilter: (String) -> Unit, onOpen: (String) -> Unit) {
    val chats by store.chats.collectAsState()
    val haptic = LocalHapticFeedback.current
    val unreadChats = chats.count { it.unread > 0 }
    val shown = chats.filter { c ->
        val q = query.trim()
        (q.isEmpty() || c.name.contains(q, true) || (c.last?.summary()?.contains(q, true) == true)) && when (filter) {
            "Unread" -> c.unread > 0
            "Groups" -> c.group
            "Favourites" -> c.favourite
            else -> true
        }
    }
    Column(Modifier.fillMaxSize()) {
        // Search (works on names and the last message)
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(XcColors.Card)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Search, null, Modifier.size(20.dp), tint = XcColors.Sub)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Search", color = XcColors.Sub, fontSize = 15.sp)
                BasicTextField(query, { onQuery(it.take(60)) }, singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                    cursorBrush = SolidColor(XcColors.Accent), modifier = Modifier.fillMaxWidth())
            }
            if (query.isNotEmpty()) Icon(Icons.Filled.Close, "Clear search", Modifier.size(18.dp).clip(CircleShape).clickable { onQuery("") }, tint = XcColors.Sub)
        }
        // Filters
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All", "Unread", "Groups", "Favourites").forEach { f ->
                val on = f == filter
                val label = if (f == "Unread" && unreadChats > 0) "Unread $unreadChats" else f
                Text(
                    label,
                    Modifier.clip(CircleShape).background(if (on) Color(0x292EE6C5) else Color(0x0FFFFFFF))
                        .then(if (on) Modifier.border(1.dp, Color(0x592EE6C5), CircleShape) else Modifier)
                        .clickable { onFilter(f) }.padding(horizontal = 13.dp, vertical = 6.dp),
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) XcColors.Accent else Color.White,
                )
            }
        }
        if (shown.isEmpty()) {
            Text(
                when { query.isNotBlank() -> "No chats match \"${query.trim()}\""; filter == "Unread" -> "No unread chats"; filter == "Groups" -> "No groups yet"; filter == "Favourites" -> "No favourites yet. Long-press a chat to add it."; else -> "No chats yet" },
                Modifier.fillMaxWidth().padding(32.dp), color = XcColors.Sub, fontSize = 14.sp, textAlign = TextAlign.Center,
            )
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 110.dp)) {
            items(shown, key = { it.id }) { c ->
                Row(
                    Modifier.animateItem().fillMaxWidth()
                        .combinedClickable(onClick = { onOpen(c.id) }, onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            store.toggleFavourite(c.id)
                            XcToast.show(if (c.favourite) "Removed from Favourites" else "Added to Favourites ★")
                        })
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    XcAvatar(c.name, chatColor(c), c.online)
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.name, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White)
                            if (c.favourite) Text("★ ", fontSize = 11.sp, color = XcColors.Sub)
                            Text(c.last?.let { listTime(it.at) } ?: "", fontSize = 12.sp, color = if (c.unread > 0) XcColors.Accent else XcColors.Sub)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val l = c.last
                            when {
                                c.typing.isNotEmpty() -> Text(if (c.group) "${c.typing} is typing…" else "typing…", Modifier.weight(1f), fontSize = 14.sp, color = XcColors.Accent, maxLines = 1)
                                l == null -> Text("🔒 Messages are encrypted", Modifier.weight(1f), fontSize = 14.sp, color = XcColors.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                else -> {
                                    if (l.mine) { Ticks(l.tick, 13); Spacer(Modifier.width(4.dp)) }
                                    val who = when { c.group && l.mine -> "You: "; c.group -> "${l.fromName}: "; else -> "" }
                                    Text(who + l.summary(), Modifier.weight(1f), fontSize = 14.sp, color = XcColors.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (c.unread > 0) Box(
                                Modifier.padding(start = 6.dp).defaultMinSize(minWidth = 21.dp).height(21.dp).clip(RoundedCornerShape(11.dp))
                                    .background(XcColors.Accent).padding(horizontal = 6.dp),
                                Alignment.Center,
                            ) { Text("${c.unread}", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = XcColors.OnAccent) }
                        }
                    }
                }
            }
        }
    }
}

// ───────────────────────────── Bubble shape with a tail ─────────────────────────────

/** Rounded bubble; the first of a run gets a small tail at its top outer corner (WhatsApp-style). */
private class BubbleShape(private val mine: Boolean, private val tail: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { 16.dp.toPx() }
        val small = with(density) { 4.dp.toPx() }
        val t = with(density) { TAIL.toPx() }
        val left = if (mine) 0f else t
        val right = if (mine) size.width - t else size.width
        val body = Path().apply {
            addRoundRect(RoundRect(Rect(left, 0f, right, size.height),
                topLeft = CornerRadius(if (tail && !mine) small else r), topRight = CornerRadius(if (tail && mine) small else r),
                bottomRight = CornerRadius(r), bottomLeft = CornerRadius(r)))
        }
        if (!tail) return Outline.Generic(body)
        val tip = Path().apply {
            if (mine) { moveTo(right - 2f, 0f); lineTo(size.width, 0f); lineTo(right - 2f, t * 1.5f); close() }
            else { moveTo(left + 2f, 0f); lineTo(0f, 0f); lineTo(left + 2f, t * 1.5f); close() }
        }
        return Outline.Generic(Path.combine(PathOperation.Union, body, tip))
    }
    companion object { val TAIL = 7.dp }
}

// ───────────────────────────── Voice notes: recorder and player ─────────────────────────────

/** Records a voice note (AAC in the app's cache) and samples the loudness for the waveform. */
private class XcRecorder(private val ctx: Context) {
    private var rec: MediaRecorder? = null
    private var file: File? = null
    private var started = 0L
    private val levels = ArrayList<Float>()
    private var sampler: Job? = null
    val elapsed get() = if (started == 0L) 0L else SystemClock.elapsedRealtime() - started

    fun start(scope: CoroutineScope): Boolean {
        val f = File(File(ctx.cacheDir, "xc-voice").apply { mkdirs() }, "${UUID.randomUUID()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
        return runCatching {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(64_000)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(f.absolutePath)
            r.prepare(); r.start()
            rec = r; file = f; started = SystemClock.elapsedRealtime(); levels.clear()
            sampler = scope.launch { while (true) { delay(70); levels += (runCatching { r.maxAmplitude }.getOrDefault(0) / 32767f).coerceIn(0f, 1f) } }
            true
        }.getOrElse { runCatching { r.release() }; f.delete(); false }
    }

    /** Stops and returns the note, or null when it was too short (under 1 s) or failed. */
    fun stop(): Triple<File, Long, List<Float>>? {
        val r = rec ?: return null
        val ms = elapsed
        sampler?.cancel()
        val ok = runCatching { r.stop() }.isSuccess
        runCatching { r.release() }
        rec = null; started = 0L
        val f = file ?: return null
        if (!ok || ms < 1000) { f.delete(); return null }
        return Triple(f, ms, wave())
    }

    fun cancel() {
        sampler?.cancel()
        rec?.let { runCatching { it.stop() }; runCatching { it.release() } }
        rec = null; started = 0L; file?.delete(); file = null
    }

    private fun wave(n: Int = 32): List<Float> {
        if (levels.isEmpty()) return List(n) { 0.2f }
        val peak = (levels.maxOrNull() ?: 1f).coerceAtLeast(0.05f)
        return List(n) { i ->
            val a = i * levels.size / n; val b = ((i + 1) * levels.size / n).coerceAtLeast(a + 1).coerceAtMost(levels.size)
            val v = levels.subList(a.coerceAtMost(levels.size - 1), b).maxOrNull() ?: 0f
            (0.12f + 0.88f * (v / peak)).coerceIn(0.12f, 1f)
        }
    }
}

/** One voice note plays at a time. Made-up notes (no file) just run the progress. */
private object XcVoicePlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var playing by mutableStateOf<String?>(null); private set
    var progress by mutableFloatStateOf(0f); private set
    private var mp: MediaPlayer? = null
    private var job: Job? = null

    fun toggle(id: String, v: XcVoice) {
        if (playing == id) { stop(); return }
        stop()
        val path = v.file
        if (path != null) {
            val p = runCatching { MediaPlayer().apply { setDataSource(path); prepare(); start() } }.getOrNull()
            if (p == null) { XcToast.show("Couldn't play this voice note"); return }
            mp = p
        }
        playing = id; progress = 0f
        val t0 = SystemClock.elapsedRealtime()
        job = scope.launch {
            while (true) {
                val m = mp
                val p = if (m != null) {
                    if (!m.isPlaying) 1f else m.currentPosition.toFloat() / m.duration.coerceAtLeast(1)
                } else (SystemClock.elapsedRealtime() - t0).toFloat() / v.durationMs.coerceAtLeast(1)
                progress = p.coerceIn(0f, 1f)
                if (p >= 1f) { release(); return@launch }
                delay(40)
            }
        }
    }

    fun stop() { job?.cancel(); job = null; release() }

    private fun release() { mp?.let { runCatching { it.stop() }; runCatching { it.release() } }; mp = null; playing = null; progress = 0f }
}

// ───────────────────────────── Chat screen ─────────────────────────────

private val reactionList = listOf("❤️", "👍", "😂", "😮", "😢", "🙏")

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun XcChatScreen(store: XcStore, chatId: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val clip = LocalClipboardManager.current
    val chats by store.chats.collectAsState()
    val chat = chats.firstOrNull { it.id == chatId } ?: run { LaunchedEffect(Unit) { onBack() }; return }
    val messages by store.messages(chatId).collectAsState()
    var text by rememberSaveable(chatId) { mutableStateOf("") }
    var reply by remember { mutableStateOf<XcQuote?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var safety by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<XcMessage?>(null) }
    var attach by remember { mutableStateOf(false) }
    val list = rememberLazyListState()

    DisposableEffect(chatId) { store.opened(chatId); onDispose { store.closed(chatId); XcVoicePlayer.stop() } }
    BackHandler { when { viewing != null -> viewing = null; safety -> safety = false; reply != null -> reply = null; else -> onBack() } }

    // Oldest first: the notice, then each day's chip and its messages; the list is drawn bottom-up (reverseLayout),
    // so it stays on the newest message when the keyboard opens.
    val rows: List<Any> = remember(messages) {
        val out = ArrayList<Any>()
        out += "e2e"
        var prevDay = -1; var prevFrom = ""
        messages.forEach { m ->
            val d = dayKey(m.at)
            if (d != prevDay) { out += "day:${dayLabel(m.at)}"; prevDay = d; prevFrom = "" }
            out += m to (m.from != prevFrom)
            prevFrom = m.from
        }
        out.asReversed().toList()
    }
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) list.animateScrollToItem(0) }
    LaunchedEffect(chat.typing.isNotEmpty()) { if (chat.typing.isNotEmpty() && list.firstVisibleItemIndex <= 1) list.animateScrollToItem(0) }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val r = reply; reply = null
        scope.launch {
            val f = withContext(Dispatchers.IO) {
                runCatching {
                    val out = File(File(ctx.cacheDir, "xc-photos").apply { mkdirs() }, "${UUID.randomUUID()}.jpg")
                    ctx.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { i.copyTo(it) } } ?: return@runCatching null
                    out
                }.getOrNull()
            }
            if (f == null) XcToast.show("Couldn't open that photo") else store.sendPhoto(chatId, f, "", r)
        }
    }

    fun quoteOf(m: XcMessage) = XcQuote(m.id, if (m.mine) "You" else m.fromName, m.summary())
    fun send() {
        val t = text.trim(); if (t.isEmpty()) return
        val r = reply
        text = ""; reply = null
        scope.launch { store.sendText(chatId, t, r) }
    }

    Box(Modifier.fillMaxSize().background(XcColors.Bg).background(Brush.radialGradient(listOf(Color(0x122EE6C5), Color.Transparent), Offset(900f, 0f), 900f))) {
        Column(Modifier.fillMaxSize()) {
            // ── Header ──
            Row(
                Modifier.fillMaxWidth().background(Color(0xF20C0E13)).statusBarsPadding().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onBack), Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                XcAvatar(chat.name, chatColor(chat), chat.online && !chat.group, 38.dp)
                Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { safety = true }.padding(horizontal = 10.dp, vertical = 2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(chat.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (chat.verified) Icon(Icons.Outlined.Verified, "Safety number verified", Modifier.padding(start = 4.dp).size(15.dp), tint = XcColors.Accent)
                    }
                    val members = remember(messages) { (messages.filter { !it.mine }.map { it.fromName }.distinct() + "You").joinToString(", ") }
                    val status = when {
                        chat.typing.isNotEmpty() -> if (chat.group) "${chat.typing} is typing…" else "typing…"
                        chat.group -> members
                        chat.online -> "online"
                        chat.lastSeen > 0 -> lastSeen(chat.lastSeen)
                        else -> "tap for the safety number"
                    }
                    Text(status, fontSize = 12.sp, color = if (chat.typing.isNotEmpty() || (chat.online && !chat.group)) XcColors.Accent else XcColors.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                XcHeaderIcon(Icons.Outlined.Videocam, "Video call") { XcToast.show("Video calls come in a later test build") }
                Spacer(Modifier.width(6.dp))
                XcHeaderIcon(Icons.Outlined.Call, "Voice call") { XcToast.show("Voice calls come in a later test build") }
            }

            // ── Messages ──
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = true, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 6.dp)) {
                item(key = "typing") {
                    AnimatedVisibility(chat.typing.isNotEmpty(), enter = fadeIn() + scaleIn(initialScale = 0.8f), exit = fadeOut() + scaleOut(targetScale = 0.8f)) {
                        TypingBubble(if (chat.group) chat.typing else null)
                    }
                }
                items(rows.size, key = { i -> rows[i].let { r -> if (r is String) "$r#${rows.size - i}" else ((r as Pair<*, *>).first as XcMessage).id } }) { i ->
                    when (val r = rows[i]) {
                        "e2e" -> EncryptionNotice(chat) { safety = true }
                        is String -> Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) {
                            Text(r.removePrefix("day:"), Modifier.clip(RoundedCornerShape(9.dp)).background(XcColors.Card).padding(horizontal = 11.dp, vertical = 4.dp), fontSize = 12.sp, color = XcColors.Sub)
                        }
                        else -> {
                            val pr = r as Pair<*, *>; val m = pr.first as XcMessage; val first = pr.second as Boolean
                            Box {
                                XcBubble(m, chat.group, first,
                                    onReply = { reply = quoteOf(m); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                                    onLong = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); menuFor = m.id },
                                    onDouble = { store.react(chatId, m.id, "❤️") },
                                    onReaction = { e -> store.react(chatId, m.id, e) },
                                    onPhoto = { viewing = m })
                                DropdownMenu(menuFor == m.id, { menuFor = null }, Modifier.background(XcColors.Card)) {
                                    Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        reactionList.forEach { e ->
                                            val mineR = m.reactions[e]?.contains(XcStore.ME) == true
                                            Text(e, Modifier.clip(CircleShape).background(if (mineR) Color(0x332EE6C5) else Color.Transparent)
                                                .clickable { store.react(chatId, m.id, e); menuFor = null }.padding(6.dp), fontSize = 22.sp)
                                        }
                                    }
                                    DropdownMenuItem(text = { Text("Reply", color = Color.White) }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.Reply, null, tint = Color.White) },
                                        onClick = { reply = quoteOf(m); menuFor = null })
                                    if (m.text.isNotBlank()) DropdownMenuItem(text = { Text("Copy", color = Color.White) }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null, tint = Color.White) },
                                        onClick = { clip.setText(AnnotatedString(m.text)); menuFor = null; XcToast.show("Copied") })
                                }
                            }
                        }
                    }
                }
            }

            // ── Composer: sits right on the keyboard (or the navigation bar when it is closed) ──
            Composer(
                text = text, onText = { text = it.take(4000) }, reply = reply, onCancelReply = { reply = null },
                onSend = ::send,
                onAttach = { attach = true },
                attachMenu = {
                    DropdownMenu(attach, { attach = false }, Modifier.background(XcColors.Card)) {
                        DropdownMenuItem(text = { Text("Photo", color = Color.White) }, onClick = { attach = false; pickPhoto.launch("image/*") })
                        listOf("Video", "File", "Camera", "Location").forEach { w ->
                            DropdownMenuItem(text = { Text(w, color = XcColors.Sub) }, onClick = { attach = false; XcToast.show("$w comes in a later test build") })
                        }
                    }
                },
                onVoice = { f, ms, wave -> val r = reply; reply = null; scope.launch { store.sendVoice(chatId, f, ms, wave, r) } },
            )
        }

        // ── Safety-number sheet ──
        SafetySheet(safety, chat, { store.safetyNumber(chatId) }, onClose = { safety = false }) {
            store.markVerified(chatId); safety = false; XcToast.show("Marked as verified ✓")
        }
        // ── Photo viewer ──
        viewing?.let { m -> PhotoViewer(m) { viewing = null } }
    }
}

@Composable
private fun XcHeaderIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x0FFFFFFF)).clickable(onClick = onClick), Alignment.Center) {
        Icon(icon, desc, Modifier.size(21.dp), tint = Color.White)
    }
}

@Composable
private fun EncryptionNotice(chat: XcChat, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), Alignment.Center) {
        Text(
            "🔒 Messages and calls are end-to-end encrypted. Only you and ${if (chat.group) "the people in this group" else chat.name} can read or listen to them. " +
                "Tap ${if (chat.group) "here" else "the name"} to check your safety number." +
                if (Xc.DEBUG_FAKE) "\nTest build: the encryption is a stand-in for now." else "",
            Modifier.fillMaxWidth(0.86f).clip(RoundedCornerShape(12.dp)).background(Color(0x14F3D88A))
                .border(1.dp, Color(0x2EF3D88A), RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
            fontSize = 12.sp, color = NoticeYellow, textAlign = TextAlign.Center, lineHeight = 16.sp,
        )
    }
}

@Composable
private fun TypingBubble(who: String?) {
    val t = rememberInfiniteTransition(label = "typing")
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        if (who != null) Text(who, Modifier.padding(start = 12.dp, bottom = 2.dp), fontSize = 11.5.sp, color = XcColors.Sub)
        Row(Modifier.padding(start = BubbleShape.TAIL).clip(RoundedCornerShape(16.dp)).background(Their).padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (i in 0..2) {
                val v by t.animateFloat(0f, 1f, infiniteRepeatable(keyframes {
                    durationMillis = 1200
                    0f at 0
                    0f at i * 150
                    1f at i * 150 + 360
                    0f at i * 150 + 720
                    0f at 1200
                }, RepeatMode.Restart), label = "dot$i")
                Box(Modifier.size(7.dp).graphicsLayer { translationY = -3.dp.toPx() * v; alpha = 0.3f + 0.7f * v }.clip(CircleShape).background(XcColors.Sub))
            }
        }
    }
}

/** One message: tail on the first of a run, time and ticks inside, swipe right (or long-press) to reply, reactions under it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun XcBubble(m: XcMessage, group: Boolean, first: Boolean, onReply: () -> Unit, onLong: () -> Unit, onDouble: () -> Unit, onReaction: (String) -> Unit, onPhoto: () -> Unit) {
    val mine = m.mine
    val pull = remember(m.id) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val hasReactions = m.reactions.isNotEmpty()
    Box(
        Modifier.fillMaxWidth().padding(top = if (first) 6.dp else 1.5.dp, bottom = if (hasReactions) 14.dp else 0.dp)
            .pointerInput(m.id) {
                val limit = 72.dp.toPx(); var buzzed = false
                detectHorizontalDragGestures(
                    onDragStart = { buzzed = false },
                    onDragEnd = { if (pull.value > limit * 0.75f) onReply(); scope.launch { pull.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 500f)) } },
                    onDragCancel = { scope.launch { pull.animateTo(0f) } },
                ) { ch, dx ->
                    if (dx > 0 || pull.value > 0f) { ch.consume(); scope.launch { pull.snapTo((pull.value + dx * 0.6f).coerceIn(0f, limit)) } }
                    if (!buzzed && pull.value > limit * 0.75f) { buzzed = true; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                }
            },
    ) {
        // the reply arrow that shows while you pull
        Icon(Icons.AutoMirrored.Filled.Reply, null, Modifier.align(Alignment.CenterStart).padding(start = 6.dp).size(22.dp)
            .graphicsLayer { alpha = (pull.value / 72.dp.toPx()).coerceIn(0f, 1f); scaleX = alpha; scaleY = alpha }, tint = XcColors.Accent)
        Box(Modifier.fillMaxWidth().offset { IntOffset(pull.value.roundToInt(), 0) }, if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.padding(start = if (mine) 56.dp else 0.dp, end = if (mine) 0.dp else 56.dp)) {
                val shape = BubbleShape(mine, first)
                val tailPad = BubbleShape.TAIL
                Column(
                    Modifier.widthIn(min = 76.dp, max = 300.dp).clip(shape).background(if (mine) Mine else Their)
                        .combinedClickable(onClick = { if (m.photo != null) onPhoto() }, onLongClick = onLong, onDoubleClick = onDouble)
                        .padding(start = 9.dp + if (mine) 0.dp else tailPad, end = 9.dp + if (mine) tailPad else 0.dp, top = 6.dp, bottom = 5.dp),
                ) {
                    if (group && !mine && first) Text(m.fromName, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = nameColor(m.fromName))
                    m.reply?.let { q ->
                        Row(Modifier.padding(top = 2.dp, bottom = 5.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x40000000)).height(IntrinsicSize.Min)) {
                            Box(Modifier.width(3.dp).fillMaxHeight().background(XcColors.Accent))
                            Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                                Text(q.who, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = XcColors.Accent, maxLines = 1)
                                Text(q.what, fontSize = 13.sp, color = Color(0xCCFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    m.photo?.let { p -> PhotoBox(p.file, p.label, Modifier.padding(top = 2.dp, bottom = 4.dp)) }
                    m.voice?.let { v -> VoiceRow(m.id, v, mine) }
                    when {
                        m.text.isNotBlank() -> Row(verticalAlignment = Alignment.Bottom) {
                            Text(m.text, Modifier.weight(1f, fill = false), fontSize = 15.sp, color = Color.White, lineHeight = 20.sp)
                            Spacer(Modifier.width(8.dp))
                            XcMeta(m)
                        }
                        else -> Box(Modifier.align(Alignment.End)) { XcMeta(m) }
                    }
                }
                if (hasReactions) {
                    val label = m.reactions.entries.sortedByDescending { it.value.size }.joinToString("") { it.key } +
                        m.reactions.values.sumOf { it.size }.let { if (it > 1 || m.reactions.size == 1) " $it" else "" }
                    Text(label,
                        Modifier.align(if (mine) Alignment.BottomEnd else Alignment.BottomStart).offset(x = if (mine) (-14).dp else 14.dp, y = 13.dp)
                            .clip(RoundedCornerShape(12.dp)).background(XcColors.Card).border(1.dp, XcColors.Line, RoundedCornerShape(12.dp))
                            .clickable { m.reactions.entries.firstOrNull { XcStore.ME in it.value }?.let { onReaction(it.key) } ?: onLong() }
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        fontSize = 13.sp, color = Color.White)
                }
            }
        }
    }
}

private val nameColors = listOf(Color(0xFFFFB46B), Color(0xFFC7A6FF), Color(0xFFFF9BD2), Color(0xFF7BE0FF), Color(0xFFB9F27C), Color(0xFFFFE07A))
private fun nameColor(name: String) = nameColors[(name.hashCode() and 0x7fffffff) % nameColors.size]

@Composable
private fun XcMeta(m: XcMessage) {
    Row(Modifier.padding(bottom = 1.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(clock(m.at), fontSize = 11.sp, color = XcColors.Sub)
        if (m.mine) { Spacer(Modifier.width(3.dp)); Ticks(m.tick, 12) }
    }
}

@Composable
private fun PhotoBox(file: String?, label: String, modifier: Modifier = Modifier, big: Boolean = false) {
    val shape = RoundedCornerShape(if (big) 0.dp else 12.dp)
    Box(modifier.then(if (big) Modifier.fillMaxWidth().aspectRatio(0.75f) else Modifier.size(230.dp, 160.dp)).clip(shape)
        .background(Brush.linearGradient(listOf(Color(0xFF333355), Color(0xFF11AA66), Color(0xFFDD9933))))) {
        if (file != null) AsyncImage(File(file), "Photo", Modifier.fillMaxSize(), contentScale = if (big) ContentScale.Fit else ContentScale.Crop)
        if (!big) Text("📷 $label", Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x55000000)).padding(horizontal = 6.dp, vertical = 2.dp),
            fontSize = 12.sp, color = Color.White)
    }
}

@Composable
private fun VoiceRow(id: String, v: XcVoice, mine: Boolean) {
    val playing = XcVoicePlayer.playing == id
    val progress = if (playing) XcVoicePlayer.progress else 0f
    Row(Modifier.widthIn(min = 220.dp).padding(top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(XcColors.Accent).clickable { XcVoicePlayer.toggle(id, v) }, Alignment.Center) {
            Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pause" else "Play", Modifier.size(20.dp), tint = XcColors.OnAccent)
        }
        Spacer(Modifier.width(9.dp))
        Canvas(Modifier.weight(1f).height(26.dp)) {
            val n = v.wave.size.coerceAtLeast(1)
            val gap = 2.dp.toPx()
            val w = ((size.width - gap * (n - 1)) / n).coerceAtLeast(1f)
            v.wave.forEachIndexed { i, a ->
                val h = (size.height * a).coerceAtLeast(3.dp.toPx())
                val x = i * (w + gap)
                val played = (i + 0.5f) / n <= progress
                drawRoundRect(if (played) XcColors.Accent else Color.White.copy(alpha = 0.45f), Offset(x, (size.height - h) / 2f), Size(w, h), CornerRadius(w / 2f))
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(durationLabel(if (playing) (v.durationMs * progress).toLong() else v.durationMs), fontSize = 12.sp, color = XcColors.Sub)
    }
}

// ───────────────────────────── Composer ─────────────────────────────

@Composable
private fun Composer(
    text: String, onText: (String) -> Unit, reply: XcQuote?, onCancelReply: () -> Unit, onSend: () -> Unit,
    onAttach: () -> Unit, attachMenu: @Composable () -> Unit, onVoice: (File, Long, List<Float>) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val recorder = remember { XcRecorder(ctx.applicationContext) }
    var recording by remember { mutableStateOf(false) }
    var slide by remember { mutableFloatStateOf(0f) }
    var recMs by remember { mutableLongStateOf(0L) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        XcToast.show(if (ok) "Now hold the mic to record" else "Voice notes need the microphone")
    }
    LaunchedEffect(recording) { while (recording) { recMs = recorder.elapsed; delay(100) } }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    val canSend = text.isNotBlank()

    Column(Modifier.fillMaxWidth().background(XcColors.Bg).windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(XcColors.Card)) {
                if (reply != null && !recording) {
                    Row(Modifier.padding(start = 8.dp, end = 4.dp, top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x22FFFFFF)).height(IntrinsicSize.Min),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(4.dp).fillMaxHeight().background(XcColors.Accent))
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(reply.who, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = XcColors.Accent)
                            Text(reply.what, fontSize = 13.sp, color = Color(0xB3FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Box(Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onCancelReply), Alignment.Center) { Icon(Icons.Filled.Close, "Cancel reply", Modifier.size(18.dp), tint = Color(0xB3FFFFFF)) }
                    }
                }
                if (recording) {
                    // Recording: red dot, time, "slide to cancel" that fades as you slide
                    val blink = rememberInfiniteTransition(label = "rec").animateFloat(1f, 0.2f, infiniteRepeatable(tween(600, easing = LinearEasing), RepeatMode.Reverse), label = "recDot")
                    val cancelAt = with(androidx.compose.ui.platform.LocalDensity.current) { CANCEL_DP.dp.toPx() }
                    Row(Modifier.fillMaxWidth().height(50.dp).padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).graphicsLayer { alpha = blink.value }.clip(CircleShape).background(XcColors.Red))
                        Spacer(Modifier.width(10.dp))
                        Text(durationLabel(recMs), fontSize = 16.sp, color = Color.White)
                        Box(Modifier.weight(1f), Alignment.CenterEnd) {
                            Text("‹  Slide to cancel", Modifier.graphicsLayer { translationX = slide * 0.5f; alpha = (1f + slide / cancelAt).coerceIn(0f, 1f) },
                                fontSize = 14.sp, color = XcColors.Sub)
                        }
                    }
                } else Row(verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.padding(start = 6.dp, bottom = 5.dp).size(40.dp).clip(CircleShape).clickable { XcToast.show("Emoji, GIFs and stickers come in a later test build") }, Alignment.Center) {
                        Text("😊", fontSize = 20.sp)
                    }
                    Box(Modifier.weight(1f).padding(top = 14.dp, bottom = 14.dp, end = 4.dp)) {
                        if (text.isEmpty()) Text("Message", color = XcColors.Sub, fontSize = 16.sp)
                        BasicTextField(text, onText, textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(XcColors.Accent),
                            maxLines = 6, modifier = Modifier.fillMaxWidth())
                    }
                    Box {
                        Box(Modifier.padding(bottom = 5.dp, end = 4.dp).size(40.dp).clip(CircleShape).clickable(onClick = onAttach), Alignment.Center) {
                            Icon(Icons.Outlined.AttachFile, "Attach", Modifier.size(22.dp).graphicsLayer { rotationZ = 45f }, tint = XcColors.Sub)
                        }
                        attachMenu()
                    }
                }
            }
            // Mic when the box is empty (hold to record, slide left to cancel), send when there is text.
            val grow by animateFloatAsState(if (recording) 1.3f else 1f, spring(dampingRatio = 0.55f, stiffness = 500f), label = "micGrow")
            Box(
                Modifier.padding(start = 6.dp).size(50.dp)
                    .graphicsLayer { scaleX = grow; scaleY = grow; translationX = if (recording) slide.coerceAtMost(0f) * 0.35f else 0f }
                    .clip(CircleShape).background(if (recording) XcColors.Red else XcColors.Accent)
                    .pointerInput(canSend) {
                        if (canSend) detectTapGestures(onTap = { onSend() })
                        else awaitEachGesture {
                            val down = awaitFirstDown()
                            val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                            if (!granted) { waitForUpOrCancellation(); askMic.launch(Manifest.permission.RECORD_AUDIO); return@awaitEachGesture }
                            if (!recorder.start(scope)) { waitForUpOrCancellation(); XcToast.show("Couldn't start the microphone"); return@awaitEachGesture }
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            recording = true; slide = 0f; recMs = 0L
                            val cancelAt = CANCEL_DP.dp.toPx()
                            var cancelled = false
                            while (true) {
                                val ev = awaitPointerEvent()
                                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) break
                                slide = (c.position.x - down.position.x).coerceAtMost(0f)
                                c.consume()
                                if (slide < -cancelAt) {
                                    cancelled = true
                                    recorder.cancel(); recording = false; slide = 0f
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    XcToast.show("Voice note deleted")
                                    // wait for the finger to lift
                                    while (awaitPointerEvent().changes.any { it.pressed }) { /* nothing */ }
                                    break
                                }
                            }
                            if (!cancelled) {
                                recording = false; slide = 0f
                                val note = recorder.stop()
                                if (note == null) XcToast.show("Hold to record a voice note")
                                else onVoice(note.first, note.second, note.third)
                            }
                        }
                    },
                Alignment.Center,
            ) {
                AnimatedContent(canSend, transitionSpec = { (scaleIn(initialScale = 0.6f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.6f) + fadeOut()) }, label = "micSend") { send ->
                    if (send) Icon(Icons.AutoMirrored.Filled.Send, "Send", Modifier.size(22.dp).offset(x = 2.dp), tint = XcColors.OnAccent)
                    else Icon(if (recording) Icons.Outlined.Delete.takeIf { slide < -40f } ?: Icons.Filled.Mic else Icons.Filled.Mic, "Hold to record a voice note", Modifier.size(24.dp),
                        tint = if (recording) Color.White else XcColors.OnAccent)
                }
            }
        }
    }
}

private const val CANCEL_DP = 120

// ───────────────────────────── Safety number and photo viewer ─────────────────────────────

@Composable
private fun SafetySheet(open: Boolean, chat: XcChat, number: () -> String, onClose: () -> Unit, onVerify: () -> Unit) {
    AnimatedVisibility(open, enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
        Box(Modifier.fillMaxSize().background(Color(0x8C000000)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose))
    }
    Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
        AnimatedVisibility(open, enter = slideInVertically(spring(dampingRatio = 0.85f, stiffness = 400f)) { it }, exit = slideOutVertically(tween(200)) { it }) {
            val digits = remember(chat.id) { number().filter { it.isDigit() } }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)).background(XcColors.Card)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .navigationBarsPadding().padding(18.dp),
            ) {
                Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).clip(CircleShape).background(Color(0x33FFFFFF)))
                Spacer(Modifier.height(12.dp))
                Text("Safety number with ${chat.name}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("If these numbers match on both phones, nobody is in the middle. Or scan each other's QR code.",
                    Modifier.padding(top = 4.dp), fontSize = 13.sp, color = XcColors.Sub)
                val groups = digits.chunked(5)
                Text(groups.chunked(4).joinToString("\n") { it.joinToString(" ") },
                    Modifier.fillMaxWidth().padding(vertical = 14.dp), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
                    fontSize = 19.sp, lineHeight = 30.sp, letterSpacing = 1.5.sp, color = Color.White, textAlign = TextAlign.Center)
                if (chat.verified) Row(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Verified, null, Modifier.size(16.dp), tint = XcColors.Accent)
                    Text("  Verified", fontSize = 13.sp, color = XcColors.Accent, fontWeight = FontWeight.SemiBold)
                }
                if (Xc.DEBUG_FAKE) Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Lock, null, Modifier.size(13.dp), tint = NoticeYellow)
                    Text("  Test build: this number comes from the stand-in, not real keys.", fontSize = 12.sp, color = NoticeYellow)
                }
                Text(if (chat.verified) "Done" else "Scan QR · Mark verified",
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(XcColors.Accent)
                        .clickable { if (chat.verified) onClose() else { XcToast.show("QR scanning comes in a later test build"); onVerify() } }.padding(12.dp),
                    color = XcColors.OnAccent, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun PhotoViewer(m: XcMessage, onClose: () -> Unit) {
    val p = m.photo ?: return
    Box(Modifier.fillMaxSize().background(Color.Black).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)) {
        PhotoBox(p.file, p.label, Modifier.align(Alignment.Center), big = true)
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onClose), Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close", tint = Color.White) }
            Column(Modifier.padding(start = 6.dp)) {
                Text(if (m.mine) "You" else m.fromName, color = Color.White, fontWeight = FontWeight.Bold)
                Text("${dayLabel(m.at)}, ${clock(m.at)} · ${p.label}", color = XcColors.Sub, fontSize = 12.sp)
            }
        }
    }
}
