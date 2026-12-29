package com.example.streamnest

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.CompositeMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TimelineWithUpdatedMediaItem
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 0.9.63 (Music): YouTube cuts a song's or video's own files after about the first minute on some connections (403 from
 * there on). Such a song plays from the playlist (HLS) that came with the same answer: whole, at the same address in the
 * queue. Which of the two it is, is found out when the song is about to load, so nothing stops in the middle.
 */
@OptIn(UnstableApi::class)
class YtLazyFactory(private val base: DefaultMediaSourceFactory) : MediaSource.Factory {
    override fun setDrmSessionManagerProvider(p: DrmSessionManagerProvider): MediaSource.Factory { base.setDrmSessionManagerProvider(p); return this }
    override fun setLoadErrorHandlingPolicy(p: LoadErrorHandlingPolicy): MediaSource.Factory { base.setLoadErrorHandlingPolicy(p); return this }
    override fun getSupportedTypes(): IntArray = base.supportedTypes
    override fun createMediaSource(item: MediaItem): MediaSource =
        if (item.localConfiguration?.uri?.scheme in setOf("ytm", "ytmpd")) YtLazySource(item, base) else base.createMediaSource(item)
}

@OptIn(UnstableApi::class)
private class YtLazySource(private val item: MediaItem, private val base: DefaultMediaSourceFactory) : CompositeMediaSource<Int>() {
    private var child: MediaSource? = null
    private var job: Job? = null
    private var turn = 0

    override fun getMediaItem(): MediaItem = item

    override fun prepareSourceInternal(mediaTransferListener: TransferListener?) {
        super.prepareSourceInternal(mediaTransferListener)
        val h: Handler = Util.createHandlerForCurrentLooper()
        val mine = ++turn
        job = io.launch {
            val hls = try { playlist() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            h.post {
                if (mine != turn) return@post
                val s = hls ?: base.createMediaSource(item)
                child = s
                prepareChildSource(0, s)
            }
        }
    }

    /** The playlist, or null = the song's own file (or another source) plays, as before. */
    private suspend fun playlist(): MediaSource? {
        val vid = item.localConfiguration?.uri?.lastPathSegment.orEmpty()
        if (MusicDownloads.saved(vid) != null && item.localConfiguration?.uri?.scheme == "ytm") return null
        val p = YtDirect.playlistFor(vid) ?: return null
        MusicLog.add("song address · $vid · playlist (YouTube cuts the file after a minute)")
        YtDirect.onPlaylist.add(vid)
        return HlsMediaSource.Factory(YtDirect.plainSource(p.second)).setLoadErrorHandlingPolicy(RefusedFast())
            .createMediaSource(MediaItem.Builder().setUri(p.first).setMimeType(MimeTypes.APPLICATION_M3U8).build())
    }

    override fun onChildSourceInfoRefreshed(childSourceId: Int, mediaSource: MediaSource, newTimeline: Timeline) =
        refreshSourceInfo(TimelineWithUpdatedMediaItem(newTimeline, item))   // the queue still sees its own "ytm://" song
    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod = child!!.createPeriod(id, allocator, startPositionUs)
    override fun releasePeriod(mediaPeriod: MediaPeriod) { child?.releasePeriod(mediaPeriod) }
    override fun releaseSourceInternal() { turn++; job?.cancel(); job = null; super.releaseSourceInternal(); child = null }

    private companion object { val io = CoroutineScope(SupervisorJob() + Dispatchers.IO) }
}
