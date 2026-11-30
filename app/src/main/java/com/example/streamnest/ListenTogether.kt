package com.example.streamnest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Switch: Feature.listenTogether
 * Listen together = Watch together with type "music". This file only holds what is new for music rooms:
 * the shared queue (kept in its own node /rooms/<code>/mq, so RoomState and its rev logic stay as they are)
 * and the host's "everyone controls" flag (/rooms/<code>/ctl/all).
 */

/** One song in the shared queue. [id] is the plain YouTube video id (no "yt:"). */
@Serializable
data class MqEntry(
    val id: String = "",
    val title: String = "",
    val artist: String = "",
    val thumb: String? = null,
    val video: Boolean = false,
    val durMs: Long = 0,
    /** Who added it: uid, and the name they had then. */
    val by: String = "",
    val name: String = "",
    /** Server time when it was added. */
    val at: Long = 0,
)

/** A queue entry together with its key in the database (the key decides the order). */
data class MqItem(val key: String, val entry: MqEntry)

object ListenTogether {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }

    /** A music room carries the song in RoomState.key and this marker in RoomState.url (instead of an http address). */
    private const val MARKER = "ytm://"
    fun marker(videoId: String): String = MARKER + videoId
    fun idOf(url: String?): String? = url?.takeIf { it.startsWith(MARKER) }?.removePrefix(MARKER)?.takeIf { it.isNotBlank() }
    fun isMusic(st: RoomState): Boolean = st.type == "music"

    /** A database key that sorts by time: 13-digit server time, then a short safe piece of the adder's uid. */
    fun newKey(serverNow: Long, uid: String): String {
        val safe = uid.filter { it.isLetterOrDigit() }.take(6).ifEmpty { "x" }
        return "%013d_%s".format(serverNow.coerceAtLeast(0), safe)
    }

    /** The queue from the room's whole tree (the "mq" node), oldest first, at most 200 songs. */
    fun parseQueue(root: JsonElement?): List<MqItem> {
        val node = (root as? JsonObject)?.get("mq") as? JsonObject ?: return emptyList()
        var bad = 0
        val out = node.entries.mapNotNull { (k, v) ->
            val e = runCatching { json.decodeFromJsonElement(MqEntry.serializer(), v) }.getOrNull()
            if (e == null || e.id.isBlank()) { bad++; null } else MqItem(k, e)
        }.sortedBy { it.key }.take(200)
        if (bad > 0) MusicLog.add("listen together: $bad broken queue entries ignored")
        return out
    }

    /** Whether the host allowed "everyone controls" (off when missing). */
    fun parseEveryone(root: JsonElement?): Boolean {
        val ctl = (root as? JsonObject)?.get("ctl") as? JsonObject ?: return false
        return (ctl["all"] as? JsonPrimitive)?.booleanOrNull == true
    }

    fun toJson(e: MqEntry): JsonElement = json.encodeToJsonElement(MqEntry.serializer(), e)

    /** A queue song from this phone's player. Only YouTube Music songs ("yt:...") can be shared. */
    fun fromTrack(t: LiveServer.Track, uid: String, name: String, serverNow: Long): MqEntry? {
        if (!t.id.startsWith("yt:")) return null
        return MqEntry(
            id = t.id.removePrefix("yt:"), title = t.title, artist = t.artist, thumb = t.artworkURL,
            video = t.format == "ytv", durMs = t.durationMs, by = uid, name = name, at = serverNow,
        )
    }

    /** A queue entry as a track this phone can play (same video id, this phone streams the audio itself). */
    fun toTrack(e: MqEntry): LiveServer.Track = MusicPlayer.ytTrack(
        YtmItem(if (e.video) YtmKind.VIDEO else YtmKind.SONG, e.id, e.title, e.artist, e.thumb, durationMs = e.durMs)
    )

    /** "Added by you" / "Added by Priya". Friends you haven't approved show as "someone", as in the chat. */
    fun addedBy(e: MqEntry, myUid: String): String = when {
        e.by == myUid -> "Added by you"
        Social.visible(e.by) -> "Added by " + e.name.ifBlank { "a friend" }
        else -> "Added by someone"
    }
}
