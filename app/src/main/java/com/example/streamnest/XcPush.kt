package com.example.streamnest

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.streamnest.xconnect.XcCallPhase
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/*
 * 0.9.53: calls and messages when Xstream is closed. Google's Firebase Messaging only carries "wake up" ("call", "msg" or
 * "test"): never who, what or a code. The phone then reads its own inbox and rings as usual, so a push from anyone else
 * can't show anything. The server (src/fcm.js) sends it, asked by the friend's phone.
 */
object XcPush {
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** null = not known yet, false = the server still has no key from Firebase. */
    val ready = MutableStateFlow<Boolean?>(null)
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("xcPush", Context.MODE_PRIVATE)

    /** Tells the server this phone's push address: when it changes, when the account changes, and once a day. */
    fun register(ctx: Context) {
        if (!Feature.xcCalls) return
        runCatching { FirebaseMessaging.getInstance().token.addOnSuccessListener { t -> io.launch { runCatching { send(ctx, t) } } }.addOnFailureListener { ActLog.add("XC", "calls when closed: no push address (${it.message?.take(120)})") } }
    }
    internal suspend fun send(ctx: Context, address: String) {
        repeat(10) { if (Cloud.user.value != null) return@repeat; delay(1_500) }
        val me = Cloud.user.value?.uid ?: return
        val key = "$me:${address.hashCode()}"; val p = sp(ctx)
        if (p.getString("k", "") == key && ready.value == true && System.currentTimeMillis() - p.getLong("at", 0L) < 86_400_000L) return
        val (code, o) = XcHub.ask("POST", "/api/xconnect/push", Cloud.token() ?: return, buildJsonObject { put("address", address) })
        if (code == 200) { ready.value = o?.get("ready")?.jsonPrimitive?.contentOrNull == "true"; p.edit().putString("k", key).putLong("at", System.currentTimeMillis()).apply() }
        else ActLog.add("XC", "calls when closed: the server answered $code")
    }

    /** Asks the server to wake [to]'s phone. */
    fun wake(to: String, what: String) {
        if (!Feature.xcCalls || to.isBlank()) return
        io.launch { runCatching { XcHub.ask("POST", "/api/xconnect/wake", Cloud.token() ?: return@launch, buildJsonObject { put("to", to); put("k", what) }) } }
    }
    /** Wakes this phone in 10 seconds, to try it. Null = on its way, else why not. */
    suspend fun test(ctx: Context): String? {
        if (ready.value != true) return "The server doesn't have the Firebase key yet"
        val code = XcHub.ask("POST", "/api/xconnect/wake", Cloud.token() ?: return "Sign in first", buildJsonObject { put("k", "test") }).first
        return if (code == 200) null else "The server answered $code. Try again"
    }

    internal fun tested(ctx: Context) = runCatching {
        if (Build.VERSION.SDK_INT >= 26) (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(NotificationChannel("xc_test", "Xconnect test", NotificationManager.IMPORTANCE_HIGH))
        NotificationManagerCompat.from(ctx).notify(7110, NotificationCompat.Builder(ctx, "xc_test").setSmallIcon(R.drawable.ic_stat_signal).setColor(0xFFE8323F.toInt())
            .setContentTitle("It works").setContentText("Xconnect calls reach this phone when Xstream is closed").setPriority(NotificationCompat.PRIORITY_MAX).setAutoCancel(true).build())
    }
}

class XcPushService : FirebaseMessagingService() {
    override fun onNewToken(token: String) { val c = applicationContext; CoroutineScope(Dispatchers.IO).launch { runCatching { Cloud.init(c); XcPush.send(c, token) } } }

    /** Android gives a few seconds here (this is not the screen's thread). */
    override fun onMessageReceived(m: RemoteMessage) {
        val ctx = applicationContext
        val what = m.data["k"] ?: return
        ActLog.add("XCALL", "woken: $what · ${if (m.priority == RemoteMessage.PRIORITY_HIGH) "at once" else "slowed by Android"}")
        if (what == "test") { XcPush.tested(ctx); return }
        if (!Feature.xcCalls) return
        runCatching { Cloud.init(ctx); SocialXcStore.init(ctx); XcCalls.init(ctx) }.onFailure { ActLog.add("XCALL", "woken, but couldn't start: ${it.javaClass.simpleName}") }
        runBlocking {
            withTimeoutOrNull(if (what == "call") 18_000 else 9_000) {
                while (Cloud.user.value == null) delay(200)
                // The live inbox of XcCalls hears a ring as well; whichever is first.
                while (true) {
                    runCatching { Social.checkNow(ctx) }
                    if (what != "call" || XcCalls.state.value != null) break
                    delay(1_200)
                }
            }
        }
    }
}

/** 0.9.53: keeps the phone ringing while Xstream is closed or behind (Android would stop it after a few seconds). */
class XcRingService : Service() {
    companion object {
        fun start(ctx: Context) = runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, XcRingService::class.java)) }
            .onFailure { ActLog.add("XCALL", "ringing without a service: ${it.javaClass.simpleName}") }.isSuccess
    }
    private var scope: CoroutineScope? = null
    /** 0.9.84 (A): the phone's processor stays awake while it rings (screen off, woken by Firebase), never longer than 70 s. */
    private var wake: android.os.PowerManager.WakeLock? = null
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val c = XcCalls.state.value
        val note = if (c != null) XcCallNotify.incomingNote(this, c) else XcCallNotify.ongoing(this, null)
        val ok = runCatching { ServiceCompat.startForeground(this, XcCallNotify.ID_RING, note, if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL else 0) }
            .onFailure { ActLog.add("XCALL", "ringing service refused: ${it.javaClass.simpleName}"); if (c != null) XcCallNotify.incoming(this, c) }.isSuccess
        if (!ok || c?.phase != XcCallPhase.Ringing) { end(); return START_NOT_STICKY }
        ActLog.add("XCALL", "ring: held by the call service (${if (AppFront.on.value) "app open" else "app closed or behind"})")
        if (wake == null) runCatching { wake = (getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "xstream:ring").apply { setReferenceCounted(false); acquire(70_000L) } }
        if (scope == null) scope = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { s -> s.launch { XcCalls.state.collect { if (it?.phase != XcCallPhase.Ringing) end() } } }
        return START_NOT_STICKY
    }
    private fun end() { runCatching { wake?.takeIf { it.isHeld }?.release() }; wake = null; runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }; stopSelf() }
    override fun onDestroy() { scope?.cancel(); scope = null; super.onDestroy() }
}
