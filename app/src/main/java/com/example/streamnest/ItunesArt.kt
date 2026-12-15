package com.example.streamnest

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** HD square album cover from the iTunes Search API, checked with MusicMatch. */
object ItunesArt {
    private data class CacheEntry(val url: String?, val expiresAt: Long)

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val json = Json { ignoreUnknownKeys = true }
    private const val FOUND_TTL = 6 * 60 * 60 * 1000L
    private const val MISS_TTL = 10 * 60 * 1000L   // a failed lookup is tried again after ~10 minutes

    /** Square cover URL at [size] px, or null. Never throws. */
    suspend fun cover(
        http: OkHttpClient,
        title: String,
        artist: String,
        durationMs: Long,
        size: Int = 1200
    ): String? {
        if (title.isBlank()) return null
        val key = "${title.lowercase()}|${artist.lowercase()}"
        val now = System.currentTimeMillis()
        cache[key]?.let { entry ->
            if (entry.expiresAt > now) return entry.url
            cache.remove(key, entry)
        }

        // callTimeout makes the blocking call give up on its own; withTimeoutOrNull alone can't stop execute().
        val client = http.newBuilder().callTimeout(5, TimeUnit.SECONDS).build()
        val result = try {
            withTimeoutOrNull(5_500) {
                withContext(Dispatchers.IO) {
                    val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
                        .addQueryParameter("term", "$title $artist")
                        .addQueryParameter("media", "music")
                        .addQueryParameter("entity", "song")
                        .addQueryParameter("limit", "8")
                        .addQueryParameter("country", "IN")
                        .build()

                    client.newCall(
                        okhttp3.Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").get().build()
                    ).execute().use { response ->
                        if (!response.isSuccessful) return@withContext null
                        val body = response.body?.string() ?: return@withContext null
                        val results = json.parseToJsonElement(body)
                            .jsonObject["results"]?.jsonArray ?: return@withContext null

                        var bestUrl: String? = null
                        var bestScore = Double.NEGATIVE_INFINITY
                        for (item in results) {
                            val obj = item.jsonObject
                            val track = obj["trackName"]?.jsonPrimitive?.content ?: continue
                            val resultArtist = obj["artistName"]?.jsonPrimitive?.content ?: continue
                            val trackMs = obj["trackTimeMillis"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                            val artwork = obj["artworkUrl100"]?.jsonPrimitive?.content ?: continue
                            val score = MusicMatch.score(title, artist, durationMs, track, resultArtist, trackMs)
                            if (MusicMatch.isSameSong(score) && score.total > bestScore) {
                                bestScore = score.total
                                bestUrl = artwork.replace(
                                    Regex("""\d{2,4}x\d{2,4}bb\.(?:jpg|png|webp)$""", RegexOption.IGNORE_CASE),
                                    "${size}x${size}bb.jpg"
                                )
                            }
                        }
                        bestUrl
                    }
                }
            }
        } catch (_: Exception) {
            null
        }

        cache[key] = CacheEntry(result, System.currentTimeMillis() + if (result != null) FOUND_TTL else MISS_TTL)
        return result
    }
}
