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

@Composable
fun PlayerScreen(
    item: StreamItem,
    title: String,
    onClose: () -> Unit,
    startMs: Long = 0,
    onProgress: (Long, Long) -> Unit = { _, _ -> },
) {
    val url = item.stream.url
    var error by remember { mutableStateOf<String?>(null) }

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
                )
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
