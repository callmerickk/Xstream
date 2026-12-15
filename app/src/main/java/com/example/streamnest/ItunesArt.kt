package com.example.streamnest

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

object ItunesArt {
    private data class CacheEntry(val expiresAt: Long, val url: String)

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val json = Json { ignoreUnknownKeys = true }
    private val hdArtwork = Regex("""\d+x\d+bb""")

    suspend fun cover(title: String, artist: String, durationSec: Int?): String? = runCatching {
        val cleanTitle = cleanTitle(title)
        val key = "${SongMatch.normalize(cleanTitle)}|${SongMatch.normalize(artist)}"
        val now = System.currentTimeMillis()
        cache[key]?.let { entry ->
            if (entry.expiresAt > now) return@runCatching entry.url.ifEmpty { null }
            cache.remove(key, entry)
        }

        // 0.9.23.1: search with the first artist only (a long "A, B, C & D" list finds nothing), then the title alone.
        val firstArtist = artist.split(Regex("""\s*(?:,|&|\band\b|\bfeat\.?|\bft\.?|\bx\b)\s*""")).firstOrNull { it.isNotBlank() }.orEmpty()
        val best = listOf("$cleanTitle $firstArtist".trim(), cleanTitle).distinct().firstNotNullOfOrNull { q -> search(q, title, artist, durationSec) }

        val result = best?.let { hdArtwork.replace(it, "1200x1200bb") } ?: ""

        val ttl = if (result.isEmpty()) 10 * 60 * 1000L else 24 * 60 * 60 * 1000L
        cache[key] = CacheEntry(System.currentTimeMillis() + ttl, result)
        result.ifEmpty { null }
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()

    /** One iTunes search; the artwork address of the best real match (SongMatch.isSame), or null. */
    private suspend fun search(query: String, title: String, artist: String, durationSec: Int?): String? {
        val term = URLEncoder.encode(query, Charsets.UTF_8.name())
        val requestUrl =
            "https://itunes.apple.com/search?term=$term&media=music&entity=song&limit=10"

        val body = withContext(Dispatchers.IO) {
            val connection = (URL(requestUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 6000
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            try {
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }

        val items = json.parseToJsonElement(body)
            .jsonObject["results"]
            ?.jsonArray
            .orEmpty()

        val best = items.mapNotNull { element ->
            val item = element.jsonObject
            val trackName = item["trackName"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val artistName = item["artistName"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val artworkUrl = item["artworkUrl100"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val trackTimeMillis = item["trackTimeMillis"]?.jsonPrimitive?.content?.toLongOrNull()
            val candidateSec = trackTimeMillis
                ?.div(1000L)
                ?.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
                ?.toInt()
            if (!SongMatch.isSame(title, artist, durationSec, trackName, artistName, candidateSec)) return@mapNotNull null
            val score = SongMatch.score(title, artist, durationSec, trackName, artistName, candidateSec)
            score to artworkUrl
        }.maxByOrNull { it.first }
        return best?.second
    }

    private fun cleanTitle(title: String): String {
        val bracketedPart = Regex("""\([^)]*\)|\[[^\]]*]""")
        val metadataWords =
            Regex("""\b(official|video|lyric|lyrics|audio|remastered|from|movie|film|ost|soundtrack|hd|4k|full\s+song)\b""", RegexOption.IGNORE_CASE)
        val featuringPart = Regex("""\b(feat\.?|ft\.?|featuring)\b.*$""", RegexOption.IGNORE_CASE)

        return title
            .replace(bracketedPart) { match ->
                if (metadataWords.containsMatchIn(match.value)) " " else match.value
            }
            .replace(featuringPart, " ")
            .replace("&", " and ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }
}
