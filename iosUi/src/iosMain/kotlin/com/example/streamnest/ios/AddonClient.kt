package com.example.streamnest.ios

import com.example.streamnest.Addon
import com.example.streamnest.CatalogResponse
import com.example.streamnest.Manifest
import com.example.streamnest.Meta
import com.example.streamnest.MetaResponse
import com.example.streamnest.StreamItem
import com.example.streamnest.SubsResponse
import com.example.streamnest.Subtitle
import com.example.streamnest.StreamResponse
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json

/** Stremio-style addons over HTTP (Ktor, Apple's networking underneath). (First draft by an Xcoder worker.) */
class AddonClient(
    private val http: HttpClient = HttpClient(Darwin) { install(HttpTimeout) { requestTimeoutMillis = 15_000 } },
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private suspend fun text(url: String): String = http.get(url).bodyAsText()

    suspend fun install(manifestUrl: String): Addon {
        val url = manifestUrl.trim().replaceFirst(Regex("^stremio://", RegexOption.IGNORE_CASE), "https://")
        require(url.endsWith("/manifest.json")) { "The link must end with /manifest.json" }
        val manifest = json.decodeFromString(Manifest.serializer(), text(url))
        return Addon(baseUrl = url.removeSuffix("/manifest.json").trimEnd('/'), manifest = manifest)
    }

    suspend fun catalog(addon: Addon, type: String, catalogId: String): List<Meta> =
        json.decodeFromString(CatalogResponse.serializer(), text("${addon.baseUrl}/catalog/${enc(type)}/${enc(catalogId)}.json")).metas

    suspend fun search(addon: Addon, type: String, catalogId: String, query: String): List<Meta> =
        json.decodeFromString(
            CatalogResponse.serializer(),
            text("${addon.baseUrl}/catalog/${enc(type)}/${enc(catalogId)}/search=${enc(query)}.json"),
        ).metas

    suspend fun meta(addon: Addon, type: String, id: String): Meta? =
        json.decodeFromString(MetaResponse.serializer(), text("${addon.baseUrl}/meta/${enc(type)}/${enc(id)}.json")).meta

    /** Every addon that can play [id], in parallel, 12 s each; a failing addon adds nothing. */
    suspend fun streams(addons: List<Addon>, type: String, id: String): List<StreamItem> = coroutineScope {
        addons.filter { it.supports("stream", type, id) }.map { addon ->
            async {
                withTimeoutOrNull(12_000) {
                    runCatching {
                        json.decodeFromString(StreamResponse.serializer(), text("${addon.baseUrl}/stream/${enc(type)}/${enc(id)}.json"))
                            .streams.filter { !it.url.isNullOrBlank() }.map { StreamItem(addon.manifest.name, it) }
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
        }.awaitAll().flatten()
    }

    /** Subtitles from every subtitle addon for [id], in parallel, 10 s each. */
    suspend fun subtitles(addons: List<Addon>, type: String, id: String): List<Subtitle> = coroutineScope {
        addons.filter { it.supports("subtitles", type, id) }.map { addon ->
            async {
                withTimeoutOrNull(10_000) {
                    runCatching {
                        json.decodeFromString(SubsResponse.serializer(), text("${addon.baseUrl}/subtitles/${enc(type)}/${enc(id)}.json"))
                            .subtitles.filter { it.url.isNotBlank() }
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
        }.awaitAll().flatten()
    }

    /** Downloads and reads one subtitle file (SRT or WebVTT); nothing on failure. */
    suspend fun cues(url: String): List<Cue> = loadSubtitles(http, url)

    /** Percent-encodes one path part; ":" stays (ids like tt0944947:1:1). */
    private fun enc(value: String): String = buildString {
        value.encodeToByteArray().forEach { b ->
            val c = b.toInt() and 0xff
            if (c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code || c.toChar() in "-_.~:") append(c.toChar())
            else { append('%'); append("0123456789ABCDEF"[c ushr 4]); append("0123456789ABCDEF"[c and 0x0f]) }
        }
    }
}
