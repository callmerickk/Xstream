package com.example.streamnest

import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * 0.9.39: a link the server refuses (401 / 403 / 410) is given up at once. The player used to ask the same refused address
 * three more times (0 + 1 + 2 s) before the app could move to another one. "Not found" (404) gets one more try, because a
 * live channel's newest piece can be a moment late. Everything else (slow internet, resets, 5xx) is retried as before.
 */
class RefusedFast : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val chain = generateSequence(loadErrorInfo.exception as Throwable) { it.cause }.take(8).toList()
        if (chain.any { it is MusicChain.Unplayable }) return C.TIME_UNSET
        return when (chain.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode) {
            401, 403, 410 -> C.TIME_UNSET
            404 -> if (loadErrorInfo.errorCount >= 2) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)
            else -> super.getRetryDelayMsFor(loadErrorInfo)
        }
    }
}
