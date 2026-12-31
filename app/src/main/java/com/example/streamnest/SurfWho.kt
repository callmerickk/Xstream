package com.example.streamnest

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/** "Who's watching?" in Surf UI (0.9.78): your films stand in a fan, the faces turn on a wheel below them. */
@Composable
internal fun SurfWho(
    vm: AppViewModel, app: FamApp, profiles: List<Profile>, selId: String?, items: List<HzItem>, center: Int, locked: Boolean, goOn: Boolean,
    ring: () -> Float, left: Int, running: Boolean, enter: () -> Float, leave: () -> Float,
    onSelect: (Profile) -> Unit, onGo: (Profile) -> Unit, onCenter: (Int) -> Unit, onPlay: (HzItem) -> Unit, onInfo: ((HzItem) -> Unit)?, onAdd: () -> Unit, onEdit: (Profile) -> Unit, onStop: () -> Unit,
) {
    val sel = profiles.firstOrNull { it.id == selId }
    val cur = items.getOrNull(center) ?: items.firstOrNull()
    val light = rememberSurfLight(if (locked) null else cur?.poster, Color(0xFF3D6F94))
    var way by remember { mutableIntStateOf(1) }
    val high = LocalConfiguration.current.screenHeightDp
    val tight = high < 720
    Box(Modifier.fillMaxSize().background(SurfNight).pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false); onStop() } }) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - 0.55f * leave() }) { SurfRoom(light) }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().graphicsLayer { alpha = enter().coerceIn(0f, 1f) }) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp, top = 10.dp).graphicsLayer { alpha = 1f - leave() }, verticalAlignment = Alignment.CenterVertically) {
                FamLogo(app, 34.dp); Spacer(Modifier.width(9.dp))
                when (app) { FamApp.MUSIC -> SurfOwnName(21.sp, tail = "Music"); FamApp.XPRESS -> SurfName("press", 23.sp); FamApp.XCONNECT -> SurfName("connect", 23.sp); else -> SurfOwnName(23.sp) }
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text(hzGreeting(), fontSize = 13.sp, color = Color(0xC9FFFFFF))
                    Text(sel?.name.orEmpty(), Modifier.widthIn(max = 130.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (sel != null) Box(Modifier.padding(start = 10.dp).size(42.dp).press(0.88f) { ProfileLock.ask(sel) { onEdit(sel) } }.clip(CircleShape).background(Color(0x24FFFFFF)), Alignment.Center) { Icon(Icons.Default.Edit, "Edit ${sel.name}", Modifier.size(19.dp), tint = Color.White) }
            }
            // The films of the one in the middle.
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                AnimatedContent(selId to locked, Modifier.fillMaxSize(), transitionSpec = {
                    (slideInHorizontally(surfSpring(0.52f, 0.8f)) { way * it * 3 / 4 } + fadeIn(androidx.compose.animation.core.tween(220))) togetherWith
                        (slideOutHorizontally(surfSpring(0.36f)) { -way * it } + fadeOut(androidx.compose.animation.core.tween(180)))
                }, label = "whose") { (id, lk) ->
                    if (lk || id != selId) Box(Modifier.fillMaxSize(), Alignment.Center) { if (lk) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(76.dp).clip(CircleShape).background(Color(0x24FFFFFF)), Alignment.Center) { Icon(Icons.Default.Lock, null, Modifier.size(32.dp), tint = Color.White) }
                    } } else if (items.isNotEmpty()) WhoFan(items, app, center, enter, leave, onCenter) { sel?.let(onGo) }
                }
            }
            Column(Modifier.fillMaxWidth().heightIn(min = if (tight) 96.dp else 112.dp).padding(horizontal = 24.dp).graphicsLayer { alpha = 1f - leave() }, horizontalAlignment = Alignment.CenterHorizontally) {
                if (locked) { WhoWords("${sel?.name}\u2019s profile is locked", "Tap the picture and enter the PIN") }
                else if (cur != null) {
                    WhoWords(cur.title, cur.sub)
                    Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
                        SurfPill(if (goOn) "Resume" else "Play", Icons.Default.PlayArrow, height = 44.dp) { onPlay(cur) }
                        if (onInfo != null) Box(Modifier.height(44.dp).press(0.95f) { onInfo(cur) }.clip(CircleShape).background(Color(0x2BFFFFFF)).padding(horizontal = 19.dp), Alignment.Center) { Text("Info", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                    }
                } else WhoWords(if (sel == null) "Welcome" else "Hello ${sel.name}", "Tap your picture to start")
            }
            WhoWheel(vm, profiles, selId, ring, running, leave, onStop, onAdd, onEdit) { p, same -> if (same) onGo(p) else { way = if (profiles.indexOf(p) >= profiles.indexOf(sel)) 1 else -1; onSelect(p) } }
            Box(Modifier.fillMaxWidth().height(34.dp).graphicsLayer { alpha = 1f - leave() }, Alignment.Center) {
                if (running) Text("Opening in $left \u00b7 tap to wait", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xC9FFFFFF))
            }
        }
    }
}

@Composable
private fun WhoWords(a: String, b: String) {
    Text(a, fontSize = 23.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    Text(b, Modifier.padding(top = 2.dp), fontSize = 13.5.sp, color = Color(0xC4FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
}

@Composable
private fun WhoFan(items: List<HzItem>, app: FamApp, center: Int, enter: () -> Float, leave: () -> Float, onCenter: (Int) -> Unit, onTap: () -> Unit) {
    val n = items.size; val den = LocalDensity.current.density; val scope = rememberCoroutineScope(); val hap = LocalHapticFeedback.current
    val at = remember(items) { Animatable(center.toFloat()) }
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(items) {
        var from = 0f; val vt = VelocityTracker()
        fun end() { val v = vt.calculateVelocity().x / den; var to = (at.value - v * 0.0016f).roundToInt().coerceIn((from - 1).roundToInt(), (from + 1).roundToInt()); if (n < 2) to = 0
            scope.launch { at.animateTo(to.toFloat(), surfSpring(0.46f, 0.76f), -v / 230f) }; onCenter(to.mod(n)); hap.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
        detectHorizontalDragGestures(onDragStart = { from = at.value; vt.resetTracking(); scope.launch { at.stop() } }, onDragEnd = { end() }, onDragCancel = { end() }) { c, dx ->
            c.consume(); vt.addPosition(c.uptimeMillis, c.position); val to = at.value - dx / (230f * den); scope.launch { at.snapTo(to) }
        }
    }, Alignment.Center) {
        val shape = when (app) { FamApp.MUSIC -> 1f; FamApp.XPRESS -> 9f / 16f; else -> 1.46f }
        val wide = minOf(maxWidth * (if (shape < 1f) 0.76f else if (shape == 1f) 0.62f else 0.56f), (maxHeight - 34.dp) / shape)
        val step = wide.value * (if (shape < 1f) 0.72f else 0.63f)
        // 0.9.84 (B4): full posters on both sides, without an end (as in the preview and the Music player): seven places
        // round the middle one, each turned a little and darker the further out it stands, with the dark edge.
        val mid by remember(items) { derivedStateOf { at.value.roundToInt() } }
        val ks = if (n < 2) 0..0 else (mid - 3)..(mid + 3)
        for (k in ks) {
            val it = items[k.mod(n)]
            fun d(): Float = k - at.value
            key(k) {
                Box(Modifier.zIndex(9f - abs(k - mid)).size(wide, wide * shape).graphicsLayer {
                    val q = d(); val a = abs(q); val e = enter().coerceIn(0f, 1f); val l = leave()
                    translationX = q * wide.value * 0.64f * den * e * (1f + l * 0.6f); translationY = (a * 20f * den) + (1f - e) * 40f * den
                    rotationY = q.coerceIn(-2f, 2f) * -20f * e; rotationZ = (q * 4f) * e; cameraDistance = 12f * den
                    val s = (1f - a.coerceAtMost(3f) * 0.12f) * (0.7f + 0.3f * e) * (if (a < 0.5f) 1f + 0.42f * l else 1f); scaleX = s; scaleY = s
                    alpha = (3f - a).coerceIn(0f, 1f) * (if (a < 0.5f) 1f else 1f - l)
                }.pointerInput(items, k) { detectTapGestures { if (abs(d()) < 0.5f) onTap() else { onCenter(k.mod(n)); scope.launch { at.animateTo(k.toFloat(), surfSpring(0.46f, 0.76f)) } } } }
                    .drawBehind { val r = 26.dp.toPx(); val o = 4.dp.toPx(); drawRoundRect(Color(0xFF0A080B), Offset(-o, -o), Size(size.width + 2 * o, size.height + 2 * o), CornerRadius(r + o)) }
                    .clip(RoundedCornerShape(26.dp)).background(Color(0xFF1B1C22))
                    .drawWithContent { drawContent(); val a = abs(d()); if (a > 0.02f) drawRect(Color.Black, alpha = a.coerceAtMost(2f) * 0.35f) }
                    .border(1.dp, Color(0x3DFFFFFF), RoundedCornerShape(26.dp))) {
                    AsyncImage(it.poster, it.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    it.progress?.let { p -> Box(Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 14.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Color(0x66FFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(p).clip(CircleShape).background(Color.White)) } }
                }
            }
        }
    }
}

/** The faces on a wheel: the one in the middle is big and has the ring. */
@Composable
private fun WhoWheel(vm: AppViewModel, profiles: List<Profile>, selId: String?, ring: () -> Float, running: Boolean, leave: () -> Float, onStop: () -> Unit, onAdd: () -> Unit, onEdit: (Profile) -> Unit, onPick: (Profile, Boolean) -> Unit) {
    val den = LocalDensity.current.density; val scope = rememberCoroutineScope(); val hap = LocalHapticFeedback.current
    val sel = profiles.indexOfFirst { it.id == selId }.coerceAtLeast(0)
    val at = remember { Animatable(sel.toFloat()) }
    LaunchedEffect(sel, profiles.size) { if (at.targetValue.roundToInt() != sel) at.animateTo(sel.toFloat(), surfSpring(0.42f, 0.8f)) }
    val pick by rememberUpdatedState(onPick); val add by rememberUpdatedState(onAdd); val edit by rememberUpdatedState(onEdit); val list by rememberUpdatedState(profiles); val chosen by rememberUpdatedState(selId)
    fun goTo(i: Int, speed: Float = 0f) {
        if (i == list.size) { scope.launch { at.animateTo((list.indexOfFirst { it.id == chosen }).coerceAtLeast(0).toFloat(), surfSpring(0.46f, 0.8f), speed) }; add(); return }
        scope.launch { at.animateTo(i.toFloat(), surfSpring(0.42f, 0.8f), speed) }
        list.getOrNull(i)?.let { if (it.id != chosen) { hap.performHapticFeedback(HapticFeedbackType.TextHandleMove); pick(it, false) } }
    }
    Box(Modifier.fillMaxWidth().height(166.dp).graphicsLayer { alpha = 1f - leave() }.pointerInput(Unit) {
        val vt = VelocityTracker()
        fun end() { val v = vt.calculateVelocity().x / den; goTo((at.value - v * 0.0016f).roundToInt().coerceIn(0, list.lastIndex.coerceAtLeast(0)), -v / 100f) }
        detectHorizontalDragGestures(onDragStart = { onStop(); vt.resetTracking(); scope.launch { at.stop() } }, onDragEnd = { end() }, onDragCancel = { end() }) { c, dx ->
            c.consume(); vt.addPosition(c.uptimeMillis, c.position); val out = at.value < 0f || at.value > list.size
            val to = (at.value - dx / (100f * den) * (if (out) 0.35f else 1f)).coerceIn(-0.6f, list.size + 0.4f); scope.launch { at.snapTo(to) }
        }
    }, Alignment.TopCenter) {
        Canvas(Modifier.padding(top = 8.dp).size(114.dp)) {
            val k = (1f - abs(at.value - sel) * 2f).coerceIn(0f, 1f); val st = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round); val o = st.width / 2; val sz = Size(size.width - st.width, size.height - st.width)
            drawArc(Color.White.copy(alpha = 0.17f * k), 0f, 360f, false, Offset(o, o), sz, style = st)
            if (running) drawArc(Color.White.copy(alpha = k), -90f, 360f * ring(), false, Offset(o, o), sz, style = st)
        }
        for (i in 0..profiles.size) {
            val p = profiles.getOrNull(i)
            key(p?.id ?: "add") {
                Column(Modifier.padding(top = 15.dp).width(116.dp).graphicsLayer {
                    val d = i - at.value; val k = abs(d).coerceAtMost(1f)
                    translationX = d * 100f * den; translationY = (d * d * 13f + k * 6f) * den; val s = 1f - 0.34f * k; scaleX = s; scaleY = s
                    alpha = (1f - 0.35f * k - 0.2f * (abs(d) - 1.4f).coerceIn(0f, 1f)).coerceIn(0f, 1f); transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.35f)
                }.pointerInput(p?.id) { detectTapGestures(onLongPress = { p?.let { q -> hap.performHapticFeedback(HapticFeedbackType.LongPress); ProfileLock.ask(q) { edit(q) } } }) { if (p != null && p.id == chosen) pick(p, true) else goTo(i) } }
                    .semantics(mergeDescendants = true) { contentDescription = p?.name ?: "Add profile" }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(100.dp)) {
                        if (p != null) ProfileAvatar(vm, p, 100.dp, animate = p.id == selId) else Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(0x26FFFFFF)), Alignment.Center) { Icon(Icons.Default.Add, null, Modifier.size(36.dp), tint = Color.White) }
                        if (p != null && ProfileLock.hasPin(p.id)) Box(Modifier.align(Alignment.BottomEnd).size(32.dp).clip(CircleShape).background(SurfNight), Alignment.Center) { Icon(Icons.Default.Lock, null, Modifier.size(16.dp), tint = Color.White) }
                    }
                    Text(p?.name ?: "Add", Modifier.padding(top = 11.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
