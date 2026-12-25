package com.example.streamnest

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withTimeoutOrNull

/** 0.9.7 (addonFirst): asks the quality-lane addons (CNCVerse, HdHub) once through the cloud finder and judges "clearly better". */
object QualityLane {
    private fun lane(vm: AppViewModel, type: String, id: String): List<Addon> = vm.activeAddons().filter { a ->
        a.supports("stream", type, id) && (AddonFirst.isCncName(a.label()) || AddonFirst.isCncName(a.manifest.name) ||
            AddonFirst.isHdHubName(a.label()) || AddonFirst.isHdHubName(a.manifest.name))
    }
    fun hasAddons(vm: AppViewModel, type: String, id: String) = lane(vm, type, id).isNotEmpty()

    /** One cloud ask per title (Singleflight), cancellable (CloudFind.find stops with the caller), plus what the title
     *  page's CNCVerse schedule already has. Empty on any failure. */
    suspend fun fetch(vm: AppViewModel, type: String, id: String): List<StreamItem> = runCatching {
        Singleflight.run("qlane|$type|$id") {
            val addons = lane(vm, type, id)
            val byBase = addons.associateBy { CloudFind.baseOf(it.baseUrl) }
            val m = withTimeoutOrNull(25_000) { CloudFind.find(type, id, byBase.keys.toList()) }.orEmpty()
            val fromCloud = m.flatMap { (base, l) ->
                val a = byBase[base] ?: return@flatMap emptyList()
                CloudFind.markCloud(base, l.map { it.url })
                l.filter { !it.url.isNullOrBlank() }.map { StreamItem(a.label(), it).also { s -> StreamHeaders.remember(s) } }
            }
            // 0.9.36: CNCVerse doesn't answer cloud servers at all ("Not available from datacenter addresses"), so the cloud
            // never has its links: the phone asks those addons itself (shared with the title page's own request).
            val direct = kotlinx.coroutines.coroutineScope {
                addons.filter { m[CloudFind.baseOf(it.baseUrl)].isNullOrEmpty() }.map { a ->
                    async {
                        val l = withTimeoutOrNull(20_000) { runCatching { AddonCalls.streams("${a.baseUrl}/stream/$type/${android.net.Uri.encode(id, ":")}.json", retry = false) } }
                        if (l == null || l.isFailure) ActLog.add("NET", "quality lane · ${a.label()}: " + (if (l == null) "no answer in 20 s" else "failed (${l.exceptionOrNull()?.message?.take(80)})"))
                        l?.getOrNull().orEmpty().filter { !it.url.isNullOrBlank() }.map { StreamItem(a.label(), it).also { s -> StreamHeaders.remember(s) } }
                            .filterNot { TitleMatch.wrong(it, type, id) }
                    }
                }.awaitAll().flatten()
            }
            (fromCloud + direct + SlowAddons.links.value[id].orEmpty()).distinctBy { it.stream.url }.filter { AddonFirst.qualityOnly(it) }
        }
    }.getOrDefault(emptyList())

    private fun fps60(s: StreamItem) = Regex("(?i)\\b(50|59|60)\\s?fps\\b").containsMatchIn(listOfNotNull(s.stream.name, s.stream.title, s.stream.description, s.stream.behaviorHints?.filename).joinToString(" "))
    private fun size(s: StreamItem) = s.stream.behaviorHints?.videoSize ?: 0L

    /** null = not clearly better. 0.9.9: [allow4k] only when you chose 4K yourself, [hdrOk] only with HDR mode on —
     *  otherwise the lane stays at 1080p and below (60 fps / higher bitrate / 1080p over 720p) and never picks HDR. */
    fun reason(cur: StreamItem, c: StreamItem, hdrOk: Boolean, allow4k: Boolean = false): String? {
        val rc = c.effectiveRes(); val rn = cur.effectiveRes()
        if (!allow4k && rc > 1200) return null
        if (!hdrOk && HdrRule.named(c)) return null
        return when {
            rc >= 2160 && rn < 2160 -> "4K"
            rc > rn && rn > 0 && rc >= 1080 -> "${rc}p"
            rc >= rn && rn > 0 && fps60(c) && !fps60(cur) -> "60 fps"
            rc >= rn && rn > 0 && hdrOk && HdrRule.named(c) && !HdrRule.named(cur) -> "HDR"
            rc == rn && rn > 0 && size(c) > 0 && size(cur) > 0 && size(c) >= size(cur) * 1.35 -> "higher bitrate"
            else -> null
        }
    }
    fun score(s: StreamItem): Long = s.effectiveRes() * 1_000_000_000L + (if (fps60(s)) 1_000_000L else 0L) + (size(s) / 1_000_000)
    fun label(s: StreamItem): String = listOf(VisualTags.quality(s), VisualTags.primary(s)).filter { it.isNotBlank() }.joinToString(" ")
}
