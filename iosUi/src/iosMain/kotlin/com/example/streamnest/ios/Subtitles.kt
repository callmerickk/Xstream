package com.example.streamnest.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText

data class Cue(val startMs: Long, val endMs: Long, val text: String)

object SubtitleParser {
    private val timestampPattern =
        Regex("""(\d{2,}:\d{2}:\d{2}[,.]\d{3}|\d{1,2}:\d{2}[,.]\d{3})""")
    private val simpleTagsPattern = Regex("""</?(?:i|b)\s*>|</?font\b[^>]*>""", RegexOption.IGNORE_CASE)

    fun parse(raw: String): List<Cue> {
        val normalized = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val blocks = mutableListOf<List<String>>()
        var currentBlock = mutableListOf<String>()

        for (line in normalized.lines()) {
            if (line.isBlank()) {
                if (currentBlock.isNotEmpty()) {
                    blocks += currentBlock
                    currentBlock = mutableListOf()
                }
            } else {
                currentBlock += line
            }
        }
        if (currentBlock.isNotEmpty()) blocks += currentBlock

        return blocks.mapNotNull(::parseBlock).sortedBy(Cue::startMs)
    }

    private fun parseBlock(lines: List<String>): Cue? {
        val firstLine = lines.firstOrNull()?.trimStart() ?: return null
        if (firstLine.startsWith("WEBVTT", ignoreCase = true) ||
            firstLine.startsWith("NOTE", ignoreCase = true) ||
            firstLine.equals("STYLE", ignoreCase = true) ||
            firstLine.startsWith("STYLE ", ignoreCase = true)
        ) {
            return null
        }

        val timingIndex = lines.indexOfFirst { "-->" in it }
        if (timingIndex !in 0..1) return null

        val timingLine = lines[timingIndex]
        val arrowIndex = timingLine.indexOf("-->")
        if (arrowIndex < 0) return null

        val startPart = timingLine.substring(0, arrowIndex).trim()
        val endPart = timingLine.substring(arrowIndex + 3).trim().substringBefore(' ').trim()
        val startMs = parseTimestamp(startPart) ?: return null
        val endMs = parseTimestamp(endPart) ?: return null
        if (endMs < startMs) return null

        val text = lines.drop(timingIndex + 1)
            .joinToString("\n")
            .replace("{\\an8}", "")
            .replace(simpleTagsPattern, "")
            .trim()

        return Cue(startMs, endMs, text)
    }

    private fun parseTimestamp(value: String): Long? {
        if (!timestampPattern.matches(value)) return null
        val parts = value.replace(',', '.').split(':')
        val secondsPart = parts.last().split('.')
        val seconds = secondsPart[0].toLongOrNull() ?: return null
        val millis = secondsPart[1].toLongOrNull() ?: return null

        val minutes = parts[parts.lastIndex - 1].toLongOrNull() ?: return null
        val hours = if (parts.size == 3) parts[0].toLongOrNull() ?: return null else 0L

        if (minutes >= 60 || seconds >= 60 || millis !in 0..999) return null
        return ((hours * 60 + minutes) * 60 + seconds) * 1000 + millis
    }
}

suspend fun loadSubtitles(client: HttpClient, url: String): List<Cue> =
    try {
        SubtitleParser.parse(client.get(url).bodyAsText())
    } catch (_: Exception) {
        emptyList()
    }

fun cueAt(cues: List<Cue>, positionMs: Long): String? {
    var low = 0
    var high = cues.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (cues[mid].startMs <= positionMs) low = mid + 1 else high = mid
    }

    val matching = mutableListOf<String>()
    for (index in 0 until low) {
        val cue = cues[index]
        if (positionMs >= cue.startMs && positionMs <= cue.endMs) {
            matching += cue.text
        }
    }
    return matching.takeIf { it.isNotEmpty() }?.joinToString("\n")
}

@Composable
fun SubtitleText(text: String?, modifier: Modifier = Modifier) {
    if (!text.isNullOrBlank()) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.BottomCenter
        ) {
            Text(
                text = text,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                color = Color.White,
                fontSize = 18.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
