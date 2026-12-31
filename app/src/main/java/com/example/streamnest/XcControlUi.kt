package com.example.streamnest

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import org.webrtc.VideoTrack
import java.util.Locale

/** The friend's screen fills yours and answers to your finger. Over it only a slim pill: back, home, recent, mute, end. */
@Composable
internal fun XcDrive(track: VideoTrack?, name: String) {
    val cover by XcControl.cover.collectAsState()
    val mic by Call.micOn.collectAsState()
    var shape by remember { mutableFloatStateOf(0f) }
    var touched by remember { mutableIntStateOf(0) }
    // Your own finger, seen at once: the picture needs a moment to come back from their phone.
    val spot = remember { mutableStateOf<Offset?>(null) }; val n = remember { intArrayOf(0) }
    // Your own bars go away, and your back gesture goes back on their phone.
    val view = LocalView.current
    DisposableEffect(Unit) {
        val w = (view.context as? android.app.Activity)?.window; val c = w?.let { WindowCompat.getInsetsController(it, view) }
        c?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; c?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { c?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    BackHandler { XcControl.send("back") }
    val inside by XcControl.inside.collectAsState(); val keys by XcControl.keys.collectAsState()
    Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
        // Touches are taken only from the picture itself.
        Box((if (shape > 0f) Modifier.aspectRatio(shape) else Modifier.fillMaxSize()).pointerInput(Unit) {
            fun at(o: Offset) = String.format(Locale.US, "%.4f %.4f", (o.x / size.width).coerceIn(0f, 1f), (o.y / size.height).coerceIn(0f, 1f))
            awaitEachGesture {
                val d = awaitFirstDown(requireUnconsumed = false); d.consume(); val t0 = d.uptimeMillis; var sent = t0; var pos = d.position; val g = ++n[0]; spot.value = pos
                XcControl.send("d ${at(pos)} 0 $g")
                var ended = false
                try {
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                        c.consume()
                        if (!c.pressed) { XcControl.send("u ${at(c.position)} ${c.uptimeMillis - t0} $g"); ended = true; break }
                        if (c.position != pos && c.uptimeMillis - sent >= 6) { pos = c.position; spot.value = pos; sent = c.uptimeMillis; XcControl.move("m ${at(pos)} ${sent - t0} $g") }
                    }
                } finally { spot.value = null; if (!ended) XcControl.send("x") }
            }
        }) { if (track != null) CallVideo(track, mirror = false, whole = true, onShape = { shape = it })
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { spot.value?.let { drawCircle(Color(0x33FFFFFF), 24.dp.toPx(), it); drawCircle(Color(0xB3FFFFFF), 24.dp.toPx(), it, style = Stroke(1.5.dp.toPx())) } }
        }
        if (cover == "out") Text("Only Xstream can be used from here", Modifier.align(Alignment.TopCenter).padding(top = 54.dp).clip(CircleShape).background(Color(0xE6141018)).padding(horizontal = 16.dp, vertical = 9.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        else if (cover.isNotEmpty()) Column(Modifier.fillMaxSize().background(Color(0xFF0B070A)).pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }.padding(40.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Lock, null, Modifier.size(40.dp), tint = Color.White)
            Text(when (cover) { "money" -> "A bank or payment app is open"; "secret" -> "A password is being typed"; "private" -> "Private space is open"; else -> "The phone is locked" }, Modifier.padding(top = 16.dp), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
            Text(if (cover == "locked") "$name has to unlock it" else "$name does this part alone. You can go back or home.", Modifier.padding(top = 6.dp), fontSize = 15.sp, color = XcColors.Sub, textAlign = TextAlign.Center)
        }
        if (inside && keys && cover.isEmpty()) Typing()
        Pill(mic, touched, inside) { touched++ }
    }
}

@Composable
private fun Pill(mic: Boolean, touched: Int, inside: Boolean, onTouch: () -> Unit) {
    var idle by remember { mutableStateOf(false) }
    LaunchedEffect(touched) { idle = false; delay(3_500); idle = true }
    val a by animateFloatAsState(if (idle) 0.5f else 1f, label = "pill")
    BoxWithConstraints(Modifier.fillMaxSize()) {
        var pos by remember { mutableStateOf<Offset?>(null) }; var me by remember { mutableStateOf(IntSize.Zero) }
        val w = constraints.maxWidth; val h = constraints.maxHeight
        fun keep(o: Offset) = Offset(o.x.coerceIn(0f, (w - me.width).coerceAtLeast(0).toFloat()), o.y.coerceIn(0f, (h - me.height).coerceAtLeast(0).toFloat()))
        Row(Modifier.offset { val p = pos?.let { keep(it) } ?: Offset((w - me.width) / 2f, h - me.height - 26.dp.toPx()); IntOffset(p.x.toInt(), p.y.toInt()) }
            .onSizeChanged { me = it }.graphicsLayer { alpha = a }
            .clip(CircleShape).background(Color(0xE6141018)).border(1.dp, Color(0x2EFFFFFF), CircleShape)
            .pointerInput(w, h) { detectDragGestures(onDragStart = { onTouch(); if (pos == null) pos = Offset((w - me.width) / 2f, h - me.height - 26.dp.toPx()) }) { c, d -> c.consume(); pos = keep((pos ?: Offset.Zero) + d) } }
            .padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Key("Back", { onTouch(); XcControl.send("back") }) { NavShape(0) }
            Key(if (inside) "Xstream's Home" else "Home", { onTouch(); XcControl.send("home") }) { NavShape(1) }
            if (!inside) Key("Recent apps", { onTouch(); XcControl.send("recent") }) { NavShape(2) }
            Key(if (mic) "Mute" else "Unmute", { onTouch(); Call.setMic(!mic) }) { Icon(if (mic) Icons.Filled.Mic else Icons.Filled.MicOff, null, Modifier.size(19.dp), tint = if (mic) Color.White else Color(0xFFFF8D95)) }
            Key("End the control", { XcControl.leave() }) { Box(Modifier.size(26.dp).clip(CircleShape).background(XcColors.Red), Alignment.Center) { Icon(Icons.Filled.Close, null, Modifier.size(16.dp), tint = Color.White) } }
        }
    }
}

/** A box on their page is open for typing: your own keyboard comes up, and what you type goes straight into it. */
@Composable
private fun Typing() {
    val f = remember { androidx.compose.ui.focus.FocusRequester() }; val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val base = "\u200B\u200B"   // something to delete, so the delete key is noticed in an empty box
    var v by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(base, androidx.compose.ui.text.TextRange(2))) }
    LaunchedEffect(Unit) { delay(80); runCatching { f.requestFocus() }; kb?.show() }
    androidx.compose.foundation.text.BasicTextField(v, { n ->
        val (del, add) = typed(v.text, n.text)
        if (del > 0 || add.isNotEmpty()) add.chunked(200).ifEmpty { listOf("") }.forEachIndexed { i, s -> XcControl.send("t ${if (i == 0) del else 0} $s") }
        v = if (n.text.length < 2) androidx.compose.ui.text.input.TextFieldValue(base, androidx.compose.ui.text.TextRange(2)) else n
    }, Modifier.size(1.dp).graphicsLayer { alpha = 0f }.focusRequester(f), singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { XcControl.send("enter"); v = androidx.compose.ui.text.input.TextFieldValue(base, androidx.compose.ui.text.TextRange(2)) }))
}
/** What changed between two texts: how many signs to delete at the end, and what to add. */
internal fun typed(was: String, now: String): Pair<Int, String> {
    var k = was.commonPrefixWith(now).length
    if (k > 0 && was[k - 1].isHighSurrogate()) k--   // an emoji is never cut in two
    return was.codePointCount(k, was.length) to now.substring(k)
}

@Composable
private fun Key(label: String, onClick: () -> Unit, icon: @Composable () -> Unit) =
    Box(Modifier.size(44.dp, 40.dp).xcPress(onClick).semantics { contentDescription = label }, Alignment.Center) { icon() }

/** The three signs of a phone's own navigation bar: triangle, circle, square. */
@Composable
private fun NavShape(k: Int) = androidx.compose.foundation.Canvas(Modifier.size(15.dp)) {
    val s = Stroke(1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round); val e = 1.dp.toPx()
    when (k) {
        0 -> drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(size.width - 2 * e, e); lineTo(e, size.height / 2); lineTo(size.width - 2 * e, size.height - e); close() }, Color.White, style = s)
        1 -> drawCircle(Color.White, size.minDimension / 2 - e, style = s)
        else -> drawRoundRect(Color.White, Offset(1.5f * e, 1.5f * e), androidx.compose.ui.geometry.Size(size.width - 3 * e, size.height - 3 * e), androidx.compose.ui.geometry.CornerRadius(2.5f * e), style = s)
    }
}

/** On the phone that is to be controlled: the question (every time), then Android's own switch (once per phone). */
@Composable
internal fun XcControlAsk() {
    val ctx = LocalContext.current
    val asked by XcControl.asked.collectAsState(); val setup by XcControl.setup.collectAsState()
    val who = xcLast(asked)?.second ?: ""
    XcSheet(asked != null, { XcControl.no() }) {
        when (setup) {
            0 -> {
                val whole = remember(asked) { XcControl.whole() }
                Text(if (whole) "Let $who control this phone?" else "Let $who use your Xstream?", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(if (whole) "$who can tap, scroll and type while you share your screen, and you see all of it. Bank and payment apps and passwords stay covered. You're asked every time, and can stop it any time."
                    else "$who can tap, scroll and type in Xstream on this phone while you share your screen, chats too. You see all of it, and can stop it any time. Your other apps, the private space and passwords stay out of reach.", Modifier.padding(top = 8.dp, bottom = 18.dp), fontSize = 15.sp, color = XcColors.Sub, lineHeight = 21.sp)
                Wide("Allow this time", XcColors.Accent) { XcControl.yes() }
                Wide("Not now", Color.Transparent) { XcControl.no() }
            }
            1 -> {
                Text("A small add-on is needed", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("Only once, on this phone. It makes $who's taps on your screen, and has no internet access. Tap Install, then Install again when Android asks.\n\nGoogle Play Protect may warn about it, because it can touch the screen.", Modifier.padding(top = 8.dp, bottom = 18.dp), fontSize = 15.sp, color = XcColors.Sub, lineHeight = 21.sp)
                val p by XcControl.loading.collectAsState()
                Wide(p?.let { "Getting it, ${(it * 100).toInt()}%" } ?: "Install", XcColors.Accent) { XcControl.getAddOn(ctx) }
                Wide("Not now", Color.Transparent) { XcControl.no() }
            }
            else -> {
                Text("One switch in Android", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("Needed only the first time.\n\n1. Tap the button below and find \"Xconnect phone control\" (on some phones under Installed apps or Downloaded apps).\n2. Turn it on. $who's control then starts by itself.\n\nIf Android says the setting is restricted: open App info below, tap the three dots at the top, then \"Allow restricted settings\", and try again.", Modifier.padding(top = 8.dp, bottom = 18.dp), fontSize = 15.sp, color = XcColors.Sub, lineHeight = 21.sp)
                Wide("Open the switch", XcColors.Accent) { XcControl.openSwitch(ctx) }
                Wide("App info", Color(0x24FFFFFF)) { XcControl.openInfo(ctx) }
                Wide("Not now", Color.Transparent) { XcControl.no() }
            }
        }
    }
}

@Composable
private fun Wide(t: String, c: Color, onClick: () -> Unit) =
    Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(50.dp).xcPress(onClick).clip(CircleShape).background(c), Alignment.Center) { Text(t, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White) }
