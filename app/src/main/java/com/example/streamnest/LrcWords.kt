package com.example.streamnest

data class LyricWord(val text: String, val startMs: Long, val endMs: Long)
data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<LyricWord>,
    val wordTimed: Boolean
)

object LrcWords {
    private val lineTag = Regex("""^\[(\d{1,}:\d{2}(?:\.\d{2,3})?)\]""")
    private val offsetTag = Regex("""^\[offset:\s*([+-]?\d+)\s*]$""", RegexOption.IGNORE_CASE)
    private val wordTag = Regex("""<(\d{1,}:\d{2}(?:\.\d{2,3})?)>""")
    private val metadataTag = Regex("""^\[[a-zA-Z]+:.*]$""")

    private data class RawLine(
        val startMs: Long,
        val text: String,
        val wordTimed: Boolean,
        val wordParts: List<Pair<Long, String>>
    )

    fun parse(lrc: String, durationMs: Long?): List<LyricLine> {
        return try {
            val sourceLines = lrc.lines()
            var offsetMs = 0L

            for (line in sourceLines) {
                val trimmed = line.trim()
                val match = offsetTag.matchEntire(trimmed) ?: continue
                offsetMs = match.groupValues[1].toLongOrNull() ?: 0L
                break
            }

            val rawLines = mutableListOf<RawLine>()
            for (sourceLine in sourceLines) {
                var remainder = sourceLine.trimStart()
                val timestamps = mutableListOf<Long>()

                while (true) {
                    val match = lineTag.find(remainder) ?: break
                    if (match.range.first != 0) break
                    val time = parseTimestamp(match.groupValues[1]) ?: break
                    timestamps.add(adjust(time, offsetMs))
                    remainder = remainder.substring(match.range.last + 1)
                }

                if (timestamps.isEmpty()) {
                    val trimmed = sourceLine.trim()
                    if (metadataTag.matches(trimmed)) continue
                    continue
                }

                val body = remainder
                val wordMatches = wordTag.findAll(body).toList()
                val hasWordTags = wordMatches.isNotEmpty()
                val cleanText = wordTag.replace(body, "")

                for (startMs in timestamps) {
                    val parts = if (hasWordTags) {
                        wordMatches.mapIndexed { index, match ->
                            val from = match.range.last + 1
                            val until = if (index + 1 < wordMatches.size) {
                                wordMatches[index + 1].range.first
                            } else {
                                body.length
                            }
                            val time = parseTimestamp(match.groupValues[1]) ?: startMs
                            adjust(time, offsetMs) to body.substring(from, until).trim()
                        }
                    } else {
                        emptyList()
                    }
                    rawLines.add(RawLine(startMs, cleanText.trim(), hasWordTags, parts))
                }
            }

            val sorted = rawLines.sortedBy { it.startMs }
            sorted.mapIndexed { index, raw ->
                val endMs = if (index + 1 < sorted.size) {
                    sorted[index + 1].startMs
                } else {
                    durationMs?.coerceAtLeast(raw.startMs) ?: safeAdd(raw.startMs, 5000L)
                }

                val words = if (raw.wordTimed) {
                    raw.wordParts.mapIndexed { wordIndex, (wordStart, wordText) ->
                        val wordEnd = if (wordIndex + 1 < raw.wordParts.size) {
                            raw.wordParts[wordIndex + 1].first
                        } else {
                            endMs
                        }
                        LyricWord(wordText, wordStart, wordEnd.coerceAtLeast(wordStart))
                    }
                } else {
                    raw.text.split(Regex("""\s+"""))
                        .filter { it.isNotEmpty() }
                        .map { LyricWord(it, -1L, -1L) }
                }

                LyricLine(raw.startMs, endMs, raw.text, words, raw.wordTimed)
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun parseTimestamp(value: String): Long? {
        val colon = value.indexOf(':')
        if (colon <= 0) return null

        val minutes = value.substring(0, colon).toLongOrNull() ?: return null
        val secondsPart = value.substring(colon + 1)
        val dot = secondsPart.indexOf('.')
        val seconds = (if (dot >= 0) secondsPart.substring(0, dot) else secondsPart)
            .toLongOrNull() ?: return null
        if (seconds !in 0..59) return null

        val fraction = if (dot >= 0) secondsPart.substring(dot + 1) else ""
        val millis = when (fraction.length) {
            0 -> 0L
            2 -> (fraction.toLongOrNull() ?: return null) * 10L
            3 -> fraction.toLongOrNull() ?: return null
            else -> return null
        }

        return try {
            Math.addExact(Math.multiplyExact(minutes, 60_000L), seconds * 1_000L + millis)
        } catch (_: ArithmeticException) {
            null
        }
    }

    private fun adjust(timeMs: Long, offsetMs: Long): Long {
        return try {
            Math.subtractExact(timeMs, offsetMs).coerceAtLeast(0L)
        } catch (_: ArithmeticException) {
            if (offsetMs > 0) 0L else Long.MAX_VALUE
        }
    }

    private fun safeAdd(value: Long, amount: Long): Long {
        return try {
            Math.addExact(value, amount)
        } catch (_: ArithmeticException) {
            Long.MAX_VALUE
        }
    }
}
