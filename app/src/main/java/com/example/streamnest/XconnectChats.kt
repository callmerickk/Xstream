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
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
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
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Constraints
import com.example.streamnest.xconnect.XcRich
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

/*
 * 0.9.41 (the owner's final preview): new bubbles grow out of the message box, reactions pop up one after another, the
 * left button opens emoji, GIFs and stickers where the keyboard sits, + paperclip, camera and a round mic.
 * Xconnect X2 (duet-xconnect.md): the chat list and the chat screen, UI only, on [XcStore] (FakeXcStore in this build).
 * List: search, filters, online dot, unread badges, ticks. Chat: encryption notice, date chips, grouped bubbles with
 * tails, replies (swipe right or long-press), reactions, photo and voice-note bubbles, typing dots, the safety-number
 * sheet, and a composer that sits on the keyboard (WindowInsets.ime.union(navigationBars), reverseLayout list,
 * adjustResize in the manifest) whose button is a mic when the box is empty (hold to record, slide to cancel) and send
 * when there is text.
 */

private val Mine = Color(0xFF4A0D16)
private val Their = Color(0xFF1A1E26)
// 0.9.34: Xstream's own look (deep ruby glass), not WhatsApp green.
private val MineBrush = Brush.linearGradient(listOf(Color(0xFF7A1424), Color(0xFF4A0D16), Color(0xFF2E0810)))
private val TheirBrush = Brush.linearGradient(listOf(Color(0xFF22252E), Color(0xFF16181F)))
private val NoticeYellow = Color(0xFFFFB8AE)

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
internal fun xcClock(t: Long) = clock(t)
private fun clock(t: Long) = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(t))
internal fun xcListTime(t: Long): String = listTime(t)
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
internal fun XcAvatar(name: String, color: Color, online: Boolean, size: androidx.compose.ui.unit.Dp = 50.dp, uid: String = "") {
    Box(Modifier.size(size)) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(color), Alignment.Center) {
            Text(name.take(1), fontWeight = FontWeight.ExtraBold, color = Color(0xFF0B0D11), fontSize = (size.value * 0.36f).sp)
            XcFace(uid)
        }
        val dot = if (size < 44.dp) 10.dp else 12.dp
        if (online) Box(Modifier.align(Alignment.BottomEnd).padding(1.dp).size(dot).clip(CircleShape).background(XcColors.Bg).padding(2.dp).clip(CircleShape).background(if (XcSurf.look) Color(0xFF35C46B) else XcColors.Accent))
    }
}

@Composable
internal fun Ticks(t: XcTick, size: Int = 12) {
    when (t) {
        XcTick.Pending -> Text("🕓", fontSize = (size - 2).sp, color = XcColors.Sub)
        XcTick.Sent -> Text("✓", fontSize = size.sp, color = XcColors.Sub)
        XcTick.Delivered -> Text("✓✓", fontSize = size.sp, color = XcColors.Sub, letterSpacing = (-2).sp)
        XcTick.Read -> Text("✓✓", fontSize = size.sp, color = XcColors.Seen, letterSpacing = (-2).sp)
    }
}

private fun chatColor(c: XcChat) = Color(c.color)

// ───────────────────────────── Chat list ─────────────────────────────

/** The Chats tab: brand bar is drawn by the shell; this is search, filters, archived and pinned chats, and the list. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun XcChatList(store: XcStore, query: String, onQuery: (String) -> Unit, filter: String, onFilter: (String) -> Unit, bottomPad: androidx.compose.ui.unit.Dp = 110.dp, onOpen: (String) -> Unit) {
    val chats by store.chats.collectAsState()
    var showArchived by rememberSaveable { mutableStateOf(false) }
    XcPages(if (showArchived) Unit else null, { showArchived = false }, Modifier.fillMaxSize(), base = { XcChatPart(store, chats, false, { showArchived = it }, query, onQuery, filter, onFilter, bottomPad, onOpen) }) {
        Box(Modifier.fillMaxSize().background(XcColors.Bg)) { XcChatPart(store, chats, true, { showArchived = it }, query, onQuery, filter, onFilter, bottomPad, onOpen) }
    }
}

/** The list itself, or the archived chats that slide over it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun XcChatPart(store: XcStore, chats: List<XcChat>, showArchived: Boolean, onArchived: (Boolean) -> Unit, query: String, onQuery: (String) -> Unit, filter: String, onFilter: (String) -> Unit, bottomPad: androidx.compose.ui.unit.Dp, onOpen: (String) -> Unit) {
    val haptic = LocalHapticFeedback.current
    var menuFor by remember { mutableStateOf<String?>(null) }
    // 0.9.84 (C): choosing several chats (Select in a chat's menu); a tap then adds or takes away.
    var chosen by remember { mutableStateOf<List<String>>(emptyList()) }
    var askDel by remember { mutableStateOf<List<String>>(emptyList()) }
    BackHandler(chosen.isNotEmpty()) { chosen = emptyList() }
    fun flip(id: String) { chosen = if (id in chosen) chosen - id else chosen + id }
    val archivedChats = chats.filter { it.archived }
    val unreadChats = chats.count { it.unread > 0 && !it.archived }
    val shown = chats.filter { c ->
        val q = query.trim()
        (c.archived == showArchived) &&
        (q.isEmpty() || c.name.contains(q, true) || (c.last?.summary()?.contains(q, true) == true)) && when (filter) {
            "Unread" -> c.unread > 0
            "Groups" -> c.group
            "Favourites" -> c.favourite
            else -> true
        }
    }.sortedWith(compareByDescending<XcChat> { it.pinned && !showArchived }.thenByDescending { it.last?.at ?: 0L })
    Column(Modifier.fillMaxSize()) {
        if (chosen.isNotEmpty()) {
            val on = chats.filter { it.id in chosen }
            Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(XcColors.Card).padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                XcBarIcon(Icons.Filled.Close, "Stop choosing") { chosen = emptyList() }
                Text("${chosen.size}", Modifier.weight(1f).padding(start = 4.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                val allPinned = on.isNotEmpty() && on.all { it.pinned }
                if (!showArchived) XcBarIcon(Icons.Outlined.PushPin, if (allPinned) "Unpin" else "Pin") { on.filter { it.pinned == allPinned }.forEach { store.togglePin(it.id) }; XcToast.show(if (allPinned) "Unpinned" else "Pinned to the top"); chosen = emptyList() }
                val allMuted = on.isNotEmpty() && on.all { it.muted }
                XcBarIcon(Icons.AutoMirrored.Outlined.VolumeOff, if (allMuted) "Unmute" else "Mute") { on.filter { it.muted == allMuted }.forEach { store.toggleMute(it.id) }; XcToast.show(if (allMuted) "Notifications on" else "Muted"); chosen = emptyList() }
                XcBarIcon(Icons.Outlined.DoneAll, "Mark as read") { on.forEach { store.markRead(it.id) }; XcToast.show("Marked as read"); chosen = emptyList() }
                XcBarIcon(Icons.Outlined.Archive, if (showArchived) "Unarchive" else "Archive") { on.forEach { store.toggleArchive(it.id) }; XcToast.show(if (showArchived) "Back in your chats" else if (on.size > 1) "${on.size} chats archived" else "Chat archived"); chosen = emptyList() }
                XcBarIcon(Icons.Outlined.Delete, "Delete") { askDel = chosen }
            }
        } else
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
        if (showArchived) Row(Modifier.fillMaxWidth().clickable { onArchived(false) }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to chats", tint = Color.White)
            Text("Archived", Modifier.padding(start = 12.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
        } else Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Filters
            listOf("All", "Unread", "Favourites", "Groups").forEach { f ->
                val on = f == filter
                val label = if (f == "Unread" && unreadChats > 0) "Unread $unreadChats" else f
                Text(
                    label,
                    Modifier.clip(CircleShape).background(if (on) Color(0x29E8323F) else Color(0x0FFFFFFF))
                        .then(if (on) Modifier.border(1.dp, Color(0x59E8323F), CircleShape) else Modifier)
                        .clickable { onFilter(f) }.padding(horizontal = 13.dp, vertical = 6.dp),
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) XcColors.Accent else Color.White,
                )
            }
        }
        if (shown.isEmpty() && (showArchived || archivedChats.isEmpty() || filter != "All")) {
            Text(
                when { showArchived -> "No archived chats"; query.isNotBlank() -> "No chats match \"${query.trim()}\""; filter == "Unread" -> "No unread chats"; filter == "Groups" -> "No groups yet"; filter == "Favourites" -> "No favourites yet. Long-press a chat to add it."; else -> "No chats yet" },
                Modifier.fillMaxWidth().padding(32.dp), color = XcColors.Sub, fontSize = 14.sp, textAlign = TextAlign.Center,
            )
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomPad)) {
            if (!showArchived && archivedChats.isNotEmpty() && filter == "All" && query.isBlank()) item(key = "archived") {
                val n = archivedChats.count { it.unread > 0 }
                Row(Modifier.animateItem().fillMaxWidth().clickable { onArchived(true) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(50.dp), Alignment.Center) { Icon(Icons.Outlined.Archive, null, Modifier.size(24.dp), tint = XcColors.Accent) }
                    Text("Archived", Modifier.weight(1f).padding(start = 13.dp), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White)
                    Text(if (n > 0) "$n" else "${archivedChats.size}", fontSize = 13.sp, color = if (n > 0) XcColors.Accent else XcColors.Sub)
                }
            }
            items(shown, key = { it.id }) { c ->
                Box(Modifier.animateItem()) {
                var spot by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
                Row(
                    Modifier.fillMaxWidth()
                        .onGloballyPositioned { spot = it }.graphicsLayer { alpha = if (XcDrop.id == c.id) 0.3f else 1f }
                        // Tap: open. Hold: the menu. Hold and move: the chat follows the finger; on the title it goes to the private space.
                        .background(if (c.id in chosen) Color(0x24E8323F) else Color.Transparent)
                        .semantics(mergeDescendants = true) { onClick(if (chosen.isNotEmpty()) "Choose" else "Open") { if (chosen.isNotEmpty()) flip(c.id) else onOpen(c.id); true }; onLongClick("Options") { menuFor = c.id; true } }
                        .pointerInput(c.id, c.name) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                var cancelled = false
                                val up = try { withTimeout(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation().also { if (it == null) cancelled = true } } } catch (_: androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException) { null }
                                if (up != null) { up.consume(); if (chosen.isNotEmpty()) flip(c.id) else onOpen(c.id); return@awaitEachGesture }
                                if (chosen.isNotEmpty()) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); flip(c.id); waitForUpOrCancellation(); return@awaitEachGesture }
                                if (cancelled) return@awaitEachGesture
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                var moved = false
                                while (true) {
                                    val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) { ch.consume(); break }
                                    if (!moved && (ch.position - down.position).getDistance() > viewConfiguration.touchSlop) { moved = true; XcDrop.start(c.id, c.name, c.color, if (c.group) "" else c.peer) }
                                    if (moved) spot?.takeIf { it.isAttached }?.let { XcDrop.move(it.localToRoot(ch.position)) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
                                    ch.consume()
                                }
                                if (!moved) menuFor = c.id else XcDrop.end()
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        XcAvatar(c.name, chatColor(c), c.online, uid = if (c.group) "" else c.peer)
                        if (c.id in chosen) Box(Modifier.align(Alignment.BottomEnd).size(20.dp).clip(CircleShape).background(XcColors.Accent).border(2.dp, XcColors.Bg, CircleShape), Alignment.Center) { Icon(Icons.Filled.Check, "Chosen", Modifier.size(13.dp), tint = Color.White) }
                    }
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.name, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White)
                            if (c.favourite) Text("★ ", fontSize = 11.sp, color = XcColors.Sub)
                            Text(c.last?.let { listTime(it.at) } ?: "", fontSize = 12.sp, color = if (c.unread > 0 && !c.muted) XcColors.Accent else XcColors.Sub)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val l = c.last
                            when {
                                c.typing.isNotEmpty() -> Text(if (c.group) "${c.typing} is typing…" else "typing…", Modifier.weight(1f), fontSize = 14.sp, color = XcColors.Accent, maxLines = 1)
                                l == null -> Text(if (store.encrypted) "🔒 Messages are encrypted" else if (c.group) "Say hello to the group 👋" else "Say hello 👋",
                                    Modifier.weight(1f), fontSize = 14.sp, color = XcColors.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                else -> {
                                    if (l.mine) { Ticks(l.tick, 13); Spacer(Modifier.width(4.dp)) }
                                    val who = when { c.group && l.mine -> "You: "; c.group -> "${l.fromName}: "; else -> "" }
                                    Text(who + l.summary().replace('\n', ' '), Modifier.weight(1f), fontSize = 14.sp, color = XcColors.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (c.muted) Icon(Icons.AutoMirrored.Outlined.VolumeOff, "Muted", Modifier.padding(start = 6.dp).size(16.dp), tint = XcColors.Sub)
                            if (c.pinned && !showArchived) Icon(Icons.Outlined.PushPin, "Pinned", Modifier.padding(start = 6.dp).size(16.dp).graphicsLayer { rotationZ = 45f }, tint = XcColors.Sub)
                            if (c.unread > 0) Box(
                                Modifier.padding(start = 6.dp).defaultMinSize(minWidth = 21.dp).height(21.dp).clip(RoundedCornerShape(11.dp))
                                    .background(if (c.muted) XcColors.Sub else XcColors.Accent).padding(horizontal = 6.dp),
                                Alignment.Center,
                            ) { Text("${c.unread}", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, color = XcColors.OnAccent) }
                        }
                    }
                }
                // Long-press: pin, favourite, mute, archive
                DropdownMenu(menuFor == c.id, { menuFor = null }, Modifier.background(XcColors.Card), offset = androidx.compose.ui.unit.DpOffset(72.dp, 0.dp)) {
                    fun item(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, done: String, act: () -> Unit) =
                        @Composable { DropdownMenuItem(text = { Text(label, color = Color.White) }, leadingIcon = { Icon(icon, null, tint = Color.White) }, onClick = { act(); menuFor = null; XcToast.show(done) }) }
                    DropdownMenuItem(text = { Text("Select", color = Color.White) }, leadingIcon = { Icon(Icons.Outlined.CheckCircle, null, tint = Color.White) }, onClick = { menuFor = null; chosen = listOf(c.id) })
                    if (!c.archived) item(if (c.pinned) "Unpin" else "Pin", Icons.Outlined.PushPin, if (c.pinned) "Unpinned" else "Pinned to the top") { store.togglePin(c.id) }()
                    item(if (c.favourite) "Remove from Favourites" else "Add to Favourites", Icons.Outlined.StarOutline, if (c.favourite) "Removed from Favourites" else "Added to Favourites ★") { store.toggleFavourite(c.id) }()
                    item(if (c.muted) "Unmute" else "Mute", Icons.AutoMirrored.Outlined.VolumeOff, if (c.muted) "Notifications on" else "Muted") { store.toggleMute(c.id) }()
                    item(if (c.archived) "Unarchive" else "Archive", Icons.Outlined.Archive, if (c.archived) "Back in your chats" else "Chat archived") { store.toggleArchive(c.id) }()
                }
                }
            }
        }
    }
    if (askDel.isNotEmpty()) {
        val n = askDel.size
        AlertDialog(onDismissRequest = { askDel = emptyList() }, containerColor = XcColors.Card,
            title = { Text(if (n == 1) "Delete this chat?" else "Delete $n chats?", color = Color.White) },
            text = { Text("Only on this phone: ${if (n == 1) "the other side keeps it" else "the others keep theirs"}. A new message brings a chat back.", color = XcColors.Sub) },
            confirmButton = { TextButton({ store.deleteChats(askDel); XcToast.show(if (n == 1) "Chat deleted on this phone" else "$n chats deleted on this phone"); askDel = emptyList(); chosen = emptyList() }) { Text("Delete", color = XcColors.Red) } },
            dismissButton = { TextButton({ askDel = emptyList() }) { Text("Cancel", color = Color.White) } })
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
internal object XcVoicePlayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var playing by mutableStateOf<String?>(null); private set
    var progress by mutableFloatStateOf(0f); private set
    /** 1×, 1.5× or 2×, kept for the next note too. */
    var speed by mutableFloatStateOf(1f); private set
    fun nextSpeed() {
        speed = when (speed) { 1f -> 1.5f; 1.5f -> 2f; else -> 1f }
        mp?.let { p -> runCatching { p.playbackParams = p.playbackParams.setSpeed(speed) } }
    }
    private var mp: MediaPlayer? = null
    private var job: Job? = null

    fun toggle(id: String, v: XcVoice) {
        if (playing == id) { stop(); return }
        stop()
        val path = v.file
        if (path != null) {
            val p = runCatching { MediaPlayer().apply { setDataSource(path); prepare(); if (speed != 1f) playbackParams = playbackParams.setSpeed(speed); start() } }.getOrNull()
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

    fun seek(p: Float) { val m = mp ?: return; runCatching { m.seekTo((p.coerceIn(0f, 0.99f) * m.duration).toInt()) }; progress = p.coerceIn(0f, 1f) }
    fun stop() { job?.cancel(); job = null; release() }

    private fun release() { mp?.let { runCatching { it.stop() }; runCatching { it.release() } }; mp = null; playing = null; progress = 0f }
}

// ───────────────────────────── Chat screen ─────────────────────────────

internal val reactionList = listOf("❤️", "👍", "😂", "😮", "😢", "🙏")

/** 0.9.49: the floating bars: see-through enough for the background, dark enough to read on. */
private val XcBar = Color(0xEB17131A)
private val XcBarLine = Color(0x1FFFFFFF)

@Composable
private fun XcBarIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).xcPress(onClick), Alignment.Center) { Icon(icon, desc, Modifier.size(22.dp), tint = Color.White) }
}

@Composable
private fun SheetRow(text: String, colour: Color, onClick: () -> Unit) {
    Text(text, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 8.dp), fontSize = 17.sp, color = colour)
}

/** The reactions beside a held message: your favourites first, then the usual ones, then any emoji. */
@Composable
private fun XcQuickReact(m: XcMessage, open: Boolean, onGone: () -> Unit, top: androidx.compose.ui.unit.Dp, onPick: (String) -> Unit, onMore: () -> Unit) {
    val ctx = LocalContext.current
    val d = androidx.compose.ui.platform.LocalDensity.current
    val topPx = with(d) { top.roundToPx() }; val gap = with(d) { 6.dp.roundToPx() }
    val where = remember(m.id, topPx) { object : androidx.compose.ui.window.PopupPositionProvider {
        override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize, layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize): IntOffset {
            val above = anchorBounds.top - popupContentSize.height - gap; val below = anchorBounds.bottom + gap
            val y = if (above >= topPx) above else if (below + popupContentSize.height < windowSize.height * 3 / 4) below else topPx
            return IntOffset(if (m.mine) (anchorBounds.right - popupContentSize.width).coerceAtLeast(gap) else anchorBounds.left, y)
        }
    } }
    val favs = remember { XcEmojiFav.get(ctx) }
    val all = remember(favs) { favs + reactionList.filter { it !in favs } }
    androidx.compose.ui.window.Popup(where, properties = androidx.compose.ui.window.PopupProperties(focusable = false, dismissOnClickOutside = false)) {
        val born = remember { Animatable(0f) }
        LaunchedEffect(open) { if (open) born.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 460f)) else { born.animateTo(0f, spring(dampingRatio = 1f, stiffness = 900f)); onGone() } }
        Row(Modifier.graphicsLayer { transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (m.mine) 1f else 0f, 1f); scaleX = 0.6f + 0.4f * born.value; scaleY = scaleX; alpha = born.value.coerceIn(0f, 1f) }
            .clip(CircleShape).background(Color(0xFA221D26)).border(1.dp, Color(0x26FFFFFF), CircleShape).padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.widthIn(max = 262.dp).horizontalScroll(rememberScrollState())) {
                all.forEach { e ->
                    val on = m.reactions[e]?.contains(XcStore.ME) == true
                    Box(Modifier.size(43.dp).clip(CircleShape).background(if (on) Color(0x40E8323F) else Color.Transparent).xcPress { onPick(e) }, Alignment.Center) { Text(e, fontSize = 25.sp, maxLines = 1) }
                }
            }
            Box(Modifier.padding(start = 3.dp).size(38.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).xcPress(onMore), Alignment.Center) { Icon(Icons.Filled.Add, "Any emoji", Modifier.size(21.dp), tint = Color.White) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun XcChatScreen(store: XcStore, chatId: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val clip = LocalClipboardManager.current
    val focusMan = androidx.compose.ui.platform.LocalFocusManager.current
    val chats by store.chats.collectAsState()
    val chat = chats.firstOrNull { it.id == chatId } ?: run { LaunchedEffect(Unit) { onBack() }; return }
    val allMessages by store.messages(chatId).collectAsState()
    var text by rememberSaveable(chatId) { mutableStateOf("") }
    var reply by remember { mutableStateOf<XcQuote?>(null) }
    // 0.9.49: the held messages (their ids), what to change, what is about to be deleted for both (5 s to undo).
    var picked by remember(chatId) { mutableStateOf<List<String>>(emptyList()) }
    var editing by remember { mutableStateOf<XcMessage?>(null) }
    var reactTo by remember { mutableStateOf<String?>(null) }
    var going by remember(chatId) { mutableStateOf<List<String>>(emptyList()) }
    var askDelete by remember { mutableStateOf<List<XcMessage>>(emptyList()) }
    var safety by remember { mutableStateOf(false) }
    val cloud = store.editable && !store.encrypted   // the friends' chats (their encryption is XcE2e)
    val keysChanged by XcE2e.changed.collectAsState()
    val keyNews = remember(keysChanged, chatId) { if (cloud) XcE2e.news(chatId) else "" }
    var viewing by remember { mutableStateOf<XcMessage?>(null) }
    var attach by remember { mutableStateOf(false) }
    // 0.9.33 (batch 2 B2): search in chat, forward, message info, chat info (media, links, docs, mute, wallpaper, disappearing).
    var searching by remember { mutableStateOf(false) }
    var searchQ by remember { mutableStateOf("") }
    var searchAt by remember { mutableIntStateOf(0) }
    var forwardOf by remember { mutableStateOf<List<XcMessage>?>(null) }   // 0.9.84 (C): one or several, in their order
    var infoOf by remember { mutableStateOf<XcMessage?>(null) }
    var chatInfo by remember { mutableStateOf(false) }
    var headMenu by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    // 0.9.76 Surf UI: the friend's light, the lifted message, what the paperclip opens.
    val look = XcSurf.look
    val light = XcLights.of(chat)
    val bub = XcBubble.light(chat, light)   // 0.9.83 (C10): your bubbles and the mic take your colour
    val panels = if (look) LocalSurfPanels.current else null
    var held by remember(chatId) { mutableStateOf<XcMessage?>(null) }
    val lift = remember { Animatable(0f) }
    var pickSong by remember { mutableStateOf(false) }; var pickFilm by remember { mutableStateOf(false) }; var makePoll by remember { mutableStateOf(false) }
    val nowList by XcNow.list.collectAsState()
    val messages = remember(allMessages, going) { if (going.isEmpty()) allMessages else allMessages.filter { it.id !in going } }
    val goingNow by rememberUpdatedState(going)
    // 0.9.83 (C9): the pinned message: the newest pin the chat shares, else the one kept on this phone.
    val pinTick by XcPins.changed.collectAsState()
    val pinned = remember(messages, pinTick) { messages.filter { it.pinnedAt > 0L }.maxByOrNull { it.pinnedAt } ?: XcPins.of(ctx, chatId)?.let { id -> messages.firstOrNull { it.id == id } } }
    val lastHeld = remember { arrayOf("") }
    LaunchedEffect(going) { if (going.isNotEmpty()) { delay(5_000); store.deleteForAll(chatId, going); going = emptyList() } }
    LaunchedEffect(messages) { if (picked.any { p -> messages.none { it.id == p } }) picked = picked.filter { p -> messages.any { it.id == p } } }

    DisposableEffect(chatId) { store.opened(chatId); onDispose { if (goingNow.isNotEmpty()) store.deleteForAll(chatId, goingNow); store.closed(chatId); XcVoicePlayer.stop() } }
    // The page itself, its sheets and the photo answer the back gesture on their own (XcSlide.kt); this is what is left.
    BackHandler(picked.isNotEmpty() || editing != null || searching || reply != null) { when { picked.isNotEmpty() -> picked = emptyList(); editing != null -> { editing = null; text = "" }
        searching -> { searching = false; searchQ = "" }; else -> reply = null } }

    // Oldest first: the notice, then each day's chip and its messages; the list is drawn bottom-up (reverseLayout),
    // so it stays on the newest message when the keyboard opens.
    // 0.9.81 Surf UI: calls with this friend stand between the messages, where they happened.
    val allCalls by XcCalls.history.collectAsState()
    val calls = remember(allCalls, chat.peer, look) { if (!look || chat.group || chat.peer.isBlank() || !Feature.xcCalls) emptyList() else allCalls.filter { it.peer == chat.peer }.sortedBy { it.at } }
    val rows: List<Any> = remember(messages, calls) {
        val out = ArrayList<Any>()
        out += "e2e"
        var prevDay = -1; var prevFrom = ""
        var c = 0
        fun callsUntil(t: Long) { while (c < calls.size && calls[c].at < t) { val r = calls[c++]; val d = dayKey(r.at); if (d != prevDay) { out += "day:${dayLabel(r.at)}"; prevDay = d }; out += r; prevFrom = "" } }
        messages.forEach { m ->
            callsUntil(m.at)
            val d = dayKey(m.at)
            if (d != prevDay) { out += "day:${dayLabel(m.at)}"; prevDay = d; prevFrom = "" }
            out += m to (m.from != prevFrom)
            prevFrom = m.from
        }
        callsUntil(Long.MAX_VALUE)
        out.asReversed().toList()
    }
    val hits: List<Int> = remember(rows, searchQ) {
        val q = searchQ.trim(); if (q.length < 2) emptyList()
        else rows.indices.filter { i -> ((rows[i] as? Pair<*, *>)?.first as? XcMessage)?.text?.contains(q, true) == true }
    }
    // rows are newest first: the first hit is the newest match; +1 for the typing row at the top of the list
    LaunchedEffect(hits, searchAt) { hits.getOrNull(searchAt)?.let { list.animateScrollToItem(it + 1) } }
    LaunchedEffect(messages.size, calls.size) { if (messages.isNotEmpty() && !searching) list.animateScrollToItem(0) }
    LaunchedEffect(chat.typing.isNotEmpty()) { if (chat.typing.isNotEmpty() && list.firstVisibleItemIndex <= 1) list.animateScrollToItem(0) }

    /** A photo that is about to be sent: it asks how. */
    var askPhoto by rememberSaveable { mutableStateOf<String?>(null) }
    fun offer(uri: Uri) {
        val r = reply; reply = null
        scope.launch {
            val f = withContext(Dispatchers.IO) {
                runCatching {
                    val out = File(File(ctx.cacheDir, "xc-photos").apply { mkdirs() }, "${UUID.randomUUID()}.jpg")
                    ctx.contentResolver.openInputStream(uri)?.use { i -> out.outputStream().use { i.copyTo(it) } } ?: return@runCatching null
                    out
                }.getOrNull()
            }
            if (f == null) XcToast.show("Couldn't open that photo") else if (store.keepsPhotos) { reply = r; askPhoto = f.path } else store.sendPhoto(chatId, f, "", r)
        }
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? -> if (uri != null) offer(uri) }
    // 0.9.83 (C2): any file, 24 hours, locked on this phone before it leaves.
    val filesOut by XcFiles.out.collectAsState()
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? -> if (u != null) XcFiles.send(ctx, chatId, u) { t -> store.sendText(chatId, t, null) } }

    fun quoteOf(m: XcMessage) = XcQuote(m.id, if (m.mine) "You" else m.fromName, m.summary())
    fun send() {
        val t = text.trim(); if (t.isEmpty()) return
        editing?.let { m -> editing = null; text = ""; store.typing(chatId, false); store.edit(chatId, m.id, t); return }
        val r = reply
        text = ""; reply = null; store.typing(chatId, false)
        XcSound.sent(ctx); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch { store.sendText(chatId, t, r) }
    }
    fun sendGif(u: String, s: Boolean) { val r = reply; reply = null; XcSound.sent(ctx); scope.launch { store.sendText(chatId, XcRich.gif(u, s), r) } }
    fun sendPic(p: XcPic) { val r = reply; reply = null; XcSound.sent(ctx); scope.launch { store.sendText(chatId, XcRich.sticker(p.id, p.emoji), r) } }
    // A soft sound when a friend's message arrives while you look at the chat (not for the ones already there).
    var heard by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(messages.lastOrNull()?.key) {
        val l = messages.lastOrNull() ?: return@LaunchedEffect
        if (heard != null && !l.mine && l.from != XcStore.SYSTEM && System.currentTimeMillis() - l.at < 30_000) XcSound.got(ctx)
        heard = l.key
    }
    // The camera: the photo goes to the app's own cache and is sent like a picked one.
    var shot by rememberSaveable { mutableStateOf<String?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = shot?.let(::File); shot = null
        if (!ok || f == null || f.length() == 0L) { f?.delete(); return@rememberLauncherForActivityResult }
        val r = reply; reply = null
        if (store.keepsPhotos) { reply = r; askPhoto = f.path } else scope.launch { store.sendPhoto(chatId, f, "", r) }
    }
    fun openCamera() = runCatching {
        val f = File(File(ctx.cacheDir, "xc-photos").apply { mkdirs() }, "${UUID.randomUUID()}.jpg")
        shot = f.path
        takePhoto.launch(androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", f))
    }.onFailure { XcToast.show("Couldn't open the camera") }.let { }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) openCamera() else XcToast.show("Allow the camera to take a photo") }
    fun camera() {
        if (chat.group && !store.keepsPhotos) { XcToast.show("Photos go in one-to-one chats (view once)"); return }
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCamera() else askCamera.launch(Manifest.permission.CAMERA)
    }

    // 0.9.37 (Xconnect calls v1): call this friend. The test contact lives on this phone and groups come later.
    fun startCall(video: Boolean) = when {
        !Feature.xcCalls -> XcToast.show("${if (video) "Video" else "Voice"} calls come in a later test build")
        chat.group -> XcToast.show("Group calls come in a later test build")
        chat.peer == com.example.streamnest.xconnect.XcTestContact.UID -> XcToast.show("The test contact can't take calls. Call a friend from the Calls tab.")
        else -> XcCalls.call(ctx, chat.peer, chat.name, video)
    }
    Box(with(XcTap) { Modifier.fillMaxSize().xcTapHere() }.background(XcColors.Bg).then(if (look && chat.wallpaper <= 0) Modifier else Modifier.background(xcWallpaper(chat.wallpaper)))) {
        if (look && chat.wallpaper <= 0) XcLight(light, strength = 0.9f)
        XcWallView(chatId)
            // ── The message box floats over the end of the messages, right on the keyboard ──
            Composer(
                text = text, onText = { text = it.take(4000); if (editing == null) store.typing(chatId, it.isNotBlank()) }, reply = editing?.let { XcQuote("", "Editing your message", it.text) } ?: reply, onCancelReply = { if (editing != null) { editing = null; text = "" } else reply = null },
                onSend = ::send,
                onAttach = { if (panels != null) panels.show("xcClip", 438.dp) { SurfAttach(panels, { if (chat.group && !store.keepsPhotos) XcToast.show("Photos go in one-to-one chats (view once)") else pickPhoto.launch("image/*") }, ::camera, { pickSong = true }, { pickFilm = true }, { makePoll = true }, onRecent = { u -> if (chat.group && !store.keepsPhotos) XcToast.show("Photos go in one-to-one chats (view once)") else offer(u) }, onFile = if (cloud) ({ runCatching { pickFile.launch(arrayOf("*/*")) } }) else null) } else attach = true }, light = bub, onCamera = ::camera, onPic = ::sendPic, onGif = ::sendGif,
                onVoice = { f, ms, wave -> val r = reply; reply = null; scope.launch { store.sendVoice(chatId, f, ms, wave, r) } },
                voice = store.voiceNotes, editing = editing != null,
            ) { barPad ->
            // ── Messages ──
            val topPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 74.dp
            LazyColumn(Modifier.fillMaxSize().then(if (!look) Modifier else Modifier.graphicsLayer { val v = lift.value.coerceIn(0f, 1f); alpha = 1f - 0.45f * v
                renderEffect = if (Build.VERSION.SDK_INT >= 31 && v > 0.02f) androidx.compose.ui.graphics.BlurEffect(16.dp.toPx() * v, 16.dp.toPx() * v, androidx.compose.ui.graphics.TileMode.Clamp) else null }), state = list, reverseLayout = true, contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = topPad, bottom = barPad + 4.dp)) {
                item(key = "typing") {
                    AnimatedVisibility(chat.typing.isNotEmpty(), enter = fadeIn() + scaleIn(initialScale = 0.8f), exit = fadeOut() + scaleOut(targetScale = 0.8f)) {
                        TypingBubble(if (chat.group) chat.typing else null)
                    }
                }
                // 0.9.83 (C2): files on their way out, newest at the bottom.
                if (look) items(filesOut.filter { it.chat == chatId }.reversed(), key = { "out:${it.key}" }) { SurfFileOut(it, bub) }
                items(rows.size, key = { i -> rows[i].let { r -> if (r is String) "$r#${rows.size - i}" else if (r is com.example.streamnest.xconnect.XcCallRecord) "call:${r.id}" else ((r as Pair<*, *>).first as XcMessage).key } }) { i ->
                    when (val r = rows[i]) {
                        "e2e" -> if (cloud) XcE2eNotice(chat) { if (XcE2e.on(chatId)) safety = true else chatInfo = true } else EncryptionNotice(chat, store.encrypted) { if (store.encrypted) safety = true else chatInfo = true }
                        is String -> Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) {
                            Text(r.removePrefix("day:"), Modifier.clip(RoundedCornerShape(if (look) 14.dp else 9.dp)).background(XcColors.Card).padding(horizontal = 11.dp, vertical = 4.dp), fontSize = 12.sp, color = XcColors.Sub)
                        }
                        is com.example.streamnest.xconnect.XcCallRecord -> SurfCallLine(r, bub) { startCall(r.video) }
                        else -> {
                            val pr = r as Pair<*, *>; val m = pr.first as XcMessage; val first = pr.second as Boolean
                            if (m.from == XcStore.SYSTEM) Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), Alignment.Center) {
                                Text(m.text, Modifier.fillMaxWidth(0.86f).clip(RoundedCornerShape(10.dp)).background(XcColors.Card).padding(horizontal = 11.dp, vertical = 5.dp),
                                    fontSize = 12.sp, color = XcColors.Sub, textAlign = TextAlign.Center)
                            } else Box(Modifier.graphicsLayer { alpha = if (picked.isEmpty() || m.id in picked) 1f else 0.5f }.animateItem(fadeInSpec = null, placementSpec = spring(dampingRatio = 0.9f, stiffness = 420f), fadeOutSpec = tween(160)).then(if (hits.getOrNull(searchAt) == i) Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x33E8323F)) else Modifier)) {
                                if (look) SurfBubble(m, chat.group, first, bub, held = { held?.id == m.id && lift.value > 0.001f || held == null && lift.value > 0.001f && lastHeld[0] == m.id },
                                    onReply = { reply = quoteOf(m); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                                    onLong = { if (!m.id.startsWith("local-") && picked.isEmpty()) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); focusMan.clearFocus(); lastHeld[0] = m.id; held = m } },
                                    onDouble = { store.react(chatId, m.id, "❤️") }, onReaction = { e -> store.react(chatId, m.id, e) }, onPhoto = { viewing = m }, onFilm = { f -> scope.launch { surfWatch(ctx, chatId, f) } })
                                else XcBubble(m, chat.group, first,
                                    onReply = { reply = quoteOf(m); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                                    onLong = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); if (!m.id.startsWith("local-")) { focusMan.clearFocus(); picked = if (m.id in picked) picked - m.id else picked + m.id } },
                                    onDouble = { store.react(chatId, m.id, "❤️") },
                                    onReaction = { e -> store.react(chatId, m.id, e) },
                                    onPhoto = { viewing = m })
                                // While choosing, a tap anywhere on the line adds it or takes it off.
                                if (picked.isNotEmpty()) Box(Modifier.matchParentSize().clip(RoundedCornerShape(14.dp)).background(if (m.id in picked) Color(0x2EFF8D95) else Color.Transparent)
                                    .clickable(remember { MutableInteractionSource() }, null) { if (!m.id.startsWith("local-")) picked = if (m.id in picked) picked - m.id else picked + m.id })
                                val quick = !look && picked.size == 1 && picked[0] == m.id; var lingers by remember { mutableStateOf(false) }; if (quick) lingers = true
                                if (lingers) XcQuickReact(m, quick, { lingers = false }, topPad, onPick = { e -> store.react(chatId, m.id, e); picked = emptyList() }, onMore = { reactTo = m.id; picked = emptyList() })
                            }
                        }
                    }
                }
            }
            if (look) {
                val far by remember { derivedStateOf { list.firstVisibleItemIndex > 3 } }
                AnimatedVisibility(far, Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = barPad + 8.dp), enter = fadeIn() + scaleIn(initialScale = 0.6f), exit = fadeOut() + scaleOut(targetScale = 0.6f)) {
                    Box(Modifier.size(42.dp).xcPress { scope.launch { if (list.firstVisibleItemIndex > 30) list.scrollToItem(12); list.animateScrollToItem(0) } }.xcGlass(CircleShape), Alignment.Center) { Icon(Icons.Filled.KeyboardArrowDown, "To the newest message", Modifier.size(25.dp), tint = Color.White) }
                }
                if (!chat.group || store.keepsPhotos) XcShotOffer(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = barPad + 4.dp), ::offer)
            }
            }
            // Someone's keys changed: said once, until you've looked.
            AnimatedVisibility(keyNews.isNotEmpty(), Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 72.dp), enter = fadeIn() + scaleIn(initialScale = 0.9f), exit = fadeOut()) {
                Row(Modifier.padding(horizontal = 10.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xF52A2118)).border(1.dp, Color(0x40FFC46B), RoundedCornerShape(20.dp)).clickable { safety = true }.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Lock, null, Modifier.size(18.dp), tint = Color(0xFFFFC46B))
                    Text(if (keyNews == "You") "  You signed in on another phone. Tap to allow it" else if (keyNews.startsWith("+")) "  ${keyNews.drop(1)} is new in this group. Tap to allow" else "  $keyNews has a new phone or reinstalled. Tap to allow it", fontSize = 14.sp, color = Color.White)
                }
            }
            // 0.9.83 (C9): the pinned bar at the top: a tap goes to the message, the cross lets it go.
            AnimatedVisibility(pinned != null && picked.isEmpty() && !searching, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = if (keyNews.isNotEmpty()) 128.dp else 74.dp),
                enter = fadeIn() + slideInVertically(spring(dampingRatio = 0.7f, stiffness = 380f)) { -it / 2 } + scaleIn(spring(dampingRatio = 0.7f, stiffness = 380f), 0.9f), exit = fadeOut() + slideOutVertically { -it / 2 }) {
                val p = xcLast(pinned)
                if (p != null) Row(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp)).then(if (look) Modifier.xcGlass(RoundedCornerShape(26.dp), Color(0xEB241B21)) else Modifier.background(XcBar))
                    .clickable { val i = rows.indexOfFirst { ((it as? Pair<*, *>)?.first as? XcMessage)?.id == p.id }; if (i >= 0) scope.launch { list.animateScrollToItem(i + 1) } }.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.PushPin, null, Modifier.size(18.dp), tint = Color.White)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text("Pinned", fontSize = 11.5.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, color = XcLights.of(chat).let { androidx.compose.ui.graphics.lerp(it, Color.White, 0.45f) })
                        Text(XcRich.plain(p.text).ifBlank { if (p.voice != null) "Voice message" else if (p.photo != null) "Photo" else "Message" }, fontSize = 14.sp, lineHeight = 17.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable { store.pin(chatId, p.id, false); XcPins.set(ctx, chatId, null) }, Alignment.Center) { Icon(Icons.Filled.Close, "Unpin", Modifier.size(18.dp), tint = Color(0xCCFFFFFF)) }
                }
            }
            // ── The name bar floats over the messages; holding a message turns it into that message's actions ──
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0x8007090D), Color.Transparent))).statusBarsPadding().padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 10.dp)) {
                AnimatedContent(if (picked.isNotEmpty()) 2 else if (searching) 1 else if (look) 3 else 0, Modifier.fillMaxWidth().height(58.dp).then(if (look) Modifier else Modifier.clip(CircleShape).background(XcBar).border(1.dp, XcBarLine, CircleShape)),
                    transitionSpec = { val d = if (targetState % 3 != 0) 1 else -1; val m = spring<IntOffset>(dampingRatio = 0.86f, stiffness = 420f); (slideInVertically(m) { -d * it } + fadeIn(tween(140))) togetherWith (slideOutVertically(m) { d * it } + fadeOut(tween(120))) }, label = "xcBar") { k -> when (k) {
            3 -> SurfName(chat, playing = !chat.group && chat.typing.isEmpty() && XcNow.of(nowList, chat.peer)?.song == true, light = light, onBack = onBack, onInfo = { focusMan.clearFocus(); chatInfo = true }, onCall = ::startCall,
                status = XcNow.of(nowList, chat.peer).takeIf { !chat.group }.let { n -> when {
                    chat.typing.isNotEmpty() -> if (chat.group) "${chat.typing} is typing" else "typing"
                    chat.group -> remember(messages) { (messages.filter { !it.mine && it.from != XcStore.SYSTEM }.map { it.fromName }.distinct() + "You").joinToString(", ") }
                    n != null -> if (n.song) n.title else "Watching ${n.title}"
                    chat.online -> "Online"; chat.lastSeen > 0 -> lastSeen(chat.lastSeen); else -> "Tap for chat info" } })
            1 -> Row(
                Modifier.fillMaxSize().then(if (look) Modifier.xcGlass() else Modifier).padding(start = 6.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(42.dp).clip(CircleShape).clickable { searching = false; searchQ = "" }, Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close search", tint = Color.White) }
                val focus = remember { androidx.compose.ui.focus.FocusRequester() }
                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                Box(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    if (searchQ.isEmpty()) Text("Search this chat", color = XcColors.Sub, fontSize = 16.sp)
                    BasicTextField(searchQ, { searchQ = it.take(60); searchAt = 0 }, singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                        cursorBrush = SolidColor(XcColors.Accent), modifier = Modifier.fillMaxWidth().focusRequester(focus))
                }
                if (searchQ.trim().length >= 2) Text(if (hits.isEmpty()) "0" else "${searchAt + 1}/${hits.size}", fontSize = 13.sp, color = XcColors.Sub)
                Box(Modifier.size(38.dp).clip(CircleShape).clickable(enabled = searchAt + 1 < hits.size) { searchAt++ }, Alignment.Center) {
                    Icon(Icons.Filled.KeyboardArrowUp, "Older match", tint = if (searchAt + 1 < hits.size) Color.White else XcColors.Sub) }
                Box(Modifier.size(38.dp).clip(CircleShape).clickable(enabled = searchAt > 0) { searchAt-- }, Alignment.Center) {
                    Icon(Icons.Filled.KeyboardArrowDown, "Newer match", tint = if (searchAt > 0) Color.White else XcColors.Sub) }
            }
            2 -> {
                val on = messages.filter { it.id in picked }; val one = on.singleOrNull()
                Row(Modifier.fillMaxSize().then(if (look) Modifier.xcGlass() else Modifier).padding(start = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    XcBarIcon(Icons.Filled.Close, "Stop choosing") { picked = emptyList() }
                    Text("${picked.size}", Modifier.weight(1f).padding(start = 6.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    if (one != null) XcBarIcon(Icons.AutoMirrored.Filled.Reply, "Reply") { reply = quoteOf(one); picked = emptyList() }
                    val words = on.filter { it.text.isNotBlank() && !XcRich.special(it.text) }
                    if (words.isNotEmpty() && words.size == on.size) XcBarIcon(Icons.Filled.ContentCopy, "Copy") { clip.setText(AnnotatedString(words.joinToString("\n") { it.text })); picked = emptyList(); XcToast.show("Copied") }
                    if (one != null && one.mine && store.editable && words.isNotEmpty() && !one.id.startsWith("local-")) XcBarIcon(Icons.Outlined.Edit, "Edit") { editing = one; reply = null; text = one.text; picked = emptyList() }
                    // 0.9.84 (C): Forward and Star work for every chosen message, in their order.
                    val inOrder = on.sortedBy { it.at }
                    if (on.isNotEmpty()) XcBarIcon(Icons.AutoMirrored.Filled.Forward, "Forward") { forwardOf = inOrder; picked = emptyList() }
                    val allStarred = on.isNotEmpty() && on.all { it.starred }
                    if (on.isNotEmpty()) XcBarIcon(if (allStarred) Icons.Filled.Star else Icons.Outlined.StarOutline, if (allStarred) "Unstar" else "Star") {
                        inOrder.filter { it.starred == allStarred }.forEach { store.toggleStar(chatId, it.id) }; picked = emptyList()
                        XcToast.show(if (allStarred) (if (on.size > 1) "${on.size} unstarred" else "Unstarred") else (if (on.size > 1) "${on.size} starred ★" else "Starred ★"))
                    }
                    XcBarIcon(Icons.Outlined.Delete, "Delete") { askDelete = on; picked = emptyList() }
                    var more by remember { mutableStateOf(false) }
                    if (one != null) Box {
                        XcBarIcon(Icons.Filled.MoreVert, "More") { more = true }
                        DropdownMenu(more, { more = false }, Modifier.background(XcColors.Card)) {
                            DropdownMenuItem(text = { Text("Info", color = Color.White) }, leadingIcon = { Icon(Icons.Outlined.Info, null, tint = Color.White) }, onClick = { infoOf = one; picked = emptyList() })
                        }
                    }
                }
            }
            else -> Row(
                Modifier.fillMaxSize().padding(start = 6.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onBack), Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                XcAvatar(chat.name, chatColor(chat), chat.online && !chat.group, 38.dp, if (chat.group) "" else chat.peer)
                Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { chatInfo = true }.padding(horizontal = 10.dp, vertical = 2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(chat.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (chat.verified) Icon(Icons.Outlined.Verified, "Safety number verified", Modifier.padding(start = 4.dp).size(15.dp), tint = XcColors.Accent)
                    }
                    val members = remember(messages) { (messages.filter { !it.mine && it.from != XcStore.SYSTEM }.map { it.fromName }.distinct() + "You").joinToString(", ") }
                    val status = when {
                        chat.typing.isNotEmpty() -> if (chat.group) "${chat.typing} is typing…" else "typing…"
                        chat.group -> members
                        chat.online -> "online"
                        chat.lastSeen > 0 -> lastSeen(chat.lastSeen)
                        else -> if (store.encrypted) "tap for the safety number" else "tap for chat info"
                    }
                    Text(status, fontSize = 12.sp, color = if (chat.typing.isNotEmpty() || (chat.online && !chat.group)) XcColors.Accent else XcColors.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                XcHeaderIcon(Icons.Outlined.Videocam, "Video call") { startCall(true) }
                Spacer(Modifier.width(6.dp))
                XcHeaderIcon(Icons.Outlined.Call, "Voice call") { startCall(false) }
                Box {
                    Box(Modifier.size(36.dp).clip(CircleShape).clickable { headMenu = true }, Alignment.Center) { Icon(Icons.Filled.MoreVert, "More", tint = Color.White) }
                    DropdownMenu(headMenu, { headMenu = false }, Modifier.background(XcColors.Card)) {
                        DropdownMenuItem(text = { Text("Search", color = Color.White) }, leadingIcon = { Icon(Icons.Outlined.Search, null, tint = Color.White) }, onClick = { headMenu = false; searching = true })
                        DropdownMenuItem(text = { Text("Chat info", color = Color.White) }, leadingIcon = { Icon(Icons.Outlined.Info, null, tint = Color.White) }, onClick = { headMenu = false; chatInfo = true })
                        DropdownMenuItem(text = { Text(if (chat.muted) "Unmute" else "Mute", color = Color.White) }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.VolumeOff, null, tint = Color.White) },
                            onClick = { headMenu = false; store.toggleMute(chatId); XcToast.show(if (chat.muted) "Notifications on" else "Muted") })
                        DropdownMenuItem(text = { Text("Background", color = Color.White) }, leadingIcon = { Icon(Icons.Outlined.Wallpaper, null, tint = Color.White) }, onClick = { headMenu = false; chatInfo = true })
                    }
                }
            }

            } }
            }

        // ── Chat info: media, links, docs, mute, wallpaper, disappearing messages ──
        XcSlide(if (chatInfo) Unit else null, { chatInfo = false }, anywhere = true) {
            XcChatInfo(store, chat, messages, onClose = { chatInfo = false }, onSafety = { safety = true }, onPhoto = { viewing = it }, light = light, onSearch = { chatInfo = false; searching = true }, onCall = { v -> chatInfo = false; startCall(v) })
        }
        // ── Safety-number sheet ──
        if (cloud) XcSafety(safety, chat) { safety = false } else if (store.encrypted) SafetySheet(safety, chat, { store.safetyNumber(chatId) }, onClose = { safety = false }) {
            store.markVerified(chatId); safety = false; XcToast.show("Marked as verified ✓")
        }
        // ── Attach ──
        XcSheet(attach, { attach = false }) {
            Text("Share", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            if (!store.encrypted) Text("Photos open once, then they're gone", fontSize = 13.sp, color = XcColors.Sub)
            Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                @Composable fun pick(n: Int, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, c: Color, act: () -> Unit) {
                    val pop = remember { Animatable(0f) }
                    LaunchedEffect(Unit) { delay(60L + n * 40L); pop.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 420f)) }
                    Column(Modifier.graphicsLayer { scaleX = 0.6f + 0.4f * pop.value; scaleY = scaleX; alpha = pop.value.coerceIn(0f, 1f); translationY = (1f - pop.value) * 30.dp.toPx() }.xcPress { attach = false; act() },
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(58.dp).clip(RoundedCornerShape(20.dp)).background(c), Alignment.Center) { Icon(icon, null, Modifier.size(26.dp), tint = Color.White) }
                        Text(label, Modifier.padding(top = 6.dp), fontSize = 13.sp, color = Color.White)
                    }
                }
                pick(0, "Photo", Icons.Outlined.Image, Color(0xFF8A5FBF)) { if (chat.group && !store.keepsPhotos) XcToast.show("Photos go in one-to-one chats (view once)") else pickPhoto.launch("image/*") }
                pick(1, "Camera", Icons.Outlined.PhotoCamera, Color(0xFFB3446C)) { camera() }
            }
        }
        if (look) {
            SurfHold(held, lift, chat.group, false, bub, held?.let { m -> buildList {
                fun act(i: androidx.compose.ui.graphics.vector.ImageVector, n: String, go: () -> Unit) { add(Triple(i, n) { held = null; go() }) }
                val words = m.text.isNotBlank() && !XcRich.special(m.text)
                // 0.9.84 (C): Reply, Copy, Forward, Select in the bar itself; Star and the rest under More.
                act(Icons.AutoMirrored.Filled.Reply, "Reply") { reply = quoteOf(m) }
                if (words) act(Icons.Filled.ContentCopy, "Copy") { clip.setText(AnnotatedString(m.text)); XcToast.show("Copied") }
                act(Icons.AutoMirrored.Filled.Forward, "Forward") { forwardOf = listOf(m) }
                act(Icons.Outlined.CheckCircle, "Select") { picked = listOf(m.id) }
                act(if (m.starred) Icons.Filled.Star else Icons.Outlined.StarOutline, if (m.starred) "Unstar" else "Star") { store.toggleStar(chatId, m.id); XcToast.show(if (m.starred) "Unstarred" else "Starred ★") }
                if (words && m.mine && store.editable) act(Icons.Outlined.Edit, "Edit") { editing = m; reply = null; text = m.text }
                act(Icons.Outlined.Delete, "Delete") { askDelete = listOf(m) }
                act(Icons.Outlined.Info, "Info") { infoOf = m }
                // 0.9.82 (C9): pin a message; it waits under More with the others that have no room.
                act(Icons.Outlined.PushPin, if (pinned?.id == m.id) "Unpin" else "Pin") { val on = pinned?.id != m.id; store.pin(chatId, m.id, on); XcPins.set(ctx, chatId, if (on) m.id else null); XcToast.show(if (on) "Pinned on top" else "Unpinned") }
            } }.orEmpty().let { a -> remember(held) { a } }.let { a -> xcLast(a.ifEmpty { null }).orEmpty() }, onPick = { e -> held?.let { store.react(chatId, it.id, e) }; held = null }, onMore = { reactTo = held?.id; held = null }) { held = null }
            XcSheet(pickSong, { pickSong = false }) { SurfSongPick { id, t, by -> pickSong = false; val r = reply; reply = null; XcSound.sent(ctx); scope.launch { store.sendText(chatId, XcRich.song(id, t, by), r) } } }
            XcSheet(pickFilm, { pickFilm = false }) { SurfFilmPick { series, id, t -> pickFilm = false; val r = reply; reply = null; XcSound.sent(ctx); scope.launch { store.sendText(chatId, XcRich.film(if (series) "series" else "movie", id, t), r) } } }
            XcSheet(makePoll, { makePoll = false }) { SurfPollMake { q, o -> makePoll = false; focusMan.clearFocus(); XcSound.sent(ctx); scope.launch { store.sendText(chatId, XcRich.poll(q, o), null) } } }
        }
        // ── A photo: stays 24 hours, or opens once ──
        val photoLast = xcLast(askPhoto)
        XcSheet(askPhoto != null, { askPhoto?.let { File(it).delete() }; askPhoto = null }) {
            photoLast?.let { path ->
                fun go(once: Boolean) { val r = reply; reply = null; askPhoto = null; XcSound.sent(ctx); scope.launch { if (once) store.sendPhoto(chatId, File(path), "", r) else store.sendKept(chatId, File(path), r) } }
                Text("Send photo", Modifier.padding(bottom = 12.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Box(Modifier.fillMaxWidth().height(290.dp).clip(RoundedCornerShape(24.dp)).background(Color(0x40000000)), Alignment.Center) { AsyncImage(File(path), "The photo", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!chat.group) Column(Modifier.weight(1f).xcPress { go(true) }.clip(RoundedCornerShape(24.dp)).background(Color(0x1FFFFFFF)).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("One time", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White); Text("Opens once", fontSize = 13.sp, color = XcColors.Sub)
                    }
                    Column(Modifier.weight(1f).xcPress { go(false) }.clip(RoundedCornerShape(24.dp)).background(Color.White).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Send", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFF141012)); Text("Stays 24 hours", fontSize = 13.sp, color = Color(0xFF5A5055))
                    }
                }
            }
        }
        // ── Any emoji as a reaction ──
        val reactAt = xcLast(reactTo)
        XcSheet(reactTo != null, { reactTo = null }) { reactAt?.let { id -> Box(Modifier.height(320.dp)) { XcEmojiGrid { e -> store.react(chatId, id, e); reactTo = null } } } }
        // ── Delete: for me, or for both when they are all yours ──
        val askLast = xcLast(askDelete.ifEmpty { null }).orEmpty()
        XcSheet(askDelete.isNotEmpty(), { askDelete = emptyList() }) {
            val l = askLast; val many = l.size > 1
            Text(if (many) "Delete ${l.size} messages?" else "Delete this message?", Modifier.padding(bottom = 6.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            if (store.editable && l.isNotEmpty() && l.all { it.mine }) SheetRow(if (chat.group) "Delete for everyone" else "Delete for both", XcColors.Red) { if (going.isNotEmpty()) store.deleteForAll(chatId, going); going = l.map { it.id }; askDelete = emptyList() }
            SheetRow("Delete only for me", Color.White) { l.forEach { store.deleteForMe(chatId, it.id) }; askDelete = emptyList(); XcToast.show("Deleted for you") }
            SheetRow("Cancel", XcColors.Sub) { askDelete = emptyList() }
        }
        AnimatedVisibility(going.isNotEmpty(), Modifier.align(Alignment.BottomCenter).navigationBarsPadding().keyboardPad().padding(bottom = 84.dp), enter = fadeIn() + scaleIn(initialScale = 0.8f), exit = fadeOut() + scaleOut(targetScale = 0.8f)) {
            Row(Modifier.clip(CircleShape).background(Color(0xFFF6F3F4)).clickable { going = emptyList() }.padding(horizontal = 18.dp, vertical = 11.dp)) {
                Text("Deleted   ", fontSize = 15.sp, color = Color(0xFF14060A)); Text("Undo", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB01526))
            }
        }
        // ── Forward and message info ──
        val fwd = xcLast(forwardOf); val inf = xcLast(infoOf)
        XcSheet(forwardOf != null, { forwardOf = null }) { fwd?.let { l -> ForwardPicker(store, chatId, l) { forwardOf = null } } }
        XcSheet(infoOf != null, { infoOf = null }) { inf?.let { m -> MessageInfo(messages.firstOrNull { it.id == m.id } ?: m, chat.group) } }
        // ── Photo viewer ──
        XcZoom(viewing, { viewing = null }) { m -> PhotoViewer(store, chatId, m) { viewing = null } }
    }
}

@Composable
private fun XcHeaderIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x0FFFFFFF)).clickable(onClick = onClick), Alignment.Center) {
        Icon(icon, desc, Modifier.size(21.dp), tint = Color.White)
    }
}

@Composable
private fun XcE2eNotice(chat: XcChat, onClick: () -> Unit) {
    val n by XcE2e.changed.collectAsState()
    val on = remember(n) { XcE2e.on(chat.id) }; val wait = remember(n) { XcE2e.waiting(chat.id) }
    Box(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), Alignment.Center) {
        Text(if (on) "🔒 End-to-end encrypted. Only the phones in this chat can open the messages, photos and voice notes. Tap to check."
            else if (wait.isNotEmpty()) "Not end-to-end encrypted yet. It turns on by itself when $wait has the new Xstream." else "Setting up encryption…",
            Modifier.fillMaxWidth(0.86f).clip(RoundedCornerShape(14.dp)).background(Color(0xCC17131A)).border(1.dp, Color(0x2EFFB8AE), RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
            fontSize = 12.5.sp, color = NoticeYellow, textAlign = TextAlign.Center, lineHeight = 17.sp)
    }
}

/** The number both of you compare: the same on both phones = nobody is in between. */
@Composable
private fun BoxScope.XcSafety(open: Boolean, chat: XcChat, onClose: () -> Unit) {
    XcSheet(open, onClose) {
        val n by XcE2e.changed.collectAsState()
        val num by produceState("", open, n) { value = if (open) withContext(Dispatchers.Default) { XcE2e.safety(chat.id) } else "" }
        Text("Check with ${chat.name}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text("Read these numbers to each other in a call or side by side. If they are the same on both phones, nobody is in between.", Modifier.padding(top = 4.dp), fontSize = 14.sp, color = XcColors.Sub)
        Text(num.chunked(5).chunked(4).joinToString("\n") { it.joinToString("  ") }.ifEmpty { "Working it out…" }, Modifier.fillMaxWidth().padding(vertical = 18.dp), fontFamily = FontFamily.Monospace, fontSize = 18.sp, lineHeight = 31.sp, color = Color.White, textAlign = TextAlign.Center)
        val new = remember(n) { XcE2e.news(chat.id) }
        if (new.isNotEmpty()) Text((if (new.startsWith("+")) "${new.drop(1)} was added. They" else if (new == "You") "You signed in on another phone. It" else "$new has a new phone or reinstalled Xstream. It") + " can't open this chat until you allow it. Ask first if you didn't expect this.", Modifier.padding(bottom = 10.dp), fontSize = 14.sp, color = Color(0xFFFFC46B))
        SheetRow(if (new.isEmpty() && remember(n, num) { XcE2e.checked(chat.id) }) "Checked ✓" else "They are the same", XcColors.Red) { XcE2e.setChecked(chat.id); XcToast.show("Marked as checked"); onClose() }
        if (new.isNotEmpty()) SheetRow("Allow without comparing", Color.White) { XcE2e.allow(chat.id); XcToast.show("Allowed"); onClose() }
        SheetRow("Not now", XcColors.Sub) { onClose() }
    }
}

@Composable
private fun EncryptionNotice(chat: XcChat, encrypted: Boolean, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), Alignment.Center) {
        if (!encrypted) Text(
            "Messages here clear after ${xcKeepLabel(chat.keepHours)}. View-once photos are gone once opened. These chats are private to their members, but not end-to-end encrypted yet.",
            Modifier.fillMaxWidth(0.86f).clip(RoundedCornerShape(12.dp)).background(Color(0x14FFB8AE))
                .border(1.dp, Color(0x2EFFB8AE), RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
            fontSize = 12.sp, color = NoticeYellow, textAlign = TextAlign.Center, lineHeight = 16.sp,
        ) else Text(
            if (Xc.LOCAL_RELAY && !Xc.DEBUG_FAKE)
                "🔒 Test build: messages with ${chat.name} are sealed with keys made on this phone. The Xconnect server isn't live yet, so the test contact lives on this phone and nothing is sent. Tap the name to see the safety number."
            else "🔒 Messages are sealed with your own keys. Tap ${if (chat.group) "here" else "the name"} to check your safety number." +
                if (Xc.DEBUG_FAKE) "\nTest build: the encryption is a stand-in for now." else "",
            Modifier.fillMaxWidth(0.86f).clip(RoundedCornerShape(12.dp)).background(Color(0x14FFB8AE))
                .border(1.dp, Color(0x2EFFB8AE), RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
            fontSize = 12.sp, color = NoticeYellow, textAlign = TextAlign.Center, lineHeight = 16.sp,
        )
    }
}

@Composable
private fun TypingBubble(who: String?) {
    if (XcSurf.look) {
        val a = remember { Animatable(0.3f) }; LaunchedEffect(Unit) { a.animateTo(1f, surfSpring(0.4f, 0.55f)) }
        Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            if (who != null) Text(who, Modifier.padding(start = 12.dp, bottom = 3.dp), fontSize = 12.sp, color = XcColors.Sub)
            Box(Modifier.graphicsLayer { scaleX = a.value; scaleY = a.value; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 1f) }.clip(RoundedCornerShape(22.dp, 22.dp, 22.dp, 8.dp)).background(Color(0xF22B2229)).padding(horizontal = 17.dp, vertical = 12.dp)) { XcDots(Color(0xCCFFFFFF), 7.dp) }
        }
        return
    }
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
    val pic = remember(m.text) { XcRich.stickerId(m.text)?.let(::xcPic) }
    val gif = remember(m.text) { XcRich.gifOf(m.text) }
    val bigEmoji = remember(m.text) { if (m.reply == null && m.photo == null && m.voice == null) XcRich.bigEmojis(m.text) else 0 }
    // A message that just came grows out of the message box (yours) or out of its corner (theirs).
    val born = remember(m.key) { Animatable(if (System.currentTimeMillis() - m.at < 4_000 && m.key !in xcShown) 0f else 1f) }
    LaunchedEffect(m.key) { xcShown += m.key; if (born.value < 1f) born.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 380f)) }
    Box(
        Modifier.fillMaxWidth().graphicsLayer {
            val v = born.value
            if (v != 1f) {
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (mine) 1f else 0f, 1f)
                scaleX = 0.6f + 0.4f * v; scaleY = scaleX; alpha = (v * 1.6f).coerceIn(0f, 1f); translationY = (1f - v) * 40.dp.toPx()
            }
        }.padding(top = if (first) 6.dp else 1.5.dp, bottom = if (hasReactions) 4.dp else 0.dp)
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
            Column(Modifier.padding(start = if (mine) 56.dp else 0.dp, end = if (mine) 0.dp else 56.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                val shape = BubbleShape(mine, first)
                val tailPad = BubbleShape.TAIL
                if (pic != null || gif != null || bigEmoji > 0) Column(
                    Modifier.combinedClickable(onClick = {}, onLongClick = onLong, onDoubleClick = onDouble).padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
                ) {
                    if (group && !mine && first) Text(m.fromName, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = nameColor(m.fromName))
                    if (gif != null) AsyncImage(gif.first, if (gif.second) "Sticker" else "GIF", (if (gif.second) Modifier.size(150.dp) else Modifier.width(230.dp).heightIn(min = 110.dp, max = 300.dp).clip(RoundedCornerShape(18.dp)).background(Color(0x14FFFFFF))),
                        contentScale = if (gif.second) ContentScale.Fit else ContentScale.FillWidth)
                    else if (pic != null) XcPicView(pic, (if (pic.w > 150f) Modifier.size(210.dp, 145.dp).clip(RoundedCornerShape(18.dp)) else Modifier.size(136.dp)).semantics { contentDescription = "Sticker: ${pic.name}" })
                    else Text(m.text.trim(), fontSize = (if (bigEmoji == 1) 58 else 42).sp, lineHeight = (if (bigEmoji == 1) 68 else 52).sp)
                    Box(Modifier.clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 2.dp)) { XcMeta(m) }
                } else Column(
                    Modifier.widthIn(min = 76.dp, max = 300.dp).clip(shape).background(if (mine) MineBrush else TheirBrush).border(1.dp, if (mine) Color(0x33FF8A94) else Color(0x14FFFFFF), shape)
                        .combinedClickable(onClick = { if (m.photo != null) onPhoto() }, onLongClick = onLong, onDoubleClick = onDouble)
                        .padding(start = 9.dp + if (mine) 0.dp else tailPad, end = 9.dp + if (mine) tailPad else 0.dp, top = 6.dp, bottom = 5.dp),
                ) {
                    if (group && !mine && first) Text(m.fromName, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = nameColor(m.fromName))
                    if (m.forwarded) Row(Modifier.padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.Forward, null, Modifier.size(13.dp), tint = XcColors.Sub)
                        Text(" Forwarded", fontSize = 12.sp, color = XcColors.Sub, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
                    }
                    m.reply?.let { q ->
                        Row(Modifier.padding(top = 2.dp, bottom = 5.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x40000000)).height(IntrinsicSize.Min)) {
                            Box(Modifier.width(3.dp).fillMaxHeight().background(XcColors.Accent))
                            Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                                Text(q.who, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = XcColors.Accent, maxLines = 1)
                                Text(q.what, fontSize = 13.sp, color = Color(0xCCFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    m.photo?.let { p -> if (m.viewOnce) XcOncePill(p.label) else PhotoBox(p.file, p.label, Modifier.padding(top = 2.dp, bottom = 4.dp)) }
                    m.voice?.let { v -> VoiceRow(m.id, v, mine) }
                    when {
                        m.text.isNotBlank() -> Row(verticalAlignment = Alignment.Bottom) {
                            Text(XcRich.plain(m.text), Modifier.weight(1f, fill = false), fontSize = 15.sp, color = Color.White, lineHeight = 20.sp)
                            Spacer(Modifier.width(8.dp))
                            XcMeta(m)
                        }
                        else -> Box(Modifier.align(Alignment.End)) { XcMeta(m) }
                    }
                }
                if (hasReactions) {
                    val label = m.reactions.entries.sortedByDescending { it.value.size }.joinToString("") { it.key } +
                        m.reactions.values.sumOf { it.size }.let { if (it > 1 || m.reactions.size == 1) " $it" else "" }
                    val pop = remember(m.key) { Animatable(0.3f) }
                    LaunchedEffect(label) { pop.snapTo(0.3f); pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 500f)) }
                    Text(label,
                        // Its own line under the bubble, touching only the bubble's edge: never over the words, whatever the phone's font.
                        Modifier.layout { m, c -> val p = m.measure(c); val up = 4.dp.roundToPx(); layout(p.width, p.height - up) { p.place(0, -up) } }
                            .padding(horizontal = 14.dp)
                            .graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(RoundedCornerShape(12.dp)).background(XcColors.Card).border(1.dp, XcColors.Line, RoundedCornerShape(12.dp))
                            .clickable { m.reactions.entries.firstOrNull { XcStore.ME in it.value }?.let { onReaction(it.key) } ?: onLong() }
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        fontSize = 13.sp, color = Color.White)
                }
            }
        }
    }
}

/** Messages already drawn once: they don't grow in again when you scroll or come back. */
internal val xcShown = HashSet<String>()

private val nameColors = listOf(Color(0xFFFFB46B), Color(0xFFC7A6FF), Color(0xFFFF9BD2), Color(0xFF7BE0FF), Color(0xFFB9F27C), Color(0xFFFFE07A))
internal fun nameColor(name: String) = nameColors[(name.hashCode() and 0x7fffffff) % nameColors.size]

@Composable
internal fun XcMeta(m: XcMessage) {
    Row(Modifier.padding(bottom = 1.dp), verticalAlignment = Alignment.CenterVertically) {
        if (m.starred) Text("★ ", fontSize = 10.sp, color = XcColors.Sub)
        // 0.9.83 (C7): "edited" with the time it was changed (an older app's change shows the sending time).
        Text(if (m.edited) "edited ${clock(if (m.editedAt > 0L) m.editedAt else m.at)}" else clock(m.at), fontSize = 11.sp, color = XcColors.Sub)
        if (m.mine) { Spacer(Modifier.width(3.dp)); Ticks(m.tick, 12) }
    }
}

/** A photo that opens once: a small line, no picture. */
@Composable
internal fun XcOncePill(label: String) {
    val open = label.contains("tap", true); val gone = label.startsWith("Opened")
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(30.dp).then(if (open) Modifier.clip(CircleShape).background(Color.White) else Modifier.border(1.5.dp, Color(if (gone) 0x66FFFFFF else 0xB3FFFFFF), CircleShape)), Alignment.Center) {
            Text("1", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = if (open) Color(0xFF141012) else Color(if (gone) 0x99FFFFFF else 0xFFFFFFFF))
        }
        Column(Modifier.padding(start = 10.dp, end = 6.dp)) {
            Text(if (gone) "Opened" else "Photo", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(if (gone) 0xA6FFFFFF else 0xFFFFFFFF))
            if (!gone) Text(if (open) "Tap to open once" else "One time", fontSize = 12.sp, color = Color(0xB3FFFFFF))
        }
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
        Box(Modifier.size(34.dp).clip(CircleShape).background(XcColors.Accent).xcPress { if (v.file == null && !Xc.DEBUG_FAKE) XcToast.show("This voice note is still loading") else XcVoicePlayer.toggle(id, v) }, Alignment.Center) {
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
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (playing) Text(when (XcVoicePlayer.speed) { 1.5f -> "1.5×"; 2f -> "2×"; else -> "1×" },
                Modifier.xcPress { XcVoicePlayer.nextSpeed() }.clip(CircleShape).background(Color(0x40000000)).padding(horizontal = 9.dp, vertical = 4.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(durationLabel(if (playing) (v.durationMs * progress).toLong() else v.durationMs), fontSize = 12.sp, color = XcColors.Sub)
        }
    }
}

// ───────────────────────────── Composer ─────────────────────────────

@Composable
private fun Composer(
    text: String, onText: (String) -> Unit, reply: XcQuote?, onCancelReply: () -> Unit, onSend: () -> Unit,
    onAttach: () -> Unit, onCamera: () -> Unit, onPic: (XcPic) -> Unit, onGif: (String, Boolean) -> Unit, onVoice: (File, Long, List<Float>) -> Unit, voice: Boolean = true, editing: Boolean = false, light: Color? = null,
    messages: @Composable BoxScope.(androidx.compose.ui.unit.Dp) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val recorder = remember { XcRecorder(ctx.applicationContext) }
    var recording by remember { mutableStateOf(false) }
    var slide by remember { mutableFloatStateOf(0f) }
    var recMs by remember { mutableLongStateOf(0L) }
    // 0.9.81: a finished recording waits here (play, delete, send) instead of going out when the finger lifts.
    var heard by remember { mutableStateOf<Triple<File, Long, List<Float>>?>(null) }
    fun dropHeard() { if (XcVoicePlayer.playing == "xc-heard") XcVoicePlayer.stop(); heard?.first?.delete(); heard = null }
    fun sendHeard() { val h = heard ?: return; if (XcVoicePlayer.playing == "xc-heard") XcVoicePlayer.stop(); heard = null; onVoice(h.first, h.second, h.third) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        XcToast.show(if (ok) "Now hold the mic to record" else "Voice notes need the microphone")
    }
    LaunchedEffect(recording) { while (recording) { recMs = recorder.elapsed; delay(100) } }
    DisposableEffect(Unit) { onDispose { recorder.cancel(); if (XcVoicePlayer.playing == "xc-heard") XcVoicePlayer.stop(); heard?.first?.delete() } }
    val canSend = text.isNotBlank() || heard != null
    val sendButton = canSend || !voice
    // The panel sits where the keyboard sits: opening one while the other closes never moves the messages twice.
    var panel by rememberSaveable { mutableStateOf(false) }
    val look = XcSurf.look && light != null
    val clipPanels = if (look) LocalSurfPanels.current else null
    val ink = remember(light) { light?.let { Brush.linearGradient(listOf(XcSurf.deep(it, 0.86f), XcSurf.deep(it, 0.5f))) } }
    val open = remember { Animatable(if (panel) 1f else 0f) }
    LaunchedEffect(panel) { open.animateTo(if (panel) 1f else 0f, if (look) surfSpring(0.40f, if (panel) 0.84f else 1f) else spring(dampingRatio = 0.95f, stiffness = 420f)) }
    val showPanel by remember { derivedStateOf { open.value > 0.01f } }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val focusMan = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    var field by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    val value = if (field.text == text) field else TextFieldValue(text, TextRange(text.length))
    fun put(v: TextFieldValue) { field = v; if (v.text != text) onText(v.text) }
    BackHandler(panel) { panel = false }
    // 0.9.84 (B): the keyboard is asked for a moment after the box has the focus (asked at once, it was sometimes ignored).
    suspend fun typeHere() { delay(120); runCatching { focus.requestFocus() }; delay(180); keyboard?.show(); delay(300); keyboard?.show() }
    LaunchedEffect(editing) { if (editing) typeHere() }
    // 0.9.84 (B): a reply (swipe or Reply in the held bar) opens the keyboard, as editing does; a sticker panel makes way.
    // Closing the quote leaves the keyboard as it is. The messages sit above the box, so the quoted one stays in view.
    val replyKey = reply?.let { "${it.messageId}|${it.what.hashCode()}" }
    LaunchedEffect(replyKey) { if (replyKey != null && !editing) { panel = false; typeHere() } }
    val density = androidx.compose.ui.platform.LocalDensity.current
    var barH by remember { mutableIntStateOf(with(density) { 70.dp.roundToPx() }) }   // changes only when the box grows, never while the keyboard moves
    KeepKeyboardFit()
    val ime = WindowInsets.ime
    val nav = WindowInsets.navigationBars
    // 0.9.81: on some phones Android also makes the window shorter for the keyboard; that part is not added again.
    val shrink = rememberWindowShrink()

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
        messages(with(density) { barH.toDp() })
        Row(Modifier.align(Alignment.BottomCenter).onGloballyPositioned { android.util.Log.i("SURFT", "bar ${it.boundsInRoot().top.toInt()} ${it.boundsInRoot().bottom.toInt()} ime=${ime.getBottom(density)} shrink=${shrink.intValue}") }.onSizeChanged { barH = it.height }.padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f).then(if (look) Modifier.xcGlass(RoundedCornerShape(27.dp)).animateContentSize(surfSpring(0.38f, 0.8f)) else Modifier.clip(RoundedCornerShape(26.dp)).background(XcBar).border(1.dp, XcBarLine, RoundedCornerShape(26.dp)))) {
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
                } else if (heard != null) heard?.let { h ->
                    // The recording, before it goes: listen, delete or send.
                    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(start = 5.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp).xcPress { dropHeard(); XcToast.show("Voice note deleted") }, Alignment.Center) { Icon(Icons.Outlined.Delete, "Delete the voice note", Modifier.size(24.dp), tint = Color(0xFFAEB5C2)) }
                        Box(Modifier.weight(1f)) { VoiceRow("xc-heard", XcVoice(h.second, h.third, h.first.absolutePath), true) }
                    }
                } else Row(verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.padding(start = 5.dp, bottom = 4.dp).size(42.dp).xcPress {
                        clipPanels?.close(); if (panel) { panel = false; runCatching { focus.requestFocus() }; keyboard?.show() } else { focusMan.clearFocus(); keyboard?.hide(); panel = true }
                    }, Alignment.Center) {
                        AnimatedContent(panel, transitionSpec = { (scaleIn(spring(dampingRatio = 0.55f, stiffness = 500f), 0.4f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.4f) + fadeOut(tween(90))) }, label = "xcPanelIcon") { on ->
                            Icon(if (on) Icons.Outlined.Keyboard else Icons.Outlined.EmojiEmotions, if (on) "Keyboard" else "Emoji, GIFs and stickers", Modifier.size(25.dp), tint = Color(0xFFAEB5C2))
                        }
                    }
                    Box(Modifier.weight(1f).padding(top = 15.dp, bottom = 15.dp, end = 4.dp)) {
                        if (text.isEmpty()) Text("Message", color = XcColors.Sub, fontSize = 16.sp)
                        BasicTextField(value, ::put, textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(XcColors.Accent),
                            maxLines = 6, modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { if (it.isFocused) panel = false })
                    }
                    Box(Modifier.padding(bottom = 4.dp).surfSource(clipPanels, "xcClip").size(42.dp).xcPress { focusMan.clearFocus(); panel = false; onAttach() }, Alignment.Center) {
                        Icon(Icons.Outlined.AttachFile, "Attach", Modifier.size(24.dp).graphicsLayer { rotationZ = 45f }, tint = Color(0xFFAEB5C2))
                    }
                    AnimatedVisibility(!canSend, enter = expandHorizontally(spring(dampingRatio = 0.8f, stiffness = 500f)) + fadeIn(), exit = shrinkHorizontally(spring(dampingRatio = 0.9f, stiffness = 500f)) + fadeOut(tween(100))) {
                        Box(Modifier.padding(bottom = 4.dp, end = 4.dp).size(42.dp).xcPress { focusMan.clearFocus(); onCamera() }, Alignment.Center) {
                            Icon(Icons.Outlined.PhotoCamera, "Camera", Modifier.size(24.dp), tint = Color(0xFFAEB5C2))
                        }
                    }
                }
            }
            // Mic when the box is empty (hold to record, slide left to cancel), send when there is text.
            val grow by animateFloatAsState(if (recording) 1.3f else 1f, spring(dampingRatio = 0.55f, stiffness = 500f), label = "micGrow")
            Box(
                Modifier.padding(start = if (look) 8.dp else 6.dp).size(if (look) 54.dp else 50.dp)
                    .graphicsLayer { scaleX = grow; scaleY = grow; translationX = if (recording) slide.coerceAtMost(0f) * (if (look) 0.8f else 0.35f) else 0f }
                    .clip(CircleShape).then(if (look && !recording && ink != null) Modifier.background(ink) else Modifier.background(if (recording) XcColors.Red else XcColors.Accent))
                    .onGloballyPositioned { android.util.Log.i("SURFT", "mic ${it.boundsInRoot().center.x.toInt()} ${it.boundsInRoot().center.y.toInt()}") }.pointerInput(canSend, voice, heard != null) {
                        if (sendButton) detectTapGestures(onTap = { if (heard != null) sendHeard() else if (canSend) onSend() })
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
                                else heard = note   // shown with play, delete and send; nothing is sent yet
                            }
                        }
                    },
                Alignment.Center,
            ) {
                AnimatedContent(sendButton, transitionSpec = { (scaleIn(initialScale = 0.6f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.6f) + fadeOut()) }, label = "micSend") { send ->
                    if (send) Icon(Icons.AutoMirrored.Filled.Send, "Send", Modifier.size(22.dp).offset(x = 2.dp), tint = if (canSend) XcColors.OnAccent else XcColors.OnAccent.copy(alpha = 0.45f))
                    else Icon(if (recording) Icons.Outlined.Delete.takeIf { slide < -40f } ?: Icons.Filled.Mic else Icons.Filled.Mic, "Hold to record a voice note", Modifier.size(24.dp),
                        tint = if (recording) Color.White else XcColors.OnAccent)
                }
            }
        }
        }
        // The keyboard, the panel or the navigation bar: whichever is tallest right now.
        Box(Modifier.fillMaxWidth().clipToBounds().layout { m, c ->
            val gone = shrink.intValue
            val n = if (gone > 0) 0 else nav.getBottom(this)   // a shorter window ends at the keyboard, above the bar
            val full = XC_PANEL.roundToPx() + n
            val h = maxOf((ime.getBottom(this) - gone).coerceAtLeast(0), n, (full * open.value.coerceAtLeast(0f)).roundToInt())
            val pl = m.measure(Constraints.fixed(c.maxWidth, full))
            layout(c.maxWidth, h) { pl.place(0, 0) }
        }) {
            if (showPanel) XcPanel(
                onEmoji = { e -> val a = value.selection.min; val b = value.selection.max; put(TextFieldValue(value.text.replaceRange(a, b, e).take(4000), TextRange((a + e.length).coerceAtMost(4000)))) },
                onPic = { panel = false; onPic(it) }, onGif = { u, s -> panel = false; onGif(u, s) },
                // Surf UI: it grows out of the smile, and its head can be pulled down to put it away.
                modifier = if (!look) Modifier else Modifier.graphicsLayer { val v = open.value; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.08f, 0f); val z = 0.72f + 0.28f * v.coerceAtMost(1f); scaleX = z; scaleY = z; alpha = (v * 2.2f).coerceIn(0f, 1f) },
                grip = if (!look) Modifier else Modifier.draggable(rememberDraggableState { d -> val f = with(density) { XC_PANEL.toPx() }; scope.launch { open.snapTo((open.value - d / f).coerceIn(0f, 1.06f)) } }, androidx.compose.foundation.gestures.Orientation.Vertical,
                    onDragStopped = { v -> if (v > 900f || open.value < 0.62f) panel = false else scope.launch { open.animateTo(1f, surfSpring(0.40f, 0.8f)) } }),
            )
        }
    }
}

private const val CANCEL_DP = 120

// ───────────────────────────── Safety number and photo viewer ─────────────────────────────

@Composable
private fun SafetySheet(open: Boolean, chat: XcChat, number: () -> String, onClose: () -> Unit, onVerify: () -> Unit) {
    XcSheet(open, onClose) {
            val digits = remember(chat.id) { number().filter { it.isDigit() } }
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
                if (!Xc.DEBUG_FAKE && digits.isEmpty()) Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Lock, null, Modifier.size(13.dp), tint = NoticeYellow)
                    Text("  The number shows once you have swapped a message.", fontSize = 12.sp, color = NoticeYellow)
                }
                Text(if (chat.verified) "Done" else "Scan QR · Mark verified",
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(XcColors.Accent)
                        .clickable { if (chat.verified) onClose() else { XcToast.show("QR scanning comes in a later test build"); onVerify() } }.padding(12.dp),
                    color = XcColors.OnAccent, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
    }
}

@Composable
private fun PhotoViewer(store: XcStore, chatId: String, m: XcMessage, onClose: () -> Unit) {
    val p = m.photo ?: return
    // The store gives the file to show (a view-once photo is fetched now and is gone once this closes).
    var file by remember(m.id) { mutableStateOf(p.file) }
    var opened by remember(m.id) { mutableStateOf(false) }
    LaunchedEffect(m.id) {
        val f = store.photoFile(chatId, m)
        if (f != null) { file = f.absolutePath; opened = true } else if (!store.encrypted) onClose()
    }
    DisposableEffect(m.id) { onDispose { if (opened) store.photoClosed(chatId, m) } }
    Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)) {
        if (file != null || store.encrypted) PhotoBox(file, p.label, Modifier.align(Alignment.Center), big = true)
        else Text("Opening…", Modifier.align(Alignment.Center), color = XcColors.Sub)
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onClose), Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close", tint = Color.White) }
            Column(Modifier.padding(start = 6.dp)) {
                Text(if (m.mine) "You" else m.fromName, color = Color.White, fontWeight = FontWeight.Bold)
                Text("${dayLabel(m.at)}, ${clock(m.at)} · ${p.label}", color = XcColors.Sub, fontSize = 12.sp)
            }
        }
    }
}

// ───────────────────────────── 0.9.33 (batch 2 B2): wallpaper, sheets, forward, info, chat info ─────────────────────────────

internal val xcWallpapers: List<Pair<String, List<Color>>> = listOf(
    "Default" to listOf(Color(0x12E8323F), Color.Transparent),
    "Night" to listOf(Color(0xFF0B1020), Color(0xFF05070C)),
    "Ruby" to listOf(Color(0xFF3B0C14), Color(0xFF140608)),
    "Plum" to listOf(Color(0xFF2B1236), Color(0xFF0C0711)),
    "Sunset" to listOf(Color(0xFF3A1A12), Color(0xFF120806)),
    "Ocean" to listOf(Color(0xFF0E2A44), Color(0xFF060E18)),
)

internal fun xcWallpaper(i: Int): Brush {
    val c = xcWallpapers.getOrNull(i)?.second ?: xcWallpapers[0].second
    return if (i <= 0) Brush.radialGradient(c, Offset(900f, 0f), 900f) else Brush.verticalGradient(c)
}

internal fun xcKeepLabel(h: Int): String = when {
    h <= 0 -> "never"
    h < 48 -> "$h hours"
    h % 24 == 0 -> "${h / 24} days"
    else -> "$h hours"
}

@Composable
private fun ForwardPicker(store: XcStore, from: String, list: List<XcMessage>, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val chats by store.chats.collectAsState()
    val all = remember(list) { list.sortedBy { it.at } }
    Text(if (all.size > 1) "Forward ${all.size} messages to…" else "Forward to…", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
    Text(all.joinToString("\n") { it.summary() }, Modifier.padding(top = 4.dp, bottom = 10.dp), fontSize = 13.sp, color = XcColors.Sub, maxLines = 3, overflow = TextOverflow.Ellipsis)
    LazyColumn(Modifier.fillMaxWidth()) {
        items(chats.filter { it.id != from && !it.archived }, key = { it.id }) { c ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                scope.launch {
                    // 0.9.84 (C): several go one after another, in the order they were written.
                    var ok = 0; for (m in all) if (store.forward(c.id, m)) ok++
                    if (ok > 0) XcToast.show(if (all.size == 1) "Forwarded to ${c.name}" else if (ok == all.size) "$ok messages forwarded to ${c.name}" else "$ok of ${all.size} forwarded to ${c.name}")
                    onDone()
                }
            }.padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                XcAvatar(c.name, chatColor(c), c.online, 40.dp, if (c.group) "" else c.peer)
                Text(c.name, Modifier.padding(start = 12.dp).weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.AutoMirrored.Filled.Send, "Send", Modifier.size(20.dp), tint = XcColors.Accent)
            }
        }
    }
}

@Composable
private fun MessageInfo(m: XcMessage, group: Boolean) {
    fun at(t: Long) = if (t <= 0) "Not yet" else "${dayLabel(t)}, ${clock(t)}"
    Text("Message info", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
    Text(m.summary(), Modifier.padding(vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (m.mine) Mine else Their).padding(10.dp),
        fontSize = 14.sp, color = Color.White, maxLines = 4, overflow = TextOverflow.Ellipsis)
    @Composable fun row(label: String, value: String, ticks: XcTick? = null) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (ticks != null) { Ticks(ticks, 14); Spacer(Modifier.width(8.dp)) }
            Text(label, Modifier.weight(1f), fontSize = 15.sp, color = Color.White)
            Text(value, fontSize = 14.sp, color = XcColors.Sub)
        }
    }
    if (m.mine) {
        row("Sent", at(m.at), XcTick.Sent)
        row(if (group) "Delivered to everyone" else "Delivered", at(m.deliveredAt), XcTick.Delivered)
        row(if (group) "Read by everyone" else "Read", at(m.readAt), XcTick.Read)
        if (m.tick.ordinal >= XcTick.Delivered.ordinal && m.deliveredAt <= 0 && m.readAt <= 0) Text("Times aren't known for this message.", fontSize = 12.sp, color = XcColors.Sub)
    } else {
        row("From", m.fromName)
        row("Received", at(m.at))
    }
}

/** Chat info: who, mute, wallpaper, disappearing messages, starred, and the chat's media, links and docs. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun XcChatInfo(store: XcStore, chat: XcChat, messages: List<XcMessage>, onClose: () -> Unit, onSafety: () -> Unit, onPhoto: (XcMessage) -> Unit, light: Color = XcColors.Accent, onSearch: () -> Unit = {}, onCall: (Boolean) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    var tab by remember { mutableIntStateOf(0) }
    var pickWall by remember { mutableStateOf(false) }
    var pickBubble by remember { mutableStateOf(false) }
    val bubbles by XcBubble.changed.collectAsState()
    var pickKeep by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    var tone by remember { mutableStateOf<String?>(null) }
    val tones by XcTones.changed.collectAsState()
    tone?.let { XcToneSheet(it, chat.name, null) { tone = null } }
    // 0.9.45: the chat's own background, from the gallery, a link or the GIF search.
    val walls by XcWalls.changed.collectAsState()
    var wallLink by remember { mutableStateOf<String?>(null) }
    var wallGif by remember { mutableStateOf(false) }
    var pickCtl by remember { mutableStateOf(false) }
    var wallBusy by remember { mutableStateOf(false) }
    // 0.9.65: the sending doesn't belong to this page any more: leaving it at once used to stop it, and only you had the background.
    fun wall(get: suspend () -> String?) { wallBusy = true; XcWalls.go { val why = get(); wallBusy = false; if (why != null) XcToast.show(why) else { wallLink = null; if (XcWalls.forBoth(ctx)) XcWalls.give(ctx, chat.id) { XcToast.show(it ?: if (chat.group) "Everyone in the group sees it" else "You both see it now") } } } }
    fun wallOff(preset: Int = -1) { XcWalls.clear(ctx, chat.id); if (preset >= 0) store.setWallpaper(chat.id, preset); if (XcWalls.forBoth(ctx)) XcWalls.give(ctx, chat.id, preset) { w -> w?.let { XcToast.show(it) } } }
    val pickBack = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) wall { XcWalls.fromUri(ctx, chat.id, u) } }
    if (wallGif) XcGifSearch(false, { wallGif = false }) { h -> wallGif = false; wall { XcWalls.fromLink(ctx, chat.id, h.full) } }
    val linkRe = remember { Regex("""https?://[^\s]+""") }
    val media = messages.filter { it.photo != null }
    val links = messages.flatMap { m -> linkRe.findAll(m.text).map { it.value.trimEnd('.', ',', ')') to m }.toList() }
    val starred = messages.filter { it.starred }
    val keep = store.keepChoices(chat.id)
    val look = XcSurf.look
    Box(Modifier.fillMaxSize().background(XcColors.Bg)) {
        if (look) XcLight(light, strength = 0.8f)
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 40.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (look) XcGlassIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back", Modifier.padding(6.dp), onClick = onClose) else Box(Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onClose), Alignment.Center) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                    if (!look) Text(if (chat.group) "Group info" else "Contact info", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    XcAvatar(chat.name, chatColor(chat), false, if (look) 118.dp else 96.dp, if (chat.group) "" else chat.peer)
                    Text(chat.name, Modifier.padding(top = 12.dp), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    val people = messages.filter { !it.mine && it.from != XcStore.SYSTEM }.map { it.fromName }.distinct()
                    Text(if (chat.group) (people + "You").joinToString(", ") else if (store.encrypted) "Test contact · sealed with your own keys" else "Xconnect chat",
                        Modifier.padding(horizontal = 24.dp, vertical = 2.dp), fontSize = 13.sp, color = XcColors.Sub, textAlign = TextAlign.Center)
                }
            }
            if (look) item { SurfQuick(chat.muted, chat.group, onCall, onSearch) { store.toggleMute(chat.id) } }
            item {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(if (look) 28.dp else 18.dp)).background(if (look) Color(0x1AFFFFFF) else XcColors.Card)) {
                    if (!look) InfoRow(Icons.AutoMirrored.Outlined.VolumeOff, "Mute notifications", if (chat.muted) "On" else "Off") { store.toggleMute(chat.id) }
                    if (!chat.group) InfoRow(Icons.Outlined.Call, "Ringtone", remember(tone, tones) { XcTones.label(ctx, "r_${chat.peer}") }) { tone = "r_${chat.peer}" }
                    InfoRow(Icons.Outlined.MusicNote, "Message sound", remember(tone, tones) { XcTones.label(ctx, "m_${chat.id}") }) { tone = "m_${chat.id}" }
                    if (look) InfoRow(Icons.Outlined.Palette, "Bubble colour", remember(bubbles) { if (XcBubble.of(ctx, chat.id) == null) "Follows the picture" else "Your colour" }) { pickBubble = true }
                    InfoRow(Icons.Outlined.Wallpaper, "Chat background", remember(walls) { when (XcWalls.kind(ctx, chat.id)) { "video" -> "Your video"; "gif" -> "Your GIF"; "img" -> "Your picture"; else -> if (look && chat.wallpaper <= 0) "Their light" else xcWallpapers.getOrNull(chat.wallpaper)?.first ?: "Default" } }) { pickWall = true }
                    InfoRow(Icons.Outlined.Timer, "Disappearing messages", if (keep.isEmpty()) "${xcKeepLabel(chat.keepHours).replaceFirstChar { it.uppercase() }}, fixed" else xcKeepLabel(chat.keepHours).replaceFirstChar { it.uppercase() }) {
                        if (keep.isEmpty()) XcToast.show(if (chat.group) "Group messages clear after ${xcKeepLabel(chat.keepHours)}" else "This chat can't change it") else pickKeep = true
                    }
                    InfoRow(Icons.Outlined.StarOutline, "Starred messages", "${starred.size}") { tab = 3 }
                    if (!chat.group && !store.encrypted && XcControl.can) { val cc by XcControl.changed.collectAsState(); val whole = remember(cc) { XcControl.whole() }
                        InfoRow(Icons.Outlined.PhoneAndroid, "Take control", if (whole) "Whole phone" else "Xstream only") { pickCtl = true } }
                    if (store.encrypted) InfoRow(Icons.Outlined.Lock, "Encryption", "Safety number", onClick = onSafety)
                    else if (store.editable) { val kc by XcE2e.changed.collectAsState()
                        InfoRow(Icons.Outlined.Lock, "Encryption", remember(kc) { if (XcE2e.on(chat.id)) (if (XcE2e.checked(chat.id)) "End-to-end, checked" else "End-to-end") else XcE2e.waiting(chat.id).let { if (it.isEmpty()) "Getting ready" else "Waiting for $it to update" } }) { if (XcE2e.on(chat.id)) onSafety() else XcToast.show("It turns on by itself when everyone here has the new Xstream") } }
                }
            }
            item {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth().clip(CircleShape).background(XcColors.Card).padding(4.dp)) {
                    listOf("Media ${media.size}", "Links ${links.size}", "Docs", "Starred").forEachIndexed { i, t ->
                        Text(t, Modifier.weight(1f).clip(CircleShape).background(if (tab == i) Color(0x29E8323F) else Color.Transparent).clickable { tab = i }.padding(vertical = 8.dp),
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (tab == i) XcColors.Accent else Color.White, textAlign = TextAlign.Center, maxLines = 1)
                    }
                }
            }
            when (tab) {
                0 -> if (media.isEmpty()) item { InfoEmpty("No photos yet") } else items(media.chunked(3)) { row ->
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { m ->
                            Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                                .background(Brush.linearGradient(listOf(Color(0xFF333355), Color(0xFF11AA66), Color(0xFFDD9933)))).clickable { onPhoto(m) }, Alignment.Center) {
                                val f = m.photo?.file
                                if (f != null) AsyncImage(File(f), "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                else Text(if (m.viewOnce) "① ${m.photo?.label.orEmpty()}" else m.photo?.label.orEmpty(), fontSize = 11.sp, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(6.dp))
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                1 -> if (links.isEmpty()) item { InfoEmpty("No links yet") } else items(links) { (url, m) ->
                    Row(Modifier.fillMaxWidth().clickable { runCatching { uri.openUri(url) } }.padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Link, null, Modifier.size(22.dp), tint = XcColors.Accent)
                        Column(Modifier.padding(start = 14.dp).weight(1f)) {
                            Text(url, fontSize = 14.sp, color = XcColors.Seen, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${if (m.mine) "You" else m.fromName} · ${dayLabel(m.at)}", fontSize = 12.sp, color = XcColors.Sub)
                        }
                    }
                }
                2 -> item { InfoEmpty("No documents yet") }
                else -> if (starred.isEmpty()) item { InfoEmpty("No starred messages. Long-press a message › Star.") } else items(starred, key = { it.id }) { m ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)) {
                        Text("${if (m.mine) "You" else m.fromName} · ${dayLabel(m.at)}, ${clock(m.at)}", fontSize = 12.sp, color = XcColors.Sub)
                        Text(m.summary(), Modifier.padding(top = 3.dp).clip(RoundedCornerShape(12.dp)).background(if (m.mine) Mine else Their).padding(horizontal = 10.dp, vertical = 7.dp),
                            fontSize = 14.sp, color = Color.White)
                    }
                }
            }
        }
        XcSheet(pickCtl, { pickCtl = false }) {
            val cc by XcControl.changed.collectAsState(); val whole = remember(cc) { XcControl.whole() }
            Text("Take control", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("While you share your screen in a call, ${chat.name} can ask to use ${if (whole) "this phone" else "your Xstream"}. You are asked every time.", Modifier.padding(top = 6.dp, bottom = 10.dp), fontSize = 14.sp, color = XcColors.Sub)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("The whole phone", fontSize = 16.sp, color = Color.White); Text("For your own phones or family. Needs a small add-on and a switch in Android. Off: only Xstream.", fontSize = 13.sp, color = XcColors.Sub) }
                androidx.compose.material3.Switch(whole, { XcControl.setWhole(it) }, colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = XcColors.Accent))
            }
        }
        // 0.9.83 (C10): bubble colour, as in the preview: a small chat to see it, six colours, or follow the picture.
        XcSheet(pickBubble, { pickBubble = false }) {
            val own = remember(bubbles) { XcBubble.of(ctx, chat.id) }
            val now = own?.let { Color(it) } ?: light
            Text("Bubble colour", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Column(Modifier.padding(vertical = 14.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Color(0x66000000)).padding(horizontal = 14.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("How does this look?", Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xF22B2229)).padding(horizontal = 13.dp, vertical = 8.dp), fontSize = 15.sp, color = Color.White)
                val c by androidx.compose.animation.animateColorAsState(now, androidx.compose.animation.core.spring(stiffness = 300f), label = "pv")
                Text("Much better", Modifier.align(Alignment.End).clip(RoundedCornerShape(20.dp)).background(Brush.verticalGradient(listOf(XcSurf.deep(c, 0.76f), XcSurf.deep(c, 0.36f)))).padding(horizontal = 13.dp, vertical = 8.dp), fontSize = 15.sp, color = Color.White)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                XcBubble.colours.forEach { k ->
                    val on = own == k
                    Box(Modifier.size(46.dp).then(if (on) Modifier.border(2.5.dp, Color.White, CircleShape).padding(5.dp) else Modifier).clip(CircleShape).background(Color(k)).xcPress { XcBubble.set(ctx, chat.id, k) }.semantics { contentDescription = "Colour" })
                }
            }
            SurfSwitchRow("Follow the chat picture", "Takes a colour out of the background", own == null, first = true) { on -> XcBubble.set(ctx, chat.id, if (on) null else XcBubble.colours[1]) }
        }
        XcSheet(pickWall, { pickWall = false }) {
            Text("Chat background", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val all = remember(walls) { XcWalls.forBoth(ctx) }
                Text(if (chat.group) "For everyone in the group" else "For both of you", Modifier.weight(1f), fontSize = 15.sp, color = Color.White)
                androidx.compose.material3.Switch(all, { on -> XcWalls.setForBoth(ctx, on); if (on && XcWalls.kind(ctx, chat.id) != null) wall { null } }, colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = XcColors.Accent))
            }
            Text(if (wallBusy) "Getting it ready…" else (if (remember(walls) { XcWalls.forBoth(ctx) }) (if (chat.group) "Everyone in the group sees it." else "You both see it.") else "Only you see it.") + " A video can be 15 seconds and plays without sound.", Modifier.padding(bottom = 10.dp), fontSize = 13.sp, color = if (wallBusy) XcColors.Accent else XcColors.Sub)
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf<Pair<String, () -> Unit>>("Gallery" to { runCatching { pickBack.launch(arrayOf("image/*", "video/*")) } }, "Link" to { wallLink = if (wallLink == null) "" else null }, "GIFs" to { wallGif = true }).forEach { (t, act) ->
                    Box(Modifier.weight(1f).height(44.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).clickable(enabled = !wallBusy, onClick = act), Alignment.Center) { Text(t, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White) }
                }
            }
            wallLink?.let { l ->
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Color(0x14FFFFFF)).padding(horizontal = 14.dp, vertical = 13.dp)) {
                        if (l.isEmpty()) Text("https://…", fontSize = 16.sp, color = XcColors.Sub)
                        BasicTextField(l, { wallLink = it.take(2000) }, Modifier.fillMaxWidth(), singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(XcColors.Accent))
                    }
                    Text("Get", Modifier.padding(start = 8.dp).clip(CircleShape).background(XcColors.Accent).clickable(enabled = !wallBusy && l.isNotBlank()) { wall { XcWalls.fromLink(ctx, chat.id, l) } }.padding(horizontal = 18.dp, vertical = 12.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
            if (remember(walls) { XcWalls.kind(ctx, chat.id) != null }) {
                var dim by remember(walls) { mutableFloatStateOf(XcWalls.dim(ctx, chat.id)) }
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Darker", fontSize = 15.sp, color = Color.White)
                    androidx.compose.material3.Slider(dim, { dim = it }, Modifier.weight(1f).padding(horizontal = 12.dp), valueRange = 0f..0.85f, onValueChangeFinished = { XcWalls.setDim(ctx, chat.id, dim) },
                        colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = XcColors.Accent, inactiveTrackColor = Color(0x33FFFFFF)))
                    Text("Remove", Modifier.clip(CircleShape).clickable { wallOff() }.padding(8.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = XcColors.Seen)
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                xcWallpapers.forEachIndexed { i, (name, _) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(72.dp, 120.dp).clip(RoundedCornerShape(14.dp)).background(XcColors.Bg).background(if (look && i == 0) Brush.linearGradient(listOf(XcSurf.deep(light, 0.8f), XcSurf.Night)) else xcWallpaper(i))
                            .border(2.dp, if (chat.wallpaper == i) XcColors.Accent else XcColors.Line, RoundedCornerShape(14.dp))
                            .clickable { wallOff(i); pickWall = false })
                        Text(if (look && i == 0) "Their light" else name, Modifier.padding(top = 4.dp), fontSize = 12.sp, color = if (chat.wallpaper == i) XcColors.Accent else XcColors.Sub)
                    }
                }
            }
        }
        XcSheet(pickKeep, { pickKeep = false }) {
            Text("Disappearing messages", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(if (store.encrypted) "New messages disappear after the time you pick." else "Messages clear for both of you after the time you pick. You both see a note.",
                Modifier.padding(bottom = 8.dp), fontSize = 13.sp, color = XcColors.Sub)
            keep.forEach { h ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { scope.launch { store.setDisappearing(chat.id, h) }; pickKeep = false }.padding(vertical = 12.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(20.dp).clip(CircleShape).border(2.dp, if (chat.keepHours == h) XcColors.Accent else XcColors.Sub, CircleShape).padding(4.dp)
                        .clip(CircleShape).background(if (chat.keepHours == h) XcColors.Accent else Color.Transparent))
                    Text(if (h <= 0) "Off" else xcKeepLabel(h).replaceFirstChar { it.uppercase() }, Modifier.padding(start = 14.dp), fontSize = 16.sp, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun InfoRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (XcSurf.look) Color.White else XcColors.Accent)
        Text(title, Modifier.padding(start = 16.dp).weight(1f), fontSize = 15.sp, color = Color.White)
        Text(value, fontSize = 13.sp, color = XcColors.Sub)
    }
}

@Composable
private fun InfoEmpty(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(28.dp), color = XcColors.Sub, fontSize = 14.sp, textAlign = TextAlign.Center)
}
