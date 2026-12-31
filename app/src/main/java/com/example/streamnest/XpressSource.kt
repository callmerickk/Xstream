package com.example.streamnest

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.DefaultDashChunkSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Xpress: where a video comes from. Only Xstream's own direct source (YtDirect.kt, the one Music uses).
 * All picture sizes and every audio language go into ONE manifest, so the player changes quality by itself ("Auto") or on
 * request without loading the video again. To add another source later: return another [Found] from [find].
 */
@OptIn(UnstableApi::class)
object XpressSource {
    /** [from] = the client that gave it. [lang] = the original audio language ("" = only one). [adaptive] = Auto works. */
    class Found(val source: MediaSource, val from: String, val adaptive: Boolean, val lang: String = "", val langs: List<Pair<String, String>> = emptyList(), val how: String = "file")

    /** Clients whose links were refused while playing (403): left out for 30 minutes. */
    private val badUntil = ConcurrentHashMap<String, Long>()
    /** On some networks YouTube refuses the files but not the playlist: known for 20 minutes, so the next videos start without asking again. */
    private val cutUntil = ConcurrentHashMap<String, Long>()
    fun refused(from: String) { badUntil[from] = System.currentTimeMillis() + 30 * 60_000L; ActLog.add("XPRESS", "$from links refused while playing · left out for 30 min") }

    /** [avoid]: sources that already failed for this video. */
    suspend fun find(videoId: String, avoid: Set<String>): Found? {
        // The emulator check: YouTube refuses its server, so a small test film of our own plays there.
        if (BuildConfig.SMOKE) return Found(androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(YtDirect.plainSource("Xpress")).createMediaSource(MediaItem.fromUri("http://10.0.2.2:8077/t.mp4")), "test", false, if (videoId == "aaa") "hi" else "en", if (videoId == "aaa") listOf("hi" to "Hindi", "te" to "Telugu") else emptyList())
        val t0 = System.currentTimeMillis()
        val now = t0
        for (name in YtDirect.clientNames) {
            if (name in avoid || (badUntil[name] ?: 0L) > now) continue
            if (YtDirect.blocked() || System.currentTimeMillis() - t0 > YtDirect.LOOKUP_MS) break
            val (ua, sd) = YtDirect.streamsFrom(name, videoId) ?: continue
            // "NAME file": only that client's files stood still, its playlist is still good.
            val f = (if ("$name file" in avoid || ((cutUntil[name] ?: 0L) > now && sd.s("hlsManifestUrl") != null)) null else dash(name, ua, sd, videoId)) ?: (if ("$name playlist" in avoid) null else hls(name, ua, sd))
            if (f != null) { ActLog.add("XPRESS", "$videoId · $name · ${f.how} · ${if (f.adaptive) "all sizes" else "one size"} · ${System.currentTimeMillis() - t0} ms"); return f }
        }
        // Last: one fixed size, also from the public mirrors (the way trailers are found).
        if ("trailer way" !in avoid && !YtDirect.blocked()) YtDirect.resolve(videoId)?.let { s ->
            ActLog.add("XPRESS", "$videoId · trailer way · ${if (s.hls) "playlist" else "${s.height}p"} · ${System.currentTimeMillis() - t0} ms")
            return Found(YtDirect.source(s), "trailer way", s.hls)
        }
        ActLog.add("XPRESS", "$videoId · nothing playable · ${YtDirect.playReason[videoId].orEmpty().take(80)} · ${System.currentTimeMillis() - t0} ms")
        return null
    }

    /** The video itself can't be watched (private, removed, only for adults, not here): another player wouldn't help. */
    fun gone(videoId: String): Boolean { val r = YtDirect.playReason[videoId].orEmpty(); return !r.contains("bot", true) && listOf("private", "country", "unavailable", "removed", "deleted", "age").any { r.contains(it, true) } }

    fun limited(videoId: String) = YtDirect.blocked() || YtDirect.playReason[videoId].orEmpty().contains("bot", true)

    /** Why nothing played, in plain words. */
    fun why(videoId: String): String {
        val r = YtDirect.playReason[videoId].orEmpty()
        return when {
            YtDirect.blocked() || r.contains("bot", true) -> "YouTube is limiting requests right now. Try again in a minute."
            r.contains("age", true) -> "YouTube only shows this video to adults who are signed in."
            r.contains("private", true) -> "This video is private."
            r.contains("country", true) -> "This video isn't available in your country."
            r.contains("unavailable", true) || r.contains("removed", true) || r.contains("deleted", true) -> "This video isn't available any more."
            else -> "No working link was found for this video."
        }
    }

    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.n(k: String) = (this[k] as? JsonPrimitive)?.longOrNull ?: 0L
    private fun range(o: JsonObject, k: String): String? = (o[k] as? JsonObject)?.let { r -> r.s("end")?.let { "${r.s("start") ?: "0"}-$it" } }

    private fun hls(name: String, ua: String, sd: JsonObject): Found? =
        sd.s("hlsManifestUrl")?.let { Found(HlsMediaSource.Factory(YtDirect.plainSource(ua)).setLoadErrorHandlingPolicy(NoRepeat).createMediaSource(MediaItem.fromUri(it)), name, true, original(sd), how = "playlist") }

    /** The video's own language ("en", "hi"…), "" when it has only one soundtrack. */
    private fun original(sd: JsonObject): String = (sd["adaptiveFormats"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.get("audioTrack") as? JsonObject }
        .firstOrNull { it.s("audioIsDefault") == "true" }?.s("id")?.substringBefore('.').orEmpty()

    private suspend fun dash(name: String, ua: String, sd: JsonObject, videoId: String): Found? {
        val all = (sd["adaptiveFormats"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .filter { it.s("url") != null && it.s("mimeType") != null && range(it, "initRange") != null && range(it, "indexRange") != null }
        fun codecs(o: JsonObject) = Regex("codecs=\"([^\"]+)\"").find(o.s("mimeType").orEmpty())?.groupValues?.get(1).orEmpty()
        val avc = all.filter { it.s("mimeType")!!.startsWith("video/mp4") && codecs(it).startsWith("avc1") }.distinctBy { it.n("itag") }
        // VP9 only for what H.264 doesn't have (above 1080p), HDR left out.
        val top = avc.maxOfOrNull { minOf(it.n("width"), it.n("height")) } ?: 0L
        val vp9 = all.filter { it.s("mimeType")!!.startsWith("video/webm") && codecs(it).let { c -> c == "vp9" || c.startsWith("vp09.00") } && minOf(it.n("width"), it.n("height")) > top }.distinctBy { it.n("itag") }
        fun track(o: JsonObject) = o["audioTrack"] as? JsonObject
        fun lang(o: JsonObject) = track(o)?.s("id")?.substringBefore('.').orEmpty()
        val sound = all.filter { it.s("mimeType")!!.startsWith("audio/") && it.s("isDrc") != "true" }.groupBy(::lang).mapValues { (_, g) ->
            g.filter { it.s("mimeType")!!.startsWith("audio/mp4") }.maxByOrNull { it.n("bitrate") } ?: g.maxByOrNull { it.n("bitrate") }!!
        }
        if ((avc.isEmpty() && vp9.isEmpty()) || sound.isEmpty()) return null
        val original = sound.entries.firstOrNull { track(it.value)?.s("audioIsDefault") == "true" }?.key ?: sound.keys.first()
        // The best picture and the sound are checked at their last byte (and moved to a server that answers). YouTube cuts
        // these files after about a minute on some connections: then the playlist of the same answer plays instead.
        val best = avc.maxByOrNull { it.n("height") * 100 + it.n("fps") } ?: vp9.first()
        val fixed = HashMap<String, String>()
        for (o in listOf(best, sound.getValue(original))) {
            val u = o.s("url")!!
            fixed[u] = YtDirect.aliveLink(u, ua) ?: run { cutUntil[name] = System.currentTimeMillis() + 20 * 60_000L; ActLog.add("XPRESS", "$videoId · $name · file is cut or didn't answer · playlist for 20 min"); return null }
        }
        val secs = (all.maxOf { it.n("approxDurationMs") }.coerceAtLeast(1000L)) / 1000.0
        fun esc(u: String) = u.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")
        fun rep(o: JsonObject, extra: String) = "<Representation id=\"${lang(o)}${o.n("itag")}\" codecs=\"${codecs(o)}\" bandwidth=\"${o.n("bitrate").coerceAtLeast(1)}\" $extra>" +
            "<BaseURL>${esc(fixed[o.s("url")!!] ?: o.s("url")!!)}</BaseURL><SegmentBase indexRange=\"${range(o, "indexRange")}\"><Initialization range=\"${range(o, "initRange")}\"/></SegmentBase></Representation>"
        fun mime(o: JsonObject) = o.s("mimeType")!!.substringBefore(';')
        val xml = buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\" profiles=\"urn:mpeg:dash:profile:isoff-on-demand:2011\" type=\"static\" minBufferTime=\"PT1.5S\" mediaPresentationDuration=\"PT${secs}S\"><Period>")
            var id = 0
            for (g in listOf(avc, vp9)) if (g.isNotEmpty()) {
                append("<AdaptationSet id=\"${id++}\" contentType=\"video\" mimeType=\"${mime(g[0])}\" subsegmentAlignment=\"true\">")
                g.sortedBy { it.n("bitrate") }.forEach { append(rep(it, "width=\"${it.n("width")}\" height=\"${it.n("height")}\" frameRate=\"${it.n("fps").coerceAtLeast(1)}\"")) }
                append("</AdaptationSet>")
            }
            for ((l, o) in sound) {
                append("<AdaptationSet id=\"${id++}\" contentType=\"audio\" mimeType=\"${mime(o)}\"${if (l.isEmpty()) "" else " lang=\"$l\""} subsegmentAlignment=\"true\">")
                append(rep(o, "audioSamplingRate=\"${o.n("audioSampleRate").takeIf { it > 0 } ?: 44100}\"")).append("</AdaptationSet>")
            }
            append("</Period></MPD>")
        }
        val uri = android.net.Uri.parse("https://www.youtube.com/watch?v=$videoId")
        val manifest = runCatching { DashManifestParser().parse(uri, xml.byteInputStream()) }
            .onFailure { ActLog.add("XPRESS", "$videoId · $name · manifest: ${it.message?.take(80)}") }.getOrNull() ?: return null
        val src = DashMediaSource.Factory(DefaultDashChunkSource.Factory(YtDirect.dataSource(ua, strict = true)), null).setLoadErrorHandlingPolicy(NoRepeat)
            .createMediaSource(manifest, MediaItem.fromUri(uri))
        val names = if (sound.size < 2) emptyList() else sound.map { (l, o) -> l to (track(o)?.s("displayName") ?: YtDirect.langName(l)) }
        return Found(src, name, true, if (sound.size < 2) "" else original, names)
    }

    /** A refused link isn't asked again and again: the player reports it at once and another source is looked for. */
    private object NoRepeat : DefaultLoadErrorHandlingPolicy() {
        private fun refused(i: LoadErrorHandlingPolicy.LoadErrorInfo) = (i.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode in setOf(401, 403, 404, 410)
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long = if (refused(info)) C.TIME_UNSET else super.getRetryDelayMsFor(info)
        override fun getFallbackSelectionFor(options: LoadErrorHandlingPolicy.FallbackOptions, info: LoadErrorHandlingPolicy.LoadErrorInfo): LoadErrorHandlingPolicy.FallbackSelection? =
            if (refused(info)) null else super.getFallbackSelectionFor(options, info)
    }
}
