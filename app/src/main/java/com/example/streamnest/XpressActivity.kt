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
                !gate -> XpressApp("smoke", "Test", null) { finish() }
                else -> {
                    val vm = viewModel<AppViewModel>()
                    val p by vm.current.collectAsStateWithLifecycle()
                    XpressApp(p?.id ?: XpressProfile.last(this@XpressActivity) ?: "p1", p?.name ?: "You", vm, start = start, onStarted = { start = null }, onSwitch = { switching = true; picked = false }) { finish() }
                }
            }
            ProfileLockDialog()
            SnackHost()
        }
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
