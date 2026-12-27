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
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.filled.Headset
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        setContent { StreamNestTheme { XcCallScreen(asked, onClose = { finish() }) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        asked.value = intent
    }
}

private fun has(ctx: Context, p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

@Composable
private fun XcCallScreen(asked: MutableStateFlow<Intent?>, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val call by XcCalls.state.collectAsState()
    val ask by asked.collectAsState()
    var waiting by remember { mutableStateOf(false) }   // the permission question is up
    var camNote by remember { mutableStateOf<String?>(null) }
    var pendingDial by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }

    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        waiting = false
        val mic = res[Manifest.permission.RECORD_AUDIO] ?: has(ctx, Manifest.permission.RECORD_AUDIO)
        val dial = pendingDial; pendingDial = null
        val video = dial?.third ?: call?.video ?: false
        if (video && !(res[Manifest.permission.CAMERA] ?: has(ctx, Manifest.permission.CAMERA))) camNote = "Camera permission is off, so your camera stays off"
        if (dial != null) {
            if (mic) XcCalls.dial(dial.first, dial.second, dial.third)
            else { XcToast.show("Allow the microphone to make calls"); onClose() }
        } else {
            if (mic) XcCalls.accept() else XcCalls.refused("Microphone permission is off")
        }
    }
    fun need(video: Boolean): Array<String> = (listOf(Manifest.permission.RECORD_AUDIO) + if (video) listOf(Manifest.permission.CAMERA) else emptyList())
        .filter { !has(ctx, it) }.toTypedArray()
    fun acceptNow() {
        val c = XcCalls.state.value ?: return
        val p = need(c.video)
        if (p.isEmpty()) XcCalls.accept() else { waiting = true; perms.launch(p) }
    }

    // What this screen was opened for: dial a friend, or accept from the notification.
    LaunchedEffect(ask) {
        val i = ask ?: return@LaunchedEffect
        asked.value = null
        val peer = i.getStringExtra(XcCallActivity.DIAL_PEER)
        if (peer != null) {
            val name = i.getStringExtra(XcCallActivity.DIAL_NAME).orEmpty()
            val video = i.getBooleanExtra(XcCallActivity.DIAL_VIDEO, false)
            val p = need(video)
            if (p.isEmpty()) XcCalls.dial(peer, name, video) else { pendingDial = Triple(peer, name, video); waiting = true; perms.launch(p) }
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
        if (c != null) CallBody(c, camNote, onAccept = { acceptNow() }, onCamOn = {
            if (has(ctx, Manifest.permission.CAMERA)) Call.setCam(true) else { waiting = true; perms.launch(arrayOf(Manifest.permission.CAMERA)) }
        })
        XcToastHost(Modifier.align(Alignment.BottomCenter).padding(bottom = 140.dp))
    }
}

@Composable
private fun CallBody(c: XcCallInfo, camNote: String?, onAccept: () -> Unit, onCamOn: () -> Unit) {
    val ctx = LocalContext.current
    val videos by Call.videos.collectAsState()
    val mine by Call.localVideo.collectAsState()
    val mic by Call.micOn.collectAsState()
    val cam by Call.camOn.collectAsState()
    val front by Call.frontCam.collectAsState()
    val route by XcAudio.route.collectAsState()
    val remote = videos[c.peer]
    val showRemote = c.video && remote != null && (c.phase == XcCallPhase.Connected || c.phase == XcCallPhase.Reconnecting)
    val self = mine.takeIf { c.video && cam && !c.phase.over }
    // 0.9.40: tap the small window: you and your friend change places. Tap the big picture: the buttons hide.
    var selfBig by remember(c.id) { mutableStateOf(false) }
    var controls by remember(c.id) { mutableStateOf(true) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val selfAlone = !showRemote && self != null   // while it rings: your own camera fills the screen
    val videoOn = showRemote || selfAlone
    LaunchedEffect(showRemote) { if (!showRemote) controls = true }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(c.phase) { while (true) { nowMs = System.currentTimeMillis(); delay(500) } }

    Box(Modifier.fillMaxSize()) {
        val swapped = selfBig && self != null
        val big = if (showRemote) (if (swapped) self else remote) else self
        if (big != null) CallVideo(big, mirror = big === self && front, Modifier.fillMaxSize()
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, enabled = showRemote) { controls = !controls })
        // A big picture of the friend when there's no video (and while it rings).
        if (controls) Column(Modifier.fillMaxWidth().statusBarsPadding().padding(top = if (videoOn) 18.dp else 70.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.clip(CircleShape).background(Color(0x33000000)).border(1.dp, Color(0x22FFFFFF), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Lock, null, Modifier.size(12.dp), tint = XcColors.Seen)
                Spacer(Modifier.width(5.dp))
                Text("Encrypted", fontSize = 12.sp, color = Color(0xD9FFFFFF))
            }
            if (!videoOn) {
                Spacer(Modifier.height(34.dp))
                val ringing = c.phase == XcCallPhase.Ringing || c.phase == XcCallPhase.Calling
                val pulse = rememberInfiniteTransition(label = "ring").animateFloat(1f, 1.12f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "p")
                Box(Modifier.size(150.dp).scale(if (ringing) pulse.value else 1f), Alignment.Center) {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0x22E8323F)))
                    XcAvatar(c.peerName, Color(connectColor(c.peer)), false, 120.dp)
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(c.peerName, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(6.dp))
            Text(statusLine(c, nowMs), fontSize = 15.sp, color = if (c.phase.over) XcColors.Seen else Color(0xC8FFFFFF), textAlign = TextAlign.Center)
            camNote?.takeIf { c.video }?.let { Text(it, Modifier.padding(top = 6.dp, start = 30.dp, end = 30.dp), fontSize = 12.sp, color = XcColors.Sub, textAlign = TextAlign.Center) }
        }
        // Your own camera: a small window you can drag anywhere.
        if (showRemote && remote != null && self != null) (if (swapped) remote else self).let { small ->
            SelfView(small, small === self && front) { selfBig = !selfBig; haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
        }
        // Buttons
        if (controls) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when {
                c.phase == XcCallPhase.Ringing -> Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    BigButton(Icons.Filled.CallEnd, "Decline", Color(0x33FFFFFF), XcColors.Red) { XcCalls.decline() }
                    BigButton(if (c.video) Icons.Filled.Videocam else Icons.Filled.Call, "Accept", XcColors.Accent, Color.White, onClick = onAccept)
                }
                c.phase.over -> {}
                else -> Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    if (c.video) {
                        SmallButton(Icons.Filled.Cameraswitch, "Flip", false) { Call.flip() }
                        SmallButton(if (cam) Icons.Filled.Videocam else Icons.Filled.VideocamOff, if (cam) "Camera" else "Camera off", !cam) { if (cam) Call.setCam(false) else onCamOn() }
                    }
                    SmallButton(if (mic) Icons.Filled.Mic else Icons.Filled.MicOff, if (mic) "Mute" else "Muted", !mic) { Call.setMic(!mic) }
                    SmallButton(routeIcon(route), route.label, route != XcAudio.Route.Earpiece) { XcAudio.next(ctx) }
                    BigButton(Icons.Filled.CallEnd, "", XcColors.Red, Color.White, size = 64) { XcCalls.hangup() }
                }
            }
        }
    }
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
private fun SmallButton(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(54.dp).clip(CircleShape).background(if (on) Color.White else Color(0x2EFFFFFF)).clickable(onClick = onClick), Alignment.Center) {
            Icon(icon, label, Modifier.size(24.dp), tint = if (on) Color(0xFF14060A) else Color.White)
        }
        Text(label, Modifier.padding(top = 6.dp), fontSize = 11.sp, color = Color(0xB3FFFFFF), maxLines = 1)
    }
}

@Composable
private fun SelfView(track: VideoTrack, mirror: Boolean, onTap: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val d = LocalDensity.current
        val w = 108.dp; val h = 160.dp
        val maxX = with(d) { (maxWidth - w - 16.dp).toPx() }
        val maxY = with(d) { (maxHeight - h - 200.dp).toPx() }
        var pos by remember { mutableStateOf(Offset(maxX, with(d) { 90.dp.toPx() })) }
        Box(
            Modifier.offset { IntOffset(pos.x.toInt(), pos.y.toInt()) }.size(w, h).clip(RoundedCornerShape(18.dp))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(18.dp)).background(Color.Black)
                .pointerInput(Unit) { detectDragGestures { ch, dd -> ch.consume(); pos = Offset((pos.x + dd.x).coerceIn(0f, maxX), (pos.y + dd.y).coerceIn(0f, maxY.coerceAtLeast(0f))) } }
                .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClickLabel = "Swap the two pictures", onClick = onTap)
        ) { CallVideo(track, mirror = mirror, Modifier.fillMaxSize()) }
    }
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
            .setContentText(when (c?.phase) { XcCallPhase.Connected -> "Encrypted ${if (c.video) "video" else "voice"} call · tap to return"; XcCallPhase.Calling -> "Calling…"; else -> "Connecting…" })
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
