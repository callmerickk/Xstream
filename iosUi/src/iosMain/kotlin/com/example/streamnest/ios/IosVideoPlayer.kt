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
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVKit.AVPlayerViewController
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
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
    /** Where to start (Continue watching), in ms. */
    startMs: Long = 0,
    /** Position and length in ms, about every 5 s while playing (length 0 = unknown, e.g. live). */
    onProgress: (positionMs: Long, durationMs: Long) -> Unit = { _, _ -> },
    onTick: (positionMs: Long) -> Unit = {},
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
        // Without the playback category the video is silent while the ring/silent switch is on silent.
        AVAudioSession.sharedInstance().setCategory(AVAudioSessionCategoryPlayback, null)
        player.play()
        onDispose {
            player.pause()
            player.replaceCurrentItemWithPlayerItem(null)
        }
    }
    LaunchedEffect(player) {
        var seeked = startMs <= 0
        var tick = 0
        while (true) {
            val item = player.currentItem
            if (item?.status == AVPlayerItemStatusFailed) {
                onError(item.error?.localizedDescription ?: "playback failed")
                break
            }
            if (item?.status == AVPlayerItemStatusReadyToPlay) {
                if (!seeked) { seeked = true; player.seekToTime(CMTimeMakeWithSeconds(startMs / 1000.0, 600)) }
                val now = CMTimeGetSeconds(player.currentTime())
                if (!now.isNaN()) onTick((now * 1000).toLong())
                if (++tick % 20 == 0) {
                    val pos = now
                    val dur = CMTimeGetSeconds(item.duration)
                    if (!pos.isNaN()) onProgress((pos * 1000).toLong(), if (dur.isNaN() || dur.isInfinite()) 0L else (dur * 1000).toLong())
                }
            }
            delay(250)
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
