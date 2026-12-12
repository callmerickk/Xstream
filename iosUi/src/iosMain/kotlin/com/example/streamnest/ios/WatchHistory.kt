package com.example.streamnest.ios

import com.example.streamnest.Meta
import com.example.streamnest.StreamItem
import com.example.streamnest.StreamInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import platform.Foundation.NSDate
import platform.Foundation.NSUserDefaults
import platform.Foundation.timeIntervalSince1970

@Serializable
data class WatchEntry(
    val meta: Meta,
    val videoId: String,
    val label: String,
    val stream: StreamInfo,
    val addonName: String,
    val positionMs: Long,
    val durationMs: Long,
    val updated: Long
)

object WatchHistory {
    private const val key = "xstream.history"
    private val json = Json { ignoreUnknownKeys = true }
    private val defaults = NSUserDefaults.standardUserDefaults
    private val mutableEntries = MutableStateFlow(load())
    val entries: StateFlow<List<WatchEntry>> = mutableEntries

    private fun load(): List<WatchEntry> = try {
        defaults.stringForKey(key)?.let { json.decodeFromString<List<WatchEntry>>(it) } ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    private fun store(list: List<WatchEntry>) {
        mutableEntries.value = list
        defaults.setObject(json.encodeToString(list), forKey = key)
    }

    fun save(meta: Meta, videoId: String, label: String, item: StreamItem, positionMs: Long, durationMs: Long) {
        if (positionMs < 30_000) return
        if (durationMs > 0 && positionMs > durationMs * 0.92) {
            remove(meta.id)
            return
        }
        val entry = WatchEntry(meta, videoId, label, item.stream, item.addonName, positionMs, durationMs,
            (NSDate().timeIntervalSince1970 * 1000).toLong())
        store((listOf(entry) + mutableEntries.value.filter { it.meta.id != meta.id }).take(30))
    }

    fun remove(metaId: String) {
        store(mutableEntries.value.filter { it.meta.id != metaId })
    }

    fun continueList(): List<WatchEntry> = entries.value
}
