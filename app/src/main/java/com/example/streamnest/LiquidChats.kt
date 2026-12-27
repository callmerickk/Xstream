package com.example.streamnest

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// 0.9.26 (Liquid glass theme only): a WhatsApp-style Chats tab on the app's own chat system (Social).
// List: search, filters, live room, last message with ticks and time, unread badge, new-chat button.
// Thread: its own screen (the tab bar steps aside), date chips, grouped bubbles with tails, time and ticks inside,
// swipe a message right (or long-press) to reply, view-once photos, and a composer that sits right on the keyboard.

private val ChatGreen = Color(0xFFE8323F)
private val MineBubble = Color(0xFF6B0F16)
private val TheirBubble = Color(0xFF1E2128)
private val Seen = Color(0xFFFF7A85)

/** When each chat was last read on this phone (for unread counts). */
private object ChatReads {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("liquidChats", Context.MODE_PRIVATE)
    fun at(ctx: Context, id: String) = prefs(ctx).getLong("read_$id", 0L)
    fun mark(ctx: Context, id: String) { prefs(ctx).edit().putLong("read_$id", System.currentTimeMillis()).apply() }
}

private fun dayKey(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.let { it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR) }
private fun dayLabel(t: Long): String {
    val today = dayKey(System.currentTimeMillis()); val k = dayKey(t)
    return when { k == today -> "Today"; k == dayKey(System.currentTimeMillis() - 86_400_000L) -> "Yesterday"; else -> SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(t)) }
}
private fun clock(t: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))
private fun listTime(t: Long): String = when (dayLabel(t)) { "Today" -> clock(t); "Yesterday" -> "Yesterday"; else -> SimpleDateFormat("dd/MM/yy", Locale.getDefault()).format(Date(t)) }

private fun ChatInfo.title() = if (group) name else members.filterKeys { it != Social.me }.values.firstOrNull() ?: name
private fun ChatInfo.other() = Person(members.keys.firstOrNull { it != Social.me } ?: id, title())

/** A reply is sent as "↪ Name: quoted text" on the first line, then the message. */
private data class Quoted(val who: String, val what: String, val body: String)
private fun parseQuote(t: String): Quoted? {
    if (!t.startsWith("↪ ")) return null
    val first = t.substringBefore('\n'); val body = t.substringAfter('\n', "")
    val who = first.removePrefix("↪ ").substringBefore(": "); val what = first.substringAfter(": ", "")
    return Quoted(who, what, body)
}

@Composable
fun LiquidChatsTab(onTogether: () -> Unit) {
    var open by remember { mutableStateOf<ChatInfo?>(null) }
    DisposableEffect(open) { LiquidChrome.threadOpen.value = open != null; onDispose { LiquidChrome.threadOpen.value = false } }
    Box(Modifier.fillMaxSize()) {
        LiquidChatList(onOpenChat = { open = it }, onTogether = onTogether)
        AnimatedVisibility(open != null, enter = slideInHorizontally(spring(dampingRatio = 0.9f, stiffness = 420f)) { it } + fadeIn(),
            exit = slideOutHorizontally(spring(dampingRatio = 1f, stiffness = 500f)) { it } + fadeOut()) {
            val c = open ?: return@AnimatedVisibility
            LiquidThread(c, onBack = { open = null })
        }
    }
}

@Composable
private fun LiquidChatList(onOpenChat: (ChatInfo) -> Unit, onTogether: () -> Unit) {
    val ctx = LocalContext.current
    val allChats by Social.chats.collectAsState()
    val chats = remember(allChats) { ConnectLocal.init(ctx); allChats.filter { !XcPriv.hidden(it.id) } }
    val room by Together.code.collectAsState()
    val roomTitle = Together.remote.collectAsState().value?.title
    var filter by remember { mutableStateOf("All") }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var last by remember { mutableStateOf<Map<String, SocialLine>>(emptyMap()) }
    var unread by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    LaunchedEffect(Unit) { runCatching { Social.refresh() } }
    LaunchedEffect(chats) {
        val kept = HashMap<String, List<SocialLine>>()
        while (true) {
            val l = HashMap<String, SocialLine>(); val u = HashMap<String, Int>()
            chats.forEach { c ->
                val all = if (Feature.smallSync) runCatching { Social.newer(c, kept[c.id].orEmpty()) }.getOrNull()?.also { kept[c.id] = it } ?: kept[c.id] else runCatching { Social.lines(c) }.getOrNull()
                val lines = all.orEmpty().filter { !it.system }
                lines.maxByOrNull { it.at }?.let { l[c.id] = it }
                val readAt = ChatReads.at(ctx, c.id)
                u[c.id] = lines.count { it.from != Social.me && it.at > readAt }
            }
            last = l; unread = u
            if (Feature.smallSync) kotlinx.coroutines.withTimeoutOrNull(60_000) { Social.arrived.first() } else delay(8_000)
        }
    }
    val shown = chats.filter { c ->
        val f = when (filter) { "Unread" -> (unread[c.id] ?: 0) > 0; "Groups" -> c.group; "Rooms" -> false; else -> true }
        f && (query.isBlank() || c.title().contains(query, true))
    }.sortedByDescending { last[it.id]?.at ?: 0L }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(top = 44.dp, bottom = 130.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Chats", Modifier.weight(1f), fontSize = 32.sp, fontWeight = FontWeight.Black, color = Color.White)
                    Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x1AFFFFFF)).clickable { searching = !searching; if (!searching) query = "" }, Alignment.Center) {
                        Icon(if (searching) Icons.Default.Close else Icons.Default.Search, "Search", Modifier.size(20.dp), tint = Color.White)
                    }
                }
            }
            if (searching) item {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0x1AFFFFFF)).padding(horizontal = 16.dp, vertical = 11.dp)) {
                    if (query.isEmpty()) Text("Search chats", color = Color(0x80FFFFFF), fontSize = 15.sp)
                    BasicTextField(query, { query = it.take(40) }, singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 15.sp), cursorBrush = SolidColor(ChatGreen), modifier = Modifier.fillMaxWidth())
                }
            }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("All", "Unread", "Groups", "Rooms")) { f ->
                        val n = when (f) { "Unread" -> unread.values.count { it > 0 }; else -> 0 }
                        Text(if (n > 0) "$f $n" else f, Modifier.clip(RoundedCornerShape(50)).background(if (f == filter) Color(0x33E8323F) else Color(0x14FFFFFF))
                            .border(1.dp, if (f == filter) Color(0x66E8323F) else Color.Transparent, RoundedCornerShape(50))
                            .clickable { filter = f }.padding(horizontal = 14.dp, vertical = 7.dp),
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (f == filter) Color(0xFFFFC2C8) else Color(0xCCFFFFFF))
                    }
                }
            }
            if (room != null && (filter == "All" || filter == "Rooms")) item {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0x44E8323F), Color(0x14E8323F)))).border(1.dp, Color(0x33E8323F), RoundedCornerShape(20.dp))
                    .clickable(onClick = onTogether).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(ChatGreen))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text("Live room ${room.orEmpty()}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text(roomTitle?.takeIf { it.isNotBlank() } ?: "Watching together now", fontSize = 12.5.sp, color = Color(0xB3FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("Join", Modifier.clip(RoundedCornerShape(50)).background(ChatGreen).padding(horizontal = 16.dp, vertical = 7.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                }
            }
            if (filter == "Rooms" && room == null) item { Text("No live rooms right now.", Modifier.padding(20.dp), color = Color(0x99FFFFFF)) }
            if (shown.isEmpty() && filter != "Rooms") item {
                Column(Modifier.padding(24.dp)) {
                    Text(if (chats.isEmpty()) "No chats yet" else "Nothing here", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("Chats start from Watch together: invite someone, then message them here.", Modifier.padding(top = 4.dp), fontSize = 13.sp, color = Color(0x99FFFFFF))
                }
            }
            items(shown, key = { it.id }) { c ->
                val l = last[c.id]
                val u = unread[c.id] ?: 0
                Row(Modifier.fillMaxWidth().clickable { ChatReads.mark(ctx, c.id); unread = unread + (c.id to 0); onOpenChat(c) }
                    .padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Initial(c.other(), 52)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.title(), Modifier.weight(1f), fontSize = 16.5.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (l != null) Text(listTime(l.at), fontSize = 12.sp, color = if (u > 0) ChatGreen else Color(0x80FFFFFF))
                        }
                        Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            val mine = l?.from == Social.me
                            if (mine) Text(if (l?.seen == true) "✓✓ " else "✓ ", fontSize = 13.sp, color = if (l?.seen == true) Seen else Color(0x99FFFFFF))
                            val preview = when {
                                l == null -> if (c.group) "${c.members.size} people" else "Say hello 👋"
                                l.img -> "📷 Photo"
                                else -> com.example.streamnest.xconnect.XcRich.plain(parseQuote(l.text)?.body ?: l.text).replace('\n', ' ')
                            }
                            Text((if (c.group && l != null && !mine) "${l.name.substringBefore(' ')}: " else "") + preview, Modifier.weight(1f),
                                fontSize = 14.sp, color = if (u > 0) Color.White else Color(0x99FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (u > 0) Box(Modifier.padding(start = 8.dp).heightIn(min = 21.dp).widthIn(min = 21.dp).clip(CircleShape).background(ChatGreen).padding(horizontal = 6.dp), Alignment.Center) {
                                Text(if (u > 99) "99+" else "$u", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                            }
                        }
                    }
                }
            }
        }
        // New chat (opens Watch together, where people are invited).
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 108.dp).size(56.dp).clip(RoundedCornerShape(18.dp)).background(ChatGreen).clickable(onClick = onTogether), Alignment.Center) {
            Icon(Icons.Default.Edit, "New chat", Modifier.size(24.dp), tint = Color.Black)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LiquidThread(c0: ChatInfo, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    var c by remember { mutableStateOf(c0) }
    var lines by remember { mutableStateOf<List<SocialLine>>(emptyList()) }
    var text by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf<SocialLine?>(null) }
    var menuFor by remember { mutableStateOf<SocialLine?>(null) }
    var keepMenu by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<Pair<SocialLine, ByteArray>?>(null) }
    val list = rememberLazyListState()
    val drag = remember { Animatable(0f) }
    BackHandler { if (reply != null) reply = null else onBack() }
    // The composer must sit on the keyboard: while this chat is open the window resizes for the keyboard instead of
    // sliding the whole page up (the rest of the app keeps its own keyboard behaviour).
    DisposableEffect(Unit) {
        val w = generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()?.window
        val before = w?.attributes?.softInputMode
        w?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose { if (w != null && before != null) w.setSoftInputMode(before) }
    }
    DisposableEffect(c.id) { ChatState.openId = c.id; onDispose { if (ChatState.openId == c.id) ChatState.openId = null; ChatReads.mark(ctx, c.id) } }
    LaunchedEffect(c.id, c.ttlH) { if (Feature.smallSync) Social.follow(c).collect { lines = it; ChatReads.mark(ctx, c.id) } else while (true) { runCatching { Social.lines(c) }.getOrNull()?.let { lines = it; ChatReads.mark(ctx, c.id) }; delay(3_000) } }
    // Newest at the bottom (the list is drawn bottom-up, so it stays on the newest message when the keyboard opens).
    val rows = remember(lines) {
        val out = ArrayList<Any>()
        var prevDay = -1; var prevFrom = ""
        lines.forEach { l ->
            val d = dayKey(l.at)
            if (d != prevDay) { out += "day:${dayLabel(l.at)}"; prevDay = d; prevFrom = "" }
            out += l to (l.from != prevFrom)
            prevFrom = if (l.system) "" else l.from
        }
        out.asReversed().toList()
    }
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) list.animateScrollToItem(0) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        sending = true
        scope.launch {
            val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { photoUpTo3Mb(ctx, uri) }
            val ok = bytes != null && Social.postPhoto(c, bytes)
            sending = false
            if (!ok) Snack.show("Couldn't send the photo") else lines = Social.after(c, lines)
        }
    }
    fun send() {
        val t = text.trim(); if (t.isEmpty()) return
        val r = reply
        val full = if (r != null) "↪ ${if (r.from == Social.me) "You" else r.name.ifBlank { "Them" }}: ${(parseQuote(r.text)?.body ?: if (r.img) "📷 Photo" else r.text).replace('\n', ' ').take(80)}\n$t" else t
        text = ""; reply = null
        // shows at once, then the real list replaces it
        lines = lines + SocialLine("local-${System.nanoTime()}", Social.me, "", full, false, System.currentTimeMillis(), false)
        scope.launch { if (Social.post(c, full)) lines = Social.after(c, lines) else Snack.show("Not sent — check the connection") }
    }
    val tint by Liquid.tint.collectAsState()
    Box(Modifier.fillMaxSize().graphicsLayer { translationX = drag.value }
        .background(Brush.verticalGradient(listOf(Color(0xFF0B0C11), tint.copy(alpha = 0.22f).compositeOver(Color(0xFF0B0C11)), Color(0xFF07080C))))
        .pointerInput(Unit) {
            // swipe from the left edge to go back
            var fromEdge = false
            detectHorizontalDragGestures(
                onDragStart = { o -> fromEdge = o.x < 28.dp.toPx() },
                onDragEnd = { if (fromEdge && drag.value > size.width * 0.3f) scope.launch { drag.animateTo(size.width.toFloat(), spring(dampingRatio = 1f, stiffness = 500f)); onBack() } else scope.launch { drag.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 400f)) } },
                onDragCancel = { scope.launch { drag.animateTo(0f) } },
            ) { ch, dx -> if (fromEdge) { ch.consume(); scope.launch { drag.snapTo((drag.value + dx).coerceAtLeast(0f)) } } }
        }) {
        Column(Modifier.fillMaxSize()) {
            // Header
            Row(Modifier.fillMaxWidth().background(Color(0xE6101116)).statusBarsPadding().padding(start = 4.dp, end = 6.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBack), Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                Initial(c.other(), 40)
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(c.title(), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (c.group) c.members.values.joinToString(", ") else "Messages clear after ${keepLabel(c.ttlH)}", fontSize = 12.sp, color = Color(0x99FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box {
                    Box(Modifier.size(42.dp).clip(CircleShape).clickable { keepMenu = true }, Alignment.Center) { Icon(Icons.Default.MoreVert, "More", tint = Color.White) }
                    DropdownMenu(keepMenu, { keepMenu = false }) {
                        if (!c.group) listOf(24, 72, 120, 168).forEach { h ->
                            DropdownMenuItem(text = { Text("Clear after ${keepLabel(h)}" + if (h == c.ttlH) "  ✓" else "") },
                                onClick = { keepMenu = false; scope.launch { Social.setKeep(c, h); c = c.copy(ttlH = h); lines = Social.lines(c) } })
                        }
                        DropdownMenuItem(text = { Text("Copy chat") }, onClick = { keepMenu = false; clip.setText(AnnotatedString(lines.filter { !it.system && !it.img }.joinToString("\n") { "${if (it.from == Social.me) "You" else it.name}: ${it.text}" })) })
                    }
                }
            }
            // Messages
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = true, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)) {
                items(rows.size, key = { i -> rows[i].let { r -> if (r is String) "$r#$i" else (r as Pair<*, *>).let { (it.first as SocialLine).id } } }) { i ->
                    val r = rows[i]
                    if (r is String) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) {
                            Text(r.removePrefix("day:"), Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xCC1B1E25)).padding(horizontal = 12.dp, vertical = 5.dp), fontSize = 12.sp, color = Color(0xCCFFFFFF))
                        }
                        return@items
                    }
                    val pr = r as Pair<*, *>; val l = pr.first as SocialLine; val firstOfRun = pr.second as Boolean
                    if (l.system) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), Alignment.Center) {
                            Text(l.text, Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x991B1E25)).padding(horizontal = 12.dp, vertical = 5.dp), fontSize = 11.5.sp, color = Color(0xB3FFFFFF))
                        }
                        return@items
                    }
                    Bubble(l, c.group, firstOfRun,
                        onReply = { reply = l; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onLong = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); menuFor = l },
                        onPhoto = { scope.launch { Social.photo(c, l)?.let { viewing = l to it } ?: Snack.show("This photo is no longer available") } })
                    if (menuFor?.id == l.id) DropdownMenu(true, { menuFor = null }) {
                        DropdownMenuItem(text = { Text("Reply") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.Reply, null) }, onClick = { reply = l; menuFor = null })
                        if (!l.img) DropdownMenuItem(text = { Text("Copy") }, onClick = { clip.setText(AnnotatedString(parseQuote(l.text)?.body ?: l.text)); menuFor = null })
                    }
                }
            }
            // Composer: sits right on top of the keyboard (or the navigation bar when it is closed).
            Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(Color(0xFF1C1F26))) {
                        reply?.let { r ->
                            Row(Modifier.padding(start = 8.dp, end = 4.dp, top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x22FFFFFF)), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width(4.dp).height(44.dp).background(ChatGreen))
                                Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
                                    Text(if (r.from == Social.me) "You" else r.name, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = ChatGreen)
                                    Text(if (r.img) "📷 Photo" else (parseQuote(r.text)?.body ?: r.text), fontSize = 13.sp, color = Color(0xB3FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Box(Modifier.size(32.dp).clip(CircleShape).clickable { reply = null }, Alignment.Center) { Icon(Icons.Default.Close, "Cancel reply", Modifier.size(18.dp), tint = Color(0xB3FFFFFF)) }
                            }
                        }
                        Row(verticalAlignment = Alignment.Bottom) {
                            Box(Modifier.weight(1f).padding(start = 18.dp, top = 13.dp, bottom = 13.dp, end = 6.dp)) {
                                if (text.isEmpty()) Text("Message", color = Color(0x80FFFFFF), fontSize = 16.sp)
                                BasicTextField(text, { text = it.take(1000) }, textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(ChatGreen),
                                    maxLines = 6, modifier = Modifier.fillMaxWidth())
                            }
                            if (!c.group) Box(Modifier.padding(bottom = 4.dp, end = 4.dp).size(40.dp).clip(CircleShape).clickable(enabled = !sending) { pick.launch("image/*") }, Alignment.Center) {
                                if (sending) androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                                else Icon(Icons.Default.Image, "Send a view-once photo", Modifier.size(22.dp), tint = Color(0xB3FFFFFF))
                            }
                        }
                    }
                    val canSend = text.isNotBlank()
                    val s by androidx.compose.animation.core.animateFloatAsState(if (canSend) 1f else 0.82f, spring(dampingRatio = 0.5f, stiffness = 600f), label = "sendPop")
                    Box(Modifier.padding(start = 6.dp).size(50.dp).graphicsLayer { scaleX = s; scaleY = s }.clip(CircleShape).background(if (canSend) ChatGreen else Color(0xFF2A2E36))
                        .clickable(enabled = canSend) { send() }, Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.Send, "Send", Modifier.size(22.dp).offset(x = 2.dp), tint = if (canSend) Color.White else Color(0x80FFFFFF))
                    }
                }
            }
        }
    }
    viewing?.let { (l, bytes) -> OnceViewer(bytes) { viewing = null; scope.launch { Social.photoSeen(c, l); lines = Social.after(c, lines) } } }
}

/** One message: tail on the first of a run, time and ticks inside, swipe right to reply. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(l: SocialLine, group: Boolean, first: Boolean, onReply: () -> Unit, onLong: () -> Unit, onPhoto: () -> Unit) {
    val mine = l.from == Social.me
    val pull = remember(l.id) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val q = parseQuote(l.text)
    Box(Modifier.fillMaxWidth().padding(top = if (first) 6.dp else 1.5.dp)
        .pointerInput(l.id) {
            val limit = 72.dp.toPx(); var buzzed = false
            detectHorizontalDragGestures(
                onDragStart = { buzzed = false },
                onDragEnd = { if (pull.value > limit * 0.75f) onReply(); scope.launch { pull.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 500f)) } },
                onDragCancel = { scope.launch { pull.animateTo(0f) } },
            ) { ch, dx ->
                if (dx > 0 || pull.value > 0f) { ch.consume(); scope.launch { pull.snapTo((pull.value + dx * 0.6f).coerceIn(0f, limit)) } }
                if (!buzzed && pull.value > limit * 0.75f) { buzzed = true; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
            }
        }) {
        // the reply arrow that shows while you pull
        Icon(Icons.AutoMirrored.Filled.Reply, null, Modifier.align(Alignment.CenterStart).padding(start = 6.dp).size(22.dp)
            .graphicsLayer { alpha = (pull.value / 72.dp.toPx()).coerceIn(0f, 1f); scaleX = alpha; scaleY = alpha }, tint = Color(0xCCFFFFFF))
        Box(Modifier.fillMaxWidth().offset { androidx.compose.ui.unit.IntOffset(pull.value.roundToInt(), 0) }, if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
            val shape = when {
                !first -> RoundedCornerShape(18.dp)
                mine -> RoundedCornerShape(18.dp, 4.dp, 18.dp, 18.dp)
                else -> RoundedCornerShape(4.dp, 18.dp, 18.dp, 18.dp)
            }
            Column(Modifier.padding(start = if (mine) 56.dp else 0.dp, end = if (mine) 0.dp else 56.dp).widthIn(min = 72.dp, max = 300.dp).clip(shape)
                .background(if (mine) MineBubble else TheirBubble)
                .combinedClickable(onClick = { if (l.img && !mine && !l.seen) onPhoto() }, onLongClick = onLong)
                .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 5.dp)) {
                if (group && !mine && first) Text(l.name, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFF9AA1))
                if (q != null) Row(Modifier.padding(top = 2.dp, bottom = 4.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x33000000))) {
                    Box(Modifier.width(3.dp).height(38.dp).background(ChatGreen))
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                        Text(q.who, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ChatGreen, maxLines = 1)
                        Text(q.what, fontSize = 12.5.sp, color = Color(0xB3FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                val body = when {
                    l.img && mine -> if (l.seen) "📷 Photo · opened" else "📷 Photo · view once"
                    l.img -> if (l.seen) "📷 Photo · opened" else "📷 Tap to view once"
                    else -> q?.body ?: l.text
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(body, Modifier.weight(1f, fill = false), fontSize = 15.5.sp, color = Color.White, lineHeight = 21.sp,
                        fontWeight = if (l.img) FontWeight.SemiBold else FontWeight.Normal)
                    Spacer(Modifier.width(8.dp))
                    Row(Modifier.padding(bottom = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(clock(l.at), fontSize = 11.sp, color = Color(0x99FFFFFF))
                        if (mine) Text(if (l.id.startsWith("local-")) " 🕓" else if (l.seen) " ✓✓" else " ✓", fontSize = 11.5.sp, color = if (l.seen) Seen else Color(0x99FFFFFF))
                    }
                }
            }
        }
    }
}

private fun Color.compositeOver(bg: Color): Color = Color(red * alpha + bg.red * (1 - alpha), green * alpha + bg.green * (1 - alpha), blue * alpha + bg.blue * (1 - alpha), 1f)
