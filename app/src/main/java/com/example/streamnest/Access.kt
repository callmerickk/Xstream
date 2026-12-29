package com.example.streamnest

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 0.8.18: approval-only access (off until the developer turns it on in Settings › Access requests).
 * Firebase: access/config/required (true/false), access/requests/<uid> {name, email, device, app, version, at, status},
 * access/allowed/<uid> = true. Developer devices are always allowed. An approval is remembered, so the app works offline.
 * Also "Update required" when versions.json says this version is too old ("minPhone").
 * 0.9.1: on the shared code behind Feature.accessGate (off = no screen, no cloud request; StreamX as before).
 */
object Access {
    /** ok · update · signin · request · waiting · denied */
    val state = MutableStateFlow("ok")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("access", Context.MODE_PRIVATE)
    private fun url(path: String, t: String) = "${CloudConfig.DB_URL}/access/$path.json?auth=$t"

    /** null = couldn't ask (no sign-in / network / rules refused). */
    private suspend fun call(method: String, path: String, body: String? = null): String? = withContext(Dispatchers.IO) {
        val t = Cloud.token() ?: return@withContext null
        runCatching {
            val b = Request.Builder().url(url(path, t))
            val json = "application/json".toMediaType()
            when (method) { "PUT" -> b.put((body ?: "null").toRequestBody(json)); "DELETE" -> b.delete(); else -> b.get() }
            Api.http.newCall(b.build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        }.getOrNull()
    }

    // ── 0.9.44: one switch per app, followed live ──
    /** {"s": StreamX, "x": Xstream}: true = approval needed. Readable without signing in, so nobody slips past by not signing in. */
    private const val FLAGS = "xshared/devconfig/access"
    private fun flag(xstream: Boolean) = if (xstream) "x" else "s"
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private var app: Context? = null
    private var following: kotlinx.coroutines.Job? = null

    /** Called before the first screen of every entry (app, Music, Xconnect): the last known answer counts at once. */
    @Synchronized fun start(ctx: Context) {
        if (!Feature.accessGate) return
        if (app == null) {
            app = ctx.applicationContext
            Cloud.init(ctx.applicationContext)
            val p = prefs(ctx); val uid = Cloud.user.value?.uid
            if (p.getBoolean("required", false) && !(uid != null && (p.getString("ownerUid", null) == uid || AccessDevices.rememberedApproved(ctx, uid))))
                state.value = if (uid == null) "signin" else p.getString("last", null)?.takeIf { it in setOf("waiting", "paused", "request") } ?: "request"
        }
        if (following?.isActive != true) following = scope.launch { follow() }
    }

    private suspend fun follow() {
        val ctx = app ?: return
        var wait = 1_000L
        while (true) {
            val end = DbLive.whileShown {
                DbLive.once(FLAGS, null) { _, t ->
                    val on = ((t as? JsonObject)?.get(flag(Brand.IS_BETA)) as? JsonPrimitive)?.contentOrNull == "true"
                    if (prefs(ctx).getBoolean("required", false) != on) { prefs(ctx).edit().putBoolean("required", on).apply(); ActLog.add("APP", "access: approval is now ${if (on) "needed" else "not needed"}") }
                    refresh(ctx)
                }
            }
            if (end == null) { AppFront.on.first { it }; wait = 1_000L; continue }
            wait = if (end.why == "denied") 60_000L else DbLive.nextWait(wait, end.livedMs)
            kotlinx.coroutines.delay(wait)
        }
    }

    /** The developer: the only account that may read everyone's requests. Asked once per account, then remembered. null = couldn't ask. */
    private suspend fun owner(ctx: Context, uid: String): Boolean? {
        if (prefs(ctx).getString("ownerUid", null) == uid) return true
        val t = Cloud.token() ?: return null
        val code = withContext(Dispatchers.IO) { runCatching { Api.http.newCall(Request.Builder().url(url("requests", t) + "&shallow=true").build()).execute().use { it.code } }.getOrNull() }
        return when (code) { 200 -> true.also { prefs(ctx).edit().putString("ownerUid", uid).apply() }; 401, 403 -> false; else -> null }
    }

    private val one = kotlinx.coroutines.sync.Mutex()
    suspend fun refresh(ctx: Context) { one.lock(); try { check(ctx) } finally { one.unlock() } }
    private suspend fun check(ctx: Context) {
        if (!Feature.accessGate) { state.value = "ok"; return }
        val min = if (BuildConfig.IS_TV) 0 else Updater.minPhone(ctx)
        if (min > 0 && Updater.installedCode(ctx) < min) { state.value = "update"; return }
        val p = prefs(ctx)
        if (!p.getBoolean("required", false)) { state.value = "ok"; return }
        val user = Cloud.user.value
        if (user == null) { state.value = "signin"; return }
        when (owner(ctx, user.uid)) { true -> { state.value = "ok"; return }; null -> if (Public.dev && state.value == "ok") return; false -> {} }
        refreshDevice(ctx, user.uid, user.email)
        if (state.value != "ok") p.edit().putString("last", state.value).apply()
    }

    // ── Prompt 7 (accessDevices): approval per device ──
    /**
     * Asks the database about THIS phone and sets the state: ok · waiting · paused (revoked) · request (new device).
     * "Could not ask" never locks anyone out who was approved before, and never lets anyone in who was not.
     */
    private suspend fun refreshDevice(ctx: Context, uid: String, email: String) {
        val p = prefs(ctx)
        val before = state.value
        when (val m = AccessDevices.mine(uid)) {
            is AccessDevices.Mine.Has -> when (m.rec.status) {
                AccessDevices.Status.APPROVED -> {
                    AccessDevices.remember(ctx, uid, true)
                    state.value = "ok"
                    AccessDevices.touch(ctx, uid)
                }
                AccessDevices.Status.REVOKED -> {
                    // The old local approval goes too, or going offline would let a revoked phone back in.
                    AccessDevices.remember(ctx, uid, false); p.edit().remove("allowedUid").apply()
                    if (before != "paused") ActLog.add("APP", "access: this device was revoked, access paused")
                    state.value = "paused"
                }
                AccessDevices.Status.WAITING -> {
                    AccessDevices.remember(ctx, uid, false); p.edit().remove("allowedUid").apply()
                    state.value = "waiting"
                }
            }
            AccessDevices.Mine.None -> {
                when {
                    // First open after the update, and this phone already had the old account approval: move it to the device.
                    AccessDevices.migrate(ctx, uid, email, "") -> {
                        AccessDevices.remember(ctx, uid, true); p.edit().remove("allowedUid").apply()
                        state.value = "ok"
                    }
                    // Could not move it yet (rules not deployed, or no network): the old approval keeps working,
                    // unless the developer has removed it (a clear "null"; a network error never counts).
                    p.getString("allowedUid", null) == uid -> {
                        if (call("GET", "allowed/$uid")?.trim() == "null") {
                            p.edit().remove("allowedUid").apply()
                            ActLog.add("APP", "access: the old approval was removed, asking for a new request")
                            state.value = "request"
                        } else {
                            state.value = "ok"
                        }
                    }
                    else -> {
                        AccessDevices.remember(ctx, uid, false)
                        state.value = "request"
                    }
                }
            }
            AccessDevices.Mine.Unknown -> {
                state.value = when {
                    AccessDevices.rememberedApproved(ctx, uid) || p.getString("allowedUid", null) == uid -> "ok"
                    before == "waiting" || before == "paused" -> before
                    else -> "request"
                }
                if (state.value != before) ActLog.add("APP", "access: could not ask the database, state is now ${state.value}")
            }
        }
    }
    /** Sends the request for this device. [name] is required (the developer must recognise the person). */
    suspend fun requestDevice(name: String): Boolean {
        val u = Cloud.user.value ?: return false
        val ok = AccessDevices.request(u.uid, u.email, name)
        if (ok) state.value = "waiting"
        return ok
    }
    /** Keeps listening for a Grant / Revoke of this device; re-checks at once. Only while approval is required. */
    suspend fun watch(ctx: Context) {
        while (true) {
            val u = Cloud.user.value
            if (u != null && requiredKnown(ctx) && prefs(ctx).getString("ownerUid", null) != u.uid && AppFront.on.value) {
                val t = Cloud.token()
                if (t != null) DbLive.whileShown { DbLive.once("access/devices/${u.uid}/${AccessDevices.hash(u.uid)}", t) { _, _ -> refresh(ctx) } }?.let { if (it.livedMs < 20_000) kotlinx.coroutines.delay(15_000) }
            }
            kotlinx.coroutines.delay(3_000)
        }
    }
    // ── Developer side ──
    /** null = couldn't read it. */
    suspend fun required(xstream: Boolean): Boolean? {
        val t = Cloud.token() ?: return null
        return DbLive.readOnce(FLAGS, t)?.let { ((it as? JsonObject)?.get(flag(xstream)) as? JsonPrimitive)?.contentOrNull == "true" }
    }
    /** 0.9.4: the last known "approval required" (kept from the start check; no network). */
    fun requiredKnown(ctx: Context): Boolean = prefs(ctx).getBoolean("required", false)
    suspend fun setRequired(xstream: Boolean, on: Boolean): Boolean {
        val t = Cloud.token() ?: return false
        val ok = withContext(Dispatchers.IO) { runCatching {
            Api.http.newCall(Request.Builder().url("${CloudConfig.DB_URL}/$FLAGS/${flag(xstream)}.json?auth=$t").put("$on".toRequestBody("application/json".toMediaType())).build()).execute().use { it.isSuccessful }
        }.getOrDefault(false) }
        // StreamX 0.9.80 (and older Xstream) look here, when they start.
        if (ok && !xstream) call("PUT", "config/required", "$on")
        ActLog.add("APP", "access: approval for ${if (xstream) "Xstream" else "StreamX"} ${if (on) "on" else "off"}${if (ok) "" else " FAILED"}")
        return ok
    }
}

/**
 * Every screen of the app goes in here: while access isn't granted, [content] isn't there at all (not just covered).
 * Someone watching when access stops can finish that video; the next one doesn't start.
 */
@Composable
fun AccessLocked(content: @Composable () -> Unit) {
    if (!Feature.accessGate || (BuildConfig.SMOKE && OpenTab.came)) { content(); return }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    remember { Access.start(ctx); true }
    val st by Access.state.collectAsState()
    val user by Cloud.user.collectAsState()
    var shut by remember { mutableStateOf(Access.state.value != "ok") }
    LaunchedEffect(user?.uid) { runCatching { Access.refresh(ctx) }; if (user != null) Access.watch(ctx) }
    // Waiting: looked at again every 30 s, in case the live link is down.
    LaunchedEffect(st) { if (st == "waiting") while (true) { kotlinx.coroutines.delay(30_000); runCatching { Access.refresh(ctx) } } }
    LaunchedEffect(st) {
        if (st == "ok") { shut = false; return@LaunchedEffect }
        val video = PlayingSrc.count; val t0 = android.os.SystemClock.elapsedRealtime()
        while (PlayingSrc.open > 0 && PlayingSrc.count == video && android.os.SystemClock.elapsedRealtime() - t0 < 4 * 3_600_000L) kotlinx.coroutines.delay(300)
        if (!shut) ActLog.add("APP", "access: locked ($st)")
        shut = true
        if (!BuildConfig.IS_TV) runCatching { MusicPlayer.stop() }
    }
    if (shut) AccessScreen(st) else content()
}

@Composable
private fun AccessScreen(st: String) {
    val user by Cloud.user.collectAsState()
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    if (st == "signin" && BuildConfig.IS_TV) {
        var email by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxSize().background(Color(0xFF0B0B0F))) {
            if (email) CloudGate(onDone = { email = false }, allowSkip = false, onPhone = { email = false }) else TvLinkGate(onDone = {}, onEmail = { email = true }, allowSkip = false)
        }
        return
    }
    val beta = Brand.IS_BETA
    Box(Modifier.fillMaxSize().background(Color(0xFF0B0B0F)), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 520.dp).padding(28.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(Brand.NAME, color = Color(0xFFE50914), fontSize = 30.sp, fontWeight = FontWeight.Black)
            if (beta) Text("Developer access", color = Color(0xFF9A9A9A), fontSize = 13.sp)
            Spacer(Modifier.height(18.dp))
            val thing = if (BuildConfig.IS_TV) "TV" else "phone"
            val (title, body) = when (st) {
                "update" -> "Update required" to "This version no longer works. Update to keep watching."
                "signin" -> "Sign in to continue" to (if (beta) "Xstream is a testing app for a few invited people. Sign in, then ask for access." else "${Brand.NAME} is for invited people. Sign in, then ask for access.")
                "paused" -> "Access paused" to "Access on this $thing was paused. Type your name to ask again."
                "waiting" -> "Waiting for approval" to "Your request was sent. This screen opens by itself once it's approved."
                else -> (if (beta) "Request developer access" else "Request access") to
                    ((if (beta) "Xstream is only for testing, so few people get in. " else "") + "This $thing isn't approved yet. Type your name so the developer knows it's you, then send the request.")
            }
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(body, color = Color(0xFFB3B3B3), fontSize = 14.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(22.dp))
            @Composable fun Btn(label: String, onClick: () -> Unit) = Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFE50914)).clickable(onClick = onClick).padding(horizontal = 26.dp, vertical = 12.dp)) {
                Text(label, color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            when (st) {
                "update" -> Btn("Update now") { scope.launch { Updater.check(ctx, force = true)?.let { Updater.downloadAndInstall(ctx, it) } } }
                "signin" -> CloudAccountSection()
                "waiting" -> Btn("Check now") { scope.launch { Access.refresh(ctx) } }
                else -> AccessRequestForm(user?.email.orEmpty(), paused = st == "paused") { Access.requestDevice(it) }
            }
            if (st != "signin" && st != "update") {
                Spacer(Modifier.height(18.dp))
                Text("Use another account", color = Color(0xFF9A9A9A), fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { Cloud.signOut() }.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }
    }
}
