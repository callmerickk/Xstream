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
 * You as in the approved preview. Chats and Calls show sample rows only: the chat screens come in X2, the real store in
 * X3. Encryption is the stand-in from xconnect/XcApi.kt (Xc.DEBUG_FAKE) until main Claude's xconnect-core lands.
 * Feature.xconnect off: the launcher entry and shortcut are switched off and this Activity closes at once.
 */

/** Xconnect's own colours (from the preview). */
object XcColors {
    val Accent = Color(0xFF2EE6C5)
    val Accent2 = Color(0xFF14B8A6)
    val Bg = Color(0xFF07090D)
    val Card = Color(0xFF12151C)
    val Sub = Color(0x94EBF0F5)
    val Line = Color(0x14FFFFFF)
    val Red = Color(0xFFFF4D5E)
    val Seen = Color(0xFF53BDEB)
    val OnAccent = Color(0xFF04110F)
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
        ActLog.add("APP", "Xconnect opened (X1 shell, stand-in encryption: ${Xc.DEBUG_FAKE})")
        setContent {
            StreamNestTheme {
                var openingDone by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                val user by Cloud.user.collectAsStateWithLifecycle()
                LaunchedEffect(user?.uid) {
                    user?.uid?.let { Xc.myUid = it; runCatching { Xc.crypto.ensureIdentity(applicationContext) } }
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
            drawRect(Brush.linearGradient(listOf(Color(0xFF06231F), Color(0xFF061210), XcColors.Bg), Offset.Zero, Offset(size.width, size.height)))
            drawRect(Brush.radialGradient(listOf(Color(0x662EE6C5), Color.Transparent), Offset(size.width * 0.5f, size.height * 0.2f), size.maxDimension * 0.6f))
            drawRect(Brush.radialGradient(listOf(Color(0x5514B8A6), Color.Transparent), Offset(size.width * 0.5f, size.height * 0.9f), size.maxDimension * 0.8f))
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
                    Box(Modifier.size((44 * 6 * 1.5f).dp).background(Brush.radialGradient(listOf(Color(0x882EE6C5), Color(0x222EE6C5), Color.Transparent))))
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
    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF16302C), Color(0xFF0B1513), XcColors.Bg)), Offset.Zero, Size(s, s), CornerRadius(s * 0.225f))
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

private enum class XcTab(val label: String, val icon: ImageVector) {
    Chats("Chats", Icons.Outlined.ChatBubbleOutline), Calls("Calls", Icons.Outlined.Call), You("You", Icons.Outlined.Person)
}

private data class SampleChat(val name: String, val preview: String, val time: String, val unread: Int, val color: Color, val online: Boolean, val mine: Boolean)
private data class SampleCall(val name: String, val incoming: Boolean, val video: Boolean, val time: String, val missed: Boolean, val color: Color)

// Sample rows only (made-up names, as in the preview). X2 puts the chat list on XcStore.
private val sampleChats = listOf(
    SampleChat("Aarav", "Looks great 🔥", "20:46", 2, Color(0xFFFFB46B), true, true),
    SampleChat("Movie night", "Meera: I'm bringing snacks", "20:30", 1, Color(0xFFC7A6FF), false, false),
    SampleChat("Meera", "🎤 Voice message (0:22)", "19:12", 0, Color(0xFFFF9BD2), true, false),
    SampleChat("Kabir", "📷 Photo", "Yesterday", 0, Color(0xFF7BE0FF), false, false),
    SampleChat("Riya", "You: See you tomorrow", "Yesterday", 0, Color(0xFFB9F27C), false, true),
    SampleChat("Dev", "🔒 Messages are encrypted", "Mon", 0, Color(0xFFFFE07A), false, false),
)
private val sampleCalls = listOf(
    SampleCall("Aarav", true, true, "Today 20:50", false, Color(0xFFFFB46B)),
    SampleCall("Movie night", false, true, "Today 18:02", false, Color(0xFFC7A6FF)),
    SampleCall("Meera", true, false, "Yesterday", true, Color(0xFFFF9BD2)),
    SampleCall("Kabir", false, false, "Mon", false, Color(0xFF7BE0FF)),
)

@Composable
private fun XconnectShell(email: String) {
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(XcTab.Chats) }
    val ctx = LocalContext.current
    fun soon(what: String) = Toast.makeText(ctx, "$what comes in a later test build", Toast.LENGTH_SHORT).show()
    Box(Modifier.fillMaxSize().background(XcColors.Bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            if (Xc.DEBUG_FAKE) TestBanner()
            AnimatedContent(tab, Modifier.weight(1f), transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "xcTab") { t ->
                when (t) {
                    XcTab.Chats -> ChatsTab(::soon)
                    XcTab.Calls -> CallsTab(::soon)
                    XcTab.You -> YouTab(email, ::soon)
                }
            }
        }
        if (tab == XcTab.Chats) Box(
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 20.dp, bottom = 96.dp).size(56.dp)
                .clip(RoundedCornerShape(18.dp)).background(XcColors.Accent).clickable { soon("New chat, group and call") },
            Alignment.Center,
        ) { Icon(Icons.Filled.Add, "New chat", tint = XcColors.OnAccent) }
        TabBar(tab, Modifier.align(Alignment.BottomCenter)) { tab = it }
    }
}

/** While the stand-ins are on: nothing here is encrypted yet, and nothing is sent. */
@Composable
private fun TestBanner() {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(Color(0x14F3D88A)).border(1.dp, Color(0x2EF3D88A), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Lock, null, Modifier.size(14.dp), tint = Color(0xFFF3D88A))
        Spacer(Modifier.width(8.dp))
        Text("Test build: stand-in encryption, nothing is sent", fontSize = 12.sp, color = Color(0xFFF3D88A))
    }
}

@Composable
private fun TabBar(tab: XcTab, modifier: Modifier, onTab: (XcTab) -> Unit) {
    Row(
        modifier.navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 16.dp).fillMaxWidth()
            .clip(RoundedCornerShape(26.dp)).background(Color(0xDB12151C)).border(1.dp, XcColors.Line, RoundedCornerShape(26.dp))
            .padding(8.dp),
        horizontalArrangement = Arrangement.SpaceAround,
    ) {
        XcTab.values().forEach { t ->
            val on = t == tab
            Column(
                Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) Color(0x1A2EE6C5) else Color.Transparent)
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
private fun TopBar(title: String, brand: Boolean, actions: @Composable RowScope.() -> Unit) {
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
private fun RoundIcon(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x0FFFFFFF)).clickable(onClick = onClick), Alignment.Center) {
        Icon(icon, desc, Modifier.size(21.dp), tint = Color.White)
    }
}

@Composable
private fun Avatar(name: String, color: Color, online: Boolean, size: Dp = 50.dp) {
    Box(Modifier.size(size)) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(color), Alignment.Center) {
            Text(name.take(1), fontWeight = FontWeight.ExtraBold, color = Color(0xFF0B0D11), fontSize = (size.value * 0.36f).sp)
        }
        if (online) Box(Modifier.align(Alignment.BottomEnd).padding(1.dp).size(12.dp).clip(CircleShape).background(XcColors.Bg).padding(2.dp).clip(CircleShape).background(XcColors.Accent))
    }
}

@Composable
private fun ChatsTab(soon: (String) -> Unit) {
    var filter by remember { mutableStateOf("All") }
    Column(Modifier.fillMaxSize()) {
        TopBar("Chats", brand = true) {
            RoundIcon(Icons.Outlined.QrCodeScanner, "Link a device") { soon("Linked devices") }
            RoundIcon(Icons.Filled.MoreVert, "More") { soon("The menu") }
        }
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(XcColors.Card)
                .clickable { soon("Search") }.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Search, null, Modifier.size(20.dp), tint = XcColors.Sub)
            Spacer(Modifier.width(8.dp))
            Text("Search", color = XcColors.Sub)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All", "Unread 3", "Groups", "Favourites").forEach { c ->
                val on = c == filter
                Text(
                    c,
                    Modifier.clip(CircleShape).background(if (on) Color(0x292EE6C5) else Color(0x0FFFFFFF))
                        .then(if (on) Modifier.border(1.dp, Color(0x592EE6C5), CircleShape) else Modifier)
                        .clickable { filter = c }.padding(horizontal = 13.dp, vertical = 6.dp),
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) XcColors.Accent else Color.White,
                )
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 110.dp)) {
            items(sampleChats) { c ->
                Row(Modifier.fillMaxWidth().clickable { soon("The chat screen") }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(c.name, c.color, c.online)
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(c.name, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(c.time, fontSize = 12.sp, color = if (c.unread > 0) XcColors.Accent else XcColors.Sub)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (c.mine) Text("✓✓ ", fontSize = 14.sp, color = XcColors.Seen)
                            Text(c.preview, Modifier.weight(1f), fontSize = 14.sp, color = XcColors.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

@Composable
private fun CallsTab(soon: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopBar("Calls", brand = false) { RoundIcon(Icons.Outlined.Videocam, "New call") { soon("Calls") } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 110.dp)) {
            items(sampleCalls) { c ->
                Row(Modifier.fillMaxWidth().clickable { soon("Calls") }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(c.name, c.color, false)
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = if (c.missed) XcColors.Red else Color.White)
                        Text((if (c.incoming) "↙ " else "↗ ") + c.time, fontSize = 14.sp, color = XcColors.Sub)
                    }
                    RoundIcon(if (c.video) Icons.Outlined.Videocam else Icons.Outlined.Call, "Call ${c.name}") { soon("Calls") }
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
            else "Messages and calls are end-to-end encrypted.",
            Modifier.padding(horizontal = 24.dp, vertical = 8.dp).align(Alignment.CenterHorizontally),
            fontSize = 12.sp, color = XcColors.Sub,
        )
    }
}
