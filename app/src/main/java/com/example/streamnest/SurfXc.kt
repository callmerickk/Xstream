package com.example.streamnest

import android.content.Context
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import com.example.streamnest.xconnect.XcChat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * 0.9.76: Xconnect in Surf UI. Every friend has a light of their own, taken from their picture: it fills their chat, your
 * bubbles in it, their call. This file is what all its pages share; every other theme never comes here ([XcSurf.look]).
 */
object XcSurf {
    private val Ruby = Color(0xFFC4283A)
    val Night = Color(0xFF0A080B)
    val lights = listOf(Ruby, Color(0xFFE08A2E), Color(0xFFB59A1F), Color(0xFF3F9A5A), Color(0xFF2F9F98), Color(0xFF2F73C9), Color(0xFF7A62D9), Color(0xFFE4577F))
    private var sp: SharedPreferences? = null
    /** Surf UI is the theme. Kept on the phone, so a call or the private space, opened on their own, know it too. */
    var look by mutableStateOf(false); private set
    /** The colour you picked for your own Xconnect. */
    var mine by mutableStateOf(Ruby); private set

    fun init(ctx: Context) {
        if (sp != null) return
        val p = ctx.applicationContext.getSharedPreferences("xcSurf", Context.MODE_PRIVATE); sp = p
        look = Feature.surf && !BuildConfig.IS_TV && (p.getBoolean("on", false) || (Surf.EVERYONE && !p.getBoolean("s77", false)))   // 0.9.77: Surf UI is everyone's theme until they pick another
        mine = Color(p.getInt("light", Ruby.toArgb()))
    }
    fun set(ctx: Context, on: Boolean) { init(ctx); if (look != on || sp?.getBoolean("s77", false) != true) { look = on; sp?.edit()?.putBoolean("on", on)?.putBoolean("s77", true)?.apply() } }
    fun light(ctx: Context, c: Color) { init(ctx); mine = c; sp?.edit()?.putInt("light", c.toArgb())?.apply() }

    /** The same colour, dark enough for white words on it. */
    fun deep(c: Color, value: Float = 0.68f): Color {
        val h = FloatArray(3); android.graphics.Color.colorToHSV(c.toArgb(), h)
        var v = value; var out: Color
        do { out = Color.hsv(h[0], h[1].coerceIn(0.45f, 0.78f), v); v -= 0.04f } while (v > 0.2f && 1.05f / (out.luminance() + 0.05f) < 4.6f)
        return out
    }
    fun rich(c: Color): Color { val h = FloatArray(3); android.graphics.Color.colorToHSV(c.toArgb(), h); return Color.hsv(h[0], h[1].coerceIn(0.58f, 0.8f), h[2].coerceIn(0.66f, 0.84f)) }
}

/** The light of a person or a group. */
/** 0.9.83 (C10): your bubbles' colour in one chat. Nothing chosen = they follow the chat picture, as before. */
object XcBubble {
    val colours = listOf(0xFF8A3D4CL, 0xFF7A4FB0L, 0xFF2F6FB5L, 0xFF1F7F78L, 0xFFB0612AL, 0xFF4A4450L)
    val changed = kotlinx.coroutines.flow.MutableStateFlow(0)
    private fun p(ctx: Context) = ctx.getSharedPreferences("xc-bubble", Context.MODE_PRIVATE)
    fun of(ctx: Context, chat: String): Long? = p(ctx).getLong(chat, 0L).takeIf { it != 0L }
    fun set(ctx: Context, chat: String, c: Long?) { p(ctx).edit().apply { if (c == null) remove(chat) else putLong(chat, c) }.apply(); changed.value++ }
    /** The colour your bubbles take in this chat. */
    @Composable fun light(chat: XcChat, picture: Color): Color {
        val ctx = LocalContext.current; val n by changed.collectAsState()
        val own = remember(chat.id, n) { of(ctx, chat.id) }
        val c by animateColorAsState(own?.let { Color(it) } ?: picture, androidx.compose.animation.core.spring(stiffness = 300f), label = "bubble")
        return c
    }
}

object XcLights {
    private val found = mutableStateMapOf<String, Color>()
    private val seen = java.util.concurrent.ConcurrentHashMap<String, Long>()

    @Composable
    fun of(uid: String, colour: Long): Color {
        val ctx = LocalContext.current
        val n by XcFaces.changed.collectAsState()
        LaunchedEffect(uid, n) {
            if (uid.isBlank()) return@LaunchedEffect
            val f = XcFaces.of(ctx, uid) ?: run { found.remove(uid); return@LaunchedEffect }
            if (seen[uid] == f.lastModified() && uid in found) return@LaunchedEffect
            val c = withContext(Dispatchers.IO) { runCatching { pick(f) }.getOrNull() } ?: return@LaunchedEffect
            seen[uid] = f.lastModified(); found[uid] = c
        }
        return found[uid] ?: XcSurf.rich(Color(colour))
    }
    @Composable fun of(c: XcChat): Color = of(if (c.group) "" else c.peer, c.color)

    /** The strongest colour of a picture; skin counts for less, or every face would be orange. */
    private fun pick(f: File): Color? {
        val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 4 }) ?: return null
        val sum = FloatArray(24); val sat = FloatArray(24); val h = FloatArray(3)
        val sx = (b.width / 28).coerceAtLeast(1); val sy = (b.height / 28).coerceAtLeast(1)
        for (y in 0 until b.height step sy) for (x in 0 until b.width step sx) {
            android.graphics.Color.colorToHSV(b.getPixel(x, y), h)
            if (h[1] < 0.18f || h[2] < 0.16f) continue
            val w = h[1] * h[2] * if (h[0] in 8f..42f && h[1] < 0.68f) 0.3f else 1f
            val i = (h[0] / 15f).toInt().coerceIn(0, 23); sum[i] += w; sat[i] += w * h[1]
        }
        b.recycle()
        val i = sum.indices.maxByOrNull { sum[it] } ?: return null
        if (sum[i] < 6f) return null
        return XcSurf.rich(Color.hsv(i * 15f + 7.5f, (sat[i] / sum[i]).coerceIn(0.58f, 0.8f), 0.8f))
    }
}

/** A page's light: two soft glows that glide in once. [live]: they drift slowly (a call). Moving them never draws them again. */
@Composable
internal fun XcLight(colour: Color, modifier: Modifier = Modifier, strength: Float = 1f, live: Boolean = false) {
    val c by animateColorAsState(colour, tween(700), label = "xcLight")
    val come = remember { Animatable(0f) }
    LaunchedEffect(Unit) { come.animateTo(1f, surfSpring(1.1f, 0.85f)) }
    val drift = if (live) rememberInfiniteTransition(label = "drift").animateFloat(0f, 1f, infiniteRepeatable(tween(9_000), RepeatMode.Reverse), label = "d") else null
    Box(modifier.fillMaxSize().background(XcSurf.Night).clip(androidx.compose.ui.graphics.RectangleShape)) {
        Box(Modifier.fillMaxSize().graphicsLayer { val d = drift?.value ?: 0f; translationX = 70.dp.toPx() * d; translationY = (come.value - 1f) * 120.dp.toPx() + 40.dp.toPx() * d; alpha = strength.coerceIn(0f, 1f) }
            .drawBehind { drawRect(Brush.radialGradient(0f to c.copy(alpha = 0.60f), 0.5f to c.copy(alpha = 0.24f), 1f to Color.Transparent, center = Offset(size.width * 0.12f, size.height * 0.05f), radius = size.width * 1.05f), Offset(-size.width, -size.height), size * 3f) })
        Box(Modifier.fillMaxSize().graphicsLayer { val d = drift?.value ?: 0f; translationX = -80.dp.toPx() * d; translationY = (1f - come.value) * 140.dp.toPx() - 60.dp.toPx() * d; alpha = strength.coerceIn(0f, 1f) }
            .drawBehind { drawRect(Brush.radialGradient(0f to c.copy(alpha = 0.32f), 0.55f to c.copy(alpha = 0.11f), 1f to Color.Transparent, center = Offset(size.width * 0.96f, size.height * 0.74f), radius = size.width * 0.95f), Offset(-size.width, -size.height), size * 3f) })
    }
}

/** The dark glass of Xconnect's floating pieces. */
internal fun Modifier.xcGlass(shape: Shape = CircleShape, base: Color = Color(0xE61D161B)): Modifier =
    clip(shape).background(base).border(1.dp, Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color(0x14FFFFFF))), shape)

@Composable
internal fun XcGlassIcon(icon: ImageVector, desc: String, modifier: Modifier = Modifier, wide: Dp = 46.dp, onClick: () -> Unit) {
    Box(modifier.size(wide).xcPress(onClick).xcGlass(), Alignment.Center) { Icon(icon, desc, Modifier.size(22.dp), tint = Color.White) }
}

// ───────────── a chat opens out of its row and goes back into it ─────────────

/** What the finger tapped: the row and its picture, in the window's pixels. */
internal object XcFly {
    class Who(val name: String, val color: Color, val uid: String)
    private class Spot(val row: LayoutCoordinates, val face: LayoutCoordinates?)
    private val spots = HashMap<String, Spot>()
    private val rows = HashMap<String, LayoutCoordinates>(); private val faces = HashMap<String, LayoutCoordinates>()
    var x: Animatable<Float, AnimationVector1D>? = null
    var row by mutableStateOf<Rect?>(null); private set
    var face by mutableStateOf<Rect?>(null); private set
    var to by mutableStateOf<Rect?>(null)
    var who by mutableStateOf<Who?>(null); private set
    fun rowAt(k: String, c: LayoutCoordinates) { rows[k] = c }
    fun faceAt(k: String, c: LayoutCoordinates) { faces[k] = c }
    fun forget(k: String) { rows.remove(k); faces.remove(k) }
    private fun rect(c: LayoutCoordinates?): Rect? = c?.takeIf { it.isAttached }?.let { val p = it.positionInRoot(); val s = it.size.toSize(); Rect(p, Size(s.width, s.height)) }?.takeIf { it.width > 1f }
    fun take(k: String, w: Who) { row = rect(rows[k]); face = rect(faces[k]); who = if (face != null) w else null }
    /** On the way back the list lies a little smaller behind the page ([z]): where the row is at full size. Gone from view = the middle. */
    fun back(id: String, z: Float, wide: Float, high: Float) {
        fun full(r: Rect?): Rect? = r?.let { val c = Offset(wide / 2, high / 2); Rect(c + (it.topLeft - c) / z, c + (it.bottomRight - c) / z) }
        val r = full(rect(rows[id])); val f = full(rect(faces[id]))
        if (r != null && r.top > 60f && r.bottom < high - 40f) { row = r; if (f != null) face = f else who = null }
        else { row = null; who = null }
    }
    fun clear() { row = null; face = null; who = null }
}

/** Between the row ([from]) at 1 and the whole page at 0. */
internal class XcGrow(private val from: Rect?, private val v: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = from ?: Rect(size.width * 0.18f, size.height * 0.36f, size.width * 0.82f, size.height * 0.58f)
        val round = with(density) { lerp(30.dp.toPx(), 28.dp.toPx(), v) } * (v * 6f).coerceIn(0f, 1f)
        return Outline.Rounded(RoundRect(r.left * v, r.top * v, lerp(size.width, r.right, v), lerp(size.height, r.bottom, v), CornerRadius(round)))
    }
}
/** How far a page that is on its way moves sideways with the finger; 0 at both ends. */
internal fun xcSway(v: Float, wide: Float) = v * (1f - v) * wide * 0.7f

/** The friend's picture on its way from the row into the name bar (or back). */
@Composable
internal fun BoxScope.XcFlying() {
    val x = XcFly.x ?: return
    val w = XcFly.who ?: return
    val on by remember(x) { derivedStateOf { x.value > 0.002f && x.value < 0.998f } }
    if (!on) return
    var origin by remember { mutableStateOf(Offset.Zero) }
    var wide by remember { androidx.compose.runtime.mutableFloatStateOf(1080f) }
    Box(Modifier.matchParentSize().onGloballyPositioned { origin = it.positionInRoot(); wide = it.size.width.toFloat() }) {
        Box(Modifier.size(56.dp).graphicsLayer {
            val a = XcFly.face; val b = XcFly.to; val v = x.value.coerceIn(0f, 1f)
            if (a == null || b == null) { alpha = 0f; return@graphicsLayer }
            transformOrigin = TransformOrigin(0f, 0f)
            translationX = lerp(b.left, a.left, v) - origin.x + xcSway(v, wide); translationY = lerp(b.top, a.top, v) - origin.y
            val z = lerp(b.width, a.width, v) / size.width; scaleX = z; scaleY = z
        }) { XcAvatar(w.name, w.color, false, 56.dp, w.uid) }
    }
}

/** Surf UI's letters (Inter), for the pages that are opened without the main screen around them too. */
@Composable
internal fun XcType(content: @Composable () -> Unit) {
    if (XcSurf.look) androidx.compose.material3.ProvideTextStyle(androidx.compose.ui.text.TextStyle(fontFamily = InterFont, letterSpacing = 0.sp), content) else content()
}
