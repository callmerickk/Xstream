package com.example.streamnest

import java.text.Normalizer
import java.util.Locale

/** Decides whether a song found elsewhere (JioSaavn, iTunes) is the same song we asked for. */
object MusicMatch {
    data class Score(val title: Double, val artist: Double, val length: Double, val total: Double)

    fun score(
        wantTitle: String,
        wantArtist: String,
        wantMs: Long,
        gotTitle: String,
        gotArtist: String,
        gotMs: Long
    ): Score {
        val wantNormalized = normalize(wantTitle)
        val gotNormalized = normalize(gotTitle)

        var titleScore = when {
            wantNormalized.isEmpty() || gotNormalized.isEmpty() -> 0.0
            wantNormalized == gotNormalized -> 1.0
            else -> maxOf(
                tokenSimilarity(wantNormalized, gotNormalized),
                levenshteinSimilarity(wantNormalized, gotNormalized)
            )
        }

        // A remix / lofi / cover is a different song from the original.
        if (hasSpecialVersion(wantTitle) xor hasSpecialVersion(gotTitle)) {
            titleScore = minOf(titleScore, 0.5)
        }

        val artistScore = if (wantArtist.isBlank()) 0.5 else bestArtistOverlap(wantArtist, gotArtist)

        val lengthScore = if (wantMs <= 0L || gotMs <= 0L) {
            0.5
        } else {
            val diffSeconds = kotlin.math.abs(wantMs.toDouble() - gotMs.toDouble()) / 1000.0
            when {
                diffSeconds <= 3.0 -> 1.0
                diffSeconds <= 7.0 -> 0.8
                diffSeconds < 15.0 -> 0.4
                else -> 0.0
            }
        }

        val total = 0.5 * titleScore + 0.3 * artistScore + 0.2 * lengthScore
        return Score(titleScore, artistScore, lengthScore, total)
    }

    fun isSameSong(s: Score): Boolean =
        s.title >= 0.8 && s.artist >= 0.5 && s.length >= 0.4 && s.total >= 0.75

    private fun normalize(input: String): String {
        var text = input.lowercase(Locale.ROOT)
        text = text.replace("&", " and ")
        text = stripMarkedBrackets(text)
        text = text.replace(Regex("""\s+-\s+.*$"""), " ")

        text = Normalizer.normalize(text, Normalizer.Form.NFKD)
            .filter { c ->
                val type = Character.getType(c)
                type != Character.NON_SPACING_MARK.toInt() &&
                    type != Character.COMBINING_SPACING_MARK.toInt() &&
                    type != Character.ENCLOSING_MARK.toInt()
            }

        text = text.replace(Regex("""[^\p{L}\p{N}]+"""), " ")
        return text.trim().replace(Regex("""\s+"""), " ")
    }

    private fun stripMarkedBrackets(input: String): String {
        val removable = Regex(
            """(?i)\b(feat|ft|from|official|video|audio|lyrics?|remastered|version|full\s+song)\b"""
        )
        val out = StringBuilder()
        var i = 0
        while (i < input.length) {
            val close = when (input[i]) {
                '(' -> ')'
                '[' -> ']'
                else -> null
            }
            if (close != null) {
                val end = input.indexOf(close, i + 1)
                if (end >= 0 && removable.containsMatchIn(input.substring(i + 1, end))) {
                    out.append(' ')
                    i = end + 1
                    continue
                }
            }
            out.append(input[i])
            i++
        }
        return out.toString()
    }

    private fun hasSpecialVersion(input: String): Boolean {
        val text = Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFKD)
            .replace(Regex("""[̀-ͯ]"""), "")
        return Regex(
            """(?<![\p{L}\p{N}])(remix|lofi|lo-fi|slowed|reverb|cover|karaoke|instrumental|8d|sped\s+up)(?![\p{L}\p{N}])"""
        ).containsMatchIn(text)
    }

    private fun bestArtistOverlap(want: String, got: String): Double {
        val names = Regex(""",|&|\band\b|\bx\b|\bfeat\.?|\bft\.?|·|/""")
        val wantNames = names.split(want.lowercase(Locale.ROOT)).map { normalize(it) }.filter { it.isNotEmpty() }
        val gotNames = names.split(got.lowercase(Locale.ROOT)).map { normalize(it) }.filter { it.isNotEmpty() }
        if (wantNames.isEmpty() || gotNames.isEmpty()) return 0.0
        if (wantNames.any { w -> gotNames.any { g -> w == g } }) return 1.0
        return wantNames.maxOf { w -> gotNames.maxOf { g -> tokenSimilarity(w, g) } }
    }

    private fun tokenSimilarity(a: String, b: String): Double {
        val aTokens = a.split(' ').filter { it.isNotEmpty() }.toSet()
        val bTokens = b.split(' ').filter { it.isNotEmpty() }.toSet()
        if (aTokens.isEmpty() || bTokens.isEmpty()) return 0.0
        return (aTokens intersect bTokens).size.toDouble() / (aTokens union bTokens).size
    }

    private fun levenshteinSimilarity(a: String, b: String): Double {
        val longest = maxOf(a.length, b.length)
        if (longest == 0) return 1.0
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                current[j] = minOf(
                    current[j - 1] + 1,
                    previous[j] + 1,
                    previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
                )
            }
            previous = current
        }
        return 1.0 - previous[b.length].toDouble() / longest
    }
}
