package com.example.streamnest

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/**
 * 0.9.23: JioSaavn as the LAST backup for a song's audio (after YouTube, signed-in YouTube Music and SimpMusic).
 * Unofficial web API (the owner accepted the risk). A JioSaavn song is used only when the match score says its title,
 * artist and length are the same song ([SongMatch], Xcoder piece W2). Settings › Music › "JioSaavn backup", on by default.
 */
object JioSaavn {
    private const val API = "https://www.jiosaavn.com/api.php"
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Mobile Safari/537.36"

    fun enabled(ctx: Context) = ctx.getSharedPreferences("music", Context.MODE_PRIVATE).getBoolean("jiosaavn", true)
    fun setEnabled(ctx: Context, on: Boolean) = ctx.getSharedPreferences("music", Context.MODE_PRIVATE).edit().putBoolean("jiosaavn", on).apply()

    /** 0.9.61: the last search got no answer (slow internet), which is not "no such song". */
    @Volatile var down = false
    data class Hit(val title: String, val artist: String, val durationMs: Long, val url: String)

    private val http by lazy { Api.http.newBuilder().callTimeout(6, java.util.concurrent.TimeUnit.SECONDS).build() }

    /** The best matching JioSaavn song for [t] (title, artist, length), or null. At most ~8 s. */
    suspend fun audio(t: LiveServer.Track): YtDirect.MusicSrc? = withContext(Dispatchers.IO) {
        if (t.title.isBlank()) { MusicLog.add("backup: JioSaavn skipped · no song title"); return@withContext null }
        val t0 = System.currentTimeMillis()
        val found = withTimeoutOrNull(8_000L) { runCatching { search("${t.title} ${t.artist}".trim()) }.getOrNull() }
        down = found == null
        if (found == null) { MusicLog.add("backup: JioSaavn didn't answer for \"${t.title}\" (${System.currentTimeMillis() - t0} ms)"); return@withContext null }
        val hits = found
        fun sec(ms: Long) = (ms / 1000).toInt().takeIf { it > 0 }
        val best = hits.filter { SongMatch.isSame(t.title, t.artist, sec(t.durationMs), it.title, it.artist, sec(it.durationMs)) }
            .map { it to SongMatch.score(t.title, t.artist, sec(t.durationMs), it.title, it.artist, sec(it.durationMs)) }
            .maxByOrNull { (_, s) -> s }
        if (best == null) {
            MusicLog.add("backup: JioSaavn no match for \"${t.title}\" (${hits.size} results, ${System.currentTimeMillis() - t0} ms)")
            return@withContext null
        }
        val (hit, score) = best
        MusicLog.add("backup: JioSaavn \"${hit.title}\" — ${hit.artist} · score ${"%.2f".format(score)} · ${System.currentTimeMillis() - t0} ms")
        YtDirect.MusicSrc(hit.url, hit.url, UA)
    }

    private fun search(q: String): List<Hit> {
        val url = API.toHttpUrl().newBuilder()
            .addQueryParameter("__call", "search.getResults").addQueryParameter("_format", "json").addQueryParameter("_marker", "0")
            .addQueryParameter("api_version", "4").addQueryParameter("ctx", "web6dot0").addQueryParameter("n", "8").addQueryParameter("p", "1")
            .addQueryParameter("q", q).build()
        val text = http.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { r ->
            if (!r.isSuccessful) { MusicLog.add("backup: JioSaavn search HTTP ${r.code}"); return emptyList() }
            r.body?.string()
        } ?: return emptyList()
        val root = Api.json.parseToJsonElement(text).jsonObject
        val results = root["results"] as? JsonArray ?: return emptyList()
        return results.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val more = o["more_info"] as? JsonObject ?: return@mapNotNull null
            val enc = str(more, "encrypted_media_url") ?: return@mapNotNull null
            val media = runCatching { decrypt(enc) }.getOrNull() ?: return@mapNotNull null
            val best = if (str(more, "320kbps") == "true") media.replace("_96.mp4", "_320.mp4") else media.replace("_96.mp4", "_160.mp4")
            val artists = ((more["artistMap"] as? JsonObject)?.get("primary_artists") as? JsonArray)
                ?.mapNotNull { a -> (a as? JsonObject)?.let { str(it, "name") } }?.joinToString(", ")
                ?: str(more, "music").orEmpty()
            Hit(unescape(str(o, "title").orEmpty()), unescape(artists), (str(more, "duration")?.toLongOrNull() ?: 0L) * 1000L, best)
        }
    }

    private fun str(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.contentOrNull

    /** The web player's media address: base64, DES (ECB) with the web player's fixed key. */
    private fun decrypt(enc: String): String {
        val c = javax.crypto.Cipher.getInstance("DES/ECB/PKCS5Padding")
        c.init(javax.crypto.Cipher.DECRYPT_MODE, javax.crypto.spec.SecretKeySpec("38346591".toByteArray(), "DES"))
        return String(c.doFinal(android.util.Base64.decode(enc.trim(), android.util.Base64.DEFAULT))).trim()
    }

    private fun unescape(s: String) = s.replace("&quot;", "\"").replace("&#039;", "'").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
}
