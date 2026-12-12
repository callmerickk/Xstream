package com.example.streamnest.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.ComposeUIViewController
import com.example.streamnest.Meta
import com.example.streamnest.StreamItem
import platform.UIKit.UIViewController

/** Called from Swift (iosApp/Sources/XstreamApp.swift). */
fun MainViewController(): UIViewController = ComposeUIViewController { XstreamIosApp() }

val XRed = Color(0xFFE50914)

/** Where the app is: a small back stack instead of a navigation library. */
/** What the player shows: the stream, the title or episode it belongs to, and where to start. */
private data class Playing(val item: StreamItem, val meta: Meta, val videoId: String, val label: String, val startMs: Long = 0)

private sealed interface Route {
    data object Home : Route
    data object Search : Route
    data object Addons : Route
    data object Settings : Route
    data class Detail(val meta: Meta) : Route
}

@Composable
fun XstreamIosApp() {
    val state = remember { AppState() }
    val stack = remember { mutableStateListOf<Route>(Route.Home) }
    var playing by remember { mutableStateOf<Playing?>(null) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

    MaterialTheme(colorScheme = darkColorScheme(primary = XRed, background = Color.Black, surface = Color.Black)) {
        val now = playing
        if (now != null) {
            PlayerScreen(
                item = now.item,
                title = if (now.label.isBlank()) now.meta.name else "${now.meta.name} · ${now.label}",
                onClose = { playing = null },
                startMs = now.startMs,
                onProgress = { pos, dur -> WatchHistory.save(now.meta, now.videoId, now.label, now.item, pos, dur) },
                subtitleSource = {
                    now.item.stream.subtitles.orEmpty() +
                        state.client.subtitles(state.addons.value, now.meta.type, now.videoId)
                },
                loadCues = { state.client.cues(it) },
            )
            return@MaterialTheme
        }
        Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            when (val r = stack.last()) {
                Route.Home -> HomeScreen(state, onOpen = { stack += Route.Detail(it) }, onSearch = { stack += Route.Search }, onAddons = { stack += Route.Addons },
                    onSettings = { stack += Route.Settings },
                    onResume = { e -> playing = Playing(StreamItem(e.addonName, e.stream), e.meta, e.videoId, e.label, e.positionMs) })
                Route.Search -> SearchScreen(state, onOpen = { stack += Route.Detail(it) }, onBack = ::back)
                Route.Addons -> AddonsScreen(state, onBack = ::back)
                Route.Settings -> SettingsScreen(onBack = ::back, onAddons = { stack += Route.Addons })
                is Route.Detail -> DetailScreen(state, r.meta, onPlay = { item, videoId, label -> playing = Playing(item, r.meta, videoId, label) }, onBack = ::back)
            }
        }
    }
}
