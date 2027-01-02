package com.example.streamnest

import android.content.Context
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Starts without waiting: a streaming playlist (MPD / HLS), or a Live server file (the server on this phone prepares it). */
fun StreamItem.startsFast(): Boolean = isPlaylist() || addonName == LiveServer.NAME

/** What the title page has prepared for instant play. */
data class Prepared(
    val key: String,
    /** Short status shown under the Play button. */
    val status: String,
    val progress: Float = 0f,
    /** Saved enough: Play starts straight from storage. */
    val ready: Boolean = false,
    /** Nothing could be prepared: Play uses the normal search. */
    val failed: Boolean = false,
    val item: StreamItem? = null,
    val list: List<StreamItem> = emptyList(),
    val subs: List<Subtitle> = emptyList(),
    /** Bytes saved so far and the target. */
    val saved: Long = 0, val target: Long = 0,
    /** The paused player has opened the file and can show a picture at once (the light turns green only then). */
    val playerReady: Boolean = false,
    /** When this state was made (a plugin's link expires after a few minutes). */
    val at: Long = System.currentTimeMillis(),
)

/**
 * Instant play: as soon as a title page opens, the streams are found, the best link (your quality group → language →
 * Source Test ranking) is checked, and its first minute — or the minute from your resume point — is saved to storage.
 * Play then starts from storage like a file on a hard disk. If a link refuses, the next one is tried.
 */
object Prepare {
    val state = MutableStateFlow<Prepared?>(null)
    private var job: Job? = null
    private var saveJob: Job? = null
    private var lastResume = 0L
    private var preparedAt = 0L
    // 0.9.1 (detailTiming): time stamps for the "green breakdown" log line: job start, links in, link checked.
    @Volatile private var tStart = 0L
    @Volatile private var tLinks = 0L
    @Volatile private var tProbe = 0L
    private fun sec(a: Long, b: Long) = "%.1f".format((b - a).coerceAtLeast(0L) / 1000f)

    /** Links of each title that failed while preparing: the player's own search never tries them again. */
    private val failed = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()
    fun failedFor(id: String): Set<String> = failed[id]?.toSet().orEmpty()

    /** The CloudStream race (Quick Play's picked plugins) is still running for this title: Play waits for it (≤ 20 s). */
    val csPending = MutableStateFlow<String?>(null)
    fun csPendingFor(id: String) = csPending.value == id
    @Volatile private var csWonFor: String? = null

    // 0.9.74: the paused player's copy is length-checked before the light turns green (a 10-min "update your app" video
    // for a 53-min episode showed green, then Play had to search again).
    private class Args(val vm: AppViewModel, val ctx: Context, val type: String, val id: String, val resumeMs: Long, val durMs: Long?,
                       val quick: Boolean, val level: String, val meta: Meta?, val hd: Boolean = false)
    @Volatile private var lastArgs: Args? = null
    /** Copies rejected for their length, per title: (addon, minutes) — two sources agreeing on a length are trusted. */
    private val offLens = java.util.concurrent.ConcurrentHashMap<String, MutableList<Pair<String, Double>>>()
    private val clock = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val trustedLen = java.util.concurrent.ConcurrentHashMap<String, Double>()

    /** 0.9.48 (phone): every sound track says its language and none is one you'd hear (Purstream's French): why, else null. */
    private fun foreignOnly(vm: AppViewModel, s: StreamItem, p: androidx.media3.common.Player): String? {
        if (BuildConfig.IS_TV || OrigLang.code() == null) return null
        val codes = p.currentTracks.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO }.flatMap { g -> (0 until g.length).map { trackLang(g.getTrackFormat(it)) } }
        if (codes.isEmpty() || codes.any { it == null }) return null
        val fine = OrigLang.order(vm.userLangs()) + listOfNotNull(LangPick.current)
        return if (codes.any { it in fine }) null else "only ${codes.filterNotNull().distinct().joinToString()} audio"
    }

    /** null = fine; else why this copy is not the title (same rule as the player's wrong-title check). */
    private fun lengthProblem(a: Args, addon: String, durMs: Long): String? {
        if (durMs <= 0) return null
        val got = durMs / 60_000.0
        trustedLen[a.id]?.let { if (kotlin.math.abs(got - it) <= 3.0) return null }
        val savedMs = (a.vm.epProgress.value[a.id] ?: a.vm.progress.value.firstOrNull { it.key == a.id })?.durationMs ?: 0L
        val exp = (if (savedMs > 5 * 60_000) (savedMs / 60_000).toInt() else null)
            ?: (a.durMs?.takeIf { it > 5 * 60_000 }?.let { (it / 60_000).toInt() })
            ?: runtimeMinutes(a.meta?.runtime)
        val series = a.type == "series"
        val bad = if (exp == null) got < (if (series) 5.0 else 30.0)
            else if (!series && exp < 40) false else if (series && exp < 10) false
            else { val (lo, hi) = if (series) 0.6 to 1.4 else 0.75 to 1.35; got < exp * lo || got > exp * hi }
        if (!bad || (series && longOpening(a.id, got, exp))) return null
        val list = offLens.getOrPut(a.id) { java.util.Collections.synchronizedList(mutableListOf()) }
        val agree = list.firstOrNull { (ad, m) -> ad != addon && kotlin.math.abs(m - got) <= 3.0 }
        if (agree != null) {
            trustedLen[a.id] = got
            ActLog.add("PLAY", "title page: ${agree.first} and $addon both ${"%.0f".format(got)} min (expected ${exp ?: "?"}) — trusting the copies")
            return null
        }
        list += addon to got
        return "this copy is ${"%.0f".format(got)} min, expected about ${exp ?: (if (series) "5+" else "30+")} min"
    }

    /** 0.9.48: the next episode was made ready a while ago: its link is checked again, and looked up afresh if it expired. */
    fun recheck(id: String) {
        val st = state.value?.takeIf { it.key == id && it.ready } ?: return
        val a = lastArgs?.takeIf { it.id == id } ?: return
        val url = st.item?.stream?.url ?: return
        a.vm.viewModelScope.launch {
            val pr = StreamCache.probe(url)
            if (pr.ok || pr.busy || state.value?.key != id || lastArgs !== a) { if (pr.ok) preparedAt = System.currentTimeMillis(); return@launch }
            ActLog.add("PLAY", "next episode: the link expired (${pr.error ?: "HTTP ${pr.status}"}) — looking again")
            failed.getOrPut(id) { java.util.concurrent.ConcurrentHashMap.newKeySet() }.add(url)
            forgetStreams(id)
            if (Preloader.has(id)) Preloader.release(id)
            job?.cancel(); job = null; state.value = null
            start(a.vm, a.ctx, a.type, a.id, a.resumeMs, a.durMs, a.quick, a.level, a.meta, a.hd)
        }
    }

    fun start(vm: AppViewModel, ctx: Context, type: String, id: String, resumeMs: Long, durMs: Long?, quick: Boolean, level: String, meta: Meta? = null, hd: Boolean = false) {
        lastArgs = Args(vm, ctx, type, id, resumeMs, durMs, quick, level, meta, hd)
        val cur = state.value
        // Same title, same resume point (within 30 s), prepared or still preparing: keep it.
        val sameSpot = kotlin.math.abs(resumeMs - lastResume) < 30_000 && System.currentTimeMillis() - preparedAt < 15 * 60_000L
        if (cur != null && cur.key == id && sameSpot && !cur.failed && (job?.isActive == true || cur.ready)) return
        cancel()
        lastResume = resumeMs
        preparedAt = System.currentTimeMillis()
        // 0.9.1 (detailTiming): the breakdown clock starts here.
        if (Feature.detailTiming) { tStart = android.os.SystemClock.elapsedRealtime(); tLinks = tStart; tProbe = tStart }
        state.value = Prepared(id, "Finding streams…")
        job = vm.viewModelScope.launch {
            // CloudStream won the race: MovieBox's preparing goes on quietly (backup links) but no longer changes the status.
            csWonFor = null
            /** Plugin mode: a Netflix-type link being checked while MovieBox is already ready keeps the "Ready" showing. */
            var quiet = false
            fun put(p: Prepared) {
                if (csWonFor != id && !(quiet && !p.ready)) state.value = p
                // 0.9.1 (linkMemory): remembered for next time (the light turns green at once when this title opens again).
                if (Feature.linkMemory && p.ready && p.item != null) LinkMemory.put(ctx, id, listOf(p.item) + p.list)
            }
            // 0.9.1 (linkMemory): links remembered from an earlier visit are checked first, while a fresh search runs.
            val remembered = if (Feature.linkMemory) LinkMemory.get(ctx, id) else null
            if (remembered != null) PlayTiming.mark("remembered links: ${remembered.size} — checked first")
            // The 20-second CloudStream race is off: plugin mode's Quick Play is plugins already, addon mode never loads them.
            val csPicked = emptySet<String>()
            if (csPicked.isNotEmpty() && meta != null) launch {
                csPending.value = id
                try { csRace(vm, ctx, meta, id, csPicked, resumeMs) { state.value?.list.orEmpty() } }
                finally { if (csPending.value == id) csPending.value = null }
            }
            // Links arrive addon by addon: start checking as soon as the fast addons answered (no waiting for the slowest).
            val live = MutableStateFlow<Pair<List<StreamItem>, Boolean>>(emptyList<StreamItem>() to false)
            // 0.9.78: links that answer after the link was chosen (a slow plugin, a Nuvio plugin) join the list the
            // player gets as backups; they used to appear only after a manual refresh. The chosen link never changes.
            if (!BuildConfig.IS_TV) launch {
                suspend fun mergeLate(l: List<StreamItem>) {
                    val cur = state.value ?: return
                    if (cur.key != id || cur.item == null || l.isEmpty()) return
                    val have = cur.list.mapNotNullTo(HashSet()) { it.stream.url }
                    val fresh = l.filter { it.stream.url != null && it.stream.url !in have }
                    if (fresh.isEmpty()) return
                    val add = withContext(Dispatchers.Default) { vm.filtered(fresh).list }
                    val now = state.value ?: return
                    if (add.isNotEmpty() && now.key == id && now.item != null) state.value = now.copy(list = (now.list + add).distinctBy { it.stream.url })
                }
                live.first { (l, d) -> mergeLate(l); d }
                // Every source answered: a status written afterwards with an older list gets the late links back.
                withTimeoutOrNull(60_000) { state.first { st -> mergeLate(live.value.first); st == null || st.key != id } }
            }
            var useQuick = quick
            // Quick play's links and (after 6 s of silence) every addon's links, merged.
            var quickL: List<StreamItem> = emptyList(); var quickDone = false
            var wideL: List<StreamItem> = emptyList(); var wideDone = false
            var wide: Job? = null
            var wideOn = false
            // 0.9.1 (cloudFind): links of an addon asked directly after one of its cloud links was refused; merged into `live`.
            var extraL: List<StreamItem> = emptyList()
            val askedDirect = HashSet<String>()
            val directJobs = mutableListOf<Job>()
            suspend fun publish() {
                val l = (quickL + wideL + (if (wideOn) SlowAddons.links.value[id].orEmpty() else emptyList()) + extraL).distinctBy { it.stream.url }
                // Sorting a long list (the Live server alone can send 40+ links) runs off the screen's thread (it froze the app).
                val merged = if (wideOn) withContext(Dispatchers.Default) { vm.filtered(l).list } else l
                live.value = merged to (if (wideOn) wideDone else quickDone)
            }
            /** Quick play is slow or empty: ask every addon (HdHub…) and CNCVerse again, and prepare the best of them. */
            fun goWide(why: String) {
                if (wideOn) return
                wideOn = true
                useQuick = false
                put(Prepared(id, why))
                wide = launch {
                    launch { SlowAddons.links.collect { m -> if (m[id].orEmpty().isNotEmpty()) publish() } }
                    // 0.9.3 (devRules): a backup rule asks only its sources (not remembered as "every source"); none = as before.
                    val bOnly = Rules.backupOnly()
                    if (bOnly != null) runCatching { vm.streamsFlow(type, id, only = bOnly).collect { (l0, d) -> val l = vm.filtered(l0).list; wideL = (wideL + l).distinctBy { it.stream.url }; wideDone = d && BuildConfig.IS_TV; publish() } }
                    else runCatching { vm.progressiveStreams(type, id, false).collect { (l, d) -> wideL = (wideL + l).distinctBy { it.stream.url }; wideDone = d && BuildConfig.IS_TV; publish() } }
                    wideDone = true; publish()
                }
            }
            if (remembered != null) live.value = remembered to false
            val feeder = launch {
                if (!quick) {
                    // 0.9.1 (cloudFind): links added by a direct ask (refused cloud link) are kept when the next update arrives.
                    runCatching { vm.progressiveStreams(type, id, false).collect { (l, d) -> live.value = (if (extraL.isEmpty()) l else (l + extraL).distinctBy { x -> x.stream.url }) to d } }
                    if (!live.value.second) live.value = live.value.first to true
                    return@launch
                }
                // 6-second rule: no streaming playlist (MPD / HLS) from quick play within 6 s → the other addons' links are
                // prepared instead (MovieBox MP4s start late; they're used only when nothing else exists).
                // Instant plays never reach this (MovieBox answers in well under a second).
                val plug = vm.pluginMode()
                // Plugin mode: the picked plugins get 20 s (they search the sites by name), then every plugin is asked.
                // 0.9.3: the waits come from the rules (defaults 20 s / 6 s, as before).
                // 0.9.46 (phone): the picked plugins get 1.5 s alone, not 20 (Suits S1E2: only Netflix-type sources were asked, none
                // answered, and HDHub4U wasn't even asked for 18 s). Their links still win when they come.
                val timer = launch { delay(if (plug && !BuildConfig.IS_TV) 0L else Rules.ms(if (plug) Rules.QUICK_WAIT_PLUGINS else Rules.QUICK_WAIT_ADDONS)); if (if (plug) quickL.isEmpty() else quickL.none { it.startsFast() }) goWide("Quick play is slow — preparing a backup server…") }
                runCatching { vm.progressiveStreams(type, id, true).collect { (l, d) -> quickL = l; quickDone = d; if (l.isNotEmpty() || wideOn) publish() } }
                quickDone = true
                // Quick play's addons had nothing (MovieBox empty / busy): straight on with every addon.
                if (if (plug) quickL.isEmpty() else quickL.none { it.startsFast() }) { timer.cancel(); goWide("Quick play had nothing — checking backup servers…") }
                if (!wideOn) publish() else wide?.join()
            }
            // Nothing playing or being saved 10 s after the title page opened: CNCVerse is asked again (every 2 s until
            // it returns links, at most 20 s). It was asked once together with the quick addons.
            launch {
                delay(10_000)
                val st = state.value
                if (st != null && st.key == id && !st.ready && !st.status.startsWith("Saving") && !vm.pluginMode() && !vm.liveMode()) {
                    PlayTiming.mark("nothing ready 10 s after the title page opened — CNCVerse asked again")
                    SlowAddons.poll(vm, type, id)
                }
            }
            val subsJob = async { withTimeoutOrNull(2500) { runCatching { vm.subtitles(type, id) }.getOrDefault(emptyList()) }.orEmpty() }
            // Wait for the first links, then up to 2 s more so a better addon can still answer.
            val plugMode = vm.pluginMode()
            val ottFirst = plugMode
            val first = if (ottFirst && remembered == null) null else withTimeoutOrNull(if (plugMode) 45_000 else 30_000) { live.first { (l, d) -> d || (if (quick && !wideOn && !plugMode) l.any { it.startsFast() } else l.isNotEmpty()) } }
            // A link in your top language that starts at once (MovieBox playlist) needs no waiting; otherwise ~1 s more.
            val instant = remembered != null || live.value.first.any { vm.langRank(it) == 0 && it.startsFast() && (!quick || vm.isQuick(it)) }
            // Plugin mode: a few seconds more so the best quality (not just the fastest plugin) goes first.
            if (first != null && !first.second && !instant) withTimeoutOrNull(if (plugMode) 4_000 else 1_000) { live.first { it.second } }
            var list = live.value.first
            if (Feature.detailTiming) tLinks = android.os.SystemClock.elapsedRealtime()   // 0.9.1: links are in (green breakdown)
            // Subtitles never hold the preparing back: whatever answered within 0.7 s goes along (the player finds the rest).
            // 0.9.52 (phone): not waited for at all; the player finds them.
            val subs = if (BuildConfig.IS_TV) withTimeoutOrNull(700) { subsJob.await() }.orEmpty() else if (subsJob.isCompleted) subsJob.await() else emptyList()
            val tried = HashSet<String>()
            val bad = failed.getOrPut(id) { java.util.concurrent.ConcurrentHashMap.newKeySet() }
            var lastWhy = ""

            /** Checks one link and saves its start. true = ready. */
            suspend fun attempt(s: StreamItem, i: Int, n: Int, known: LinkProbe? = null, replace: Boolean = false): Boolean {
                val url = s.stream.url ?: return false
                val label = if (Public.dev) "${Ranker.labelOf(Ranker.groupKey(s)).substringAfter(" · ", "")} · ${qualityName(s.resolution())}" else qualityName(s.resolution())
                put(Prepared(id, "Checking ${i + 1}/$n · $label", list = list, subs = subs))
                StreamCache.register(s)
                // 0.9.4 (cloudPrep): a link the cloud checked under 10 minutes ago counts as checked (no second request).
                val cloudPr = if (known == null && Feature.cloudPrep) CloudPrep.probeOf(url) else null
                if (cloudPr != null) ActLog.add("PLAY", "prepare · ${s.addonName}: checked in the cloud (${cloudPr.size / 1_048_576} MB, ${if (cloudPr.seekable) "seekable" else "not seekable"}) — no second check")
                // 0.9.49 (phone): a playlist is opened in the waiting player at once, checked at the same time (the check came first).
                val quickMime = if (BuildConfig.IS_TV || replace || known != null || cloudPr != null) null else StreamType.mimeFor(url, s.fileName())
                if (quickMime != null) {
                    put(Prepared(id, "Ready · streaming playlist · $label", 1f, ready = true, item = s, list = list, subs = subs))
                    readyPlayer(vm, ctx, id, s, url, quickMime, subs, list, resumeMs)
                    if (Feature.detailTiming) tProbe = android.os.SystemClock.elapsedRealtime()
                    // 0.9.85: its playlist was read a moment ago: no second and third request for the same page. The player reports the rest.
                    if (SrcOrder.fastHls(s) && ManifestPeek.good(url)) { Ranker.noteHostOk(url); return true }
                    var p0 = StreamCache.probe(url)
                    // 0.9.83 (owner: "if I tapped it, it played"): one failed check threw a good playlist away for the whole title. A second one after a moment.
                    if (!p0.ok && SrcOrder.fastHls(s) && state.value?.let { it.key == id && it.playerReady } != true) {
                        delay(if (MultiAsk.isFav(s)) 900 else 500)
                        ActLog.add("PLAY", "prepare · ${s.stream.name?.substringBefore('\n')}: ${p0.error ?: "HTTP ${p0.status}"} · checked once more")
                        p0 = StreamCache.probe(url)
                    }
                    if (p0.ok || state.value?.let { it.key == id && it.playerReady } == true) { Ranker.noteHostOk(url); return true }
                    lastWhy = p0.error ?: "HTTP ${p0.status}"
                    if (Preloader.has(id)) Preloader.release(id)
                    if (state.value?.key == id) state.value = Prepared(id, "Checking another link…", list = list, subs = subs)
                    bad += url
                    if (Ranker.isDeadReason(p0.status, p0.type, url)) { Ranker.markDeadUrl(url); Ranker.recordFail(s, "prepare: $lastWhy") }
                    return false
                }
                val pr = known ?: cloudPr ?: StreamCache.probe(url)
                if (!pr.ok) {
                    // 0.9.1 (cloudFind): a link that came from the cloud was refused (401 / 403 / 410: often a link made for
                    // another device): its addon is asked directly now, once per title, and the answer joins the live list.
                    if (Feature.cloudFind && (pr.status == 401 || pr.status == 403 || pr.status == 410)) CloudFind.refusedBase(url)?.let { base ->
                        if (askedDirect.add(base)) {
                            ActLog.add("NET", "${s.addonName}: cloud link refused (HTTP ${pr.status}) — asking the addon directly")
                            directJobs += launch {
                                val more = vm.askAddonDirect(type, id, base)
                                if (more.isNotEmpty()) {
                                    extraL = (extraL + more).distinctBy { it.stream.url }
                                    live.value = (live.value.first + more).distinctBy { it.stream.url } to live.value.second
                                    ActLog.add("NET", "${s.addonName}: direct answer · ${more.size} links added")
                                } else ActLog.add("NET", "${s.addonName}: direct answer · nothing new")
                            }
                        }
                    }
                    lastWhy = pr.error ?: "HTTP ${pr.status}"
                    // 0.9.2: pixeldrain busy (403 rate limit): skipped for now only — not kept as failed, never dead.
                    if (pr.busy) { ActLog.add("PLAY", "prepare · ${s.addonName}: pixeldrain busy (403 limit) — skipped for now, not dead"); return false }
                    bad += url
                    // Dead (web page / not found / bad request / expired signed link): never again. Busy (429): just the next one.
                    if (Ranker.isDeadReason(pr.status, pr.type, url)) { Ranker.markDeadUrl(url); Ranker.recordFail(s, "prepare: $lastWhy") }
                    return false
                }
                Ranker.noteHostOk(url)
                if (Feature.detailTiming) tProbe = android.os.SystemClock.elapsedRealtime()   // 0.9.1: link checked (green breakdown)
                // Playlists (HLS / DASH) stream in small pieces: nothing to save, they start fast.
                val mime = StreamType.mimeFor(url, s.fileName())
                if (mime != null) {
                    put(Prepared(id, "Ready · streaming playlist · $label", 1f, ready = true, item = s, list = list, subs = subs))
                    readyPlayer(vm, ctx, id, s, url, mime, subs, list, resumeMs, replace)
                    return true
                }
                // 0.9.42 (phone): a tiny file is never the film (MovieBox now sends an 800 KB clip instead of the movie).
                if (!BuildConfig.IS_TV && pr.size in 1 until Rules.int(Rules.CHECK_FAKE_MB) * 1024L * 1024) {
                    lastWhy = "only a ${pr.size / 1024} KB clip"; bad += url; Ranker.markDeadUrl(url)
                    ClipWatch.clip(url, id, lastWhy)
                    ActLog.add("PLAY", "prepare · ${ClipWatch.owner(url) ?: s.addonName}: $lastWhy, not the title"); return false
                }
                if (!pr.seekable) { lastWhy = "file can't be jumped inside (not seekable)"; bad += url; return false }
                // 0.9.56 (phone): the waiting player opens the file itself and reads only what it needs (2-4 MB). Saving 8 MB of its start and
                // up to 24 MB of its end first took 17-20 s on mobile data, with the light grey.
                if (!BuildConfig.IS_TV) {
                    put(Prepared(id, "Ready · $label", 1f, ready = true, item = s, list = list, subs = subs))
                    readyPlayer(vm, ctx, id, s, url, null, subs, list, resumeMs, replace)
                    return true
                }
                // One minute from the start (or from your resume point); very big files: ~15 seconds.
                val perMin = minuteBytes(s, pr.size, durMs)
                val big = perMin > 150L * 1024 * 1024
                val want = if (big) perMin / 4 else perMin
                val startByte = if (resumeMs > 5_000 && pr.size > 0 && durMs != null && durMs > 0)
                    ((pr.size.toDouble() * resumeMs / durMs).toLong() - 2L * 1024 * 1024).coerceAtLeast(0L) / (1024 * 1024) * (1024 * 1024)
                else 0L
                val len = if (pr.size > 0) minOf(want, pr.size - startByte) else want
                val minStart = if (big) want else want / 4 // enough to start without waiting
                put(Prepared(id, "Saving ${if (big) "15 s" else "1:00"} · $label", 0f, item = s, list = list, subs = subs, target = len))
                // The player first reads the file's header (start) and its index (end: MP4 "moov", MKV "cues"), then jumps
                // to your resume point: save those too, so nothing has to come from the server before the picture.
                // The start (when resuming) and the end are fetched at the same time as each other.
                kotlinx.coroutines.coroutineScope {
                    if (startByte > 0) launch { StreamCache.save(ctx, url, 0, minOf(2L * 1024 * 1024, pr.size.coerceAtLeast(1))) { } }
                    if (pr.size > 40L * 1024 * 1024) launch {
                        val mp4 = url.contains(".mp4", true) || s.stream.behaviorHints?.filename?.endsWith(".mp4", true) == true
                        val tail = if (mp4) minOf(24L * 1024 * 1024, pr.size / 60) else minOf(8L * 1024 * 1024, pr.size / 200)
                        StreamCache.saveParts(ctx, url, pr.size - tail, tail, 2, null) { }
                    }
                }
                // Save until there is enough to start, then hand over to a paused player and stop saving: the paused player
                // keeps filling the saved video itself (two downloads of one file at once make pixeldrain & co. slow down).
                val enough = java.util.concurrent.atomic.AtomicBoolean(false)
                val savedNow = java.util.concurrent.atomic.AtomicLong(0)
                val saver = async {
                    // 4 pieces at once; the first piece done = enough to start.
                    StreamCache.saveParts(ctx, url, startByte, len, 8, onHeadDone = { enough.set(true) }, burstHead = true) { f ->
                        val done = (len * f).toLong()
                        savedNow.set(done)
                        if (!enough.get()) put(Prepared(id, "Saving ${(f * 100).toInt()}% · $label", f, item = s, list = list, subs = subs, saved = done, target = len))
                    }
                }
                while (!enough.get() && saver.isActive) delay(if (Feature.smartParts) 25 else 80)   // 0.9.1 (smartParts): 25 ms
                if (enough.get()) {
                    saver.cancel()
                    put(Prepared(id, "⚡ Ready to play instantly · ${if (big) "15 s" else "1:00"} cached · $label", 1f, ready = true,
                        item = s, list = list, subs = subs, saved = savedNow.get(), target = len))
                    readyPlayer(vm, ctx, id, s, url, null, subs, list, resumeMs, replace)
                    return true
                }
                val err = runCatching { saver.await() }.getOrNull()
                if (err == null) {
                    put(Prepared(id, "⚡ Ready to play instantly · ${if (big) "15 s" else "1:00"} cached · $label", 1f, ready = true,
                        item = s, list = list, subs = subs, saved = len, target = len))
                    readyPlayer(vm, ctx, id, s, url, null, subs, list, resumeMs, replace)
                    return true
                }
                lastWhy = err
                bad += url
                return false
            }

            // ── Plugin mode: Netflix / Prime Video / Hotstar / MPlayer first. MovieBox (DASH first) is readied at once as the
            //    backup; a Netflix-type link that gets ready afterwards (up to 30 s) replaces it before Play. Played on
            //    MovieBox anyway: the player swaps to the Netflix-type link at the same frame once it's loaded.
            // 0.9.48 (phone): the owner's order (SrcOrder). MovieBox, VegaMovies and 4KHDHub are asked together; the best of them that
            //    works turns the light green. A backup may do so after 4 s, and is replaced when one of the three comes before Play.
            if (ottFirst && !BuildConfig.IS_TV) {
                // A copy dropped after opening starts this again: the waits go on counting from the page's opening.
                val nowMs = System.currentTimeMillis()
                val t0 = clock[id]?.takeIf { nowMs - it < 40_000 } ?: nowMs.also { clock.clear(); clock[id] = it }
                val langJob = launch { OrigLang.load(vm, id) }
                var got: StreamItem? = null
                val limit = if (hd) 90_000L else 45_000L
                var said = false
                var slowSince = 0L
                while (isActive) {
                    if (got != null && !Preloader.has(id)) return@launch   // Play was pressed (or no player is kept ready)
                    if (got != null && state.value?.playerReady == true) slowSince = 0L
                    list = live.value.first.ifEmpty { list }
                    val waited = System.currentTimeMillis() - t0
                    val done = live.value.second
                    val ranked = withContext(Dispatchers.Default) { vm.rankedCandidates(list, level, quickOnly = false) }.filter { it.stream.url !in tried && it.stream.url !in bad }
                    // 0.9.52: languages and length from the playlists themselves, before one is chosen.
                    val unread = ranked.filter { it.isPlaylist() && !ManifestPeek.asked(it.stream.url) }.take(6)
                    if (unread.isNotEmpty()) {
                        val fav = unread.filter { MultiAsk.isFav(it) }
                        ManifestPeek.ask(fav.ifEmpty { unread }, if (fav.isNotEmpty()) 700 else 350)
                        // What came while the playlists were read counts too: Play4u was there, and a source read before it was taken.
                        if (fav.isEmpty() && live.value.first.any { s -> MultiAsk.isFav(s) && s.stream.url !in tried && s.stream.url !in bad && list.none { it.stream.url == s.stream.url } }) continue
                        if (OrigLang.code() == null) withTimeoutOrNull(300) { langJob.join() } }
                    val args = lastArgs
                    var dropped = false
                    for (s in ranked) {
                        val u = s.stream.url ?: continue
                        val len = ManifestPeek.of(u)?.ms ?: continue
                        val why = if (len <= 0 || args?.id != id) null else if (len < 180_000) "a clip of ${len / 1000} s" else lengthProblem(args!!, s.addonName, len)
                        if (why != null) { bad += u; dropped = true; if (len < 180_000) ClipWatch.clip(u, id, why); ActLog.add("SWITCH", "prepare · not the title ($why) · ${ClipWatch.owner(u) ?: s.addonName}") }
                    }
                    if (dropped) continue
                    // 0.9.56: what MovieBox has, and in which language (why it is or isn't the one that starts).
                    if (!said && list.any { it.isMovieBox() }) { said = true
                        ActLog.add("TITLE", "MovieBox has · " + list.filter { it.isMovieBox() }.groupingBy { (it.languages().joinToString("+").ifEmpty { "no language named" }) + (if (it.isPlaylist()) " playlist" else " file") + " " + it.effectiveRes() + "p" }
                            .eachCount().entries.joinToString { "${it.value}× ${it.key}" } + " · title is ${OrigLang.code() ?: "?"} · after ${waited} ms") }
                    val cur = got
                    val stuck = cur != null && slowSince > 0L
                    val pick = (if (cur == null || stuck) SrcOrder.now(vm, ranked, waited, done, hd)
                        else SrcOrder.now(vm, ranked.filter { SrcOrder.better(vm, it, cur, hd) }, waited, done, hd)).distinctBy { hostOf(it.stream.url) }.take(3)
                    // The title's language decides between dubs: a moment for it when the links were quicker.
                    if (pick.isNotEmpty() && OrigLang.code() == null && langJob.isActive && waited < 2_500) { withTimeoutOrNull(700) { langJob.join() }; if (OrigLang.code() != null) continue }
                    var won = false
                    for ((i, s) in pick.withIndex()) {
                        s.stream.url?.let { tried += it }
                        quiet = cur != null && !stuck
                        if (attempt(s, i, pick.size, replace = cur != null)) {
                            slowSince = 0L
                            got = s; won = true
                            PlayTiming.mark("${if (cur == null) "ready" else "better source"}: ${s.addonName} in ${System.currentTimeMillis() - t0} ms")
                            break
                        }
                    }
                    quiet = false
                    val g = got
                    if (g != null && !stuck && SrcOrder.tier(g, hd) <= (if (hd) 1 else 2) && !SrcOrder.weak(g) && SrcOrder.lang(vm, g) <= 1 && (hd || g.isMovieBox() || MultiAsk.isFav(g) || !MultiAsk.favPending(id.substringBefore(':')))) {
                        // 0.9.56 (phone): only finished once its player is really open. 6 s without: the next copy may take its place.
                        withTimeoutOrNull(6_000) { state.first { it?.key != id || it.playerReady } }
                        if (state.value?.let { it.key != id || it.playerReady } != false || !Preloader.has(id)) return@launch
                        slowSince = System.currentTimeMillis()
                        ActLog.add("PLAY", "prepare · ${g.addonName}: not open after 6 s — trying another copy too")
                        continue
                    }
                    if (won || pick.isNotEmpty()) continue
                    if (waited > limit || (done && live.value.second)) break
                    val size0 = live.value.first.size
                    withTimeoutOrNull(if (waited < 10_000) 300 else 1_000) { live.first { it.first.size != size0 || (it.second && !done) } }
                }
                if (got != null) return@launch
                list = live.value.first.ifEmpty { list }
            } else if (ottFirst) {
                val t0 = System.currentTimeMillis()
                var backup: StreamItem? = null
                var shown = 0
                while (isActive) {
                    // Play was pressed on MovieBox: the player itself swaps to the Netflix-type link now.
                    if (backup != null && !Preloader.has(id)) return@launch
                    list = live.value.first.ifEmpty { list }
                    val ranked = withContext(Dispatchers.Default) { vm.rankedCandidates(list, level, quickOnly = false) }.filter { it.stream.url !in tried && it.stream.url !in bad }
                    val ott = ranked.filter { it.isOtt() && (backup == null || vm.langRank(it) <= vm.langRank(backup!!)) }
                    if (ott.isNotEmpty() && shown == 0) { shown = 1; PlayTiming.mark("plugin: first Netflix-type link in ${System.currentTimeMillis() - t0} ms (${ott.size})") }
                    var won = false
                    for ((i, s) in ott.take(3).withIndex()) {
                        s.stream.url?.let { tried += it }
                        quiet = backup != null
                        if (attempt(s, i, minOf(3, ott.size), replace = backup != null)) { won = true; break }
                    }
                    quiet = false
                    if (won) {
                        PlayTiming.mark("plugin: Netflix-type link ready on the title page in ${System.currentTimeMillis() - t0} ms")
                        return@launch
                    }
                    val doneNow = live.value.second
                    if (backup == null && ott.isEmpty()) {
                        // MovieBox's instant playlist first; no MovieBox (all answered, or 8 s gone): VegaMovies 1080p;
                        // MovieBox's MP4 only when neither exists.
                        val waited = System.currentTimeMillis() - t0
                        val late = doneNow || waited > (if (BuildConfig.IS_TV) 8_000 else 1_500)
                        val pick = ranked.filter { it.ottTier() == 1 }.take(3)
                            .ifEmpty { if (late) ranked.filter { it.isVega() && it.effectiveRes() in 720..1080 }.take(3) else emptyList() }
                            .ifEmpty { if (late && ranked.none { it.ottTier() in 1..3 }) ranked.filter { it.ottTier() == 4 }.take(2) else emptyList() }
                            // 0.9.42: whatever does work gets ready after 6 s (HDHub4U, Rogmovies, 4KHDHub…). It used to wait up to
                            // 30 s for the picked sources to give up, so on a day they don't answer the light stayed grey.
                            // 0.9.46: 1 s; a Netflix-type link that comes later still replaces it.
                            .ifEmpty { if (!BuildConfig.IS_TV && (doneNow || waited > 1_000)) ranked.filter { !it.slowMp4() }.ifEmpty { ranked }.distinctBy { hostOf(it.stream.url) }.take(3) else emptyList() }
                        for (s in pick) {
                            s.stream.url?.let { tried += it }
                            if (attempt(s, 0, 1)) { backup = s; PlayTiming.mark("plugin: backup (${Public.streamName(s)}) ready in ${System.currentTimeMillis() - t0} ms"); break }
                        }
                    }
                    val done = live.value.second
                    val noMoreOtt = done && ranked.none { it.isOtt() }
                    if (System.currentTimeMillis() - t0 > 30_000 || (noMoreOtt && (backup != null || ranked.none { it.ottTier() in 1..2 }))) break
                    val size0 = live.value.first.size
                    withTimeoutOrNull(1_000) { live.first { it.first.size != size0 || (it.second && !done) } }
                }
                if (backup != null) return@launch
                list = live.value.first.ifEmpty { list }
            }

            while (true) {
                list = live.value.first.ifEmpty { list }
                val all0 = withContext(Dispatchers.Default) { vm.rankedCandidates(list, level, quickOnly = useQuick) }.filter { it.stream.url !in tried && it.stream.url !in bad }
                    .let { if (quick && level == "auto" && !plugMode) vm.movieBoxFirst(it) else it }
                    .let { l -> if (quick && !wideOn && !plugMode) l.filter { it.isPlaylist() } else l }
                // MovieBox MP4s through PenguPlay's server: only when nothing else can play.
                val cands = (all0.filter { !it.slowMp4() }.ifEmpty { all0 }).take(5)
                // Race the best three at once: the first server to answer with a video is prepared first.
                put(Prepared(id, "Checking ${minOf(3, cands.size)} links at once…", list = list, subs = subs))
                // The best one is a streaming playlist (MovieBox .mpd / .m3u8): it starts at once, no race needed.
                // One link per server in the race (three links on one slow server would all be slow).
                // 0.9.1 (smartParts): same race as before, but the list is kept so we know who was raced.
                val raceUrls = if (cands.size > 1 && cands.first().isPlaylist().not()) cands.distinctBy { hostOf(it.stream.url) }.take(3).mapNotNull { it.stream.url } else emptyList()
                val win = if (raceUrls.isNotEmpty()) StreamCache.race(raceUrls, 6000) else null
                val ordered = win?.let { (u, _) -> cands.sortedBy { if (it.stream.url == u) 0 else 1 } } ?: cands
                // 0.9.1 (smartParts): while the winner is being saved, the runner-up is checked in the background if the race didn't cover it.
                val runner = if (Feature.smartParts) ordered.getOrNull(1) else null
                val runnerBg = runner?.stream?.url
                    ?.takeIf { u -> win != null && u !in raceUrls && runner?.isPlaylist() != true && StreamCache.racedProbe(u) == null }
                    ?.let { u -> async { StreamCache.probe(u) } }
                var i = 0
                for (s in ordered) {
                    val su = s.stream.url
                    su?.let { tried += it }
                    var known = win?.takeIf { it.first == su }?.second
                    if (Feature.smartParts && known == null && su != null && i > 0) {
                        // 0.9.1 (smartParts): the next link was already checked (in the race or in the background): no second check.
                        known = StreamCache.racedProbe(su) ?: if (s === runner) runnerBg?.await() else null
                        if (known != null) ActLog.add("PLAY", "next link already checked — starting it without a second check")
                    }
                    if (attempt(s, i++, ordered.size, known)) {
                        runnerBg?.cancel()
                        if (csWonFor == id) { feeder.cancel(); return@launch }   // CloudStream is playing first
                        // The HD file that played for this title last time (remembered 2 days): made ready now in the
                        // background; if it's ready before Play, Play starts straight in HD.
                        val memo = if (quick && !BuildConfig.IS_TV && vm.upgradeAllowed()) HdMemo.get(ctx, id) else null
                        if (memo != null && memo.stream.url != s.stream.url) {
                            val ok = saveHdStart(ctx, memo, resumeMs, durMs ?: 0)
                            if (ok && csWonFor != id) {
                                Preloader.release(id)
                                val hdLabel = qualityName(memo.effectiveRes())
                                put(Prepared(id, "⚡ Ready in HD · $hdLabel", 1f, ready = true, item = memo, list = (list + memo).distinctBy { it.stream.url }, subs = subs))
                                readyPlayer(vm, ctx, id, memo, memo.stream.url!!, null, subs, list, resumeMs)
                                feeder.cancel(); return@launch
                            } else HdMemo.forget(ctx, id)
                        }
                        // Prepared another addon's file because quick play was slow: if MovieBox's instant playlist
                        // still answers before Play, it takes over (it starts like Netflix and plays more smoothly).
                        if (quick && !vm.isQuick(s) && !plugMode) {
                            val mb = withTimeoutOrNull(90_000) {
                                live.first { (l, _) -> l.any { it.isMovieBox() && it.isPlaylist() && vm.langRank(it) <= vm.langRank(s) && it.stream.url !in tried } }
                            }?.first?.filter { it.isMovieBox() && it.isPlaylist() && vm.langRank(it) <= vm.langRank(s) && it.stream.url !in tried }?.minByOrNull { vm.langRank(it) }
                            if (mb != null && csWonFor != id) {
                                mb.stream.url?.let { tried += it }
                                list = live.value.first
                                if (Preloader.has(id)) Preloader.release(id)
                                if (!attempt(mb, 0, 1)) readyPlayer(vm, ctx, id, s, s.stream.url!!, null, subs, list, resumeMs)
                            }
                        }
                        feeder.cancel(); return@launch
                    }
                }
                // Nothing worked yet. Addons still answering, or a slow addon (CNCVerse) still collecting: wait for new links.
                val known = list.mapNotNull { it.stream.url }.toSet() + tried
                // 0.9.1 (cloudFind): a refused cloud link's addon is being asked directly: wait for that answer (≤ 8 s) first.
                val askRunning = directJobs.filter { it.isActive }
                if (askRunning.isNotEmpty()) {
                    put(Prepared(id, "Asking the addon directly…", list = list, subs = subs))
                    withTimeoutOrNull(8_000) { askRunning.forEach { it.join() } }
                    if (live.value.first.any { it.stream.url != null && it.stream.url !in known }) continue
                }
                if (!live.value.second) {
                    put(Prepared(id, "Waiting for more addons…", list = list, subs = subs))
                    val m = withTimeoutOrNull(25_000) { live.first { (l, done) -> done || l.any { it.stream.url != null && it.stream.url !in known } } }
                    if (m != null) continue
                }
                if (!SlowAddons.watching(id)) break
                put(Prepared(id, "Waiting for more links…", list = list, subs = subs))
                val m = withTimeoutOrNull(90_000) {
                    SlowAddons.links.first { mm -> mm[id].orEmpty().any { it.stream.url != null && it.stream.url !in known } }
                }
                val more = m?.get(id)?.filter { it.stream.url != null && it.stream.url !in known } ?: break
                list = withContext(Dispatchers.Default) { vm.filtered((list + more).distinctBy { it.stream.url }).list }
                live.value = list to true
            }
            feeder.cancel()
            put(Prepared(id, "Couldn't prepare (${lastWhy.ifBlank { "no link answered" }}) — Play will search again",
                failed = true, list = list, subs = subs))
        }
    }

    /**
     * Phones: once the start is saved, a player opens it in the background and waits, paused, so Play shows the video
     * in a fraction of a second (the player is handed over). Not on TV (memory).
     */
    private fun readyPlayer(vm: AppViewModel, ctx: Context, id: String, s: StreamItem, url: String, mime: String?, subs: List<Subtitle>, list: List<StreamItem>, resumeMs: Long, replace: Boolean = false) {
        // replace: only while the title page still holds the MovieBox one (Play may have taken it meanwhile).
        if (BuildConfig.IS_TV || Preloader.has(id) != replace) return
        // 0.9.76 (Xstream 0.8.12): no hidden player while the app's memory is above 70 %.
        if (PlayerCount.heapFrac() > 0.70) { ActLog.add("PLAY", "not opened ahead — memory ${PlayerCount.usedMb()} MB in use"); return }
        val tPlayer0 = android.os.SystemClock.elapsedRealtime()   // 0.9.1 (detailTiming): paused player made now
        runCatching {
            StreamHeaders.use(url)
            val p = buildPlayer(ctx, vm, true, hidden = true, lowStart = SrcOrder.fastHls(s))
            p.setMediaItem(androidx.media3.common.MediaItem.Builder().setUri(url).apply { if (mime != null) setMimeType(mime) }
                .setSubtitleConfigurations(subtitleConfigs(subs)).build(), resumeMs)
            p.playWhenReady = false
            // Green only when the paused player has really opened the file (it can show a picture at once) AND its length
            // fits the title (0.9.74). A wrong copy is dropped here, on the title page, and the next link is prepared.
            p.addListener(object : androidx.media3.common.Player.Listener {
                override fun onPlaybackStateChanged(st: Int) {
                    if (st != androidx.media3.common.Player.STATE_READY) return
                    val cur = state.value?.takeIf { it.key == id && !it.playerReady } ?: return
                    val a = lastArgs?.takeIf { it.id == id }
                    val why = a?.let { lengthProblem(it, s.addonName, p.duration) }
                        ?: a?.let { foreignOnly(it.vm, s, p) }
                    if (why == null) {
                        state.value = cur.copy(playerReady = true)
                        ClipWatch.ok(url, id)
                        // 0.9.1 (detailTiming): where the time went, from the title page opening to green.
                        if (Feature.detailTiming) {
                            val now = android.os.SystemClock.elapsedRealtime()
                            ActLog.add("TITLE", "green breakdown · links ${sec(tStart, tLinks)} s · check ${sec(tLinks, tProbe)} s · save ${sec(tProbe, tPlayer0)} s · player ${sec(tPlayer0, now)} s")
                        }
                        return
                    }
                    ActLog.add("PLAY", "title page: wrong copy dropped before Play · ${s.addonName} · $why — preparing the next link")
                    ActLog.add("SWITCH", "prepare · wrong title (${why}) · ${s.addonName} — not used")
                    failed.getOrPut(id) { java.util.concurrent.ConcurrentHashMap.newKeySet() }.add(url)
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        if (Preloader.has(id)) Preloader.release(id)
                        if (state.value?.key != id || lastArgs?.id != id) return@post
                        job?.cancel(); job = null
                        state.value = Prepared(id, "Checking another link…", list = cur.list, subs = cur.subs)
                        val x = lastArgs!!
                        start(x.vm, x.ctx, x.type, x.id, x.resumeMs, x.durMs, x.quick, x.level, x.meta, x.hd)
                    }
                }
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    // Broken while waiting: drop it (Play then opens the link the normal way).
                    // 0.9.56 (phone): and the next copy is prepared; the light used to stay grey.
                    ActLog.add("PLAY", "title page: ${s.addonName} didn't open (${error.errorCodeName})")
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        if (!Preloader.has(id)) return@post
                        Preloader.release(id)
                        val x = lastArgs
                        if (BuildConfig.IS_TV || state.value?.key != id || x?.id != id) return@post
                        failed.getOrPut(id) { java.util.concurrent.ConcurrentHashMap.newKeySet() }.add(url)
                        job?.cancel(); job = null
                        state.value = Prepared(id, "Checking another link…", list = list, subs = subs)
                        start(x.vm, x.ctx, x.type, x.id, x.resumeMs, x.durMs, x.quick, x.level, x.meta, x.hd)
                    }
                    state.value?.takeIf { it.key == id }?.let { state.value = it.copy(playerReady = false) }
                }
            })
            p.prepare()
            Preloader.set(Preloaded(id, url, subs, s.stream.name ?: s.addonName, s.addonName, list, p))
        }
    }

    /**
     * Quick Play's CloudStream plugins: links are fetched from the moment the title page opens; the best quality is opened
     * in a paused player and, as soon as its first picture is ready, it replaces MovieBox's. 20 seconds at most — after
     * that MovieBox (prepared meanwhile) plays. true = a CloudStream link is ready.
     */
    private suspend fun csRace(vm: AppViewModel, ctx: Context, meta: Meta, id: String, picked: Set<String>, resumeMs: Long,
                               others: () -> List<StreamItem>): Boolean = kotlinx.coroutines.coroutineScope {
        val deadline = System.currentTimeMillis() + 20_000
        fun left() = deadline - System.currentTimeMillis()
        val found = MutableStateFlow<List<StreamItem>>(emptyList())
        val t0 = System.currentTimeMillis()
        val fetch = launch { PluginSources.selected(ctx, meta, id, picked).collect { s -> found.value = (found.value + s).distinctBy { it.stream.url } } }
        val tried = HashSet<String>()
        var won = false
        try {
            // Give the plugins a moment to answer together, so the best quality goes first (not just the fastest).
            withTimeoutOrNull(left()) { found.first { it.isNotEmpty() } }
            withTimeoutOrNull(minOf(3_000L, left().coerceAtLeast(0))) { found.first { it.size >= 6 } }
            while (left() > 0) {
                val next = found.value.filter { it.stream.url !in tried && it.stream.url != null }.maxByOrNull { it.resolution() }
                if (next == null) { withTimeoutOrNull(left()) { found.first { l -> l.any { it.stream.url !in tried } } } ?: break; continue }
                val url = next.stream.url!!
                tried += url
                ActLog.add("CSPLAY", "Quick Play race: trying ${next.addonName} ${qualityName(next.resolution())}")
                if (csOpen(vm, ctx, id, next, url, others, resumeMs, left())) {
                    won = true
                    PlayTiming.mark("CloudStream ready in ${(System.currentTimeMillis() - t0) / 1000.0} s · ${next.addonName} · ${qualityName(next.resolution())}")
                    break
                }
            }
        } finally { fetch.cancel() }
        if (!won) ActLog.add("CSPLAY", "Quick Play race: nothing ready in 20 s — MovieBox plays")
        won
    }

    /** One CloudStream link in a paused player; true once it can show its first picture (within [timeoutMs]). */
    private suspend fun csOpen(vm: AppViewModel, ctx: Context, id: String, s: StreamItem, url: String, others: () -> List<StreamItem>,
                               resumeMs: Long, timeoutMs: Long): Boolean {
        if (timeoutMs <= 0) return false
        if (!BuildConfig.IS_TV && PlayerCount.heapFrac() > 0.75) return false
        val ready = kotlinx.coroutines.CompletableDeferred<Boolean>()
        val subs = s.stream.subtitles.orEmpty()
        val p = runCatching {
            StreamHeaders.use(url)
            val mime = StreamType.mimeFor(url, s.fileName())
            buildPlayer(ctx, vm, true, hidden = true).apply {
                setMediaItem(androidx.media3.common.MediaItem.Builder().setUri(url).apply { if (mime != null) setMimeType(mime) }
                    .setSubtitleConfigurations(subtitleConfigs(subs)).build(), resumeMs)
                // Streaming playlists (Netflix / Prime / Hotstar / MPlayer): the lowest quality first, so its first picture
                // is ready almost at once and the light turns green sooner; Play then moves straight up to the best.
                // TV 0.8.3: MovieBox starts at its highest quality (DASH or file); playlists still start lowest, then go up.
                if (BuildConfig.IS_TV && s.isMovieBox())
                    trackSelectionParameters = trackSelectionParameters.buildUpon().setForceHighestSupportedBitrate(true).build()
                else if (mime == androidx.media3.common.MimeTypes.APPLICATION_M3U8 || mime == androidx.media3.common.MimeTypes.APPLICATION_MPD || s.isOtt())
                    trackSelectionParameters = trackSelectionParameters.buildUpon().setForceLowestBitrate(true).build()
                playWhenReady = false
                addListener(object : androidx.media3.common.Player.Listener {
                    override fun onRenderedFirstFrame() { ready.complete(true) }
                    override fun onPlaybackStateChanged(st: Int) { if (st == androidx.media3.common.Player.STATE_READY) ready.complete(true) }
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) { ready.complete(false) }
                })
                prepare()
            }
        }.getOrNull() ?: return false
        val ok = withTimeoutOrNull(timeoutMs) { ready.await() } == true
        if (!ok) { runCatching { p.release() }; return false }
        val list = (listOf(s) + others()).distinctBy { it.stream.url }
        csWonFor = id
        Preloader.release(id)                           // MovieBox's paused player, if it was ready first
        Preloader.set(Preloaded(id, url, subs, s.stream.name ?: s.addonName, s.addonName, list, p))
        state.value = Prepared(id, "⚡ Ready · ${s.addonName.removePrefix("CloudStream · ")} · ${qualityName(s.resolution())}", 1f, ready = true,
            item = s, list = list, subs = subs, playerReady = true)
        return true
    }

    /** Stop downloading (Play was pressed — the player takes over; what was saved stays saved). */
    fun stopSaving() { job?.cancel(); job = null }

    fun cancel() { job?.cancel(); job = null; saveJob?.cancel(); saveJob = null; csPending.value = null }

    fun qualityName(res: Int): String = when { res >= 1440 -> "4K"; res >= 1080 -> "1080p"; res >= 720 -> "720p"; res > 0 -> "${res}p"; else -> "Auto" }

    /**
     * While a video plays: save one minute (from the current point) of the top-ranked links in the other quality groups,
     * so switching quality starts almost at once. Runs one link at a time.
     */
    fun saveOthers(vm: AppViewModel, ctx: Context, list: List<StreamItem>, playingUrl: String, posMs: Long, durMs: Long) {
        saveJob?.cancel()
        saveJob = vm.viewModelScope.launch {
            val playing = list.firstOrNull { it.stream.url == playingUrl }
            val levels = listOf("4k", "fhd", "mhd").filter { lv -> playing == null || Ranker.tier(playing.resolution()) != Ranker.tier(AllQualityLevels.first { it.id == lv }.res) }
            for (lv in levels) {
                val s = vm.rankedCandidates(list, lv, quickOnly = true).firstOrNull { it.stream.url != playingUrl &&
                    Ranker.tier(it.resolution()) == Ranker.tier(AllQualityLevels.first { q -> q.id == lv }.res) } ?: continue
                val url = s.stream.url ?: continue
                if (isPlaylistLink(s, url)) continue
                StreamCache.register(s)
                val pr = StreamCache.probe(url)
                if (!pr.ok || !pr.seekable || pr.size <= 0) continue
                val perMin = minuteBytes(s, pr.size, durMs)
                val start = ((pr.size.toDouble() * posMs / durMs.coerceAtLeast(1)).toLong() - 1024 * 1024).coerceAtLeast(0L) / (1024 * 1024) * (1024 * 1024)
                if (Feature.bgCap && !BuildConfig.IS_TV) saveCapped(ctx, url, start, minOf(perMin, pr.size - start))
                else StreamCache.save(ctx, url, start, minOf(perMin, pr.size - start)) { }
            }
        }
    }

    /**
     * 0.9.10 (bgCap): the same minute as before, but in pieces sized to the room left under the cap. At the cap it waits
     * (what is saved stays) and goes on when the video has caught up. Stops with the play or when the job is cancelled.
     */
    private suspend fun saveCapped(ctx: Context, url: String, start: Long, length: Long) {
        val minPiece = 1L shl 20
        var off = start
        val end = start + length
        while (off < end) {
            if (!DataDiet.playing()) return
            val room = DataDiet.bgRoom(DataDiet.onWifi(ctx))
            if (room < minPiece) { kotlinx.coroutines.delay(2_000); continue }
            val n = minOf(end - off, room)
            StreamCache.save(ctx, url, off, n) { }
            off += n
        }
    }

    fun stopOthers() { saveJob?.cancel(); saveJob = null }
}

/**
 * 0.9.1 (Xstream 0.8.16–0.8.20, Feature.detailTiming): how fast a title page gets ready, in the log: page open, first
 * link, link ready (the saved start), light green (what the user sees) — one "TITLE" line each. Blink = the light's 0.6 s blink.
 */
object DetailTiming {
    @Volatile private var key: String? = null
    @Volatile private var t0 = 0L
    @Volatile private var firstLink = false
    @Volatile private var linkReady = false
    @Volatile private var green = false
    fun begin(name: String, id: String) {
        if (!Feature.detailTiming || key == id) return
        key = id; t0 = android.os.SystemClock.elapsedRealtime(); firstLink = false; linkReady = false; green = false
        ActLog.add("TITLE", "page open · $name")
    }
    private fun at(): String { val s = (android.os.SystemClock.elapsedRealtime() - t0) / 1000.0; return "%.2f s (%d blinks)".format(s, (s / 0.6).toInt() + 1) }
    fun on(p: Prepared?) {
        if (!Feature.detailTiming || p == null || p.key != key) return
        if (!firstLink && p.item != null) { firstLink = true; ActLog.add("TITLE", "first link after ${at()} · ${Public.streamName(p.item)}") }
        if (!linkReady && p.ready) { linkReady = true; ActLog.add("TITLE", "link ready after ${at()}") }
        if (!green && p.ready && (p.playerReady || BuildConfig.IS_TV)) { green = true; ActLog.add("TITLE", "light green after ${at()}"); ActLog.sendSoon() }
        if (!green && p.failed) { green = true; ActLog.add("TITLE", "nothing prepared after ${at()}") }
    }
}
