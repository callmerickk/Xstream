package com.example.streamnest

object WordTiming {
  fun syllables(word: String): Int {
    if (word.isEmpty()) return 1

    val hasDevanagari = word.any { it in '\u0900'..'\u097F' }
    if (hasDevanagari) {
      var count = 0
      for (i in word.indices) {
        val ch = word[i]
        val isIndependentVowel =
          ch in '\u0904'..'\u0914' || ch == '\u0960' || ch == '\u0961'
        if (isIndependentVowel) {
          count++
        } else if (
          (ch in '\u0915'..'\u0939' || ch in '\u0958'..'\u095F') &&
          (i + 1 == word.length || word[i + 1] != '\u094D')
        ) {
          count++
        }
      }
      return maxOf(1, count)
    }

    val letters = word.filter { it.isLetter() }
    if (letters.isNotEmpty() && letters.all { it in 'a'..'z' || it in 'A'..'Z' }) {
      val lowered = letters.map { it.lowercaseChar() }
      val adjusted = if (lowered.size > 3 && lowered.last() == 'e') {
        lowered.dropLast(1)
      } else {
        lowered
      }

      var count = 0
      var inVowelGroup = false
      for (ch in adjusted) {
        val isVowel = ch in "aeiouy"
        if (isVowel && !inVowelGroup) count++
        inVowelGroup = isVowel
      }
      return maxOf(1, count)
    }

    return maxOf(1, word.length / 3)
  }

  fun fill(line: LyricLine): LyricLine {
    if (line.wordTimed || line.text.isBlank() || line.words.isEmpty()) return line

    val count = line.words.size
    val whole = if (line.endMs > line.startMs) line.endMs - line.startMs else 0L
    // 0.9.60: done a moment before the next line starts. A fast line (under 120 ms a word) used to run past its own end,
    // so the lyrics fell behind and then jumped to the next line.
    val duration = if (whole > 1_200L) whole - 200L else whole
    // Surf UI: at the pace words are sung, not spread over the whole pause until the next line (the letters came late).
    val pace = line.words.sumOf { syllables(it.text).toLong() } * 290L
    val cappedDuration = if (SurfTune.on) minOf(pace.coerceIn(duration * 55 / 100, duration * 92 / 100), count.toLong() * 900L)
    else minOf(duration, count.toLong() * 900L)
    val each = if (duration > 0L) minOf(120L, duration / count) else 120L
    val minimumDuration = count.toLong() * each
    val allocatedDuration = maxOf(cappedDuration, minimumDuration)

    val weights = line.words.map { syllables(it.text).toLong() }
    val totalWeight = weights.sum().coerceAtLeast(1L)
    val remaining = allocatedDuration - minimumDuration

    val durations = LongArray(count) { each }
    var distributed = 0L
    for (i in 0 until count) {
      val share = if (i == count - 1) {
        remaining - distributed
      } else {
        (remaining.toDouble() * weights[i].toDouble() / totalWeight.toDouble()).toLong()
      }
      durations[i] += share
      distributed += share
    }

    var cursor = line.startMs
    val timedWords = line.words.mapIndexed { index, word ->
      val end = saturatedAdd(cursor, durations[index])
      val timedWord = LyricWord(word.text, cursor, end)
      cursor = end
      timedWord
    }

    return line.copy(words = timedWords, wordTimed = true)
  }

  fun fillAll(lines: List<LyricLine>): List<LyricLine> = lines.map { fill(it) }

  fun progress(word: LyricWord, posMs: Long): Float {
    if (word.endMs <= word.startMs) {
      return if (posMs < word.startMs) 0f else 1f
    }
    if (posMs <= word.startMs) return 0f
    if (posMs >= word.endMs) return 1f
    return ((posMs - word.startMs).toDouble() /
      (word.endMs - word.startMs).toDouble()).toFloat().coerceIn(0f, 1f)
  }

  private fun saturatedAdd(a: Long, b: Long): Long =
    if (b > 0 && a > Long.MAX_VALUE - b) Long.MAX_VALUE else a + b
}
