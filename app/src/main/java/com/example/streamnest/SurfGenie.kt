package com.example.streamnest

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * 0.9.82: Aiden (or June) comes out of his window when you can't choose.
 * Only on Home with nothing open. The time counts while you scroll (up, down, rows): a gap up to 3.5 s still counts,
 * 90 s without scrolling starts again. At 26 s the window glows and he knocks; at 40 s he comes out. Opening anything
 * sets it to zero. Once an evening: after he came out (or "Not now") he stays in until tomorrow.
 * Settings › AI friend › When you can't choose: Comes out / Only knocks / Never (`friendGenie` = out, knock, never).
 */
internal object Genie {
    private val isOpen = MutableStateFlow(false)
    private val knocking = MutableStateFlow(false)
    /** He is out of the window (the window itself is empty then). */
    val open: StateFlow<Boolean> = isOpen.asStateFlow()
    /** He knocks on the glass from inside: a tap calls him out. */
    val knock: StateFlow<Boolean> = knocking.asStateFlow()

    private var vm: AppViewModel? = null
    private var free = false
    private var acc = 0L; private var last = 0L

    fun mode(texts: Map<String, String>? = vm?.texts?.value): String = when (texts?.get("friendGenie")) { "knock" -> "knock"; "never" -> "never"; else -> "out" }
    private fun today(): String { val c = java.util.Calendar.getInstance(); return "${c.get(java.util.Calendar.YEAR)}-${c.get(java.util.Calendar.DAY_OF_YEAR)}" }
    private fun prefs() = vm?.appContext?.getSharedPreferences("genie", android.content.Context.MODE_PRIVATE)
    private fun doneToday() = prefs()?.getString("day", null) == today()
    private fun markToday() { prefs()?.edit()?.putString("day", today())?.apply() }

    fun bind(v: AppViewModel) { vm = v }
    /** Home is on screen with nothing over it (false: something opened, the time starts again). */
    fun home(on: Boolean) { if (free == on) return; free = on; if (!on) reset() }
    fun reset() { acc = 0L; last = 0L; knocking.value = false }

    /** A scroll on Home: up, down or a row. */
    fun moved() {
        if (!free || isOpen.value || doneToday()) return
        val m = mode(); if (m == "never") { reset(); return }
        val now = android.os.SystemClock.elapsedRealtime(); val gap = now - last
        if (last == 0L || gap > 90_000L) acc = 0L else if (gap <= 3_500L) acc += gap
        last = now
        if (acc >= 26_000L) knocking.value = true
        if (acc >= 40_000L && m == "out") come()
    }
    /** Called now and then while he knocks: 90 s without scrolling and he stops. */
    fun stale() { if (last != 0L && android.os.SystemClock.elapsedRealtime() - last > 90_000L) reset() }

    /** Call him out now (40 s of scrolling, or a tap on the knocking window). */
    fun come() { if (isOpen.value) return; knocking.value = false; acc = 0L; last = 0L; markToday(); isOpen.value = true }
    /** He goes back into the window (and stays in until tomorrow). */
    fun back() { isOpen.value = false }

    /** Watches Home's scrolling: the list and its rows. */
    val watch = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source == NestedScrollSource.UserInput && (abs(consumed.x) + abs(consumed.y) > 0.5f)) moved()
            return Offset.Zero
        }
    }
}

/** One film he can offer, with what is really known about it. */
private class GenieFilm(val m: Meta) {
    @Volatile var full: Meta? = null
    val meta get() = full ?: m
    val minutes: Int? get() = meta.runtime?.let { r -> Regex("(\\d+)\\s*h(?:\\s*(\\d+))?").find(r)?.let { (it.groupValues[1].toInt() * 60) + (it.groupValues[2].toIntOrNull() ?: 0) } ?: Regex("(\\d+)").find(r)?.groupValues?.get(1)?.toIntOrNull() }
    val genres: List<String> get() = meta.genres.orEmpty()
    val rating: String? get() = meta.imdbRating?.takeIf { it.isNotBlank() && it != "0" && it != "0.0" }
}

private val Moods = listOf("laugh" to "Laugh", "cry" to "Cry", "thrill" to "Thrill", "wonder" to "Wonder", "calm" to "Calm down")
private val MoodGenres = mapOf(
    "laugh" to listOf("comedy", "animation", "family"), "cry" to listOf("drama", "romance"),
    "thrill" to listOf("thriller", "action", "crime", "horror", "mystery"), "wonder" to listOf("sci-fi", "science fiction", "fantasy", "adventure", "animation"),
    "calm" to listOf("drama", "romance", "family", "documentary", "music"))
private val Whos = listOf("me" to "Just me", "two" to "Two of us", "family" to "Family", "friends" to "Friends")
private val Times = listOf("short" to "An hour or less", "film" to "A whole film", "night" to "All night")

private fun clockAfter(min: Int): String {
    val c = java.util.Calendar.getInstance().apply { add(java.util.Calendar.MINUTE, min) }
    val h = c.get(java.util.Calendar.HOUR_OF_DAY); val m = c.get(java.util.Calendar.MINUTE)
    return "${if (h % 12 == 0) 12 else h % 12}:${m.toString().padStart(2, '0')} ${if (h < 12) "am" else "pm"}"
}
private fun ez(t: Float) = if (t < 0f) 0f else if (t > 1f) 1f else t * t * (3f - 2f * t)

/** Over everything while he is out (Surf UI). [onPlay]: his film, opened to start (only after a tap on Play). */
@Composable
internal fun GenieHost(vm: AppViewModel, free: Boolean, onPlay: (Meta) -> Unit) {
    SideEffect { Genie.bind(vm); Genie.home(free) }
    val knock by Genie.knock.collectAsStateWithLifecycle()
    LaunchedEffect(knock) { while (knock) { delay(5_000); Genie.stale() } }
    val open by Genie.open.collectAsStateWithLifecycle()
    if (open) GenieLayer(vm, free, onPlay)
}

private enum class Step { Hello, Time, Mood, Who, Duel, Spin, Result }

@Composable
private fun GenieLayer(vm: AppViewModel, free: Boolean, onPlay: (Meta) -> Unit) {
    val ctx = LocalContext.current; val dens = LocalDensity.current
    val texts by vm.texts.collectAsStateWithLifecycle(); val june = Friend.june(texts)
    val small = remember { phoneIsSmall(ctx) }
    val still = remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val art by produceState<FriendArt?>(null, june) { value = withContext(Dispatchers.Default) { loadFriend(ctx, june) } }
    // Films only from what is really on his Home: not disliked, not already started.
    val films = remember {
        val gone = vm.votes.value.values.filter { it.v < 0 }.map { it.id }.toSet() + vm.progress.value.map { it.key.substringBefore(":") }
        vm.shelves.value.flatMap { it.items }.filter { (it.type == "movie" || it.type == "series") && it.name.isNotBlank() && it.id.substringBefore(":") !in gone }
            .distinctBy { it.id.substringBefore(":") }.take(60).map { GenieFilm(it) }
    }
    // What is really known (genre, rating, running time), asked quietly while he says hello.
    LaunchedEffect(films) { films.take(24).forEach { f -> launch(Dispatchers.IO) { f.full = runCatching { vm.fullMeta(f.m) }.getOrNull() } } }
    val g = remember { Animatable(0f) }
    var going by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf(Step.Hello) }
    var said by remember { mutableStateOf("") }; var sayAt by remember { mutableLongStateOf(0L) }
    var time by remember { mutableStateOf<String?>(null) }; var mood by remember { mutableStateOf<String?>(null) }; var who by remember { mutableStateOf<String?>(null) }
    var picks by remember { mutableStateOf<List<GenieFilm>>(emptyList()) }; var why by remember { mutableStateOf("") }
    var duel by remember { mutableStateOf<List<GenieFilm>>(emptyList()) }; var round by remember { mutableIntStateOf(0) }
    var ringFast by remember { mutableStateOf(false) }; var showOptions by remember { mutableStateOf(false) }
    fun say(s: String) { said = s; sayAt = android.os.SystemClock.uptimeMillis() }
    val scope = rememberCoroutineScope()
    fun leave(then: () -> Unit = {}) { if (going) return; going = true; scope.launch { g.animateTo(0f, surfSpring(0.5f)); Genie.back(); then() } }
    LaunchedEffect(Unit) { if (still) g.snapTo(1f) else g.animateTo(1f, androidx.compose.animation.core.spring(0.78f, 70f)) }
    LaunchedEffect(Unit) { delay(if (still) 0 else 900); say(if (films.isEmpty()) "I can't see any films on your Home yet." else "Can't decide? I'll help you choose."); delay(500); showOptions = true }
    BackHandler { leave() }
    // Another app or page opened under him (a tab, a notification, Aiden's chat): he goes back the same way.
    LaunchedEffect(free) { if (!free) leave() }

    fun fits(f: GenieFilm): Int {
        var s = 0; val gs = f.genres.map { it.lowercase() }
        mood?.let { md -> if (gs.any { gn -> MoodGenres[md].orEmpty().any { gn.contains(it) } }) s += 3 }
        when (who) {
            "family" -> { if (gs.any { it.contains("family") || it.contains("animation") || it.contains("comedy") }) s += 2; if (gs.any { it.contains("horror") || it.contains("crime") }) s -= 5 }
            "two" -> if (gs.any { it.contains("romance") || it.contains("drama") }) s += 1
            "friends" -> if (gs.any { it.contains("comedy") || it.contains("action") || it.contains("horror") }) s += 1
        }
        when (time) {
            "short" -> if (f.meta.type == "series") s += 4 else s -= 4
            "film" -> if (f.meta.type == "movie" && (f.minutes ?: 120) <= 150) s += 2 else if (f.meta.type == "series") s -= 3
            "night" -> if ((f.meta.type == "movie" && (f.minutes ?: 0) >= 130) || f.meta.type == "series") s += 2
        }
        return s
    }
    fun facts(f: GenieFilm): String {
        val gl = f.genres.take(2).joinToString(" and ").lowercase()
        return listOfNotNull(gl.takeIf { it.isNotBlank() }?.replaceFirstChar { it.uppercase() }, f.rating?.let { "$it on IMDb" }).joinToString(", ").let { if (it.isEmpty()) "" else "$it." }
    }
    fun show(l: List<GenieFilm>, reason: String) { picks = l; why = reason; step = Step.Result; ringFast = false; say("This one.") }
    fun answer() {
        val w = when (who) { "me" -> "you alone"; "two" -> "the two of you"; "family" -> "the whole family"; "friends" -> "a loud evening"; else -> "you" }
        show(films.sortedByDescending { fits(it) }, "It fits $w.")
    }

    // ---------- his picture, the tail of light, the sparks
    var box by remember { mutableStateOf(IntSize.Zero) }
    val clock = remember { mutableFloatStateOf(0f) }
    // 0.9.82 review: the ring's angle is added up every frame, so it never jumps when its speed changes.
    val ringSpeed by androidx.compose.animation.core.animateFloatAsState(if (ringFast) 7.5f else if (step == Step.Result) 0.12f else 0.22f, androidx.compose.animation.core.tween(500), label = "ringSpeed")
    val speedNow by androidx.compose.runtime.rememberUpdatedState(ringSpeed)
    val ringA = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { val t0 = android.os.SystemClock.uptimeMillis(); var n = 0; var last = t0
        while (true) withFrameNanos { n++; val now = android.os.SystemClock.uptimeMillis(); ringA.floatValue += (now - last) / 1000f * speedNow; last = now
            if (!(small && n % 2 == 1)) clock.floatValue = (now - t0) / 1000f } }
    // Once he is out and talking, his light calms down: about a quarter, and it stops above his words.
    val calm by androidx.compose.animation.core.animateFloatAsState(if (showOptions || said.isNotEmpty()) 1f else 0f, androidx.compose.animation.core.tween(600), label = "calm")   // calm before his words and buttons are there
    val bust = remember { android.graphics.Bitmap.createBitmap(320, 384, android.graphics.Bitmap.Config.ARGB_8888) }
    val bustImg = remember { bust.asImageBitmap() }
    val drawn = remember { arrayOf("-") }
    val fade = remember { android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f, 280f, 0f, 384f, android.graphics.Color.BLACK, android.graphics.Color.TRANSPARENT, android.graphics.Shader.TileMode.CLAMP); xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN) } }
    // 0.9.82 review: the shoulders' cut sides fade away too (a soft oval around his head and chest).
    val sides = remember { android.graphics.Paint().apply { shader = android.graphics.RadialGradient(160f, 150f, 250f, intArrayOf(android.graphics.Color.BLACK, android.graphics.Color.BLACK, android.graphics.Color.TRANSPARENT), floatArrayOf(0f, 0.68f, 1f), android.graphics.Shader.TileMode.CLAMP); xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN) } }
    val pic = remember { android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG) }
    val sparks = remember { ArrayList<FloatArray>() }
    val blinkAt = remember { floatArrayOf(2f) }
    Box(Modifier.fillMaxSize().onSizeChanged { box = it }
        .pointerInput(Unit) { var y0 = 0f; awaitPointerEventScope { while (true) { val e = awaitPointerEvent(); val c = e.changes.firstOrNull() ?: continue
            if (c.pressed && !c.previousPressed) y0 = c.position.y
            if (!c.pressed && c.previousPressed && c.position.y - y0 > 90.dp.toPx() && !c.isConsumed) leave() } } }
        .semantics { contentDescription = "${if (june) "June" else "Aiden"} helps you choose" }) {
        val W = box.width.toFloat(); val H = box.height.toFloat()
        // 0.9.82 review: drawn in two layers, so the back half of the posters' ring goes behind him and the front half before him.
        val scene: androidx.compose.ui.graphics.drawscope.DrawScope.(Int) -> Unit = scene@{ part ->
            val t = clock.floatValue; val gv = g.value; val dp1 = density
            // Dark glowing ground (no blur: cheap on weak phones).
            if (part == 0) drawRect(Color(0xFF0A0716), alpha = ez(gv * 1.6f))   // 0.9.82 review: Home doesn't show through his words
            val glow = ez(gv * 1.4f)
            if (part == 0 && glow > 0.01f) {
                val ax = W * (0.5f + 0.07f * sin(t * 0.55f)); val ay = H * (0.38f + 0.03f * cos(t * 0.4f))
                drawCircle(Brush.radialGradient(listOf(Color(0xA67B5CFF), Color.Transparent), Offset(ax, ay), W * 0.62f), W * 0.62f, Offset(ax, ay), alpha = glow)
                drawCircle(Brush.radialGradient(listOf(Color(0x5CFF9A6A), Color.Transparent), Offset(W * 0.76f, H * 0.74f), W * 0.5f), W * 0.5f, Offset(W * 0.76f, H * 0.74f), alpha = glow)
                val bx = W * (0.26f + 0.05f * sin(t * 0.33f))
                drawCircle(Brush.radialGradient(listOf(Color(0x662FC5D8), Color.Transparent), Offset(bx, H * 0.62f), W * 0.45f), W * 0.45f, Offset(bx, H * 0.62f), alpha = glow)
            }
            val a = art ?: return@scene
            // The window: from where it really is, it slides down to the middle while he is out.
            val spot = FriendSpot.at ?: Offset(W - 60f * dp1, H - 170f * dp1)
            val m = ez(gv * 1.4f - 0.35f); val sx = spot.x + (W / 2 - spot.x) * m; val sy = spot.y + (H * 0.93f - spot.y) * m
            val wr = 40f * dp1 * (1f - 0.34f * m); val wa = ez(gv * 3f)
            if (part == 0) drawCircle(Brush.linearGradient(if (june) listOf(Color(0xFFB03A86), Color(0xFF5A2A62), Color(0xFF1F8A9A)) else listOf(Color(0xFF7A67B4), Color(0xFFA5718F), Color(0xFFCF9A72)), Offset(sx - wr, sy - wr), Offset(sx + wr, sy + wr)), wr, Offset(sx, sy), alpha = wa)
            if (part == 0) { drawCircle(Color(0xD0A58BFF), wr + 7f * dp1 * glow, Offset(sx, sy), alpha = 0.35f * glow, style = Stroke(10f * dp1 * glow + 0.1f))
                drawCircle(Color.White, wr, Offset(sx, sy), alpha = wa, style = Stroke(3f * dp1)) }
            // His face: talking while the words come, blinking now and then.
            val talk = android.os.SystemClock.uptimeMillis() < sayAt + said.length * 52L
            if (!talk && t > blinkAt[0] + 0.13f) blinkAt[0] = t + 2f + (t * 7.3f % 3f)
            val face = if (talk) listOf("ah", "mbp", "eh", "oh", "fv", "eh")[((t * 1000f / 95f).toInt()) % 6] else if (t > blinkAt[0]) "blink" else if (step == Step.Result) "grin" else ""
            if (part == 1 && face != drawn[0]) { drawn[0] = face; bust.eraseColor(0); android.graphics.Canvas(bust).apply {
                drawBitmap(a.body.asAndroidBitmap(), null, android.graphics.Rect(0, 0, 320, 384), pic)
                a.parts[face]?.let { drawBitmap(it.asAndroidBitmap(), null, android.graphics.Rect(64, 54, 256, 269), pic) }
                drawRect(0f, 0f, 320f, 384f, fade); drawRect(0f, 0f, 320f, 384f, sides) }; bustImg.prepareToDraw() }
            val bw = W * 0.72f; val bh = bw * 1.2f; val cx = W / 2 + sin(t * 0.9f) * 3.5f * dp1; val cy = H * 0.29f + sin(t * 1.5f) * 3f * dp1
            val bot = cy + bh * 0.36f; val tail = ez(gv * 1.15f)
            // The tail: strands of light from his window to him.
            if (part == 0 && tail > 0.01f) for (k in 0 until (if (small) 4 else 7)) {
                val n = 22; val left = ArrayList<Offset>(); val right = ArrayList<Offset>()
                for (i in 0..n) { val u = i.toFloat() / n * min(1f, tail * 1.05f); val e = ez(u)
                    val px = sx + (cx - sx) * (1f - (1f - u).pow(1.7f)) + sin(u * 7f - t * 2.6f + k * 0.8f) * (13f * dp1 * sin(u * 3.14f)) + sin(u * 3f + t + k) * 4f * dp1 * u
                    val py = sy + (bot - sy) * e + cos(u * 5f + k * 2f + t) * 3f * dp1 * u
                    val w = (1.5f * dp1 + bw * 0.27f * u.pow(1.6f)) * (1f - k * 0.1f); left += Offset(px - w, py); right.add(0, Offset(px + w, py)) }
                val lv = tail * (1f - 0.75f * calm)
                val c = if (june) listOf(Color(1f, 0.67f, 0.59f, 0.2f * lv), Color(0.67f, 0.43f, 1f, 0.17f * lv), Color(0.86f, 0.31f, 0.47f, 0.16f * lv))
                    else listOf(Color(1f, 0.75f, 0.55f, 0.2f * lv), Color(0.59f, 0.47f, 1f, 0.17f * lv), Color(0.47f, 0.78f, 0.67f, 0.16f * lv))
                // Above the words only: the part from his window up to them goes clear (0.9.82 review).
                val wordsTop = H * 0.49f; val cut = if (sy - bot > 1f) ((sy - wordsTop) / (sy - bot)).coerceIn(0f, 0.85f) * calm else 0f
                val brush = Brush.linearGradient(0f to Color.Transparent, cut to Color.Transparent, (cut + 0.08f) to c[0], maxOf(cut + 0.09f, (cut + 1f) / 2f).coerceAtMost(0.98f) to c[1], 1f to c[2], start = Offset(sx, sy), end = Offset(cx, bot))
                // Soft edges: the same strand three times, narrower each time, so it is brightest in its middle.
                for (layer in 0..2) {
                    val f = 1f - layer * 0.33f
                    val p = Path().apply { left.indices.forEach { i -> val l = left[i]; val r = right[left.size - 1 - i]; val mx = (l.x + r.x) / 2f; val o = Offset(mx + (l.x - mx) * f, l.y); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
                        for (i in left.indices.reversed()) { val l = left[i]; val r = right[left.size - 1 - i]; val mx = (l.x + r.x) / 2f; lineTo(mx + (r.x - mx) * f, r.y) }; close() }
                    drawPath(p, brush, alpha = 0.45f, blendMode = BlendMode.Plus)
                }
            }
            // Him: every line of the picture leaves the window on its own, the top first.
            if (part == 0) return@scene
            if (gv > 0.985f) drawImage(bustImg, IntOffset.Zero, IntSize(320, 384), IntOffset((cx - bw / 2).toInt(), (cy - bh / 2).toInt()), IntSize(bw.toInt(), bh.toInt()), filterQuality = FilterQuality.Medium)
            else { val nSl = if (small) 48 else 96; val sh = 384 / nSl
                fun at(i: Int): FloatArray { val v = i.toFloat() / nSl; val u = ez(gv * 1.55f - v * 0.55f); val fy = cy - bh / 2 + v * bh; val k = 1f - (1f - u) * (1f - u)
                    return floatArrayOf(u, sx + (cx - sx) * k - sin(u * 3.14f) * 23f * dp1 * (1f - m), sy + (fy - sy) * u, bw * (0.05f + 0.95f * u.pow(1.5f)) * (1f + 0.05f * sin(v * 5f + t * 8f) * (1f - u) * 4f)) }
                var a0 = at(0)
                for (i in 0 until nSl) { val b0 = at(i + 1); if (a0[0] > 0.002f) { val hh = b0[2] - a0[2]
                    if (hh > 0f) drawImage(bustImg, IntOffset(0, i * sh), IntSize(320, sh), IntOffset((a0[1] - a0[3] / 2).toInt(), a0[2].toInt()), IntSize(a0[3].toInt().coerceAtLeast(1), (hh + 1f).toInt().coerceAtLeast(1)), alpha = min(1f, a0[0] * 2.4f), filterQuality = FilterQuality.Low) }
                    a0 = b0 }
            }
            // Sparks along the tail.
            if (!still) {
                if (sparks.size < (if (small) 30 else 60) && (t * 1000).toInt() % 3 == 0) { val u = (t * 13.7f) % 1f; sparks += floatArrayOf(sx + (cx - sx) * u + ((t * 31f) % 1f - 0.5f) * 30f * dp1 * u, sy + (bot - sy) * u, 1f, ((t * 17f) % 1f - 0.5f) * 18f, -14f - (t * 23f % 1f) * 36f, 0.8f + (t * 11f % 1f) * 2f) }
                val it = sparks.iterator(); while (it.hasNext()) { val p = it.next(); p[2] -= 0.016f * 0.55f; p[0] += p[3] * 0.016f * dp1; p[1] += p[4] * 0.016f * dp1; if (p[2] <= 0f) { it.remove(); continue }
                    val r = p[5] * 2f * dp1; drawCircle(Brush.radialGradient(listOf(Color(1f, 0.88f, 0.75f, p[2] * tail), Color(0.63f, 0.51f, 1f, 0f)), Offset(p[0], p[1]), r), r, Offset(p[0], p[1]), blendMode = BlendMode.Plus) }
            }
        }
        // ---------- posters flying around him: the back half behind him, the front half before him
        val ring = when (step) { Step.Result -> picks.drop(1).take(5); Step.Duel -> duel.drop(2); else -> films.take(12) }
        val rad by androidx.compose.animation.core.animateFloatAsState(if (showOptions && !going) 1f else 0f, surfSpring(0.6f), label = "ring")
        @Composable fun posters(front: Boolean) = ring.forEachIndexed { i, f ->
            AsyncImage(hiResArt(f.meta.poster ?: hdPoster(f.meta)), null, Modifier.size(92.dp, 132.dp).graphicsLayer {
                val an = ringA.floatValue + i / maxOf(3f, ring.size.toFloat()) * 2f * PI.toFloat(); val z = sin(an); val r = W * 0.47f * rad
                translationX = W / 2 + cos(an) * r - 46.dp.toPx(); translationY = H * 0.385f + z * 22.dp.toPx() * rad - 66.dp.toPx()
                val s = (0.44f + 0.24f * (z + 1f) / 2f) * (0.3f + 0.7f * rad); scaleX = s; scaleY = s; rotationZ = cos(an) * 7f
                alpha = if (rad < 0.05f || (z >= 0f) != front) 0f else 0.42f + 0.5f * (z + 1f) / 2f
            }.clip(RoundedCornerShape(18.dp)).background(Color(0x33FFFFFF)), contentScale = ContentScale.Crop)
        }
        Canvas(Modifier.fillMaxSize()) { scene(0) }
        posters(false)
        Canvas(Modifier.fillMaxSize()) { scene(1) }
        posters(true)
        // ---------- what he says, and the answers
        Column(Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(top = with(dens) { (H * 0.505f).toDp() }).padding(horizontal = 22.dp).graphicsLayer { alpha = if (going) 0f else 1f }, horizontalAlignment = Alignment.CenterHorizontally) {
            GenieWords(said, sayAt)
            Spacer(Modifier.height(18.dp))
            if (showOptions) androidx.compose.animation.AnimatedContent(step, transitionSpec = { (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) + androidx.compose.animation.slideInVertically(surfSpring(0.45f)) { it / 6 }) togetherWith androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)) using androidx.compose.animation.SizeTransform(clip = false) }, label = "genie") { s ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    when (s) {
                        Step.Hello -> if (films.isNotEmpty()) {
                            GenieBig("Ask me three things", true) { step = Step.Time; say("How much time do you have?") }
                            GenieBig("This or that") { duel = films.shuffled().take(6); round = 0; step = Step.Duel; say("Which one more?") }
                            GenieBig("Surprise me") { ringFast = true; step = Step.Spin; say("Tell me when.") }
                            if (remember { Extras.on(ctx, "pick") }) GenieBig("Pick together") { leave { PickTogether.open.value = true } }   // 0.9.85 (an extra)
                        }
                        Step.Time -> GenieOrbs(Times) { time = it; step = Step.Mood; say("What should it do to you?") }
                        Step.Mood -> GenieOrbs(Moods) { mood = it; step = Step.Who; say("Who's watching?") }
                        Step.Who -> GenieOrbs(Whos) { who = it; answer() }
                        Step.Duel -> if (duel.size >= 2) {
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { duel.take(2).forEachIndexed { i, f -> GeniePoster(f, 146.dp) {
                                val w = duel[i]; val lo = duel[1 - i]; duel = listOf(w) + duel.filter { it !== w && it !== lo }; round++
                                if (duel.size < 2) { val ws = w.genres.map { it.lowercase() }.toSet(); show(listOf(w) + films.filter { it !== w && it.genres.any { gn -> gn.lowercase() in ws } }, "It beat all the others.") }
                            } } }
                            Row(Modifier.padding(top = 11.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) { repeat(5) { k -> Box(Modifier.height(8.dp).width(if (k == round) 24.dp else 8.dp).clip(CircleShape).background(if (k == round) Color.White else Color(0x40FFFFFF))) } }
                        }
                        Step.Spin -> GenieBig("Stop!", true, tall = true) { ringFast = false; say("Hm..."); scope.launch { delay(950); show(films.shuffled(), "The ring chose it. I like it too.") } }
                        Step.Result -> picks.firstOrNull()?.let { f ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0x1FFFFFFF)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(28.dp)).padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                                GeniePoster(f, 104.dp, null)
                                Column(Modifier.padding(start = 16.dp)) {
                                    Text(f.meta.name, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    f.minutes?.takeIf { f.meta.type == "movie" }?.let { mn -> Text("${mn / 60} h ${mn % 60} min, ends at ${clockAfter(mn)}.", Modifier.padding(top = 6.dp), fontSize = 14.sp, color = Color(0xFFDED6EA), lineHeight = 18.sp) }
                                    if (f.meta.type == "series") Text("A series: one episode or a few.", Modifier.padding(top = 6.dp), fontSize = 14.sp, color = Color(0xFFDED6EA))
                                    Text(listOf(facts(f), why).filter { it.isNotBlank() }.joinToString(" "), Modifier.padding(top = 6.dp), fontSize = 14.sp, color = Color(0xFFDED6EA), lineHeight = 18.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Row(Modifier.fillMaxWidth().padding(top = 11.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                GenieBig("Play", true, Modifier.weight(1f)) { val mm = f.meta; leave { onPlay(mm) } }
                                GenieBig("Another", false, Modifier.weight(1f)) { if (picks.size > 1) { picks = picks.drop(1) + picks.first(); say("Then this one.") } }
                            }
                        }
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 16.dp, bottom = 24.dp).graphicsLayer { alpha = if (going) 0f else ez(g.value * 2f - 1f) }
            .clip(RoundedCornerShape(22.dp)).press(0.94f) { leave { Snack.show("See you tomorrow. Tap my window if you need me.") } }.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("Not now", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFD9D1E6))
        }
    }
}

/** His words, letter by letter. */
@Composable
private fun GenieWords(s: String, at: Long) {
    var shown by remember(s, at) { mutableIntStateOf(0) }
    LaunchedEffect(s, at) { while (shown < s.length) { delay(24); shown++ } }
    Text(s.take(shown), Modifier.fillMaxWidth().heightIn(min = 62.dp), fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center, lineHeight = 29.sp)
}

@Composable
private fun GenieBig(word: String, white: Boolean = false, modifier: Modifier = Modifier.fillMaxWidth(), tall: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(if (tall) 46.dp else 28.dp)
    Box(modifier.padding(bottom = 10.dp).height(if (tall) 92.dp else 62.dp).clip(shape).background(if (white) Color.White else Color(0x1FFFFFFF))
        .border(1.dp, Color(0x33FFFFFF), shape).press(0.94f, onClick), Alignment.Center) {
        Text(word, fontSize = if (tall) 26.sp else 18.sp, fontWeight = FontWeight.Bold, color = if (white) Color(0xFF17121F) else Color.White)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GenieOrbs(l: List<Pair<String, String>>, onPick: (String) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        l.forEach { (k, n) -> Box(Modifier.widthIn(min = 104.dp).height(74.dp).clip(RoundedCornerShape(37.dp)).background(Color(0x1FFFFFFF)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(37.dp)).press(0.94f) { onPick(k) }.padding(horizontal = 18.dp), Alignment.Center) {
            Text(n, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White) } }
    }
}

@Composable
private fun GeniePoster(f: GenieFilm, wide: Dp, onClick: (() -> Unit)?) {
    Box(Modifier.width(wide).aspectRatio(146f / 200f).clip(RoundedCornerShape(24.dp)).background(Color(0x33FFFFFF)).then(if (onClick != null) Modifier.press(0.95f, onClick) else Modifier)) {
        // The poster Home already showed comes at once (it is in memory); the sharper one goes over it when it is there.
        f.meta.poster?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        AsyncImage(hiResArt(f.meta.poster ?: hdPoster(f.meta)), f.meta.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (onClick != null) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color(0xCC000000))))
            Text(f.meta.name, Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 10.dp, bottom = 13.dp), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}
