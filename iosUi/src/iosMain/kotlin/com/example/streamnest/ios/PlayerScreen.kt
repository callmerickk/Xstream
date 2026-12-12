package com.example.streamnest.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.streamnest.StreamItem
import com.example.streamnest.Subtitle

@Composable
fun PlayerScreen(
    item: StreamItem,
    title: String,
    onClose: () -> Unit,
    startMs: Long = 0,
    onProgress: (Long, Long) -> Unit = { _, _ -> },
    subtitleSource: suspend () -> List<Subtitle> = { item.stream.subtitles.orEmpty() },
    loadCues: suspend (String) -> List<Cue> = { emptyList() },
) {
    val url = item.stream.url
    var error by remember { mutableStateOf<String?>(null) }
    val subsOn by SubtitlePrefs.enabledFlow.collectAsState()
    val lang by SubtitlePrefs.languageFlow.collectAsState()
    var cues by remember { mutableStateOf<List<Cue>>(emptyList()) }
    var position by remember { mutableStateOf(0L) }
    // Subtitles in the language chosen in Settings; nothing when that language isn't offered.
    LaunchedEffect(subsOn, lang) {
        cues = emptyList()
        if (!subsOn) return@LaunchedEffect
        val offered = runCatching { subtitleSource() }.getOrDefault(emptyList())
        val pick = offered.firstOrNull { it.lang.equals(lang, ignoreCase = true) }
            ?: offered.firstOrNull { it.lang.take(2).equals(lang.take(2), ignoreCase = true) }
        if (pick != null) cues = loadCues(pick.url)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        when {
            url == null -> {
                ErrorCard(reason = "no stream URL", onClose = onClose)
            }
            else -> {
                IosVideoPlayer(
                    url = url,
                    headers = item.stream.behaviorHints?.proxyHeaders?.request.orEmpty(),
                    modifier = Modifier.fillMaxSize(),
                    onError = { error = it },
                    startMs = startMs,
                    onProgress = onProgress,
                    onTick = { position = it },
                )
                if (cues.isNotEmpty()) SubtitleText(cueAt(cues, position), Modifier.padding(bottom = 90.dp, start = 16.dp, end = 16.dp))
                error?.let {
                    ErrorCard(reason = it, onClose = onClose)
                }
            }
        }
        // Close button last, so it stays above the video.
                IconButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopStart)
                .safeDrawingPadding()
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Close",
                tint = Color.White
            )
        }

    }
}

@Composable
private fun ErrorCard(reason: String, onClose: () -> Unit) {
    Box(
        Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1A1A1A))
        ) {
            Column(
                Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "This source can't play on iPhone: $reason",
                    color = Color.White
                )
                Button(
                    onClick = onClose,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE50914))
                ) {
                    Text("Back to sources")
                }
            }
        }
    }
}
