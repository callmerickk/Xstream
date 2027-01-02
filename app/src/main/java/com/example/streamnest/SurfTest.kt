package com.example.streamnest
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
/** Emulator check only: this file is on the test branch and never in a release. */
object StartupTest { val n = mutableIntStateOf(0) }
object SurfTest { val cr = mutableIntStateOf(0); val films = mutableStateOf(false)
    @Volatile var freeze = false
    val upd = kotlinx.coroutines.flow.MutableStateFlow<UpdateInfo?>(null)
    @Volatile var gfreeze = false
    var theme = "surf"; var voiceIn = false; internal var win: WinBody? = null; var app: ((String) -> Unit)? = null; var act: android.app.Activity? = null; var splash: (() -> Unit)? = null; private var reg = false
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
        c == "pic" -> DemoStore.pic(ctx); c == "xnow" -> DemoStore.now()
        c.startsWith("call") -> { val on = c == "callon"; val i = com.example.streamnest.xconnect.XcCallInfo("t1", "ua", "Meera", false, incoming = true, phase = if (on) com.example.streamnest.xconnect.XcCallPhase.Connected else com.example.streamnest.xconnect.XcCallPhase.Ringing, startedAt = System.currentTimeMillis(), connectedAt = System.currentTimeMillis() - 83_000); XcCalls.state.value = if (c == "callend") null else i; if (c == "callring") ctx.startActivity(android.content.Intent(ctx, XcCallActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        c == "faces" -> Thread { listOf("ua" to 1027, "ub" to 1005, "uc" to 1011, "ud" to 338, "ue" to 1012).forEach { (u, n) -> runCatching { java.io.File(java.io.File(ctx.filesDir, "xc-faces").apply { mkdirs() }, "$u.jpg").writeBytes(java.net.URL("https://picsum.photos/id/$n/192").readBytes()) } }; XcFaces.changed.value++ }.start()
        c.startsWith("chat") -> ConnectOpen.chat.value = c.drop(4)
        c == "next" -> MusicPlayer.next(); c == "toggle" -> MusicPlayer.toggle(); c == "sound" -> SurfTune.sound.value = true
        c.startsWith("pose") -> win?.let { b -> freeze = true; val P = listOf(
            listOf("grin", 0f, 3f, -1f, 0f, 0f, 0f, 0f, 0f), listOf("wow", 2f, -34f, 1f, 3f, 0f, 0f, 0f, 1f), listOf("grin", 20f, -32f, 0.8f, 11f, 1f, 0f, 0f, 1f),
            listOf("grin", 20f, -32f, 0.8f, 11f, 1f, 1.154f, 0f, 1f), listOf("kiss", 12f, -33f, 0.85f, 6f, 1.2f, 0f, 1f, 1f), listOf("lkl", -34f, -26f, 0.9f, -20f, 0f, 0f, 0f, 1f), listOf("lkr", 34f, -26f, 0.9f, 20f, 0f, 0f, 0f, 1f))[c.drop(4).toInt()]
            b.face = P[0] as String; b.show = b.face; b.x = P[1] as Float; b.y = P[2] as Float; b.z = P[3] as Float; b.a = P[4] as Float; b.arm = P[5] as Float; b.wave = P[6] as Float; b.kissing = (P[7] as Float) > 0f; b.grip = P[8] as Float; b.bend = 0f; b.bits.clear() }
        c == "unfreeze" -> freeze = false
        c == "genie" -> { ctx.getSharedPreferences("genie", 0).edit().clear().commit(); Genie.come() }
        c == "genieback" -> Genie.back()
        c == "genieday" -> ctx.getSharedPreferences("genie", 0).edit().clear().commit()
        c == "gfreeze" -> gfreeze = true
        c == "gunfreeze" -> gfreeze = false
        c == "play2" -> { names.indices.forEach { if (it % 2 == 0) MusicPlayer.counterparts["demo$it"] = "demov$it" }; MusicPlayer.playList(ctx, items.mapIndexed { i, x -> if (i == 0) x.copy(title = "Naav (From \"UR Debut\")") else x }, 0, "Demo") }
        c == "shuf" -> MusicPlayer.shuffle()
        c == "roman" -> android.util.Log.i("SURFT", "roman " + LyricsRoman.lines("t", listOf("\u0A39\u0A3E\u0A0F \u0A28\u0A40 \u0A2C\u0A4B\u0A24\u0A32\u0A47", "\u0924\u0941\u092E \u092E\u0947\u0930\u0947 \u0939\u094B", "\u092E\u0948\u0902 \u0939\u0942\u0901 \u092F\u0939\u093E\u0901", "\u0A2A\u0A71\u0A15\u0A3E \u0A26\u0A3F\u0A32", "\u0A26\u0A40\u0A0F \u0A17\u0A08", "\u0915\u0902\u092A \u0939\u0948\u0902")).joinToString(" | "))
        c == "trend" -> Public.vm?.let { vm -> val l = vm.shelves.value; if (l.isNotEmpty()) vm.shelves.value = listOf(l.first().copy(title = "Trending Movies On StreamX", src = null)) + l; vm.setText("newOn", "New on StreamX") }
        c == "split" -> android.util.Log.i("SURFT", "split " + splitFrom("Naav (From \"UR Debut\")") + " / " + splitFrom("Plain Song") + " / clean " + Brand.clean("Trending Movies On StreamX") + " / " + Brand.clean("Xstream Music"))
        c.startsWith("gsim") -> { val secs = c.drop(4).toInt(); kotlinx.coroutines.MainScope().launch { val end = System.currentTimeMillis() + secs * 1000L; while (System.currentTimeMillis() < end) { Genie.moved(); kotlinx.coroutines.delay(700) } } }
        c == "trend2" -> Public.vm?.let { vm -> vm.setText("rowNames", "Popular Movies=Trending Movies On StreamX"); vm.setText("newOn", "New on StreamX") }
        c == "xpclear" -> java.io.File(ctx.filesDir, "xpress").listFiles()?.filter { it.name.endsWith("-home.json") }?.forEach { it.delete() }
        c == "upd" -> upd.value = UpdateInfo("0.9.84", 999, "- Update page: Home's posters go round the logo\n- Dark edge: on Home's cards, with a switch\n- Who's watching: posters on both sides", "", 33_000_000)
        c == "updoff" -> upd.value = null
        c == "drawnface" -> Thread { runCatching { val b = android.graphics.Bitmap.createBitmap(192, 192, android.graphics.Bitmap.Config.ARGB_8888); val cv = android.graphics.Canvas(b); val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            p.shader = android.graphics.LinearGradient(0f, 0f, 192f, 192f, 0xFF7A4FB0.toInt(), 0xFFE07A5F.toInt(), android.graphics.Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, 192f, 192f, p); p.shader = null
            p.color = 0xFFF2C29B.toInt(); cv.drawCircle(96f, 100f, 54f, p); p.color = 0xFF3B2416.toInt(); cv.drawArc(42f, 40f, 150f, 130f, 180f, 180f, true, p); p.color = 0xFF2A1A12.toInt(); cv.drawCircle(76f, 100f, 6f, p); cv.drawCircle(116f, 100f, 6f, p)
            p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = 5f; cv.drawArc(74f, 108f, 118f, 136f, 20f, 140f, false, p)
            java.io.File(java.io.File(ctx.filesDir, "xc-faces").apply { mkdirs() }, "ua.jpg").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }; XcFaces.changed.value++ } }.start()
        c == "mhist" -> kotlinx.coroutines.GlobalScope.launch { items.forEachIndexed { i, x -> repeat(1 + (i % 3)) { MusicLibraryStore.recordPlay(ctx, x) } }; android.util.Log.i("SURFT", "mhist ${MusicLibraryStore.active().history.size}") }
        c == "fout" -> XcFiles.out.value = listOf(XcFiles.Out(1L, "a", "holiday.mp4", 20_000_000L, 0.42f), XcFiles.Out(2L, "a", "notes.pdf", 900_000L, 0.1f, "The server is full right now. Try again later"))
        c == "foutoff" -> XcFiles.out.value = emptyList()
        c == "ring" -> XcRinger.start(ctx, "")
        c == "ringcut" -> { for (n in listOf("tone", "own")) runCatching { val f = XcRinger::class.java.getDeclaredField(n); f.isAccessible = true; val v = f.get(XcRinger); when (v) { is android.media.Ringtone -> v.stop(); is XcTonePlayer -> runCatching { val m = XcTonePlayer::class.java.getDeclaredField("mp"); m.isAccessible = true; (m.get(v) as android.media.MediaPlayer).pause() } } } }
        c == "ringend" -> XcRinger.stop("test: answered")
        c == "film" -> GuideFilms.again()
        c == "owntone" -> { val f = java.io.File(ctx.cacheDir, "test-3s.wav"); val n = 8000 * 3; val b = java.nio.ByteBuffer.allocate(44 + n * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16).put("data".toByteArray()).putInt(n * 2)
            for (i in 0 until n) { val on = (i / 2000) % 2 == 0; b.putShort(if (on) (kotlin.math.sin(i * 2 * Math.PI * 880 / 8000) * 9000).toInt().toShort() else 0) }
            f.writeBytes(b.array()); XcTones.save(ctx, "r_all", XcTones.Picked(f, "Test tone 3 s", 3000L), 0L); android.util.Log.i("XCALL", "test: own 3 s ringtone saved as the ringtone for all") }
        c == "ringpos" -> runCatching { val o = XcRinger::class.java.getDeclaredField("own").apply { isAccessible = true }.get(XcRinger) as? XcTonePlayer
            val mp = o?.let { XcTonePlayer::class.java.getDeclaredField("mp").apply { isAccessible = true }.get(it) as android.media.MediaPlayer }
            android.util.Log.i("XCALL", "test: own tone " + (if (mp == null) "none" else "at ${mp.currentPosition} ms of ${mp.duration}, playing=${mp.isPlaying}")) }
        c == "inring" -> XcCalls.dispatch(com.example.streamnest.xconnect.XcCallEvent.IncomingRing("t" + System.currentTimeMillis(), "ua", "Meera", "1234", false, 0L))
        c == "indecline" -> XcCalls.decline()
        c == "cready" -> { ctx.getSharedPreferences("calls_ready", 0).edit().clear().apply(); SurfTest.cr.intValue++ }
        c == "cready2" -> SurfTest.cr.intValue++
        c == "crold" -> { ctx.getSharedPreferences("calls_ready", 0).edit().putLong("later_at", System.currentTimeMillis() - 4 * 86_400_000L).apply(); SurfTest.cr.intValue++ }
        c == "crstate" -> android.util.Log.i("XCALL", "test: calls page lines " + CallsReady.lines(ctx).joinToString { it.kind.name + "=" + it.state.name } + " · due=" + CallsReady.due(ctx))
        c.startsWith("rmode") -> runCatching { (ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager).ringerMode = c.drop(5).toInt() }.onFailure { android.util.Log.i("XCALL", "test: ringer mode refused " + it) }.also { android.util.Log.i("XCALL", "test: ringer mode now " + (ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager).ringerMode) }
        c == "films" -> SurfTest.films.value = true
        c == "filmsoff" -> SurfTest.films.value = false
        c == "tabtv" -> BigScreen.setTabletTv(ctx, true)
        c == "tabsurf" -> BigScreen.setTabletTv(ctx, false)
        else -> app?.invoke(c)
    } }
    private fun kotlinx.coroutines.CoroutineScope.launch2(b: suspend () -> Unit) { kotlinx.coroutines.CoroutineScope(coroutineContext).let { s -> kotlinx.coroutines.runBlocking { b() } } }
}
@Composable fun SurfTestGate(ctx: android.content.Context, i: android.content.Intent?, content: @Composable () -> Unit) {
    val lc = androidx.compose.ui.platform.LocalContext.current; SideEffect { SurfTest.act = lc as? android.app.Activity }
    remember { SurfTest.theme = i?.getStringExtra("theme") ?: SurfTest.theme; Cloud.decided.value = true; SurfTest.start(ctx); true }
    content()
    if (SurfTest.films.value) androidx.compose.ui.window.Dialog({ SurfTest.films.value = false }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF160C12))) {
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize().padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly) {
                CallsReady.films.values.chunked(2).forEach { row -> androidx.compose.foundation.layout.Row(androidx.compose.ui.Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly) { row.forEach { GuideLoop(it, true, androidx.compose.ui.Modifier.width(150.dp)) } } }
            }
        }
    }
}
object MusicWidgetTest { fun main(c: android.content.Context) = SurfWidget.whole(c) }
