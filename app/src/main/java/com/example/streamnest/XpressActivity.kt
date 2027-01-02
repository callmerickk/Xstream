package com.example.streamnest

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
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
        requestedOrientation = SurfWide.upright(this)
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

    override fun onUserLeaveHint() { super.onUserLeaveHint(); XpressPip.leave(this) }

    override fun onPictureInPictureModeChanged(on: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(on, newConfig)
        XpressPip.on.value = on
    }

    @androidx.compose.runtime.Composable
    private fun Content(gate: Boolean) {
        var opened by rememberSaveable { mutableStateOf(false) }
        var under by rememberSaveable { mutableStateOf(false) }
        var picked by rememberSaveable { mutableStateOf(!gate && !(BuildConfig.SMOKE && intent.getBooleanExtra("pick", false))) }   // "pick": the emulator check looks at the profile page too
        var switching by rememberSaveable { mutableStateOf(false) }
        var start by androidx.compose.runtime.remember { mutableStateOf<XpItem?>(null) }
        Box(Modifier.fillMaxSize().background(XpBg)) {
            when {
                !opened && !under -> {}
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
                        if (p != null) { vm.selectProfile(p); done(p.id); if (BuildConfig.SMOKE) vm.setText("liquid", "surf"); picked = true } else ready = true
                    }
                    if (ready) HorizonWhoIsWatching(vm, active = opened, onPicked = { done(vm.current.value?.id); switching = false; picked = true }, onPlay = {}, onOpen = {}, xpress = true, onVideo = { start = it })
                }
                !gate -> WithBar(viewModel<AppViewModel>(), Surf.XPRESS, "xpress") { XpressApp("smoke", "Test", null) { finish() } }
                else -> {
                    val vm = viewModel<AppViewModel>()
                    val p by vm.current.collectAsStateWithLifecycle()
                    WithBar(vm, Surf.XPRESS, "xpress") { XpressApp(p?.id ?: XpressProfile.last(this@XpressActivity) ?: "p1", p?.name ?: "You", vm, start = start, onStarted = { start = null }, onSwitch = { switching = true; picked = false }) { finish() } }
                }
            }
            if (!opened) XpressOpening({ under = true }) { opened = true }
            if (opened) ProfileLockDialog()
            SnackHost()
        }
    }
}

/**
 * Surf UI's bar around an app of its own (Xpress, Music, Xconnect): that app's tabs beside the round X. The X brings Xstream's
 * tabs back in the same bar; tapping one goes on in Xstream with the same profile, without asking who is watching.
 * [tab]: the app's place in the bar, [key]: its name there.
 */
@androidx.compose.runtime.Composable
internal fun WithBar(vm: AppViewModel, tab: Int, key: String, content: @androidx.compose.runtime.Composable () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val texts by vm.texts.collectAsStateWithLifecycle()
    var away by androidx.compose.runtime.remember { mutableStateOf(false) }
    val hide = androidx.compose.animation.core.animateFloatAsState(if (away) 1f else 0f, surfSpring(0.40f), label = "barAway")
    // Scrolling down puts the bar away, scrolling up brings it back, as in Xstream.
    val watch = androidx.compose.runtime.remember { object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
        var sum = 0f
        override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
            val dy = if (available.y > 0f) consumed.y + available.y else consumed.y
            if (dy != 0f && SurfChrome.sections[key]?.hidden != true && !(key == "xpress" && SurfChrome.sections[key]?.on == 1)) {   // swiping through Shorts leaves the bar alone
                sum = if ((sum < 0f && dy > 0f) || (sum > 0f && dy < 0f)) dy else sum + dy
                if (sum < -60f && !away) { away = true; sum = 0f } else if (sum > 40f && away) { away = false; sum = 0f }
            }
            return androidx.compose.ui.geometry.Offset.Zero
        }
    } }
    val on = SurfChrome.sections[key]?.on
    androidx.compose.runtime.LaunchedEffect(on) { away = false }
    val glass = rememberBackdrop()
    val panels = androidx.compose.runtime.remember { SurfPanels() }
    val pip by XpressPip.on.collectAsStateWithLifecycle()
    androidx.compose.runtime.CompositionLocalProvider(LocalSurf provides true, LocalLiquidBackdrop provides glass, LocalSurfPanels provides panels, LocalBarSpace provides (if (key == "music") 96.dp else 0.dp)) {
        Box(Modifier.fillMaxSize()) {
            val rail = SurfWide.rail() && !pip
            Box(Modifier.fillMaxSize().backdropSource(glass).nestedScroll(watch).then(if (rail) Modifier.padding(start = SurfWide.RAIL_SPACE) else Modifier)) { content() }
            // Tablet look (lying): the bar stands at the left here too, and the section's tabs sit at the bottom.
            if (rail) {
                SurfRail(vm, tab, hide, onTab = { t -> if (t != tab) OpenTab.go(ctx, t, Surf.on(texts), vm.current.value?.id) }, modifier = Modifier.align(androidx.compose.ui.Alignment.CenterStart))
                SurfWideSectionTabs(tab, Modifier.align(androidx.compose.ui.Alignment.BottomStart).padding(start = SurfWide.RAIL_SPACE + 16.dp, bottom = 20.dp))
                SurfWideMini(tab, Modifier.align(androidx.compose.ui.Alignment.BottomEnd))
            }
            else if (!pip) SurfBar(vm, tab, hide, onTab = { t -> if (t != tab) OpenTab.go(ctx, t, Surf.on(texts), vm.current.value?.id) }, modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
            SurfPanelHost(panels)
        }
    }
}

/** A tab of Xstream asked for from one of its other apps, with the profile open there; Xstream's main screen picks it up. */
object OpenTab {
    /** [tab] -1 = only the profile. */
    class Want(val tab: Int, val profile: String?)
    val want = kotlinx.coroutines.flow.MutableStateFlow<Want?>(null)
    /** Xstream was reached this way in this run (the emulator check looks at the page behind the sign-in then). */
    var came = false; private set

    /** Who is watching is known: Xstream opens with that profile (it was unlocked where the person comes from). */
    fun arrive(vm: AppViewModel): Int? {
        val w = want.value ?: return null
        want.value = null
        if (w.profile != null && vm.current.value?.id != w.profile) vm.profiles.value.firstOrNull { it.id == w.profile }?.let(vm::selectProfile)
        if (vm.current.value == null) return null
        StartupState.splashShown = true
        ActLog.add("APP", "came over from another app · tab ${w.tab} · same profile")
        return w.tab
    }
    fun carry(profile: String?) { if (profile != null) { want.value = Want(-1, profile); came = true } }

    fun go(ctx: android.content.Context, tab: Int, surf: Boolean, profile: String?) {
        val new = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
        val fade = android.app.ActivityOptions.makeCustomAnimation(ctx, android.R.anim.fade_in, android.R.anim.fade_out).toBundle()
        val act = generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()
        runCatching {
            // Music and Xconnect are tabs only in Surf UI; with another theme they open as their own apps.
            if (!surf && tab == Surf.MUSIC) ctx.startActivity(android.content.Intent(ctx, MusicActivity::class.java).setAction(android.content.Intent.ACTION_VIEW).addFlags(new).putExtra("musicHome", true).putExtra("skipIntro", true).putExtra("profileId", profile), fade)
            else if (!surf && tab == 4) ctx.startActivity(XconnectSetup.intent(ctx), fade)
            else {
                want.value = Want(tab, profile); came = true
                XpressPip.prepare(act, false, 1.78f, null)   // moving on inside the family isn't leaving
                ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java).setAction(android.content.Intent.ACTION_MAIN).addFlags(new), fade)
                // From here Xstream holds every tab, this one too: the app it came from isn't kept a second time behind it.
                if (surf) act?.window?.decorView?.postDelayed({ if (!act.isFinishing) act.finishAndRemoveTask() }, 1_500)
            }
        }.onFailure { want.value = null; ActLog.add("APP", "tab $tab didn't open: ${it.message}") }
    }
}

/** The profile Xpress opened last, on this phone. */
object XpressProfile {
    private fun prefs(ctx: android.content.Context) = ctx.getSharedPreferences("xpress", android.content.Context.MODE_PRIVATE)
    fun last(ctx: android.content.Context): String? = prefs(ctx).getString("profile", null)
    fun save(ctx: android.content.Context, id: String) { prefs(ctx).edit().putString("profile", id).apply() }
}

/** The ways into Xpress from Xstream: the Library tile and "Xpress" when the Xstream icon is held. */
object XpressSetup {
    private fun intent(ctx: android.content.Context) = android.content.Intent(ctx, XpressActivity::class.java)
        .setAction(android.content.Intent.ACTION_MAIN).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)

    fun open(ctx: android.content.Context) { runCatching { ctx.startActivity(intent(ctx)) }.onFailure { ActLog.add("APP", "Xpress didn't open: ${it.message}") } }

    /** Called from MainActivity at start. */
    fun apply(ctx: android.content.Context) {
        if (!Feature.xpress) return
        runCatching {
            FamilyIcons.publish(ctx, androidx.core.content.pm.ShortcutInfoCompat.Builder(ctx, "xpress")
                .setShortLabel("Xpress").setLongLabel("Xpress").setIntent(intent(ctx)), FamApp.XPRESS)
        }
    }
}
