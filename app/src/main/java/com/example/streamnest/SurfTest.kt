package com.example.streamnest
import androidx.compose.runtime.*
/** Emulator check only: this file is on the test branch and never in a release. */
object StartupTest { val n = mutableIntStateOf(0) }
object SurfTest {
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
        c == "wid" -> act?.let { a -> val m = android.appwidget.AppWidgetManager.getInstance(a); val h = android.appwidget.AppWidgetHost(ctx, 77); h.startListening()
            val l = android.widget.LinearLayout(a).apply { orientation = 1; setBackgroundColor(0xFF4A6A7A.toInt()); setPadding(20, 40, 20, 40) }; val dp = a.resources.displayMetrics.density
            for (k in listOf(MusicWidget::class.java, SurfClearWidget::class.java, SurfRecWidget::class.java)) { val cn = android.content.ComponentName(a, k); val id = h.allocateAppWidgetId(); val ok = m.bindAppWidgetIdIfAllowed(id, cn); android.util.Log.i("SURFT", "bind ${k.simpleName} $ok")
                if (ok) { val v = h.createView(ctx, id, m.getAppWidgetInfo(id)); l.addView(v, android.widget.LinearLayout.LayoutParams(-1, (dp * 170).toInt())) } }
            android.app.Dialog(a).apply { setContentView(l); window?.setLayout(-1, -2); show() } }
        c == "offer" -> SurfRecs.offer(ctx)
        c == "calls" -> { val T = System.currentTimeMillis(); fun r(i: Int, inc: Boolean, v: Boolean, ago: Int, d: Long, o: com.example.streamnest.xconnect.XcCallOutcome) = com.example.streamnest.xconnect.XcCallRecord("r$i", "ua", "Meera", inc, v, T - ago * 60_000L, d, o)
            XcCalls.history.value = listOf(r(1, true, false, 5, 0, com.example.streamnest.xconnect.XcCallOutcome.Missed), r(2, false, true, 8, 1_020_000, com.example.streamnest.xconnect.XcCallOutcome.Answered), r(3, false, false, 32, 0, com.example.streamnest.xconnect.XcCallOutcome.NoAnswer), r(4, true, false, 36, 43_000, com.example.streamnest.xconnect.XcCallOutcome.Answered)) }
        c == "expand" -> ctx.startActivity(android.content.Intent(ctx, SurfExpandActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK).apply { sourceBounds = android.graphics.Rect(900, 1500, 1000, 1600) })
        c == "off" -> SurfWidget.power(ctx) {}
        c == "now" -> MusicPlayer.openNowTick.value++
        c.startsWith("view") -> SurfTune.view.intValue = c.drop(4).toInt()
        c == "video" -> MusicPlayer.swapVersion(ctx, "demov4", true)
        c == "pic" -> DemoStore.pic(ctx); c == "xnow" -> DemoStore.now()
        c.startsWith("call") -> { val on = c == "callon"; val i = com.example.streamnest.xconnect.XcCallInfo("t1", "ua", "Meera", false, incoming = true, phase = if (on) com.example.streamnest.xconnect.XcCallPhase.Connected else com.example.streamnest.xconnect.XcCallPhase.Ringing, startedAt = System.currentTimeMillis()); XcCalls.state.value = if (c == "callend") null else i; if (c == "callring") ctx.startActivity(android.content.Intent(ctx, XcCallActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        c == "faces" -> Thread { listOf("ua" to 1027, "ub" to 1005, "uc" to 1011, "ud" to 338, "ue" to 1012).forEach { (u, n) -> runCatching { java.io.File(java.io.File(ctx.filesDir, "xc-faces").apply { mkdirs() }, "$u.jpg").writeBytes(java.net.URL("https://picsum.photos/id/$n/192").readBytes()) } }; XcFaces.changed.value++ }.start()
        c.startsWith("chat") -> ConnectOpen.chat.value = c.drop(4)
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
