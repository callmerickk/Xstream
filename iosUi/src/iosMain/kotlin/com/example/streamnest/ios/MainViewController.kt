package com.example.streamnest.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.ComposeUIViewController
import com.example.streamnest.Addon
import com.example.streamnest.Manifest
import kotlinx.serialization.json.Json
import platform.UIKit.UIViewController

/** Called from Swift (iosApp/Sources/XstreamApp.swift): the whole iPhone app is this one Compose screen for now. */
fun MainViewController(): UIViewController = ComposeUIViewController { XstreamIosApp() }

private val XRed = Color(0xFFE50914)

@Composable
fun XstreamIosApp() {
    MaterialTheme(colorScheme = darkColorScheme(primary = XRed, background = Color.Black, surface = Color.Black)) {
        Column(
            Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("X", color = XRed, fontSize = 96.sp, fontWeight = FontWeight.Black)
            Text("Xstream", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            Text("iPhone preview: shared code check", color = Color.Gray, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            Text(sharedCheck(), color = Color.White, fontSize = 14.sp)
        }
    }
}

/** Reads a sample addon with the same Models.kt the Android app uses, to prove the shared module runs on iPhone. */
private fun sharedCheck(): String = runCatching {
    val m = Json { ignoreUnknownKeys = true }.decodeFromString(
        Manifest.serializer(),
        """{"id":"sample","name":"Sample addon","types":["movie"],"resources":["stream"]}""",
    )
    val a = Addon("https://addon.example", m)
    "${m.name}: streams ${if (a.supports("stream", "movie", "tt1")) "OK" else "missing"}"
}.getOrElse { "Shared code failed: ${it.message}" }
