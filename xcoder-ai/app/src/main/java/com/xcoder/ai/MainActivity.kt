package com.xcoder.ai

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Store.init(this)
        setContent { App(this) }
    }

    /** Fingerprint first; the PIN is the backup (and the only way when the phone has no fingerprint). */
    fun fingerprint(onOk: () -> Unit, onUsePin: () -> Unit) {
        val can = BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
        if (can != BiometricManager.BIOMETRIC_SUCCESS) { onUsePin(); return }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
            override fun onAuthenticationError(code: Int, msg: CharSequence) = onUsePin()
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Developer settings")
            .setSubtitle("Use your fingerprint").setNegativeButtonText("Use PIN")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK).build())
    }
}

enum class Tab(val label: String, val icon: ImageVector) { Chat("Chat", Icons.AutoMirrored.Outlined.Chat), Dash("Dashboard", Icons.Outlined.Speed), Keys("Keys", Icons.Outlined.Key), Server("Server", Icons.Outlined.Dns) }

@Composable
fun App(act: MainActivity) {
    var logged by remember { mutableStateOf(Store.loggedIn) }
    var tab by rememberSaveable { mutableStateOf(Tab.Chat) }
    val sheet = remember { mutableStateOf<(@Composable () -> Unit)?>(null) }
    Box(Modifier.fillMaxSize().background(X.Void)) {
        Room()
        if (!logged) { LoginScreen { logged = true }; return@Box }
        Box(Modifier.fillMaxSize().statusBarsPadding()) {
            Crossfade(tab, animationSpec = tween(350), label = "tab") { t ->
                when (t) {
                    Tab.Chat -> ChatScreen(sheet)
                    Tab.Dash -> DashScreen()
                    Tab.Keys -> KeysScreen()
                    Tab.Server -> ServerScreen(act, sheet)
                }
            }
        }
        // Sheet (models, server parts, developer settings): a glass card above the dock.
        val content = sheet.value
        if (content != null) Box(Modifier.fillMaxSize().background(Color(0x66000000))
            .clickable(remember { MutableInteractionSource() }, null) { sheet.value = null })
        AnimatedVisibility(content != null, Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(420)) { it } + fadeIn(), exit = slideOutVertically(tween(300)) { it } + fadeOut()) {
            Column(Modifier.navigationBarsPadding().padding(start = 10.dp, end = 10.dp, bottom = 84.dp).fillMaxWidth()
                .glass(RoundedCornerShape(28.dp), lifted = true).clickable(remember { MutableInteractionSource() }, null) { }
                .padding(16.dp)) {
                Box(Modifier.align(Alignment.CenterHorizontally).size(42.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x4DFFFFFF))
                    .clickable { sheet.value = null })
                Spacer(Modifier.height(12.dp))
                content?.invoke()
            }
        }
        Dock(tab, Modifier.align(Alignment.BottomCenter)) { tab = it; sheet.value = null }
    }
}

@Composable
fun Dock(tab: Tab, modifier: Modifier, onTab: (Tab) -> Unit) {
    Row(modifier.navigationBarsPadding().imePadding().padding(start = 14.dp, end = 14.dp, bottom = 14.dp).fillMaxWidth()
        .glass(RoundedCornerShape(50), lifted = true).padding(6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Tab.entries.forEach { t ->
            val on = t == tab
            Column(Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(50)).background(if (on) Color(0x21FFFFFF) else Color.Transparent)
                .press().clickable { onTab(t) }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(t.icon, t.label, Modifier.size(22.dp), tint = if (on) X.Glow else X.Sub)
                Text(t.label, color = if (on) Color.White else X.Sub, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
