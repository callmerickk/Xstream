package com.example.streamnest

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/** A part of a video that viewers marked: [kind] = one of [XpressSkips.Kinds]. */
class XpSkip(val from: Long, val to: Long, val kind: String)

/**
 * Sponsor skipping in Xpress, with the public SponsorBlock list (sponsor.ajay.app; its data is CC BY-NC-SA 4.0, credited in the panel).
 * Asked with the first 4 letters of the video id's hash, as their API offers: the list never learns which video is played.
 */
object XpressSkips {
    /** What can be skipped: their name → ours, and whether it is on from the start. */
    val Kinds: List<Triple<String, String, Boolean>> = listOf(
        Triple("sponsor", "Sponsors", true), Triple("selfpromo", "Self promotion", true), Triple("interaction", "Like and subscribe reminders", true),
        Triple("intro", "Intros", false), Triple("outro", "End cards", false), Triple("preview", "Recaps", false), Triple("music_offtopic", "Talk in music videos", false),
    )
    val Start: Set<String> = Kinds.filter { it.third }.mapTo(HashSet()) { it.first }
    fun said(kind: String) = when (kind) { "sponsor" -> "Sponsor skipped"; "selfpromo" -> "Promotion skipped"; "interaction" -> "Reminder skipped"; "intro" -> "Intro skipped"; "outro" -> "End card skipped"; "preview" -> "Recap skipped"; else -> "Talk skipped" }

    private val known = ConcurrentHashMap<String, List<XpSkip>>()

    /** Every marked part of the video (all kinds), or empty when there are none or the list didn't answer. */
    suspend fun of(videoId: String, durMs: Long): List<XpSkip> = known[videoId] ?: withContext(Dispatchers.IO) {
        try {
            val hash = java.security.MessageDigest.getInstance("SHA-256").digest(videoId.toByteArray()).joinToString("") { "%02x".format(it) }.take(4)
            val url = "https://sponsor.ajay.app/api/skipSegments/$hash".toHttpUrl().newBuilder()
                .addQueryParameter("categories", Kinds.joinToString(",", "[", "]") { "\"${it.first}\"" }).addQueryParameter("actionTypes", "[\"skip\"]").build()
            val root = YtDirect.http.newCall(Request.Builder().url(url).header("User-Agent", "Xstream").build()).execute().use { r ->
                if (r.code == 404) return@withContext emptyList<XpSkip>().also { known[videoId] = it }   // nothing marked
                if (!r.isSuccessful) { ActLog.add("XPRESS", "skips · HTTP ${r.code}"); return@withContext emptyList() }
                r.body?.string()?.let { Api.json.parseToJsonElement(it) as? JsonArray }
            }
            val mine = root.orEmpty().firstOrNull { ((it as? JsonObject)?.get("videoID") as? JsonPrimitive)?.contentOrNull == videoId } as? JsonObject
            val out = (mine?.get("segments") as? JsonArray).orEmpty().mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val s = (o["segment"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull } ?: return@mapNotNull null
                if (s.size < 2 || s[1] - s[0] < 1.0) return@mapNotNull null
                // Marked on another cut of the video (another length): the times would be wrong.
                val long = (o["videoDuration"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
                if (long > 0 && durMs > 0 && kotlin.math.abs(long * 1000 - durMs) > 5_000) return@mapNotNull null
                XpSkip((s[0] * 1000).toLong(), (s[1] * 1000).toLong(), (o["category"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null)
            }.sortedBy { it.from }
            if (known.size > 200) known.clear()
            known[videoId] = out
            if (out.isNotEmpty()) ActLog.add("XPRESS", "$videoId · ${out.size} parts to skip known")
            out
        } catch (e: CancellationException) { throw e } catch (e: Exception) { ActLog.add("XPRESS", "skips · ${e.javaClass.simpleName}"); emptyList() }
    }
}
