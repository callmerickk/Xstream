package com.example.streamnest

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 0.9.82 (B5): a video for every song. YouTube Music only names a song's video when it sends the queue, so the button
 * was grey far too often. Asked here when it is missing: the official video, else a live version (same song and singer
 * in its title), else nothing, and the player shows the moving lyrics. Never a wrong video: a cover, remix, karaoke,
 * reaction, slowed or lyric upload is never taken, and the title must hold the song's name and its singer.
 */
internal object MusicVideoFind {
    private val tried = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val bad = Regex("\\b(cover|remix|karaoke|reaction|slowed|reverb|8d|instrumental|lyric|lyrics|lofi|lo-fi|mashup|status|ringtone|dance cover|tutorial|shorts?)\\b")

    fun norm(s: String) = s.lowercase().replace(Regex("[\\(\\[].*?[\\)\\]]"), " ").replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()
    /** The song's own name: without "(From …)", "(feat. …)" and the like. */
    fun core(title: String) = norm(title.replace(Regex("(?i)\\s*[\\(\\[](from|feat|ft)\\b.*?[\\)\\]]"), ""))

    /** Already asked for this song (found or not). */
    fun asked(vid: String) = tried.containsKey(vid)

    /** Finds the video of [vid] and keeps it in [MusicPlayer.counterparts]; null = none, show the moving lyrics. */
    suspend fun find(vid: String, title: String, artist: String, songMs: Long): String? = withContext(Dispatchers.IO) {
        MusicPlayer.counterparts[vid]?.let { return@withContext it }
        if (tried.containsKey(vid)) return@withContext MusicPlayer.counterparts[vid]
        val name = core(title); val who = norm(artist.substringBefore(",").substringBefore("&").substringBefore(" x ")).split(" ").filter { it.length > 1 }
        if (name.isBlank()) return@withContext null
        fun fits(i: YtmItem, live: Boolean): Boolean {
            if (i.id == vid || (i.kind != YtmKind.VIDEO)) return false
            val t = norm(i.title); val all = t + " " + norm(i.subtitle)
            if (!t.contains(name) || bad.containsMatchIn(t)) return false
            if (who.isNotEmpty() && who.none { all.contains(it) }) return false
            if (live != Regex("\\blive\\b").containsMatchIn(t)) return false
            // An official video may have an intro, never a different song's length.
            if (!live && songMs > 0 && i.durationMs > 0 && (i.durationMs < songMs - 20_000 || i.durationMs > songMs + 150_000)) return false
            return true
        }
        val q = "$title $artist".replace(Regex("(?i)\\s*[\\(\\[](from|feat|ft)\\b.*?[\\)\\]]"), "")
        // 0.9.82 review: only a real answer is remembered; after a network error it asks again next time.
        val first = runCatching { YtMusic.search(q, "videos") }.getOrNull() ?: return@withContext null
        val found = (first.shelves.flatMap { it.items } + first.items)
        val official = found.filter { fits(it, false) }.sortedByDescending { (if (norm(it.title).contains("official")) 2 else 0) + (if (who.isNotEmpty() && who.all { w -> norm(it.subtitle).contains(w) }) 1 else 0) }.firstOrNull()
        val second = if (official != null) null else runCatching { YtMusic.search("$q live", "videos") }.getOrNull() ?: return@withContext null
        val pick = official ?: second?.let { p -> (p.shelves.flatMap { it.items } + p.items) }.orEmpty().firstOrNull { fits(it, true) }
        tried[vid] = true
        MusicLog.add("video for \"$title\": ${if (pick == null) "none, moving lyrics" else if (official != null) "official" else "live"}")
        pick?.id?.also { MusicPlayer.counterparts[vid] = it; MusicPlayer.counterparts[it] = vid }
    }
}
