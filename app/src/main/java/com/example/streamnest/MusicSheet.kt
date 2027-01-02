package com.example.streamnest

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Where a sheet is: 0 = open, 1 = away. Opening, closing, the back gesture and a finger all move this one number. */
private class SheetMove(private val scope: CoroutineScope) {
    var y by mutableFloatStateOf(1f)
    var h = 900f
    /** Speed the finger had when it let go (sheet heights per second): closing carries on with it. */
    var speed = 0f
    private var job: Job? = null

    fun go(to: Float, v: Float = 0f, done: () -> Unit = {}) {
        job?.cancel()
        job = scope.launch {
            animate(y, to, v, spring(dampingRatio = 1f, stiffness = 380f, visibilityThreshold = 0.0008f)) { x, _ -> y = x.coerceAtLeast(0f) }
            done()
        }
    }
    fun drag(d: Float) { job?.cancel(); y = (y + d / h).coerceIn(0f, 1f) }
}

/**
 * 0.9.59: one bottom sheet for Music (Up next / Lyrics / Related, a song's menu, Sound). It closes with the same movement
 * it opened with, and follows the finger, also from a list inside it once that list is at its top.
 * [glass] = the floating smoky panel; off = a full page. [fraction] = a fixed height, null = as tall as its content.
 */
@Composable
internal fun MusicSheet(
    open: Boolean, onClose: () -> Unit, fraction: Float? = null, glass: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    val m = remember { SheetMove(scope) }
    var shown by remember { mutableStateOf(open) }
    val close by rememberUpdatedState(onClose)
    val isOpen by rememberUpdatedState(open)
    LaunchedEffect(open) {
        if (open) { shown = true; m.speed = 0f; m.go(0f) }
        else if (shown) { val v = m.speed; m.speed = 0f; m.go(1f, v.coerceIn(0f, 14f)) { shown = false } }
    }
    if (!shown) return
    PredictiveBackHandler(open) { p ->
        try { p.collect { e -> m.drag((e.progress * 0.3f - m.y) * m.h) }; close() }
        catch (e: CancellationException) { m.go(0f); throw e }
    }
    fun drop(v: Float) {
        if (!isOpen) return
        if (v > 1800f || m.y > 0.35f && v > -600f) { m.speed = v / m.h; close() } else m.go(0f, (v / m.h).coerceIn(-12f, 0f))
    }
    val nest = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0f || m.y <= 0f || !isOpen) return Offset.Zero
                val take = maxOf(available.y, -m.y * m.h); m.drag(take); return Offset(0f, take)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f || !isOpen) return Offset.Zero
                m.drag(available.y); return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (m.y <= 0.001f || !isOpen) return Velocity.Zero
                drop(available.y); return available
            }
        }
    }
    val light = MusicPerf.lightGlass(LocalContext.current)
    val tall = (LocalConfiguration.current.screenHeightDp * 0.88f).dp
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - m.y).coerceIn(0f, 1f) }.background(Color(0x8C05070C))
        .then(if (open) Modifier.clickable(remember { MutableInteractionSource() }, null) { close() } else Modifier))
    Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
        Column(
            Modifier.then(if (glass) SurfWide.sheet() else Modifier).fillMaxWidth()
                .then(if (!glass) Modifier.fillMaxHeight() else if (fraction != null) Modifier.fillMaxHeight(fraction) else Modifier.heightIn(max = tall))
                .onSizeChanged { m.h = it.height.toFloat().coerceAtLeast(1f) }
                .graphicsLayer { translationY = m.y * size.height }
                .then(if (glass) Modifier.navigationBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp).smokyGlass(RoundedCornerShape(28.dp), light) else Modifier)
                .nestedScroll(nest)
                .draggable(rememberDraggableState { m.drag(it) }, Orientation.Vertical, enabled = open, onDragStopped = { drop(it) })
                .clickable(remember { MutableInteractionSource() }, null) {},
        ) {
            if (glass) Box(Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null) { close() }.padding(top = 10.dp, bottom = 4.dp), Alignment.Center) {
                Box(Modifier.size(42.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x4DFFFFFF)))
            }
            content()
        }
    }
}
