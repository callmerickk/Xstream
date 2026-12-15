package com.example.streamnest

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.composed
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Switch: Feature.listenTogether · the Now playing side of "Listen together".
 * Room bar (listeners, queue), reactions, chat, joined notices, voice bubbles, and the room / shared-queue panels.
 * It reuses the Watch together pieces (ReactionsOverlay, QuickReactBar, ChatToasts, WtChatButton, WtChatPanel,
 * WtRoomNotices, Call.CallBubbles, TogetherInvite); nothing is copied.
 */
object ListenRoomUi {
    /** 0.9.35: the playing song's colour (set by the player), for the windows' background. */
    val cover = androidx.compose.runtime.mutableStateOf(Color(0xFF3A1016))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** The room panel (code, invite, who controls, leave / end) and the shared queue panel. */
    val panel = MutableStateFlow(false)
    val queueOpen = MutableStateFlow(false)
    private val busy = MutableStateFlow(false)

    /** Runs [block] on the app's own scope (it survives a dialog closing). */
    fun go(block: suspend () -> Unit) { scope.launch { block() } }

    /** The ⋮ menu row is for the song that is playing now. */
    fun menuApplies(item: YtmItem): Boolean =
        Feature.listenTogether && MusicPlayer.now.value.track?.id == "yt:" + item.id

    /** The ⋮ → "Listen together" row: opens the room panel when a room exists, else creates a room. */
    fun fromMenu(ctx: Context) {
        if (ListenRoom.isMusicRoom.value) { panel.value = true; return }
        start(ctx)
    }

    fun start(ctx: Context) {
        if (!Feature.listenTogether || busy.value) return
        busy.value = true
        val app = ctx.applicationContext
        scope.launch {
            ListenSync.init(app)
            val err = runCatching { ListenSync.startRoom(app) }.getOrElse { "Couldn't start the room: " + it.message }
            busy.value = false
            if (err != null) {
                MusicLog.add("room: not started · $err")
                Snack.show(err)
            } else {
                MusicLog.add("room: started, code ${(Together.code.value ?: "")}")
                panel.value = true
            }
        }
    }

    /** Host: close the room for everyone. Guest: leave. Same calls as Watch together. */
    fun leave() {
        val host = Together.isHost
        MusicLog.add(if (host) "room: host ended the room" else "room: left the room")
        scope.launch { if (host) Together.endRoom() else Together.leave() }
    }
}

/** Put this once at the end of the Music root Box. [visible] = Now playing is open and no full-screen video. */
@Composable
fun ListenRoomLayer(visible: Boolean) {
    if (!Feature.listenTogether) return
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { ListenSync.init(ctx.applicationContext) }
    val inRoom by ListenRoom.isMusicRoom.collectAsStateWithLifecycle()
    val panel by ListenRoomUi.panel.collectAsStateWithLifecycle()
    val queueOpen by ListenRoomUi.queueOpen.collectAsStateWithLifecycle()
    var chat by remember { mutableStateOf(false) }
    LaunchedEffect(inRoom) {
        if (!inRoom) { ListenRoomUi.panel.value = false; ListenRoomUi.queueOpen.value = false; chat = false }
    }
    if (inRoom && visible) {
        Box(Modifier.fillMaxSize()) {
            ReactionsOverlay(Modifier.fillMaxSize())
            ListenRoomBar(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 54.dp))
            QuickReactBar(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 100.dp))
            ChatToasts(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 190.dp))
            WtChatButton(Modifier.align(Alignment.CenterEnd).padding(end = 10.dp)) { chat = true }
            // "Priya joined", "X is loading…", "In sync ✓" (the same notices as Watch together)
            WtRoomNotices { if (ListenRoom.canControl() && MusicPlayer.now.value.playing) MusicPlayer.toggle() }
            // optional voice bubbles: Call lowers a friend's video on data saver, never turns it off
            CallBubbles(Modifier.fillMaxSize(), true) {}
            if (chat) WtChatPanel { chat = false }
        }
    }
    if (panel) ListenRoomDialog { ListenRoomUi.panel.value = false }
    if (queueOpen) ListenQueueDialog { ListenRoomUi.queueOpen.value = false }
}

@Composable
private fun ListenRoomBar(modifier: Modifier) {
    val members by Together.members.collectAsStateWithLifecycle()
    val queue by ListenRoom.queue.collectAsStateWithLifecycle()
    val names = listOf("You") + members.filterKeys { it != Together.me }.values.map { it.name ?: "Friend" }
    Row(
        modifier.smokyGlass(RoundedCornerShape(22.dp), true).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.clickable { ListenRoomUi.panel.value = true }, verticalAlignment = Alignment.CenterVertically) {
            ListenAvatars(names)
            Spacer(Modifier.width(8.dp))
            Text("Listening together · ${names.size}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(10.dp))
        Text("Queue ${queue.size}",
            Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x33FFFFFF))
                .clickable { ListenRoomUi.queueOpen.value = true }.padding(horizontal = 10.dp, vertical = 4.dp),
            color = Color.White, fontSize = 12.sp)
    }
}

@Composable
private fun ListenAvatars(names: List<String>) {
    Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
        names.take(4).forEach { ListenAvatar(it) }
        if (names.size > 4) ListenAvatar("+" + (names.size - 4))
    }
}

@Composable
private fun ListenAvatar(name: String) {
    val palette = listOf(0xFFE57373, 0xFF64B5F6, 0xFF81C784, 0xFFFFB74D, 0xFFBA68C8, 0xFF4DB6AC)
    val color = Color(palette[(name.hashCode() and 0x7fffffff) % palette.size])
    Box(Modifier.size(28.dp).clip(CircleShape).background(color).border(1.5.dp, Color(0xFF1D1D1D), CircleShape), Alignment.Center) {
        Text(if (name.startsWith("+")) name else name.trim().take(1).uppercase(),
            color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ListenRoomDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val everyone by ListenRoom.everyone.collectAsStateWithLifecycle()
    val queue by ListenRoom.queue.collectAsStateWithLifecycle()
    val code = (Together.code.value ?: "")
    val host = Together.isHost
    // 0.9.34: a small glass window that rises from the bottom (like Aiden), not a dialog in the middle.
    GlassBottomWindow(onClose, "Listen together") {
            Column {
                Text("Room code", color = Color(0xFFAAAAAA), fontSize = 12.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(code, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Spacer(Modifier.width(12.dp))
                    Text("Copy",
                        Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x33FFFFFF)).clickable {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Room code", code))
                            Snack.show("Code copied")
                        }.padding(horizontal = 10.dp, vertical = 4.dp),
                        color = Color.White, fontSize = 12.sp)
                }
                // Share link / invite friends / 🔔 ring: the same invite as Watch together
                TogetherInvite(code, MusicPlayer.now.value.track?.title ?: "Music") { Together.code.value }
                if (host) {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Everyone controls", color = Color.White, fontSize = 15.sp)
                            Text("Off: only you play, pause, skip and seek", color = Color(0xFFAAAAAA), fontSize = 12.sp)
                        }
                        Switch(everyone, { on -> ListenRoomUi.go { ListenRoom.setEveryone(on) } })
                    }
                } else {
                    Text(if (everyone) "Everyone in the room can control the music" else "Only the host can control the music",
                        Modifier.padding(top = 12.dp), color = Color(0xFFAAAAAA), fontSize = 13.sp)
                }
                TextButton({ ListenRoomUi.queueOpen.value = true; onClose() }) { Text("Shared queue (${queue.size})") }
            }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            TextButton({ ListenRoomUi.leave(); onClose() }) { Text(if (host) "End room" else "Leave", color = Color(0xFFFF6B6B)) }
            Spacer(Modifier.weight(1f))
            TextButton(onClose) { Text("Done", color = Color.White) }
        }
    }
}

@Composable
private fun ListenQueueDialog(onClose: () -> Unit) {
    val items by ListenRoom.queue.collectAsStateWithLifecycle()
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    val playingId = now.track?.id?.removePrefix("yt:")
    val ctx = LocalContext.current
    GlassBottomWindow(onClose, "Shared queue") {
            if (items.isEmpty()) {
                Text("No songs yet. Open any song's ⋮ menu and tap Add to queue.", color = Color(0xFFAAAAAA), fontSize = 14.sp)
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    itemsIndexed(items, key = { _, q -> q.key }) { i, q ->
                        val cur = q.entry.id.removePrefix("yt:") == playingId
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (ListenRoom.canControl()) MusicPlayer.jumpTo(i)
                                else Snack.show("Only the host can pick songs — the host can allow everyone")
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AsyncImage(q.entry.thumb, null, Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(q.entry.title, color = if (cur) MusicFix1.accent else Color.White, fontSize = 14.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(q.entry.artist, color = Color(0xFFAAAAAA), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(ListenTogether.addedBy(q.entry, Together.me), color = Color(0xFF8AB4F8), fontSize = 11.sp)
                            }
                            if (ListenRoom.canRemove(q)) {
                                Icon(Icons.Default.Close, "Remove", Modifier.size(22.dp).clickable { ListenRoomUi.go { ListenRoom.remove(q) } },
                                    tint = Color(0xFFAAAAAA))
                            }
                        }
                    }
                }
            }
    }
}

/** 0.9.34: the Listen together windows: smoky liquid glass, rising from the bottom, not too big (like Aiden). */
@Composable
internal fun GlassBottomWindow(onClose: () -> Unit, title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val ctx = LocalContext.current
    val maxH = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.6f).dp
    androidx.compose.ui.window.Dialog(onClose, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        val none = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        val shape = RoundedCornerShape(28.dp)
        Box(Modifier.fillMaxSize().clickable(none, null) { onClose() }, Alignment.BottomCenter) {
            androidx.compose.animation.AnimatedVisibility(shown,
                enter = androidx.compose.animation.slideInVertically(androidx.compose.animation.core.spring(dampingRatio = 0.82f, stiffness = 380f)) { it } + androidx.compose.animation.fadeIn()) {
                Column(Modifier.navigationBarsPadding().imePadding().padding(10.dp).fillMaxWidth().heightIn(max = maxH)
                    .upNextGlass(shape)
                    .clickable(none, null) { }
                    .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 12.dp)) {
                    Box(Modifier.align(Alignment.CenterHorizontally).width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x40FFFFFF)))
                    Text(title, Modifier.padding(top = 10.dp, bottom = 8.dp), color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    content()
                }
            }
        }
    }
}


/**
 * 0.9.35: the Up next page's background (the song's colour fading into near-black, solid so nothing behind shows
 * through) made into a glass slab: light rim on top, a soft sheen, darker lower edge, deep shadow.
 */
internal fun Modifier.upNextGlass(shape: androidx.compose.ui.graphics.Shape): Modifier = this.composed {
    val c = ListenRoomUi.cover.value
    val top = androidx.compose.ui.graphics.lerp(Color.Black, c, 0.6f)
    this.shadow(30.dp, shape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)
        .clip(shape)
        .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(top, Color(0xFF0E0E0E))))
        .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color(0x1FFFFFFF), 0.18f to Color(0x05FFFFFF), 1f to Color(0x22000000)))
        .border(1.2.dp, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0x66FFFFFF), Color(0x14FFFFFF), Color(0x0AFFFFFF), Color(0x26FFFFFF))), shape)
}
