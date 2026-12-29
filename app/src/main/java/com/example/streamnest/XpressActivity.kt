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

    @androidx.compose.runtime.Composable
    private fun Content(gate: Boolean) {
        var opened by rememberSaveable { mutableStateOf(false) }
        var picked by rememberSaveable { mutableStateOf(!gate) }
        Box(Modifier.fillMaxSize().background(XpBg)) {
            when {
                !opened -> XpressOpening { opened = true }
                !picked -> WhoIsWatchingScreen(viewModel<AppViewModel>()) { picked = true }
                !gate -> XpressApp("smoke", "Test", null) { finish() }
                else -> {
                    val vm = viewModel<AppViewModel>()
                    val p by vm.current.collectAsStateWithLifecycle()
                    XpressApp(p?.id ?: "p1", p?.name ?: "You", vm) { finish() }
                }
            }
            ProfileLockDialog()
            SnackHost()
        }
    }
}
