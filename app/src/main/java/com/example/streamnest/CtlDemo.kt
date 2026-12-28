package com.example.streamnest
import android.content.Intent
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import org.webrtc.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
object CtlDemo {
    var n = 0; var good = 0
    fun t(what: String, ok: Boolean) { n++; if (ok) good++ else Log.i("DEMO", "CTL FAIL $what") }
    fun why() = XcControlService.live?.let { s -> XcControlService::class.java.getDeclaredField("why").apply { isAccessible = true }.get(s) as String } ?: "no service"
    fun run(a: ComponentActivity, k: String) {
        XcControl.init(a)
        when (k) {
            "drive" -> { XcControl.helper.value = XcControl.Helper.On; a.setContent { StreamNestTheme { XcDrive(null, "Sky") } } }
            "cover" -> { XcControl.helper.value = XcControl.Helper.On; XcControl.cover.value = "money"; a.setContent { StreamNestTheme { XcDrive(null, "Sky") } } }
            "ask", "setup" -> { XcControl.asked.value = "rick" to "Rick"; XcControl.setup.value = k == "setup"; a.setContent { StreamNestTheme { Box(Modifier.fillMaxSize()) { XcControlAsk() } } } }
            "pw" -> { XcControl.asked.value = null; a.setContent { StreamNestTheme { val f = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                Column(Modifier.padding(80.dp)) { androidx.compose.material3.TextField("", {}, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password), modifier = Modifier.focusRequester(f)) }
                androidx.compose.runtime.LaunchedEffect(Unit) { f.requestFocus() } } }
                Thread { Thread.sleep(2500); XcControlService.live?.let { v -> Log.i("DEMO", "CTL windows ${v.windows.map { "${it.type}:${it.root?.packageName}" }} focus ${v.rootInActiveWindow?.findFocus(1)?.let { "${it.className} ${it.isPassword} ${it.inputType}" }}") }; t("password covered", why() == "secret"); val c = XcControl.by.value; Log.i("DEMO", "CTL why ${why()} by $c"); a.runOnUiThread { XcControl.stop() }; Thread.sleep(600); t("sign gone", XcControlService::class.java.getDeclaredField("bar").apply { isAccessible = true }.get(XcControlService.live) == null); Log.i("DEMO", "CTL $good of $n ok") }.start() }
            "own" -> Thread { own(a) }.start()
            // As in Xstream's own window (no resize in its settings), with two pages overlapping for a moment.
            "kb" -> { val w = a.window; w.setSoftInputMode(3); androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false); val id = DemoStore.chats.value.first().id
                a.setContent { StreamNestTheme { var two by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0) }
                    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(1000); two = 1; kotlinx.coroutines.delay(1000); two = 2 }
                    if (two < 2) KeepKeyboardFit(); if (two >= 1) XcChatScreen(DemoStore, id) {} } }
                Thread { Thread.sleep(4000); Log.i("DEMO", "CTL keyboard mode ${w.attributes.softInputMode}") }.start() }
            "rtc" -> Thread { runCatching { rtc(a) }.onFailure { Log.i("DEMO", "CTL rtc ${it}") } }.start()
        }
    }
    private fun own(a: ComponentActivity) {
        for ((p, l) in listOf("com.sbi.SBIFreedomPlus" to "YONO Lite", "com.phonepe.app" to "PhonePe", "com.google.android.apps.nbu.paisa.user" to "Google Pay", "com.icicibank.pockets" to "Pockets", "com.csam.icici.bank.imobile" to "iMobile", "com.fss.indus" to "IndusMobile: Mobile Banking")) t("covers $p", XcMoney.covers(p, l))
        for ((p, l) in listOf("com.android.vending" to "Google Play Store", "com.android.chrome" to "Chrome", "com.google.android.apps.messaging" to "Messages", "com.android.settings" to "Settings", "com.example.display" to "Display tester", "com.whatsapp" to "WhatsApp", "com.google.android.packageinstaller" to "Package installer", "com.google.android.youtube" to "YouTube")) t("open $p", !XcMoney.covers(p, l))
        t("aim middle", XcAim.at(.5f, .5f, 720, 1600, 1080, 2400) == (540f to 1200f)); t("aim turned", XcAim.at(.5f, .5f, 720, 1600, 2400, 1080) == (1200f to 540f)); t("aim edge", XcAim.at(.5f, .1f, 720, 1600, 2400, 1080) == null)
        repeat(20) { if (XcControlService.live == null) Thread.sleep(300) }; t("service on", XcControlService.live != null)
        val m = a.resources.displayMetrics; val b = (a.getSystemService("window") as android.view.WindowManager).maximumWindowMetrics.bounds; Call.screenSize = b.width() to b.height(); Log.i("DEMO", "CTL screen ${Call.screenSize} ${m.density}")
        a.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(4000)
        a.runOnUiThread { XcControl.by.value = "rick"; XcControlService.live?.start("Rick") }; Thread.sleep(1500); Log.i("DEMO", "CTL SHOT c1"); Thread.sleep(3000)
        fun h(s: String) = XcControl.heard("rick", s)
        XcControl.heard("eve", "home")   // someone else: nothing may happen
        Thread.sleep(500)
        // a slow scroll, 700 ms
        h("d 0.5 0.8 0"); for (i in 1..40) { Thread.sleep(16); h("m 0.5 ${0.8f - 0.4f * i / 40} ${i * 17}") }; Thread.sleep(16); h("u 0.5 0.4 700"); Thread.sleep(1500); Log.i("DEMO", "CTL SHOT c2"); Thread.sleep(3000)
        // a tap
        h("d 0.4 0.5 0"); Thread.sleep(60); h("u 0.4 0.5 60"); Thread.sleep(2500); Log.i("DEMO", "CTL SHOT c3"); Thread.sleep(3000)
        h("back"); Thread.sleep(1500); h("home"); Thread.sleep(1500); h("d 0.5 0.45 0"); Thread.sleep(1200); h("u 0.5 0.45 1200"); Thread.sleep(1500); Log.i("DEMO", "CTL SHOT c4"); Thread.sleep(3000)
        h("recent"); Thread.sleep(2000); Log.i("DEMO", "CTL SHOT c5"); Thread.sleep(3000)
        h("home"); Thread.sleep(2000); Log.i("DEMO", "CTL SHOT c6 why ${why()}"); Thread.sleep(3000)
        Log.i("DEMO", "CTL $good of $n ok"); Log.i("DEMO", "CTL OWN DONE")
    }
    open class S : SdpObserver { override fun onCreateSuccess(d: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(e: String?) { Log.i("DEMO", "CTL sdp $e") }
        override fun onSetFailure(e: String?) { Log.i("DEMO", "CTL set $e") } }
    private fun rtc(a: ComponentActivity) {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(a).createInitializationOptions()); val f = PeerConnectionFactory.builder().createPeerConnectionFactory()
        for ((case, na, nb) in listOf(Triple("both new", true, true), Triple("old answers", true, false), Triple("old calls", false, true))) {
            var got = 0; val st = arrayOf("", ""); val pc = arrayOfNulls<PeerConnection>(2)
            for (i in 0..1) pc[i] = f.createPeerConnection(PeerConnection.RTCConfiguration(emptyList()).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN; bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE }, object : PeerConnection.Observer {
                override fun onIceCandidate(c: IceCandidate) { Thread { Thread.sleep(700); pc[1 - i]?.addIceCandidate(c) }.start() }
                override fun onIceConnectionChange(s: PeerConnection.IceConnectionState) { st[i] = s.name }
                override fun onSignalingChange(s: PeerConnection.SignalingState) {}; override fun onIceConnectionReceivingChange(b: Boolean) {}; override fun onIceGatheringChange(s: PeerConnection.IceGatheringState) {}; override fun onIceCandidatesRemoved(c: Array<out IceCandidate>) {}
                override fun onAddStream(s: MediaStream) {}; override fun onRemoveStream(s: MediaStream) {}; override fun onDataChannel(d: DataChannel) { Log.i("DEMO", "CTL unexpected channel") }; override fun onRenegotiationNeeded() {}; override fun onAddTrack(r: RtpReceiver, s: Array<out MediaStream>) {} })
            fun ch(i: Int) = pc[i]!!.createDataChannel("xctl", DataChannel.Init().apply { negotiated = true; id = 7; ordered = true }).also { c -> c.registerObserver(object : DataChannel.Observer { override fun onBufferedAmountChange(n: Long) {}; override fun onStateChange() {}; override fun onMessage(b: DataChannel.Buffer) { got++ } }) }
            val ca = if (na) ch(0) else null; val cb = if (nb) ch(1) else null
            pc[0]!!.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO); pc[0]!!.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO)
            pc[0]!!.createOffer(object : S() { override fun onCreateSuccess(d: SessionDescription) { pc[0]!!.setLocalDescription(S(), d); pc[1]!!.setRemoteDescription(object : S() { override fun onSetSuccess() { pc[1]!!.createAnswer(object : S() { override fun onCreateSuccess(d: SessionDescription) { pc[1]!!.setLocalDescription(S(), d); pc[0]!!.setRemoteDescription(S(), d) } }, MediaConstraints()) } }, d) } }, MediaConstraints())
            Thread.sleep(4000)
            fun say(c: DataChannel?) { c?.send(DataChannel.Buffer(java.nio.ByteBuffer.wrap("ask".toByteArray()), false)) }
            say(ca); say(cb); Thread.sleep(800)
            Log.i("DEMO", "CTL rtc $case: ${st[0]} ${st[1]} messages $got channel ${ca?.state()} ${cb?.state()}")
        }
    }
}
