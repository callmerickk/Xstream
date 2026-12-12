package com.example.streamnest

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Runs on Android (JVM unit test) and in the iPhone Simulator, so both apps read addons the same way. */
class ModelsTest {
    private val json = Json { ignoreUnknownKeys = true }

    private val manifest = """
        {"id":"org.example.addon","name":"Example","version":"1.0.0","types":["movie","series"],
         "idPrefixes":["tt"],"resources":["catalog",{"name":"stream","types":["movie"]}],
         "catalogs":[{"type":"movie","id":"top","name":"Top"}],"behaviorHints":{"configurable":true}}
    """.trimIndent()

    @Test fun readsManifest() {
        val m = json.decodeFromString(Manifest.serializer(), manifest)
        assertEquals("Example", m.name)
        assertEquals(listOf("movie", "series"), m.types)
        assertEquals("top", m.catalogs.single().id)
        assertTrue(m.configurable)
    }

    @Test fun addonSupports() {
        val a = Addon("https://addon.example", json.decodeFromString(Manifest.serializer(), manifest))
        assertTrue(a.streams)
        assertTrue(a.supports("stream", "movie", "tt0111161"))
        assertFalse(a.supports("stream", "channel", "tt0111161"))
        assertFalse(a.supports("stream", "movie", "kitsu:1"))
        assertFalse(a.supports("subtitles", "movie", "tt0111161"))
    }

    @Test fun hidesAddonErrorTitles() {
        val r = json.decodeFromString(
            CatalogResponse.serializer(),
            """{"metas":[{"id":"tt1","name":"Real film"},{"id":"aiostreamserror1","name":"[❌] Failed"},{"id":"tt2","name":"x","description":"Failed to parse meta"}]}""",
        )
        assertEquals(listOf("tt1"), r.metas.map { it.id })
    }

    @Test fun readsStreams() {
        val r = json.decodeFromString(
            StreamResponse.serializer(),
            """{"streams":[{"url":"https://cdn.example/v.m3u8","name":"1080p","behaviorHints":{"videoSize":1073741824,"proxyHeaders":{"request":{"Referer":"https://site.example"}}}}]}""",
        )
        val s = r.streams.single()
        assertEquals(1073741824L, s.behaviorHints?.videoSize)
        assertEquals("https://site.example", s.behaviorHints?.proxyHeaders?.request?.get("Referer"))
    }
}
