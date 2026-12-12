package com.example.streamnest.ios

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SubtitlesTest {
    @Test
    fun parsesSrtWithTwoCuesAndCrLf() {
        val raw = "\uFEFF1\r\n00:00:01,000 --> 00:00:02,000\r\nHello\r\n\r\n" +
            "2\r\n00:00:03,500 --> 00:00:04,000\r\nWorld\r\n"

        assertEquals(
            listOf(
                Cue(1_000, 2_000, "Hello"),
                Cue(3_500, 4_000, "World")
            ),
            SubtitleParser.parse(raw)
        )
    }

    @Test
    fun parsesVttHeaderSettingsAndSkipsNote() {
        val raw = """WEBVTT

NOTE this is a note
Ignored note text

00:00:01.000 --> 00:00:02.000 align:start position:10%
Hello
"""

        assertEquals(
            listOf(Cue(1_000, 2_000, "Hello")),
            SubtitleParser.parse(raw)
        )
    }

    @Test
    fun parsesShortTimestampForm() {
        assertEquals(
            listOf(Cue(62_345, 63_000, "Short")),
            SubtitleParser.parse("01:02.345 --> 00:01:03.000\nShort")
        )
    }

    @Test
    fun stripsSimpleTagsAndAlignmentTag() {
        val raw = "00:00:00,000 --> 00:00:01,000\n{\\an8}<i>Hello</i> <b>there</b> <font color=\"red\">friend</font>"
        assertEquals(
            listOf(Cue(0, 1_000, "Hello there friend")),
            SubtitleParser.parse(raw)
        )
    }

    @Test
    fun cueAtIncludesBoundariesAndReturnsNullOutside() {
        val cues = listOf(
            Cue(100, 200, "First"),
            Cue(200, 300, "Second")
        )

        assertEquals("First", cueAt(cues, 100))
        assertEquals("First\nSecond", cueAt(cues, 200))
        assertEquals("Second", cueAt(cues, 300))
        assertNull(cueAt(cues, 99))
        assertNull(cueAt(cues, 301))
    }

    @Test
    fun skipsMalformedBlock() {
        val raw = """00:00:bad --> 00:00:02,000
Broken

00:00:03,000 --> 00:00:04,000
Good"""

        assertEquals(
            listOf(Cue(3_000, 4_000, "Good")),
            SubtitleParser.parse(raw)
        )
    }
}
