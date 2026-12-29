package com.example.streamnest
import android.content.Intent
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import com.example.streamnest.xconnect.*
import org.webrtc.*
object CtlDemo {
    var n = 0; var good = 0
    fun t(what: String, ok: Boolean) { n++; if (ok) good++; Log.i("DEMO", "CTL ${if (ok) "ok" else "FAIL"} $what") }
    var taps = 0; var held = 0; var rows: LazyListState? = null; var text = ""; var sent = 0; var backs = 0; var dialogTaps = 0
    val dialog = mutableStateOf(false); val pass = mutableStateOf(false); val sheet = mutableStateOf(false)
    fun run(a: ComponentActivity, k: String) {
        when (k) {
            "in" -> { page(a); Thread { runCatching { inside(a) }.onFailure { Log.i("DEMO", "CTL broke $it") } }.start() }
            "snd" -> Thread { runCatching { sound() }.onFailure { Log.i("DEMO", "CTL broke $it") } }.start()
            "call" -> Thread { runCatching { call(a) }.onFailure { Log.i("DEMO", "CTL broke $it") } }.start()
            "cloud" -> { XcControl.init(a); a.setContent { StreamNestTheme { Text("cloud") } }; Thread { kotlinx.coroutines.runBlocking { runCatching { cloud(a) }.onFailure { Log.i("DEMO", "CTL broke $it ${it.stackTrace.take(4)}") } } }.start() }
            "ask" -> { XcControl.init(a); XcControl.asked.value = "rick" to "Rick"; a.setContent { StreamNestTheme { Box(Modifier.fillMaxSize()) { XcControlAsk() } } } }
        }
    }
    private val at = HashMap<String, FloatArray>()
    private fun Modifier.mark(k: String) = this.then(Modifier.onPos { x, y -> at[k] = floatArrayOf(x, y) })
    private fun Modifier.onPos(f: (Float, Float) -> Unit) = POS(this, f)
    private fun page(a: ComponentActivity) { XcControl.init(a); a.setContent { StreamNestTheme {
        rows = rememberLazyListState(); var v by remember { mutableStateOf("") }; var p by remember { mutableStateOf("") }
        androidx.activity.compose.BackHandler { backs++ }
        Column(Modifier.fillMaxSize().background2().padding(top = 110.dp, start = 24.dp, end = 24.dp)) {
            Button({ taps++ }, Modifier.mark("button")) { Text("Tap me") }
            TextField(v, { v = it; text = it }, Modifier.mark("box"), singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { sent++ }))
            if (pass.value) TextField(p, { p = it }, Modifier.mark("pass"), visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password))
            LazyColumn(state = rows!!, modifier = Modifier.mark("list").height(260.dp)) { items(200) { Text("Film $it", Modifier.padding(14.dp)) } }
        }
        if (dialog.value) AlertDialog({ dialog.value = false }, { Button({ dialogTaps++; dialog.value = false }, Modifier.mark("yes")) { Text("Yes") } }, text = { Text("A dialog") })
    } } }
    private fun POS(m: Modifier, f: (Float, Float) -> Unit) = m.onGloballyPositioned { c -> val o = c.positionOnScreen(); f(o.x + c.size.width / 2f, o.y + c.size.height / 2f) }
    @Composable private fun Modifier.background2() = this
    private fun inside(a: ComponentActivity) {
        Thread.sleep(2500)
        val b = (a.getSystemService("window") as android.view.WindowManager).maximumWindowMetrics.bounds; val k = minOf(1.0, 1600.0 / maxOf(b.width(), b.height()))
        Call.screenSize = ((b.width() * k).toInt() and 1.inv()) to ((b.height() * k).toInt() and 1.inv())
        a.runOnUiThread { Call.linked.value = setOf("rick"); Call.endToEnd.value = true; Call.screenOn.value = true }; Thread.sleep(300)
        fun h(s: String) { XcControl.heard("rick", s); Thread.sleep(12) }
        fun tap(k: String) { val p = at[k]!!; val x = p[0] / b.width(); val y = p[1] / b.height(); h("d $x $y 0"); Thread.sleep(50); h("u $x $y 60"); Thread.sleep(500) }
        tap("button"); t("nothing before Allow", taps == 0)
        a.runOnUiThread { XcControl.asked.value = "rick" to "Rick"; XcControl.yes() }; Thread.sleep(1200); t("starts with one Allow", XcControl.by.value == "rick")
        XcControl.heard("eve", "d 0.2 0.2 0"); XcControl.heard("eve", "u 0.2 0.2 50")
        tap("button"); t("tap", taps == 1); Log.i("DEMO", "CTL SHOT i1"); Thread.sleep(2500)
        val l = at["list"]!!; val x = l[0] / b.width(); var y = l[1] / b.height() + 0.08f; h("d $x $y 0"); for (i in 1..30) h("m $x ${y - 0.2f * i / 30} ${i * 14}"); h("u $x ${y - 0.2f} 440"); Thread.sleep(1200)
        t("scroll (${rows!!.firstVisibleItemIndex})", rows!!.firstVisibleItemIndex > 2)
        a.runOnUiThread { dialog.value = true }; Thread.sleep(1000); tap("yes"); t("tap in a dialog", dialogTaps == 1 && !dialog.value)
        a.runOnUiThread { dialog.value = true }; Thread.sleep(1000); h("back"); Thread.sleep(700); t("back closes a dialog", !dialog.value && backs == 0)
        h("back"); Thread.sleep(500); t("back on the page", backs == 1)
        tap("box"); Thread.sleep(1800); h("t 0 Hello wörld 😀"); Thread.sleep(500); t("typing '$text'", text == "Hello wörld 😀"); h("t 1 x"); Thread.sleep(400); t("delete '$text'", text == "Hello wörld x"); h("enter"); Thread.sleep(400); t("send key", sent == 1); Log.i("DEMO", "CTL SHOT i2"); Thread.sleep(2500)
        h("back"); Thread.sleep(800); a.runOnUiThread { pass.value = true }; Thread.sleep(800); tap("pass"); Thread.sleep(1500); t("password covered ${XcControl.covers.value}", XcControl.covers.value == "secret"); val was = taps; tap("button"); t("no taps while covered", taps == was)
        h("back"); Thread.sleep(1500); t("uncovered ${XcControl.covers.value}", XcControl.covers.value == "")
        a.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(3500); t("outside: ${XcControl.covers.value}", XcControl.covers.value == "out"); tap("button"); Thread.sleep(300); t("no taps outside", taps == was)
        Log.i("DEMO", "CTL SHOT iout"); for (i in 1..40) { if (XcControl.covers.value == "") break; Thread.sleep(500) }; t("back inside '${XcControl.covers.value}'", XcControl.covers.value == "")
        Log.i("DEMO", "CTL SHOT i3"); Thread.sleep(2500)
        a.runOnUiThread { Call.screenOn.value = false }; Thread.sleep(700); t("share ended = control ended", XcControl.by.value == null); tap("button"); t("nothing after the end", taps == was)
        val m = XcInside.map(0.5f, 0.5f, 720f, 1600f, 2400f, 1080f)!!; t("turned phone, middle", kotlin.math.abs(m.first - 1200) < 2 && kotlin.math.abs(m.second - 540) < 2); t("turned phone, black edge", XcInside.map(0.5f, 0.05f, 720f, 1600f, 2400f, 1080f) == null)
        t("typed", typed("ab", "abc") == (0 to "c") && typed("teh", "the ") == (2 to "he ") && typed("a😀", "a😁") == (1 to "😁") && typed("a😀", "a") == (1 to ""))
        Log.i("DEMO", "CTL INSIDE $good of $n")
    }
    private suspend fun cloud(a: ComponentActivity) {
        fun am(u: String) { Cloud.user.value = CloudUser(u, "$u@t.t", true, false) }
        suspend fun wait(s: Int, ok: () -> Boolean): Boolean { for (i in 1..s * 5) { if (ok()) return true; kotlinx.coroutines.delay(200) }; return ok() }
        FakeCloud.db = java.util.TreeMap(); XcE2e.init(a); val c = ChatInfo("dm_ann_bob", mapOf("ann" to "Ann", "bob" to "Bob"), false, "", 72, "ann"); Social.chats.value = listOf(c)
        am("bob"); XcE2e.key(c); am("ann"); XcE2e.key(c); am("bob"); XcE2e.key(c); am("ann"); t("chat has a key", XcE2e.on(c.id))
        val f = java.io.File(a.cacheDir, "w.jpg"); val bm = android.graphics.Bitmap.createBitmap(900, 1600, android.graphics.Bitmap.Config.ARGB_8888); for (y in 0 until 1600 step 2) for (x in 0 until 900) bm.setPixel(x, y, (x * 7919 xor y * 104729) or (255 shl 24)); f.outputStream().use { bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
        var said: String? = "?"; a.runOnUiThread { XcWalls.go { val w = XcWalls.fromUri(a, c.id, android.net.Uri.fromFile(f)); if (w == null) XcWalls.give(a, c.id) { said = it } else said = w } }
        wait(15) { said != "?" }; t("background sent: $said", said == null); t("sealed in the cloud", FakeCloud.get("imgs/${c.id}/wall").toString().startsWith("\"e:"))
        val note = FakeCloud.get("inbox/bob").toString(); t("bob is told", note.contains("wall"))
        val p = a.getSharedPreferences("xcWalls", 0); p.edit().clear().commit(); XcWalls.file(a, c.id).delete(); am("bob"); Social.chats.value = emptyList(); FakeCloud.send("PUT", "chats/${c.id}", Api.json.parseToJsonElement("{\"members\":{\"ann\":{\"n\":\"Ann\"},\"bob\":{\"n\":\"Bob\"}},\"ttl\":72}"))
        XcFaces.heard(a, SocialMsg(t = "pic", item = c.id, plan = "wall", from = "ann")); t("bob gets it", wait(12) { XcWalls.kind(a, c.id) == "img" })
        Social.chats.value = listOf(c); FakeCloud.send("PUT", "imgs/${c.id}/wallv", kotlinx.serialization.json.JsonPrimitive("${System.currentTimeMillis() + 300_000};ann;0.3;img")); XcWalls.look(a, c.id)   // Ann's clock runs 5 minutes ahead
        a.runOnUiThread { XcWalls.clear(a, c.id); XcWalls.give(a, c.id, 3) }; t("a slow clock still wins", wait(10) { FakeCloud.get("imgs/${c.id}/wallv").toString().endsWith("bob;0.35;p3\"") }); Log.i("DEMO", "CTL WALL ${FakeCloud.get("imgs/${c.id}/wallv")}")
        // The owner's phone: a film under control becomes a room.
        am("ann"); Together.myName = "Ann"; val code = Together.createCall(); t("call room", code != null && Together.callMode)
        XcCalls.state.value = null; a.runOnUiThread { Call.linked.value = setOf("bob"); Call.endToEnd.value = true; Call.screenOn.value = true }; kotlinx.coroutines.delay(300)
        a.runOnUiThread { XcControl.asked.value = "bob" to "Bob"; XcControl.yes() }; t("control on", wait(5) { XcControl.by.value == "bob" })
        a.runOnUiThread { XcControl.toWatch { RoomState(url = "https://x.test/a.mp4", title = "A film", type = "movie", pos = 5000, playing = true) } }; kotlinx.coroutines.delay(1500); if (Together.callMode) Together.leave()   // no real call here to hang up
        t("control ended", XcControl.by.value == null); t("watch room open", wait(12) { Together.active() && !Together.callMode }); Log.i("DEMO", "CTL ROOM ${FakeCloud.get("rooms/${Together.code.value}/state")}")
        // The friend's phone.
        val room = Together.code.value!!; val st = FakeCloud.get("rooms/$room"); Together.leave(); kotlinx.coroutines.delay(2500); FakeCloud.send("PUT", "rooms/$room", st); am("bob")
        a.runOnUiThread { Call.endToEnd.value = true; XcControl.take("ann", "Ann"); XcControl.heard("ann", "on in"); XcControl.heard("ann", "watch $room") }; t("friend goes to the room", wait(12) { JoinIntent.code.value == room }); val (js, je) = Together.join(room); t("friend is in: $je", js?.title == "A film")
        Log.i("DEMO", "CTL CLOUD $good of $n")
    }
    private fun sound() {
        val got = ArrayList<ByteArray>(); val s = XcMediaSound.Sender(XcMediaSound.encoder()) { got += it }
        for (f in 0 until 140) { val b = java.nio.ByteBuffer.allocate(4096).order(java.nio.ByteOrder.LITTLE_ENDIAN); for (i in 0 until 1024) { val v = (Math.sin((f * 1024 + i) * 2 * Math.PI * 440 / 48000) * 12000).toInt().toShort(); b.putShort(v); b.putShort(v) }; s.put(b.array()) }
        t("encoded ${got.size} pieces, biggest ${got.maxOf { it.size }}", got.size > 120 && got.maxOf { it.size } < 1500)
        val d = XcMediaSound.decoder(); val i = android.media.MediaCodec.BufferInfo(); var peak = 0; var out = 0
        got.forEachIndexed { q, b -> val k = d.dequeueInputBuffer(50_000); if (k >= 0) { d.getInputBuffer(k)!!.apply { clear(); put(b) }; d.queueInputBuffer(k, 0, b.size, q * 21333L, 0) }; while (true) { val o = d.dequeueOutputBuffer(i, 3000); if (o < 0) { if (o == -2) continue; break }; val sh = d.getOutputBuffer(o)!!.order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer(); out += sh.remaining(); while (sh.hasRemaining()) peak = maxOf(peak, sh.get().toInt()); d.releaseOutputBuffer(o, false) } }
        t("decoded $out samples, peak $peak", out > 200_000 && peak in 10000..14000)
        Call.hearOn.value = true; Thread { got.forEach { XcMediaSound.play(it); Thread.sleep(21) } }.start(); Thread.sleep(1500); t("plays", XcMediaSound.hearing); Thread.sleep(8500); t("stops by itself", !XcMediaSound.hearing); Log.i("DEMO", "CTL SOUND $good of $n")
    }
    private fun call(a: ComponentActivity) {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(a).createInitializationOptions()); val f = PeerConnectionFactory.builder().createPeerConnectionFactory()
        fun tr(id: String, y: Int, u: Int, w: Int, h: Int): VideoTrack { val s = f.createVideoSource(false); val v = f.createVideoTrack(id, s); Thread { while (true) { val b = JavaI420Buffer.allocate(w, h); fun fill(p: java.nio.ByteBuffer, c: Int) { while (p.hasRemaining()) p.put(c.toByte()) }; fill(b.dataY, y); fill(b.dataU, u); fill(b.dataV, 120); s.capturerObserver.onFrameCaptured(VideoFrame(b, 0, System.nanoTime()).also { }); Thread.sleep(100) } }.start(); return v }
        Call::class.java.getDeclaredField("egl").apply { isAccessible = true }.set(Call, EglBase.create())
        val his = tr("his", 120, 160, 720, 1280); val mine = tr("mine", 170, 90, 720, 1280)
        val now = System.currentTimeMillis(); XcControl.init(a)
        a.startActivity(Intent(a, XcCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); 
        fun set() { XcCalls.state.value = XcCallInfo("x1", "rick", "Rick", true, true, XcCallPhase.Connected, now, "ABCD", now, now) ; Call.videos.value = mapOf("rick" to his); Call.localVideo.value = mine; Call.camOn.value = true; Together.members.value = mapOf("rick" to RoomMember("Rick", now, true, true, true)) }
        a.runOnUiThread { set() }; Thread { while (true) { a.runOnUiThread { if (XcCalls.state.value == null) set() }; Thread.sleep(200) } }.start()
        for (s in listOf("v1", "v2", "v3", "v4", "v5", "v6", "v7", "v8")) { while (!java.io.File(a.filesDir, "go_$s").exists()) Thread.sleep(100); if (s == "v5") a.runOnUiThread { Call.friendScreens.value = setOf("rick") }; if (s == "v7") a.runOnUiThread { Call.friendScreens.value = emptySet(); Call.screenOn.value = true }; Thread.sleep(1500); Log.i("DEMO", "CTL SHOT $s ${Call.friendScreens.value} ${Call.screenOn.value}") }
    }
}

