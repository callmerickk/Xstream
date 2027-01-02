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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.StopScreenShare
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.TouchApp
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
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.foundation.layout.offset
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
        const val ACCEPT = "xcAccept"; const val CLEAR = "xcClear"
    }
    private val asked = MutableStateFlow<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = SurfWide.upright(this)   // a tablet may turn the call screen; phones stay upright
        if (!Feature.xcCalls) { finish(); return }
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(0), androidx.activity.SystemBarStyle.dark(0))   // always dark here: light clock and battery
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Cloud.init(applicationContext)
        XcCalls.init(applicationContext)
        XcControl.init(applicationContext)
        asked.value = intent
        // Back makes the call small instead of leaving it.
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (live()) small() else finish() }
        })
        setContent { remember { XcSurf.init(this); true }; StreamNestTheme { XcType { XcCallScreen(asked, inSmall, onSmall = ::small, onClose = { finish() }) } } }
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
        i.getIntExtra(XcCallActivity.CLEAR, 0).takeIf { it != 0 }?.let { NotificationManagerCompat.from(ctx).cancel(it) }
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
    val look = remember { XcSurf.init(ctx); XcSurf.look }
    Box(Modifier.fillMaxSize().then(if (look) Modifier else Modifier.background(Brush.verticalGradient(listOf(Color(0xFF2A070C), Color(0xFF14060A), XcColors.Bg))))) {
        // Surf UI: the call is in your friend's own light, which drifts slowly.
        if (look) XcLight(c?.let { XcLights.of(it.peer, connectColor(it.peer)) } ?: XcSurf.mine, live = !tiny)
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
    // 0.9.53: their microphone is off (told by their phone), your screen, their screen.
    val mutedNow = linked && members[c.peer]?.let { !it.mic } == true
    var friendMuted by remember(c.id) { mutableStateOf(false) }
    LaunchedEffect(mutedNow) { if (mutedNow) delay(900); friendMuted = mutedNow }   // not for the moment before their mic starts
    val sharing by Call.screenOn.collectAsState()
    val e2e by Call.endToEnd.collectAsState()
    val screens by Call.friendScreens.collectAsState()
    val friendScreen = c.peer in screens
    val asker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        (ctx as? XcCallActivity)?.asking = false
        r.data?.takeIf { r.resultCode == android.app.Activity.RESULT_OK }?.let { XcCalls.share(ctx, it) }
    }
    fun shareScreen() {
        if (sharing) { XcCalls.stopShare(ctx); return }
        (ctx as? XcCallActivity)?.asking = true
        runCatching { asker.launch((ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as android.media.projection.MediaProjectionManager).let { m ->
            // 0.9.58: the whole screen, not one app: touches could not be placed on a single app's picture.
            if (Build.VERSION.SDK_INT >= 34) m.createScreenCaptureIntent(android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay()) else m.createScreenCaptureIntent() }) }
            .onFailure { (ctx as? XcCallActivity)?.asking = false; XcToast.show("This phone can't share its screen") }
    }
    // 0.9.49: while the line is weak or changing, what was on the screen stays: the friend's camera counts as on until their
    // phone says otherwise, and the last picture is kept until the next one comes. Never a blank or black screen.
    var camKnown by remember(c.id) { mutableStateOf(false) }
    val saysCam = members[c.peer]?.cam
    LaunchedEffect(saysCam) { if (saysCam != null) camKnown = saysCam }
    val friendCam = saysCam ?: camKnown
    // 0.9.41: what shows follows each side's own camera, not how the call began: a voice call can get your picture, your
    // friend's, both or none at any time, and nobody is made to turn theirs on.
    var lastTrack by remember(c.id) { mutableStateOf<VideoTrack?>(null) }
    LaunchedEffect(videos[c.peer]) { videos[c.peer]?.let { lastTrack = it } }
    val remote = (videos[c.peer] ?: lastTrack).takeIf { linked && friendCam && !sharing }   // 0.9.65: while one of you shares the screen, no faces
    val self = mine.takeIf { cam && !sharing && !friendScreen && !c.phase.over }
    var selfBig by remember(c.id) { mutableStateOf(false) }
    var controls by remember(c.id) { mutableStateOf(true) }
    val both = remote != null && self != null
    LaunchedEffect(both) { if (!both) selfBig = false }
    LaunchedEffect(remote == null && self == null) { controls = true }
    // 0.9.65: over a picture the bars go by themselves after 4 s; any touch keeps them for 4 more.
    var touches by remember(c.id) { mutableStateOf(0) }
    val reader = remember { (ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager)?.isTouchExplorationEnabled == true }
    var small by remember(c.id) { mutableStateOf(true) }   // the small window: thrown off the side = put away
    LaunchedEffect(cam) { if (cam) small = true }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(c.phase) { while (true) { nowMs = System.currentTimeMillis(); delay(500) } }

    // Your friend turned video on while yours is off: a quiet note with a choice.
    var ask by remember(c.id) { mutableStateOf(false) }
    var hadFriendCam by remember(c.id) { mutableStateOf(c.video) }
    LaunchedEffect(friendCam, linked) {
        if (!linked) return@LaunchedEffect
        if (friendCam && !hadFriendCam && !friendScreen) { XcSound.camOn(ctx); haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); if (!Call.camOn.value) { ask = true; controls = true } }
        if (!friendCam && hadFriendCam && c.phase == XcCallPhase.Connected && nowMs - c.connectedAt > 4_000) XcSound.camOff(ctx)
        if (!friendCam) ask = false
        hadFriendCam = friendCam
    }
    LaunchedEffect(cam) { if (cam) ask = false }
    LaunchedEffect(ask) { if (ask) { delay(12_000); ask = false } }

    // Reactions that float up, yours and your friend's.
    val floats = remember(c.id) { androidx.compose.runtime.mutableStateListOf<Floating>() }
    var pickReact by remember(c.id) { mutableStateOf(false) }
    LaunchedEffect(controls, touches, remote != null, c.phase, ask, pickReact, tiny) { if (controls && remote != null && c.phase == XcCallPhase.Connected && !ask && !pickReact && !reader) { delay(4_000); controls = false } }
    fun float(e: String) { repeat(4) { floats += Floating(System.nanoTime() + it, e, 0.2f + 0.6f * Math.random().toFloat()) } }
    LaunchedEffect(c.id) { Call.callReacts.collect { float(it) } }

    // 0.9.43: 0 while your phone rings (name large, picture in the middle), 1 once it's answered (both have moved up).
    val moved = androidx.compose.animation.core.animateFloatAsState(if (c.phase == XcCallPhase.Ringing) 0f else 1f, androidx.compose.animation.core.spring(dampingRatio = 0.86f, stiffness = 180f), label = "answered")
    var texting by remember(c.id) { mutableStateOf(false) }

    // 0.9.58: phone control. In control, the friend's screen is all there is, with a slim pill over it.
    val helper by XcControl.helper.collectAsState(); val by by XcControl.by.collectAsState()
    if (helper == XcControl.Helper.On && !tiny && friendScreen) { XcDrive(videos[c.peer] ?: lastTrack, c.peerName); return }

    // Pulled down from the top, the whole call follows the finger and gets smaller; let go = the small window.
    val fall = remember { androidx.compose.animation.core.Animatable(0f) }; val fallScope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); if (e.type == androidx.compose.ui.input.pointer.PointerEventType.Press || e.type == androidx.compose.ui.input.pointer.PointerEventType.Release) touches++ } } }.graphicsLayer { val f = fall.value; if (f > 0f) { translationY = f; val z = 1f - 0.3f * (f / size.height).coerceIn(0f, 1f); scaleX = z; scaleY = z; shape = RoundedCornerShape(28.dp); clip = true } }) {
        val W = maxWidth; val H = maxHeight
        // While it rings (or your friend has no picture and the call isn't connected yet) your own camera fills the screen.
        val selfFull = self != null && remote == null && !linked
        // 0.9.83 (C12), as in the preview: in Surf UI their picture fills the screen and drifts slowly, darker at the top and bottom.
        val face = remember(c.peer) { if (XcSurf.look) XcFaces.of(ctx, c.peer) else null }
        val bleed = face != null && !tiny && remote == null && !selfFull
        if (bleed) Box(Modifier.fillMaxSize()) {
            val drift = rememberInfiniteTransition(label = "drift").animateFloat(0f, 1f, infiniteRepeatable(tween(12_000, easing = androidx.compose.animation.core.FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "d")
            coil.compose.AsyncImage(face, null, Modifier.fillMaxSize().graphicsLayer { val z = 1.02f + 0.12f * drift.value; scaleX = z; scaleY = z; translationX = -8.dp.toPx() * drift.value; translationY = -8.dp.toPx() * drift.value }, contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x99000000), 0.26f to Color.Transparent, 0.48f to Color.Transparent, 1f to Color(0xCC000000))))
        }
        if (!bleed && (remote == null && self == null || remote == null && !selfFull || tiny && remote == null)) Box(Modifier.fillMaxSize(), Alignment.Center) {
            val ringing = c.phase == XcCallPhase.Ringing || c.phase == XcCallPhase.Calling
            val look = XcSurf.look; val ringColour = if (look) androidx.compose.ui.graphics.lerp(XcLights.of(c.peer, connectColor(c.peer)), Color.White, 0.3f) else Color(0xFFFF6F79)
            val size = if (tiny) 64.dp else if (look) 172.dp else 128.dp
            val t = rememberInfiniteTransition(label = "ring").animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = androidx.compose.animation.core.LinearEasing)), label = "p")
            val live = ringing || c.peer in talking
            val ring = androidx.compose.animation.core.animateFloatAsState(if (live) 1f else 0f, tween(300), label = "ringOn")
            // The picture glides up once the call is answered.
            Box(Modifier.graphicsLayer { val k = if (tiny) 1f else moved.value; translationY = if (tiny) 0f else (-14.dp.toPx() - 56.dp.toPx() * k); val z = 1.14f - 0.14f * k; scaleX = z; scaleY = z }, Alignment.Center) {
                for (i in 0..(if (look) 2 else 1)) Box(Modifier.size(size).graphicsLayer { val p = (t.value + i * (if (look) 0.334f else 0.5f)) % 1f; scaleX = 1f + p * (if (look) 0.85f else 1f); scaleY = scaleX; alpha = (1f - p) * 0.6f * ring.value }.border(2.dp, ringColour, CircleShape))
                XcAvatar(c.peerName, Color(connectColor(c.peer)), false, size, c.peer)
            }
        }
        // The two pictures. Each is one layer that moves and scales, so swapping never blinks or restarts the video.
        val selfSmall = self != null && !selfFull && !(both && selfBig); val friendSmall = remote != null && selfBig
        if (remote != null && (small || !friendSmall)) Picture(remote, false, big = !selfBig, tiny = tiny, W, H, whole = friendScreen, onAway = { small = false }, onBig = { controls = !controls; pickReact = false }) {
            selfBig = !selfBig; haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
        }
        if (self != null && !(tiny && !selfFull) && (small || !selfSmall)) Picture(self, front, big = selfFull || (both && selfBig), tiny = tiny, W, H, onAway = { small = false }, onBig = { controls = !controls; pickReact = false }) {
            if (both) { selfBig = !selfBig; haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
        }

        if (tiny) {
            Text(if (linked) statusLine(c, nowMs) else c.peerName, Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).clip(CircleShape).background(Color(0x80000000)).padding(horizontal = 8.dp, vertical = 2.dp), fontSize = 12.sp, color = Color.White)
            return@BoxWithConstraints
        }

        if (!small && both) Box(Modifier.align(Alignment.CenterEnd).offset(y = (-90).dp).xcPress { small = true }.clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)).background(Color(0x99000000)).padding(horizontal = 7.dp, vertical = 14.dp)) { Icon(Icons.Filled.Videocam, "Show the small window", Modifier.size(18.dp), tint = Color.White) }

        // ── Top: small window, name, time, encrypted, flip ──
        val show = androidx.compose.animation.core.animateFloatAsState(if (controls) 1f else 0f, androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 420f), label = "callBars")
        Column(
            Modifier.fillMaxWidth().graphicsLayer { alpha = show.value; translationY = -(1f - show.value) * size.height }
                .background(Brush.verticalGradient(listOf(Color(if (remote != null || self != null) 0x8C000000 else 0x00000000L), Color.Transparent)))
                .pointerInput(Unit) { detectVerticalDragGestures(onDragEnd = { if (fall.value > 90.dp.toPx() && !c.phase.over && c.phase != XcCallPhase.Ringing) onSmall(); fallScope.launch { fall.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 420f)) } },
                    onDragCancel = { fallScope.launch { fall.animateTo(0f) } }) { ch, dy -> ch.consume(); val to = (fall.value + dy * (1f - 0.3f * fall.value / size.height.coerceAtLeast(1))).coerceAtLeast(0f); fallScope.launch { fall.snapTo(to) } } }
                .statusBarsPadding().padding(top = 10.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                if (!c.phase.over && c.phase != XcCallPhase.Ringing) Round(Icons.Filled.KeyboardArrowDown, "Make the call small", Modifier.align(Alignment.TopStart), onSmall)
                Column(Modifier.align(Alignment.TopCenter).padding(horizontal = 54.dp).graphicsLayer {
                    val k = moved.value; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                    scaleX = 1.22f - 0.22f * k; scaleY = scaleX; translationY = 46.dp.toPx() * (1f - k)
                }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(c.peerName, fontSize = if (XcSurf.look) 42.sp else 24.sp, lineHeight = if (XcSurf.look) 46.sp else 30.sp, letterSpacing = if (XcSurf.look) (-2).sp else 0.sp, fontWeight = if (XcSurf.look) FontWeight.ExtraBold else FontWeight.Bold, color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text(statusLine(c, nowMs), fontSize = if (XcSurf.look) 16.sp else 15.sp, fontWeight = if (XcSurf.look) FontWeight.SemiBold else FontWeight.Normal, color = if (c.phase.over) XcColors.Seen else Color(0xE0FFFFFF), textAlign = TextAlign.Center)
                    // 0.9.83 (C12): where the sound goes, as a pill under the time; it springs when it changes.
                    if (XcSurf.look && linked) {
                        val pop = remember { androidx.compose.animation.core.Animatable(1f) }
                        LaunchedEffect(route) { pop.snapTo(0.85f); pop.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 500f)) }
                        Row(Modifier.padding(top = 12.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.xcGlass(CircleShape, Color(0xB817121A)).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(routeIcon(route), null, Modifier.size(19.dp), tint = Color.White)
                            Text(when (route) { XcAudio.Route.Bluetooth, XcAudio.Route.Headset -> "Your earbuds"; XcAudio.Route.Speaker -> "Speaker"; else -> "Phone" }, Modifier.padding(start = 8.dp), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        }
                    }
                    Row(Modifier.padding(top = 6.dp).clip(CircleShape).background(Color(0x55000000)).padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        val weak = linked && (quality[c.peer] == 1 || c.phase == XcCallPhase.Reconnecting && nowMs - c.phaseAt > 6_000)
                        Icon(Icons.Filled.Lock, null, Modifier.size(11.dp), tint = XcColors.Seen)
                        Text(if (weak) "  Weak connection" else if (e2e) "  End-to-end encrypted" else "  Encrypted", fontSize = 12.sp, color = if (weak) Color(0xFFFFC46B) else Color(0xD9FFFFFF))
                    }
                    androidx.compose.animation.AnimatedVisibility(friendMuted) {
                        Row(Modifier.padding(top = 6.dp).clip(CircleShape).background(Color(0x8C000000)).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.MicOff, null, Modifier.size(14.dp), tint = Color(0xFFFF8D95)); Text("  ${c.peerName} is muted", fontSize = 13.sp, color = Color.White, maxLines = 1)
                        }
                    }
                    camNote?.takeIf { c.video && !cam }?.let { Text(it, Modifier.padding(top = 6.dp), fontSize = 12.sp, color = XcColors.Sub, textAlign = TextAlign.Center) }
                }
                if (self != null) Round(Icons.Filled.Cameraswitch, "Flip the camera", Modifier.align(Alignment.TopEnd)) { Call.flip() }
            }
        }

        // With the buttons hidden, the mute sign stays in the corner. Your own shared screen has a clear way to stop.
        if (friendMuted && !controls) Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp).size(36.dp).clip(CircleShape).background(Color(0x8C000000)), Alignment.Center) { Icon(Icons.Filled.MicOff, "${c.peerName} is muted", Modifier.size(19.dp), tint = Color(0xFFFF8D95)) }
        if (sharing) Row(Modifier.align(Alignment.Center).padding(top = 150.dp).clip(CircleShape).background(XcColors.Accent).clickable { XcCalls.stopShare(ctx) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.StopScreenShare, null, Modifier.size(20.dp), tint = Color.White); Text("  You're sharing your screen. Stop", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        // Their screen is here: the hand takes control of it. Drag it anywhere.
        var hand by remember(c.id) { mutableStateOf(Offset.Zero) }
        if (friendScreen && remote != null && linked) Row(Modifier.align(Alignment.CenterEnd).padding(end = 14.dp).offset { androidx.compose.ui.unit.IntOffset(hand.x.toInt(), hand.y.toInt()) }
            .pointerInput(W, H) { val w = W.toPx(); val h = H.toPx(); val s = 54.dp.toPx(); val e = 14.dp.toPx()
                detectDragGestures(onDragEnd = { hand = Offset(if (hand.x < -(w - s) / 2f + e) -(w - s - 2 * e) else 0f, hand.y) }) { ch, d -> ch.consume(); hand = Offset((hand.x + d.x).coerceIn(-(w - s - 2 * e), e), (hand.y + d.y).coerceIn(-h / 2f + 110.dp.toPx(), h / 2f - 60.dp.toPx())) } }
            .graphicsLayer { alpha = if (helper == XcControl.Helper.Off) show.value.coerceAtLeast(0.55f) else 1f }.xcPress { if (helper == XcControl.Helper.Off) XcControl.take(c.peer, c.peerName) else XcControl.leave() }
            .clip(CircleShape).background(XcColors.Accent).padding(horizontal = if (helper == XcControl.Helper.Off) 14.dp else 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.TouchApp, if (helper == XcControl.Helper.Off) "Take control" else "Stop asking", Modifier.size(26.dp), tint = Color.White)
            if (helper != XcControl.Helper.Off) Text(if (helper == XcControl.Helper.Setup) "  ${c.peerName} is turning it on" else "  Waiting for ${c.peerName}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        if (by != null) Row(Modifier.align(Alignment.Center).padding(top = 40.dp).clip(CircleShape).background(Color.White).clickable { XcControl.stop() }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.TouchApp, null, Modifier.size(20.dp), tint = Color(0xFF9C1020)); Text(if (XcControl.whole()) "  ${c.peerName} controls this phone. Stop" else "  ${c.peerName} is using your Xstream. Stop", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color(0xFF9C1020))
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
                    if (c.video) Text(if (XcSurf.look) "Answer without video" else if (withCam) "Turn off my video" else "Answering without video", Modifier.padding(bottom = 26.dp).xcPress { onWithCam(!withCam) }.clip(CircleShape)
                        .background(if (withCam) (if (XcSurf.look) Color(0x73000000) else Color(0x24FFFFFF)) else Color.White).padding(horizontal = 20.dp, vertical = 12.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (withCam) Color.White else Color(0xFF14060A))
                    // 0.9.83 (C12): Surf UI answers as in the preview: Decline, Message, Answer.
                    if (XcSurf.look) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.SpaceAround) {
                        RingButton(Icons.Filled.CallEnd, "Decline", XcColors.Red) { XcCalls.decline() }
                        RingButton(Icons.Filled.Message, "Message", Color(0x38FFFFFF)) { texting = true }
                        RingButton(if (c.video && withCam) Icons.Filled.Videocam else Icons.Filled.Call, "Answer", Color(0xFF22A861)) { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); onAccept() }
                    } else SwipeAnswer(video = c.video && withCam, onAccept = onAccept, onDecline = { XcCalls.decline() }, onMessage = { texting = true })
                }
                c.phase.over -> {}
                else -> Row(Modifier.graphicsLayer { translationY = (1f - moved.value) * 180.dp.toPx(); alpha = moved.value.coerceIn(0f, 1f) }.fillMaxWidth().then(if (XcSurf.look) Modifier.xcGlass(RoundedCornerShape(38.dp), Color(0xD91D161B)) else Modifier.clip(RoundedCornerShape(34.dp)).background(Color(0xE614161F))).padding(horizontal = if (XcSurf.look) 6.dp else 10.dp, vertical = if (XcSurf.look) 11.dp else 14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    val mineOn = cam && !sharing
                    if (XcSurf.look) SmallButton(if (mic) Icons.Filled.Mic else Icons.Filled.MicOff, if (mic) "Mute" else "Muted", !mic) { Call.setMic(!mic) }   // 0.9.83 (C12): the preview's order
                    SmallButton(if (mineOn) Icons.Filled.Videocam else Icons.Filled.VideocamOff, if (mineOn) "Stop video" else "Video", mineOn) { onCam(!mineOn) }
                    SmallButton(routeIcon(route), route.label, route != XcAudio.Route.Earpiece) { XcAudio.next(ctx) }
                    if (!XcSurf.look) SmallButton(if (mic) Icons.Filled.Mic else Icons.Filled.MicOff, if (mic) "Mute" else "Muted", !mic) { Call.setMic(!mic) }
                    SmallButton(if (sharing) Icons.Filled.StopScreenShare else Icons.Filled.ScreenShare, if (sharing) "Stop sharing your screen" else "Share your screen", sharing) { if (linked) shareScreen() else XcToast.show("Share your screen when the call is connected") }
                    SmallButton(Icons.Filled.EmojiEmotions, "React", pickReact) { if (linked) pickReact = !pickReact }
                    SmallButton(Icons.Filled.CallEnd, "End", false, XcColors.Red) { XcCalls.hangup() }
                }
            }
        }

        XcControlAsk()
        // Decline with a message: it goes to your chat with them.
        XcSheet(texting && c.phase == XcCallPhase.Ringing, { texting = false }) {
            Text("Decline and send", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(bottom = 6.dp))
            listOf("Can't talk now. What's up?", "I'll call you back soon.", "Call me later?", "Please text me.").forEach { t ->
                Text(t, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { texting = false; XcCalls.declineWith(t) }.padding(vertical = 14.dp, horizontal = 8.dp), fontSize = 17.sp, color = Color.White)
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
        XcCallPhase.Reconnecting -> XcCalls.duration(now - c.connectedAt)   // 0.9.49: the call just goes on (a small "Weak connection" shows after 6 s)
        XcCallPhase.Busy -> "Busy · ${c.reason}"
        XcCallPhase.Declined -> c.reason
        XcCallPhase.Missed -> if (c.incoming) "Missed call" else "Missed call · no answer"
        XcCallPhase.Ended -> c.reason.ifBlank { "Call ended" } + if (c.connectedAt > 0) " · ${XcCalls.duration(c.endedAt - c.connectedAt)}" else ""
    }
}

/** 0.9.83 (C12): a ringing call's big round button with its word under it, as in the preview. */
@Composable
private fun RingButton(icon: ImageVector, label: String, colour: Color, onClick: () -> Unit) {
    Column(Modifier.width(86.dp).xcPress(onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(70.dp).clip(CircleShape).background(colour), Alignment.Center) { Icon(icon, null, Modifier.size(30.dp), tint = Color.White) }
        Text(label, Modifier.padding(top = 8.dp), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

/** 0.9.43 (the owner's choice): an icon alone; [label] is what TalkBack reads. */
@Composable
private fun SmallButton(icon: ImageVector, label: String, on: Boolean, colour: Color? = null, onClick: () -> Unit) {
    val bg by androidx.compose.animation.animateColorAsState(colour ?: if (on) Color.White else Color(0x2EFFFFFF), tween(200), label = "callBtn")
    Box(Modifier.size(if (XcSurf.look) 54.dp else 48.dp).xcPress(onClick).clip(CircleShape).background(bg), Alignment.Center) {
        Icon(icon, label, Modifier.size(24.dp), tint = if (on && colour == null) Color(0xFF14060A) else Color.White)
    }
}

/**
 * An incoming call's answer (0.9.43, as in the owner's recording): arrows climb towards the top, the green button lifts a
 * little every 2 s; swipe it up to answer (let go too early and it slides back). Red: tap, or swipe up. Message: a short
 * text instead of the call. Everything moves in the drawing step only.
 */
@Composable
private fun SwipeAnswer(video: Boolean, onAccept: () -> Unit, onDecline: () -> Unit, onMessage: () -> Unit) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val need = with(LocalDensity.current) { 120.dp.toPx() }
    val y = remember { androidx.compose.animation.core.Animatable(0f) }
    var held by remember { mutableStateOf(false) }
    var gone by remember { mutableStateOf(false) }
    val accept by androidx.compose.runtime.rememberUpdatedState(onAccept)
    val time = rememberInfiniteTransition(label = "answer").animateFloat(0f, 1f, infiniteRepeatable(tween(2000, easing = androidx.compose.animation.core.LinearEasing)), label = "t")
    val ctx = LocalContext.current
    val touchReader = remember { (ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager)?.let { it.isEnabled && it.isTouchExplorationEnabled } == true }
    val back = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.62f, stiffness = 380f)
    fun answer() {
        if (gone) return
        gone = true
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        accept()
        // Still here a moment later: Android asked for the microphone, or it didn't go through. The button comes back.
        scope.launch { y.animateTo(-need * 1.5f, tween(180)); delay(1_200); gone = false; y.animateTo(0f, back) }
    }
    fun part() = (-y.value / need).coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.graphicsLayer { alpha = 1f - part() }, horizontalAlignment = Alignment.CenterHorizontally) {
            for (i in 3 downTo 0) Icon(Icons.Filled.KeyboardArrowUp, null, Modifier.size(28.dp, 17.dp).graphicsLayer {
                val d = (time.value * 5f - i).let { if (it < 0f) it + 5f else it }
                alpha = 0.18f + 0.82f * (1f - kotlin.math.abs(d - 0.6f) / 1.1f).coerceIn(0f, 1f)
            }, tint = Color.White)
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, start = 26.dp, end = 26.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.graphicsLayer { alpha = 1f - part() }.size(62.dp).xcPress(onDecline).clip(CircleShape).background(XcColors.Red)
                .pointerInput(Unit) { var d = 0f; detectVerticalDragGestures(onDragStart = { d = 0f }, onDragEnd = { if (d < -60.dp.toPx()) onDecline() }) { ch, dy -> ch.consume(); d += dy } }, Alignment.Center) {
                Icon(Icons.Filled.CallEnd, "Decline", Modifier.size(28.dp), tint = Color.White)
            }
            Box(
                Modifier.graphicsLayer {
                    // A small hop in the first quarter of every 2 s, not while it's held.
                    val t = time.value; val hop = if (held || gone || y.value != 0f || t > 0.4f) 0f else kotlin.math.sin(t / 0.4f * Math.PI.toFloat()) * 12.dp.toPx()
                    translationY = y.value - hop
                    alpha = 1f - 0.75f * part(); val z = 1f + 0.08f * part(); scaleX = z; scaleY = z
                }.size(80.dp).clip(CircleShape).background(Color(0xFF1F9D63))
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { held = true },
                            onDragEnd = { held = false; if (y.value <= -need) answer() else scope.launch { y.animateTo(0f, back) } },
                            onDragCancel = { held = false; scope.launch { y.animateTo(0f, back) } },
                        ) { ch, dy -> ch.consume(); if (!gone) scope.launch { y.snapTo((y.value + dy).coerceIn(-need * 1.6f, 0f)) } }
                    }
                    // A plain tap only shows what to do; TalkBack and switch access can answer with it.
                    .clickable(onClickLabel = "Answer", role = androidx.compose.ui.semantics.Role.Button) {
                        if (touchReader) answer() else if (!gone) scope.launch { y.animateTo(-need * 0.4f, tween(160)); y.animateTo(0f, back) }
                    },
                Alignment.Center,
            ) { Icon(if (video) Icons.Filled.Videocam else Icons.Filled.Call, "Answer", Modifier.size(36.dp), tint = Color.White) }
            Box(Modifier.graphicsLayer { alpha = 1f - part() }.size(62.dp).xcPress(onMessage).clip(CircleShape).background(Color(0x2EFFFFFF)), Alignment.Center) {
                Icon(Icons.Filled.Message, "Decline with a message", Modifier.size(26.dp), tint = Color.White)
            }
        }
        Text("Swipe up to answer", Modifier.padding(top = 16.dp, bottom = 6.dp).graphicsLayer { alpha = 1f - part() }, fontSize = 15.sp, color = Color(0xD9FFFFFF))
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
private fun Picture(track: VideoTrack, mirror: Boolean, big: Boolean, tiny: Boolean, W: androidx.compose.ui.unit.Dp, H: androidx.compose.ui.unit.Dp, whole: Boolean = false, onAway: () -> Unit = {}, onBig: () -> Unit, onSmall: () -> Unit) {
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
    val away by androidx.compose.runtime.rememberUpdatedState(onAway)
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
                    onDragEnd = { if (!isBig) scope.launch { val p = pos.value
                        // Pulled a third of the way off the side: put away.
                        if (p.x < -sw / 3f || p.x > w - sw * 2f / 3f) { pos.animateTo(Offset(if (p.x < 0f) -sw * 1.2f else w + sw * 0.2f, p.y), androidx.compose.animation.core.tween(160)); away(); return@launch }
                        pos.animateTo(Offset(if (p.x + sw / 2f < w / 2f) edge else w - sw - edge, p.y.coerceIn(topMin, bottomMax)), androidx.compose.animation.core.spring(dampingRatio = 0.7f, stiffness = 380f)) } },
                ) { ch, dd -> if (!isBig) { ch.consume(); scope.launch { pos.snapTo(pos.value + dd * scale) } } }
            }
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClickLabel = if (big) "Show or hide the buttons" else "Swap the two pictures") { if (isBig) tapBig() else tapSmall() }
            .background(Color.Black),
    ) { CallVideo(track, mirror = mirror, whole = whole) }
}

@Composable
internal fun CallVideo(track: VideoTrack, mirror: Boolean, whole: Boolean, onShape: (Float) -> Unit = {}) {
    // 0.9.53: a shared screen is shown whole (its own shape), a camera fills the view.
    var shape by remember { mutableStateOf(0f) }
    Box(Modifier.fillMaxSize(), Alignment.Center) { AndroidView(
        factory = { CallVideoView(it).also { v -> v.onShape = { r -> shape = r; onShape(r) } } },
        modifier = if (whole && shape > 0f) Modifier.aspectRatio(shape) else Modifier.fillMaxSize(),
        update = { v -> v.bind(track); v.setMirror(mirror) },
        onRelease = { it.release() },
    ) }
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

    /** Width / height of the pictures that arrive, told on the screen's thread when it changes. */
    var onShape: ((Float) -> Unit)? = null
    private var lastShape = 0f
    override fun onFrame(f: VideoFrame) {
        if (!ready) return
        val r = f.rotatedWidth.toFloat() / f.rotatedHeight.coerceAtLeast(1)
        if (kotlin.math.abs(r - lastShape) > 0.01f) { lastShape = r; post { onShape?.invoke(r) } }
        renderer.onFrame(f)
    }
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
    private const val RING = "xc_ring_lock"   // 0.9.86: new id, so the call shows on the lock screen (a channel keeps its first settings)
    private const val RING_OLD = "xc_ring"; private const val ONGOING = "xc_ongoing"; private const val MISSED = "xc_missed"
    /** 0.9.81: the call screen is already open (inside Xconnect): its notification makes no banner over it. */
    private const val RING_QUIET = "xc_ring_quiet"
    @Volatile var quiet = false
    const val ID_RING = 7101; const val ID_ONGOING = 7102

    private fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(RING) == null) { nm.createNotificationChannel(NotificationChannel(RING, "Xconnect calls", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); enableVibration(false); lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC; setBypassDnd(false)
            description = "Incoming Xconnect calls (the ringtone and vibration are played by the app)"
        }); runCatching { nm.deleteNotificationChannel(RING_OLD) } }
        if (nm.getNotificationChannel(RING_QUIET) == null) nm.createNotificationChannel(NotificationChannel(RING_QUIET, "Xconnect calls while Xconnect is open", NotificationManager.IMPORTANCE_LOW).apply {
            setSound(null, null); enableVibration(false); description = "The call screen is already open, so no banner"
        })
        if (nm.getNotificationChannel(ONGOING) == null) nm.createNotificationChannel(NotificationChannel(ONGOING, "Xconnect call in progress", NotificationManager.IMPORTANCE_LOW))
        if (nm.getNotificationChannel(MISSED) == null) nm.createNotificationChannel(NotificationChannel(MISSED, "Xconnect missed calls", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun screen(ctx: Context, accept: Boolean = false, req: Int) = PendingIntent.getActivity(ctx, req,
        Intent(ctx, XcCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(XcCallActivity.ACCEPT, accept),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun action(ctx: Context, what: String, req: Int) = PendingIntent.getBroadcast(ctx, req,
        Intent(ctx, XcCallReceiver::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** 0.9.86: the calls channel, made if missing (the permission page opens its Android page). */
    fun ringChannel(ctx: Context): String { channels(ctx); return RING }

    fun incoming(ctx: Context, c: XcCallInfo) = runCatching { NotificationManagerCompat.from(ctx).notify(ID_RING, incomingNote(ctx, c)) }
    fun incomingNote(ctx: Context, c: XcCallInfo): android.app.Notification {
        channels(ctx)
        val face = XcChatNotes.face(ctx, c.peer, c.peerName)
        val q = quiet
        fun base() = NotificationCompat.Builder(ctx, if (q) RING_QUIET else RING).setSmallIcon(R.drawable.ic_stat_signal).setColor(0xFFE8323F.toInt()).setLargeIcon(face)
            .setContentTitle(c.peerName).setContentText(if (c.video) "Incoming Xconnect video call" else "Incoming Xconnect voice call")
            .setCategory(NotificationCompat.CATEGORY_CALL).setPriority(if (q) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_MAX).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true).setAutoCancel(false).setTimeoutAfter(com.example.streamnest.xconnect.XcCallMachine.RING_MS + 5_000)
            .setContentIntent(screen(ctx, req = 1)).apply { if (!q) setFullScreenIntent(screen(ctx, req = 2), true) }
        val no = action(ctx, XcCallReceiver.DECLINE, 3); val yes = screen(ctx, accept = true, req = 4)
        // 0.9.43: Android's own call notification with the friend's picture; a plain one if this phone refuses it.
        val person = androidx.core.app.Person.Builder().setName(c.peerName).setIcon(androidx.core.graphics.drawable.IconCompat.createWithBitmap(face)).setImportant(true).build()
        return runCatching { base().setStyle(NotificationCompat.CallStyle.forIncomingCall(person, no, yes).setIsVideo(c.video)).build() }.getOrElse { base().addAction(0, "Decline", no).addAction(0, "Accept", yes).build() }
    }

    fun cancelIncoming(ctx: Context) { runCatching { NotificationManagerCompat.from(ctx).cancel(ID_RING) } }

    fun ongoing(ctx: Context, c: XcCallInfo?): android.app.Notification {
        channels(ctx)
        val b = NotificationCompat.Builder(ctx, ONGOING).setSmallIcon(R.drawable.ic_stat_signal)
            .setLargeIcon(c?.let { XcChatNotes.face(ctx, it.peer, it.peerName) }).setContentTitle(c?.peerName ?: "Xconnect call")
            .setContentText(when (c?.phase) { XcCallPhase.Connected -> "Encrypted call · tap to return"; XcCallPhase.Calling -> "Calling…"; else -> "Connecting…" })
            .setCategory(NotificationCompat.CATEGORY_CALL).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(screen(ctx, req = 5))
            .addAction(0, "Hang up", action(ctx, XcCallReceiver.HANGUP, 6))
        if (c?.phase == XcCallPhase.Connected && c.connectedAt > 0) b.setUsesChronometer(true).setWhen(c.connectedAt).setShowWhen(true)
        return b.build()
    }

    fun missed(ctx: Context, r: XcCallRecord) = runCatching {
        channels(ctx)
        val nid = ("missed" + r.id).hashCode(); val fl = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(ctx, 8, Intent(ctx, XconnectActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), fl)
        val again = PendingIntent.getActivity(ctx, nid, Intent(ctx, XcCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(XcCallActivity.CLEAR, nid)
            .putExtra(XcCallActivity.DIAL_PEER, r.peer).putExtra(XcCallActivity.DIAL_NAME, r.name).putExtra(XcCallActivity.DIAL_VIDEO, r.video), fl)
        val write = PendingIntent.getActivity(ctx, nid + 1, Intent(ctx, XconnectActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("chatId", XcFaces.dmOf(r.peer)).putExtra("clear", nid), fl)
        val n = NotificationCompat.Builder(ctx, MISSED).setSmallIcon(R.drawable.ic_stat_signal)
            .setContentTitle("Missed call from ${r.name}").setContentText(if (r.video) "Xconnect video call" else "Xconnect voice call")
            .setLargeIcon(XcChatNotes.face(ctx, r.peer, r.name)).setColor(0xFFE8323F.toInt())
            .addAction(0, "Call back", again).addAction(0, "Message", write)
            .setAutoCancel(true).setWhen(r.at).setShowWhen(true).setContentIntent(open).build()
        NotificationManagerCompat.from(ctx).notify(nid, n)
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
        fun start(ctx: Context, camera: Boolean, screen: Boolean = false) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, XcCallService::class.java).putExtra("camera", camera).putExtra("screen", screen)) }
                .onFailure { ActLog.add("XCALL", "background service couldn't start: ${it.javaClass.simpleName}") }
        }
        fun stop(ctx: Context) { runCatching { ctx.stopService(Intent(ctx, XcCallService::class.java)) } }
    }
    private var scope: CoroutineScope? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val cam = intent?.getBooleanExtra("camera", false) == true && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val screen = intent?.getBooleanExtra("screen", false) == true
        val types = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or (if (cam) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0) or (if (screen) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0) else 0
        val ok = runCatching { ServiceCompat.startForeground(this, XcCallNotify.ID_ONGOING, XcCallNotify.ongoing(this, XcCalls.state.value), types) }
            .onFailure { ActLog.add("XCALL", "background service refused: ${it.javaClass.simpleName}") }.isSuccess
        if (!ok) { if (!screen) stopSelf() else XcToast.show("Android didn't allow sharing the screen"); return START_NOT_STICKY }
        if (screen) XcCalls.shareEnd?.let { XcCalls.shareEnd = null; Call.startScreen(it) }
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
