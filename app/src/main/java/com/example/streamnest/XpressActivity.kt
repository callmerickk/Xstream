package com.example.streamnest

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Xpress: YouTube videos in their own app inside Xstream (own icon, task and opening, like Music and Xconnect).
 * First test version: opening, Home, Shorts, Subscriptions, search, channels, playlists and the player.
 * FragmentActivity, so a locked profile can be opened with a fingerprint.
 */
class XpressActivity : androidx.fragment.app.FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Feature.xpress) { finish(); return }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        XcImages.init(this)
        ProfileLock.init(this)
        ActLog.add("APP", "Xpress opened")
        setContent {
            StreamNestTheme {
                // The emulator check has no account to sign in with. BuildConfig.SMOKE is false in every APK people get.
                if (BuildConfig.SMOKE) Content(gate = false) else AccessLocked { Content(gate = true) }
            }
        }
    }

    override fun onPictureInPictureModeChanged(on: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(on, newConfig)
        XpressPip.on.value = on
    }

    @androidx.compose.runtime.Composable
    private fun Content(gate: Boolean) {
        var opened by rememberSaveable { mutableStateOf(false) }
        var picked by rememberSaveable { mutableStateOf(!gate && !(BuildConfig.SMOKE && intent.getBooleanExtra("pick", false))) }   // "pick": the emulator check looks at the profile page too
        var switching by rememberSaveable { mutableStateOf(false) }
        var start by androidx.compose.runtime.remember { mutableStateOf<XpItem?>(null) }
        Box(Modifier.fillMaxSize().background(XpBg)) {
            when {
                !opened -> XpressOpening { opened = true }
                !picked -> {
                    // Xstream's own profile page. The choice is remembered for Xpress alone: Xstream keeps its own last profile.
                    val vm = viewModel<AppViewModel>()
                    val before = androidx.compose.runtime.remember { vm.texts.value["lastProfile"] }
                    fun done(id: String?) { if (id != null) XpressProfile.save(this@XpressActivity, id); if (!before.isNullOrEmpty() && before != id) vm.setText("lastProfile", before) }
                    var ready by androidx.compose.runtime.remember { mutableStateOf(false) }
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        val id = XpressProfile.last(this@XpressActivity)
                        // Right after opening: the same profile as last time, without asking. A locked one still asks for its PIN on the page.
                        val p = if (switching) null else vm.profiles.value.firstOrNull { it.id == id }?.takeIf { !ProfileLock.hasPin(it.id) }
                        if (p != null) { vm.selectProfile(p); done(p.id); picked = true } else ready = true
                    }
                    if (ready) HorizonWhoIsWatching(vm, active = true, onPicked = { done(vm.current.value?.id); switching = false; picked = true }, onPlay = {}, onOpen = {}, xpress = true, onVideo = { start = it })
                }
                !gate -> WithBar(viewModel<AppViewModel>()) { XpressApp("smoke", "Test", null) { finish() } }
                else -> {
                    val vm = viewModel<AppViewModel>()
                    val p by vm.current.collectAsStateWithLifecycle()
                    WithBar(vm) { XpressApp(p?.id ?: XpressProfile.last(this@XpressActivity) ?: "p1", p?.name ?: "You", vm, start = start, onStarted = { start = null }, onSwitch = { switching = true; picked = false }) { finish() } }
                }
            }
            ProfileLockDialog()
            SnackHost()
        }
    }
}

/**
 * Surf UI's bar in the Xpress app too: Xpress' own tabs beside the round X. The X brings Xstream's tabs back in the same bar;
 * tapping one of them opens Xstream there.
 */
@androidx.compose.runtime.Composable
private fun WithBar(vm: AppViewModel, content: @androidx.compose.runtime.Composable () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val texts by vm.texts.collectAsStateWithLifecycle()
    var away by androidx.compose.runtime.remember { mutableStateOf(false) }
    val hide = androidx.compose.animation.core.animateFloatAsState(if (away) 1f else 0f, surfSpring(0.40f), label = "barAway")
    // Scrolling down puts the bar away, scrolling up brings it back, as in Xstream.
    val watch = androidx.compose.runtime.remember { object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
        var sum = 0f
        override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
            val dy = if (available.y > 0f) consumed.y + available.y else consumed.y
            if (dy != 0f && SurfChrome.sections["xpress"]?.on != 1) {   // swiping through Shorts leaves the bar alone
                sum = if ((sum < 0f && dy > 0f) || (sum > 0f && dy < 0f)) dy else sum + dy
                if (sum < -60f && !away) { away = true; sum = 0f } else if (sum > 40f && away) { away = false; sum = 0f }
            }
            return androidx.compose.ui.geometry.Offset.Zero
        }
    } }
    val on = SurfChrome.sections["xpress"]?.on
    androidx.compose.runtime.LaunchedEffect(on) { away = false }
    val glass = rememberBackdrop()
    val pip by XpressPip.on.collectAsStateWithLifecycle()
    androidx.compose.runtime.CompositionLocalProvider(LocalSurf provides true, LocalLiquidBackdrop provides glass) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().backdropSource(glass).nestedScroll(watch)) { content() }
            if (!pip) SurfBar(vm, Surf.XPRESS, hide, onTab = { t -> if (t != Surf.XPRESS) OpenTab.go(ctx, t, Surf.on(texts)) }, modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
        }
    }
}

/** A tab of Xstream asked for from another of its apps; Xstream's main screen picks it up. */
object OpenTab {
    val want = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
    fun go(ctx: android.content.Context, tab: Int, surf: Boolean) {
        val new = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
        runCatching {
            // Music and Xconnect are tabs only in Surf UI; with another theme they open as their own apps.
            if (!surf && tab == Surf.MUSIC) ctx.startActivity(android.content.Intent(ctx, MusicActivity::class.java).setAction(android.content.Intent.ACTION_VIEW).addFlags(new).putExtra("musicHome", true).putExtra("skipIntro", true))
            else if (!surf && tab == 4) ctx.startActivity(XconnectSetup.intent(ctx))
            else { want.value = tab; ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java).setAction(android.content.Intent.ACTION_MAIN).addFlags(new)) }
        }.onFailure { ActLog.add("APP", "tab $tab didn't open: ${it.message}") }
    }
}

/** The profile Xpress opened last, on this phone. */
object XpressProfile {
    private fun prefs(ctx: android.content.Context) = ctx.getSharedPreferences("xpress", android.content.Context.MODE_PRIVATE)
    fun last(ctx: android.content.Context): String? = prefs(ctx).getString("profile", null)
    fun save(ctx: android.content.Context, id: String) { prefs(ctx).edit().putString("profile", id).apply() }
}

/** Whether the system's small window shows Xpress now. */
object XpressPip { val on = kotlinx.coroutines.flow.MutableStateFlow(false) }

/** The ways into Xpress from Xstream: the Library tile and "Xpress" when the Xstream icon is held. */
object XpressSetup {
    private fun intent(ctx: android.content.Context) = android.content.Intent(ctx, XpressActivity::class.java)
        .setAction(android.content.Intent.ACTION_MAIN).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)

    fun open(ctx: android.content.Context) { runCatching { ctx.startActivity(intent(ctx)) }.onFailure { ActLog.add("APP", "Xpress didn't open: ${it.message}") } }

    /** Called from MainActivity at start. */
    fun apply(ctx: android.content.Context) {
        if (!Feature.xpress) return
        runCatching {
            androidx.core.content.pm.ShortcutManagerCompat.pushDynamicShortcut(ctx, androidx.core.content.pm.ShortcutInfoCompat.Builder(ctx, "xpress")
                .setShortLabel("Xpress").setLongLabel("Xpress")
                .setIcon(androidx.core.graphics.drawable.IconCompat.createWithResource(ctx, R.mipmap.ic_xpress))
                .setIntent(intent(ctx)).build())
        }
    }
}
