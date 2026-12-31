package com.example.streamnest

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** The Xconnect server (the owner's Oracle server). */
object XcHub {
    const val HOST = "130-210-108-240.sslip.io"
    const val URL = "https://$HOST"
    /** 0.9.46: the short address people open in a browser (Cloudflare Pages, passes everything on to this server). */
    const val INVITE = "https://xconnects.pages.dev"
    private val JSONT = "application/json; charset=utf-8".toMediaType()
    /** Pages of the server the app may show and trust. */
    val HOSTS = setOf(HOST, "xconnects.pages.dev")

    // 0.9.47: some networks can't reach the server's own address at all (seen on the owner's phone, 28 Dec 03:14: every
    // connection to it timed out while the short address worked). So the short address goes first and the server's own is the
    // way round; usernames are the other way about until the server offers them there too.
    @Volatile private var direct = false
    fun roads(path: String): List<String> {
        val short = if (path.startsWith("/x/")) INVITE + path.drop(2) else INVITE + path.replace("/api/xconnect/", "/api/xc/")
        val own = URL + path
        return if (path.startsWith("/x/") && !direct) listOf(short, own) else listOf(own, short)
    }
    /** Cloudflare answers these itself when it can't reach the server. */
    private fun lost(code: Int) = code in 502..530
    private val http by lazy { Api.http.newBuilder().connectTimeout(7, java.util.concurrent.TimeUnit.SECONDS).callTimeout(12, java.util.concurrent.TimeUnit.SECONDS).build() }

    /** The answer's code (0 = no way through) and body. */
    suspend fun ask(method: String, path: String, token: String, body: JsonObject? = null): Pair<Int, JsonObject?> = withContext(Dispatchers.IO) {
        var last: Pair<Int, JsonObject?> = 0 to null
        for (u in roads(path)) {
            val r = runCatching {
                val b = Request.Builder().url(u).header("Authorization", "Bearer $token")
                when (method) { "POST" -> b.post((body ?: buildJsonObject { }).toString().toRequestBody(JSONT)); "DELETE" -> b.delete(); else -> b.get() }
                http.newCall(b.build()).execute().use { r -> r.code to runCatching { Api.json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject }.getOrNull() }
            }.getOrNull() ?: continue
            if (lost(r.first)) { last = r; continue }
            if (path.startsWith("/x/")) direct = u.startsWith(URL)
            return@withContext r
        }
        last
    }
    /** The live link, over whichever way works. */
    fun open(client: okhttp3.OkHttpClient, path: String, token: String): okhttp3.Response? {
        for (u in roads(path)) {
            val r = runCatching { client.newCall(Request.Builder().url(u).header("Authorization", "Bearer $token").build()).execute() }.getOrNull() ?: continue
            if (lost(r.code)) { r.close(); continue }
            return r
        }
        return null
    }
}

/** 0.9.45: Xconnect usernames. One per account, checked and kept on the Xconnect server. */
object XcNames {
    private val ok = Regex("[a-z0-9._]{3,20}")
    /** Yours ("" = none yet, null = not known: the server didn't answer, so nobody is held up). */
    val mine = MutableStateFlow<String?>(null)
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("xcNames", Context.MODE_PRIVATE)
    fun clean(s: String) = s.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '_' }.take(20)
    fun valid(s: String) = ok.matches(s)

    suspend fun load(ctx: Context) {
        val me = Social.me; if (me.isBlank()) return
        sp(ctx).getString("n_$me", null)?.let { mine.value = it }
        val t = Cloud.token() ?: return
        val (code, o) = XcHub.ask("GET", "/api/xconnect/name", t)
        if (code == 200) { val n = o?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty(); mine.value = n; sp(ctx).edit().apply { if (n.isBlank()) remove("n_$me") else putString("n_$me", n) }.apply() }
        else ActLog.add("XC", "username: the server answered $code")
    }
    class Look(val free: Boolean, val ideas: List<String>)
    suspend fun look(n: String): Look? {
        val (code, o) = XcHub.ask("GET", "/api/xconnect/free/$n", Cloud.token() ?: return null)
        if (code != 200 || o == null) return null
        return Look(o["free"]?.jsonPrimitive?.contentOrNull == "true", o["ideas"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty())
    }
    /** Null = it's yours now, else why not. */
    suspend fun set(ctx: Context, n: String): String? {
        val (code, _) = XcHub.ask("POST", "/api/xconnect/name", Cloud.token() ?: return "Sign in first", buildJsonObject { put("name", n) })
        return when (code) { 200 -> { sp(ctx).edit().putString("n_${Social.me}", n).apply(); null }; 409 -> "Someone just took @$n"; 0 -> "No internet. Try again"; else -> "Couldn't save it. Try again" }
    }
    /** The friend behind a username, or why there is none. */
    suspend fun find(n: String): Pair<Person?, String?> {
        val (code, o) = XcHub.ask("GET", "/api/xconnect/find/${clean(n)}", Cloud.token() ?: return null to "Sign in first")
        val uid = o?.get("uid")?.jsonPrimitive?.contentOrNull
        return when { code == 200 && uid != null -> Person(uid, runCatching { Social.cardName(uid) }.getOrDefault("").ifBlank { "@${clean(n)}" }) to null; code == 404 -> null to "No one has that username"; code == 429 -> null to "Too many tries. Wait a while"; else -> null to "Couldn't look it up. Try again" }
    }
}

/**
 * The username box: a light runs round it while it's checked, it turns green with a tick, or shakes red with names to try.
 * [look] and [save] decide; [onSet] runs after the small celebration.
 */
@Composable
internal fun XcNamePage(title: String, line: String, start: String, button: String, look: suspend (String) -> XcNames.Look?, save: suspend (String) -> String?, onBack: (() -> Unit)?, onSet: (String) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var v by remember { mutableStateOf(start) }
    var st by remember { mutableStateOf("") }   // "" · wait · ok · no
    var msg by remember { mutableStateOf("3 to 20 letters, numbers, dots or _") }
    var ideas by remember { mutableStateOf(emptyList<String>()) }
    var busy by remember { mutableStateOf(false) }
    var won by remember { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(v) {
        ideas = emptyList(); st = ""; msg = "3 to 20 letters, numbers, dots or _"
        if (!XcNames.valid(v)) return@LaunchedEffect
        delay(350); st = "wait"; msg = "Checking…"
        val t = System.currentTimeMillis(); val r = look(v); delay((450 - (System.currentTimeMillis() - t)).coerceAtLeast(0))
        when {
            r == null -> { st = ""; msg = "Couldn't check. Look at your internet and try again" }
            r.free -> { st = "ok"; msg = "@$v is free"; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
            else -> { st = "no"; msg = "@$v is taken. Try one of these:"; ideas = r.ideas; haptic.performHapticFeedback(HapticFeedbackType.LongPress); for (x in listOf(-9f, 9f, -6f, 6f, 0f)) shake.animateTo(x, tween(55)) }
        }
    }
    val green = Color(0xFF35C97A); val red = Color(0xFFFF4B58)
    Box(Modifier.fillMaxSize().background(XcColors.Bg).background(Brush.verticalGradient(0f to Color(0xFF4B101C), 0.45f to Color.Transparent)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().keyboardPad().padding(horizontal = 24.dp, vertical = 20.dp)) {
            if (onBack != null) RoundIcon(Icons.Filled.Close, "Close", onBack)
            Text(title, Modifier.padding(top = 34.dp), fontSize = 29.sp, fontWeight = FontWeight.Black, color = Color.White, letterSpacing = (-0.5).sp, lineHeight = 34.sp)
            Text(line, Modifier.padding(top = 6.dp, bottom = 22.dp), fontSize = 16.sp, color = XcColors.Sub)
            val spin = rememberInfiniteTransition(label = "name").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "spin")
            val glow = animateFloatAsState(if (st == "ok") 1f else 0f, tween(400), label = "glow")
            Row(
                Modifier.fillMaxWidth().height(66.dp).graphicsLayer { translationX = shake.value.dp.toPx() }
                    .drawBehind { if (glow.value > 0f) drawRoundRect(green.copy(alpha = 0.18f * glow.value), androidx.compose.ui.geometry.Offset(-6.dp.toPx(), -6.dp.toPx()), androidx.compose.ui.geometry.Size(size.width + 12.dp.toPx(), size.height + 12.dp.toPx()), CornerRadius(28.dp.toPx())) }
                    .clip(RoundedCornerShape(22.dp)).background(Color(0x24FFFFFF))
                    .drawWithContent {
                        if (st == "wait") rotate(spin.value) { drawCircle(Brush.sweepGradient(0f to Color.Transparent, 0.6f to Color.Transparent, 0.88f to Color(0xFFFF5A66), 0.99f to Color.White, 1f to Color.Transparent), radius = size.width) }
                        else if (st.isNotEmpty()) drawRect(if (st == "ok") green else red)
                        drawContent()
                    }.padding(2.5.dp).clip(RoundedCornerShape(19.5.dp)).background(Color(0xFF151117)).padding(horizontal = 17.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("@", fontSize = 21.sp, color = XcColors.Sub)
                BasicTextField(v, { v = XcNames.clean(it) }, Modifier.weight(1f).padding(start = 3.dp), singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.SemiBold), cursorBrush = SolidColor(XcColors.Accent),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false, keyboardType = androidx.compose.ui.text.input.KeyboardType.Ascii))
                val pop = animateFloatAsState(if (st == "ok" || st == "no") 1f else 0f, spring(dampingRatio = 0.45f, stiffness = 420f), label = "pop")
                Box(Modifier.size(28.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(CircleShape).background(if (st == "no") red else green), Alignment.Center) { Icon(if (st == "no") Icons.Filled.Close else Icons.Filled.Check, null, Modifier.size(18.dp), tint = Color(0xFF0B090D)) }
            }
            Text(msg, Modifier.padding(top = 12.dp), fontSize = 15.sp, color = if (st == "ok") Color(0xFF6FE3A5) else if (st == "no") Color(0xFFFF8A93) else XcColors.Sub)
            AnimatedVisibility(ideas.isNotEmpty(), enter = fadeIn() + slideInVertically { it / 2 }) {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ideas.forEach { s -> Text(s, Modifier.clip(CircleShape).background(Color(0x1FFFFFFF)).clickable { v = s }.padding(horizontal = 16.dp, vertical = 11.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White) }
                }
            }
            Spacer(Modifier.weight(1f))
            AnimatedVisibility(st == "ok" && !won, enter = slideInVertically(spring(dampingRatio = 0.6f, stiffness = 380f)) { it * 2 } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                Box(Modifier.fillMaxWidth().height(56.dp).clip(CircleShape).background(XcColors.Accent).clickable(enabled = !busy) {
                    busy = true
                    scope.launch { val n = v; val why = save(n); busy = false; if (why == null) { won = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress); delay(1_350); onSet(n) } else { st = "no"; msg = why } }
                }, Alignment.Center) { Text(if (busy) "Saving…" else button, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White) }
            }
        }
        AnimatedVisibility(won, enter = fadeIn(tween(220)), exit = fadeOut()) {
            val a = remember { Animatable(0f) }; val b = remember { Animatable(0f) }
            LaunchedEffect(Unit) { launch { a.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 220f)) }; b.animateTo(1f, tween(1_100)) }
            Box(Modifier.fillMaxSize().background(XcColors.Bg), Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) { for (i in 0..1) { val p = ((b.value - i * 0.18f) / 0.8f).coerceIn(0f, 1f); if (p > 0f && p < 1f) drawCircle(green.copy(alpha = 1f - p), radius = 50.dp.toPx() + 210.dp.toPx() * p, style = Stroke(2.5.dp.toPx())) } }
                Text("@$v", Modifier.graphicsLayer { translationY = -160.dp.toPx() * (1f - a.value); val z = 0.6f + 0.4f * a.value; scaleX = z; scaleY = z }, fontSize = 34.sp, fontWeight = FontWeight.Black, color = Color.White, letterSpacing = (-0.5).sp)
            }
        }
    }
}

/** Shown over Xconnect until a username is set. The server not answering never locks anyone out. */
@Composable
internal fun XcNameGate(change: Boolean = false, onDone: () -> Unit = {}) {
    val ctx = LocalContext.current
    val mine by XcNames.mine.collectAsState()
    if (!change && mine != "") return
    XcNamePage(if (change) "Change your username" else "Choose your username", "Friends can find you with it. You can change it later.", if (change) mine.orEmpty() else "", if (change) "Save" else "Set username",
        look = { XcNames.look(it) }, save = { XcNames.set(ctx, it) }, onBack = if (change) onDone else null) { n -> XcNames.mine.value = n; onDone() }
}
