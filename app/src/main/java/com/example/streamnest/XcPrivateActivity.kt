package com.example.streamnest

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.MediaStore
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.example.streamnest.xconnect.XcCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The private space's own screen (0.9.45): the code, the list, its settings and the chats. Not in recent apps, no screenshots, and it
 * closes itself when you leave it or lay the phone face down. The page of a chat with a guest is the server's web chat.
 */
class XcPrivateActivity : FragmentActivity(), SensorEventListener {
    private enum class At { Code, Real, Empty }
    private var at by mutableStateOf(At.Code)
    private var chat by mutableStateOf<String?>(null)          // a guest's chat (web)
    private var friend by mutableStateOf<String?>(null)        // a hidden friend's chat
    private var wanted: String? = null
    private var web: WebView? = null
    /** Another app is open for us (file picker, camera): coming back within 3 minutes finds the space still open. */
    private var away = 0L
    @Volatile internal var calling = false
    private var files: ValueCallback<Array<Uri>>? = null
    private var shot: Uri? = null

    private val pick = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val cb = files; files = null; val s = shot; shot = null
        val d = r.data; val l = if (r.resultCode != RESULT_OK) null else d?.clipData?.let { c -> (0 until c.itemCount).map { c.getItemAt(it).uri } } ?: d?.data?.let { listOf(it) } ?: s?.let { listOf(it) }
        // Only what another app hands over (content:), never a path of this app.
        cb?.onReceiveValue(l?.filter { it.scheme == "content" }?.toTypedArray()?.takeIf { it.isNotEmpty() })
    }
    private var asked: Pair<PermissionRequest, Array<String>>? = null
    private val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grant() }
    private fun has(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
    private fun grant() {
        val (q, _) = asked ?: return; asked = null
        val ok = q.resources.filter { (it == PermissionRequest.RESOURCE_AUDIO_CAPTURE && has(Manifest.permission.RECORD_AUDIO)) || (it == PermissionRequest.RESOURCE_VIDEO_CAPTURE && has(Manifest.permission.CAMERA)) }
        if (ok.isEmpty()) q.deny() else { q.grant(ok.toTypedArray()); if (calling) XcPrivCallService.start(this) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(null)   // never restored into an unlocked state
        if (!Feature.xconnect) { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(0), androidx.activity.SystemBarStyle.dark(0))   // always dark here: light clock and battery
        XcImages.init(this)
        Cloud.init(applicationContext); SocialXcStore.init(applicationContext); XcPriv.start(applicationContext)
        if (Feature.xcCalls) XcCalls.init(applicationContext)
        wanted = intent.getStringExtra("open"); intent.removeExtra("open")
        setContent { StreamNestTheme { AccessLocked { Body() } } }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); wanted = i.getStringExtra("open") ?: wanted; if (at == At.Real) openWanted() }

    private fun openWanted() {
        val id = wanted ?: return; wanted = null
        if (XcPriv.chats.value.any { it.id == id && it.state == "ok" }) { friend = null; chat = id } else if (XcPriv.hidden(id)) { chat = null; friend = id }
    }
    private fun unlock() { XcPriv.good(this); at = At.Real; XcPriv.open = true; XcPrivNotes.clear(this); openWanted(); if (at_.isEmpty() && XcPriv.token(this) != null) warm(); lifecycleScope.launch { XcPriv.refresh(applicationContext) } }
    private fun lock() { XcPriv.open = false; if (!isFinishing) finishAndRemoveTask() }

    override fun onStart() {
        super.onStart()
        if (XcPriv.flip(this)) (getSystemService(Context.SENSOR_SERVICE) as SensorManager).let { sm -> sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) } }
        if (at == At.Real) { if (away != 0L && System.currentTimeMillis() - away > 180_000) lock() else XcPriv.open = true }
        away = 0L
    }
    override fun onStop() {
        super.onStop()
        (getSystemService(Context.SENSOR_SERVICE) as SensorManager).unregisterListener(this)
        XcPriv.open = calling
        if (calling || isChangingConfigurations) return
        if (files != null) { away = System.currentTimeMillis(); return }
        lock()
    }
    override fun onDestroy() { XcPriv.open = false; XcPrivCallService.stop(this); web?.destroy(); web = null; super.onDestroy() }
    private var downSince = 0L
    override fun onSensorChanged(e: SensorEvent) {
        if (e.values[2] < -8.5f && kotlin.math.abs(e.values[0]) < 3f && kotlin.math.abs(e.values[1]) < 3f) { if (downSince == 0L) downSince = System.currentTimeMillis() else if (System.currentTimeMillis() - downSince > 350 && !calling && at != At.Code) lock() } else downSince = 0L
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    // ───────────────────────────── Screens ─────────────────────────────

    @Composable
    private fun Body() {
        remember { XcSurf.init(this) }
        val panels = remember { SurfPanels() }
        CompositionLocalProvider(LocalSurfPanels provides if (XcSurf.look) panels else null) { XcType { Box(Modifier.fillMaxSize().background(XcColors.Bg)) {
            if (at == At.Code) Code() else {
                val here = chat?.let { "w$it" } ?: friend?.let { "f$it" }
                if (at == At.Real && friend != null) LaunchedEffect(Unit) { SocialXcStore.live() }
                XcPages(here, { chat = null; friend = null }, Modifier.fillMaxSize(), base = { Space() }) { h ->
                    if (h[0] == 'w') Web(h.drop(1)) else XcChatScreen(PrivFriends, h.drop(1)) { friend = null }
                }
            }
            XcToastHost()
            SurfPanelHost(panels)
        } } }
    }

    @Composable
    private fun Code() {
        val ctx = this
        var first by remember { mutableStateOf<String?>(null) }      // choosing a new code: the first entry
        val fresh = remember { !XcPriv.hasCode(ctx) }
        var typed by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        var wait by remember { mutableLongStateOf(XcPriv.waitMs(ctx)) }
        val shake = remember { Animatable(0f) }
        val haptic = LocalHapticFeedback.current
        val scope = rememberCoroutineScope()
        LaunchedEffect(wait > 0) { while (wait > 0) { delay(500); wait = XcPriv.waitMs(ctx) } }
        val finger = !fresh && XcPriv.finger(ctx) && ProfileLock.biometricReady(ctx)
        fun touch() = ProfileLock.askBiometric(ctx, "Xconnect", "Use the code") { if (XcPriv.waitMs(ctx) == 0L) unlock() }
        LaunchedEffect(Unit) { if (finger && wait == 0L) { delay(250); touch() } }
        fun bad(t: String) { note = t; haptic.performHapticFeedback(HapticFeedbackType.LongPress); scope.launch { for (x in listOf(-14f, 14f, -9f, 9f, 0f)) shake.animateTo(x, tween(55)); typed = "" } }
        LaunchedEffect(typed) {
            if (typed.length < XcCode.LENGTH) return@LaunchedEffect
            delay(170); val t = typed
            if (fresh) { when { first == null -> { first = t; typed = ""; note = "" }; first == t -> { XcPriv.setCode(ctx, t); unlock() }; else -> { first = null; bad("They didn't match. Choose again") } }; return@LaunchedEffect }
            when (withContext(Dispatchers.IO) { XcPriv.enter(ctx, t) }) {
                XcCode.Result.Real -> unlock()
                XcCode.Result.Empty -> { wait = XcPriv.waitMs(ctx); if (wait > 0) bad("") else at = At.Empty }
                XcCode.Result.Wrong -> { wait = XcPriv.waitMs(ctx); bad("Wrong passcode. Enter it again") }
            }
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(bottom = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Text(if (fresh) (if (first == null) "Choose a 6-digit code" else "Enter it once more") else "Enter code", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(if (wait > 0) "Too many tries. Wait ${XcCalls.duration(wait + 999)}" else if (fresh && note.isEmpty()) "It opens your private space. There is no way to get it back if you forget it." else note, Modifier.padding(horizontal = 40.dp, vertical = 8.dp).heightIn(min = 44.dp),
                fontSize = 15.sp, color = if (fresh && note.isEmpty()) XcColors.Sub else Color(0xFFFF8A93), textAlign = TextAlign.Center)
            Row(Modifier.padding(top = 8.dp, bottom = 34.dp).graphicsLayer { translationX = shake.value.dp.toPx() }, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(XcCode.LENGTH) { i -> val on = animateFloatAsState(if (i < typed.length) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 700f), label = "dot")
                    Box(Modifier.size(16.dp).graphicsLayer { val z = 1f + 0.18f * on.value; scaleX = z; scaleY = z }.clip(CircleShape).background(Color.White.copy(alpha = on.value.coerceIn(0f, 1f))).border(2.dp, Color(0x73FFFFFF), CircleShape)) }
            }
            listOf("123", "456", "789", "f0d").forEach { r ->
                Row(Modifier.padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    r.forEach { k ->
                        if (k == 'f' && !finger) Spacer(Modifier.size(76.dp)) else Box(
                            Modifier.size(76.dp).xcPress { if (wait > 0) return@xcPress; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); when (k) { 'f' -> touch(); 'd' -> typed = typed.dropLast(1); else -> if (typed.length < XcCode.LENGTH) { typed += k; note = "" } } }
                                .clip(CircleShape).background(if (k.isDigit()) Color(0x17FFFFFF) else Color.Transparent), Alignment.Center) {
                            when (k) { 'f' -> Icon(Icons.Outlined.Fingerprint, "Use fingerprint", Modifier.size(34.dp), tint = Color.White); 'd' -> Icon(Icons.AutoMirrored.Outlined.Backspace, "Delete", Modifier.size(27.dp), tint = Color.White); else -> Text("$k", fontSize = 29.sp, fontWeight = FontWeight.Medium, color = Color.White) }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Space() {
        val real = at == At.Real
        val scope = rememberCoroutineScope()
        val guests by XcPriv.chats.collectAsState()
        val friends by SocialXcStore.hiddenChats.collectAsState()
        val ch by XcPriv.changed.collectAsState()
        var settings by remember { mutableStateOf(false) }
        var accept by remember { mutableStateOf<PrivChat?>(null) }
        var opts by remember { mutableStateOf<String?>(null) }
        // 0.9.84 (C): choose several, as in the main list: "g:<id>" is a chat through your private username, "f:<id>" a friend's.
        var chosen by remember { mutableStateOf<List<String>>(emptyList()) }
        var askDel by remember { mutableStateOf(false) }
        fun flip(k: String) { chosen = if (k in chosen) chosen - k else chosen + k }
        if (real) LaunchedEffect(Unit) { launch { SocialXcStore.live() }; while (true) { XcPriv.refresh(applicationContext); delay(20_000) } }
        BackHandler { if (chosen.isNotEmpty()) chosen = emptyList() else lock() }
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xFF321425), 0.4f to Color.Transparent)).statusBarsPadding()) {
            if (chosen.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                val fr = chosen.filter { it.startsWith("f:") }.map { it.drop(2) }; val gs = chosen.filter { it.startsWith("g:") }.map { it.drop(2) }
                RoundIcon(Icons.Filled.Close, "Stop choosing") { chosen = emptyList() }
                Text("${chosen.size}", Modifier.weight(1f).padding(start = 12.dp), fontSize = 22.sp, fontWeight = FontWeight.Black, color = Color.White)
                if (fr.isNotEmpty() && gs.isEmpty()) { val allMuted = friends.filter { it.id in fr }.all { it.muted }
                    RoundIcon(Icons.AutoMirrored.Outlined.VolumeOff, if (allMuted) "Unmute" else "Mute") { friends.filter { it.id in fr && it.muted == allMuted }.forEach { SocialXcStore.toggleMute(it.id) }; XcToast.show(if (allMuted) "Notifications on" else "Muted"); chosen = emptyList() }; Spacer(Modifier.width(8.dp)) }
                RoundIcon(Icons.Outlined.DoneAll, "Mark as read") { fr.forEach { SocialXcStore.markRead(it) }; val l = gs; scope.launch { l.forEach { XcPriv.act(applicationContext, it, "read") } }; XcToast.show("Marked as read"); chosen = emptyList() }
                Spacer(Modifier.width(8.dp))
                RoundIcon(Icons.Outlined.Delete, "Delete") { askDel = true }
            } else
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Lock and leave") { lock() }
                Text("Private", Modifier.weight(1f).padding(start = 12.dp), fontSize = 24.sp, fontWeight = FontWeight.Black, color = Color.White)
                RoundIcon(Icons.Outlined.Tune, "Private settings") { settings = true }
            }
            val reached by XcPriv.reached.collectAsState()
            if (real && !reached && remember(ch) { XcPriv.name(this@XcPrivateActivity) }.isNotBlank()) Text("Can't reach the server on this internet. New messages may be missing. Trying again…",
                Modifier.padding(horizontal = 14.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0x33E8323F)).padding(13.dp), fontSize = 14.sp, color = Color.White)
            val none = !real || (guests.isEmpty() && friends.isEmpty())
            if (none) Column(Modifier.fillMaxSize().padding(bottom = 110.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.Lock, null, Modifier.size(50.dp), tint = Color(0x99FFFFFF))
                Text("Nothing here yet", Modifier.padding(top = 12.dp), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(if (real && remember(ch) { XcPriv.name(this@XcPrivateActivity) }.isBlank()) "Set a private username so people can reach you, or hold a chat in Xconnect and drop it on the title." else "Private chats show up here.", Modifier.padding(horizontal = 44.dp, vertical = 6.dp), fontSize = 15.sp, color = XcColors.Sub, textAlign = TextAlign.Center)
                if (real) Box(Modifier.padding(top = 10.dp).clip(CircleShape).background(XcColors.Accent).clickable { settings = true }.padding(horizontal = 24.dp, vertical = 13.dp)) { Text("Set it up", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White) }
            } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
                items(guests.filter { it.state == "new" }, key = { it.id }) { c ->
                    Column(Modifier.animateItem().padding(horizontal = 12.dp, vertical = 5.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0x14FFFFFF)).padding(15.dp)) {
                        Line(c.guest, c.id, c.last, c.at, 0, false)
                        Text("New here, came through your private username", Modifier.padding(top = 8.dp), fontSize = 14.sp, color = XcColors.Sub)
                        Row(Modifier.padding(top = 11.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) { Pill("Accept", true, Modifier.weight(1f)) { accept = c }; Pill("Refuse", false, Modifier.weight(1f)) { scope.launch { if (!XcPriv.act(applicationContext, c.id, "refuse")) XcToast.show("No internet. Try again") } } }
                    }
                }
                items(guests.filter { it.state == "ok" }, key = { it.id }) { c -> Box(Modifier.animateItem().background(if ("g:${c.id}" in chosen) Color(0x24E8323F) else Color.Transparent).combined({ if (chosen.isNotEmpty()) flip("g:${c.id}") else chat = c.id }) { if (chosen.isNotEmpty()) flip("g:${c.id}") else chosen = listOf("g:${c.id}") }.padding(horizontal = 16.dp, vertical = 10.dp)) { Line(c.peer, c.id, c.last.ifBlank { "Say hello" }, c.at, c.unread, c.online) } }
                items(friends, key = { it.id }) { c -> Box(Modifier.animateItem().background(if ("f:${c.id}" in chosen) Color(0x24E8323F) else Color.Transparent).combined({ if (chosen.isNotEmpty()) flip("f:${c.id}") else friend = c.id }) { if (chosen.isNotEmpty()) flip("f:${c.id}") else opts = c.id }.padding(horizontal = 16.dp, vertical = 10.dp)) { Line(c.name, if (c.group) c.id else c.peer, c.last?.summary()?.replace('\n', ' ') ?: "Say hello", c.last?.at ?: 0L, c.unread, false, if (c.group) "" else c.peer) } }
            }
        }
        accept?.let { c -> Names(c) { accept = null } }
        XcSheet(opts != null, { opts = null }) {
            val id = xcLast(opts)
            Text("Move back to Xconnect?", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("This chat shows in your main list again.", Modifier.padding(top = 2.dp, bottom = 14.dp), fontSize = 14.sp, color = XcColors.Sub)
            Pill("Move it back", true, Modifier.fillMaxWidth()) { if (id != null) XcPriv.hide(applicationContext, id, false); opts = null }
            Spacer(Modifier.height(10.dp))
            Pill("Select", false, Modifier.fillMaxWidth()) { if (id != null) chosen = listOf("f:$id"); opts = null }
        }
        if (askDel) {
            val fr = chosen.filter { it.startsWith("f:") }.map { it.drop(2) }; val gs = chosen.filter { it.startsWith("g:") }.map { it.drop(2) }; val n = chosen.size
            androidx.compose.material3.AlertDialog(onDismissRequest = { askDel = false }, containerColor = XcColors.Card,
                title = { Text(if (n == 1) "Delete this chat?" else "Delete $n chats?", color = Color.White) },
                text = { Text(listOfNotNull(
                    if (gs.isNotEmpty()) "${if (gs.size == 1) "The chat" else "${gs.size} chats"} through your private username ${if (gs.size == 1) "goes" else "go"} for both of you." else null,
                    if (fr.isNotEmpty()) "${if (fr.size == 1) "Your friend's chat goes" else "${fr.size} friends' chats go"} from this phone only; a new message brings ${if (fr.size == 1) "it" else "one"} back." else null).joinToString(" "), color = XcColors.Sub) },
                confirmButton = { androidx.compose.material3.TextButton({ SocialXcStore.deleteChats(fr); val l = gs; scope.launch { var bad = 0; l.forEach { if (!XcPriv.act(applicationContext, it, "delete")) bad++ }; if (bad > 0) XcToast.show("$bad couldn't be deleted. No internet?") }; XcToast.show(if (n == 1) "Chat deleted" else "$n chats deleted"); askDel = false; chosen = emptyList() }) { Text("Delete", color = XcColors.Red) } },
                dismissButton = { androidx.compose.material3.TextButton({ askDel = false }) { Text("Cancel", color = Color.White) } })
        }
        XcSheet(settings, { settings = false }) { Settings(real) { settings = false } }
    }

    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    private fun Modifier.combined(tap: () -> Unit, hold: () -> Unit) = this.then(Modifier.combinedClickable(onClick = tap, onLongClick = hold))

    @Composable
    private fun Line(name: String, key: String, text: String, at: Long, unread: Int, online: Boolean, uid: String = "") = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        XcAvatar(name.ifBlank { "?" }, Color(connectColor(key)), online, uid = uid)
        Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
            Text(name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(text, fontSize = 14.sp, color = XcColors.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (unread > 0) Box(Modifier.defaultMinSize(22.dp, 22.dp).clip(CircleShape).background(XcColors.Accent).padding(horizontal = 6.dp), Alignment.Center) { Text("$unread", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Color.White) }
        else if (at > 0) Text(xcListTime(at), fontSize = 12.sp, color = XcColors.Sub)
    }
    @Composable
    private fun Pill(t: String, main: Boolean, m: Modifier, on: Boolean = true, act: () -> Unit) = Box(m.height(48.dp).clip(CircleShape).background(if (main) XcColors.Accent else Color(0x21FFFFFF)).clickable(enabled = on, onClick = act), Alignment.Center) { Text(t, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White) }
    @Composable
    private fun Field(label: String, v: String, max: Int = 20, set: (String) -> Unit) {
        Text(label, Modifier.padding(top = 12.dp, bottom = 5.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        BasicTextField(v, { set(it.take(max)) }, Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0x40000000)).border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(16.dp)).padding(horizontal = 15.dp, vertical = 14.dp), singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 17.sp), cursorBrush = SolidColor(XcColors.Accent))
    }

    @Composable
    private fun Names(c: PrivChat, done: () -> Unit) {
        var me by remember { mutableStateOf(c.me.takeIf { it != "Friend" }.orEmpty()) }; var her by remember { mutableStateOf(c.guest) }; var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        var out by remember { mutableStateOf(false) }
        XcSheet(!out, { out = true }, done) {
            Text("Names in this chat", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("Each chat can have different ones.", fontSize = 14.sp, color = XcColors.Sub)
            Field("${c.guest} sees you as", me) { me = it }; Field("You see them as", her) { her = it }
            Spacer(Modifier.height(16.dp).keyboardPad())
            Pill(if (busy) "One moment…" else "Accept chat", true, Modifier.fillMaxWidth(), !busy && me.isNotBlank()) { busy = true; scope.launch { val ok = XcPriv.act(applicationContext, c.id, "accept", me.trim(), her.trim()); busy = false; if (ok) { done(); chat = c.id } else XcToast.show("No internet. Try again") } }
        }
    }

    @Composable
    private fun Settings(real: Boolean, done: () -> Unit) {
        val ctx = this; val scope = rememberCoroutineScope()
        val ch by XcPriv.changed.collectAsState()
        var name by remember { mutableStateOf(if (real) XcPriv.name(ctx) else "") }
        var note by remember { mutableStateOf("") }
        var short by remember { mutableStateOf(if (real) XcPriv.shortcut(ctx).ifBlank { "Notes" } else "Notes") }
        var icon by remember { mutableIntStateOf(0) }
        var own by remember { mutableStateOf<Bitmap?>(null) }
        var sure by remember { mutableStateOf(false) }
        val pic = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> files = null; if (u != null) scope.launch { own = withContext(Dispatchers.IO) { runCatching { contentResolver.openInputStream(u)?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }) } }.getOrNull() }; if (own != null) icon = -1 } }
        Column(Modifier.verticalScroll(rememberScrollState()).keyboardPad()) {
            Text("Private settings", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("Only visible in here.", fontSize = 14.sp, color = XcColors.Sub)
            Field("Private username", name) { name = XcNames.clean(it); note = "" }
            Text(note.ifBlank { "Leads only here. People open xconnects.pages.dev and enter it." }, Modifier.padding(top = 5.dp), fontSize = 13.sp, color = if (note.isBlank()) XcColors.Sub else XcColors.Seen)
            // The empty space looks the same but changes nothing.
            if (name.isNotBlank() && name != XcPriv.name(ctx)) Pill("Save username", true, Modifier.fillMaxWidth().padding(top = 8.dp), XcNames.valid(name)) { note = "Saving…"; scope.launch { note = if (!real) { delay(900); "Couldn't save it. Try again" } else XcPriv.setName(applicationContext, name) ?: "Saved. People can reach you as @$name" } }
            if (real && remember(ch) { XcPriv.name(ctx) }.isNotBlank()) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${XcHub.INVITE}/${XcPriv.name(ctx)}"), "Share invite")) }.padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.Share, null, Modifier.size(23.dp), tint = XcColors.Accent); Text("Share invite link", Modifier.padding(start = 14.dp), fontSize = 16.sp, color = Color.White) }
            Toggle("Pause my username", "Nobody new can find you. Current chats go on", real && remember(ch) { XcPriv.paused(ctx) }) { v -> if (real) scope.launch { if (!XcPriv.setPaused(applicationContext, v)) XcToast.show("Couldn't change it. Try again") } }
            Text("Alerts from private chats", Modifier.padding(top = 12.dp, bottom = 6.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            val mode = remember(ch) { if (real) XcPriv.mode(ctx) else "hid" }
            Row(Modifier.fillMaxWidth().clip(CircleShape).background(Color(0x4D000000)).padding(4.dp)) { listOf("off" to "Off", "hid" to "Hidden", "full" to "Normal").forEach { (k, t) -> Box(Modifier.weight(1f).height(42.dp).clip(CircleShape).background(if (mode == k) Color.White else Color.Transparent).clickable { if (real) XcPriv.setMode(ctx, k) }, Alignment.Center) { Text(t, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (mode == k) Color(0xFF14060A) else Color.White) } } }
            Text(when (mode) { "off" -> "Nothing shows until you open this space."; "full" -> "The name and message show as usual."; else -> if (real && XcPriv.shortcut(ctx).isNotBlank()) "You have a shortcut, so alerts look normal and open here." else "Only \"Xconnect reminder\", with no name or message." }, Modifier.padding(top = 6.dp), fontSize = 13.sp, color = XcColors.Sub)
            Toggle("Open with fingerprint", "Any finger saved on this phone will work", real && remember(ch) { XcPriv.finger(ctx) }) { v -> if (real) { if (v && !ProfileLock.biometricReady(ctx)) XcToast.show("Add a fingerprint in your phone's settings first") else XcPriv.setFinger(ctx, v) } }
            Toggle("Lock when face down", "Lay the phone on its screen and this closes", real && remember(ch) { XcPriv.flip(ctx) }) { v -> if (real) XcPriv.setFlip(ctx, v) }
            Field("Shortcut on your home screen", short, 16) { short = it }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                icons.forEachIndexed { i, (e, c) -> Box(Modifier.size(54.dp).border(2.dp, if (icon == i) Color.White else Color.Transparent, RoundedCornerShape(18.dp)).padding(4.dp).clip(RoundedCornerShape(14.dp)).background(Color(c)).clickable { icon = i }, Alignment.Center) { Text(e, fontSize = 23.sp) } }
                Box(Modifier.size(54.dp).border(2.dp, if (icon == -1) Color.White else Color.Transparent, RoundedCornerShape(18.dp)).padding(4.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x21FFFFFF)).clickable { files = ValueCallback { }; pic.launch("image/*") }, Alignment.Center) {
                    own?.let { androidx.compose.foundation.Image(it.asImageBitmap(), "Your picture", Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) } ?: Icon(Icons.Outlined.PhotoLibrary, "Your own picture", tint = Color.White) }
            }
            Pill("Add shortcut", false, Modifier.fillMaxWidth().padding(top = 11.dp)) { if (real) { pin(short.trim().ifBlank { "Notes" }, icon, own); done() } else XcToast.show("Couldn't add it") }
            Text("Many phones put a small Xstream badge on it.", Modifier.padding(top = 6.dp), fontSize = 13.sp, color = XcColors.Sub)
            var again by remember { mutableStateOf("") }; var change by remember { mutableStateOf(false) }
            if (change) { Field("New 6-digit code", again, 6) { v -> again = v.filter { it.isDigit() } }; Pill("Save code", true, Modifier.fillMaxWidth().padding(top = 8.dp), again.length == 6) { if (real) XcPriv.setCode(ctx, again); again = ""; change = false; XcToast.show("Code changed") } }
            else Pill("Change my code", false, Modifier.fillMaxWidth().padding(top = 16.dp)) { change = true }
            Spacer(Modifier.height(14.dp))
        }
    }
    @Composable
    private fun Toggle(t: String, line: String, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(t, fontSize = 16.sp, color = Color.White); Text(line, fontSize = 13.sp, color = XcColors.Sub) }
        Switch(on, set, colors = SwitchDefaults.colors(checkedTrackColor = XcColors.Accent))
    }

    private val icons = listOf("📝" to 0xFFF2C94C, "🌙" to 0xFF5B57C9, "☁️" to 0xFF4AA3DF, "🎧" to 0xFFD9578A)
    private fun pin(name: String, icon: Int, own: Bitmap?) {
        // Adaptive: the launcher cuts its own shape, so the picture fills all of it.
        val n = 432; val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        if (icon < 0 && own != null) { val s = n.toFloat() / minOf(own.width, own.height); c.translate((n - own.width * s) / 2, (n - own.height * s) / 2); c.scale(s, s); c.drawBitmap(own, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG)) }
        else { val (e, col) = icons[icon.coerceAtLeast(0)]; c.drawColor(col.toInt()); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = n * 0.36f; textAlign = Paint.Align.CENTER }; c.drawText(e, n / 2f, n / 2f - (p.ascent() + p.descent()) / 2, p) }
        val info = ShortcutInfoCompat.Builder(this, "xcpriv-${System.currentTimeMillis()}").setShortLabel(name).setIcon(IconCompat.createWithAdaptiveBitmap(b)).setIntent(Intent(this, XcPrivateActivity::class.java).setAction(Intent.ACTION_VIEW).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).build()
        val ok = runCatching { ShortcutManagerCompat.isRequestPinShortcutSupported(this) && ShortcutManagerCompat.requestPinShortcut(this, info, null) }.getOrDefault(false)
        if (ok) XcPriv.setShortcut(this, name) else XcToast.show("Your home screen doesn't allow shortcuts from apps")
    }

    // ───────────────────────────── A guest's chat: the server's page ─────────────────────────────

    /** What the page may ask of the app. Only the Xconnect server's page is ever loaded in this view. */
    private inner class Bridge(private val key: String) {
        @JavascriptInterface fun token() = key
        @JavascriptInterface fun chat(): String { booted = at_; return booted }
        /** 0.9.49: the chat's messages are on the page. */
        @JavascriptInterface fun shown() = runOnUiThread { drawn = true }
        @JavascriptInterface fun deep(on: Boolean) = runOnUiThread { deep = on }
        @JavascriptInterface fun back() = runOnUiThread { chat = null }
        @JavascriptInterface fun calling(on: Boolean, video: Boolean) = runOnUiThread { calling = on; if (on) { window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); if (has(Manifest.permission.RECORD_AUDIO)) XcPrivCallService.start(this@XcPrivateActivity) } else { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); XcPrivCallService.stop(this@XcPrivateActivity); if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) lock() } }
        @JavascriptInterface fun save(name: String, type: String, b64: String) { lifecycleScope.launch(Dispatchers.IO) { val ok = runCatching { keep(name, type, android.util.Base64.decode(b64, android.util.Base64.DEFAULT)) }.isSuccess; withContext(Dispatchers.Main) { XcToast.show(if (ok) "Saved in Downloads" else "Couldn't save it") } } }
    }
    private fun keep(name: String, type: String, b: ByteArray) {
        val n = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trimStart('.').take(100).ifBlank { "file" }
        if (Build.VERSION.SDK_INT >= 29) {
            val u = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME, n); put(MediaStore.Downloads.MIME_TYPE, type.ifBlank { "application/octet-stream" }) })!!
            contentResolver.openOutputStream(u)!!.use { it.write(b) }
        } else File(getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), n).writeBytes(b)
    }

    // 0.9.49: the page is made ready behind the list and kept, so a tap on a chat only tells it which one to show. It used to
    // be loaded from the start after the tap, which was the blank screen.
    @Volatile private var at_ = ""             // the chat the page should show ("" = none, you're in the list)
    private var drawn by mutableStateOf(false) // its messages are there
    private var whole by mutableStateOf(false) // a page that draws from edge to edge itself (an older page doesn't)
    private var bad by mutableStateOf(false)
    private var deep by mutableStateOf(false)  // the page has a sheet, a photo, the emoji panel or chosen messages open
    private var way = 0
    private val ways by lazy { XcHub.roads("/x/") }
    private var pads = "0,0"
    private var up = false                     // the page has loaded
    @Volatile private var booted = ""          // the chat it started with
    private fun lost(v: WebView) { if (way + 1 < ways.size) { way++; v.post { v.loadUrl(ways[way]) } } else bad = true }
    private fun tellPage() {
        val w = web ?: return; val id = at_.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        val name = kotlinx.serialization.json.JsonPrimitive(XcPriv.chats.value.firstOrNull { it.id == id }?.peer.orEmpty()).toString()
        w.evaluateJavascript("window.xgGo?(xgPad($pads),xgGo('$id',$name),1):0") { r ->
            if (r == "1") { whole = true; bad = false }
            // An older page only shows the chat it started with: it is loaded again for this one.
            else if (up && id.isNotEmpty() && web === w) { if (booted != id) { booted = id; up = false; w.loadUrl(ways[way]) } else drawn = true }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun warm() {
        if (web != null) return
        val key = XcPriv.token(this) ?: return
        way = 0; bad = false; drawn = false; up = false; booted = ""
        web = WebView(this).apply {
                setBackgroundColor(0xFF07090D.toInt())
                settings.apply { javaScriptEnabled = true; domStorageEnabled = true; mediaPlaybackRequiresUserGesture = false; allowFileAccess = false; allowContentAccess = false; setSupportMultipleWindows(false) }
                addJavascriptInterface(Bridge(key), "XG")
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(v: WebView, u: String) { up = true; tellPage() }
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                        if (r.url.scheme == "https" && r.url.host in XcHub.HOSTS) return false
                        if (r.isForMainFrame && (r.url.scheme == "https" || r.url.scheme == "http")) runCatching { startActivity(Intent(Intent.ACTION_VIEW, r.url)) }
                        return true
                    }
                    override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) { if (r.isForMainFrame) lost(v) }
                    override fun onReceivedHttpError(v: WebView, r: WebResourceRequest, e: android.webkit.WebResourceResponse) { if (r.isForMainFrame) lost(v) }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onPermissionRequest(q: PermissionRequest) = runOnUiThread {
                        if (q.origin.host !in XcHub.HOSTS) { q.deny(); return@runOnUiThread }
                        val need = q.resources.mapNotNull { when (it) { PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Manifest.permission.RECORD_AUDIO; PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Manifest.permission.CAMERA; else -> null } }.toTypedArray()
                        asked = q to need; if (need.all(::has)) grant() else perms.launch(need)
                    }
                    override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                        files?.onReceiveValue(null); files = cb
                        val i = if (p.isCaptureEnabled && has(Manifest.permission.CAMERA)) {
                            val f = File(File(cacheDir, "xc-photos").apply { mkdirs() }, "priv-${System.nanoTime()}.jpg"); val u = androidx.core.content.FileProvider.getUriForFile(this@XcPrivateActivity, "$packageName.updates", f); shot = u
                            Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, u).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                        } else Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                            .apply { val t = p.acceptTypes.flatMap { it.split(',') }.map { it.trim() }.filter { it.contains('/') }; if (t.isNotEmpty()) putExtra(Intent.EXTRA_MIME_TYPES, t.toTypedArray()) }
                        return runCatching { pick.launch(i); true }.getOrElse { files = null; shot = null; false }
                    }
                }
                loadUrl(ways[way])
            }
    }

    @Composable
    private fun Web(id: String) {
        val dens = LocalDensity.current
        val top = WindowInsets.statusBars.getTop(dens); val nav = WindowInsets.navigationBars.getBottom(dens); val kb = WindowInsets.ime.getBottom(dens) > nav
        LaunchedEffect(top, nav, kb) { pads = "${(top / dens.density).toInt()},${if (kb) 0 else (nav / dens.density).toInt()}"; web?.evaluateJavascript("window.xgPad&&xgPad($pads)", null) }
        DisposableEffect(id) { at_ = id; drawn = false; deep = false; warm(); tellPage(); onDispose { if (at_ == id) { at_ = ""; if (whole) tellPage() else { web?.destroy(); web = null } } } }
        // Only while the page has something of its own open; otherwise the whole chat follows the finger.
        BackHandler(deep) { val w = web; if (w == null || bad) chat = null else w.evaluateJavascript("window.xgBack?xgBack():false") { r -> if (r != "true") chat = null } }
        val key = remember { XcPriv.token(this) }
        val name = remember { XcPriv.chats.value.firstOrNull { it.id == id }?.peer.orEmpty() }
        var slow by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { delay(6_000); slow = true }   // never keeps an older page covered
        Box(Modifier.fillMaxSize().background(Color(0xFF07090D)).then(if (whole) Modifier.keyboardPad() else Modifier.statusBarsPadding().navigationBarsPadding().keyboardPad())) {
            if (key != null) AndroidView(factory = { warm(); android.widget.FrameLayout(it).apply { web?.let { w -> (w.parent as? android.view.ViewGroup)?.removeView(w); addView(w, android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT) } } },
                modifier = Modifier.fillMaxSize(), onRelease = { it.removeAllViews() })
            // Until the page has drawn: the same bars with the name, never a blank screen.
            androidx.compose.animation.AnimatedVisibility(!drawn && !slow && !bad && key != null, enter = androidx.compose.animation.EnterTransition.None, exit = androidx.compose.animation.fadeOut(tween(160))) {
                Box(Modifier.fillMaxSize().background(Color(0xFF07090D)).then(if (whole) Modifier.statusBarsPadding().navigationBarsPadding() else Modifier).padding(horizontal = 10.dp)) {
                    Row(Modifier.padding(top = 6.dp).fillMaxWidth().height(58.dp).clip(CircleShape).background(Color(0xFF17131A)).padding(start = 50.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0xFFFF9BD2)), Alignment.Center) { Text(name.take(1).uppercase(), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFF12060A)) }
                        Text(name, Modifier.padding(start = 11.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
                    }
                    Box(Modifier.align(Alignment.BottomStart).padding(bottom = 10.dp, end = 57.dp).fillMaxWidth().height(52.dp).clip(CircleShape).background(Color(0xFF17131A)))
                }
            }
            if (bad || key == null) Column(Modifier.fillMaxSize().background(XcColors.Bg), Arrangement.Center, Alignment.CenterHorizontally) {
                Text("Can't reach the chat right now", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("Check your internet and try again.", Modifier.padding(vertical = 8.dp), fontSize = 15.sp, color = XcColors.Sub)
                Pill("Try again", true, Modifier.width(180.dp)) { bad = false; way = 0; if (web == null) warm() else web?.loadUrl(ways[0]) }
            }
        }
    }
}

/** Keeps the microphone (and camera) working in a private call while another app is in front. Its notification says only "Call". */
class XcPrivCallService : Service() {
    companion object {
        fun start(ctx: Context) { runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, XcPrivCallService::class.java)) } }
        fun stop(ctx: Context) { runCatching { ctx.stopService(Intent(ctx, XcPrivCallService::class.java)) } }
    }
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (Build.VERSION.SDK_INT >= 26) (getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).createNotificationChannel(android.app.NotificationChannel("xc_ongoing", "Xconnect call in progress", android.app.NotificationManager.IMPORTANCE_LOW))
        val open = android.app.PendingIntent.getActivity(this, 7301, Intent(this, XcPrivateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, "xc_ongoing").setSmallIcon(R.drawable.ic_stat_signal).setContentTitle("Call").setContentText("Tap to return").setOngoing(true).setContentIntent(open).build()
        fun ok(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
        val t = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or (if (ok(Manifest.permission.CAMERA)) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0) else 0
        if (runCatching { ServiceCompat.startForeground(this, 7302, n, t) }.isFailure) stopSelf()
        return START_NOT_STICKY
    }
}
