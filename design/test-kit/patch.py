import re
J='app/src/main/java/com/example/streamnest/'
def ed(p,reps):
    s=open(J+p).read()
    for a,b in reps:
        if a not in s: print('MISS',p,a[:80]); continue
        s=s.replace(a,b,1)
    open(J+p,'w').write(s)
ed('LiquidGlass.kt',[('full ?: (Build.VERSION','full ?: (false && Build.VERSION')])
ed('MainActivity.kt',[('StreamNestTheme { AccessLocked {','StreamNestTheme { SurfTestGate(applicationContext, intent) {'),('mutableStateOf(feats.isNotEmpty()','mutableStateOf(false && feats.isNotEmpty()'),('                    PermissionIntro()\n','')])
ed('MusicActivity.kt',[('StreamNestTheme { AccessLocked {','StreamNestTheme { SurfTestGate(applicationContext, intent) {')])
ed('XconnectActivity.kt',[('StreamNestTheme { AccessLocked {','StreamNestTheme { SurfTestGate(applicationContext, intent) {')])
ed('PlayerScreen.kt',[('btnRects[k] = c.boundsInRoot() }','btnRects[k] = c.boundsInRoot(); android.util.Log.i("SURFBTN", "$k ${c.boundsInRoot().center.x.toInt()} ${c.boundsInRoot().center.y.toInt()}") }')])
ed('Screens.kt',[('    // Music (Live server): its pages open','''    LaunchedEffect(Unit) {
        vm.setText("streamMode", "regular"); vm.setText("splash", "no")
        val p = vm.profiles.value.firstOrNull() ?: Profile(id = "p1", name = "Test")
        vm.selectProfile(p); val liquidWas = vm.texts.value["liquid"]; val s77Was = vm.texts.value["surf0977"]; delay(300)
        vm.setText("allLive0975", "1"); vm.setText("liquid", SurfTest.theme); vm.setText("guideDone", "1"); vm.setText("tasteDone", "1")
        android.util.Log.i("SURFT", "after select liquid=$liquidWas s77=$s77Was"); SurfTest.app = { c -> when { c == "guide" -> GuideFilms.again(); c == "splash" -> SurfTest.splash?.invoke(); c == "who" -> vm.leaveProfile(); c == "me1" -> vm.selectProfile(vm.profiles.value.first()); c == "two" -> { vm.addProfile("Meera", false); vm.addProfile("Kids", true) }; c == "ai" -> voiceOpen = !voiceOpen; c == "june" -> vm.setText("friend", "june"); c == "aiden" -> vm.setText("friend", "aiden"); c == "stack" -> vm.setText("surfCards", "stack"); c == "fan" -> vm.setText("surfCards", "fan"); c == "cal" -> stack.add(Screen.Watchlist(true)); c == "list" -> stack.add(Screen.Watchlist()); c == "down" -> stack.add(Screen.Downloads); c == "wt" -> stack.add(Screen.Together()); c == "got" -> stack.add(Screen.Detail(Meta(id = "tt0944947", type = "series", name = "Game of Thrones", poster = "https://images.metahub.space/poster/medium/tt0944947/img"))); c == "inter" -> stack.add(Screen.Detail(Meta(id = "tt0816692", type = "movie", name = "Interstellar", poster = "https://images.metahub.space/poster/medium/tt0816692/img"))); c.startsWith("set-") -> stack.add(Screen.Settings(c.drop(4))); c == "pop" -> if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex);
             c == "hist" -> { val now = System.currentTimeMillis(); listOf(Triple("tt0944947:1:2", "Game of Thrones  S1E2", 0.4), Triple("tt0903747:2:3", "Breaking Bad  S2E3", 0.7), Triple("tt1375666", "Inception", 0.3)).forEachIndexed { i, (k, n, f) -> vm.saveProgress(Progress(k, n, "https://images.metahub.space/background/medium/${k.substringBefore(":")}/img", "http://x/y.mp4", emptyList(), (f * 3_000_000).toLong(), 3_000_000, now - i * 60_000)) }; listOf("tt0816692" to "Interstellar", "tt0468569" to "The Dark Knight", "tt6751668" to "Parasite").forEach { (k, n) -> vm.vote(Meta(id = k, name = n, poster = hdPoster(Meta(id = k))), 1); vm.toggleList(Meta(id = k, name = n, poster = hdPoster(Meta(id = k)), genres = listOf("Drama"))) } }
            c == "reset" -> { FamApp.entries.forEach { if (it != FamApp.MAIN && FamilyIcons.chosen(vm.appContext, it) != it.own) FamilyIcons.set(vm.appContext, it, it.own) }; AppIcons.setPending(vm.appContext, null); SurfTest.act?.let { AppIcons.applyAndRestart(it, FamApp.MAIN.own) } }
            c.startsWith("pick") -> FamilyIcons.set(vm.appContext, FamApp.valueOf(c.split("-")[1]), c.split("-")[2])
             c == "name" -> { vm.setText("appName", "StreamX"); android.util.Log.i("SURFT", "appName saved=${vm.texts.value["appName"]} shown=${vm.texts.value["appName"] ?: Brand.NAME}") }; c == "layout" -> stack.add(Screen.Settings("homeLayout")); c == "hide" -> { val s = vm.shelves.value.first(); vm.setText("rowsHidden", HomeHide.toggled(s, HomeHide.set(vm.texts.value["rowsHidden"]), false)); vm.setText("showRecs", "no"); vm.setText("svcRows", "off"); vm.refresh() }; c == "say" -> android.util.Log.i("SURFT", "hidden=${vm.texts.value["rowsHidden"]} recs=${vm.texts.value["showRecs"]} svc=${vm.texts.value["svcRows"]} first=${vm.shelves.value.firstOrNull()?.title}"); c == "merge" -> android.util.Log.i("SURFT", "merge " + listOf(HomeHide.merged("cwShow", "no", "yes", "no"), HomeHide.merged("cwShow", "no", "yes", null), HomeHide.merged("rowsHidden", "A|B", "C", "B"), DevDefaults.privateLink("https://v3-cinemeta.strem.io/catalog/movie/top.json"), DevDefaults.privateLink("https://x.y/eyJrIjoi/catalog/movie/a.json")).joinToString(" / ")); c == "film" -> stack.add(Screen.Player("Big Buck Bunny", "https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4", emptyList(), key = "tt0944947:1:2", type = "series")); c.startsWith("tab") -> { stack.clear(); tab = c.drop(3).toInt() }; c == "together" -> { WtSplit.set(true); Together.code.value = "XK42" }; c.startsWith("theme") -> vm.setText("liquid", c.drop(5)) } }
    }
    // Music (Live server): its pages open'''),
 ('else if (Feature.tasteRows','else if (!BuildConfig.SMOKE && Feature.tasteRows'),('else if (profile != null && !texts["guideDone"].isNullOrEmpty() && tasteTitlesDue','else if (!BuildConfig.SMOKE && profile != null && !texts["guideDone"].isNullOrEmpty() && tasteTitlesDue'),('else if (profile != null && !texts["guideDone"].isNullOrEmpty() && lookDue','else if (!BuildConfig.SMOKE && profile != null && !texts["guideDone"].isNullOrEmpty() && lookDue')])
ed('Music.kt',[('        val vid = wid.removePrefix("yt:")\n        warming = true','        val vid = wid.removePrefix("yt:"); if (vid.startsWith("demo")) return\n        warming = true')])
ed('MusicSignIn.kt',[('    if (!Feature.musicOrbit) {\n        content()','    if (BuildConfig.SMOKE || !Feature.musicOrbit) {\n        content()')])
ed('Tour.kt',[('fun TourOverlay(screen: String, allSteps: List<TourStep>) {','fun TourOverlay(screen: String, allSteps: List<TourStep>) {\n    if (BuildConfig.SMOKE) return')])
ed('SurfUi.kt',[('        val full = constraints.maxWidth.toFloat()\n        val edge','        Box(Modifier.fillMaxSize().onGloballyPositioned { android.util.Log.i("SURFT", "barY ${it.positionInRoot().y + it.size.height / 2}") })\n        val full = constraints.maxWidth.toFloat()\n        val edge')])
ed('Music.kt',[('''        .setUri(when {
''','''        .setUri(when {
            t.id.startsWith("yt:demo") -> "https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4"
'''),('.apply { if (t.format == "ytv") setMime','.apply { if (t.format == "ytv" && !t.id.startsWith("yt:demo")) setMime')])
ed('MusicLyricsPro.kt',[('    suspend fun candidates(t: LiveServer.Track, vid: String?): List<Pick> {\n','''    suspend fun candidates(t: LiveServer.Track, vid: String?): List<Pick> {
        if (t.id.startsWith("yt:demo")) return listOf(Pick("T", (0..150).map { i -> val x = listOf("Tere bina jeena bhi kya jeena", "Dil ne kaha tha tum aaoge", "Raaton ko jaage khwaab hamare", "Slow tide, carry me home tonight")[i % 4]; WordTiming.fill(LyricLine(i * 4000L, i * 4000L + 4000L, x, x.split(" ").map { LyricWord(it, -1, -1) }, false)) }, null, 1.0)).also { cache[t.id] = it }
''')])
open(J+'SurfTest.kt','w').write('''package com.example.streamnest
import androidx.compose.runtime.*
/** Emulator check only: this file is on the test branch and never in a release. */
object StartupTest { val n = mutableIntStateOf(0) }
object SurfTest {
    var theme = "surf"; var app: ((String) -> Unit)? = null; var act: android.app.Activity? = null; var splash: (() -> Unit)? = null; private var reg = false
    val names = listOf("Slow Tide" to "Coral Room", "Raat Ka Rang" to "Meera Sen", "Khwaab" to "Dev Anand Rao", "Neon Harbour" to "Vela", "Paper Boats" to "Ishaan Kay", "Dooriyan" to "Meera Sen", "Glass Garden" to "Coral Room", "Monsoon Drive" to "Vela", "Saanjh" to "Dev Anand Rao", "Afterglow" to "Ishaan Kay", "Blue Hour" to "Vela", "Tum Aur Main" to "Meera Sen")
    val items get() = names.mapIndexed { i, (n, a) -> YtmItem(YtmKind.SONG, "demo$i", n, a, "https://picsum.photos/seed/xs$i/600", durationMs = 200_000) }
    fun start(ctx: android.content.Context) {
        if (reg) return; reg = true
        androidx.core.content.ContextCompat.registerReceiver(ctx, object : android.content.BroadcastReceiver() { override fun onReceive(c: android.content.Context, i: android.content.Intent) { go(ctx, i.getStringExtra("c").orEmpty()) } }, android.content.IntentFilter("T"), androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
    }
    fun go(ctx: android.content.Context, c: String) { android.util.Log.i("SURFT", "cmd $c"); when {
        c == "play" -> { names.indices.forEach { MusicPlayer.counterparts["demo$it"] = "demov$it" }; MusicPlayer.playList(ctx, items, 4, "Demo") }
        c == "history" -> kotlinx.coroutines.MainScope().launch2 { items.forEach { i -> repeat(1 + i.id.last().digitToInt() % 4) { MusicLibraryStore.recordPlay(ctx, i) } } }
        c == "widget" -> act?.let { a -> android.app.Dialog(a).apply { val l = android.widget.LinearLayout(a).apply { orientation = 1; setPadding(30, 30, 30, 30) }; val h = (a.resources.displayMetrics.density * 170).toInt()
            l.addView(MusicWidgetTest.main(ctx).apply(ctx, l), android.widget.LinearLayout.LayoutParams(-1, h)); l.addView(SurfRecs.views(ctx, 1).apply(ctx, l), android.widget.LinearLayout.LayoutParams(-1, h)); setContentView(l); window?.setLayout(-1, -2); show() } }
        c == "expand" -> ctx.startActivity(android.content.Intent(ctx, SurfExpandActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK).apply { sourceBounds = android.graphics.Rect(900, 1500, 1000, 1600) })
        c == "off" -> SurfWidget.power(ctx) {}
        c == "now" -> MusicPlayer.openNowTick.value++
        c.startsWith("view") -> SurfTune.view.intValue = c.drop(4).toInt()
        c == "video" -> MusicPlayer.swapVersion(ctx, "demov4", true)
        c == "next" -> MusicPlayer.next(); c == "toggle" -> MusicPlayer.toggle(); c == "sound" -> SurfTune.sound.value = true
        else -> app?.invoke(c)
    } }
    private fun kotlinx.coroutines.CoroutineScope.launch2(b: suspend () -> Unit) { kotlinx.coroutines.CoroutineScope(coroutineContext).let { s -> kotlinx.coroutines.runBlocking { b() } } }
}
@Composable fun SurfTestGate(ctx: android.content.Context, i: android.content.Intent?, content: @Composable () -> Unit) {
    val lc = androidx.compose.ui.platform.LocalContext.current; SideEffect { SurfTest.act = lc as? android.app.Activity }
    remember { SurfTest.theme = i?.getStringExtra("theme") ?: SurfTest.theme; Cloud.decided.value = true; SurfTest.start(ctx); true }
    content()
}
object MusicWidgetTest { fun main(c: android.content.Context) = SurfWidget.whole(c) }
''')
ed('Screens.kt',[('    var showSplash by remember { mutableStateOf(!StartupState.splashShown','    LaunchedEffect(Unit) { SurfTest.splash = { StartupTest.n.intValue++ } }\n    var showSplash by remember(StartupTest.n.intValue) { mutableStateOf(StartupTest.n.intValue > 0 || !StartupState.splashShown')])
ed('MainActivity.kt',[('CrashNotice()','if (!BuildConfig.SMOKE) CrashNotice()')])

ed('ConnectTab.kt',[('XconnectHome(\n        SocialXcStore,','XconnectHome(\n        DemoStore,')])
ed('XcNames.kt',[('XcNameGate(change: Boolean = false','XcNameGate(change: Boolean = false')])
open(J+'DemoStore.kt','w').write('''package com.example.streamnest
import com.example.streamnest.xconnect.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.*
/** Emulator check only. */
object DemoStore : XcStore {
    private val T get() = System.currentTimeMillis()
    private val w = List(32) { (0.2f + 0.8f * kotlin.math.abs(kotlin.math.sin(it * 1.7f))).coerceIn(0f, 1f) }
    private var n = 0
    private fun m(chat: String, from: String, ago: Int, text: String = "", voice: XcVoice? = null, photo: XcPhoto? = null, reply: XcQuote? = null, re: Map<String, List<String>> = emptyMap()) =
        XcMessage("d${n++}", chat, from, if (from == "me") "You" else from.replaceFirstChar { it.uppercase() }, T - ago * 60_000L, text, photo, voice, reply, re, viewOnce = photo?.label?.startsWith("View once") == true)
    private val data = HashMap<String, MutableStateFlow<List<XcMessage>>>().apply {
        put("a", MutableStateFlow(listOf(m("a", "meera", 40, "Aaj phir baarish"), m("a", "meera", 39, "Chhat pe aa gayi main"), m("a", "me", 34, "Uff, kitna sundar! Ruko, iske liye ek gaana hai", re = mapOf("\u2764\uFE0F" to listOf("meera"))), m("a", "me", 33, XcRich.song("dQw4w9WgXcQ", "Naav", "Coral Room")),
            m("a", "meera", 31, voice = XcVoice(14_000, w, null)), m("a", "meera", 30, photo = XcPhoto(null, "View once \u00b7 tap to open"), text = ""), m("a", "meera", 28, XcRich.film("movie", "tt1254207", "Big Buck Bunny (2008)")),
            m("a", "meera", 26, XcRich.poll("Film kab dekhein?", listOf("Aaj raat 9 baje", "Kal shaam")), re = mapOf(XcRich.votes[0] to listOf("meera", "kabir"), XcRich.votes[1] to listOf("me"))), m("a", "me", 20, XcRich.sticker(xcStickers[0].id, "x")), m("a", "me", 12, "Haan, ginger wali", reply = XcQuote("d0", "Meera", "Aaj phir baarish")), m("a", "meera", 10, "Baarish mein chai, abhi?"))))
        put("b", MutableStateFlow(listOf(m("b", "kabir", 90, "Sat 9 pm, sab free?")))); put("c", MutableStateFlow(listOf(m("c", "tara", 200, voice = XcVoice(9_000, w, null)))))
        put("g", MutableStateFlow(listOf(m("g", "kabir", 60, "Scooter ya gaadi?"), m("g", "me", 50, "Friday! Subah beach pe honge"), m("g", "tara", 45, "Tickets ho gayi!"))))
        for (x in listOf("d", "e", "f", "h")) put(x, MutableStateFlow(listOf(m(x, "me", 2000, "See you there"))))
    }
    private fun c(id: String, name: String, col: Long, un: Int = 0, pin: Boolean = false, g: Boolean = false, on: Boolean = false, ty: String = "", fav: Boolean = false, arch: Boolean = false) = XcChat(id, name, "u$id", col, group = g, pinned = pin, unread = un, online = on, typing = ty, favourite = fav, archived = arch, last = data[id]!!.value.last())
    private val list = MutableStateFlow(listOf(c("a", "Meera", 0xFFFF9BD2, 2, true, on = true), c("b", "Kabir", 0xFFFFB46B, 1, true), c("c", "Tara", 0xFF2EE6C5, 0, true, ty = "Tara"), c("g", "Goa gang", 0xFF7BE0FF, 4, g = true), c("d", "Zoya", 0xFFC7A6FF, fav = true), c("e", "Dev", 0xFFFF8A80), c("f", "Anya", 0xFF7BE0FF), c("h", "Rohan", 0xFFFFE07A, arch = true)))
    override val chats: StateFlow<List<XcChat>> = list
    override fun messages(chatId: String): StateFlow<List<XcMessage>> = data[chatId]!!
    private fun up(id: String, f: (XcChat) -> XcChat) { list.value = list.value.map { if (it.id == id) f(it) else it } }
    override suspend fun sendText(chatId: String, text: String, reply: XcQuote?) { data[chatId]!!.value += m(chatId, "me", 0, text, reply = reply); up(chatId) { it.copy(typing = "Meera") }; CoroutineScope(Dispatchers.Main).launch { delay(2500); up(chatId) { it.copy(typing = "") }; data[chatId]!!.value += m(chatId, "meera", 0, "Haha, pakka!") } }
    override suspend fun sendPhoto(chatId: String, file: java.io.File, caption: String, reply: XcQuote?) {}
    override suspend fun sendVoice(chatId: String, file: java.io.File, durationMs: Long, wave: List<Float>, reply: XcQuote?) {}
    override fun react(chatId: String, messageId: String, emoji: String) { data[chatId]!!.value = data[chatId]!!.value.map { if (it.id != messageId) it else it.copy(reactions = it.reactions.mapValues { r -> r.value - "me" }.filterValues { r -> r.isNotEmpty() }.let { r -> r + (emoji to r[emoji].orEmpty() + "me") }) } }
    override fun opened(chatId: String) { up(chatId) { it.copy(unread = 0) } }
    override fun closed(chatId: String) {}
    override fun toggleFavourite(chatId: String) = up(chatId) { it.copy(favourite = !it.favourite) }
    override fun togglePin(chatId: String) = up(chatId) { it.copy(pinned = !it.pinned) }
    override fun toggleMute(chatId: String) = up(chatId) { it.copy(muted = !it.muted) }
    override fun toggleArchive(chatId: String) = up(chatId) { it.copy(archived = !it.archived) }
    override fun markVerified(chatId: String) {}
    override fun safetyNumber(chatId: String) = "1".repeat(60)
    override val editable get() = true
    override val encrypted get() = false
    override val voiceNotes get() = true
    override val keepsPhotos get() = true
    override suspend fun sendKept(chatId: String, file: java.io.File, reply: XcQuote?) { data[chatId]!!.value += m(chatId, "me", 0, photo = XcPhoto(file.path, "23 h left", 0.75f)) }
    fun pic(ctx: android.content.Context) { val f = java.io.File(ctx.cacheDir, "t.jpg"); val b = android.graphics.Bitmap.createBitmap(900, 1200, android.graphics.Bitmap.Config.ARGB_8888); android.graphics.Canvas(b).apply { drawColor(0xFF3377AA.toInt()); drawCircle(450f, 400f, 200f, android.graphics.Paint().apply { color = 0xFFFFDD88.toInt() }) }; f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }; kotlinx.coroutines.MainScope().launch { sendKept("a", f, null) } }
    fun now() { XcNow.list.value = listOf(XcNow.Entry("ua", "Meera", true, "dQw4w9WgXcQ", "Naav", "Coral Room", T), XcNow.Entry("ub", "Kabir", false, "tt1254207", "Big Buck Bunny", "", T)) }
}
''')
s=open(J+'SurfTest.kt').read()
s=s.replace('        c == "next" ->','        c == "pic" -> DemoStore.pic(ctx); c == "xnow" -> DemoStore.now()\n        c.startsWith("call") -> { val on = c == "callon"; val i = com.example.streamnest.xconnect.XcCallInfo("t1", "ua", "Meera", false, incoming = true, phase = if (on) com.example.streamnest.xconnect.XcCallPhase.Connected else com.example.streamnest.xconnect.XcCallPhase.Ringing, startedAt = System.currentTimeMillis()); XcCalls.state.value = if (c == "callend") null else i; if (c == "callring") ctx.startActivity(android.content.Intent(ctx, XcCallActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }\n        c == "faces" -> Thread { listOf("ua" to 1027, "ub" to 1005, "uc" to 1011, "ud" to 338, "ue" to 1012).forEach { (u, n) -> runCatching { java.io.File(java.io.File(ctx.filesDir, "xc-faces").apply { mkdirs() }, "$u.jpg").writeBytes(java.net.URL("https://picsum.photos/id/$n/192").readBytes()) } }; XcFaces.changed.value++ }.start()\n        c.startsWith("chat") -> ConnectOpen.chat.value = c.drop(4)\n        c == "next" ->',1)
open(J+'SurfTest.kt','w').write(s)
ed('SurfGuide.kt',[('coerceAtMost(0.05f)','coerceAtMost(0.6f)')])
import shutil
shutil.copy('/home/claude/work/t/srv/t.mp4','tools/t.mp4')
ed('YtDirect.kt',[('        val now = System.currentTimeMillis()\n        synchronized(cache) { cache[videoId] }','        return@withContext Src("http://10.0.2.2:8077/t.mp4", null, false, "x", 720)\n        val now = System.currentTimeMillis()\n        synchronized(cache) { cache[videoId] }')])
ed('SurfEdit.kt',[('        ActLog.add("GIF", ','        android.util.Log.i("SURFT", "gif sizes w=${w?.map { it.side }} t=${t?.size} full=${t?.take(2)?.map { it.full }}"); ActLog.add("GIF", ')])
shutil.copy('/home/claude/work/t/srv/mock.py','tools/mock.py')
ed('Ai.kt',[('https://api.groq.com/openai/v1/chat/completions','http://10.0.2.2:8077/chat')])
ed('Friend.kt',[('https://api.groq.com/openai/v1/audio/transcriptions','http://10.0.2.2:8077/transcriptions'),
 ('n++; if (done()) break','n++; if (SurfTest.voiceIn && n in 8..40) for (z in 0 until k) b[z] = (9000 * kotlin.math.sin(z * 0.3)).toInt().toShort(); if (SurfTest.voiceIn && n !in 8..40) for (z in 0 until k) b[z] = (z % 9).toShort(); if (done()) break')])
s=open(J+'SurfTest.kt').read(); s=s.replace('var theme = "surf";','var theme = "surf"; var voiceIn = false;',1); open(J+'SurfTest.kt','w').write(s)
s=open(J+'Screens.kt').read(); s=s.replace('SurfTest.app = { c -> when { ','''SurfTest.app = { c -> when { c == "gkey" -> { vm.setText("aiKey_groq", "test"); vm.setText("aiOn", "yes"); vm.setText("geminiLive", "yes") }
             c == "vin" -> SurfTest.voiceIn = !SurfTest.voiceIn
             c.startsWith("ask") -> VoiceAskBus.pending.value = if (c == "ask") "Is this film calm?" else "Tell me a fun fact number ${c.drop(3)}"
             ''',1); assert 'gkey' in s; open(J+'Screens.kt','w').write(s)
s=open(J+'ActLog.kt').read(); import re
m=re.search(r'fun add\(([^)]*)\)[^{=]*\{',s); print('ACT',m and m.group(0)); a=[x.split(':')[0].strip().split()[-1] for x in m.group(1).split(',')]
s=s[:m.end()]+' android.util.Log.i("SURFT", "LOG $%s $%s");'%(a[0],a[1])+s[m.end():]; open(J+'ActLog.kt','w').write(s)

import re as _r
s=open(J+'FriendWindow.kt').read(); s=s.replace('private class WinBody','internal class WinBody',1).replace('private class WinBit','internal class WinBit',1)
s=_r.sub(r'(val body = remember\(june\) \{ WinBody \{.*\} \})\n',r'\1; SurfTest.win = body\n',s,1); assert 'SurfTest.win' in s; open(J+'FriendWindow.kt','w').write(s)
s=open(J+'SurfTest.kt').read(); s=s.replace('var voiceIn = false;','var voiceIn = false; internal var win: WinBody? = null;',1); open(J+'SurfTest.kt','w').write(s)
s=open(J+'Screens.kt').read(); s=s.replace('c == "vin" ->','c.startsWith("win") -> SurfTest.win?.play(c.drop(3).toInt())\n             c == "pals" -> Social.friends.value = listOf(Person("u1", "Meera"), Person("u2", "Sam"))\n             c == "vin" ->',1); open(J+'Screens.kt','w').write(s)

s=open(J+'Screens.kt').read(); s=s.replace('c == "vin" ->','c == "song" -> { SurfTune.set(vm.appContext, true); val l = (1..5).map { LiveServer.Track(id = "t$it", title = "Tone $it", artist = "Test") }; l.forEach { MusicPlayer.resolved[it.id] = "http://10.0.2.2:8077/${it.id}.wav" }; MusicPlayer.play(vm.appContext, l, 0) }\n             c == "nx" -> MusicPlayer.next()\n             c == "vin" ->',1)
s=s.replace('SurfTest.app = { c -> when {','val scope0 = kotlinx.coroutines.MainScope(); SurfTest.app = { c -> when {',1); assert 'scope0' in s; open(J+'Screens.kt','w').write(s)
s=open(J+'MusicLog.kt').read() if __import__('os').path.exists(J+'MusicLog.kt') else None
import glob
for f in glob.glob(J+'*.kt'):
    x=open(f).read()
    m=_r.search(r'object MusicLog\b[\s\S]*?fun add\((\w+): String[^)]*\)[^{=]*([{=])',x)
    if m:
        if m.group(2)=='{': x=x[:m.end()]+' android.util.Log.i("SURFT", "MUS $%s");'%m.group(1)+x[m.end():]; open(f,'w').write(x)
        print('MUSLOG',f[-20:],m.group(2)); break

s=open(J+'MusicFade.kt').read(); s=s.replace('live = this; main.addListener(this) }','live = this; main.addListener(this); h.post(object : Runnable { override fun run() { if (main.playWhenReady) android.util.Log.i("SURFT", "VOL ${main.currentMediaItem?.mediaId} v=${"%.2f".format(main.volume)} p=${main.currentPosition} ${main.isPlaying} | tail ${tail?.let { "v=${"%.2f".format(it.volume)} p=${it.currentPosition} ${it.isPlaying}" }}"); h.postDelayed(this, 100) } }) }',1); assert 'VOL' in s; open(J+'MusicFade.kt','w').write(s)
