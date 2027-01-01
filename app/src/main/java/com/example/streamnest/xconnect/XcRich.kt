package com.example.streamnest.xconnect

/*
 * 0.9.41: stickers and voice notes inside the friends' chats. They travel as an ordinary text message with a short mark in
 * front (between two invisible characters), so nothing changes in the cloud and an older app still shows a readable line:
 *   <mark>s:<sticker id><mark><emoji>                 a sticker or a small loop
 *   <mark>v:<length in ms>:<32 loudness letters><mark>🎤 Voice message (0:12)      the sound is kept where photos are
 */
object XcRich {
    private const val M = '\u2063'
    private const val LETTERS = "abcdefghijklmnopqrstuvwxyz"

    fun sticker(id: String, emoji: String) = "${M}s:$id$M$emoji"
    /** 0.9.45: a GIF or sticker found by search: <mark>g:<address><mark>GIF <address> (k: = a sticker). An older app shows the address. */
    fun gif(url: String, sticker: Boolean) = "$M${if (sticker) "k" else "g"}:$url$M${if (sticker) "Sticker" else "GIF"} $url"
    private val tenor = Regex("""https://media\d*\.tenor\.com/[A-Za-z0-9._%/-]{10,200}\.gif""")
    /** The address and whether it's a sticker; null for any other message, also when it isn't on Tenor's own servers. */
    fun gifOf(t: String): Pair<String, Boolean>? = mark(t)?.takeIf { it.startsWith("g:") || it.startsWith("k:") }?.let { p -> p.drop(2).takeIf { tenor.matches(it) }?.let { it to (p[0] == 'k') } }

    fun voice(ms: Long, wave: List<Float>) =
        "${M}v:$ms:${wave.take(48).joinToString("") { LETTERS[(it.coerceIn(0f, 1f) * 25).toInt()].toString() }}$M🎤 Voice message (${durationLabel(ms)})"

    /** 0.9.77: a photo that stays 24 hours (kept where voice notes are, so an older app shows a readable line): its width and height. */
    fun photo(w: Int, h: Int) = "${M}p:${w.coerceIn(1, 9999)}x${h.coerceIn(1, 9999)}$M📷 Photo"
    /** Width ÷ height of a photo that stays 24 hours; null for any other message. */
    fun photoOf(t: String): Float? = mark(t)?.takeIf { it.startsWith("p:") }?.drop(2)?.split('x')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 && it.all { n -> n > 0 } }?.let { it[0].toFloat() / it[1] }
    const val PHOTO_MS = 24 * 3_600_000L
    /** 0.9.83 (C2): any file for 24 hours. The locked pieces are on the hub; the key to open them is only in this message.
     *  <mark>f:<id>:<key>:<size>:<until><mark>📎 <name> · <size>   (an older app shows the name and size)
     *  0.9.84 (review): <until> is the hub's own end time (ms), so a forwarded file still counts down from when it was sent. */
    class FileRef(val id: String, val key: String, val size: Long, val name: String, val until: Long = 0L) {
        /** When the hub deletes it: its own time, or (older marks) 24 hours after the message. */
        fun endsAt(messageAt: Long) = if (until > 0) until else messageAt + PHOTO_MS
    }
    private val fileId = Regex("""[A-Za-z0-9_-]{32}"""); private val fileKey = Regex("""[A-Za-z0-9_-]{43,60}""")
    fun file(id: String, key: String, size: Long, name: String, until: Long) = "${M}f:$id:$key:$size:$until$M📎 ${line(name, 120)} · ${sizeLabel(size)}"
    fun fileOf(t: String): FileRef? = mark(t)?.takeIf { it.startsWith("f:") }?.split(':')?.takeIf { (it.size == 4 || it.size == 5) && fileId.matches(it[1]) && fileKey.matches(it[2]) }?.let { p ->
        val size = p[3].toLongOrNull()?.takeIf { it > 0 } ?: return null
        val until = p.getOrNull(4)?.toLongOrNull()?.takeIf { it > 0 } ?: 0L
        FileRef(p[1], p[2], size, after(t).lines().first().removePrefix("📎 ").substringBeforeLast(" · ").ifBlank { "File" }, until)
    }
    fun sizeLabel(n: Long): String = when {
        n >= 1_000_000_000 -> "%.1f GB".format(n / 1e9)
        n >= 10_000_000 -> "${n / 1_000_000} MB"
        n >= 1_000_000 -> "%.1f MB".format(n / 1e6)
        n >= 1_000 -> "${n / 1_000} KB"
        else -> "$n bytes"
    }

    // 0.9.76: a song, a film and a poll. Read from the words themselves, so an older app shows all of it (and can vote: the
    // votes are the reactions 1️⃣ 2️⃣ 3️⃣ 4️⃣ on the message).
    class Song(val id: String, val title: String, val by: String)
    class Film(val type: String, val id: String, val title: String)
    class Poll(val ask: String, val options: List<String>)
    val votes = listOf("1️⃣", "2️⃣", "3️⃣", "4️⃣")
    private fun line(s: String, n: Int) = s.replace('\n', ' ').replace(M.toString(), "").trim().take(n)
    fun song(id: String, title: String, by: String) = "${M}n:$id$M🎵 ${line(title, 90)}\n${line(by, 70)}\nhttps://music.youtube.com/watch?v=$id"
    fun film(type: String, id: String, title: String) = "${M}m:$type:$id$M🎬 ${line(title, 110)}\nhttps://www.imdb.com/title/$id"
    fun poll(ask: String, options: List<String>) = "${M}q:${options.size}$M📊 ${line(ask, 120)}\n" + options.take(4).mapIndexed { i, o -> "${votes[i]} ${line(o, 60)}" }.joinToString("\n")
    private fun after(t: String) = t.substring(t.indexOf(M, 1) + 1)
    private val ytId = Regex("""[\w-]{11}"""); private val tt = Regex("""(movie|series):tt\d{5,10}""")
    fun songOf(t: String): Song? = mark(t)?.takeIf { it.startsWith("n:") }?.drop(2)?.takeIf { ytId.matches(it) }?.let { id -> val l = after(t).lines(); Song(id, l.getOrElse(0) { "" }.removePrefix("🎵 "), l.getOrElse(1) { "" }.takeIf { !it.startsWith("http") }.orEmpty()) }
    fun filmOf(t: String): Film? = mark(t)?.takeIf { it.startsWith("m:") }?.drop(2)?.takeIf { tt.matches(it) }?.let { p -> Film(p.substringBefore(':'), p.substringAfter(':'), after(t).lines().first().removePrefix("🎬 ")) }
    fun pollOf(t: String): Poll? = mark(t)?.takeIf { it.startsWith("q:") }?.let { val l = after(t).lines(); val o = l.drop(1).mapIndexedNotNull { i, s -> votes.getOrNull(i)?.let { v -> s.takeIf { it.startsWith(v) }?.removePrefix(v)?.trim() } }; if (o.size < 2) null else Poll(l[0].removePrefix("📊 "), o) }
    /** Not plain words: nothing to copy or edit. */
    fun special(t: String) = mark(t) != null
    /** One line for the chat list, a quote or a notification. */
    fun short(t: String): String = songOf(t)?.let { "🎵 ${it.title}" } ?: filmOf(t)?.let { "🎬 ${it.title}" } ?: pollOf(t)?.let { "📊 ${it.ask}" } ?: fileOf(t)?.let { "📎 ${it.name}" } ?: plain(t)

    private fun mark(t: String): String? = if (t.length > 3 && t[0] == M) t.indexOf(M, 1).takeIf { it > 0 }?.let { t.substring(1, it) } else null

    /** The sticker's id, or null for any other message. */
    fun stickerId(t: String): String? = mark(t)?.takeIf { it.startsWith("s:") }?.drop(2)

    fun voiceOf(t: String): Pair<Long, List<Float>>? {
        val p = mark(t)?.takeIf { it.startsWith("v:") }?.split(':') ?: return null
        val ms = p.getOrNull(1)?.toLongOrNull()?.takeIf { it in 1..3_600_000L } ?: return null
        val w = p.getOrNull(2).orEmpty().map { (LETTERS.indexOf(it).coerceAtLeast(0) / 25f).coerceIn(0.12f, 1f) }
        return ms to w.ifEmpty { List(32) { 0.3f } }
    }

    /** What people read: the text without the mark. */
    fun plain(t: String): String = when {
        gifOf(t) != null -> if (gifOf(t)!!.second) "Sticker" else "GIF"
        stickerId(t) != null -> "Sticker " + t.substring(t.indexOf(M, 1) + 1)
        mark(t) != null -> t.substring(t.indexOf(M, 1) + 1)
        else -> t
    }

    /** 1 to 3 emojis and nothing else: shown big, without a bubble. 0 = not only emojis. */
    fun bigEmojis(t: String): Int {
        val s = t.trim(); if (s.isEmpty() || s.length > 40) return 0
        var n = 0; var i = 0; var joined = false; var flag = false
        while (i < s.length) {
            val c = s.codePointAt(i); i += Character.charCount(c)
            when {
                c == 0x200D -> joined = true
                c == 0xFE0F || c in 0x1F3FB..0x1F3FF || c == 0x20E3 -> {}
                c in 0x1F1E6..0x1F1FF -> { if (flag) flag = false else { n++; flag = true } }
                c in 0x1F300..0x1FAFF || c in 0x2600..0x27BF || c in 0x2B00..0x2BFF || c == 0x231A || c == 0x231B || c == 0x2764 -> { if (!joined) n++; joined = false }
                c == 0x20 -> {}
                else -> return 0
            }
        }
        return if (n in 1..3) n else 0
    }
}
