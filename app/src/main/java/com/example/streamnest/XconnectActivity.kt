package com.example.streamnest

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.streamnest.xconnect.FakeXcRelay
import com.example.streamnest.xconnect.Xc
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Xconnect X1 (duet-xconnect.md): the shell. Its own Activity, launcher entry ("Xconnect", activity-alias in the phone
 * brand manifest) and opening, like Xstream Music; sign-in with the same Firebase account (Cloud.user); Chats · Calls ·
 * You as in the approved preview. X2 (XconnectChats.kt): the chat list and chat screen on XcStore (made-up chats); the
 * real store comes in X3, calls in X4. Encryption is the stand-in from xconnect/XcApi.kt (Xc.DEBUG_FAKE) until main Claude's xconnect-core lands.
 * Feature.xconnect off: the launcher entry and shortcut are switched off and this Activity closes at once.
 */

/** Xconnect's own colours (from the preview). */
object XcColors {
    val Accent = Color(0xFFE8323F)
    val Accent2 = Color(0xFFB3121F)
    val Bg = Color(0xFF07090D)
    val Card = Color(0xFF12151C)
    val Sub = Color(0x94EBF0F5)
    val Line = Color(0x14FFFFFF)
    val Red = Color(0xFFFF4D5E)
    val Seen = Color(0xFFFF7A85)
    val OnAccent = Color(0xFFFFFFFF)
}

/** Launcher entry and the "Xconnect" shortcut on the Xstream icon, following Feature.xconnect. */
object XconnectSetup {
    private const val ALIAS = "com.example.streamnest.XconnectLauncher"
    private const val SHORTCUT = "xconnect"

    fun intent(ctx: Context) = Intent(ctx, XconnectActivity::class.java).apply {
        action = Intent.ACTION_MAIN; flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }

    /** Called from MainActivity at start. */
    fun apply(ctx: Context) {
        if (BuildConfig.IS_TV) return
        val on = Feature.xconnect
        runCatching {
            val pm = ctx.packageManager
            val cn = ComponentName(ctx.packageName, ALIAS)
            // Off: hide the launcher entry. On: back to the manifest default (enabled).
            val want = if (on) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            if (pm.getComponentEnabledSetting(cn) != want) pm.setComponentEnabledSetting(cn, want, PackageManager.DONT_KILL_APP)
        }
        if (!on) { runCatching { ShortcutManagerCompat.removeDynamicShortcuts(ctx, listOf(SHORTCUT)) }; return }
        runCatching {
            val info = ShortcutInfoCompat.Builder(ctx, SHORTCUT)
                .setShortLabel("Xconnect").setLongLabel("Xconnect")
                .setIcon(IconCompat.createWithResource(ctx, R.mipmap.ic_xconnect))
                .setIntent(intent(ctx)).build()
            ShortcutManagerCompat.pushDynamicShortcut(ctx, info)
            ShortcutManagerCompat.updateShortcuts(ctx, listOf(info))
        }
    }
}

class XconnectActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Feature.xconnect) { finish(); return }
        enableEdgeToEdge()
        Cloud.init(applicationContext)
        FakeXcRelay.cacheDir = cacheDir
        if (Feature.xcCalls) XcCalls.init(applicationContext)
        ActLog.add("APP", "Xconnect opened (X3: real encryption ${!Xc.DEBUG_FAKE}, relay on this phone ${Xc.LOCAL_RELAY})")
        setContent {
            StreamNestTheme {
                var openingDone by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                val user by Cloud.user.collectAsStateWithLifecycle()
                LaunchedEffect(user?.uid) {
                    user?.uid?.let { uid -> runCatching { Xc.start(applicationContext, uid) { ActLog.add("APP", it) } }.onFailure { ActLog.add("APP", "Xconnect couldn't start: ${it.message}") } }
                }
                Box(Modifier.fillMaxSize().background(XcColors.Bg)) {
                    when {
                        !openingDone -> XconnectOpening { openingDone = true }
                        user == null -> XconnectSignIn()
                        else -> XconnectShell(user?.email.orEmpty())
                    }
                }
            }
        }
    }
}

/** Not signed in: the same Xstream account sign-in (CloudGate), no skip. AppViewModel is the cloud's host, as in Xstream. */
@Composable
private fun XconnectSignIn() {
    // Creating the view model attaches the cloud (Cloud.attach), so a sign-in here restores like it does in Xstream.
    viewModel<AppViewModel>()
    Column(Modifier.fillMaxSize()) {
        CloudGate(onDone = {}, allowSkip = false)
    }
}

// ───────────────────────────── Opening ─────────────────────────────

/**
 * Xconnect opening: Xstream Music's opening (MusicLogoOpening) with its timings and easing, in Xconnect's colours and
 * with Xconnect's logo: the logo pops in, the wordmark slides in, the X pops while the waves pulse out, then everything
 * fades and the X zooms toward you.
 */
@Composable
private fun XconnectOpening(onDone: () -> Unit) {
    val bg = remember { Animatable(0f) }
    val mark = remember { Animatable(0f) }
    val word = remember { Animatable(0f) }
    val x = remember { Animatable(0f) }
    val pulse = remember { Animatable(0f) }
    val zoom = remember { Animatable(1f) }
    val out = remember { Animatable(1f) }
    val xAlpha = remember { Animatable(1f) }
    val done by rememberUpdatedState(onDone)

    LaunchedEffect(Unit) {
        launch { bg.animateTo(1f, tween(600)) }
        launch { delay(260); mark.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 260f)) }
        launch { delay(780); word.animateTo(1f, tween(480, easing = FastOutSlowInEasing)) }
        delay(980)
        launch { pulse.animateTo(3f, tween(900, easing = LinearEasing)) }
        x.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 300f))
        delay(650)
        launch { out.animateTo(0f, tween(320)) }
        launch { delay(250); bg.animateTo(0f, tween(800)) }
        launch { delay(260); xAlpha.animateTo(0f, tween(700)) }
        zoom.animateTo(26f, tween(950, easing = CubicBezierEasing(0.6f, 0f, 0.8f, 0.4f)))
        done()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = bg.value }) {
            drawRect(Brush.linearGradient(listOf(Color(0xFF230609), Color(0xFF12060A), XcColors.Bg), Offset.Zero, Offset(size.width, size.height)))
            drawRect(Brush.radialGradient(listOf(Color(0x66E8323F), Color.Transparent), Offset(size.width * 0.5f, size.height * 0.2f), size.maxDimension * 0.6f))
            drawRect(Brush.radialGradient(listOf(Color(0x55B3121F), Color.Transparent), Offset(size.width * 0.5f, size.height * 0.9f), size.maxDimension * 0.8f))
        }
        Row(Modifier.align(Alignment.Center).offset(y = (-20).dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.graphicsLayer {
                val v = mark.value
                alpha = v.coerceIn(0f, 1f) * out.value
                scaleX = 0.5f + 0.5f * v; scaleY = scaleX
            }) {
                Canvas(Modifier.size(76.dp)) {
                    xconnectLogo()
                    for (i in 0..2) {
                        val p = pulse.value - i
                        if (p > 0f && p < 1f) drawCircle(XcColors.Accent.copy(alpha = (1f - p) * 0.7f), size.minDimension * (0.36f + 0.5f * p), style = Stroke(3.dp.toPx() * (1f - p) + 1f))
                    }
                }
            }
            Spacer(Modifier.width(14.dp))
            // The X: pops, then zooms toward you (one text layer, scaled; never redrawn bigger).
            Box(Modifier.size((44 * 0.62f).dp, (44 * 1.2f).dp), Alignment.Center) {
                Box(Modifier.wrapContentSize(unbounded = true).graphicsLayer {
                    val v = x.value
                    alpha = v.coerceIn(0f, 1f) * xAlpha.value
                    val s = (0.4f + 0.6f * v) * zoom.value / 6f
                    scaleX = s; scaleY = s
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                }, Alignment.Center) {
                    Box(Modifier.size((44 * 6 * 1.5f).dp).background(Brush.radialGradient(listOf(Color(0x88E8323F), Color(0x22E8323F), Color.Transparent))))
                    Text("X", fontFamily = BrandFont, fontWeight = FontWeight.Bold, fontSize = (44 * 6).sp, color = Color.White)
                }
            }
            Text(
                "connect",
                Modifier.graphicsLayer { alpha = word.value * out.value; translationX = (1f - word.value) * -18.dp.toPx() },
                fontFamily = BrandFont, fontWeight = FontWeight.Bold, fontSize = 44.sp, letterSpacing = (-1).sp, color = XcColors.Accent,
            )
        }
    }
}

/**
 * STAND-IN logo (until the owner picks A–E): a dark rounded tile with a teal speech bubble and three dots. Drawn on the
 * whole canvas. Same art as res/drawable/ic_xconnect_*.xml.
 */
internal fun DrawScope.xconnectLogo() {
    val s = size.minDimension
    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF301216), Color(0xFF150A0C), XcColors.Bg)), Offset.Zero, Size(s, s), CornerRadius(s * 0.225f))
    drawRoundRect(Color.White.copy(alpha = 0.08f), Offset(s * 0.005f, s * 0.005f), Size(s * 0.99f, s * 0.99f), CornerRadius(s * 0.22f), style = Stroke(s * 0.01f))
    // bubble
    drawRoundRect(Brush.verticalGradient(listOf(XcColors.Accent, XcColors.Accent2)), Offset(s * 0.2f, s * 0.24f), Size(s * 0.6f, s * 0.44f), CornerRadius(s * 0.2f))
    val tail = androidx.compose.ui.graphics.Path().apply {
        moveTo(s * 0.32f, s * 0.62f); lineTo(s * 0.28f, s * 0.78f); lineTo(s * 0.46f, s * 0.66f); close()
    }
    drawPath(tail, XcColors.Accent2)
    for (i in 0..2) drawCircle(XcColors.OnAccent, s * 0.045f, Offset(s * (0.37f + 0.13f * i), s * 0.46f))
}

@Composable
fun XconnectLogo(size: Dp, modifier: Modifier = Modifier) { Canvas(modifier.size(size)) { xconnectLogo() } }

// ───────────────────────────── Shell ─────────────────────────────

internal enum class XcTab(val label: String, val icon: ImageVector) {
    Chats("Chats", Icons.Outlined.ChatBubbleOutline), Calls("Calls", Icons.Outlined.Call), Rooms("Rooms", Icons.Outlined.Groups), You("You", Icons.Outlined.Person)
}

@Composable
private fun XconnectShell(email: String) {
    fun soon(what: String) = XcToast.show("$what comes in a later test build")
    XconnectHome(Xc.store, embedded = false, onNew = { soon("New chat, new group and new call") }, onCall = { soon("Calls") }) { YouTab(email, ::soon) }
}

/**
 * The Xconnect screens: Chats · Calls · (Rooms) · You, and a chat opening over them. Used by the Xconnect app
 * ([embedded] false: its own tab bar at the bottom) and, from 0.9.33 (batch 2 B2), by the Liquid glass theme's Connect tab
 * ([embedded] true: the tabs sit at the top, the app's own bar stays at the bottom and steps aside inside a chat).
 */
@Composable
fun XconnectHome(
    store: com.example.streamnest.xconnect.XcStore,
    embedded: Boolean,
    onNew: () -> Unit,
    onCall: (com.example.streamnest.xconnect.XcCall) -> Unit,
    onChatOpen: (Boolean) -> Unit = {},
    rooms: (@Composable () -> Unit)? = null,
    pickNew: (@Composable (done: (String?) -> Unit) -> Unit)? = null,
    you: @Composable () -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(XcTab.Chats) }
    var openChat by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var filter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("All") }
    val tabs = XcTab.values().filter { it != XcTab.Rooms || rooms != null }
    val bottomPad = if (embedded) 130.dp else 110.dp
    LaunchedEffect(openChat) { onChatOpen(openChat != null) }
    fun soon(what: String) = XcToast.show("$what comes in a later test build")
    Box(Modifier.fillMaxSize().background(if (embedded) Color.Transparent else XcColors.Bg)) {
        AnimatedContent(
            openChat,
            transitionSpec = {
                if (targetState != null) (slideInHorizontally(spring(dampingRatio = 0.9f, stiffness = 420f)) { it } + fadeIn(tween(200))) togetherWith fadeOut(tween(220))
                else fadeIn(tween(200)) togetherWith (slideOutHorizontally(tween(240)) { it } + fadeOut(tween(220)))
            },
            label = "xcChat",
        ) { id ->
            if (id != null) XcChatScreen(store, id) { openChat = null }
            else Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    if (!embedded && (Xc.DEBUG_FAKE || Xc.LOCAL_RELAY)) TestBanner()
                    if (embedded) TopTabs(tabs, tab) { tab = it }
                    AnimatedContent(tab, Modifier.weight(1f), transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "xcTab") { t ->
                        when (t) {
                            XcTab.Chats -> Column(Modifier.fillMaxSize()) {
                                TopBar("Chats", brand = !embedded) {
                                    if (!embedded) RoundIcon(Icons.Outlined.QrCodeScanner, "Link a device") { soon("Linked devices") }
                                    if (!embedded) RoundIcon(Icons.Filled.MoreVert, "More") { soon("The menu") }
                                }
                                XcChatList(store, query, { query = it }, filter, { filter = it }, bottomPad) { openChat = it }
                            }
                            XcTab.Calls -> CallsTab(store, bottomPad, onNew, onCall)
                            XcTab.Rooms -> rooms?.invoke()
                            XcTab.You -> you()
                        }
                    }
                }
                if (tab == XcTab.Chats) Box(
                    Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 20.dp, bottom = if (embedded) 108.dp else 96.dp).size(56.dp)
                        .clip(RoundedCornerShape(18.dp)).background(XcColors.Accent).clickable { if (pickNew != null) picking = true else onNew() },
                    Alignment.Center,
                ) { Icon(Icons.Filled.Add, "New chat", tint = XcColors.OnAccent) }
                if (!embedded) TabBar(tabs, tab, Modifier.align(Alignment.BottomCenter)) { tab = it }
            }
        }
        if (picking && pickNew != null) pickNew { id -> picking = false; if (id != null) openChat = id }
        XcToastHost()
    }
}

/** Embedded (Connect tab): the sections as a pill row at the top. */
@Composable
private fun TopTabs(tabs: List<XcTab>, tab: XcTab, onTab: (XcTab) -> Unit) {
    Row(
        Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 2.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(Color(0x1AFFFFFF)).border(1.dp, XcColors.Line, RoundedCornerShape(22.dp)).padding(4.dp),
    ) {
        tabs.forEach { t ->
            val on = t == tab
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(if (on) Color(0x29E8323F) else Color.Transparent).clickable { onTab(t) }.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(t.icon, null, Modifier.size(17.dp), tint = if (on) XcColors.Accent else XcColors.Sub)
                Text(" ${t.label}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) XcColors.Accent else Color.White, maxLines = 1)
            }
        }
    }
}

/** While the stand-ins are on: nothing here is encrypted yet, and nothing is sent. */
@Composable
private fun TestBanner() {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(Color(0x14FFB8AE)).border(1.dp, Color(0x2EFFB8AE), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Lock, null, Modifier.size(14.dp), tint = Color(0xFFFFB8AE))
        Spacer(Modifier.width(8.dp))
        Text(if (Xc.DEBUG_FAKE) "Test build: stand-in encryption, nothing is sent" else "Test build: real encryption; the server isn't live yet, so only the test contact on this phone answers",
            fontSize = 12.sp, color = Color(0xFFFFB8AE), lineHeight = 15.sp)
    }
}

@Composable
private fun TabBar(tabs: List<XcTab>, tab: XcTab, modifier: Modifier, onTab: (XcTab) -> Unit) {
    Row(
        modifier.navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 16.dp).fillMaxWidth()
            .clip(RoundedCornerShape(26.dp)).background(Color(0xDB12151C)).border(1.dp, XcColors.Line, RoundedCornerShape(26.dp))
            .padding(8.dp),
        horizontalArrangement = Arrangement.SpaceAround,
    ) {
        tabs.forEach { t ->
            val on = t == tab
            Column(
                Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) Color(0x1AE8323F) else Color.Transparent)
                    .clickable { onTab(t) }.padding(horizontal = 18.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(t.icon, t.label, Modifier.size(22.dp), tint = if (on) XcColors.Accent else XcColors.Sub)
                Text(t.label, fontSize = 11.sp, color = if (on) XcColors.Accent else XcColors.Sub)
            }
        }
    }
}

@Composable
internal fun TopBar(title: String, brand: Boolean, actions: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f)) {
            if (brand) {
                Text("X", fontSize = 26.sp, fontWeight = FontWeight.Black, color = Color.White, letterSpacing = (-0.5).sp)
                Text("connect", fontSize = 26.sp, fontWeight = FontWeight.Black, color = XcColors.Accent, letterSpacing = (-0.5).sp)
            } else Text(title, fontSize = 26.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.5).sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), content = actions)
    }
}

@Composable
internal fun RoundIcon(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x0FFFFFFF)).clickable(onClick = onClick), Alignment.Center) {
        Icon(icon, desc, Modifier.size(21.dp), tint = Color.White)
    }
}

@Composable
internal fun Avatar(name: String, color: Color, online: Boolean, size: Dp = 50.dp) {
    Box(Modifier.size(size)) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(color), Alignment.Center) {
            Text(name.take(1), fontWeight = FontWeight.ExtraBold, color = Color(0xFF0B0D11), fontSize = (size.value * 0.36f).sp)
        }
        if (online) Box(Modifier.align(Alignment.BottomEnd).padding(1.dp).size(12.dp).clip(CircleShape).background(XcColors.Bg).padding(2.dp).clip(CircleShape).background(XcColors.Accent))
    }
}

@Composable
private fun CallsTab(store: com.example.streamnest.xconnect.XcStore, bottomPad: Dp, onNew: () -> Unit, onCall: (com.example.streamnest.xconnect.XcCall) -> Unit) {
    // 0.9.37 (Xconnect calls v1): the real call history (incoming, outgoing, missed, length); the made-up calls are gone.
    // Off (StreamX): the old list, as before.
    val ctx = LocalContext.current
    val real by XcCalls.history.collectAsState()
    val old by store.calls.collectAsState()
    val calls = if (Feature.xcCalls) real.map { r ->
        com.example.streamnest.xconnect.XcCall(r.id, r.name, connectColor(r.peer), r.incoming, missed = r.incoming && r.outcome == com.example.streamnest.xconnect.XcCallOutcome.Missed,
            video = r.video, at = r.at, title = XcCalls.label(r), peer = r.peer)
    } else old
    var missedOnly by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val shown = if (missedOnly) calls.filter { it.missed } else calls
    fun again(c: com.example.streamnest.xconnect.XcCall) = if (Feature.xcCalls && c.peer.isNotBlank()) XcCalls.call(ctx, c.peer, c.name, c.video) else onCall(c)
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        TopBar("Calls", brand = false) { RoundIcon(Icons.Outlined.Videocam, "New call") { if (Feature.xcCalls) picking = true else onNew() } }
        Row(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(false to "Recent", true to "Missed ${calls.count { it.missed }.takeIf { it > 0 } ?: ""}".trim()).forEach { (m, label) ->
                val on = m == missedOnly
                Text(label, Modifier.clip(CircleShape).background(if (on) Color(0x29E8323F) else Color(0x0FFFFFFF)).clickable { missedOnly = m }.padding(horizontal = 13.dp, vertical = 6.dp),
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) XcColors.Accent else Color.White)
            }
        }
        if (shown.isEmpty()) Text(
            if (missedOnly) "No missed calls" else if (Feature.xcCalls) "No calls yet. Tap the camera button to call a friend. Calls are encrypted between the phones." else "No calls yet. Rings to watch together show here.",
            Modifier.fillMaxWidth().padding(32.dp), color = XcColors.Sub, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomPad)) {
            items(shown, key = { it.id }) { c ->
                Row(Modifier.fillMaxWidth().clickable { again(c) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(c.name, Color(c.color), false)
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = if (c.missed) XcColors.Red else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text((if (c.incoming) "↙ " else "↗ ") + xcListTime(c.at) + (if (c.title.isNotBlank()) " · ${c.title}" else ""),
                            fontSize = 14.sp, color = if (c.missed) XcColors.Red.copy(alpha = 0.8f) else XcColors.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    RoundIcon(if (c.video) Icons.Outlined.Videocam else Icons.Outlined.Call, "Call ${c.name}") { again(c) }
                }
            }
        }
    }
    if (Feature.xcCalls) NewCallSheet(picking) { picking = false }
    }
}

/** 0.9.37: "New call": your friends, each with a voice and a video button. */
@Composable
private fun NewCallSheet(open: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val friends by Social.friends.collectAsState()
    val seeMe by Social.seeMe.collectAsState()
    val iSee by Social.iCanSee.collectAsState()
    LaunchedEffect(open) { if (open) runCatching { Social.refresh() } }
    val people = remember(friends, seeMe, iSee) {
        (friends + iSee.filter { p -> seeMe.any { it.uid == p.uid } }).distinctBy { it.uid }.filter { it.uid != Social.me }.sortedBy { it.name.lowercase() }
    }
    XcSheet(open, onClose) {
        Text("New call", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
        Text("Calls are encrypted between the phones. Your friend's phone rings while ${Brand.NAME} is open on it.", fontSize = 12.sp, color = XcColors.Sub)
        Spacer(Modifier.height(8.dp))
        if (people.isEmpty()) Text("No friends yet. People you watch together with become your friends.", Modifier.padding(vertical = 18.dp), color = XcColors.Sub, fontSize = 14.sp)
        LazyColumn {
            items(people, key = { it.uid }) { p ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(p.name.ifBlank { "Friend" }, Color(connectColor(p.uid)), false, 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(p.name.ifBlank { "Friend" }, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    RoundIcon(Icons.Outlined.Call, "Voice call ${p.name}") { onClose(); XcCalls.call(ctx, p.uid, p.name, false) }
                    Spacer(Modifier.width(6.dp))
                    RoundIcon(Icons.Outlined.Videocam, "Video call ${p.name}") { onClose(); XcCalls.call(ctx, p.uid, p.name, true) }
                }
            }
        }
    }
}

@Composable
private fun YouTab(email: String, soon: (String) -> Unit) {
    Column(Modifier.fillMaxSize().padding(bottom = 110.dp)) {
        TopBar("You", brand = false) {}
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(XcColors.Card).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            XconnectLogo(52.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Signed in with your ${Brand.NAME} account", fontSize = 13.sp, color = XcColors.Sub)
                Text(email.ifBlank { "Signed in" }, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(8.dp))
        listOf(
            Triple(Icons.Outlined.Lock, "Privacy", "Last seen, online, read receipts"),
            Triple(Icons.Outlined.Timer, "Disappearing messages", "Off · 24 h · 7 days"),
            Triple(Icons.Outlined.Backup, "Encrypted backup", "With your own passphrase"),
            Triple(Icons.Outlined.Devices, "Linked devices", "Scan a code to link a laptop"),
            Triple(Icons.Outlined.Videocam, "Calls", "HD video, data saver, always relay"),
        ).forEach { (icon, title, line) ->
            Row(Modifier.fillMaxWidth().clickable { soon(title) }.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(22.dp), tint = XcColors.Accent)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(line, fontSize = 13.sp, color = XcColors.Sub)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            if (Xc.DEBUG_FAKE) "Xconnect test build. Messages and calls will be end-to-end encrypted; this build uses stand-ins and sends nothing."
            else if (Xc.LOCAL_RELAY) "Test build: chats with the test contact are sealed with keys made on this phone; the Xconnect server isn't live yet, so nothing is sent. Calls with friends are encrypted between the phones; setting up a call goes through ${Brand.NAME}'s cloud."
            else "Messages are sealed with your own keys. Calls are encrypted.",
            Modifier.padding(horizontal = 24.dp, vertical = 8.dp).align(Alignment.CenterHorizontally),
            fontSize = 12.sp, color = XcColors.Sub,
        )
    }
}
