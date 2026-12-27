package com.example.streamnest

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.buffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Follows one place in the database: one read when it connects, then only what changes (Feature.smallSync). */
object DbLive {
    /** The server says "still here" every 30 s: 80 s of silence means the link is dead (it used to hang there unnoticed). */
    private val sse: OkHttpClient by lazy { Api.http.newBuilder().readTimeout(80, TimeUnit.SECONDS).build() }

    class End(val why: String, val livedMs: Long)

    /** One connection. [onEvent] gets (first = the whole copy, tree). Returns why it ended: denied · reauth · closed · the error. */
    suspend fun once(path: String, token: String?, start: JsonElement = JsonNull, onEvent: suspend (Boolean, JsonElement) -> Unit): End = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val call = sse.newCall(Request.Builder().url("${CloudConfig.DB_URL}/$path.json${if (token == null) "" else "?auth=$token"}").header("Accept", "text/event-stream").build())
        // A blocking read doesn't notice that it was cancelled: the call is cancelled by hand, or the old link lives on.
        val guard = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { call.cancel() } }
        val why = try {
            call.execute().use { r ->
                if (!r.isSuccessful) return@use if (r.code == 401 || r.code == 403) "denied" else "HTTP ${r.code}"
                val src = r.body?.source() ?: return@use "empty"
                var event = ""; var tree = start
                while (true) {
                    val line = src.readUtf8Line() ?: break
                    if (line.startsWith("event:")) event = line.substring(6).trim()
                    else if (line.startsWith("data:")) when (event) {
                        "put", "patch" -> {
                            val o = runCatching { Api.json.parseToJsonElement(line.substring(5).trim()).jsonObject }.getOrNull() ?: continue
                            val p = (o["path"] as? JsonPrimitive)?.contentOrNull ?: "/"
                            tree = DbTree.apply(tree, event, p, o["data"] ?: JsonNull)
                            onEvent(event == "put" && DbTree.segs(p).isEmpty(), tree)
                        }
                        "cancel" -> return@use "denied"
                        "auth_revoked" -> return@use "reauth"
                    }
                }
                "closed"
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            currentCoroutineContext().ensureActive()   // stopped on purpose: not an error
            "${e.javaClass.simpleName}: ${e.message?.take(80)}"
        } finally { guard.cancel() }
        End(why, System.currentTimeMillis() - t0)
    }

    /** The next wait after a link ended: short after a long life, longer each time it dies young (it used to start over at 2 s). */
    fun nextWait(before: Long, livedMs: Long, max: Long = 60_000L): Long = if (livedMs > 60_000L) 1_000L else (before * 2).coerceIn(1_000L, max)

    /** [path] for as long as it is collected and the app is on screen; joins again by itself. When streaming isn't allowed: a read every 4 s. */
    fun flow(path: String): Flow<JsonElement> = channelFlow {
        var wait = 500L
        while (true) {
            AppFront.on.first { it }
            val t = Cloud.token()
            if (t == null) { delay(3_000); continue }
            val end = whileShown { once(path, t) { _, tree -> send(tree) } } ?: continue
            if (end.why == "denied") {
                repeat(15) { Cloud.token()?.let { tk -> readOnce(path, tk)?.let { send(it) } }; delay(4_000) }
            } else if (end.why != "reauth" || end.livedMs < 5_000) { wait = nextWait(wait, end.livedMs, 20_000L); delay(wait) }
        }
    }

    suspend fun readOnce(path: String, token: String): JsonElement? = withContext(Dispatchers.IO) {
        runCatching {
            Api.http.newCall(Request.Builder().url("${CloudConfig.DB_URL}/$path.json?auth=$token").build()).execute().use { r ->
                if (r.isSuccessful) r.body?.string()?.let { Api.json.parseToJsonElement(it) } else null
            }
        }.getOrNull()
    }

    /** Runs [block]; stops it (null) once the app has been off the screen for 20 s. */
    suspend fun <T : Any> whileShown(block: suspend () -> T): T? = kotlinx.coroutines.coroutineScope {
        val work = async { block() }
        val away = launch { while (true) { AppFront.on.first { !it }; delay(20_000); if (!AppFront.on.value) break }; work.cancel() }
        try { work.await() } catch (e: CancellationException) { currentCoroutineContext().ensureActive(); null } finally { away.cancel() }
    }
}

/** What this device downloaded from the database since the app started, by part ("data · firebase …" in the log). */
object DbMeter {
    private val sums = java.util.concurrent.ConcurrentHashMap<String, AtomicLong>()
    @Volatile private var said = System.currentTimeMillis()
    @Volatile private var saidSum = 0L

    fun part(path: String): String { val s = DbTree.segs(path.removeSuffix(".json")); return when {
        s.getOrNull(0) == "users" -> if (s.getOrNull(2) == "x" || s.getOrNull(2) == "x.json") "live sync" else "account"
        s.getOrNull(0) == "social" -> if (s.getOrNull(1) in setOf("msgs", "imgs")) "chats" else "friends"
        s.getOrNull(0) == "rooms" -> "rooms"
        s.getOrNull(0) == "xshared" || s.getOrNull(0) == "shared" -> "shared"
        else -> "other"
    } }
    fun total(): Long = sums.values.sumOf { it.get() }
    fun add(part: String, n: Long) {
        sums.getOrPut(part) { AtomicLong() }.addAndGet(n)
        val now = System.currentTimeMillis()
        if (now - said < 10 * 60_000L) return
        synchronized(this) { if (now - said < 10 * 60_000L) return; said = now }
        val t = total()
        if (t - saidSum < 20_000) return
        saidSum = t
        ActLog.add("DATA", text())
    }
    fun text(): String = "data · firebase since start: ${size(total())} (" + sums.entries.sortedByDescending { it.value.get() }.joinToString(" · ") { "${it.key} ${size(it.value.get())}" } + ")"
    private fun size(n: Long) = if (n >= 1_000_000) "%.1f MB".format(n / 1e6) else "${n / 1000} KB"

    /** Counts the answers as they come over the network (a live link counts while it is open). */
    object Net : okhttp3.Interceptor {
        override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
            val r = chain.proceed(chain.request())
            val u = r.request.url
            if (!u.host.endsWith("firebasedatabase.app")) return r
            val body = r.body ?: return r
            val part = part(u.encodedPath)
            add(part, 300)   // the answer's own headers, about
            val src = object : okio.ForwardingSource(body.source()) {
                override fun read(sink: okio.Buffer, byteCount: Long): Long = super.read(sink, byteCount).also { if (it > 0) add(part, it) }
            }.buffer()
            return r.newBuilder().body(object : okhttp3.ResponseBody() {
                override fun contentType() = body.contentType()
                override fun contentLength() = body.contentLength()
                override fun source(): okio.BufferedSource = src
            }).build()
        }
    }
}
