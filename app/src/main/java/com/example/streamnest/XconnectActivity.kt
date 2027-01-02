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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/*
 * Xconnect: its own Activity, launcher entry ("Xconnect", activity-alias in the phone brand manifest) and opening; sign-in
 * with the same Firebase account (Cloud.user). 0.9.41 (the owner's final preview): one app inside and outside. The shortcut
 * and Xstream's Connect tab show the same [ConnectScreens] with your real friends (SocialXcStore); the shortcut adds the
 * opening, Xstream adds an arrow back. The test contact on this phone (Xc, LOCAL_RELAY) isn't started any more.
 * Feature.xconnect off: the launcher entry and shortcut are switched off and this Activity closes at once.
 */

/** Xconnect's own colours (from the preview). */
object XcColors {
    private val s get() = XcSurf.look   // Surf UI: your own light instead of the ruby, warmer darks
    val Accent get() = if (s) XcSurf.mine else Color(0xFFE8323F)
    val Accent2 get() = if (s) XcSurf.deep(XcSurf.mine, 0.6f) else Color(0xFFB3121F)
    val Bg get() = if (s) XcSurf.Night else Color(0xFF07090D)
    val Card get() = if (s) Color(0xFF1D161B) else Color(0xFF12151C)
    val Sub = Color(0x94EBF0F5)
    val Line = Color(0x14FFFFFF)
    val Red = Color(0xFFFF4D5E)
    val Seen = Color(0xFFFF7A85)
    val OnAccent = Color(0xFFFFFFFF)
}

/** Launcher entry and the "Xconnect" shortcut on the Xstream icon, following Feature.xconnect. */
object XconnectSetup {
    private const val SHORTCUT = "xconnect"

    fun intent(ctx: Context) = Intent(ctx, XconnectActivity::class.java).apply {
        action = Intent.ACTION_MAIN; flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }

    /** Called from MainActivity at start. */
    fun apply(ctx: Context) {
        if (BuildConfig.IS_TV) return
        val on = Feature.xconnect
        // Off: no launcher entry. On: the one with the chosen logo (FamilyIcons).
        FamilyIcons.launchers(ctx, FamApp.XCONNECT, on)
        if (!on) { runCatching { ShortcutManagerCompat.removeDynamicShortcuts(ctx, listOf(SHORTCUT)) }; return }
        shortcut(ctx)
    }

    fun shortcut(ctx: Context) {
        if (BuildConfig.IS_TV || !Feature.xconnect) return
        runCatching {
            FamilyIcons.publish(ctx, ShortcutInfoCompat.Builder(ctx, SHORTCUT).setShortLabel("Xconnect").setLongLabel("Xconnect").setIntent(intent(ctx)), FamApp.XCONNECT)
        }
    }
}

class XconnectActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Feature.xconnect) { finish(); return }
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(0), androidx.activity.SystemBarStyle.dark(0))   // always dark here: light clock and battery
        AppFront.init(application)
        XcImages.init(this)
        askedChat(intent)
        Cloud.init(applicationContext)
        SocialXcStore.init(applicationContext)
        if (Feature.xcCalls) XcCalls.init(applicationContext)
        XconnectSetup.apply(this)   // 0.9.41: the shortcut gets the new icon here too
        ActLog.add("APP", "Xconnect opened (friends' chats, same screens as in Xstream)")
        setContent {
            StreamNestTheme { SurfTestGate(applicationContext, intent) {
                var openingDone by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(ConnectOpen.chat.value != null) }   // from a notification: straight to the chat
                var under by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                val user by Cloud.user.collectAsStateWithLifecycle()
                // Surf UI: the same bar as in Xstream. Whose bar: the last profile (one with a PIN is asked for in Xstream itself).
                val vm = viewModel<AppViewModel>()
                var known by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    ProfileLock.init(this@XconnectActivity)
                    val last = vm.texts.value["lastProfile"]
                    vm.profiles.value.let { l -> l.firstOrNull { it.id == last } ?: l.singleOrNull() }?.takeIf { !ProfileLock.hasPin(it.id) }?.let { if (vm.current.value == null) vm.showProfile(it) }
                    known = true
                }
                val texts by vm.texts.collectAsStateWithLifecycle()
                Box(Modifier.fillMaxSize().background(XcColors.Bg)) {
                    // Drawn once the logo has landed, so its first frame never disturbs the opening.
                    if (known && (under || openingDone)) {
                        val chats: @Composable () -> Unit = { ConnectScreens(onExit = null, onTogether = { OpenTab.carry(vm.current.value?.id); toXstream(room = true) }, onJoin = { OpenTab.carry(vm.current.value?.id); toXstream(room = false) }) }
                        val surf = remember { Surf.on(texts) && vm.current.value != null }
                        if (user == null) XconnectSignIn() else if (surf) WithBar(vm, 4, "xconnect", chats) else chats()
                    }
                    // 0.9.43: a sound shared to Xconnect: whose ringtone or message sound should it be?
                    val sound by XcTones.incoming.collectAsStateWithLifecycle()
                    if (openingDone && user != null) sound?.let { XcToneFor(it) { XcTones.incoming.value = null } }
                    if (!openingDone) XconnectOpening(onLanded = { under = true }) { openingDone = true }
                }
            } }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); askedChat(intent) }
    private fun askedChat(i: Intent?) { i?.getStringExtra("chatId")?.let { ConnectOpen.chat.value = it; i.removeExtra("chatId") }
        i?.getIntExtra("clear", 0)?.takeIf { it != 0 }?.let { androidx.core.app.NotificationManagerCompat.from(this).cancel(it); i.removeExtra("clear") }
        XcTones.shared(this, i) }

    /** Watch together lives in Xstream: opens it, on its Watch together page ([room]) or with the invite just set. */
    private fun toXstream(room: Boolean) {
        runCatching { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("social", room)) }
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
 * Xconnect's opening. 0.9.43 (the owner's choice): the same steps and timing as Xstream's own [StartupSplash]: the glow, the
 * logo pops, "connect" slides in, the red X pops, then the X zooms towards you while the rest fades. Your chats are drawn
 * underneath while everything stands still, so their first frame never disturbs the movement.
 */
@Composable
private fun XconnectOpening(onLanded: () -> Unit, onDone: () -> Unit) {
    if (XcSurf.look) { SurfOpening(FamApp.XCONNECT, onLanded, onDone); return }
    val bg = remember { Animatable(0f) }
    val mark = remember { Animatable(0f) }
    val word = remember { Animatable(0f) }
    val x = remember { Animatable(0f) }
    val zoom = remember { Animatable(1f) }
    val out = remember { Animatable(1f) }
    val xAlpha = remember { Animatable(1f) }
    val black = remember { Animatable(1f) }
    val landed by rememberUpdatedState(onLanded)
    val done by rememberUpdatedState(onDone)

    LaunchedEffect(Unit) {
        launch { bg.animateTo(1f, tween(600)) }
        launch { delay(260); mark.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 260f)) }
        launch { delay(780); word.animateTo(1f, tween(480, easing = FastOutSlowInEasing)) }
        delay(980)
        x.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 300f))
        landed()
        delay(650)
        launch { out.animateTo(0f, tween(320)) }
        launch { delay(250); bg.animateTo(0f, tween(800)) }
        launch { delay(260); xAlpha.animateTo(0f, tween(700)) }
        launch { delay(560); black.animateTo(0f, tween(390)) }
        zoom.animateTo(26f, tween(950, easing = CubicBezierEasing(0.6f, 0f, 0.8f, 0.4f)))
        done()
    }

    Box(Modifier.fillMaxSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = black.value }) { drawRect(Color.Black) }
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = bg.value * black.value }) {
            drawRect(Brush.linearGradient(listOf(Color(0xFF14060C), Color(0xFF1A0718), Color(0xFF07040A)), Offset.Zero, Offset(size.width, size.height)))
            drawRect(Brush.radialGradient(listOf(Color(0x8CE50914), Color.Transparent), Offset(size.width * 0.2f, size.height * 0.85f), size.maxDimension * 0.75f))
            drawRect(Brush.radialGradient(listOf(Color(0x737828BE), Color.Transparent), Offset(size.width * 0.85f, size.height * 0.15f), size.maxDimension * 0.55f))
        }
        Row(Modifier.align(Alignment.Center).offset(y = (-20).dp), verticalAlignment = Alignment.CenterVertically) {
            XconnectLogo(70.dp, Modifier.graphicsLayer {
                val v = mark.value
                alpha = v.coerceIn(0f, 1f) * out.value
                scaleX = 0.5f + 0.5f * v; scaleY = scaleX
            })
            Spacer(Modifier.width(12.dp))
            ZoomX(40f, { x.value }, { zoom.value }, { xAlpha.value })
            Text(
                "connect",
                Modifier.graphicsLayer { alpha = word.value * out.value; translationX = (1f - word.value) * -18.dp.toPx() },
                fontFamily = BrandFont, fontWeight = FontWeight.Bold, fontSize = 40.sp, letterSpacing = (-1).sp, color = Color.White, maxLines = 1, softWrap = false,
            )
        }
    }
}

// ───────────────────────────── Shell ─────────────────────────────

internal enum class XcTab(val label: String, val icon: ImageVector) {
    Chats("Chats", Icons.Outlined.ChatBubbleOutline), Calls("Calls", Icons.Outlined.Call), Rooms("Rooms", Icons.Outlined.Groups), You("You", Icons.Outlined.Person)
}

/**
 * The Xconnect screens: Chats · Calls · Rooms · You, and a chat opening over them. The same everywhere (0.9.41): the
 * Xconnect app and Xstream's Connect tab. [onExit]: inside Xstream, the arrow back to it (null in the Xconnect app).
 */
@Composable
fun XconnectHome(
    store: com.example.streamnest.xconnect.XcStore,
    onExit: (() -> Unit)?,
    onCall: (com.example.streamnest.xconnect.XcCall) -> Unit,
    rooms: @Composable () -> Unit,
    pickNew: @Composable (done: (String?) -> Unit) -> Unit,
    you: @Composable () -> Unit,
) {
    val ctx = LocalContext.current
    val surf = LocalSurf.current
    if (surf) XcSurf.set(ctx, true) else if (onExit != null) XcSurf.set(ctx, false) else XcSurf.init(ctx)
    val look = XcSurf.look
    val own = remember { SurfPanels() }   // opened without the bar around it (a profile with a PIN): panels of its own
    val panels = if (look) LocalSurfPanels.current ?: own else null   // Surf UI: menus grow out of their button
    var archived by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val chatsAt = androidx.compose.foundation.lazy.rememberLazyListState()
    val page = remember { Animatable(1f) }
    if (look) XcFly.x = page
    var picking by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(XcTab.Chats) }
    var openChat by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var filter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("All") }
    // A chat asked for by a notification: opened as soon as it's in the list.
    val asked by ConnectOpen.chat.collectAsState()
    LaunchedEffect(asked) {
        val id = asked ?: return@LaunchedEffect
        val there = kotlinx.coroutines.withTimeoutOrNull(12_000) { store.chats.first { l -> l.any { it.id == id } } } != null
        if (there) { tab = XcTab.Chats; openChat = id }
        if (ConnectOpen.chat.value == id) ConnectOpen.chat.value = null
    }
    val bottomPad = 110.dp
    val call by XcCalls.state.collectAsState()
    val inCall = call?.phase?.over == false
    var wide by remember { mutableStateOf(androidx.compose.ui.unit.IntSize(1080, 2200)) }
    fun shut() { if (look) XcFly.back(openChat.orEmpty(), 0.94f, wide.width.toFloat(), wide.height.toFloat()); openChat = null }
    androidx.activity.compose.BackHandler(archived && openChat == null && tab == XcTab.Chats && !picking) { archived = false }
    androidx.activity.compose.BackHandler(picking) { picking = false }
    androidx.activity.compose.BackHandler(!picking && openChat == null && tab != XcTab.Chats) { tab = XcTab.Chats }
    CompositionLocalProvider(LocalSurfPanels provides (panels ?: LocalSurfPanels.current)) { XcType {
    Box(Modifier.fillMaxSize().onGloballyPositioned { wide = it.size }) {
    Column(Modifier.fillMaxSize().background(XcColors.Bg)) {
        // A call is on (in its small window or behind): one tap brings it back.
        androidx.compose.animation.AnimatedVisibility(inCall) {
            Row(
                Modifier.fillMaxWidth().background(XcColors.Accent2).clickable { XcCalls.show(ctx) }.statusBarsPadding().padding(vertical = 9.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Call, null, Modifier.size(16.dp), tint = Color.White)
                Text("  Tap to return to the call", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().then(if (inCall) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)) {
            // The chat slides over the list and goes back the same way, under the finger (XcSlide.kt).
            // Tablet look (lying): the list (360 dp) and the chat side by side, always both.
            val twoPanes = SurfWide.rail()
            val listPart: @Composable () -> Unit = {
                Box(Modifier.fillMaxSize().background(XcColors.Bg)) {
                    AnimatedContent(tab, Modifier.fillMaxSize().then(if (look && tab == XcTab.Chats) Modifier else Modifier.statusBarsPadding()), transitionSpec = {
                        val d = if (targetState.ordinal > initialState.ordinal) 1 else -1
                        val move = spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 0.95f, stiffness = 420f)
                        (slideInHorizontally(move) { d * it / 3 } + fadeIn(tween(200))) togetherWith (slideOutHorizontally(move) { -d * it / 3 } + fadeOut(tween(140)))
                    }, label = "xcTab") { t ->
                        when (t) {
                            XcTab.Chats -> if (look) AnimatedContent(archived, Modifier.fillMaxSize(), transitionSpec = { val d = if (targetState) 1 else -1; val m = surfSpring<androidx.compose.ui.unit.IntOffset>(0.44f, 0.92f); (slideInHorizontally(m) { d * it } + fadeIn(tween(160))) togetherWith (slideOutHorizontally(m) { -d * it / 3 } + fadeOut(tween(160))) }, label = "xcStored") { a ->
                                SurfChats(store, query, { query = it }, filter, { filter = it }, a, { archived = it }, if (a) androidx.compose.foundation.lazy.rememberLazyListState() else chatsAt, onExit, { picking = true }, { tab = XcTab.Calls }, { tab = XcTab.Rooms }, { tab = XcTab.You }) { openChat = it }
                            } else Column(Modifier.fillMaxSize()) {
                                TopBar("Chats", brand = true, onBack = onExit) {
                                    Box {
                                        Box(Modifier.surfSource(panels, "xcMenu")) { RoundIcon(Icons.Filled.MoreVert, "More") {
                                            if (panels == null) menu = true
                                            else panels.show("xcMenu", 212.dp) { SurfMenu(Triple(Icons.Outlined.ChatBubbleOutline, "New chat") { picking = true }, Triple(Icons.Outlined.Call, "New call") { tab = XcTab.Calls }, Triple(Icons.Outlined.Person, "Settings") { tab = XcTab.You }, panels = panels) }
                                        } }
                                        androidx.compose.material3.DropdownMenu(menu, { menu = false }, Modifier.background(XcColors.Card)) {
                                            @Composable fun row(label: String, icon: ImageVector, act: () -> Unit) = androidx.compose.material3.DropdownMenuItem(
                                                text = { Text(label, color = Color.White) }, leadingIcon = { Icon(icon, null, tint = Color.White) }, onClick = { menu = false; act() })
                                            row("New chat", Icons.Outlined.ChatBubbleOutline) { picking = true }
                                            row("New call", Icons.Outlined.Call) { tab = XcTab.Calls }
                                            row("Settings", Icons.Outlined.Person) { tab = XcTab.You }
                                        }
                                    }
                                }
                                XcFriendAsks()
                                XcChatList(store, query, { query = it }, filter, { filter = it }, bottomPad) { openChat = it }
                            }
                            XcTab.Calls -> CallsTab(store, bottomPad, onNew = {}, onCall)
                            XcTab.Rooms -> rooms()
                            XcTab.You -> you()
                        }
                    }
                    androidx.compose.animation.AnimatedVisibility(tab == XcTab.Chats && !look, Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 20.dp, bottom = 96.dp),
                        enter = androidx.compose.animation.scaleIn(spring(dampingRatio = 0.6f, stiffness = 500f)) + fadeIn(), exit = androidx.compose.animation.scaleOut(tween(140)) + fadeOut(tween(140))) {
                        Box(Modifier.surfSource(panels, "xcNew").size(56.dp).clip(RoundedCornerShape(18.dp)).background(XcColors.Accent).clickable {
                            if (panels == null) picking = true
                            else panels.show("xcNew", 212.dp) { SurfMenu(Triple(Icons.Outlined.ChatBubbleOutline, "New chat") { picking = true }, Triple(Icons.Outlined.Call, "New call") { tab = XcTab.Calls }, Triple(Icons.Outlined.Groups, "New room") { tab = XcTab.Rooms }, panels = panels) }
                        }, Alignment.Center) {
                            Icon(Icons.Filled.Add, "New chat", tint = XcColors.OnAccent)
                        }
                    }
                    if (surf) SurfPublish("xconnect", tab.ordinal, hidden = openChat != null || picking) { tab = XcTab.values()[it] }
                    else TabBar(tab, Modifier.align(Alignment.BottomCenter)) { tab = it }
                }
            }
            if (twoPanes) Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(360.dp).fillMaxHeight()) { listPart() }
                Box(Modifier.weight(1f).fillMaxHeight().background(XcColors.Bg)) {
                    val id = openChat
                    if (id != null) key(id) { XcChatScreen(store, id) { shut() } }
                    else Text("Pick a chat", Modifier.align(Alignment.Center), fontSize = 16.sp, color = Color(0x99FFFFFF))
                }
            }
            else XcPages(openChat, ::shut, Modifier.fillMaxSize(), grow = look, x = page, base = listPart) { id -> XcChatScreen(store, id) { shut() } }
            if (look) XcFlying()
            if (picking) pickNew { id -> picking = false; if (id != null) openChat = id }
            XcToastHost()
        }
    }
    XcDragged()
    XcNameGate()
    if (panels === own) SurfPanelHost(own)
    }
    } }
}

/** The floating bar: the red shape glides to the tab you pick. */
@Composable
private fun TabBar(tab: XcTab, modifier: Modifier, onTab: (XcTab) -> Unit) {
    val tabs = XcTab.values()
    BoxWithConstraints(
        modifier.navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 16.dp).fillMaxWidth().height(62.dp)
            .clip(RoundedCornerShape(31.dp)).background(Color(0xF512151C)).border(1.dp, XcColors.Line, RoundedCornerShape(31.dp)).padding(5.dp),
    ) {
        val w = maxWidth / tabs.size
        val at = androidx.compose.animation.core.animateFloatAsState(tab.ordinal.toFloat(), spring(dampingRatio = 0.72f, stiffness = 420f), label = "xcTabAt")
        Box(Modifier.width(w).fillMaxHeight().graphicsLayer { translationX = at.value * w.toPx() }.clip(RoundedCornerShape(26.dp)).background(Color(0x33E8323F)))
        Row(Modifier.fillMaxSize()) {
            tabs.forEach { t ->
                val on = t == tab
                val c by androidx.compose.animation.animateColorAsState(if (on) Color(0xFFFF5A66) else XcColors.Sub, tween(200), label = "xcTabColour")
                Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(26.dp)).clickable { onTab(t) }, Arrangement.Center, Alignment.CenterHorizontally) {
                    Icon(t.icon, null, Modifier.size(22.dp), tint = c)
                    Text(t.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c)
                }
            }
        }
    }
}

@Composable
internal fun TopBar(title: String, brand: Boolean, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = if (XcSurf.look) 20.dp else 16.dp, end = 16.dp, top = 12.dp, bottom = if (XcSurf.look) 14.dp else 8.dp).then(if (XcSurf.look) Modifier.heightIn(min = 46.dp) else Modifier), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) { RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back to ${Brand.NAME}", onBack); Spacer(Modifier.width(10.dp)) }
        if (brand) XcBrand(26.sp) else Text(title, Modifier.weight(1f), fontSize = if (XcSurf.look) 31.sp else 26.sp, fontWeight = if (XcSurf.look) FontWeight.Bold else FontWeight.Black, letterSpacing = if (XcSurf.look) (-1).sp else (-0.5).sp)
        if (brand) Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), content = actions)
    }
}

/** "Xconnect". 0.9.45: three quick taps on it open the private space; a chat dropped on it moves there. Nothing hints at it. */
@Composable
internal fun XcBrand(size: androidx.compose.ui.unit.TextUnit) {
    val ctx = LocalContext.current; val look = XcSurf.look
    val drop = androidx.compose.animation.core.animateFloatAsState(if (XcDrop.over) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 420f), label = "drop")
    Row(Modifier.graphicsLayer { val z = 1f + 0.16f * drop.value; scaleX = z; scaleY = z }.onGloballyPositioned { XcDrop.title = it.boundsInRoot() }
        .pointerInput(Unit) { var n = 0; var t = 0L; detectTapGestures { val now = System.currentTimeMillis(); n = if (now - t < 500) n + 1 else 1; t = now; if (n == 3) { n = 0; ctx.startActivity(Intent(ctx, XcPrivateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } }) {
        val w = if (look) FontWeight.Bold else FontWeight.Black; val l = if (look) (-1).sp else (-0.5).sp
        Text("X", fontSize = size, fontWeight = FontWeight.Black, color = BrandRed, letterSpacing = l)
        Text("connect", fontSize = size, fontWeight = w, color = Color.White, letterSpacing = l)
    }
}

@Composable
internal fun RoundIcon(icon: ImageVector, desc: String, onClick: () -> Unit) {
    if (XcSurf.look) { XcGlassIcon(icon, desc, onClick = onClick); return }
    Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x0FFFFFFF)).clickable(onClick = onClick), Alignment.Center) {
        Icon(icon, desc, Modifier.size(21.dp), tint = Color.White)
    }
}

@Composable
internal fun Avatar(name: String, color: Color, online: Boolean, size: Dp = 50.dp, uid: String = "") {
    Box(Modifier.size(size)) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(color), Alignment.Center) {
            Text(name.take(1), fontWeight = FontWeight.ExtraBold, color = Color(0xFF0B0D11), fontSize = (size.value * 0.36f).sp)
            XcFace(uid)
        }
        if (online) Box(Modifier.align(Alignment.BottomEnd).padding(1.dp).size(12.dp).clip(CircleShape).background(XcColors.Bg).padding(2.dp).clip(CircleShape).background(XcColors.Accent))
    }
}

@Composable
private fun CallsTab(store: com.example.streamnest.xconnect.XcStore, bottomPad: Dp, onNew: () -> Unit, onCall: (com.example.streamnest.xconnect.XcCall) -> Unit) {
    // 0.9.37 (Xconnect calls v1): the real call history (incoming, outgoing, missed, length); the made-up calls are gone.
    // Off (StreamX): the old list, as before.
    val ctx = LocalContext.current
    val all by XcCalls.history.collectAsState()
    val real = remember(all) { all.filter { !XcPriv.hiddenPeer(it.peer) } }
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
        if (XcSurf.look) {
            SurfCallFaces(calls) { again(it) }
            XcChips(listOf("" to "Recent", "m" to "Missed ${calls.count { it.missed }.takeIf { it > 0 } ?: ""}".trim()), if (missedOnly) "m" else "") { missedOnly = it == "m" }
        } else Row(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                Row((if (XcSurf.look) Modifier.fillMaxWidth().xcPress { again(c) } else Modifier.fillMaxWidth().clickable { again(c) }).padding(horizontal = if (XcSurf.look) 20.dp else 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(c.name, Color(c.color), false, uid = c.peer)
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
        (friends + iSee.filter { p -> seeMe.any { it.uid == p.uid } }).distinctBy { it.uid }.filter { it.uid != Social.me && !XcPriv.hiddenPeer(it.uid) }.sortedBy { it.name.lowercase() }
    }
    XcSheet(open, onClose) {
        Text("New call", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
        Text("Calls are encrypted between the phones. Your friend's phone rings while ${Brand.NAME} is open on it.", fontSize = 12.sp, color = XcColors.Sub)
        Spacer(Modifier.height(8.dp))
        if (people.isEmpty()) Text("No friends yet. People you watch together with become your friends.", Modifier.padding(vertical = 18.dp), color = XcColors.Sub, fontSize = 14.sp)
        LazyColumn {
            items(people, key = { it.uid }) { p ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(p.name.ifBlank { "Friend" }, Color(connectColor(p.uid)), false, 44.dp, p.uid)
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

/** 0.9.45: a chat held and dragged. On the title it goes into the private space (XcPriv); anywhere else nothing happens. */
internal object XcDrop {
    var id by mutableStateOf<String?>(null); private set
    var at by mutableStateOf(Offset.Zero); private set
    var over by mutableStateOf(false); private set
    var eaten by mutableStateOf(false); private set
    var title = androidx.compose.ui.geometry.Rect.Zero
    var name = ""; private set
    var color = 0L; private set
    var uid = ""; private set
    fun start(i: String, n: String, c: Long, u: String) { eaten = false; name = n; color = c; uid = u; id = i }
    fun move(p: Offset, onOver: () -> Unit) { at = p; val o = !title.isEmpty && title.inflate(70f).contains(p); if (o && !over) onOver(); over = o }
    fun end() { if (over) eaten = true else clear() }
    fun clear() { id = null; over = false; eaten = false }
}

/** The chat under the finger; let go on the title and it shrinks into it. */
@Composable
private fun XcDragged() {
    val id = XcDrop.id ?: return
    val ctx = LocalContext.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    val eat = remember(id) { Animatable(0f) }
    LaunchedEffect(id, XcDrop.eaten) {
        if (!XcDrop.eaten) return@LaunchedEffect
        eat.animateTo(1f, tween(260, easing = CubicBezierEasing(0.5f, 0f, 0.8f, 0.3f)))
        XcPriv.hide(ctx, id, true); XcDrop.clear()
        // The first time there is no code yet: it's chosen now, or the chat couldn't be reached.
        if (!XcPriv.hasCode(ctx)) ctx.startActivity(Intent(ctx, XcPrivateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.boundsInRoot().topLeft }) {
        Row(Modifier.graphicsLayer {
            val p = XcDrop.at - origin; val e = eat.value; val end = XcDrop.title.center - origin
            translationX = (p.x + (end.x - p.x) * e) - size.width / 2; translationY = (p.y + (end.y - p.y) * e) - size.height * (0.5f + 0.35f * (1f - e))
            val z = (if (XcDrop.over) 0.86f else 1.03f) * (1f - 0.94f * e); scaleX = z; scaleY = z; alpha = 1f - 0.8f * e
        }.clip(RoundedCornerShape(24.dp)).background(Color(0xF22A232C)).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(XcDrop.name, Color(XcDrop.color), false, 42.dp, XcDrop.uid)
            Text(XcDrop.name, Modifier.padding(start = 12.dp, end = 8.dp).widthIn(max = 180.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Friend requests, answered right in Xconnect. */
@Composable
internal fun XcFriendAsks() {
    val asks by Social.pending.collectAsState()
    asks.filter { it.second.t == "freq" }.take(3).forEach { (id, m) ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).clip(RoundedCornerShape(20.dp)).background(Color(0x1FE8323F)).padding(start = 12.dp, end = 8.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(m.fromName.ifBlank { "Friend" }, Color(connectColor(m.from)), false, 40.dp)
            Text("${m.fromName.ifBlank { "Someone" }} wants to be friends", Modifier.weight(1f).padding(horizontal = 11.dp), fontSize = 15.sp, color = Color.White, maxLines = 2)
            Text("Accept", Modifier.clip(CircleShape).background(XcColors.Accent).clickable { Social.answer(id, m, true) }.padding(horizontal = 15.dp, vertical = 10.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("No", Modifier.clip(CircleShape).clickable { Social.answer(id, m, false) }.padding(horizontal = 12.dp, vertical = 10.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = XcColors.Sub)
        }
    }
}
