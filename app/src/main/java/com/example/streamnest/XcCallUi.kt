package com.example.streamnest

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.SurfaceTexture
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.streamnest.xconnect.XcCallInfo
import com.example.streamnest.xconnect.XcCallPhase
import com.example.streamnest.xconnect.XcCallRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import java.util.concurrent.CountDownLatch

/*
 * Xconnect calls v1: the call screen (incoming, calling, in a call), its notifications, the foreground service that
 * keeps a call alive in the background, and the notification buttons. Ruby colours (XcColors), the approved preview's
 * layout. The screen asks for the mic (and the camera for video) only when a call starts or is accepted.
 */

class XcCallActivity : ComponentActivity() {
    companion object {
        const val DIAL_PEER = "xcDialPeer"; const val DIAL_NAME = "xcDialName"; const val DIAL_VIDEO = "xcDialVideo"
        const val ACCEPT = "xcAccept"
    }
    private val asked = MutableStateFlow<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Feature.xcCalls) { finish(); return }
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Cloud.init(applicationContext)
        XcCalls.init(applicationContext)
        asked.value = intent
        // Back makes the call small instead of leaving it.
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (live()) small() else finish() }
        })
        setContent { StreamNestTheme { XcCallScreen(asked, inSmall, onSmall = ::small, onClose = { finish() }) } }
    }

    /** 0.9.41: the call in Android's small floating window (over any app; drag it anywhere, tap it to return). */
    private val inSmall = MutableStateFlow(false)
    private fun live() = XcCalls.state.value?.phase.let { it == XcCallPhase.Connected || it == XcCallPhase.Reconnecting || it == XcCallPhase.Connecting || it == XcCallPhase.Calling }
    private fun small() {
        val ok = Build.VERSION.SDK_INT >= 26 && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE) && runCatching {
            enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(9, 14)).build())
        }.getOrDefault(false)
        if (!ok) moveTaskToBack(true)   // no small window on this phone: the call goes on behind, its notification brings it back
    }
    override fun onUserLeaveHint() { super.onUserLeaveHint(); if (live() && !inSmall.value && !asking) small() }
    /** A permission question is on screen (it must not turn the call small). */
    @Volatile internal var asking = false
    @Deprecated("Deprecated in Java")
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean) {
        @Suppress("DEPRECATION") super.onPictureInPictureModeChanged(isInPictureInPictureMode)
        inSmall.value = isInPictureInPictureMode
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        asked.value = intent
    }
}

private fun has(ctx: Context, p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

@Composable
private fun XcCallScreen(asked: MutableStateFlow<Intent?>, inSmall: MutableStateFlow<Boolean>, onSmall: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val tiny by inSmall.collectAsState()
    var camFor by remember { mutableStateOf(false) }   // the camera question is for turning video on during the call
    var withCam by remember { mutableStateOf(true) }   // an incoming video call can be answered with the camera off
    val call by XcCalls.state.collectAsState()
    val ask by asked.collectAsState()
    var waiting by remember { mutableStateOf(false) }   // the permission question is up
    var camNote by remember { mutableStateOf<String?>(null) }
    var pendingDial by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }

    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        waiting = false
        if (camFor) {
            camFor = false
            if (res[Manifest.permission.CAMERA] == true) XcCalls.camera(ctx, true) else XcToast.show("Allow the camera to turn on video")
            return@rememberLauncherForActivityResult
        }
        val mic = res[Manifest.permission.RECORD_AUDIO] ?: has(ctx, Manifest.permission.RECORD_AUDIO)
        val dial = pendingDial; pendingDial = null
        val video = dial?.third ?: call?.video ?: false
        if (video && !(res[Manifest.permission.CAMERA] ?: has(ctx, Manifest.permission.CAMERA))) camNote = "Camera permission is off, so your camera stays off"
        if (dial != null) {
            if (mic) XcCalls.dial(dial.first, dial.second, dial.third)
            else { XcToast.show("Allow the microphone to make calls"); onClose() }
        } else {
            if (mic) XcCalls.accept(withCam) else XcCalls.refused("Microphone permission is off")
        }
    }
    fun need(video: Boolean): Array<String> = (listOf(Manifest.permission.RECORD_AUDIO) + if (video) listOf(Manifest.permission.CAMERA) else emptyList())
        .filter { !has(ctx, it) }.toTypedArray()
    fun acceptNow() {
        val c = XcCalls.state.value ?: return
        val p = need(c.video && withCam)
        if (p.isEmpty()) XcCalls.accept(withCam) else { waiting = true; (ctx as? XcCallActivity)?.asking = true; perms.launch(p) }
    }

    LaunchedEffect(call?.id) { withCam = true; camNote = null }
    LaunchedEffect(waiting) { (ctx as? XcCallActivity)?.asking = waiting }
    // What this screen was opened for: dial a friend, or accept from the notification.
    LaunchedEffect(ask) {
        val i = ask ?: return@LaunchedEffect
        asked.value = null
        val peer = i.getStringExtra(XcCallActivity.DIAL_PEER)
        if (peer != null) {
            val name = i.getStringExtra(XcCallActivity.DIAL_NAME).orEmpty()
            val video = i.getBooleanExtra(XcCallActivity.DIAL_VIDEO, false)
            val p = need(video)
            if (p.isEmpty()) XcCalls.dial(peer, name, video) else { pendingDial = Triple(peer, name, video); waiting = true; (ctx as? XcCallActivity)?.asking = true; perms.launch(p) }
        } else if (i.getBooleanExtra(XcCallActivity.ACCEPT, false)) acceptNow()
    }
    // Nothing to show (the call ended and its last word was shown, or it was never there): close.
    LaunchedEffect(call == null, waiting, pendingDial) {
        if (call == null && !waiting && pendingDial == null) { delay(400); if (XcCalls.state.value == null) onClose() }
    }
    val notice by XcCalls.notice.collectAsState()
    LaunchedEffect(notice) { notice?.let { XcToast.show(it); XcCalls.notice.value = null; onClose() } }

    val c = call
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF2A070C), Color(0xFF14060A), XcColors.Bg)))) {
        if (c != null) CallBody(c, camNote, tiny, withCam, onWithCam = { withCam = it }, onSmall = onSmall, onAccept = { acceptNow() }, onCam = { on ->
            if (!on || has(ctx, Manifest.permission.CAMERA)) XcCalls.camera(ctx, on)
            else { camFor = true; waiting = true; (ctx as? XcCallActivity)?.asking = true; perms.launch(arrayOf(Manifest.permission.CAMERA)) }
        })
        if (!tiny) XcToastHost(Modifier.align(Alignment.BottomCenter).padding(bottom = 140.dp))
    }
}

private class Floating(val id: Long, val emoji: String, val x: Float)

@Composable
private fun CallBody(c: XcCallInfo, camNote: String?, tiny: Boolean, withCam: Boolean, onWithCam: (Boolean) -> Unit, onSmall: () -> Unit, onAccept: () -> Unit, onCam: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val videos by Call.videos.collectAsState()
    val mine by Call.localVideo.collectAsState()
    val mic by Call.micOn.collectAsState()
    val cam by Call.camOn.collectAsState()
    val front by Call.frontCam.collectAsState()
    val route by XcAudio.route.collectAsState()
    val members by Together.members.collectAsState()
    val quality by Call.quality.collectAsState()
    val talking by Call.talking.collectAsState()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val linked = c.phase == XcCallPhase.Connected || c.phase == XcCallPhase.Reconnecting
    val friendCam = members[c.peer]?.cam == true
    // 0.9.41: what shows follows each side's own camera, not how the call began: a voice call can get your picture, your
    // friend's, both or none at any time, and nobody is made to turn theirs on.
    val remote = videos[c.peer].takeIf { linked && friendCam }
    val self = mine.takeIf { cam && !c.phase.over }
    var selfBig by remember(c.id) { mutableStateOf(false) }
    var controls by remember(c.id) { mutableStateOf(true) }
    val both = remote != null && self != null
    LaunchedEffect(both) { if (!both) selfBig = false }
    LaunchedEffect(remote == null && self == null) { controls = true }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(c.phase) { while (true) { nowMs = System.currentTimeMillis(); delay(500) } }

    // Your friend turned video on while yours is off: a quiet note with a choice.
    var ask by remember(c.id) { mutableStateOf(false) }
    var hadFriendCam by remember(c.id) { mutableStateOf(c.video) }
    LaunchedEffect(friendCam, linked) {
        if (!linked) return@LaunchedEffect
        if (friendCam && !hadFriendCam) { XcSound.camOn(ctx); haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); if (!Call.camOn.value) { ask = true; controls = true } }
        if (!friendCam && hadFriendCam && c.phase == XcCallPhase.Connected && nowMs - c.connectedAt > 4_000) XcSound.camOff(ctx)
        if (!friendCam) ask = false
        hadFriendCam = friendCam
    }
    LaunchedEffect(cam) { if (cam) ask = false }
    LaunchedEffect(ask) { if (ask) { delay(12_000); ask = false } }

    // Reactions that float up, yours and your friend's.
    val floats = remember(c.id) { androidx.compose.runtime.mutableStateListOf<Floating>() }
    var pickReact by remember(c.id) { mutableStateOf(false) }
    fun float(e: String) { repeat(4) { floats += Floating(System.nanoTime() + it, e, 0.2f + 0.6f * Math.random().toFloat()) } }
    LaunchedEffect(c.id) { Call.callReacts.collect { float(it) } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val W = maxWidth; val H = maxHeight
        // While it rings (or your friend has no picture and the call isn't connected yet) your own camera fills the screen.
        val selfFull = self != null && remote == null && !linked
        if (remote == null && self == null || remote == null && !selfFull || tiny && remote == null) Box(Modifier.fillMaxSize(), Alignment.Center) {
            val ringing = c.phase == XcCallPhase.Ringing || c.phase == XcCallPhase.Calling
            val size = if (tiny) 64.dp else 128.dp
            val t = rememberInfiniteTransition(label = "ring").animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = androidx.compose.animation.core.LinearEasing)), label = "p")
            val live = ringing || c.peer in talking
            val ring = androidx.compose.animation.core.animateFloatAsState(if (live) 1f else 0f, tween(300), label = "ringOn")
            for (i in 0..1) Box(Modifier.size(size).graphicsLayer { val p = (t.value + i * 0.5f) % 1f; scaleX = 1f + p; scaleY = scaleX; alpha = (1f - p) * 0.6f * ring.value }.border(2.dp, Color(0xFFFF6F79), CircleShape))
            XcAvatar(c.peerName, Color(connectColor(c.peer)), false, size)
        }
        // The two pictures. Each is one layer that moves and scales, so swapping never blinks or restarts the video.
        if (remote != null) Picture(remote, false, big = !selfBig, tiny = tiny, W, H, onBig = { controls = !controls; pickReact = false }) {
            selfBig = !selfBig; haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        }
        if (self != null && !(tiny && !selfFull)) Picture(self, front, big = selfFull || (both && selfBig), tiny = tiny, W, H, onBig = { controls = !controls; pickReact = false }) {
            if (both) { selfBig = !selfBig; haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
        }

        if (tiny) {
            Text(if (linked) statusLine(c, nowMs) else c.peerName, Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).clip(CircleShape).background(Color(0x80000000)).padding(horizontal = 8.dp, vertical = 2.dp), fontSize = 12.sp, color = Color.White)
            return@BoxWithConstraints
        }

        // ── Top: small window, name, time, encrypted, flip ──
        val show = androidx.compose.animation.core.animateFloatAsState(if (controls) 1f else 0f, androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 420f), label = "callBars")
        Column(
            Modifier.fillMaxWidth().graphicsLayer { alpha = show.value; translationY = -(1f - show.value) * size.height }
                .background(Brush.verticalGradient(listOf(Color(if (remote != null || self != null) 0x8C000000 else 0x00000000L), Color.Transparent)))
                .pointerInput(Unit) { var d = 0f; detectVerticalDragGestures(onDragStart = { d = 0f }, onDragEnd = { if (d > 60.dp.toPx() && !c.phase.over && c.phase != XcCallPhase.Ringing) onSmall() }) { ch, dy -> ch.consume(); d += dy } }
                .statusBarsPadding().padding(top = 10.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                if (!c.phase.over && c.phase != XcCallPhase.Ringing) Round(Icons.Filled.KeyboardArrowDown, "Make the call small", Modifier.align(Alignment.TopStart), onSmall)
                Column(Modifier.align(Alignment.TopCenter).padding(horizontal = 54.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(c.peerName, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text(statusLine(c, nowMs), fontSize = 15.sp, color = if (c.phase.over) XcColors.Seen else Color(0xE0FFFFFF), textAlign = TextAlign.Center)
                    Row(Modifier.padding(top = 6.dp).clip(CircleShape).background(Color(0x55000000)).padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        val weak = linked && quality[c.peer] == 1
                        Icon(Icons.Filled.Lock, null, Modifier.size(11.dp), tint = XcColors.Seen)
                        Text(if (weak) "  Weak connection" else "  Encrypted", fontSize = 12.sp, color = if (weak) Color(0xFFFFC46B) else Color(0xD9FFFFFF))
                    }
                    camNote?.takeIf { c.video && !cam }?.let { Text(it, Modifier.padding(top = 6.dp), fontSize = 12.sp, color = XcColors.Sub, textAlign = TextAlign.Center) }
                }
                if (self != null) Round(Icons.Filled.Cameraswitch, "Flip the camera", Modifier.align(Alignment.TopEnd)) { Call.flip() }
            }
        }

        // ── Floating reactions ──
        floats.forEach { f ->
            androidx.compose.runtime.key(f.id) {
                val p = remember { androidx.compose.animation.core.Animatable(0f) }
                LaunchedEffect(Unit) { delay((0..260).random().toLong()); p.animateTo(1f, tween(1900, easing = androidx.compose.animation.core.LinearOutSlowInEasing)); floats.remove(f) }
                Text(f.emoji, Modifier.align(Alignment.BottomStart).graphicsLayer {
                    translationX = f.x * W.toPx() - 20.dp.toPx(); translationY = -150.dp.toPx() - p.value * H.toPx() * 0.5f
                    val s = 0.5f + 0.8f * (p.value * 4f).coerceAtMost(1f); scaleX = s; scaleY = s
                    alpha = if (p.value == 0f) 0f else ((1f - p.value) * 2f).coerceIn(0f, 1f)
                }, fontSize = 36.sp)
            }
        }

        // ── Bottom ──
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().graphicsLayer { translationY = (1f - show.value) * size.height; alpha = show.value }.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            val pop = androidx.compose.animation.scaleIn(androidx.compose.animation.core.spring(dampingRatio = 0.65f, stiffness = 420f), 0.8f) + androidx.compose.animation.fadeIn()
            val gone = androidx.compose.animation.scaleOut(tween(140), 0.9f) + androidx.compose.animation.fadeOut(tween(140))
            androidx.compose.animation.AnimatedVisibility(ask && !c.phase.over, enter = pop, exit = gone) {
                Column(Modifier.padding(bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xF21D212E)).padding(16.dp)) {
                    Text("${c.peerName} turned on video", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("Your camera is off. You can stay like this.", fontSize = 14.sp, color = XcColors.Sub)
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Turn on mine" to true, "Stay on audio" to false).forEach { (t, on) ->
                            Box(Modifier.weight(1f).height(44.dp).clip(CircleShape).background(if (on) XcColors.Accent else Color(0x24FFFFFF)).clickable { ask = false; if (on) onCam(true) }, Alignment.Center) { Text(t, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                        }
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(pickReact && linked, enter = pop, exit = gone) {
                Row(Modifier.padding(bottom = 12.dp).clip(CircleShape).background(Color(0xF21D212E)).padding(horizontal = 10.dp, vertical = 6.dp)) {
                    listOf("❤️", "😂", "👏", "🔥", "😮", "👍").forEach { e -> Text(e, Modifier.xcPress { float(e); Call.sendReact(c.peer, e) }.padding(8.dp), fontSize = 26.sp) }
                }
            }
            when {
                c.phase == XcCallPhase.Ringing -> {
                    if (c.video) Text(if (withCam) "Turn off my video" else "Answering without video", Modifier.padding(bottom = 26.dp).xcPress { onWithCam(!withCam) }.clip(CircleShape)
                        .background(if (withCam) Color(0x24FFFFFF) else Color.White).padding(horizontal = 20.dp, vertical = 12.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (withCam) Color.White else Color(0xFF14060A))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 36.dp).padding(bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        BigButton(Icons.Filled.CallEnd, "Decline", XcColors.Red, Color.White) { XcCalls.decline() }
                        BigButton(if (c.video && withCam) Icons.Filled.Videocam else Icons.Filled.Call, "Accept", Color(0xFF1F9D63), Color.White, onClick = onAccept)
                    }
                }
                c.phase.over -> {}
                else -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(34.dp)).background(Color(0xE614161F)).padding(horizontal = 6.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    SmallButton(if (cam) Icons.Filled.Videocam else Icons.Filled.VideocamOff, if (cam) "Stop video" else "Video", cam) { onCam(!cam) }
                    SmallButton(routeIcon(route), route.label, route != XcAudio.Route.Earpiece) { XcAudio.next(ctx) }
                    SmallButton(if (mic) Icons.Filled.Mic else Icons.Filled.MicOff, if (mic) "Mute" else "Muted", !mic) { Call.setMic(!mic) }
                    SmallButton(Icons.Filled.EmojiEmotions, "React", pickReact) { if (linked) pickReact = !pickReact }
                    SmallButton(Icons.Filled.CallEnd, "End", false, XcColors.Red) { XcCalls.hangup() }
                }
            }
        }
    }
}

@Composable
private fun Round(icon: ImageVector, desc: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.size(44.dp).xcPress(onClick).clip(CircleShape).background(Color(0x66000000)), Alignment.Center) { Icon(icon, desc, Modifier.size(24.dp), tint = Color.White) }
}

private fun routeIcon(r: XcAudio.Route): ImageVector = when (r) {
    XcAudio.Route.Earpiece -> Icons.Filled.PhoneInTalk
    XcAudio.Route.Speaker -> Icons.Filled.VolumeUp
    XcAudio.Route.Bluetooth -> Icons.Filled.Bluetooth
    XcAudio.Route.Headset -> Icons.Filled.Headset
}

private fun statusLine(c: XcCallInfo, now: Long): String = when {
    c.held && !c.phase.over -> "On hold while your phone call is on"
    else -> when (c.phase) {
        XcCallPhase.Calling -> if (c.remoteRinging) "Ringing…" else "Calling…"
        XcCallPhase.Ringing -> if (c.video) "Xconnect video call" else "Xconnect voice call"
        XcCallPhase.Connecting -> "Connecting…"
        XcCallPhase.Connected -> XcCalls.duration(now - c.connectedAt)
        XcCallPhase.Reconnecting -> "Reconnecting…"
        XcCallPhase.Busy -> "Busy · ${c.reason}"
        XcCallPhase.Declined -> c.reason
        XcCallPhase.Missed -> if (c.incoming) "Missed call" else "Missed call · no answer"
        XcCallPhase.Ended -> c.reason.ifBlank { "Call ended" } + if (c.connectedAt > 0) " · ${XcCalls.duration(c.endedAt - c.connectedAt)}" else ""
    }
}

@Composable
private fun BigButton(icon: ImageVector, label: String, bg: Color, tint: Color, size: Int = 72, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(size.dp).clip(CircleShape).background(bg).clickable(onClick = onClick), Alignment.Center) {
            Icon(icon, label.ifBlank { "Hang up" }, Modifier.size((size * 0.42f).dp), tint = tint)
        }
        if (label.isNotBlank()) Text(label, Modifier.padding(top = 8.dp), fontSize = 13.sp, color = Color(0xD9FFFFFF))
    }
}

@Composable
private fun SmallButton(icon: ImageVector, label: String, on: Boolean, colour: Color? = null, onClick: () -> Unit) {
    val bg by androidx.compose.animation.animateColorAsState(colour ?: if (on) Color.White else Color(0x2EFFFFFF), tween(200), label = "callBtn")
    Column(Modifier.width(66.dp).xcPress(onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(bg), Alignment.Center) {
            Icon(icon, null, Modifier.size(24.dp), tint = if (on && colour == null) Color(0xFF14060A) else Color.White)
        }
        Text(label, Modifier.padding(top = 5.dp), fontSize = 12.sp, color = Color(0xD9FFFFFF), maxLines = 1)
    }
}

/** The part of a full-screen picture that its small window shows: a centred box, rounded. */
private class WindowCut(private val top: Float, private val r: Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) =
        androidx.compose.ui.graphics.Outline.Rounded(androidx.compose.ui.geometry.RoundRect(0f, top, size.width, size.height - top, androidx.compose.ui.geometry.CornerRadius(r)))
}

/**
 * One side's video. [big]: it fills the screen; else a small window you can drag anywhere, which settles at the nearer
 * side. Changing between them only moves and scales the layer (the video itself keeps running at full size).
 */
@Composable
private fun Picture(track: VideoTrack, mirror: Boolean, big: Boolean, tiny: Boolean, W: androidx.compose.ui.unit.Dp, H: androidx.compose.ui.unit.Dp, onBig: () -> Unit, onSmall: () -> Unit) {
    val d = LocalDensity.current
    val w = with(d) { W.toPx() }; val h = with(d) { H.toPx() }
    val sw = with(d) { 108.dp.toPx() }; val sh = with(d) { 160.dp.toPx() }
    val edge = with(d) { 14.dp.toPx() }; val topMin = with(d) { 60.dp.toPx() }; val bottomMax = (h - sh - with(d) { 190.dp.toPx() }).coerceAtLeast(topMin)
    val scale = sw / w
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val pos = remember(W, H) { androidx.compose.animation.core.Animatable(Offset(w - sw - edge, with(d) { 118.dp.toPx() }), Offset.VectorConverter) }
    val f = androidx.compose.animation.core.animateFloatAsState(if (big || tiny) 1f else 0f, androidx.compose.animation.core.spring(dampingRatio = 0.86f, stiffness = 360f), label = "pic")
    val born = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { born.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.7f, stiffness = 340f)) }
    val isBig by androidx.compose.runtime.rememberUpdatedState(big || tiny)
    val tapBig by androidx.compose.runtime.rememberUpdatedState(onBig)
    val tapSmall by androidx.compose.runtime.rememberUpdatedState(onSmall)
    Box(
        Modifier.zIndex(if (big || tiny) 0f else 1f).fillMaxSize()
            .graphicsLayer {
                val k = f.value; val b = born.value
                val s = scale + (1f - scale) * k
                // What the window keeps of the picture's height, in the picture's own pixels.
                val cut = ((h - (sh / scale).coerceAtMost(h)) / 2f) * (1f - k).coerceIn(0f, 1f)
                val grow = if (k > 0.98f) 1f else 0.3f + 0.7f * b
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                scaleX = s * grow; scaleY = s * grow
                translationX = pos.value.x * (1f - k) + sw * (1f - grow) * (1f - k)
                translationY = (pos.value.y - cut * s * grow) * (1f - k) - cut * s * k
                alpha = b.coerceIn(0f, 1f)
                shape = WindowCut(cut, (18.dp.toPx() / s) * (1f - k).coerceIn(0f, 1f)); clip = true
            }
            .pointerInput(W, H) {
                detectDragGestures(
                    onDragEnd = { if (!isBig) scope.launch { val p = pos.value; pos.animateTo(Offset(if (p.x + sw / 2f < w / 2f) edge else w - sw - edge, p.y.coerceIn(topMin, bottomMax)), androidx.compose.animation.core.spring(dampingRatio = 0.7f, stiffness = 380f)) } },
                ) { ch, dd -> if (!isBig) { ch.consume(); scope.launch { pos.snapTo(pos.value + dd * scale) } } }
            }
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClickLabel = if (big) "Show or hide the buttons" else "Swap the two pictures") { if (isBig) tapBig() else tapSmall() }
            .background(Color.Black),
    ) { CallVideo(track, mirror = mirror, Modifier.fillMaxSize()) }
}

@Composable
private fun CallVideo(track: VideoTrack, mirror: Boolean, modifier: Modifier) {
    AndroidView(
        factory = { CallVideoView(it) },
        modifier = modifier,
        update = { v -> v.bind(track); v.setMirror(mirror) },
        onRelease = { it.release() },
    )
}

/** A call's video filling its view (cropped, never stretched). */
class CallVideoView(ctx: Context) : TextureView(ctx), TextureView.SurfaceTextureListener, VideoSink {
    private val renderer = EglRenderer("xcall")
    private var track: VideoTrack? = null
    private var ready = false

    init {
        surfaceTextureListener = this
        Call.eglContext()?.let { renderer.init(it, org.webrtc.EglBase.CONFIG_PLAIN, GlRectDrawer()); ready = true }
    }

    fun bind(t: VideoTrack?) {
        if (t === track) return
        runCatching { track?.removeSink(this) }
        track = t
        runCatching { t?.addSink(this) }
    }

    fun setMirror(m: Boolean) { if (ready) renderer.setMirror(m) }

    override fun onFrame(f: VideoFrame) { if (ready) renderer.onFrame(f) }
    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        if (!ready) return
        if (height > 0) renderer.setLayoutAspectRatio(width.toFloat() / height)
        renderer.createEglSurface(st)
    }
    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) { if (ready && height > 0) renderer.setLayoutAspectRatio(width.toFloat() / height) }
    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        if (ready) { val l = CountDownLatch(1); renderer.releaseEglSurface { l.countDown() }; runCatching { l.await(1, java.util.concurrent.TimeUnit.SECONDS) } }
        return true
    }
    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
    fun release() { runCatching { track?.removeSink(this) }; track = null; if (ready) runCatching { renderer.release() }; ready = false }
}

// ───────────── notifications ─────────────

object XcCallNotify {
    private const val RING = "xc_ring"; private const val ONGOING = "xc_ongoing"; private const val MISSED = "xc_missed"
    const val ID_RING = 7101; const val ID_ONGOING = 7102

    private fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(RING) == null) nm.createNotificationChannel(NotificationChannel(RING, "Xconnect calls", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); enableVibration(false); description = "Incoming Xconnect calls (the ringtone is played by the app)"
        })
        if (nm.getNotificationChannel(ONGOING) == null) nm.createNotificationChannel(NotificationChannel(ONGOING, "Xconnect call in progress", NotificationManager.IMPORTANCE_LOW))
        if (nm.getNotificationChannel(MISSED) == null) nm.createNotificationChannel(NotificationChannel(MISSED, "Xconnect missed calls", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun screen(ctx: Context, accept: Boolean = false, req: Int) = PendingIntent.getActivity(ctx, req,
        Intent(ctx, XcCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(XcCallActivity.ACCEPT, accept),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun action(ctx: Context, what: String, req: Int) = PendingIntent.getBroadcast(ctx, req,
        Intent(ctx, XcCallReceiver::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun incoming(ctx: Context, c: XcCallInfo) = runCatching {
        channels(ctx)
        val n = NotificationCompat.Builder(ctx, RING).setSmallIcon(R.drawable.ic_stat_signal)
            .setContentTitle(c.peerName).setContentText(if (c.video) "Incoming Xconnect video call" else "Incoming Xconnect voice call")
            .setCategory(NotificationCompat.CATEGORY_CALL).setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true).setAutoCancel(false).setTimeoutAfter(com.example.streamnest.xconnect.XcCallMachine.RING_MS + 5_000)
            .setContentIntent(screen(ctx, req = 1)).setFullScreenIntent(screen(ctx, req = 2), true)
            .addAction(0, "Decline", action(ctx, XcCallReceiver.DECLINE, 3))
            .addAction(0, "Accept", screen(ctx, accept = true, req = 4))
            .build()
        NotificationManagerCompat.from(ctx).notify(ID_RING, n)
    }

    fun cancelIncoming(ctx: Context) { runCatching { NotificationManagerCompat.from(ctx).cancel(ID_RING) } }

    fun ongoing(ctx: Context, c: XcCallInfo?): android.app.Notification {
        channels(ctx)
        val b = NotificationCompat.Builder(ctx, ONGOING).setSmallIcon(R.drawable.ic_stat_signal)
            .setContentTitle(c?.peerName ?: "Xconnect call")
            .setContentText(when (c?.phase) { XcCallPhase.Connected -> "Encrypted call · tap to return"; XcCallPhase.Calling -> "Calling…"; else -> "Connecting…" })
            .setCategory(NotificationCompat.CATEGORY_CALL).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(screen(ctx, req = 5))
            .addAction(0, "Hang up", action(ctx, XcCallReceiver.HANGUP, 6))
        if (c?.phase == XcCallPhase.Connected && c.connectedAt > 0) b.setUsesChronometer(true).setWhen(c.connectedAt).setShowWhen(true)
        return b.build()
    }

    fun missed(ctx: Context, r: XcCallRecord) = runCatching {
        channels(ctx)
        val open = PendingIntent.getActivity(ctx, 8, Intent(ctx, XconnectActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, MISSED).setSmallIcon(R.drawable.ic_stat_signal)
            .setContentTitle("Missed call from ${r.name}").setContentText(if (r.video) "Xconnect video call" else "Xconnect voice call")
            .setAutoCancel(true).setWhen(r.at).setShowWhen(true).setContentIntent(open).build()
        NotificationManagerCompat.from(ctx).notify(("missed" + r.id).hashCode(), n)
    }
}

/** Decline (incoming notification) and Hang up (call notification). */
class XcCallReceiver : BroadcastReceiver() {
    companion object { const val DECLINE = "com.example.streamnest.XC_DECLINE"; const val HANGUP = "com.example.streamnest.XC_HANGUP" }
    override fun onReceive(ctx: Context, i: Intent) {
        XcCalls.init(ctx)
        when (i.action) { DECLINE -> XcCalls.decline(); HANGUP -> XcCalls.hangup() }
    }
}

/** Keeps a call alive while the app is in the background (types microphone, and camera for a video call). */
class XcCallService : Service() {
    companion object {
        fun start(ctx: Context, camera: Boolean) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, XcCallService::class.java).putExtra("camera", camera)) }
                .onFailure { ActLog.add("XCALL", "background service couldn't start: ${it.javaClass.simpleName}") }
        }
        fun stop(ctx: Context) { runCatching { ctx.stopService(Intent(ctx, XcCallService::class.java)) } }
    }
    private var scope: CoroutineScope? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val cam = intent?.getBooleanExtra("camera", false) == true && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val types = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or (if (cam) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0) else 0
        val ok = runCatching { ServiceCompat.startForeground(this, XcCallNotify.ID_ONGOING, XcCallNotify.ongoing(this, XcCalls.state.value), types) }
            .onFailure { ActLog.add("XCALL", "background service refused: ${it.javaClass.simpleName}") }.isSuccess
        if (!ok) { stopSelf(); return START_NOT_STICKY }
        if (scope == null) scope = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { s ->
            s.launch {
                var last: XcCallPhase? = null
                XcCalls.state.collect { c ->
                    if (c == null || c.phase.over) { stopSelf(); return@collect }
                    if (c.phase != last) { last = c.phase; runCatching { NotificationManagerCompat.from(this@XcCallService).notify(XcCallNotify.ID_ONGOING, XcCallNotify.ongoing(this@XcCallService, c)) } }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { scope?.cancel(); scope = null; super.onDestroy() }
}
