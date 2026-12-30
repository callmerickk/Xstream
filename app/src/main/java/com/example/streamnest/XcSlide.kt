package com.example.streamnest

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/*
 * 0.9.56: everything in Xconnect closes the way it opened, and follows the finger while it does.
 * Every piece has one number, 0 = fully open and 1 = away. Opening, closing, the back gesture and a finger all move that same
 * number, so letting go halfway goes on from where it is, at the speed of the finger. The number is only read while drawing.
 */

/** The last thing there was, so a closing page or sheet isn't empty while it moves away. */
@Composable
internal fun <T : Any> xcLast(now: T?): T? { val k = remember { mutableStateOf(now) }; if (now != null && k.value != now) k.value = now; return now ?: k.value }

private fun move() = spring<Float>(dampingRatio = 1f, stiffness = 420f, visibilityThreshold = 0.0008f)

/** The phone's own back gesture moves [x] with the finger; let go = [onBack], back to the edge = it stays. */
@Composable
private fun XcBack(on: Boolean, x: Animatable<Float, AnimationVector1D>, reach: Float, wide: () -> Int, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    PredictiveBackHandler(on) { p ->
        try {
            // From the left the page stays under the finger itself; from the right it can only lean with it.
            p.collect { e -> val w = wide().coerceAtLeast(1); x.snapTo(if (e.swipeEdge == 0 && reach >= 1f) (e.touchX / w).coerceIn(0f, 1f) else e.progress * 0.3f) }
            onBack()
        } catch (e: CancellationException) { scope.launch { x.animateTo(0f, move()) }; throw e }
    }
}

/**
 * A page that slides in from the right over what is there. It goes back with the same movement: by the back gesture, or by a
 * finger from the left side ([anywhere] = from any empty place). [x] can be read by what lies behind it.
 */
@Composable
internal fun <T : Any> BoxScope.XcSlide(
    target: T?, onBack: () -> Unit, x: Animatable<Float, AnimationVector1D> = remember { Animatable(if (target != null) 0f else 1f) },
    anywhere: Boolean = false, onGone: () -> Unit = {}, grow: Boolean = false, page: @Composable (T) -> Unit,
) {
    var shown by remember { mutableStateOf(target) }
    var speed by remember { mutableFloatStateOf(0f) }
    var w by remember { mutableFloatStateOf(1080f) }
    val gone by rememberUpdatedState(onGone); val back by rememberUpdatedState(onBack)
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    LaunchedEffect(target) {
        if (target != null) { shown = target; if (grow) repeat(2) { androidx.compose.runtime.withFrameNanos { } }   // drawn once while unseen, so its first frame never eats the movement
            x.animateTo(0f, if (grow) surfSpring(0.46f, 0.86f) else move()) }
        else if (shown != null) { focus.clearFocus(); val v = speed; speed = 0f; x.animateTo(1f, if (grow) surfSpring(0.40f, 1f) else move(), v.coerceIn(0f, if (grow) 5f else 12f)); shown = null; gone() }
    }
    val s = shown ?: return
    XcBack(target != null, x, 1f, { w.toInt() }) { back() }
    val open = rememberUpdatedState(target != null)
    Box(Modifier.matchParentSize().onSizeChanged { w = it.width.toFloat().coerceAtLeast(1f) }.graphicsLayer {
        // Surf UI: the page grows out of the row it was tapped on and goes back into it, under the finger.
        if (grow) { val v = x.value.coerceIn(0f, 1f); if (v > 0.0005f) { shape = XcGrow(XcFly.row, v); clip = true; alpha = ((1f - v) * 6f).coerceAtMost(1f); translationX = xcSway(v, size.width) } }
        else translationX = x.value * size.width }
        .drawBehind { val v = x.value; if (v > 0f && !grow) drawRect(Color.Black.copy(alpha = 0.35f * (1f - v)), Offset(-10.dp.toPx(), 0f), size.copy(width = 10.dp.toPx())) }
        .pointerInput(anywhere) {
            val edge = 48.dp.toPx(); val slop = viewConfiguration.touchSlop
            val pass = if (anywhere) PointerEventPass.Main else PointerEventPass.Initial
            awaitEachGesture {
                val d = awaitFirstDown(requireUnconsumed = false, pass = pass)
                if (!open.value || !anywhere && d.position.x > edge) return@awaitEachGesture
                // The page itself moves, so the finger's place is counted on the screen, not on the page.
                fun at(px: Float) = px + if (grow) xcSway(x.value.coerceIn(0f, 1f), w) else x.value * w
                val from = at(d.position.x); val fromY = d.position.y; var start = 0f; var going = false
                val vt = VelocityTracker()
                while (true) {
                    val e = awaitPointerEvent(pass); val c = e.changes.firstOrNull { it.id == d.id } ?: break
                    val px = at(c.position.x); vt.addPosition(c.uptimeMillis, Offset(px, c.position.y)); val dx = px - from; val dy = c.position.y - fromY
                    if (!going) {
                        if (c.isConsumed || !c.pressed || abs(dy) > slop && abs(dy) > abs(dx) || dx < -slop) return@awaitEachGesture
                        if (dx > slop && dx > 1.6f * abs(dy)) { going = true; start = dx; focus.clearFocus() } else continue
                    }
                    if (!c.pressed) break
                    c.consume(); val to = ((dx - start) / w).coerceIn(0f, 1f); scope.launch { x.snapTo(to) }
                }
                if (!going) return@awaitEachGesture
                val v = vt.calculateVelocity().x
                if (open.value && (v > 500.dp.toPx() || x.value > 0.4f && v > -200.dp.toPx())) { speed = v / w; back() } else scope.launch { x.animateTo(0f, move(), (v / w).coerceIn(-12f, 0f)) }
            }
        }) { key(s) { page(s) } }
}

/** A page over [base]: what is behind moves a little and is darker, and comes back as the page leaves. It isn't drawn while covered. */
@Composable
internal fun <T : Any> XcPages(target: T?, onBack: () -> Unit, modifier: Modifier = Modifier, grow: Boolean = false, x: Animatable<Float, AnimationVector1D> = remember { Animatable(if (target != null) 0f else 1f) }, base: @Composable () -> Unit, page: @Composable (T) -> Unit) {
    Box(modifier) {
        Box(Modifier.matchParentSize().graphicsLayer { val v = x.value; if (grow) { val z = 0.94f + 0.06f * v.coerceIn(0f, 1f); scaleX = z; scaleY = z } else translationX = -(1f - v) * size.width * 0.25f; alpha = if (v <= 0f) 0f else 0.45f + 0.55f * v }
            .then(if (target != null) Modifier.clearAndSetSemantics {} else Modifier)) { base() }
        XcSlide(target, onBack, x, grow = grow) { page(it) }
    }
}

/** A bottom sheet over the chat. It follows the finger down, also from a list inside it once that list is at its top. */
@Composable
internal fun XcSheet(open: Boolean, onClose: () -> Unit, onGone: () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val y = remember { Animatable(1f) }
    var shown by remember { mutableStateOf(open) }
    var speed by remember { mutableFloatStateOf(0f) }
    var h by remember { mutableFloatStateOf(900f) }
    val close by rememberUpdatedState(onClose); val gone by rememberUpdatedState(onGone); val isOpen by rememberUpdatedState(open)
    val scope = rememberCoroutineScope()
    LaunchedEffect(open) {
        if (open) { shown = true; y.animateTo(0f, if (XcSurf.look) surfSpring(0.44f, 0.80f) else spring(dampingRatio = 0.86f, stiffness = 420f)) }
        else if (shown) { val v = speed; speed = 0f; y.animateTo(1f, move(), v.coerceIn(0f, 14f)); shown = false; gone() }
    }
    if (!shown) return
    XcBack(open, y, 0f, { 1 }) { close() }
    fun drag(d: Float) { val to = (y.value + d / h).coerceIn(0f, 1f); scope.launch { y.snapTo(to) } }
    fun drop(v: Float) { if (!isOpen) return; if (v > 1800f || y.value > 0.38f && v > -600f) { speed = v / h; close() } else scope.launch { y.animateTo(0f, move(), (v / h).coerceIn(-12f, 0f)) } }
    val nest = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0f || y.value <= 0f || !isOpen) return Offset.Zero
                val take = maxOf(available.y, -y.value * h); drag(take); return Offset(0f, take)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f || !isOpen) return Offset.Zero
                drag(available.y); return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity { if (y.value <= 0.001f || !isOpen) return Velocity.Zero; drop(available.y); return available }
        }
    }
    val still = remember { MutableInteractionSource() }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - y.value).coerceIn(0f, 1f) }.background(Color(0x8C000000)).then(if (open) Modifier.clickable(still, null) { close() } else Modifier))
    Box(Modifier.fillMaxSize().then(if (XcSurf.look) Modifier.imePadding() else Modifier), Alignment.BottomCenter) {
        Column(
            Modifier.fillMaxWidth().onSizeChanged { h = it.height.toFloat().coerceAtLeast(1f) }.graphicsLayer { translationY = y.value * size.height }
                .heightIn(max = 560.dp).drawBehind { if (y.value < 0f) drawRect(XcColors.Card, Offset(0f, size.height), size.copy(height = 40.dp.toPx())) }   // the small bounce at the top shows no gap below
                .clip(RoundedCornerShape(topStart = if (XcSurf.look) 34.dp else 26.dp, topEnd = if (XcSurf.look) 34.dp else 26.dp)).background(XcColors.Card)
                .nestedScroll(nest).draggable(rememberDraggableState { drag(it) }, Orientation.Vertical, enabled = open, onDragStopped = { drop(it) })
                .clickable(remember { MutableInteractionSource() }, null) {}
                .navigationBarsPadding().padding(18.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).clip(CircleShape).background(Color(0x33FFFFFF)))
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/** Where the last tap was, so a photo can grow out of it and go back into it. */
internal object XcTap {
    var at = Offset.Unspecified
    fun Modifier.xcTapHere() = pointerInput(Unit) { awaitEachGesture { at = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position } }
}

/** A photo: grows out of the place that was tapped, can be pulled up or down to close, and shrinks back to that place. */
@Composable
internal fun <T : Any> BoxScope.XcZoom(target: T?, onBack: () -> Unit, page: @Composable (T) -> Unit) {
    val x = remember { Animatable(1f) }
    val px = remember { Animatable(0f) }; val py = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(target) }
    var from by remember { mutableStateOf(Offset.Unspecified) }
    val scope = rememberCoroutineScope(); val back by rememberUpdatedState(onBack); val open = rememberUpdatedState(target != null)
    LaunchedEffect(target) {
        if (target != null) { from = XcTap.at; px.snapTo(0f); py.snapTo(0f); shown = target; x.animateTo(0f, move()) }
        else if (shown != null) { launch { px.animateTo(0f, move()) }; launch { py.animateTo(0f, move()) }; x.animateTo(1f, move()); shown = null }
    }
    val s = shown ?: return
    XcBack(target != null, x, 0f, { 1 }) { back() }
    Box(Modifier.matchParentSize().graphicsLayer { alpha = ((1f - x.value) * (1f - abs(py.value) / size.height * 1.6f)).coerceIn(0f, 1f) }.background(Color.Black))
    Box(Modifier.matchParentSize().graphicsLayer {
        val v = x.value.coerceIn(0f, 1f); val pull = (abs(py.value) / size.height).coerceIn(0f, 1f); val z = (1f - 0.82f * v) * (1f - 0.35f * pull)
        scaleX = z; scaleY = z; alpha = (1f - v * v * v)
        val o = if (from == Offset.Unspecified) Offset(size.width / 2, size.height / 2) else from
        translationX = (o.x - size.width / 2) * v + px.value; translationY = (o.y - size.height / 2) * v + py.value
    }.pointerInput(Unit) {
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            val d = awaitFirstDown(requireUnconsumed = false); if (!open.value) return@awaitEachGesture
            val vt = VelocityTracker(); var going = false; var sum = Offset.Zero
            while (true) {
                val e = awaitPointerEvent(); if (e.changes.size > 1) { if (going) break else return@awaitEachGesture }   // two fingers are for zooming
                val c = e.changes.firstOrNull { it.id == d.id } ?: break; if (!c.pressed) break
                if (!going && c.isConsumed) return@awaitEachGesture
                // Inside the layer a step is smaller than on the screen: scaled back.
                val step = (c.position - c.previousPosition) * (1f - 0.35f * (abs(py.value) / size.height).coerceIn(0f, 1f)); sum += step; vt.addPosition(c.uptimeMillis, sum)
                if (!going) { if (abs(sum.y) > slop && abs(sum.y) > abs(sum.x)) { going = true; continue } else if (abs(sum.x) > slop) return@awaitEachGesture else continue }
                c.consume(); val a = px.value + step.x; val b = py.value + step.y; scope.launch { px.snapTo(a) }; scope.launch { py.snapTo(b) }
            }
            if (!going) return@awaitEachGesture
            if (open.value && (abs(py.value) > size.height * 0.14f || abs(vt.calculateVelocity().y) > 900.dp.toPx())) back() else { scope.launch { px.animateTo(0f, move()) }; scope.launch { py.animateTo(0f, move()) } }
        }
    }) { key(s) { page(s) } }
}

/** A full page in its own window (over the tab bar and everything), with the same slide in and out. [content] gets how to close it. */
@Composable
internal fun XcFull(onGone: () -> Unit, content: @Composable (close: () -> Unit) -> Unit) {
    var out by remember { mutableStateOf(false) }
    var born by remember { mutableStateOf(false) }
    Dialog({ out = true }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val v = LocalView.current
        DisposableEffect(v) { (v.parent as? DialogWindowProvider)?.window?.let { it.setDimAmount(0f); it.setWindowAnimations(0) }; onDispose {} }
        LaunchedEffect(Unit) { born = true }
        Box(Modifier.fillMaxSize()) { XcSlide(if (born && !out) Unit else null, { out = true }, anywhere = true, onGone = onGone) { content { out = true } } }
    }
}
