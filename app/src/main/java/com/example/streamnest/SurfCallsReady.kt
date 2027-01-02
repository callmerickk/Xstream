package com.example.streamnest

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryFull
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlin.math.sin

/**
 * 0.9.86: "Let calls and messages reach you". Asked when the app starts (Surf UI, phones only): one page with only what
 * is still off on this phone. Each line has its own small looping film (drawn like the guide films), one sentence why,
 * and Allow, which opens the exact Android page (or the app's page plus a line on what to tap). Back in the app, a line
 * ticks itself. What Android can't tell us (realme's lock screen switches, Auto launch) says "Please check", never a tick.
 * Later closes it; it comes once more after 3 days, then only from Xconnect, You. Microphone, camera and photos are
 * asked when they are first used, never here.
 */
object CallsReady {
    enum class Kind { NOTES, FULL, LOCK, AUTO }
    /** OK = allowed, OFF = missing, CHECK = Android can't tell. */
    enum class State { OK, OFF, CHECK }
    class Line(val kind: Kind, val icon: ImageVector, val name: String, val why: String, val state: State, val hint: String?)

    private fun sp(ctx: Context) = ctx.getSharedPreferences("calls_ready", Context.MODE_PRIVATE)
    private val maker get() = Build.MANUFACTURER.lowercase()
    /** realme, OPPO and OnePlus (ColorOS) have their own lock screen and floating switches. */
    val colorOs get() = maker in setOf("realme", "oppo", "oneplus")
    private val autoStart get() = colorOs || maker in setOf("vivo", "iqoo", "xiaomi", "redmi", "poco", "huawei", "honor")

    fun lines(ctx: Context): List<Line> {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val out = mutableListOf<Line>()
        val notes = nm.areNotificationsEnabled() && (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
        out += Line(Kind.NOTES, Icons.Outlined.Notifications, "Notifications", "So you see calls and messages.", if (notes) State.OK else State.OFF, null)
        if (Build.VERSION.SDK_INT >= 34) out += Line(Kind.FULL, Icons.Outlined.Fullscreen, "Full screen calls", "So a call fills the lock screen.",
            if (nm.canUseFullScreenIntent()) State.OK else State.OFF, null)
        val ch = if (Build.VERSION.SDK_INT >= 26) runCatching { nm.getNotificationChannel(XcCallNotify.ringChannel(ctx)) }.getOrNull() else null
        val chOk = ch == null || (ch.importance >= NotificationManager.IMPORTANCE_HIGH && ch.lockscreenVisibility != android.app.Notification.VISIBILITY_SECRET)
        if (colorOs || !chOk) out += Line(Kind.LOCK, Icons.Outlined.Lock, "Lock screen and floating banner", "So a call shows while the phone is locked.",
            if (!chOk) State.OFF else State.CHECK, if (colorOs) "On the page: turn on Lock screen and Floating notifications." else null)
        val battery = runCatching { (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName) }.getOrDefault(true)
        out += Line(Kind.AUTO, Icons.Outlined.BatteryFull, if (autoStart) "Auto launch and battery" else "Battery", "So calls ring when ${Brand.NAME} is closed.",
            if (!battery) State.OFF else if (autoStart) State.CHECK else State.OK, if (autoStart) "On the page: allow Auto launch, and set battery to Unrestricted." else null)
        return out
    }

    /** What still needs the person: off, or "please check" that was never opened. */
    fun missing(ctx: Context) = lines(ctx).filter { it.state == State.OFF || (it.state == State.CHECK && !looked(ctx, it.kind)) }
    fun looked(ctx: Context, k: Kind) = sp(ctx).getBoolean("looked_$k", false)

    /** Whether the page may come by itself now ([later] rule: once more after 3 days, then never). */
    fun due(ctx: Context): Boolean {
        val p = sp(ctx); val n = p.getInt("later", 0); val at = p.getLong("later_at", 0L)
        if (n >= 2 || (n == 1 && System.currentTimeMillis() - at < 3 * 86_400_000L)) return false
        return missing(ctx).isNotEmpty()
    }
    fun later(ctx: Context) { val p = sp(ctx); p.edit().putInt("later", p.getInt("later", 0) + 1).putLong("later_at", System.currentTimeMillis()).apply(); ActLog.add("XC", "calls page: later") }

    private fun go(ctx: Context, i: Intent) = runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
    private fun appPage(ctx: Context) = go(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))

    /** Opens the Android page for [k]. Returns false when only the app's own page could be opened. */
    fun open(ctx: Context, k: Kind): Boolean {
        sp(ctx).edit().putBoolean("looked_$k", true).apply()
        val pkg = ctx.packageName
        val exact = when (k) {
            Kind.NOTES -> go(ctx, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg))
            Kind.FULL -> Build.VERSION.SDK_INT >= 34 && go(ctx, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$pkg")))
            Kind.LOCK -> Build.VERSION.SDK_INT >= 26 && go(ctx, Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg).putExtra(Settings.EXTRA_CHANNEL_ID, XcCallNotify.ringChannel(ctx)))
            Kind.AUTO -> {
                val battery = runCatching { (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(pkg) }.getOrDefault(true)
                if (!battery) go(ctx, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg")))
                else listOf(
                    ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
                    ComponentName("com.oplus.safecenter", "com.oplus.safecenter.startupapp.view.StartupAppListActivity"),
                    ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                    ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                ).any { go(ctx, Intent().setComponent(it)) }
            }
        }
        ActLog.add("XC", "calls page: ${k.name.lowercase()} ${if (exact) "opened its page" else "opened the app's page"}")
        return exact || appPage(ctx)
    }

    // ───────────── the films (390 × 780 like the guide films) ─────────────

    /** The Android page at the end of every film: a switch, a finger taps it, it turns on. */
    private fun GuidePen.page(t: Float, at: Float, title: String, row: String) {
        val a = go(t, at, 0.35f, 0f); if (a <= 0.02f) return
        val y0 = 780f * (1f - a)
        box(Rect(0f, y0, 390f, y0 + 780f), Color(0xFF1C1B20), 0f)
        text("‹  $title", 24f, y0 + 70f, 22f)
        box(Rect(16f, y0 + 150f, 374f, y0 + 230f), Color(0xFF2A2830), 22f)
        text(row, 34f, y0 + 176f, 17f, wide = 250f)
        val on = go(t, at + 1.05f, 0.25f, 0f); val sx = 318f; val sy = y0 + 190f
        box(Rect(sx - 28f, sy - 16f, sx + 28f, sy + 16f), androidx.compose.ui.graphics.lerp(Color(0xFF5A5760), Color(0xFF7BA7FF), on.coerceIn(0f, 1f)), 16f)
        d.drawCircle(Color.White, 12f, Offset(mix(sx - 12f, sx + 12f, on.coerceIn(0f, 1f)), sy))
        finger(Offset(sx, sy), go(t, at + 0.85f, 0.12f, 0f) - go(t, at + 1.2f, 0.2f, 0f), go(t, at + 0.5f, 0.25f, 0f) - go(t, at + 2.1f, 0.3f, 0f))
    }
    private fun GuidePen.caller(c: Offset, r: Float, t: Float) {
        for (k in 0..2) ring(c, ((t * 0.7f + k / 3f) % 1f))
        d.drawCircle(Color(0xFFD9753A), r, c); text("K", c.x, c.y, r * 0.7f, mid = true)
    }
    private fun GuidePen.buttons(y: Float, a: Float) {
        d.drawCircle(Color(0xFFE5484D), 30f * a, Offset(110f, y)); d.rotate(135f, Offset(110f, y)) { drawLine(Color.White, Offset(99f, y), Offset(121f, y), 5f, StrokeCap.Round) }
        d.drawCircle(Color(0xFF30A46C), 30f * a, Offset(280f, y)); d.drawLine(Color.White, Offset(269f, y), Offset(291f, y), 5f, StrokeCap.Round)
    }

    val films: Map<Kind, GuideScene> = mapOf(
        Kind.NOTES to GuideScene("Notifications", "A message drops in from the top.", 4.6f) { t ->
            room(Color(0xFF4F86A8))
            for (row in 0..3) for (q in 0..3) box(Rect(36f + q * 84f, 260f + row * 100f, 96f + q * 84f, 320f + row * 100f), Color(0x2EFFFFFF), 18f)
            val a = go(t, 0.3f, 0.45f); val y = -90f + 130f * a
            box(Rect(14f, y, 376f, y + 76f), Color(0xF22B2229), 22f); d.drawCircle(Color(0xFFCF5F7F), 20f, Offset(46f, y + 38f))
            text("Meera", 80f, y + 14f, 16f); text("Baarish mein chai?", 80f, y + 40f, 14f, Color(0xC7FFFFFF), bold = false)
            page(t, 2.1f, "Notifications", "Allow notifications")
        },
        Kind.FULL to GuideScene("Full screen calls", "A dark phone lights up and the call fills it.", 5f) { t ->
            val light = go(t, 0.5f, 0.3f, 0f).coerceIn(0f, 1f)
            room(Color(0xFF3E7C8C)); dim(1f - light)
            if (light > 0.05f) { caller(Offset(195f, 280f), 52f, t); text("Kabir", 195f, 370f, 24f, mid = true); buttons(620f, light) }
            page(t, 2.5f, "Full screen notifications", "Allow full screen notifications")
        },
        Kind.LOCK to GuideScene("Lock screen", "The phone is locked, the call shows, it vibrates.", 5f) { t ->
            room(Color(0xFF8566C9)); text("7:42", 195f, 190f, 64f, mid = true)
            d.drawRoundRect(Color.White, Offset(183f, 96f), androidx.compose.ui.geometry.Size(24f, 18f), androidx.compose.ui.geometry.CornerRadius(4f))
            val a = go(t, 0.5f, 0.4f); val shake = if (t in 0.8f..2.4f) 5f * sin(t * 60f) else 0f
            if (a > 0.03f) { val y = 300f + 40f * (1f - a); box(Rect(20f + shake, y, 370f + shake, y + 150f), Color(0xF21D161B), 26f)
                d.drawCircle(Color(0xFFD9753A), 24f, Offset(62f + shake, y + 44f)); text("Kabir", 100f + shake, y + 24f, 17f); text("Xconnect call", 100f + shake, y + 48f, 13f, Color(0xB3FFFFFF), bold = false)
                box(Rect(36f + shake, y + 94f, 186f + shake, y + 134f), Color(0xFFE5484D), 20f); text("Decline", 111f + shake, y + 114f, 14f, mid = true)
                box(Rect(204f + shake, y + 94f, 354f + shake, y + 134f), Color(0xFF30A46C), 20f); text("Answer", 279f + shake, y + 114f, 14f, mid = true) }
            page(t, 2.5f, "Xconnect calls", "Lock screen and floating notifications")
        },
        Kind.AUTO to GuideScene("Auto launch", "The app is closed, a call comes, it wakes and rings.", 5.2f) { t ->
            room(Color(0xFF3F8F86))
            for (row in 0..4) for (q in 0..3) box(Rect(36f + q * 84f, 150f + row * 100f, 96f + q * 84f, 210f + row * 100f), Color(0x24FFFFFF), 18f)
            val w = go(t, 0.8f, 0.35f, 0f).coerceIn(0f, 1f)
            if (w > 0.03f) { dim(0.75f * w); caller(Offset(195f, 320f), 50f * w, t); text("Kabir is calling", 195f, 410f, 20f, mid = true) }
            page(t, 2.7f, "Auto launch", "${Brand.NAME}")
        },
    )
}

/** Shown by itself once the app has started (Home free, nothing else over it). */
@Composable
fun CallsReadyGate(ready: Boolean) {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(ready, SurfTest.cr.intValue) { if ((ready || SurfTest.cr.intValue > 0) && !on && CallsReady.due(ctx)) { kotlinx.coroutines.delay(1200); if (XcCalls.state.value == null && !GuideFilms.show) on = true } }
    LaunchedEffect(on) { if (on) { CallsReadyActivity.open(ctx, fromStart = true); on = false } }
}

@Composable
fun CallsReadyPage(fromStart: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var front by remember { mutableStateOf(true) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> when (e) { Lifecycle.Event.ON_RESUME -> { front = true; tick++ }; Lifecycle.Event.ON_PAUSE -> front = false; else -> {} } }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    // The lines asked for when the page opened stay on it (a tick replaces Allow); from Xconnect, You: all of them.
    val shown = remember { (if (fromStart) CallsReady.missing(ctx) else CallsReady.lines(ctx)).map { it.kind } }
    val lines = remember(tick) { CallsReady.lines(ctx).filter { it.kind in shown } }
    fun close(later: Boolean) { if (later && fromStart) CallsReady.later(ctx) else ActLog.add("XC", "calls page: closed"); onClose() }
    BackHandler { close(true) }
    val list = rememberLazyListState()
    val inView by remember { derivedStateOf { val f = list.layoutInfo.visibleItemsInfo; f.firstOrNull { it.offset >= -it.size / 3 }?.index ?: list.firstVisibleItemIndex } }
    run {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF2A1830), Color(0xFF160C12), SurfNight)))) {
            Column(Modifier.align(Alignment.TopCenter).fillMaxHeight().widthIn(max = SurfWide.PAGE).fillMaxWidth().statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp)) {   // tablets: in the middle
                Text("Let calls and messages reach you", Modifier.padding(top = 22.dp), fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp, lineHeight = 30.sp, color = Color.White)
                Text(if (lines.all { it.state == CallsReady.State.OK }) "All set on this phone." else "Only what is still off on this phone.", Modifier.padding(top = 6.dp, bottom = 10.dp), fontSize = 15.sp, color = Color(0xB3FFFFFF))
                LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                    itemsIndexed(lines, key = { _, l -> l.kind.name }) { i, l ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Color(0x14FFFFFF)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            GuideLoop(CallsReady.films.getValue(l.kind), playing = front && i == inView, modifier = Modifier.width(92.dp))
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(l.icon, null, Modifier.size(20.dp), tint = Color.White)
                                    Text(l.name, Modifier.padding(start = 8.dp), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                }
                                Text(l.why, Modifier.padding(top = 4.dp), fontSize = 14.sp, color = Color(0xCCFFFFFF))
                                if (l.hint != null && l.state != CallsReady.State.OK) Text(l.hint, Modifier.padding(top = 4.dp), fontSize = 12.5.sp, color = Color(0x99FFFFFF))
                                Spacer(Modifier.height(10.dp))
                                when (l.state) {
                                    CallsReady.State.OK -> Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.CheckCircle, null, Modifier.size(20.dp), tint = Color(0xFF6BD49A)); Text("Allowed", Modifier.padding(start = 6.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF6BD49A)) }
                                    else -> Row(verticalAlignment = Alignment.CenterVertically) {
                                        SurfPill("Allow", null, Modifier.width(110.dp), height = 42.dp) {
                                            if (!CallsReady.open(ctx, l.kind)) Snack.show("Look for ${l.name} on ${Brand.NAME}'s page")
                                        }
                                        if (l.state == CallsReady.State.CHECK) Text("Please check", Modifier.padding(start = 12.dp), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color(0xFFFFC46B))
                                    }
                                }
                            }
                        }
                    }
                }
                val done = lines.none { it.state == CallsReady.State.OFF }
                Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 22.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!done) SurfPill("Later", null, Modifier.weight(1f).graphicsLayer { alpha = 0.92f }, height = 52.dp) { close(true) }
                    SurfPill("Done", null, Modifier.weight(1f), height = 52.dp) { close(!done) }
                }
            }
        }
    }
}

/** 0.9.86: the page as its own screen (a dialog window didn't take taps on some phones), also from Xconnect, You. */
class CallsReadyActivity : androidx.activity.ComponentActivity() {
    companion object {
        private const val START = "fromStart"
        /** From a screen of the app it stays in the app's own task, so Later and Done go back to that screen. */
        fun open(ctx: Context, fromStart: Boolean) = runCatching {
            val i = Intent(ctx, CallsReadyActivity::class.java).putExtra(START, fromStart)
            var c: Context? = ctx; while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
            if (c is android.app.Activity) c.startActivity(i) else ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(0), androidx.activity.SystemBarStyle.dark(0))
        val fromStart = intent.getBooleanExtra(START, false)
        setContent { StreamNestTheme { CallsReadyPage(fromStart) { finish() } } }
    }
}
