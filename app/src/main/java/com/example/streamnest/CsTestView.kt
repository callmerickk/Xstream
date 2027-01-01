package com.example.streamnest

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Where a link's file lies, by its server's name. */
fun storageOf(host: String): String { val h = host.lowercase(); return when {
    "pixeldrain" in h -> "Pixeldrain"; "gofile" in h -> "Gofile"; "hubcloud" in h || "gamerxyt" in h -> "HubCloud"; "gdflix" in h || "gdlink" in h -> "GDFlix"
    "googleusercontent" in h || "drive.google" in h || "googlevideo" in h -> "Google"; "r2.dev" in h || "r2.cloudflarestorage" in h -> "Cloudflare R2"; "workers.dev" in h -> "Cloudflare Workers"
    "fsl" in h || "buzzheavier" in h -> "FSL"; "transfer.it" in h || "mega" in h -> "Transfer.it"; "hakunaymatata" in h || "aoneroom" in h || "inmoviebox" in h -> "MovieBox"
    h.isBlank() -> "No server"; else -> "Own server" } }

/** A player's or server's error in plain words. */
fun plainWhy(e: String?): String { val x = e.orEmpty(); return when {
    "403" in x || "401" in x -> "The server refuses it"; "404" in x || "410" in x -> "The link is gone"; "429" in x -> "The server says: too many requests"
    Regex("\\b5\\d\\d\\b").containsMatchIn(x) -> "The server is down"; "DECOD" in x -> "This phone can't decode it"; "PARSING" in x -> "It isn't a video file"
    "nothing in" in x || "no picture" in x || "TIMEOUT" in x -> "No picture in time"; "NETWORK" in x -> "No connection to the server"; x.isBlank() -> "Not played in this test"; else -> x.take(70) } }

private class SrcRow(val plugin: String, val source: String, val storage: String, val gs: List<Pair<String, CsGroup>>) {
    val plays = gs.filter { it.second.playMs != null }
    val links = gs.sumOf { it.second.links }
    val state = when { plays.isNotEmpty() -> 0; links > 0 -> 1; else -> 2 }
    val ms = plays.mapNotNull { it.second.playMs }.average().takeIf { !it.isNaN() }
    val hls = gs.any { "M3U8" in it.second.type }
    val audio = gs.flatMap { it.second.audios }.distinct()
    val q = gs.flatMap { it.second.qualities }.distinct().sortedByDescending { Regex("\\d+").find(it)?.value?.toIntOrNull()?.let { n -> if (n <= 8) n * 540 else n } ?: 0 }
    val hd = q.any { it.contains("4K", true) || (Regex("\\d+").find(it)?.value?.toIntOrNull() ?: 0) >= 1000 }
    val why = gs.firstOrNull { it.second.playMs == null }?.second?.let { it.why ?: plainWhy(it.playErr) }
}
private val stateName = listOf("Plays", "Links only", "No links")
private val stateColor = listOf(Color(0xFF5FD6A0), Color(0xFFF0BF66), Color(0xFFFF8F8A))

/** What the results show: a state, ticked filters, sorted by provider or by storage, and which groups are open. */
class CsTestFilter {
    var state by mutableIntStateOf(-1); var byStorage by mutableStateOf(false); var on by mutableStateOf(setOf<String>())
    val open: SnapshotStateMap<String, Boolean> = mutableStateMapOf()
}

@Composable
private fun Chip(t: String, on: Boolean, click: () -> Unit) = Text(t, Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) Color(0xFFF1F2F5) else Color(0xFF1D1F27)).clickable(onClick = click).padding(horizontal = 12.dp, vertical = 9.dp),
    fontSize = 12.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) Color(0xFF0D0E12) else Color(0xFFDFE2E9))

@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.csTestResults(res: List<CsTitleResult>, f: CsTestFilter, running: Boolean, retest: (Set<String>) -> Unit) {
    if (res.isEmpty()) return
    val titles = res.map { it.title }.distinct()
    val rows = res.flatMap { r -> r.groups.ifEmpty { listOf(CsGroup(r.provider, "Nothing found", "", emptyList(), emptyList(), 0, 0, 0, why = r.summary)) }.map { Triple(r.plugin.ifBlank { r.provider }, r.title, it) } }
        .groupBy { Triple(it.first, it.third.source, it.third.storage) }.map { (k, l) -> SrcRow(k.first, k.second, k.third, l.map { it.second to it.third }) }
    val shown = rows.filter { r -> (f.state < 0 || r.state == f.state) && f.on.all { when (it) { "HLS" -> r.hls; "Hindi" -> r.audio.any { a -> a.contains("hin", true) }; "Several audio" -> r.audio.size > 1; else -> r.hd } } }
    item {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Results", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(titles.joinToString(), fontSize = 12.sp, color = Muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("By provider", !f.byStorage) { f.byStorage = false }; Chip("By storage", f.byStorage) { f.byStorage = true }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("All ${rows.size}", f.state < 0) { f.state = -1 }
                stateName.forEachIndexed { i, n -> Chip("$n ${rows.count { it.state == i }}", f.state == i) { f.state = i } }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("HLS", "Hindi", "Several audio", "1080p+").forEach { n -> Chip(n, n in f.on) { f.on = if (n in f.on) f.on - n else f.on + n } }
            }
        }
    }
    val groups = shown.groupBy { if (f.byStorage) it.storage else it.plugin }.toList().sortedByDescending { (_, l) -> l.count { it.state == 0 } }
    if (groups.isEmpty()) item { Text("Nothing fits these filters", Modifier.padding(16.dp), fontSize = 13.sp, color = Muted) }
    groups.forEach { (name, l) ->
        val open = f.open[name] ?: (groups.size == 1 || f.state >= 0 || f.on.isNotEmpty())
        item(key = "g$name") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF16181F)).clickable { f.open[name] = !open }.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(if (open) "Hide" else "Show ${l.size}", fontSize = 12.sp, color = Muted)
                }
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    stateName.forEachIndexed { i, n -> l.count { it.state == i }.takeIf { it > 0 }?.let { Text("$it ${n.lowercase()}", fontSize = 12.5.sp, color = stateColor[i]) } }
                }
                if (!f.byStorage && !running) Text("Test only this", Modifier.padding(top = 8.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x1FFFFFFF)).clickable { retest(setOf(name)) }.padding(horizontal = 12.dp, vertical = 8.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                if (open) l.sortedWith(compareBy({ it.state }, { it.ms ?: 9e9 })).forEach { r ->
                    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF1E2029)).padding(11.dp)) {
                        Row { Text(r.source, Modifier.weight(1f), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            Text(stateName[r.state] + (r.ms?.let { " · ${"%.1f".format(it / 1000)} s" } ?: ""), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = stateColor[r.state]) }
                        Text(listOfNotNull(if (f.byStorage) r.plugin else r.storage.ifBlank { null }, if (r.links == 0) null else if (r.hls) "HLS" else "File", r.q.take(4).joinToString(", ").ifEmpty { null },
                            if (r.links > 0) "${r.links} link${if (r.links == 1) "" else "s"}" else null, if (titles.size > 1 && r.links > 0) "played ${r.plays.size} of ${r.gs.size} titles" else null).joinToString(" · "), fontSize = 12.sp, color = Muted)
                        if (r.audio.isNotEmpty()) Text("Audio: " + r.audio.take(8).joinToString(), fontSize = 12.sp, color = Color(0xFFD3D7E0))
                        if (r.plays.size < r.gs.size) r.why?.let { Text(it, fontSize = 12.sp, color = if (r.state == 0) Muted else Color(0xFFD3D7E0)) }
                    }
                }
            }
        }
    }
}
