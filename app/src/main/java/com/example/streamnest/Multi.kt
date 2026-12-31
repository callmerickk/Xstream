package com.example.streamnest

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 0.9.54 (owner's idea): up to 32 connections at once for one file. Many servers limit the speed of each connection, so more of
 * them add up. Real separate connections: over HTTP/2 every "parallel" piece shares one, which such a server still slows down.
 * Each server gets 8 at first, 16 and 32 only while that makes it faster; one that refuses gets half as many, for the session.
 */
object Multi {
    const val MAX = 32
    @Volatile private var base: OkHttpClient? = null
    @Volatile private var made: OkHttpClient? = null
    fun http(): OkHttpClient {
        val b = Api.http
        made?.let { if (base === b) return it }
        return b.newBuilder().protocols(listOf(okhttp3.Protocol.HTTP_1_1))
            .connectionPool(okhttp3.ConnectionPool(MAX + 4, 1, TimeUnit.MINUTES))
            .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 80; maxRequestsPerHost = MAX + 4 })
            .readTimeout(30, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build().also { base = b; made = it }
    }
    /** The video is closed: its open connections go too, away from the screen's thread. */
    fun rest() { val h = made ?: return; Thread({ runCatching { h.connectionPool.evictAll() } }, "multi-rest").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start() }
    private val cap = ConcurrentHashMap<String, Int>()
    private fun hostOf(url: String) = runCatching { android.net.Uri.parse(url).host }.getOrNull().orEmpty()
    fun cap(url: String): Int { val h = hostOf(url); return if (h.contains("pixeldrain")) 2 else cap[h] ?: MAX }
    fun refused(url: String, had: Int) {
        val h = hostOf(url); val n = (had / 2).coerceAtLeast(1)
        if (n < (cap[h] ?: MAX)) { cap[h] = n; ActLog.add("NET", "$h refused $had connections · at most $n from now on") }
    }
}

/** 0.9.54 (phone): the app's own download with many connections. Paused, cut off or closed: it goes on from the pieces it has. */
object MultiDownload {
    private const val CHUNK = 4L * 1024 * 1024
    private fun mapFile(ctx: Context, id: Long) = File(File(ctx.filesDir, "dlparts").apply { mkdirs() }, "$id.map")
    fun has(ctx: Context, id: Long) = mapFile(ctx, id).exists()
    fun clear(ctx: Context, id: Long) { mapFile(ctx, id).delete() }
    /** Bytes really there (the file itself has its full length from the start). */
    fun bytes(ctx: Context, id: Long): Long = runCatching { readMap(ctx, id)?.let { (total, done) -> done.sumOf { minOf(CHUNK, total - it * CHUNK) } } }.getOrNull() ?: 0L

    private fun readMap(ctx: Context, id: Long): Pair<Long, Set<Int>>? {
        val t = mapFile(ctx, id).takeIf { it.exists() }?.readText() ?: return null
        val total = t.substringBefore('|').toLongOrNull()?.takeIf { it > 0 } ?: return null
        return total to t.substringAfter('|').split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    }
    private fun writeMap(ctx: Context, id: Long, total: Long, done: Set<Int>) {
        val f = mapFile(ctx, id); val tmp = File(f.path + ".new")
        tmp.writeText("$total|" + done.sorted().joinToString(",")); if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    private class Refused(val code: Int) : Exception("HTTP $code")

    /** True = finished. False = this server can't send pieces: the ordinary way. Throws when it is cut off (then tried again). */
    suspend fun run(ctx: Context, d: Dl, f: File, onProgress: (bytes: Long, total: Long, speed: Long) -> Unit): Boolean = withContext(Dispatchers.IO) {
        if (BuildConfig.IS_TV) return@withContext false
        val old = readMap(ctx, d.dmId)
        if (old == null && f.exists() && f.length() > 0) return@withContext false   // begun by the ordinary way
        val pr = StreamCache.probe(d.url)
        if (!pr.ok) error(pr.error ?: "HTTP ${pr.status}")
        val total = pr.size
        if (pr.status != 206 || total < 2 * CHUNK) { if (old != null) error("the server stopped sending pieces"); return@withContext false }
        if (old != null && old.first != total) { clear(ctx, d.dmId); f.delete(); error("the file on the server changed: starting again") }
        if (f.parentFile?.usableSpace?.let { it < total - (if (old != null) total else 0L) } == true) error("not enough space on the phone")
        val count = ((total + CHUNK - 1) / CHUNK).toInt()
        val done: MutableSet<Int> = ConcurrentHashMap.newKeySet<Int>().apply { old?.second?.let { s -> addAll(s.filter { it < count }) } }
        RandomAccessFile(f, "rw").use { if (it.length() != total) it.setLength(total) }
        writeMap(ctx, d.dmId, total, done)
        val todo = java.util.concurrent.ConcurrentLinkedDeque((0 until count).filter { it !in done })
        val got = AtomicLong(done.sumOf { minOf(CHUNK, total - it * CHUNK) })
        val want = AtomicInteger(minOf(8, Multi.cap(d.url)))
        val live = AtomicInteger(0); val fails = AtomicInteger(0)
        var lastError: String? = null
        val headers = StreamHeaders.forUrl(d.url)

        suspend fun piece(i: Int) {
            val from = i * CHUNK; val len = minOf(CHUNK, total - from)
            val b = Request.Builder().url(d.url).header("Range", "bytes=$from-${from + len - 1}")
            headers.forEach { (k, v) -> b.header(k, v) }
            if (headers.keys.none { it.equals("User-Agent", true) }) b.header("User-Agent", PlayerUserAgent)
            val call = Multi.http().newCall(b.build())
            var n = 0L
            try {
                coroutineScope {
                    val stop = launch { try { kotlinx.coroutines.awaitCancellation() } finally { call.cancel() } }
                    call.execute().use { r ->
                        if (r.code != 206) throw Refused(r.code)
                        val body = r.body ?: error("empty")
                        RandomAccessFile(f, "rw").use { out ->
                            out.seek(from)
                            val buf = ByteArray(128 * 1024)
                            body.byteStream().use { inp ->
                                while (n < len) {
                                    if (!isActive) throw CancellationException("stopped")
                                    val k = inp.read(buf, 0, minOf(buf.size.toLong(), len - n).toInt()); if (k < 0) break
                                    out.write(buf, 0, k); n += k; got.addAndGet(k.toLong())
                                }
                            }
                        }
                    }
                    stop.cancel()
                }
                if (n < len) error("a piece was cut off")
                done += i; fails.set(0)
            } catch (e: Throwable) { got.addAndGet(-n); throw e }
        }

        try {
            coroutineScope {
                fun worker() = launch {
                    live.incrementAndGet()
                    try {
                        while (isActive && live.get() <= want.get()) {
                            val i = todo.pollFirst() ?: break
                            try { piece(i) } catch (e: CancellationException) { todo.addFirst(i); throw e
                            } catch (e: Throwable) {
                                if (!isActive) { todo.addFirst(i); throw CancellationException("stopped") }
                                todo.addFirst(i); lastError = e.message
                                fails.incrementAndGet()
                                if (e is Refused && e.code in setOf(403, 429, 503) && live.get() > 1) { Multi.refused(d.url, live.get()); want.set(minOf(want.get(), Multi.cap(d.url))) }
                                delay(1_000)
                            }
                        }
                    } finally { live.decrementAndGet() }
                }
                var lastB = got.get(); var lastT = System.currentTimeMillis(); var tick = 0
                var before = 0L; var sum = 0L; var top = want.get(); var settled = false
                while (isActive && (todo.isNotEmpty() || live.get() > 0)) {
                    if (fails.get() > 24) error(lastError ?: "cut off")
                    if (todo.isNotEmpty()) repeat((want.get() - live.get()).coerceIn(0, todo.size)) { worker() }
                    delay(700)
                    val now = System.currentTimeMillis(); val b = got.get()
                    val speed = ((b - lastB) * 1000 / (now - lastT).coerceAtLeast(1)).coerceAtLeast(0); lastB = b; lastT = now
                    onProgress(b, total, speed)
                    sum += speed; tick++
                    if (tick % 6 == 0) {
                        writeMap(ctx, d.dmId, total, done)
                        // Every 4 s: twice as many while that made it at least 15 % faster; else back to what was as fast.
                        val avg = sum / 6; sum = 0
                        if (!settled) {
                            val most = Multi.cap(d.url)
                            if (before > 0 && avg < before * 1.15) { settled = true; want.set(minOf(top, most)) }
                            else if (want.get() < most) { top = want.get(); before = avg; want.set(minOf(want.get() * 2, most)) }
                            else settled = true
                            if (settled) ActLog.add("NET", "download · ${want.get()} connections · ${"%.1f".format(avg / 1048576.0)} MB/s · ${d.title}")
                        }
                    }
                }
            }
        } finally { runCatching { if (done.size < count) writeMap(ctx, d.dmId, total, done) } }
        if (done.size < count) error(lastError ?: "cut off")
        clear(ctx, d.dmId)
        true
    }
}
