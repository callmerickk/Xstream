package com.example.streamnest.ios

import com.example.streamnest.StreamItem

object StreamQuality {

    fun text(item: StreamItem): String {
        val info = item.stream
        return listOfNotNull(
            info.name,
            info.title,
            info.description,
            info.behaviorHints?.filename
        ).joinToString(" ")
    }

    private fun resIn(t: String?): Int? {
        if (t.isNullOrBlank()) return null
        if (Regex("(?i)2160p|(?<![a-z0-9])(4k|uhd)(?![a-z0-9])").containsMatchIn(t)) {
            return 2160
        }
        val lower = t.lowercase()
        if ("1440p" in lower) return 1440
        if ("1080p" in lower) return 1080
        if ("720p" in lower) return 720
        if ("480p" in lower || "576p" in lower || "360p" in lower) return 480
        return null
    }

    fun resolution(item: StreamItem): Int {
        resIn(item.stream.behaviorHints?.filename)?.let { return it }
        resIn(text(item))?.let { return it }
        return 0
    }

    private fun guessSizeInBytes(item: StreamItem): Long? {
        item.stream.behaviorHints?.videoSize?.let { return it }
        val t = text(item).lowercase()
        val match = Regex("(\\d+(?:\\.\\d+)?)\\s*(gb|mb)(?![a-z])").find(t) ?: return null
        val v = match.groupValues[1].toDoubleOrNull() ?: return null
        return when (match.groupValues[2]) {
            "gb" -> (v * 1024.0 * 1024.0 * 1024.0).toLong()
            "mb" -> (v * 1024.0 * 1024.0).toLong()
            else -> null
        }
    }

    fun effectiveRes(item: StreamItem): Int {
        val res = resolution(item)
        if (res != 0) return res
        val size = guessSizeInBytes(item) ?: return 0
        val isEpisode = Regex("s\\d{1,2}[ ._-]?e\\d{1,3}").containsMatchIn(text(item).lowercase())
        val mb = size / 1048576.0
        return if (isEpisode) {
            when {
                mb < 300 -> 480
                mb < 700 -> 720
                mb < 3000 -> 1080
                else -> 2160
            }
        } else {
            when {
                mb < 800 -> 480
                mb < 1600 -> 720
                mb < 7000 -> 1080
                else -> 2160
            }
        }
    }

    fun label(item: StreamItem): String {
        val res = effectiveRes(item)
        return when {
            res == 2160 -> "4K"
            res > 0 -> "${res}p"
            else -> ""
        }
    }

    fun sort(list: List<StreamItem>): List<StreamItem> {
        return list.sortedWith(
            compareByDescending<StreamItem> { effectiveRes(it) }
                .thenByDescending { guessSizeInBytes(it) ?: 0L }
        )
    }
}
