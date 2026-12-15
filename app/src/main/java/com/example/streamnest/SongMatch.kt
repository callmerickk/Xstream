package com.example.streamnest

import java.text.Normalizer
import java.util.Locale

object SongMatch {
    private val bracketedPart = Regex("""\([^)]*\)|\[[^\]]*]""")
    private val metadataWords =
        Regex("""\b(official|video|lyric|lyrics|audio|remastered|from|movie|film|ost|soundtrack|hd|4k|full\s+song)\b""")
    private val featuringPart = Regex("""\b(feat\.?|ft\.?|featuring)\b.*$""")
    private val artistSeparator = Regex(
        """\s*(?:,|&|\bx\b|\band\b|\bfeat\.?\b|\bft\.?\b|\bfeaturing\b)\s*"""
    )

    fun normalize(s: String): String {
        val decomposed = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        val stripped = buildString {
            for (char in decomposed) {
                if (!isStrippableMark(char)) append(char)
            }
        }

        val withoutMetadata = stripped
            .replace(bracketedPart) { match ->
                if (metadataWords.containsMatchIn(match.value)) " " else match.value
            }
            .replace(featuringPart, " ")
            .replace("&", " and ")

        return buildString {
            var pendingSpace = false
            for (char in withoutMetadata) {
                val t = Character.getType(char)
                if (Character.isLetterOrDigit(char) || t == Character.NON_SPACING_MARK.toInt() || t == Character.COMBINING_SPACING_MARK.toInt()) {
                    if (pendingSpace && isNotEmpty()) append(' ')
                    append(char)
                    pendingSpace = false
                } else {
                    pendingSpace = true
                }
            }
        }
    }

    fun score(
        wantTitle: String,
        wantArtist: String,
        wantSec: Int?,
        candTitle: String,
        candArtist: String,
        candSec: Int?
    ): Double {
        val titleSim = similarity(normalize(wantTitle), normalize(candTitle))
        val artistSim = artistSimilarity(wantArtist, candArtist)
        val durationSim = durationSimilarity(wantSec, candSec)
        return (0.55 * titleSim + 0.30 * artistSim + 0.15 * durationSim).coerceIn(0.0, 1.0)
    }

    fun isSame(
        wantTitle: String,
        wantArtist: String,
        wantSec: Int?,
        candTitle: String,
        candArtist: String,
        candSec: Int?,
        threshold: Double = 0.72
    ): Boolean {
        if (isSpecialVersion(wantTitle) != isSpecialVersion(candTitle)) return false
        if (wantSec != null && candSec != null &&
            kotlin.math.abs(wantSec.toLong() - candSec.toLong()) > 8L
        ) {
            return false
        }
        return score(wantTitle, wantArtist, wantSec, candTitle, candArtist, candSec) >= threshold
    }

    /**
     * Combining marks are dropped so "cafe" == "café". Devanagari signs must survive:
     * they are part of the spelling (e.g. ि in दिल) and stripping them collapses
     * distinct words. The nukta (U+093C) is the one exception — it only marks a
     * variant letter, so ग़ normalizes to ग.
     */
    private fun isStrippableMark(ch: Char): Boolean {
        if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) return false
        val code = ch.code
        if (code in 0x0900..0x097F) return code == 0x093C
        return true
    }

    private val specialVersion = Regex(
        """(?<![\p{L}\p{N}])(remix|lofi|lo-fi|slowed|reverb|cover|karaoke|instrumental|8d|sped\s+up)(?![\p{L}\p{N}])"""
    )

    /** "Kesariya (Lofi Flip)" or "... Slowed + Reverb" is a different recording from the original. */
    private fun isSpecialVersion(title: String): Boolean = specialVersion.containsMatchIn(title.lowercase(Locale.ROOT))

    private fun artistSimilarity(first: String, second: String): Double {
        val firstArtists = splitArtists(first)
        val secondArtists = splitArtists(second)
        if (firstArtists.isEmpty() || secondArtists.isEmpty()) return 0.0

        return firstArtists.flatMap { a ->
            secondArtists.map { b -> similarity(a, b) }
        }.maxOrNull() ?: 0.0
    }

    private fun splitArtists(artists: String): List<String> =
        artists.split(artistSeparator).map(::normalize).filter(String::isNotEmpty)

    private fun similarity(first: String, second: String): Double {
        if (first.isEmpty() || second.isEmpty()) return 0.0
        if (first == second) return 1.0

        val firstTokens = first.split(' ').filter(String::isNotEmpty).toSet()
        val secondTokens = second.split(' ').filter(String::isNotEmpty).toSet()
        val union = firstTokens union secondTokens
        val jaccard = if (union.isEmpty()) 0.0 else {
            (firstTokens intersect secondTokens).size.toDouble() / union.size
        }

        val maxLength = maxOf(first.length, second.length)
        val editSimilarity = 1.0 - levenshtein(first, second).toDouble() / maxLength
        return maxOf(jaccard, editSimilarity).coerceIn(0.0, 1.0)
    }

    private fun levenshtein(first: String, second: String): Int {
        var previous = IntArray(second.length + 1) { it }
        var current = IntArray(second.length + 1)

        for (i in first.indices) {
            current[0] = i + 1
            for (j in second.indices) {
                val substitutionCost = if (first[i] == second[j]) 0 else 1
                current[j + 1] = minOf(
                    current[j] + 1,
                    previous[j + 1] + 1,
                    previous[j] + substitutionCost
                )
            }
            val temp = previous
            previous = current
            current = temp
        }
        return previous[second.length]
    }

    private fun durationSimilarity(first: Int?, second: Int?): Double {
        if (first == null || second == null) return 0.5
        val difference = kotlin.math.abs(first.toLong() - second.toLong())
        if (difference <= 2L) return 1.0
        if (difference >= 20L) return 0.0
        return (20L - difference).toDouble() / 18.0
    }
}
