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
