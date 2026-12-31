package com.example.streamnest

import android.graphics.Matrix
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Trailers as real video: asks YouTube's player service for a trailer's direct video (and audio) addresses and plays them
 * in our own ExoPlayer, so a trailer can be cropped, zoomed, rounded and faded like any picture, with no YouTube page,
 * buttons or WebView. When YouTube refuses every client, callers fall back to the old embedded player.
 */
object YtDirect {
    /** A playable trailer: [video] (with [audio] when they are separate), or an HLS playlist. [ua] must be sent along. */
    data class Src(val video: String, val audio: String?, val hls: Boolean, val ua: String, val height: Int,
        /** Dubbed soundtracks in the same video: (language name, audio address). */
        val tracks: List<Pair<String, String>> = emptyList(), val audioName: String? = null)

    /** Your audio languages as YouTube codes ("hi", "en"…), best first: a dubbed track in one of them is chosen. */
    @Volatile var prefLangs: List<String> = emptyList()

    private class Client(val name: String, val num: Int, val version: String, val ua: String, val extra: Map<String, Any>)

    // The app clients YouTube serves plain addresses to (no page scripts to decode). All are asked at once and the
    // answers pooled (Nuvio's order: visionOS first, then Android, then iPhone; the VR client is a last extra).
    private val clients = listOf(
        Client("VISIONOS", 101, "1.02",
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
            mapOf("deviceMake" to "Apple", "deviceModel" to "RealityDevice17,1", "osName" to "visionOS", "osVersion" to "26.5.23O471")),
        Client("ANDROID", 3, "20.10.35",
            "com.google.android.youtube/20.10.35 (Linux; U; Android 14; en_US) gzip",
            mapOf("osName" to "Android", "osVersion" to "14", "platform" to "MOBILE", "androidSdkVersion" to 34)),
        Client("IOS", 5, "20.10.1",
            "com.google.ios.youtube/20.10.1 (iPhone16,2; U; CPU iOS 17_4 like Mac OS X)",
            mapOf("deviceModel" to "iPhone16,2", "osName" to "iPhone", "osVersion" to "17.4.0.21E219", "platform" to "MOBILE")),
        Client("ANDROID_VR", 28, "1.62.27",
            "com.google.android.apps.youtube.vr.oculus/1.62.27 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            mapOf("deviceMake" to "Oculus", "deviceModel" to "Quest 3", "androidSdkVersion" to 32, "osName" to "Android", "osVersion" to "12L")),
    )

    private val cache = object : LinkedHashMap<String, Pair<Long, Src?>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, Src?>>?) = size > 40
    }
    private val JSONT = "application/json".toMediaType()

    /** Tallest picture to ask for: small on TV sticks (a second decoder next to the movie's), sharper on phones. */
    private val maxHeight: Int get() = if (BuildConfig.IS_TV) 480 else 720

    /** IPv4 first for YouTube (IPv6 to googlevideo is slow on some networks, e.g. Jio). Keeps the app's DNS choice. */
    val http: okhttp3.OkHttpClient by lazy {
        val base = Api.http
        base.newBuilder().dns(object : okhttp3.Dns {
            override fun lookup(hostname: String) = base.dns.lookup(hostname).sortedBy { if (it is java.net.Inet4Address) 0 else 1 }
        }).build()
    }
    private val probeHttp by lazy { http.newBuilder().callTimeout(2, java.util.concurrent.TimeUnit.SECONDS).build() }

    /** The watch page's API key and visitor id (stops most "sign in to confirm you're not a bot" refusals). 6 h. */
    @Volatile private var watchCfg: Triple<Long, String?, String?>? = null
    private fun watchConfig(videoId: String): Pair<String?, String?> {
        watchCfg?.let { (at, k, v) -> if (System.currentTimeMillis() - at < 6 * 3600_000L && v != null) return k to v }
        val html = runCatching {
            quick.newCall(Request.Builder().url("https://www.youtube.com/watch?v=$videoId&hl=en")
                .header("User-Agent", BROWSER_UA).header("Accept-Language", "en-US,en;q=0.9").build()).execute().use { r -> r.body?.string() }
        }.getOrNull().orEmpty()
        val key = Regex("\"INNERTUBE_API_KEY\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
        val visitor = Regex("\"VISITOR_DATA\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
        if (visitor != null) watchCfg = Triple(System.currentTimeMillis(), key, visitor)
        return key to visitor
    }

    /** Visitor identity used by YouTube Music requests; load it once from the existing watch-page config. */
    suspend fun visitorData(): String? = withContext(Dispatchers.IO) { watchConfig("dQw4w9WgXcQ").second }

    /** Non-blocking accessor after visitorData() or music resolution populated the watch config. */
    fun cachedVisitorData(): String? = watchCfg?.third

    /** The trailer's addresses, or null when YouTube offers nothing playable. Remembered for 3 hours. */
    suspend fun resolve(videoId: String): Src? = withContext(Dispatchers.IO) {
        return@withContext Src("http://10.0.2.2:8077/t.mp4", null, false, "x", 720)
        val now = System.currentTimeMillis()
        synchronized(cache) { cache[videoId] }?.let { (at, src) -> if (now - at < 3 * 3600_000L) return@withContext src }
        val (key, visitor) = watchConfig(videoId)
        // Every client at once; the answers are pooled and kept in the clients' order of preference.
        val answers = coroutineScope { clients.map { c -> async { runCatching { ask(c, videoId, key, visitor) }.getOrNull() } }.awaitAll() }
        val pool = clients.indices.flatMap { i -> answers[i].orEmpty().map { clients[i].name to it } }
        var out: Src? = null
        if (pool.isNotEmpty()) {
            // Each candidate's link is checked (and moved to a backup server that answers) in parallel; the best that works wins.
            val checked = coroutineScope { pool.take(6).map { (n, s) -> async { n to reachable(s) } }.awaitAll() }
            val ok = checked.firstOrNull { it.second != null }
            out = ok?.second
            if (ok != null) ActLog.add("TRAILER", "$videoId · ${ok.first} · ${if (out!!.hls) "HLS" else "${out.height}p"}${if (visitor != null) " · visitor" else ""}")
            else ActLog.add("TRAILER", "$videoId · ${pool.size} links, none answered")
        }
        // YouTube said no to every app client: ask public Piped / Invidious mirrors (they hand out playable addresses).
        if (out == null) out = runCatching { mirrors(videoId) }.getOrNull()
        if (out == null) ActLog.add("TRAILER", "$videoId · no direct video (hidden embedded player instead)")
        synchronized(cache) { cache[videoId] = now to out }
        out
    }

    /** [s] with its video (and audio) moved to a googlevideo server that answers, or null when none does. */
    private suspend fun reachable(s: Src): Src? {
        if (s.hls) return s
        val v = alive(s.video, s.ua) ?: return null
        val a = s.audio?.let { alive(it, s.ua) ?: return null }
        return s.copy(video = v, audio = a)
    }

    /** The link itself or one of its backup servers (the "mn" list), whichever answers a 1-byte request first (2 s). */
    private suspend fun alive(url: String, ua: String): String? = coroutineScope {
        val u = android.net.Uri.parse(url)
        val host = u.host.orEmpty()
        val cands = mutableListOf(url)
        if (host.contains("googlevideo.com")) {
            u.getQueryParameter("mn")?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }?.forEachIndexed { i, sv ->
                val alt = host.replaceFirst(Regex("^rr\\d+---"), "rr${i + 1}---").replaceFirst(Regex("sn-[a-z0-9]+-[a-z0-9]+"), sv)
                if (alt != host) cands += url.replace(host, alt)
            }
        }
        val win = kotlinx.coroutines.CompletableDeferred<String?>()
        val jobs = cands.distinct().map { c -> launch { if (probe(c, ua)) win.complete(c) } }
        launch { jobs.joinAll(); win.complete(null) }
        val r = kotlinx.coroutines.withTimeoutOrNull(2_500) { win.await() }
        coroutineContext.cancelChildren()
        r
    }

    /**
     * 0.9.59: really stopped when the caller gives up. The blocking version kept running past the 2.5 s and 6 s limits
     * (seen: 20 s), used up the song's whole lookup time and the other clients were never asked.
     */
    private suspend fun probe(url: String, ua: String): Boolean = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        // 0.9.63: the LAST byte is asked for, not the first: YouTube serves the first minute of a file it will refuse later.
        val last = android.net.Uri.parse(url).getQueryParameter("clen")?.toLongOrNull()?.takeIf { it > 1 }?.minus(1) ?: 0L
        val call = runCatching { probeHttp.newCall(Request.Builder().url(url).header("Range", "bytes=$last-$last").header("User-Agent", ua).build()) }.getOrNull()
        if (call == null) { cont.resumeWith(Result.success(false)); return@suspendCancellableCoroutine }
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) { if (cont.isActive) cont.resumeWith(Result.success(false)) }
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                val ok = response.use { it.code in 200..299 }
                if (cont.isActive) cont.resumeWith(Result.success(ok))
            }
        })
    }

    /** The media source for a resolved trailer (video + audio merged, one muxed file, or HLS). */
    @OptIn(UnstableApi::class)
    fun source(src: Src, audio: String? = src.audio): MediaSource {
        val ds = dataSource(src.ua)
        fun prog(u: String): MediaSource = ProgressiveMediaSource.Factory(ds).createMediaSource(MediaItem.fromUri(u))
        return when {
            src.hls -> HlsMediaSource.Factory(plainSource(src.ua)).createMediaSource(MediaItem.fromUri(src.video))
            audio != null -> MergingMediaSource(prog(src.video), prog(audio))
            else -> prog(src.video)
        }
    }

    /** "hindi" → "hi" … (the app's language names to YouTube / TMDB codes). */
    fun langCode(name: String): String? = when (name.trim().lowercase()) {
        "hindi" -> "hi"; "english" -> "en"; "tamil" -> "ta"; "telugu" -> "te"; "malayalam" -> "ml"; "kannada" -> "kn"
        "bengali" -> "bn"; "marathi" -> "mr"; "punjabi" -> "pa"; "gujarati" -> "gu"; "urdu" -> "ur"; "spanish" -> "es"
        "french" -> "fr"; "german" -> "de"; "italian" -> "it"; "japanese" -> "ja"; "korean" -> "ko"; "chinese" -> "zh"
        "portuguese" -> "pt"; "russian" -> "ru"; "arabic" -> "ar"; "indonesian" -> "id"; "thai" -> "th"; "turkish" -> "tr"
        else -> null
    }
    fun langName(code: String): String = java.util.Locale(code).getDisplayLanguage(java.util.Locale.ENGLISH).ifBlank { code.uppercase() }

    /** OkHttp (IPv4 first) with googlevideo links fetched in 10 MB "&range=" pieces (no throttling, no stalls). */
    @OptIn(UnstableApi::class)
    fun dataSource(ua: String, strict: Boolean = false): androidx.media3.datasource.DataSource.Factory {
        val up = OkHttpDataSource.Factory(http).setUserAgent(ua)
        return androidx.media3.datasource.DataSource.Factory { YtChunked(up.createDataSource(), strict) }
    }

    /** For playlists (HLS): their pieces are whole small files, read as they are. */
    @OptIn(UnstableApi::class)
    fun plainSource(ua: String): androidx.media3.datasource.DataSource.Factory = OkHttpDataSource.Factory(http).setUserAgent(ua)

    // ── 0.9.63: the playlist (HLS) that comes with a client's answer ──
    /** video id → (when, playlist address, user agent). */
    private val hlsOf = java.util.concurrent.ConcurrentHashMap<String, Triple<Long, String, String>>()
    /** Songs whose own files are cut after about a minute. */
    private val cut = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Songs whose playlist was refused while playing too: not used again for an hour. */
    private val hlsBad = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Songs playing (or played) from their playlist. */
    val onPlaylist: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private fun hls(videoId: String): Pair<String, String>? {
        val now = System.currentTimeMillis()
        if ((hlsBad[videoId] ?: 0L) > now) return null
        return hlsOf[videoId]?.takeIf { now - it.first < 3 * 3600_000L }?.let { it.second to it.third }
    }
    fun playlistReady(videoId: String) = (cut[videoId]?.let { System.currentTimeMillis() - it < 3 * 3600_000L } == true) && hls(videoId) != null
    /** The playlist when the song's own file is cut (address, user agent); null = play the file, or ask the other sources. */
    suspend fun playlistFor(videoId: String): Pair<String, String>? {
        if (cached(videoId)) return null
        if (!playlistReady(videoId)) {
            if (music(videoId) != null) return null
            // The client that has playlists was left out after refusals: ask it for the playlist only.
            if (!playlistReady(videoId) && !blocked() && videoId !in removed && !wasSlow(videoId) && hlsBad[videoId] == null) {
                streamsFrom("VISIONOS", videoId)
                if (hls(videoId) != null) cut[videoId] = System.currentTimeMillis()
            }
        }
        return if (playlistReady(videoId)) hls(videoId) else null
    }

    private val quick by lazy { http.newBuilder().callTimeout(6, java.util.concurrent.TimeUnit.SECONDS).build() }
    private const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Mobile Safari/537.36"
    private val pipedApis = listOf("https://pipedapi.kavin.rocks", "https://pipedapi.adminforge.de", "https://api.piped.private.coffee")
    private val invidious = listOf("https://inv.nadeko.net", "https://invidious.nerdvpn.de", "https://yewtu.be", "https://invidious.f5.si")
    private fun getJson(url: String): JsonObject? = quick.newCall(Request.Builder().url(url).header("User-Agent", BROWSER_UA).build()).execute().use { r ->
        if (!r.isSuccessful) null else r.body?.string()?.let { Api.json.parseToJsonElement(it) as? JsonObject }
    }

    private fun mirrors(videoId: String): Src? {
        fun s(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
        fun i(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.intOrNull ?: 0
        for (base in pipedApis) {
            val o = runCatching { getJson("$base/streams/$videoId") }.getOrNull() ?: continue
            val vids = ((o["videoStreams"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { it as? JsonObject }.filter { s(it, "url") != null }
            val auds = ((o["audioStreams"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { it as? JsonObject }.filter { s(it, "url") != null && s(it, "mimeType")?.contains("mp4") == true }
            val v = vids.filter { s(it, "mimeType")?.contains("mp4") == true && s(it, "codec")?.startsWith("avc") != false && i(it, "height") in 1..maxHeight }.maxByOrNull { i(it, "height") }
            val a = auds.maxByOrNull { i(it, "bitrate") }
            if (v != null && (a != null || (o["videoStreams"] != null && (v["videoOnly"] as? JsonPrimitive)?.contentOrNull == "false"))) {
                ActLog.add("TRAILER", "$videoId · mirror ${base.substringAfter("//")}")
                return Src(s(v, "url")!!, if ((v["videoOnly"] as? JsonPrimitive)?.contentOrNull == "false") null else s(a!!, "url"), false, BROWSER_UA, i(v, "height"))
            }
            s(o, "hls")?.let { ActLog.add("TRAILER", "$videoId · mirror HLS"); return Src(it, null, true, BROWSER_UA, 0) }
        }
        for (base in invidious) {
            val o = runCatching { getJson("$base/api/v1/videos/$videoId?local=true&fields=formatStreams,adaptiveFormats") }.getOrNull() ?: continue
            fun abs(u: String) = if (u.startsWith("/")) base + u else u
            val ad = ((o["adaptiveFormats"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { it as? JsonObject }.filter { s(it, "url") != null }
            val v = ad.filter { s(it, "type")?.startsWith("video/mp4") == true && s(it, "type")?.contains("avc1") == true &&
                (s(it, "resolution")?.removeSuffix("p")?.toIntOrNull() ?: 0) in 1..maxHeight }.maxByOrNull { s(it, "resolution")?.removeSuffix("p")?.toIntOrNull() ?: 0 }
            val a = ad.filter { s(it, "type")?.startsWith("audio/mp4") == true }.maxByOrNull { s(it, "bitrate")?.toIntOrNull() ?: 0 }
            if (v != null && a != null) { ActLog.add("TRAILER", "$videoId · mirror ${base.substringAfter("//")}"); return Src(abs(s(v, "url")!!), abs(s(a, "url")!!), false, BROWSER_UA, s(v, "resolution")?.removeSuffix("p")?.toIntOrNull() ?: 0) }
            val mux = ((o["formatStreams"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { it as? JsonObject }.lastOrNull { s(it, "url") != null }
            if (mux != null) { ActLog.add("TRAILER", "$videoId · mirror ${base.substringAfter("//")} (one file)"); return Src(abs(s(mux, "url")!!), null, false, BROWSER_UA, 360) }
        }
        return null
    }

    /** YouTube's player request for one client. With [cookie] (0.9.23) it is sent as your signed-in YouTube Music. */
    private fun playerRequest(c: Client, videoId: String, key: String?, visitor: String?, cookie: String? = null): Request {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", c.name); put("clientVersion", c.version); put("hl", "en"); put("gl", "US")
                    if (visitor != null) put("visitorData", visitor)
                    c.extra.forEach { (k, v) -> if (v is Int) put(k, v) else put(k, v.toString()) }
                }
            }
            put("videoId", videoId); put("contentCheckOk", true); put("racyCheckOk", true)
            putJsonObject("playbackContext") { putJsonObject("contentPlaybackContext") { put("html5Preference", "HTML5_PREF_WANTS") } }
        }
        val host = if (cookie != null) YtmAuth.ORIGIN else "https://www.youtube.com"
        val url = "$host/youtubei/v1/player?prettyPrint=false" + (key?.takeIf { cookie == null }?.let { "&key=$it" } ?: "")
        return Request.Builder().url(url)
            .header("User-Agent", c.ua).header("X-YouTube-Client-Name", c.num.toString()).header("X-YouTube-Client-Version", c.version)
            .header("Origin", host).header("Accept-Language", "en-US,en;q=0.9")
            .apply { if (visitor != null) header("X-Goog-Visitor-Id", visitor) }
            .apply { if (cookie != null) YtmAuth.apply(this, cookie) }
            .post(body.toString().toRequestBody(JSONT)).build()
    }

    /** What else a player answer says about a video (Xpress): its subtitles and the small pictures for the timeline. */
    class Caption(val lang: String, val name: String, val url: String, val auto: Boolean)
    class Extras(val captions: List<Caption>, val storyboard: String)
    val extrasOf = java.util.concurrent.ConcurrentHashMap<String, Extras>()
    private fun extras(videoId: String, root: JsonObject) {
        runCatching {
            fun words(e: kotlinx.serialization.json.JsonElement?): String { val o = e as? JsonObject ?: return ""; return (o["simpleText"] as? JsonPrimitive)?.contentOrNull ?: (o["runs"] as? JsonArray)?.joinToString("") { ((it as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull.orEmpty() }.orEmpty() }
            val caps = (((root["captions"] as? JsonObject)?.get("playerCaptionsTracklistRenderer") as? JsonObject)?.get("captionTracks") as? JsonArray).orEmpty().mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val url = (o["baseUrl"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val lang = (o["languageCode"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                Caption(lang, words(o["name"]).ifEmpty { langName(lang.substringBefore('-')) }, if (url.startsWith("/")) "https://www.youtube.com$url" else url, (o["kind"] as? JsonPrimitive)?.contentOrNull == "asr")
            }
            val spec = (((root["storyboards"] as? JsonObject)?.get("playerStoryboardSpecRenderer") as? JsonObject)?.get("spec") as? JsonPrimitive)?.contentOrNull.orEmpty()
            val old = extrasOf[videoId]
            if (extrasOf.size > 200) extrasOf.clear()
            extrasOf[videoId] = Extras(caps.ifEmpty { old?.captions.orEmpty() }, spec.ifEmpty { old?.storyboard.orEmpty() })
        }
    }

    /** The "streamingData" of a player answer, or null when YouTube refuses (the reason goes to the log). */
    private fun playerAnswer(text: String, c: Client, videoId: String, tag: String = ""): JsonObject? {
        val root = Api.json.parseToJsonElement(text).jsonObject
        val ps = root["playabilityStatus"] as? JsonObject
        val status = (ps?.get("status") as? JsonPrimitive)?.contentOrNull
        if (status != "OK") {
            val reason = (ps?.get("reason") as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (reason.isNotBlank()) playReason[videoId] = reason
            ActLog.add("MUSIC", "$videoId · $tag${c.name} · $status · ${reason.take(80)}")
            when (status) {
                "LOGIN_REQUIRED" -> if (tag.isEmpty() && (reason.contains("bot", true) || reason.contains("confirm", true))) blockedUntil = System.currentTimeMillis() + 30_000L
                "UNPLAYABLE", "ERROR" -> if (reason.contains("unavailable", true) || reason.contains("removed", true) || reason.contains("deleted", true)) removed.add(videoId)
            }
            return null
        }
        val sd = root["streamingData"] as? JsonObject
        extras(videoId, root)
        (sd?.get("hlsManifestUrl") as? JsonPrimitive)?.contentOrNull?.let { if (hlsOf.size > 300) hlsOf.clear(); hlsOf[videoId] = Triple(System.currentTimeMillis(), it, c.ua) }
        return sd
    }

    /** YouTube's player answer for one client: its "streamingData", or null when it refuses. */
    private fun streamingData(c: Client, videoId: String, key: String?, visitor: String?): JsonObject? {
        val text = quick.newCall(playerRequest(c, videoId, key, visitor)).execute().use { r -> if (!r.isSuccessful) return null; r.body?.string() } ?: return null
        return playerAnswer(text, c, videoId)
    }

    /** 0.9.23: the same, but the request is really stopped when the caller gives up (the 6 s limit per client). */
    private suspend fun streamingDataNow(c: Client, videoId: String, key: String?, visitor: String?, cookie: String? = null): JsonObject? {
        val tag = if (cookie != null) "signed-in · " else ""
        val (code, text) = await(quick.newCall(playerRequest(c, videoId, key, visitor, cookie)))
        if (text == null) { ActLog.add("MUSIC", "$videoId · $tag${c.name} · " + if (code > 0) "HTTP $code" else "no answer"); return null }
        return playerAnswer(text, c, videoId, tag)
    }

    /** Runs an OkHttp call without blocking a thread; cancelling the coroutine cancels the call. (HTTP code, body or null) */
    private suspend fun await(call: okhttp3.Call): Pair<Int, String?> = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) { if (cont.isActive) cont.resumeWith(Result.success(0 to null)) }
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                val got = response.use { r -> r.code to (if (r.isSuccessful) runCatching { r.body?.string() }.getOrNull() else null) }
                if (cont.isActive) cont.resumeWith(Result.success(got))
            }
        })
    }

    /** 0.9.21: YouTube's "confirm you're not a bot" block: no extra requests until this time. */
    @Volatile var blockedUntil = 0L
    fun blocked() = System.currentTimeMillis() < blockedUntil
    /** Songs YouTube says are gone (deleted / unavailable); hidden from Home. */
    val removed: MutableSet<String> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())

    /** A song's audio: [hi] ≈ 160 kbps (Opus), [lo] ≈ 128 kbps (AAC). [ua] must be sent along. */
    data class MusicSrc(val hi: String?, val lo: String?, val ua: String)
    private val musicCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, MusicSrc>>()

    /** The song's two audio qualities (first client that answers with a working link). Remembered for 3 hours. */
    /** Songs that just failed: asked again only after 40 s, so the player skips them at once instead of retrying ~85 s. */
    private val musicFailed = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Drop a song's saved address (it can stop working when the network changes); the next play asks again. */
    /** 0.9.22: keep an address found elsewhere (the SimpMusic plugin) so the player uses it. */
    fun keep(videoId: String, m: MusicSrc) { clientOf.remove(videoId); musicCache[videoId] = System.currentTimeMillis() to m; musicFailed.remove(videoId) }
    fun cached(videoId: String) = musicCache[videoId]?.let { (at, _) -> System.currentTimeMillis() - at < 3 * 3600_000L } == true
    fun forget(videoId: String) { musicCache.remove(videoId); musicFailed.remove(videoId); musicStreamsCache.remove(videoId); hlsOf.remove(videoId); cut.remove(videoId) }
    /** 0.9.34: which client gave each song's address, and clients whose links YouTube refuses (403 while playing). */
    private val clientOf = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val clientBadUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun clientBad(name: String?) = name != null && (clientBadUntil[name] ?: 0L) > System.currentTimeMillis()
    /** A song's link answered the 1-byte check but YouTube refused it while playing: stop using that client for 6 h. */
    /** 0.9.39: how many times YouTube refused this song while playing. Twice = its other sources are asked instead. */
    private val refusals = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Int>>()
    fun refusedTwice(videoId: String) = refusals[videoId]?.let { (at, n) -> n >= 2 && System.currentTimeMillis() - at < 30 * 60_000L } == true
    fun streamRefused(videoId: String) {
        val now = System.currentTimeMillis()
        refusals[videoId] = now to ((refusals[videoId]?.takeIf { now - it.first < 30 * 60_000L }?.second ?: 0) + 1)
        val c = clientOf.remove(videoId)
        musicCache.remove(videoId); musicFailed.remove(videoId)
        // The playlist was refused as well (twice): the other sources are asked.
        if (c == null && onPlaylist.remove(videoId) && refusedTwice(videoId)) hlsBad[videoId] = now + 3600_000L
        if (c == null || clientBad(c)) return
        // 0.9.61: some songs are refused by every client while others play on. One refused song used to switch a client off
        // for 6 h for all songs; now only for that song. Two different songs within 10 min = the client itself, for 30 min.
        val list = refusedBy.getOrPut(c) { java.util.concurrent.ConcurrentHashMap() }
        list[videoId] = now
        val songs = list.values.count { now - it < 10 * 60_000L }
        if (songs < 2) { ActLog.add("MUSIC", "$videoId · ${c} link refused by YouTube (403 while playing) · other clients for this song"); return }
        clientBadUntil[c] = now + 30 * 60_000L
        clientOf.entries.filter { it.value == c }.forEach { musicCache.remove(it.key) }
        ActLog.add("MUSIC", "$c links refused by YouTube for $songs songs · other clients for the next 30 min")
    }
    private val refusedBy = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<String, Long>>()
    private fun refusedFor(c: String, videoId: String) = refusedBy[c]?.get(videoId)?.let { System.currentTimeMillis() - it < 3 * 3600_000L } == true
    /** 0.9.61: songs whose last lookup ran into slow internet (a client didn't answer in time), not a "no" from YouTube. */
    private val slow = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun wasSlow(videoId: String) = videoId in slow
    /** Connections that stopped answering are closed, so the next try starts with new ones. */
    fun freshConnections() { runCatching { http.connectionPool.evictAll() }; runCatching { Api.http.connectionPool.evictAll() }; runCatching { LiveServer.http.connectionPool.evictAll() } }
    /** 0.9.16: songs on screen get their address ready one by one, so a tap starts at once (at most 4 at a time). */
    private val prefetchScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private var prefetchJob: kotlinx.coroutines.Job? = null
    fun prefetchMusic(ids: List<String>) {
        val todo = ids.distinct().filter { musicCache[it]?.let { (at, _) -> System.currentTimeMillis() - at < 3 * 3600_000L } != true }.take(2)
        if (todo.isEmpty() || blocked()) return
        prefetchJob?.cancel()
        prefetchJob = prefetchScope.launch { todo.forEach { if (!blocked()) runCatching { music(it) } } }
    }

    /** 0.9.23: why a song's last lookup found nothing (shown with "Couldn't play — skipped" and in the log). */
    val lastReason = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** 0.9.23: each YouTube client gets at most 6 s, the whole lookup at most 15 s (before: ~27 s per try). */
    const val CLIENT_MS = 6_000L
    const val LOOKUP_MS = 15_000L

    /** 0.9.21: clients are asked one at a time (not 4 at once) so YouTube doesn't see a burst; a tap ([force]) ignores the failed-memory. */
    suspend fun music(videoId: String, force: Boolean = false): MusicSrc? = withContext(Dispatchers.IO) {
        musicCache[videoId]?.let { (at, m) -> if (System.currentTimeMillis() - at < 3 * 3600_000L && !clientBad(clientOf[videoId])) return@withContext m }
        if (!force) musicFailed[videoId]?.let { if (System.currentTimeMillis() - it < 40_000L) return@withContext null }
        val t0 = System.currentTimeMillis()
        val deadline = t0 + LOOKUP_MS
        val (key, visitor) = watchConfig(videoId)
        val tried = mutableListOf<String>()
        // 0.9.39: refused clients are left out (their links pass the 1-byte check and are refused again while playing),
        // so the song reaches its other sources (JioSaavn).
        slow.remove(videoId)
        var late = false
        for (c in clients.filterNot { clientBad(it.name) || refusedFor(it.name, videoId) }) {
            if (blocked()) break
            val left = deadline - System.currentTimeMillis()
            if (left < 1_000L) { tried += "15 s used up"; break }
            val c0 = System.currentTimeMillis()
            val m = kotlinx.coroutines.withTimeoutOrNull(minOf(CLIENT_MS, left)) { runCatching { musicFrom(c, videoId, key, visitor, null) }.getOrNull() }
            val took = System.currentTimeMillis() - c0
            if (m != null) {
                musicCache[videoId] = System.currentTimeMillis() to m
                clientOf[videoId] = c.name
                lastReason.remove(videoId)
                ActLog.add("MUSIC", "$videoId · ${c.name} · ${if (m.hi != null) "160" else "-"}/${if (m.lo != null) "128" else "-"} kbps · ${took} ms (lookup ${System.currentTimeMillis() - t0} ms)")
                return@withContext m
            }
            // The answer came with a playlist: the same song, whole. The other clients' files are cut the same way.
            if (hls(videoId) != null) {
                cut[videoId] = System.currentTimeMillis(); musicFailed[videoId] = System.currentTimeMillis()
                lastReason[videoId] = "file cut after a minute"
                ActLog.add("MUSIC", "$videoId · ${c.name} · file is cut, playlist instead · ${System.currentTimeMillis() - t0} ms")
                return@withContext null
            }
            if (took >= minOf(CLIENT_MS, left) - 50) late = true
            tried += "${c.name} ${if (took >= minOf(CLIENT_MS, left) - 50) "timed out" else "no"} ${took} ms"
            if (videoId in removed) break
        }
        if (late && !blocked() && videoId !in removed) slow.add(videoId)
        lastReason[videoId] = when {
            videoId in removed -> "YouTube says the song was removed"
            blocked() -> "YouTube asked to confirm it's not a bot"
            else -> "no YouTube client gave audio"
        }
        ActLog.add("MUSIC", "$videoId · no audio in ${System.currentTimeMillis() - t0} ms · ${tried.joinToString(", ")}" + if (blocked()) " (limited)" else "")
        if (!blocked()) musicFailed[videoId] = System.currentTimeMillis()
        null
    }

    /** One client's two audio qualities with links that answer (both checked at the same time), or null. */
    private suspend fun musicFrom(c: Client, videoId: String, key: String?, visitor: String?, cookie: String?): MusicSrc? {
        val sd = streamingDataNow(c, videoId, key, visitor, cookie) ?: return null
        fun s(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
        fun i(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.intOrNull ?: 0
        fun def(o: JsonObject) = ((o["audioTrack"] as? JsonObject)?.get("audioIsDefault") as? JsonPrimitive)?.contentOrNull != "false"
        val all = ((sd["adaptiveFormats"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { it as? JsonObject }
            .filter { s(it, "mimeType")?.startsWith("audio/") == true && def(it) }
        val ad = all.filter { s(it, "url") != null }
        if (ad.isEmpty() && all.any { s(it, "signatureCipher") != null || s(it, "cipher") != null }) {
            // Scrambled links need YouTube's page script to unscramble; not done here.
            ActLog.add("MUSIC", "$videoId · ${if (cookie != null) "signed-in · " else ""}${c.name} · only scrambled audio links")
            return null
        }
        val hi = ad.firstOrNull { i(it, "itag") == 251 } ?: ad.filter { s(it, "mimeType")?.contains("opus") == true }.maxByOrNull { i(it, "bitrate") }
        val lo = ad.firstOrNull { i(it, "itag") == 140 } ?: ad.filter { s(it, "mimeType")?.startsWith("audio/mp4") == true }.maxByOrNull { i(it, "bitrate") }
        if (hi == null && lo == null) return null
        val (h, l) = coroutineScope {
            val a = async { hi?.let { alive(s(it, "url")!!, c.ua) } }
            val b = async { lo?.let { alive(s(it, "url")!!, c.ua) } }
            a.await() to b.await()
        }
        if (h == null && l == null) { ActLog.add("MUSIC", "$videoId · ${c.name} · links didn't answer"); return null }
        return MusicSrc(h, l, c.ua)
    }

    /** 0.9.23: clients that accept your YouTube Music sign-in (cookies already saved on this phone). */
    private val signedClients = listOf(
        Client("WEB_REMIX", 67, YtMusic.CLIENT_VERSION, BROWSER_UA, emptyMap()),
        Client("TVHTML5", 7, "7.20250219.14.00", "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version", emptyMap()),
    )

    /** 0.9.23: when the anonymous clients fail, ask once more as your signed-in YouTube Music (6 s per client). */
    suspend fun musicSignedIn(videoId: String): MusicSrc? = withContext(Dispatchers.IO) {
        val cookie = MusicAccount.activeCookie()
        if (cookie.isNullOrBlank() || YtmAuth.sapisidHash(cookie) == null) { ActLog.add("MUSIC", "$videoId · signed-in · skipped (not signed in)"); return@withContext null }
        val t0 = System.currentTimeMillis()
        val visitor = watchCfg?.third
        for (c in signedClients) {
            val m = kotlinx.coroutines.withTimeoutOrNull(CLIENT_MS) { runCatching { musicFrom(c, videoId, null, visitor, cookie) }.getOrNull() }
            if (m != null) {
                keep(videoId, m); lastReason.remove(videoId)
                ActLog.add("MUSIC", "$videoId · signed-in · ${c.name} · ${System.currentTimeMillis() - t0} ms")
                return@withContext m
            }
        }
        ActLog.add("MUSIC", "$videoId · signed-in · no audio in ${System.currentTimeMillis() - t0} ms")
        null
    }

    // ── Xpress (XpressSource.kt): the same requests, one client at a time ──
    /** YouTube's own words for the last refusal of a video ("Private video", "Sign in to confirm your age"…). */
    val playReason = java.util.concurrent.ConcurrentHashMap<String, String>()
    val clientNames: List<String> get() = clients.map { it.name }
    /** One client's user agent and "streamingData" for a video, or null when it refuses or takes over 6 s. */
    suspend fun streamsFrom(name: String, videoId: String): Pair<String, JsonObject>? = withContext(Dispatchers.IO) {
        val c = clients.firstOrNull { it.name == name } ?: return@withContext null
        if (blocked()) return@withContext null
        val (key, visitor) = watchConfig(videoId)
        val sd = kotlinx.coroutines.withTimeoutOrNull(CLIENT_MS) {
            try { streamingDataNow(c, videoId, key, visitor) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        }
        sd?.let { c.ua to it }
    }
    /** The link (or one of its backup servers) that answers, or null. */
    suspend fun aliveLink(url: String, ua: String): String? = withContext(Dispatchers.IO) { alive(url, ua) }

    data class Format(
        val itag: Int, val url: String, val mime: String, val codecs: String, val bitrate: Int,
        val width: Int, val height: Int, val fps: Int, val initRange: LongRange?,
        val indexRange: LongRange?, val contentLength: Long,
    )
    /** User agent the DASH pieces are fetched with (the client that answered). */
    @Volatile var musicUa: String = "Mozilla/5.0"
    data class MusicStreams(
        val audioHi: Format?, val audioLo: Format?, val videos: List<Format>,
        val ua: String, val durationMs: Long,
    )
    private val musicStreamsCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, MusicStreams?>>()

    /** Audio and adaptive video formats for the same YouTube item, cached for three hours. */
    suspend fun musicStreams(videoId: String): MusicStreams? = withContext(Dispatchers.IO) {
        musicStreamsCache[videoId]?.let { (at, value) ->
            if (System.currentTimeMillis() - at < 3 * 3600_000L) return@withContext value
        }
        val (key, visitor) = watchConfig(videoId)
        val got = coroutineScope {
            clients.map { client -> async { client to runCatching { streamingData(client, videoId, key, visitor) }.getOrNull() } }.awaitAll()
        }
        for ((client, data) in got) {
            data ?: continue
            fun str(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
            fun num(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.longOrNull ?: 0L
            fun rng(o: JsonObject, k: String): LongRange? {
                val r = o[k] as? JsonObject ?: return null
                val start = num(r, "start"); val end = num(r, "end")
                return if (end >= start && end > 0) start..end else null
            }
            fun fmt(o: JsonObject): Format? {
                val url = str(o, "url") ?: return null
                val mime = str(o, "mimeType").orEmpty()
                val codecs = Regex("codecs=\"([^\"]+)\"").find(mime)?.groupValues?.getOrNull(1)
                    ?: str(o, "codecs").orEmpty()
                return Format(num(o, "itag").toInt(), url, mime, codecs, num(o, "bitrate").toInt(),
                    num(o, "width").toInt(), num(o, "height").toInt(), num(o, "fps").toInt(),
                    rng(o, "initRange"), rng(o, "indexRange"), num(o, "contentLength"))
            }
            val adaptive = ((data["adaptiveFormats"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { it as? JsonObject }
            val audio = adaptive.mapNotNull(::fmt).filter { it.mime.startsWith("audio/") }
            val hiRaw = audio.firstOrNull { it.itag == 251 } ?: audio.filter { it.codecs.contains("opus", true) }.maxByOrNull { it.bitrate }
            val loRaw = audio.firstOrNull { it.itag == 140 } ?: audio.filter { it.mime.startsWith("audio/mp4") }.maxByOrNull { it.bitrate }
            val videoAll = adaptive.mapNotNull(::fmt).filter { it.mime.startsWith("video/") && it.height > 0 }
            val avc = videoAll.filter { it.codecs.contains("avc1", true) }
            val chosen = (if (avc.isNotEmpty()) avc else videoAll.filter { it.codecs.contains("vp9", true) })
                .distinctBy { it.itag }.sortedBy { it.height }
            val hi = hiRaw?.let { raw -> alive(raw.url, client.ua)?.let { raw.copy(url = it) } }
            val lo = loRaw?.let { raw -> alive(raw.url, client.ua)?.let { raw.copy(url = it) } }
            val liveVideos = coroutineScope { chosen.map { raw -> async { alive(raw.url, client.ua)?.let { raw.copy(url = it) } } }.awaitAll().filterNotNull() }
            if (hi == null && lo == null && liveVideos.isEmpty()) continue
            val durationMs = adaptive.mapNotNull { (it["approxDurationMs"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() }.maxOrNull() ?: 0L
            val out = MusicStreams(hi, lo, liveVideos, client.ua, durationMs)
            musicUa = client.ua
            musicStreamsCache[videoId] = System.currentTimeMillis() to out
            ActLog.add("MUSIC", videoId + " · adaptive video formats " + liveVideos.size)
            return@withContext out
        }
        musicStreamsCache[videoId] = System.currentTimeMillis() to null
        null
    }

    /**
     * One DASH manifest (in memory) with the song's audio and every picture size of its video, so the player can turn the
     * picture on / off and change its size at the same second without reloading (Song ↔ Video, portrait ↔ full screen).
     */
    suspend fun dashManifest(videoId: String, hiAudio: Boolean): String? {
        val m = musicStreams(videoId) ?: return null
        val audio = (if (hiAudio) m.audioHi ?: m.audioLo else m.audioLo ?: m.audioHi)?.takeIf { it.initRange != null && it.indexRange != null } ?: return null
        val videos = m.videos.filter { it.initRange != null && it.indexRange != null }
        fun esc(u: String) = u.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")
        fun rep(f: Format, video: Boolean) = buildString {
            append("<Representation id=\"${f.itag}\" codecs=\"${f.codecs}\" bandwidth=\"${f.bitrate.coerceAtLeast(1)}\"")
            if (video) append(" width=\"${f.width}\" height=\"${f.height}\" frameRate=\"${f.fps.coerceAtLeast(1)}\"") else append(" audioSamplingRate=\"48000\"")
            append("><BaseURL>").append(esc(f.url)).append("</BaseURL>")
            append("<SegmentBase indexRange=\"${f.indexRange!!.first}-${f.indexRange.last}\"><Initialization range=\"${f.initRange!!.first}-${f.initRange.last}\"/></SegmentBase></Representation>")
        }
        val secs = (m.durationMs.coerceAtLeast(1000)) / 1000.0
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\" profiles=\"urn:mpeg:dash:profile:isoff-on-demand:2011\" type=\"static\" minBufferTime=\"PT1.5S\" mediaPresentationDuration=\"PT${secs}S\"><Period>")
            append("<AdaptationSet id=\"0\" contentType=\"audio\" mimeType=\"${audio.mime.substringBefore(';')}\" subsegmentAlignment=\"true\">").append(rep(audio, false)).append("</AdaptationSet>")
            if (videos.isNotEmpty()) {
                append("<AdaptationSet id=\"1\" contentType=\"video\" mimeType=\"${videos.first().mime.substringBefore(';')}\" subsegmentAlignment=\"true\">")
                videos.forEach { append(rep(it, true)) }
                append("</AdaptationSet>")
            }
            append("</Period></MPD>")
        }
    }

    /** One client's playable choices, best first: video + default-language audio, one muxed file, HLS. */
    private fun ask(c: Client, videoId: String, key: String?, visitor: String?): List<Src> {
        val sd = streamingData(c, videoId, key, visitor) ?: return emptyList()
        val out = mutableListOf<Src>()
        fun s(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
        fun i(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.intOrNull ?: 0
        fun l(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.longOrNull ?: 0L
        // The original soundtrack, not a dubbed one (formats without track info count as the original).
        fun isDefault(o: JsonObject) = ((o["audioTrack"] as? JsonObject)?.get("audioIsDefault") as? JsonPrimitive)?.contentOrNull != "false"
        val adaptive = ((sd["adaptiveFormats"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { it as? JsonObject }.filter { s(it, "url") != null }
        val video = adaptive.filter { s(it, "mimeType")?.startsWith("video/mp4") == true && s(it, "mimeType")?.contains("avc1") == true && i(it, "height") in 1..maxHeight }
            .maxWithOrNull(compareBy({ i(it, "height") }, { l(it, "bitrate") }))
        fun track(o: JsonObject) = o["audioTrack"] as? JsonObject
        fun lang(o: JsonObject) = track(o)?.let { s(it, "id") }?.substringBefore('.')?.substringBefore('-')?.lowercase()
        // Your language first (a dubbed track), then the original soundtrack.
        val prefs = prefLangs
        fun prefScore(o: JsonObject): Int { val i = lang(o)?.let { prefs.indexOf(it) } ?: -1; return if (i < 0) 0 else 100 - i }
        val audios = adaptive.filter { s(it, "mimeType")?.startsWith("audio/mp4") == true }
        val audio = audios.maxWithOrNull(compareBy({ prefScore(it) }, { isDefault(it) }, { l(it, "bitrate") }))
        val tracks = audios.filter { track(it) != null }.groupBy { lang(it) ?: "" }.mapNotNull { (_, g) ->
            val best = g.maxByOrNull { l(it, "bitrate") } ?: return@mapNotNull null
            (track(best)?.let { s(it, "displayName") } ?: "Audio") to s(best, "url")!!
        }
        if (video != null && audio != null) out += Src(s(video, "url")!!, s(audio, "url")!!, false, c.ua, i(video, "height"),
            tracks = if (tracks.size > 1) tracks else emptyList(), audioName = track(audio)?.let { s(it, "displayName") })
        // One file with both (usually 360p), then the HLS playlist (iPhone / visionOS clients).
        val muxed = ((sd["formats"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { it as? JsonObject }.filter { s(it, "url") != null }.maxByOrNull { i(it, "height") }
        s(sd, "hlsManifestUrl")?.let { out += Src(it, null, true, c.ua, 0) }
        if (muxed != null) out += Src(s(muxed, "url")!!, null, false, c.ua, i(muxed, "height"))
        return out
    }
}

/**
 * googlevideo links read in 10 MB pieces with YouTube's own "&range=start-end" (one long download gets throttled or
 * cut). Other links pass straight through.
 */
@OptIn(UnstableApi::class)
internal class YtChunked(private val up: androidx.media3.datasource.DataSource, private val strict: Boolean = false) : androidx.media3.datasource.DataSource {
    private val chunk = 10L * 1024 * 1024
    private var yt = false
    private var spec: androidx.media3.datasource.DataSpec? = null
    private var pos = 0L
    private var left = androidx.media3.common.C.LENGTH_UNSET.toLong()
    private var chunkEnd = 0L
    private var inChunk = 0L

    override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) = up.addTransferListener(transferListener)

    override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long {
        yt = dataSpec.uri.host.orEmpty().contains("googlevideo.com") && dataSpec.uri.path == "/videoplayback" && dataSpec.uri.getQueryParameter("range") == null
        if (!yt) return up.open(dataSpec)
        spec = dataSpec; pos = dataSpec.position
        val clen = dataSpec.uri.getQueryParameter("clen")?.toLongOrNull()
        left = when {
            dataSpec.length != androidx.media3.common.C.LENGTH_UNSET.toLong() -> dataSpec.length
            clen != null -> (clen - pos).coerceAtLeast(0)
            else -> androidx.media3.common.C.LENGTH_UNSET.toLong()
        }
        openChunk()
        return left
    }

    private fun openChunk() {
        val s = spec!!
        val unset = androidx.media3.common.C.LENGTH_UNSET.toLong()
        chunkEnd = if (left != unset) minOf(pos + chunk, pos + left) - 1 else pos + chunk - 1
        val uri = s.uri.buildUpon().appendQueryParameter("range", "$pos-$chunkEnd").build()
        inChunk = 0
        up.open(s.buildUpon().setUri(uri).setPosition(0).setLength(unset).build())
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!yt) return up.read(buffer, offset, length)
        val unset = androidx.media3.common.C.LENGTH_UNSET.toLong()
        if (left == 0L) return androidx.media3.common.C.RESULT_END_OF_INPUT
        var n = up.read(buffer, offset, length)
        if (n == androidx.media3.common.C.RESULT_END_OF_INPUT) {
            up.close()
            // Xpress: a piece that stops early in the middle of the file is an error. Taken for the end, the player waited for ever without a word.
            if (strict && left > 0 && inChunk < chunkEnd - pos + 1) throw java.io.IOException("piece cut after $inChunk of ${chunkEnd - pos + 1} bytes")
            // A short piece means the file ended.
            if (inChunk < chunkEnd - pos + 1 || (left != unset && left <= 0)) return androidx.media3.common.C.RESULT_END_OF_INPUT
            pos += inChunk
            openChunk()
            n = up.read(buffer, offset, length)
            if (n == androidx.media3.common.C.RESULT_END_OF_INPUT) return n
        }
        inChunk += n
        if (left != unset) left -= n
        return n
    }

    override fun getUri() = up.uri
    override fun getResponseHeaders() = up.responseHeaders
    override fun close() { up.close() }
}

/**
 * Plays a [YtDirect.Src] without any controls. [crop] fills the box (sides or top cut), otherwise the whole picture
 * fits; [zoom] enlarges it further. Starts muted when [muted]; [onPlaying] at the first picture.
 */
@OptIn(UnstableApi::class)
@Composable
fun DirectTrailer(
    src: YtDirect.Src, muted: Boolean, modifier: Modifier = Modifier, crop: Boolean = true, zoom: Float = 1f, noBars: Boolean = false,
    onPlaying: () -> Unit = {}, onEnded: () -> Unit = {}, onError: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val playing by rememberUpdatedState(onPlaying)
    val ended by rememberUpdatedState(onEnded)
    val failed by rememberUpdatedState(onError)
    val player = remember(src) {
        val source: MediaSource = YtDirect.source(src)
        // A small buffer: trailers start fast and leave memory for the app (and the movie, on TV).
        val load = DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 15_000, 800, 1_500).build()
        // TV 0.8.4: one trailer player for the whole app (made once, reused for every trailer) instead of a new one each time.
        (if (BuildConfig.IS_TV) TvTrailerPlayer.get(ctx, src) else ExoPlayer.Builder(ctx).setLoadControl(load).build()).apply {
            setMediaSource(source); repeatMode = Player.REPEAT_MODE_OFF; volume = if (muted) 0f else 1f
            prepare(); playWhenReady = true
        }
    }
    LaunchedEffect(muted) { player.volume = if (muted) 0f else 1f }
    // The movie is starting (player opened): the trailer stops downloading at once and keeps its last frame on screen,
    // so the internet is free for the movie.
    val hold by TrailerHold.on.collectAsState()
    if (!BuildConfig.IS_TV) KeepScreenOn(!muted)
    LaunchedEffect(hold) { if (hold) { player.playWhenReady = false; player.stop() } }
    // Invisible over the backdrop until the first picture, then a 420 ms fade in (never a black box).
    val shown = remember(src) { androidx.compose.animation.core.Animatable(0f) }
    var first by remember(src) { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(first) { if (first) shown.animateTo(1f, androidx.compose.animation.core.tween(420)) }
    val view = remember { arrayOfNulls<TextureView>(1) }
    fun fit(tv: TextureView, vs: VideoSize) {
        val w = tv.width.toFloat(); val h = tv.height.toFloat()
        if (w <= 0f || h <= 0f || vs.width <= 0 || vs.height <= 0) return
        val a = vs.width * vs.pixelWidthHeightRatio / vs.height
        val box = w / h
        val m = Matrix()
        if (crop) { if (a > box) m.setScale(a / box, 1f, w / 2, h / 2) else m.setScale(1f, box / a, w / 2, h / 2) }
        else { if (a > box) m.setScale(1f, box / a, w / 2, h / 2) else m.setScale(a / box, 1f, w / 2, h / 2) }
        tv.setTransform(m)
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onRenderedFirstFrame() { first = true; playing() }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) ended() }
            override fun onPlayerError(error: PlaybackException) { ActLog.add("TRAILER", "play error ${error.errorCodeName}"); failed() }
            override fun onVideoSizeChanged(videoSize: VideoSize) { view[0]?.let { fit(it, videoSize) } }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); if (BuildConfig.IS_TV) TvTrailerPlayer.park(player, src) else player.release() }
    }
    // Bars inside the video: a few tiny pictures are looked at, and what is black in every one of them is cut away.
    val cut = remember(src) { androidx.compose.animation.core.Animatable(1f) }
    if (noBars) LaunchedEffect(first) {
        if (!first) return@LaunchedEffect
        var least = 1f; var seen = 0
        for (i in 0 until 12) {
            kotlinx.coroutines.delay(if (i < 4) 450L else 900L)
            val b = view[0]?.takeIf { it.isAvailable }?.let { runCatching { it.getBitmap(48, 54) }.getOrNull() } ?: continue
            val bar = withContext(Dispatchers.Default) { barsOf(b).also { b.recycle() } } ?: continue   // a dark scene says nothing
            least = minOf(least, bar); seen++
            if (least < 0.02f) break
            if (seen >= 3) { cut.animateTo((1f / (1f - 2f * least)).coerceIn(1f, 1.42f), androidx.compose.animation.core.tween(380)); if (seen >= 5) break }
        }
        if (least < 0.02f && cut.value != 1f) cut.animateTo(1f, androidx.compose.animation.core.tween(300))
    }
    AndroidView(
        factory = { c ->
            TextureView(c).also { tv ->
                view[0] = tv
                tv.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> fit(v as TextureView, player.videoSize) }
                player.setVideoTextureView(tv)
            }
        },
        modifier = modifier.graphicsLayer { scaleX = zoom * cut.value; scaleY = zoom * cut.value; alpha = shown.value },
    )
}


/** How much of the picture's height is black at the top and at the bottom alike (0 … 0.3); null = the whole picture is dark. */
private fun barsOf(b: android.graphics.Bitmap): Float? {
    val w = b.width; val h = b.height; val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
    fun lit(y: Int): Boolean { var n = 0; for (x in 2 until w - 2) { val p = px[y * w + x]; if (maxOf((p shr 16) and 255, (p shr 8) and 255, p and 255) > 26) n++ }; return n > 2 }
    val top = (0 until h).firstOrNull { lit(it) } ?: return null
    val bottom = h - 1 - (h - 1 downTo 0).first { lit(it) }
    if (top > h * 0.3f || bottom > h * 0.3f) return null
    return minOf(top, bottom).toFloat() / h
}

/** True while the video player is open: every trailer stops (and stops downloading), keeping its frame. */
object TrailerHold { val on = kotlinx.coroutines.flow.MutableStateFlow(false) }


/** TV 0.8.4: the single reused trailer player (stopped, never released, when a trailer goes away). */
object TvTrailerPlayer {
    private var p: ExoPlayer? = null
    /** The trailer now using it: a trailer that goes away stops the player only if it is still its own. */
    private var owner: Any? = null
    fun get(ctx: android.content.Context, who: Any): ExoPlayer = (p ?: ExoPlayer.Builder(ctx.applicationContext)
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 15_000, 800, 1_500).build()).build().also { p = it })
        .also { owner = who }
    fun park(pl: ExoPlayer, who: Any) {
        if (owner !== who) return
        owner = null
        runCatching { pl.playWhenReady = false; pl.stop(); pl.clearMediaItems(); pl.clearVideoSurface() }
    }
}
