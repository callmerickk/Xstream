package com.example.streamnest

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Aiden and June in their round window (0.9.80). The window is a hole in a solid wall with a thin edge.
 * Inside, the head can't leave the hole: it bumps into the edge. It gets out only where the whole head fits; then it is in
 * front of the wall, held by its neck. The shoulders are wider than the hole, so they never come out. An arm comes out of the
 * hole beside the head. All lengths are measured from the middle of the hole; [HOLE] is its radius.
 */

private const val HOLE = 57f
private const val HEAD = 43f
private const val NECK = 15f
/** From the middle of the head down to where the neck ends. */
private const val NL = 61f
/** One pixel of the pictures (400 wide). */
private const val PX = 175.4f / 400f

/** Their page is open: the small one rests. */
internal object FriendRest { val on = MutableStateFlow(false) }

private val WinFaces = listOf("grin", "blink", "kiss", "push", "wow", "ouch", "tired", "lkl", "lkr")
private class WinArt(val faces: Map<String, ImageBitmap>, val body: ImageBitmap, val hl: ImageBitmap, val hr: ImageBitmap, val arm: List<ImageBitmap>)

private fun loadWin(ctx: android.content.Context, june: Boolean): WinArt? = runCatching {
    val o = BitmapFactory.Options().apply { inScaled = false; inSampleSize = if (phoneIsSmall(ctx)) 2 else 1 }
    fun pic(id: Int) = BitmapFactory.decodeResource(ctx.resources, id, o).apply { prepareToDraw() }.asImageBitmap()
    val f = if (june) listOf(R.drawable.fw_j_grin, R.drawable.fw_j_blink, R.drawable.fw_j_kiss, R.drawable.fw_j_push, R.drawable.fw_j_wow, R.drawable.fw_j_ouch, R.drawable.fw_j_tired, R.drawable.fw_j_lkl, R.drawable.fw_j_lkr)
        else listOf(R.drawable.fw_a_grin, R.drawable.fw_a_blink, R.drawable.fw_a_kiss, R.drawable.fw_a_push, R.drawable.fw_a_wow, R.drawable.fw_a_ouch, R.drawable.fw_a_tired, R.drawable.fw_a_lkl, R.drawable.fw_a_lkr)
    WinArt(f.mapIndexed { i, r -> WinFaces[i] to pic(r) }.toMap(), pic(if (june) R.drawable.fw_j_body else R.drawable.fw_a_body), pic(if (june) R.drawable.fw_j_hl else R.drawable.fw_a_hl), pic(if (june) R.drawable.fw_j_hr else R.drawable.fw_a_hr),
        (if (june) listOf(R.drawable.fw_j_arm0, R.drawable.fw_j_arm1, R.drawable.fw_j_arm2) else listOf(R.drawable.fw_a_arm0, R.drawable.fw_a_arm1, R.drawable.fw_a_arm2)).map { pic(it) })
}.getOrNull()

internal class WinBit(val kind: Int, val x: Float, val y: Float, val a: Float, val size: Float, val wait: Float, val life: Float) { var t = 0f }

/** Everything that moves. Plain springs and hard stops, six small steps for each picture. */
internal class WinBody(val buzz: (Int) -> Unit) {
    var x = 0f; var y = 3f; var z = -1.5f; var a = 0f
    private var vx = 0f; private var vy = 0f; private var vz = 0f; private var va = 0f
    private var tx = 0f; private var ty = 3f; private var tz = -1f; private var ta = 0f; private var k = 90f; private var kz = 60f
    var grip = 0f; private var gv = 0f; private var gripTo = 0f
    /** How far the arm is out (0 … 1), and what it does. */
    var arm = 0f; private var av = 0f; var armTo = 0f; var wave = 0f; var bend = 0f; private var swing = 0f; private var last = 0f; var kissing = false
    var squash = 0f; private var sv = 0f; var side = 0f
    var face = "grin"; var time = 0f; var show = "grin"; private var blinkAt = 2f; private var bonkAt = -1f
    val bits = ArrayList<WinBit>()
    var held: Offset? = null
    private var hit: (() -> Unit)? = null
    private var queue = ArrayDeque<Pair<Float, () -> Unit>>(); private var wait = 2.2f; private var turn = 0
    val out get() = z > 0f
    fun size() = if (z <= 0f) 0.98f + 0.12f * z else 0.98f + 0.24f * z
    /** Nothing moves: the clock may rest. */
    val calm get() = !knock && held == null && queue.isEmpty() && bits.isEmpty() && !out && abs(vx) + abs(vy) < 1f && abs(vz) < 0.02f && abs(tx - x) + abs(ty - y) < 0.4f && arm < 0.01f && grip < 0.01f && abs(squash) < 0.02f
    fun tillNext() = min(wait, blinkAt - time)

    private fun to(x: Float, y: Float, z: Float, a: Float = 0f, k: Float = 90f, kz: Float = 60f) { tx = x; ty = y; tz = z; ta = a; this.k = k; this.kz = kz }
    private fun bonk(nx: Float, ny: Float, f: Float) {
        sv = -f * 9f; side = atan2(ny, nx)
        if (time - bonkAt < 0.26f) return; bonkAt = time
        if (f > 0.35f) { buzz((8 + f * 12).roundToInt()); for (i in 0 until 5) bits += WinBit(0, nx * 60f, ny * 60f, side + (i - 2) * 0.42f, 0.6f + f * 0.5f, 0f, 0.42f) }
    }
    private fun hearts() { val s = size(); for (i in 0 until 3) bits += WinBit(1, x - 8f, y + 18f * s, i.toFloat(), 1.2f - i * 0.22f, i * 0.13f, 1.9f) }
    private fun zz() { for (i in 0 until 3) bits += WinBit(2, x + 14f, y - 30f, i.toFloat(), 1f, i * 0.48f, 1.5f) }

    fun step(d: Float) {
        val s = size(); val h = held; var kx = k; var cx = 2 * 0.62f * sqrt(k); val gx = h?.x ?: tx; val gy = h?.y ?: ty
        if (h != null) { kx = 260f; cx = 20f }
        vx += ((gx - x) * kx - vx * cx) * d; vy += ((gy - y) * kx - vy * cx) * d; vz += ((tz - z) * kz - vz * 1.4f * sqrt(kz)) * d
        va += ((ta + (vx * 0.02f).coerceIn(-6f, 6f) - a) * 120f - va * 14f) * d
        x += vx * d; y += vy * d; a += va * d
        val z0 = z; var z1 = z + vz * d; val far = hypot(x, y).coerceAtLeast(0.001f); val nx = x / far; val ny = y / far
        // Through the wall: only when the whole head fits into the hole.
        if (z0 <= 0f && z1 > 0f && far + HEAD * 0.98f > HOLE) { val f = (vz / 7f).coerceIn(0.3f, 1f); z1 = -0.03f; vz = -vz * 0.55f; vx -= nx * 120f * f; vy -= ny * 120f * f; bonk(nx, ny, f); hit?.invoke() }
        if (z0 > 0f && z1 <= 0f && far + HEAD * 0.98f > HOLE) { z1 = 0.03f; vz = 0f; x *= 0.9f; y *= 0.9f }
        // The shoulders touch the back of the wall.
        if (z1 > 1f) { if (vz > 1.2f) { side = PI.toFloat() / 2; sv = -min(7f, vz) * 0.6f; buzz(8) }; z1 = 1f; vz = -vz * 0.3f }
        z = z1
        if (z <= 0f) {
            val most = HOLE - HEAD * s
            if (far > most) { x = nx * most; y = ny * most; val v = vx * nx + vy * ny; if (v > 0) { vx -= 1.45f * v * nx; vy -= 1.45f * v * ny; if (v > 60f) bonk(nx, ny, (v / 420f).coerceIn(0f, 1f)) } }
        } else {   // out: the neck still stands in the hole
            val r = a * 0.01745f; val px = x - sin(r) * NL * s; val py = y + cos(r) * NL * s; val m = hypot(px, py); val most = HOLE - NECK * 0.5f
            if (m > most) { val ux = px / m; val uy = py / m; x -= ux * (m - most); y -= uy * (m - most); val v = vx * ux + vy * uy; if (v > 0) { vx -= 1.3f * v * ux; vy -= 1.3f * v * uy; if (v > 150f) bonk(ux, uy, 0.3f) } }
        }
        sv += (-620f * squash - 20f * sv) * d; squash += sv * d
        gv += ((gripTo - grip) * 420f - gv * 26f) * d; grip += gv * d
        av += (((if (out) armTo else 0f) - arm) * 130f - av * 17f) * d; arm = (arm + av * d).coerceIn(0f, 1.15f)
        // The forearm swings from the elbow; the wrist comes a little later.
        swing += (((if (armTo > 0f && !kissing) sin(time * 9.4f) else 0f)) - swing) * (1f - kotlin.math.exp(-14f * d)); wave = swing
        val speed = (swing - last) / d; last = swing; bend += ((-speed * 0.12f).coerceIn(-1f, 1f) - bend) * (1f - kotlin.math.exp(-16f * d))
    }

    private val through: List<Pair<Float, () -> Unit>> = listOf(0f to { face = "lkl"; to(0f, 2f, -0.7f) }, 0.45f to { face = "lkr" }, 0.45f to { face = "wow"; to(0f, 0f, -0.5f) },
        0.4f to { face = "push"; gripTo = 1f; to(0f, 0f, 1f, 0f, 140f, 46f) }, 0.75f to { face = "wow"; to(2f, -34f, 1f, 3f) })
    private val home: List<Pair<Float, () -> Unit>> = listOf(0.2f to { armTo = 0f; kissing = false; face = "grin"; to(0f, 0f, 1f, 0f, 200f) }, 0.35f to { to(0f, 0f, -1f, 0f, 200f, 44f) }, 0.4f to { gripTo = 0f; to(0f, 3f, -1f) }, 1f to {})
    private val acts: List<List<Pair<Float, () -> Unit>>> = listOf(
        through + listOf<Pair<Float, () -> Unit>>(0.4f to { face = "grin"; to(20f, -32f, 0.8f, 11f); armTo = 1f }, 2.6f to { armTo = 0f }, 0.35f to {}) + home,
        listOf<Pair<Float, () -> Unit>>(0f to { face = "grin"; gripTo = 1f; to(0f, 3f, -1f) }, 0.5f to { face = "push"; to(19f, -9f, -0.9f, 8f) },
            0.45f to { to(19f, -9f, 1f, 8f, 120f, 120f); hit = { face = "ouch"; hit = null; to(-2f, 6f, -1.1f) } }, 1.35f to { face = "tired" }, 0.7f to { face = "push"; to(-20f, -6f, -0.9f, -9f) },
            0.4f to { to(-20f, -6f, 1f, -9f, 120f, 150f); hit = { face = "ouch"; hit = null; to(3f, 7f, -1.2f) } }, 1.4f to { face = "tired" }, 0.7f to {}) + through +
            listOf<Pair<Float, () -> Unit>>(0.7f to { face = "push"; to(0f, -30f, 2.6f, 0f, 90f, 130f) }, 0.4f to { to(0f, -33f, 0.5f) }, 0.35f to { to(4f, -30f, 2.8f, 5f, 90f, 150f) }, 0.4f to { to(0f, -33f, 0.5f) },
                0.35f to { to(-4f, -30f, 3f, -5f, 90f, 170f) }, 0.5f to { face = "tired"; to(0f, -31f, 0.7f) }, 1f to { face = "grin"; to(12f, -33f, 0.9f, 9f) }) + home,
        through + listOf<Pair<Float, () -> Unit>>(0.4f to { to(12f, -33f, 0.85f, 6f); kissing = true; armTo = 1f }, 0.35f to { face = "kiss" }, 0.7f to { face = "grin"; kissing = false; to(14f, -34f, 0.95f, 3f); hearts() }, 1.3f to { armTo = 0f }, 0.35f to {}) + home,
        through + listOf<Pair<Float, () -> Unit>>(0.3f to { face = "lkl"; to(-34f, -26f, 0.9f, -20f) }, 1f to { face = "lkr"; to(34f, -26f, 0.9f, 20f) }, 1f to { face = "grin"; to(0f, -34f, 0.9f) }) + home,
        listOf(0f to { face = "blink"; to(9f, 14f, -1.1f, 17f, 30f); zz() }, 1.5f to { to(16f, 18f, -1.1f, 26f, 24f) }, 1.1f to { to(60f, 8f, -0.8f, 20f, 300f) }, 0.22f to { face = "ouch"; to(0f, 3f, -1f) }, 0.8f to { face = "wow" }, 0.7f to { face = "grin" }, 0.6f to {}))

    // Without the bar he is small and quiet: only his face moves, inside the window.
    private val small: List<List<Pair<Float, () -> Unit>>> = listOf(
        listOf(0f to { face = "lkl"; to(-5f, 3f, -1f, -4f) }, 1.4f to { face = "lkr"; to(5f, 3f, -1f, 4f) }, 1.3f to { face = "grin"; to(0f, 3f, -1f) }, 0.5f to {}),
        listOf(0f to { face = "kiss"; to(0f, 4f, -0.7f, 3f) }, 0.9f to { face = "grin"; to(0f, 3f, -1f) }, 0.5f to {}),
        listOf(0f to { face = "lkr"; to(4f, 2f, -0.8f, 6f) }, 1.1f to { face = "wow"; to(0f, 1f, -0.5f) }, 0.9f to { face = "grin"; to(0f, 3f, -1f) }, 0.5f to {}),
        listOf(0f to { face = "tired"; to(5f, 9f, -1f, 9f, 30f) }, 1.2f to { face = "blink"; to(8f, 12f, -1.1f, 15f, 24f) }, 2.2f to { face = "wow"; to(0f, 3f, -1f) }, 0.6f to { face = "grin" }, 0.5f to {}))
    /** You can't choose: he knocks on the glass from inside. */
    private val knocks: List<Pair<Float, () -> Unit>> = listOf(0f to { face = "push"; to(13f, -7f, -0.6f, 6f) }, 0.3f to { to(14f, -8f, 1f, 6f, 120f, 130f); hit = { hit = null; to(8f, -3f, -0.7f, 3f) } }, 0.42f to { to(14f, -8f, 1f, 6f, 120f, 130f); hit = { hit = null; face = "wow"; to(0f, 2f, -0.8f) } }, 0.7f to { face = "grin" }, 0.6f to {})
    var knock = false
        set(v) { if (field == v) return; field = v; if (v && !out) { queue = ArrayDeque(knocks); wait = 0f } }
    /** The bar went away (true) or came back (false: he wants out at once). */
    var quiet = false; private set
    private var eager = 0
    fun hush(on: Boolean) {
        if (quiet == on) return; quiet = on; hit = null; armTo = 0f; kissing = false; gripTo = 0f
        if (on) { queue = if (out) ArrayDeque(home) else ArrayDeque(); if (!out) { face = "grin"; to(0f, 3f, -1f) }; wait = if (out) 0f else 2f }
        else { queue = ArrayDeque(acts[listOf(0, 2, 1)[eager++ % 3]]); wait = 0.5f }
    }

    /** Time that passed without drawing. */
    fun rest(d: Float) { time += d; wait -= d }
    fun play(i: Int) { queue = ArrayDeque(acts[i]); wait = 0f; hit = null; armTo = 0f; kissing = false }
    fun drop(v: Offset) { vx = v.x.coerceIn(-900f, 900f); vy = v.y.coerceIn(-900f, 900f); held = null; face = "grin"; armTo = 0f; kissing = false; to(0f, if (out) -32f else 3f, if (out) 0.9f else -1f); queue = if (out) ArrayDeque(home) else ArrayDeque(); wait = 1f }
    fun grab() { held = Offset(x, y); face = "wow"; armTo = 0f; hit = null }

    fun frame(d: Float) {
        time += d
        if (held == null) {
            wait -= d
            if (wait <= 0f) {
                if (queue.isEmpty()) { queue = ArrayDeque(if (knock) knocks else if (quiet) small[turn++ % small.size] else acts[turn++ % acts.size]) }
                queue.removeFirst().second(); wait = if (queue.isEmpty()) { face = "grin"; gripTo = 0f; armTo = 0f; if (knock) 1.1f else if (quiet) 3.6f else 9f } else queue.first().first
            }
        }
        repeat(6) { step(d / 6f) }
        val i = bits.iterator(); while (i.hasNext()) { val b = i.next(); b.t += d; if (b.t > b.wait + b.life) i.remove() }
        show = face; if (face == "grin" && time > blinkAt) { show = "blink"; if (time > blinkAt + 0.13f) blinkAt = time + 2f + Math.random().toFloat() * 2.5f }
    }
}

private fun DrawScope.picture(i: ImageBitmap, wide: Float, px: Float, py: Float, alpha: Float = 1f) {
    // [px], [py]: the point of the picture (0 … 1) that lies on the origin.
    val h = wide * i.height / i.width
    translate(-px * wide, -py * h) { drawImage(i, dstOffset = IntOffset.Zero, dstSize = IntSize(wide.roundToInt(), h.roundToInt()), alpha = alpha, filterQuality = FilterQuality.Medium) }
}

private fun DrawScope.heart(c: Offset, r: Float, alpha: Float) {
    val p = Path().apply { moveTo(c.x, c.y + r); cubicTo(c.x - r * 1.9f, c.y - r * 0.2f, c.x - r * 0.95f, c.y - r * 1.35f, c.x, c.y - r * 0.45f); cubicTo(c.x + r * 0.95f, c.y - r * 1.35f, c.x + r * 1.9f, c.y - r * 0.2f, c.x, c.y + r); close() }
    drawPath(p, Color(0xFFFF3D55), alpha)
}

/** The round window on Home. A tap opens their page; a finger can push the head around. */
@Composable
internal fun FriendWindow(modifier: Modifier = Modifier, hide: androidx.compose.runtime.State<Float>? = null, onClick: () -> Unit) {
    val ctx = LocalContext.current; val texts = Public.vm?.texts?.collectAsStateWithLifecycle()?.value; val june = Friend.june(texts)
    val art by produceState<WinArt?>(null, june) { value = null; value = withContext(Dispatchers.Default) { loadWin(ctx, june) } }
    val still = remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val small = remember { phoneIsSmall(ctx) }
    val vib = remember { runCatching { ctx.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator }.getOrNull() }
    val touched = remember { mutableStateOf(false) }
    // It only buzzes when your own finger pushes the head against the edge.
    val body = remember(june) { WinBody { ms -> if (touched.value) runCatching { if (android.os.Build.VERSION.SDK_INT >= 26) vib?.vibrate(android.os.VibrationEffect.createOneShot(ms.toLong(), 90)) } } }; SurfTest.win = body
    val tick = remember { mutableIntStateOf(0) }
    val go by rememberUpdatedState(onClick)
    val life = LocalLifecycleOwner.current
    val knock by Genie.knock.collectAsStateWithLifecycle(); val gone by Genie.open.collectAsStateWithLifecycle()
    LaunchedEffect(body, knock) { body.knock = knock }
    LaunchedEffect(body, hide) { if (hide != null) androidx.compose.runtime.snapshotFlow { hide.value > 0.5f }.collect { body.hush(it) } }
    LaunchedEffect(body, art != null) {
        if (art == null || still) return@LaunchedEffect
        life.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L; var n = 0
            while (true) {
                if (FriendRest.on.value) { FriendRest.on.first { !it }; last = 0L }
                // Nothing moves: no drawing until the next blink.
                if (body.calm && body.show != "blink") { val ms = (body.tillNext() * 1000).toLong().coerceIn(0L, 400L); if (ms > 40) { kotlinx.coroutines.withTimeoutOrNull(ms) { androidx.compose.runtime.snapshotFlow { touched.value || (hide != null && (hide.value > 0.5f) != body.quiet) || body.knock }.first { it } }; body.rest(ms / 1000f); last = 0L } }
                withFrameNanos { t -> n++; if (small && n % 2 == 1) return@withFrameNanos; val d = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceIn(0f, 0.034f); last = t; if (!SurfTest.freeze) body.frame(d); tick.intValue++ }
            }
        }
    }
    val mine = remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null, androidx.compose.runtime.neverEqualPolicy()) }
    // Asked when it is needed: the window moves and shrinks with the bar.
    androidx.compose.runtime.DisposableEffect(Unit) { val f: () -> Unit = { mine.value?.takeIf { it.isAttached }?.let { FriendSpot.at = it.localToRoot(Offset(it.size.width / 2f, it.size.height / 2f)) } }; FriendSpot.look = f; onDispose { if (FriendSpot.look === f) FriendSpot.look = {} } }
    Box(modifier.size(if (SurfWide.size() > 0) 150.dp else 118.dp).graphicsLayer { alpha = if (gone) 0f else 1f }.onGloballyPositioned { mine.value = it }
        .semantics { contentDescription = "Talk to ${if (june) "June" else "Aiden"}"; onClick { FriendSpot.look(); go(); true } }
        .pointerInput(Unit) { detectTapGestures { FriendSpot.look(); go() } }
        .pointerInput(body) {
            val u = size.width / 138f; var v = Offset.Zero; var at = Offset.Zero; var from = Offset.Zero; var when0 = 0L
            fun end() { body.drop(v * 0.6f); touched.value = false }
            detectDragGestures(onDragStart = { at = Offset.Zero; from = Offset(body.x, body.y); v = Offset.Zero; when0 = 0L; touched.value = true; body.grab() }, onDragEnd = { end() }, onDragCancel = { end() }) { c, by ->
                c.consume(); at += by / u; val dt = (c.uptimeMillis - when0).coerceIn(1L, 60L); if (when0 != 0L) v = v * 0.6f + (by / u) * (1000f / dt) * 0.4f; when0 = c.uptimeMillis
                body.held = Offset((from.x + at.x * 0.9f).coerceIn(-130f, 130f), (from.y + at.y * 0.9f).coerceIn(-130f, 130f))
            }
        }) {
        val hole = remember { Path() }
        Canvas(Modifier.fillMaxSize()) {
            tick.intValue
            val u = size.width / 138f; val pic = art
            withTransform({ translate(size.width / 2, size.height / 2); scale(u, u, Offset.Zero) }) {
                drawCircle(Brush.radialGradient(0.80f to Color(0x8A000000), 1f to Color.Transparent, center = Offset(0f, 8f), radius = 72f), 72f, Offset(0f, 8f))
                if (body.knock) { val p = 0.5f + 0.5f * sin(body.time * 5.5f); drawCircle(Brush.radialGradient(0.62f to Color(0xFFA58BFF).copy(alpha = 0.55f + 0.35f * p), 1f to Color.Transparent, center = Offset.Zero, radius = 92f), 92f, Offset.Zero) }
                hole.rewind(); hole.addOval(Rect(Offset.Zero, HOLE + 1f))
                val s = body.size(); val br = sin(body.time * 2f) * 0.8f; val out = body.out; val r = body.a * 0.01745f
                val nx = body.x - sin(r) * NL * s; val ny = body.y + br + cos(r) * NL * s
                val q1 = (1f + body.squash * 0.045f).coerceIn(0.72f, 1.2f); val q2 = 1f + (1f - q1) * 0.5f; val turn = body.side * 57.3f
                // [cut]: only down to the chin. June's long hair stays in the hole, it never hangs over the wall.
                fun head(p: WinArt, cut: Boolean = false) = withTransform({ translate(body.x, body.y + br); rotate(turn, Offset.Zero); scale(q1, q2, Offset.Zero); rotate(-turn, Offset.Zero); rotate(body.a, Offset.Zero); scale(s, s, Offset.Zero); if (cut) clipRect(-200f, -200f, 200f, 34.6f) }) { picture(p.faces.getValue(body.show), 400f * PX, 0.5f, 58f / 210.5f) }
                clipPath(hole) {
                    drawRect(if (june) Brush.linearGradient(listOf(Color(0xFFB03A86), Color(0xFF5C2A66), Color(0xFF1F8294)), Offset(-40f, -50f), Offset(40f, 50f)) else Brush.linearGradient(listOf(Color(0xFF7A67B4), Color(0xFFA5718F), Color(0xFFCF9A72)), Offset(-40f, -50f), Offset(40f, 50f)), Offset(-60f, -60f), androidx.compose.ui.geometry.Size(120f, 120f))
                    if (pic != null) {
                        withTransform({ translate(nx * (if (out) 1f else 0.92f), ny); rotate(body.a * 0.4f, Offset.Zero); val b = min(s, 0.93f); scale(b, b, Offset.Zero) }) { picture(pic.body, 400f * PX, 0.5f, 119f / 210.5f) }
                        if (!out) head(pic)
                    }
                    // The hole is deeper than the wall.
                    drawCircle(Brush.radialGradient(0.78f to Color.Transparent, 1f to Color(0x6B000000), center = Offset(0f, 5f), radius = HOLE + 4f), HOLE + 4f, Offset.Zero)
                }
                drawCircle(Color.White, HOLE + 1f, Offset.Zero, 0.86f, Stroke(2.4f))
                if (pic != null) {
                    // The arm comes from inside the window, in front of him: the elbow stays behind the lower edge, the hand reaches over it.
                    fun arm(p: WinArt) { if (body.arm < 0.02f) return
                        val i = p.arm[if (body.bend < -0.4f) 0 else if (body.bend > 0.4f) 2 else 1]; val long = ARM_W * i.height / i.width
                        val k = if (body.kissing) body.arm * 0.6f else body.arm; val an = if (body.kissing) 9f else -42f + body.wave * 13f
                        fun one(over: Boolean) = withTransform({ translate(if (body.kissing) 0f else -2f, if (body.kissing) 62f else 64f); rotate(an, Offset.Zero); if (over) clipRect(-90f, -300f, 90f, -62f) }) { translate(0f, long * (1f - k)) { picture(i, ARM_W, 0.5f, 1f) } }
                        clipPath(hole) { one(false) }; one(true)
                    }
                    if (out) { if (june) { clipPath(hole) { head(pic) }; head(pic, cut = true) } else head(pic) }
                    arm(pic)
                    val g = body.grip.coerceIn(0f, 1.15f)
                    // The hands come from inside, over the edge: wrists in the hole, fingers on the wall.
                    if (g > 0.01f) for (left in listOf(true, false)) { val f = if (left) g * (1f - body.arm).coerceIn(0f, 1f) else g; if (f < 0.02f) continue; val e = if (left) -1f else 1f
                        withTransform({ translate(e * (43f - 20f * (1f - f)), 40f + 8f * (1f - f)); rotate(-e * 8f, Offset.Zero); val z = 0.8f + 0.2f * f; scale(z, z, Offset.Zero) }) { picture(if (left) pic.hl else pic.hr, 46f, 0.5f, 0.5f, (f * 2.4f).coerceIn(0f, 1f)) } }
                }
                for (b in body.bits) { val t = ((b.t - b.wait) / b.life).coerceIn(0f, 1f); if (b.t < b.wait) continue
                    when (b.kind) {
                        0 -> { val l = 13f * b.size * (if (t < 0.4f) t / 0.4f else 1f - (t - 0.4f) / 0.6f); val c = Offset(b.x + cos(b.a) * 26f * t, b.y + sin(b.a) * 26f * t); drawLine(Color(0xFFFFD86B), c, Offset(c.x + cos(b.a) * l, c.y + sin(b.a) * l), 3.6f, StrokeCap.Round, alpha = (1.6f - 1.6f * t).coerceIn(0f, 1f)) }
                        1 -> { val e = 1f - (1f - t) * (1f - t); heart(Offset(b.x + (-46f - b.a * 24f) * e, b.y - 172f * e), 13f * b.size * min(1f, t * 5f), if (t > 0.6f) (1f - t) / 0.4f else 1f) }
                        else -> { val c = Offset(b.x + 26f * t + b.a * 5f, b.y - 74f * t); val z = 4f + 4f * t; val w = 2.6f; val al = if (t < 0.25f) t * 4f else (1f - t) * 1.33f
                            drawLine(Color.White, c + Offset(-z, -z), c + Offset(z, -z), w, StrokeCap.Round, alpha = al); drawLine(Color.White, c + Offset(z, -z), c + Offset(-z, z), w, StrokeCap.Round, alpha = al); drawLine(Color.White, c + Offset(-z, z), c + Offset(z, z), w, StrokeCap.Round, alpha = al) }
                    }
                }
            }
        }
    }
}
private const val ARM_W = 48f
