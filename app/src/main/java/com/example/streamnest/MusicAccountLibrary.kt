package com.example.streamnest

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.io.File

/**
 * 0.9.16: the signed-in YouTube Music account's own library (liked songs, playlists, albums, artists, history),
 * brought into Xstream Music after sign-in and refreshed in the background (at most every 30 min). Kept per profile
 * on the phone, so Library and Home show it at once next time, even offline.
 */
object MusicAccountLibrary {
    @Serializable
    data class Data(
        val liked: List<YtmItem> = emptyList(), val playlists: List<YtmItem> = emptyList(),
        val albums: List<YtmItem> = emptyList(), val artists: List<YtmItem> = emptyList(),
        val history: List<YtmItem> = emptyList(), val at: Long = 0, val scope: String = "",
    )

    val data = MutableStateFlow(Data())
    val loading = MutableStateFlow(false)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var profile = ""

    private fun file(ctx: Context, profileId: String) =
        File(File(ctx.filesDir, "music").apply { mkdirs() }, "account-" + profileId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")

    /** Profile opened: show what was kept, then refresh if signed in and older than 30 min (or [force]). */
    fun open(ctx: Context, profileId: String, force: Boolean = false) {
        val app = ctx.applicationContext
        val scope = YtmAuth.cacheScope()
        if (profileId != profile) {
            profile = profileId
            data.value = runCatching { file(app, profileId).takeIf { it.isFile }?.readText()?.let { Api.json.decodeFromString(Data.serializer(), it) } }
                .getOrNull()?.takeIf { it.scope == scope } ?: Data()
        }
        if (scope == "anon") { data.value = Data(); return }
        if (!force && data.value.scope == scope && System.currentTimeMillis() - data.value.at < 30 * 60_000L) return
        if (loading.value) return
        loading.value = true
        io.launch {
            try {
                val t0 = System.currentTimeMillis()
                val liked = async { runCatching { YtMusic.likedSongs() }.getOrDefault(emptyList()) }
                val pls = async { runCatching { YtMusic.libraryPlaylists() }.getOrDefault(emptyList()) }
                val albums = async { runCatching { YtMusic.libraryAlbums() }.getOrDefault(emptyList()) }
                val artists = async { runCatching { YtMusic.libraryArtists() }.getOrDefault(emptyList()) }
                val hist = async { runCatching { YtMusic.historySongs() }.getOrDefault(emptyList()) }
                val d = Data(liked.await(), pls.await(), albums.await(), artists.await(), hist.await(), System.currentTimeMillis(), scope)
                if (profile != profileId) return@launch
                val empty = d.liked.isEmpty() && d.playlists.isEmpty() && d.albums.isEmpty() && d.artists.isEmpty() && d.history.isEmpty()
                MusicLog.add("Account library: ${d.liked.size} liked songs, ${d.playlists.size} playlists, ${d.albums.size} albums, " +
                    "${d.artists.size} artists, ${d.history.size} in history · ${System.currentTimeMillis() - t0} ms" + if (empty) " (nothing came back)" else "")
                if (empty && data.value.at > 0) return@launch   // a failed refresh never wipes what we had
                data.value = d
                runCatching { file(app, profileId).writeText(Api.json.encodeToString(Data.serializer(), d)) }
            } finally { loading.value = false }
        }
    }

    /** Signed out (or another account): forget this profile's copy. */
    fun clear(ctx: Context, profileId: String) {
        data.value = Data()
        runCatching { file(ctx.applicationContext, profileId).delete() }
    }
}
