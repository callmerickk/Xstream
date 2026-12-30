package com.example.streamnest

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sin

/** Hold Me in the bar: the profiles rise under the finger, let go on one to be it (0.9.78). The bar reads the finger. */
internal object SurfMeHold {
    var from by mutableStateOf<Offset?>(null)
    var finger by mutableStateOf<Offset?>(null)
    /** The finger was lifted (counts up): whoever is under it is chosen. */
    var let by mutableIntStateOf(0)
}

@Composable
internal fun SurfMeFan(vm: AppViewModel) {
    val at = SurfMeHold.from
    var shown by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    if (adding) ProfileEditor(vm, null) { adding = false }
    if (at != null) shown = true
    if (!shown) return
    val spot = remember { arrayOf(at ?: Offset.Zero) }; if (at != null) spot[0] = at
    val profiles by vm.profiles.collectAsStateWithLifecycle(); val now by vm.current.collectAsStateWithLifecycle()
    val den = LocalDensity.current.density; val hap = LocalHapticFeedback.current
    val order = remember(profiles, now?.id) { profiles.sortedBy { if (it.id == now?.id) -1 else profiles.indexOf(it) } }
    val n = order.size + 1
    val step = minOf(92f, (LocalConfiguration.current.screenHeightDp - 210f) / n)
    fun slot(i: Int) = Offset(-sin(i * 0.42f) * 26f * den, -(76f + i * step) * den)
    var over by remember { mutableIntStateOf(-1) }
    val back = remember { Animatable(0f) }
    LaunchedEffect(at != null) { if (at != null) { over = -1; back.animateTo(1f, surfSpring(0.4f)) } else { back.animateTo(0f, surfSpring(0.34f)); shown = false } }
    fun close() { SurfMeHold.from = null; SurfMeHold.finger = null }
    fun take(i: Int) {
        close()
        val p = order.getOrNull(i)
        if (p == null) { adding = true; return }
        if (p.id != now?.id) ProfileLock.ask(p) { vm.selectProfile(p); Snack.show("Now it\u2019s ${p.name}") }
    }
    LaunchedEffect(SurfMeHold.finger, at) {
        val f = SurfMeHold.finger ?: return@LaunchedEffect; val o = at ?: return@LaunchedEffect
        val i = (0 until n).minByOrNull { abs(o.y + slot(it).y - f.y) }?.takeIf { abs(o.y + slot(it).y - f.y) < step * 0.62f * den } ?: -1
        if (i != over) { over = i; if (i >= 0) hap.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }
    LaunchedEffect(SurfMeHold.let) { if (SurfMeHold.let > 0 && SurfMeHold.from != null && over >= 0) take(over) else SurfMeHold.finger = null }
    BackHandler(at != null) { close() }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = back.value.coerceIn(0f, 1f) }.background(Brush.verticalGradient(listOf(Color(0x66000000), Color(0xE0000000)))).then(if (at != null) Modifier.pointerInput(Unit) { detectTapGestures { close() } } else Modifier))
    for (i in 0 until n) key(order.getOrNull(i)?.id ?: "add") {
        val p = order.getOrNull(i); val k = remember { Animatable(0f) }; val big = remember { Animatable(0.86f) }
        LaunchedEffect(at != null) { if (at != null) { delay(i * 34L); k.animateTo(1f, surfSpring(0.46f, 0.68f)) } else k.animateTo(0f, surfSpring(0.34f)) }
        LaunchedEffect(over == i) { big.animateTo(if (over == i) 1.14f else 0.86f, surfSpring(0.3f, 0.62f)) }
        Row(Modifier.graphicsLayer {
            val s = slot(i); val v = k.value; translationX = spot[0].x - size.width + 38f * den + s.x * v - (if (over == i) 12f * den else 0f); translationY = spot[0].y - size.height / 2 + s.y * v
            val z = (0.4f + 0.6f * v) * big.value; scaleX = z; scaleY = z; alpha = (v * 1.6f).coerceIn(0f, 1f); transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f)
        }.width(270.dp).then(if (at != null) Modifier.pointerInput(i) { detectTapGestures { take(i) } } else Modifier).semantics(mergeDescendants = true) { contentDescription = p?.name ?: "Add profile" }, Arrangement.End, Alignment.CenterVertically) {
            Text(p?.name ?: "Add", Modifier.padding(end = 13.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, color = Color.White.copy(alpha = if (over == -1 || over == i) 1f else 0.4f), maxLines = 1)
            Box(Modifier.size(76.dp).border(if (over == i) 4.dp else 0.dp, if (over == i) Color.White else Color.Transparent, CircleShape)) {
                if (p != null) ProfileAvatar(vm, p, 76.dp, animate = p.id == now?.id) else Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0xFF3A343A)), Alignment.Center) { Icon(Icons.Default.Add, null, Modifier.size(30.dp), tint = Color.White) }
                if (p != null && ProfileLock.hasPin(p.id)) Box(Modifier.align(Alignment.BottomEnd).size(26.dp).clip(CircleShape).background(SurfNight), Alignment.Center) { Icon(Icons.Default.Lock, null, Modifier.size(14.dp), tint = Color.White) }
            }
        }
    }
}
