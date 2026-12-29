package com.example.streamnest

import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Hold any poster: it lifts off the page, the rest goes dark and its options open under it. Closing plays the same way back.

/** Where a poster is on the screen right now. */
internal class XpSpot { var c: LayoutCoordinates? = null }
@Composable internal fun rememberSpot() = remember { XpSpot() }

/** Which list a poster was held in, for the options that only make sense there. */
internal enum class XpFrom { PAGE, GOING, SEEN, SHORTS }

@Stable
internal class XpHold(private val scope: CoroutineScope) {
    var item by mutableStateOf<XpItem?>(null); private set
    var open by mutableStateOf(false); private set
    var owner by mutableStateOf<XpSpot?>(null); private set
    var from = XpFrom.PAGE; private set
    internal var rect = Rect.Zero
    internal var round = 20.dp
    val p = Animatable(0f, Float.VectorConverter, 0.004f)
    private var job: Job? = null

    fun show(v: XpItem, s: XpSpot, round: Dp, from: XpFrom = XpFrom.PAGE) {
        val c = s.c?.takeIf { it.isAttached } ?: return
        val a = c.localToRoot(Offset.Zero); val b = c.localToRoot(Offset(c.size.width.toFloat(), c.size.height.toFloat()))
        if (b.x - a.x < 8f || b.y - a.y < 8f) return
        rect = Rect(a, b); this.round = round; this.from = from; item = v; owner = s.takeIf { from != XpFrom.SHORTS }; open = true
        job?.cancel(); job = scope.launch { p.snapTo(0f); p.animateTo(1f, xpSpring(0.44f, 0.80f)) }
    }
    /** Back into the page; [then] happens when the poster has landed. */
    fun close(then: () -> Unit = {}) {
        if (!open) return
        open = false; job?.cancel()
        job = scope.launch { p.animateTo(0f, xpSpring(0.32f, 1f)); item = null; owner = null; then() }
    }
    fun drop() { job?.cancel(); open = false; item = null; owner = null }
}

/** Remembers where this poster is, and hides it while its lifted copy is on the screen. */
internal fun Modifier.spot(h: XpHold, s: XpSpot): Modifier = onGloballyPositioned { s.c = it }.graphicsLayer { alpha = if (h.owner === s) 0f else 1f }

/** [press] with a second answer: hold. */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.holds(scaleTo: Float = 0.97f, onHold: () -> Unit, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    val k by androidx.compose.animation.core.animateFloatAsState(if (down) scaleTo else 1f, androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = 700f), label = "press")
    graphicsLayer { scaleX = k; scaleY = k }.combinedClickable(src, null, onLongClickLabel = "Options", onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onHold() }, onClick = onClick)
}

private class XpOption(val icon: ImageVector, val name: String, val go: () -> Unit)

private fun options(st: XpState, v: XpItem, from: XpFrom, share: (String) -> Unit): List<XpOption> = buildList {
    val video = v.kind == XpKind.VIDEO; val place = if (video) st.store.place(v.id) else 0L
    val link = when (v.kind) { XpKind.CHANNEL -> "https://www.youtube.com/channel/${v.id}"; XpKind.PLAYLIST -> "https://www.youtube.com/playlist?list=${v.id}"; XpKind.SHORT -> "https://www.youtube.com/shorts/${v.id}"; else -> "https://youtu.be/${v.id}" }
    when (v.kind) {
        XpKind.CHANNEL -> add(XpOption(Icons.Default.AccountCircle, "Go to channel") { st.open(v) })
        XpKind.PLAYLIST -> add(XpOption(Icons.AutoMirrored.Filled.PlaylistPlay, "Open") { st.open(v) })
        else -> {
            if (from != XpFrom.SHORTS) add(XpOption(Icons.Default.PlayArrow, if (place > 0) "Resume from ${xpClock(place)}" else "Play") { st.open(v) })
            if (place > 0) add(XpOption(Icons.Default.Replay, "Play from the start") { st.store.forgetPlace(setOf(v.id)); st.open(v) })
            if (video && st.play.item?.kind == XpKind.VIDEO && st.play.item?.id != v.id) add(XpOption(Icons.Default.QueuePlayNext, "Play next") { st.queueNext(v) })
        }
    }
    if (v.kind != XpKind.CHANNEL && (v.kind != XpKind.PLAYLIST || v.channelId.isNotEmpty())) add(XpOption(Icons.Default.AccountCircle, "Go to channel") { st.goChannel(v) })
    if (from == XpFrom.GOING) add(XpOption(Icons.Default.DeleteOutline, "Remove from this row") { st.store.forgetPlace(setOf(v.id)) })
    if (from == XpFrom.SEEN) add(XpOption(Icons.Default.DeleteOutline, "Remove from history") { st.store.drop(v.id) })
    if (video && MusicAccount.activeCookie() != null) add(XpOption(Icons.Default.WatchLater, "Save to Watch later") { st.saveLater(v) })
    add(XpOption(Icons.Default.Share, "Share") { share(link) })
    if (from == XpFrom.PAGE && (video || v.kind == XpKind.SHORT)) add(XpOption(Icons.Default.NotInterested, "Not interested") { st.store.hide(v.id); Snack.show("You won't see it again here") })
    if (from == XpFrom.PAGE && video && v.channelId.isNotEmpty()) add(XpOption(Icons.Default.Block, "Don't show this channel") { st.store.hide(v.channelId); Snack.show("${v.channel.ifEmpty { "The channel" }} is hidden on your pages") })
}

@Composable
internal fun HoldHost(st: XpState) {
    val h = st.hold
    val v = h.item ?: return
    val ctx = LocalContext.current
    val rows = remember(v, h.from) { options(st, v, h.from) { link -> runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), "Share")) } } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val den = LocalDensity.current
        val fw = constraints.maxWidth.toFloat(); val fh = constraints.maxHeight.toFloat()
        val px = den.density
        val pad = 16 * px
        val safeTop = WindowInsets.statusBars.getTop(den) + 10 * px; val safeLow = fh - WindowInsets.navigationBars.getBottom(den) - 14 * px
        val r = h.rect
        val circle = v.kind == XpKind.CHANNEL
        val shape = r.width / r.height
        val menuW = 268 * px
        val menuH = (rows.size * 48 + 82) * px
        // The lifted poster: a little bigger than on the page, never so big that the options have no room.
        val roomy = (safeLow - safeTop - 12 * px - menuH).coerceAtLeast(110 * px)
        var tw = if (circle) 104 * px else if (shape < 1f) 168 * px else (r.width * 1.06f).coerceIn(minOf(248 * px, fw - pad * 2), minOf(330 * px, fw - pad * 2))
        if (tw / shape > roomy) tw = roomy * shape
        val th = tw / shape
        val total = th + 12 * px + menuH
        val top = (r.center.y - th / 2f).coerceIn(safeTop, (safeLow - total).coerceAtLeast(safeTop))
        val left = (r.center.x - tw / 2f).coerceIn(pad, (fw - tw - pad).coerceAtLeast(pad))
        val menuTop = top + th + 12 * px
        val rightSide = r.center.x > fw * 0.6f
        val menuLeft = (if (rightSide) left + tw - menuW else left).coerceIn(pad, (fw - menuW - pad).coerceAtLeast(pad))
        fun p() = h.p.value
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = p().coerceIn(0f, 1f) }.background(Color(0xC7070405))
            .then(if (h.open) Modifier.pointerInput(Unit) { detectTapGestures { h.close() } } else Modifier))
        // The options come out from behind the poster's lower edge.
        Column(Modifier.graphicsLayer {
            val q = p(); val k = lerp(0.42f, 1f, q)
            translationX = lerp(r.left + (left - r.left) * 0f, menuLeft, q); translationY = lerp(r.bottom - 40 * px, menuTop, q)
            scaleX = k; scaleY = k; transformOrigin = TransformOrigin(if (rightSide) 1f else 0f, 0f)
            alpha = ((q - 0.12f) / 0.5f).coerceIn(0f, 1f)
        }.width(268.dp).heightIn(max = with(den) { (safeLow - menuTop).coerceAtLeast(120 * px).toDp() })
            .xpGlass(RoundedCornerShape(24.dp), Color(0xF7201619)).pointerInput(Unit) { detectTapGestures { } }.verticalScroll(rememberScrollState()).padding(8.dp)) {
            Column(Modifier.height(66.dp).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.Center) {
                val s = st.shortInfo[v.id]
                Text(v.title.ifEmpty { s?.title ?: "" }.ifEmpty { "Short" }, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val who = v.channel.ifEmpty { s?.channel ?: "" }.ifEmpty { v.meta }
                if (who.isNotEmpty()) Text(who, fontSize = 12.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            rows.forEachIndexed { i, o ->
                Row(Modifier.fillMaxWidth().height(48.dp).graphicsLayer {
                    // One after another, like cards being dealt; back in the same order.
                    val q = ((p() - 0.22f - i * 0.045f) / 0.42f).coerceIn(0f, 1f)
                    alpha = q; translationY = (1f - q) * -14.dp.toPx()
                }.press(0.97f) { h.close(o.go) }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val red = o.name.startsWith("Remove")
                    Icon(o.icon, null, Modifier.size(22.dp), tint = if (red) Color(0xFFFF8A80) else Color.White)
                    Text(o.name, Modifier.padding(start = 14.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (red) Color(0xFFFF8A80) else Color.White, maxLines = 1)
                }
            }
        }
        Box(Modifier.graphicsLayer {
            val q = p(); val k = lerp(r.width / tw, 1f, q)
            transformOrigin = TransformOrigin(0f, 0f); scaleX = k; scaleY = k
            translationX = lerp(r.left, left, q); translationY = lerp(r.top, top, q)
            this.shape = if (circle) CircleShape else RoundedCornerShape(lerp(h.round.toPx(), 24.dp.toPx(), q.coerceIn(0f, 1f)) / k); clip = true
            shadowElevation = 18.dp.toPx() * q.coerceIn(0f, 1f)
        }.size(with(den) { tw.toDp() }, with(den) { th.toDp() })) { Thumb(st, v, Modifier.fillMaxSize()) }
    }
}
