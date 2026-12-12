package com.example.streamnest.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitViewController
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.delay
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVURLAsset
import platform.AVKit.AVPlayerViewController
import platform.Foundation.NSURL

/**
 * The iPhone player, layer 1 of the plan: Apple's AVPlayer (HLS and MP4) with Apple's own controls. Headers such as
 * an addon's Referer go through AVURLAsset's "AVURLAssetHTTPHeaderFieldsKey" option. (First draft by an Xcoder worker.)
 */
@OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class)
@Composable
fun IosVideoPlayer(
    url: String,
    headers: Map<String, String> = emptyMap(),
    modifier: Modifier = Modifier,
    onError: (String) -> Unit = {},
) {
    val player = remember(url, headers) {
        val nsUrl = NSURL.URLWithString(url)
        if (nsUrl == null) null else {
            val options: Map<Any?, *>? = if (headers.isEmpty()) null else mapOf<Any?, Any?>("AVURLAssetHTTPHeaderFieldsKey" to headers)
            AVPlayer(playerItem = AVPlayerItem(asset = AVURLAsset(uRL = nsUrl, options = options)))
        }
    }
    if (player == null) {
        LaunchedEffect(url) { onError("the link is not a valid address") }
        return
    }
    DisposableEffect(player) {
        player.play()
        onDispose {
            player.pause()
            player.replaceCurrentItemWithPlayerItem(null)
        }
    }
    LaunchedEffect(player) {
        while (true) {
            val item = player.currentItem
            if (item?.status == AVPlayerItemStatusFailed) {
                onError(item.error?.localizedDescription ?: "playback failed")
                break
            }
            delay(500)
        }
    }
    UIKitViewController(
        factory = { AVPlayerViewController().apply { this.player = player } },
        modifier = modifier,
        update = { it.player = player },
        onRelease = { it.player = null },
        properties = UIKitInteropProperties(isInteractive = true, isNativeAccessibilityEnabled = true),
    )
}
