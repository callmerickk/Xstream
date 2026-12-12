package com.example.streamnest.ios

import com.example.streamnest.BehaviorHints
import com.example.streamnest.StreamInfo
import com.example.streamnest.StreamItem
import kotlin.test.Test
import kotlin.test.assertEquals

class StreamQualityTest {

    @Test
    fun filename2160p() {
        val item = StreamItem(
            addonName = "a",
            stream = StreamInfo(
                null, null, null, null,
                behaviorHints = BehaviorHints(filename = "Movie.2160p.mkv", videoSize = null)
            )
        )
        assertEquals(2160, StreamQuality.resolution(item))
        assertEquals(2160, StreamQuality.effectiveRes(item))
    }

    @Test
    fun titleUhd() {
        val item = StreamItem(
            addonName = "a",
            stream = StreamInfo(
                null, null, "UHD HDR", null,
                behaviorHints = BehaviorHints(null, null)
            )
        )
        assertEquals(2160, StreamQuality.resolution(item))
    }

    @Test
    fun name720p() {
        val item = StreamItem(
            addonName = "a",
            stream = StreamInfo(
                url = null, name = "720p movie",
                behaviorHints = BehaviorHints(null, null)
            )
        )
        assertEquals(720, StreamQuality.resolution(item))
    }

    @Test
    fun filmSize2GiB() {
        // 2 GiB = 2048 MB -> film < 7000 -> 1080
        val item = StreamItem(
            addonName = "a",
            stream = StreamInfo(
                null, "Some Movie", null, null,
                behaviorHints = BehaviorHints(null, 2L * 1024 * 1024 * 1024)
            )
        )
        assertEquals(0, StreamQuality.resolution(item))
        assertEquals(1080, StreamQuality.effectiveRes(item))
    }

    @Test
    fun titleSizeEpisode() {
        // 450 MB -> < 700 -> 720
        val item = StreamItem(
            addonName = "a",
            stream = StreamInfo(
                null, "S01E02 450 MB", null, null,
                behaviorHints = BehaviorHints(null, null)
            )
        )
        assertEquals(0, StreamQuality.resolution(item))
        assertEquals(720, StreamQuality.effectiveRes(item))
    }

    @Test
    fun sortOrder() {
        val i1 = StreamItem("a", StreamInfo(null, null, "Movie 2160p", null, behaviorHints = BehaviorHints(null, 1024L)))
        val i2 = StreamItem("a", StreamInfo(null, null, "Movie 1080p", null, behaviorHints = BehaviorHints(null, 1024L)))
        val i3 = StreamItem("a", StreamInfo(null, null, "Unknown", null, behaviorHints = BehaviorHints(null, 1024L)))
        // "Unknown" has no resolution in its name, so its tiny file size makes it 480.
        val sorted = StreamQuality.sort(listOf(i3, i2, i1))
        assertEquals(listOf(2160, 1080, 480), sorted.map { StreamQuality.effectiveRes(it) })
    }
}
