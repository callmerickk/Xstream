package com.example.streamnest

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import okhttp3.Call
import okhttp3.Request
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * 0.9.54 (phone): the player's own loading over up to 32 connections, for whole files on slow links. It starts with one, like
 * always; when the link is slow (or the player says it can't keep up) the next pieces are fetched side by side and handed over
 * in order. 8 connections first, then 16 and 32 while that makes it faster. A refusal goes back to fewer, down to one.
 */
@UnstableApi
class MultiSource(private val up: DataSource) : DataSource {
    class Factory(private val f: DataSource.Factory) : DataSource.Factory { override fun createDataSource(): DataSource = MultiSource(f.createDataSource()) }

    companion object {
        private const val PIECE = 512 * 1024
        private val pool = Executors.newCachedThreadPool { r -> Thread(r, "multi").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
        private val slow: MutableSet<String> = ConcurrentHashMap.newKeySet()
        private val best = ConcurrentHashMap<String, Int>()
        /** This link needs more connections (from its next bytes on). */
        fun need(url: String, why: String) {
            if (BuildConfig.IS_TV || !StreamCache.parallel || Multi.cap(url) < 2) return
            if (slow.size > 200) slow.clear()
            if (slow.add(url)) ActLog.add("PLAY", "slow link: many connections from now on ($why)")
        }
    }

    private var spec: DataSpec? = null
    private var url = ""
    private var real = ""
    private var uri0: Uri? = null
    private var heads: Map<String, List<String>> = emptyMap()
    private var pos = 0L
    private var end = -1L
    private var many = false
    private var upOpen = false
    // How the one connection does.
    private var waited = 0L
    private var gotOne = 0L
    // The pieces.
    private var next = 0L
    private var conns = 8
    private var climbing = true
    private var lastRate = 0.0
    private var spanAt = 0L
    private var spanBytes = 0L
    private var spanWait = 0L
    private val queue = java.util.ArrayDeque<Future<ByteArray>>()
    private val calls: MutableSet<Call> = ConcurrentHashMap.newKeySet()
    private var cur: ByteArray? = null
    private var curAt = 0
    @Volatile private var closed = false

    override fun addTransferListener(l: TransferListener) = up.addTransferListener(l)
    override fun getUri(): Uri? = if (many) uri0 else up.uri
    override fun getResponseHeaders(): Map<String, List<String>> = if (many) heads else up.responseHeaders

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec; url = dataSpec.uri.toString(); closed = false; many = false
        waited = 0; gotOne = 0; cur = null; curAt = 0
        pos = dataSpec.position
        upOpen = true
        val len = up.open(dataSpec)
        end = if (len == C.LENGTH_UNSET.toLong()) -1L else pos + len
        return len
    }

    private fun can() = !BuildConfig.IS_TV && end > 0 && end - pos > 6L * PIECE && url.startsWith("http") && "127.0.0.1" !in url && StreamCache.parallel && Multi.cap(url) > 1

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (!many) {
            if (url in slow && can()) goMany()
            else {
                val t = SystemClock.elapsedRealtime()
                val n = up.read(buffer, offset, length)
                waited += SystemClock.elapsedRealtime() - t
                if (n > 0) { pos += n; gotOne += n }
                // Only the time it really waited for the server counts. Under ~0.6 MB/s a film can't start quickly.
                if (waited > 2_000 && url !in slow) {
                    if (gotOne * 1000 / waited < 600_000 && can()) need(url, "${gotOne / waited} KB/s with one")
                    waited = 0; gotOne = 0
                }
                return n
            }
        }
        if (pos >= end) return C.RESULT_END_OF_INPUT
        var c = cur
        if (c == null || curAt >= c.size) {
            fill()
            val t = SystemClock.elapsedRealtime()
            c = try { (queue.pollFirst() ?: throw IOException("no piece")).get() }
                catch (e: InterruptedException) { Thread.currentThread().interrupt(); throw InterruptedIOException() }
                catch (e: java.util.concurrent.CancellationException) { throw InterruptedIOException() }
                catch (e: ExecutionException) { throw (e.cause as? IOException) ?: IOException(e.cause) }
            measure(c!!.size, SystemClock.elapsedRealtime() - t)
            cur = c; curAt = 0
            fill()
        }
        val n = minOf(length, c.size - curAt)
        System.arraycopy(c, curAt, buffer, offset, n)
        curAt += n; pos += n
        return n
    }

    private fun goMany() {
        uri0 = up.uri; heads = up.responseHeaders
        real = uri0?.toString()?.takeIf { it.startsWith("http") } ?: url
        runCatching { up.close() }; upOpen = false
        many = true; next = pos
        conns = minOf(best[url] ?: 8, Multi.cap(url)); climbing = best[url] == null
        spanAt = SystemClock.elapsedRealtime(); spanBytes = 0; spanWait = 0; lastRate = 0.0
    }

    private fun fill() {
        val most = minOf(conns, Multi.cap(url)).coerceAtLeast(1)
        while (queue.size < most && next < end) {
            val from = next; val len = minOf(PIECE.toLong(), end - from).toInt()
            next += len
            queue.addLast(pool.submit(Callable { piece(from, len) }))
        }
    }

    /** Every 3 s in which the player mostly waited: twice as many while it helps by 15 %. */
    private fun measure(bytes: Int, wait: Long) {
        spanBytes += bytes; spanWait += wait
        val t = SystemClock.elapsedRealtime() - spanAt
        if (t < 3_000) return
        if (spanWait * 2 > t) {
            val rate = spanBytes / 1048576.0 / (t / 1000.0)
            ActLog.add("PLAY", "slow link · $conns connections · ${"%.1f".format(rate)} MB/s")
            if (climbing) {
                val most = Multi.cap(url)
                if (rate > lastRate * 1.15 && conns < most) { lastRate = rate; best[url] = conns; conns = minOf(conns * 2, most) }
                else { climbing = false; if (rate > lastRate * 1.15) best[url] = conns else conns = best[url] ?: conns }
            }
        }
        spanAt = SystemClock.elapsedRealtime(); spanBytes = 0; spanWait = 0
    }

    private fun piece(from: Long, len: Int): ByteArray {
        val out = ByteArray(len)
        var n = 0; var tries = 0
        while (true) {
            if (closed) throw InterruptedIOException()
            var call: Call? = null
            try {
                val b = Request.Builder().url(real).header("Range", "bytes=${from + n}-${from + len - 1}")
                val h = StreamHeaders.forUrl(url)
                h.forEach { (k, v) -> b.header(k, v) }
                if (h.keys.none { it.equals("User-Agent", true) }) b.header("User-Agent", PlayerUserAgent)
                call = Multi.http().newCall(b.build()); calls += call
                if (closed) throw InterruptedIOException()
                call.execute().use { r ->
                    if (r.code != 206) {
                        if (r.code in setOf(403, 429, 503)) Multi.refused(url, conns)
                        if (r.code == 200) Multi.refused(url, 2)   // no pieces from this server at all
                        throw IOException("HTTP ${r.code}")
                    }
                    val s = r.body?.byteStream() ?: throw IOException("empty")
                    while (n < len) { val k = s.read(out, n, len - n); if (k < 0) break; n += k }
                }
                if (n >= len) return out
                throw IOException("a piece was cut off")
            } catch (e: IOException) {
                if (closed || ++tries >= 4) throw e
                try { Thread.sleep(300L * tries) } catch (_: InterruptedException) { throw InterruptedIOException() }
            } finally { call?.let { calls -= it } }
        }
    }

    override fun close() {
        closed = true
        queue.forEach { it.cancel(true) }; queue.clear()
        calls.toList().forEach { runCatching { it.cancel() } }; calls.clear()
        cur = null; many = false
        if (upOpen) { upOpen = false; up.close() }
    }
}
