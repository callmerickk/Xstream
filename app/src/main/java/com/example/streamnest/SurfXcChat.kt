package com.example.streamnest

import android.content.Context
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import com.example.streamnest.xconnect.XcChat
import com.example.streamnest.xconnect.XcMessage
import com.example.streamnest.xconnect.XcRich
import com.example.streamnest.xconnect.XcStore
import com.example.streamnest.xconnect.XcVoice
import com.example.streamnest.xconnect.durationLabel
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/* 0.9.76: a chat in Surf UI: the friend's light, bubbles, cards, the held message, what the paperclip opens. */

private val Soft = Color(0xA6FFFFFF)
private val Dark = Color(0xFF141012)

/** Yours are windows onto one light that stands still behind the chat, so a bubble changes its colour as it moves up. */
private fun Modifier.ink(light: Color): Modifier = composed {
    val h = with(LocalDensity.current) { androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val y = remember { mutableFloatStateOf(h * 0.6f) }
    val a = remember(light) { XcSurf.deep(light, 0.76f) }; val b = remember(light) { XcSurf.deep(light, 0.36f) }
    onGloballyPositioned { y.floatValue = it.positionInRoot().y }.drawBehind { drawRect(Brush.verticalGradient(listOf(a, b), startY = -y.floatValue, endY = h - y.floatValue)) }
}

private fun shapeOf(mine: Boolean, first: Boolean): Shape = if (mine) RoundedCornerShape(18.dp, if (first) 18.dp else 7.dp, 7.dp, 18.dp) else RoundedCornerShape(if (first) 18.dp else 7.dp, 18.dp, 18.dp, 7.dp)

/** Where every bubble is now, for the one that is held. */
internal object XcSpots { val at = HashMap<String, LayoutCoordinates>()
    fun of(k: String): Rect? = at[k]?.takeIf { it.isAttached }?.let { val p = it.positionInRoot(); Rect(p, Size(it.size.width.toFloat(), it.size.height.toFloat())) } }

@Composable
internal fun SurfBubble(m: XcMessage, group: Boolean, first: Boolean, light: Color, held: () -> Boolean, onReply: () -> Unit, onLong: () -> Unit, onDouble: () -> Unit, onReaction: (String) -> Unit, onPhoto: () -> Unit, onFilm: (XcRich.Film) -> Unit) {
    val mine = m.mine
    val pull = remember(m.id) { Animatable(0f) }
    val scope = rememberCoroutineScope(); val haptic = LocalHapticFeedback.current
    val poll = remember(m.text) { XcRich.pollOf(m.text) != null }
    val reacts = if (poll) m.reactions.filterKeys { it !in XcRich.votes } else m.reactions
    // Yours lifts out of the box you wrote it in; theirs comes out of its corner.
    val born = remember(m.key) { Animatable(if (System.currentTimeMillis() - m.at < 4_000 && m.key !in xcShown) 0f else 1f) }
    LaunchedEffect(m.key) { xcShown += m.key; if (born.value < 1f) born.animateTo(1f, surfSpring(0.46f, 0.74f)) }
    DisposableEffect(m.key) { onDispose { XcSpots.at.remove(m.key) } }
    Box(Modifier.fillMaxWidth().graphicsLayer {
        val v = born.value
        if (v != 1f) { transformOrigin = TransformOrigin(if (mine) 1f else 0f, 1f); val z = if (mine) 0.9f + 0.1f * v else 0.45f + 0.55f * v; scaleX = z; scaleY = z; alpha = (v * 3f).coerceIn(0f, 1f); translationY = (1f - v) * (if (mine) 74 else 26).dp.toPx(); translationX = if (mine) (v - 1f) * 70.dp.toPx() else 0f }
    }.padding(top = if (first) 7.dp else 2.dp, bottom = if (reacts.isNotEmpty()) 5.dp else 0.dp).pointerInput(m.id) {
        var buzzed = false; val hot = 58.dp.toPx(); var raw = 0f
        detectHorizontalDragGestures(onDragStart = { buzzed = false; raw = 0f },
            onDragEnd = { if (raw > hot) onReply(); scope.launch { pull.animateTo(0f, surfSpring(0.40f, 0.6f)) } }, onDragCancel = { scope.launch { pull.animateTo(0f, surfSpring(0.40f, 0.6f)) } }) { ch, dx ->
            if (dx > 0 || raw > 0f) { ch.consume(); raw = (raw + dx).coerceAtLeast(0f); val v = if (raw < hot) raw else hot + (raw - hot) * 0.3f; scope.launch { pull.snapTo(v.coerceAtMost(hot * 2)) } }
            if ((raw > hot) != buzzed) { buzzed = raw > hot; if (buzzed) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
        }
    }) {
        Box(Modifier.align(Alignment.CenterStart).padding(start = 8.dp).size(34.dp).graphicsLayer { val k = (pull.value / 56.dp.toPx()).coerceIn(0f, 1f); alpha = k; scaleX = 0.4f + 0.6f * k; scaleY = scaleX; rotationZ = (k - 1f) * 70f }.clip(CircleShape).background(Color(0x33FFFFFF)), Alignment.Center) { Icon(Icons.AutoMirrored.Filled.Reply, null, Modifier.size(19.dp), tint = Color.White) }
        Box(Modifier.fillMaxWidth().offset { IntOffset(pull.value.roundToInt(), 0) }, if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
            Column(Modifier.padding(start = if (mine) 54.dp else 0.dp, end = if (mine) 0.dp else 54.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                Box(Modifier.onGloballyPositioned { XcSpots.at[m.key] = it }.graphicsLayer { alpha = if (held()) 0f else 1f }) { SurfBody(m, group, first, light, true, onLong, onDouble, onReaction, onPhoto, onFilm) }
                if (reacts.isNotEmpty()) {
                    val label = reacts.entries.sortedByDescending { it.value.size }.joinToString("") { it.key } + reacts.values.sumOf { it.size }.let { if (it > 1) " $it" else "" }
                    val pop = remember(m.key) { Animatable(0f) }
                    LaunchedEffect(label) { pop.snapTo(0.3f); pop.animateTo(1f, surfSpring(0.36f, 0.45f)) }
                    Text(label, Modifier.layout { p0, c -> val p = p0.measure(c); val up = 7.dp.roundToPx(); layout(p.width, p.height - up) { p.place(0, -up) } }.padding(horizontal = 12.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value; alpha = if (held()) 0f else 1f }
                        .clip(CircleShape).background(XcSurf.Night).padding(2.dp).clip(CircleShape).background(Color(0xFF33292F)).clickable { reacts.entries.filter { XcStore.ME in it.value }.singleOrNull()?.let { onReaction(it.key) } ?: onLong() }.padding(horizontal = 8.dp, vertical = 2.dp), fontSize = 13.5.sp, color = Color.White)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SurfBody(m: XcMessage, group: Boolean, first: Boolean, light: Color, live: Boolean, onLong: () -> Unit = {}, onDouble: () -> Unit = {}, onReaction: (String) -> Unit = {}, onPhoto: () -> Unit = {}, onFilm: (XcRich.Film) -> Unit = {}) {
    val mine = m.mine
    val xctx = androidx.compose.ui.platform.LocalContext.current; val xtick by Extras.changed.collectAsState()
    val v2t = m.voice != null && remember(xtick) { Extras.on(xctx, "v2t") }   // 0.9.85 (an extra)
    val pic = remember(m.text) { XcRich.stickerId(m.text)?.let(::xcPic) }
    val gif = remember(m.text) { XcRich.gifOf(m.text) }
    val song = remember(m.text) { XcRich.songOf(m.text) }
    val film = remember(m.text) { XcRich.filmOf(m.text) }
    val poll = remember(m.text) { XcRich.pollOf(m.text) }
    val file = remember(m.text) { XcRich.fileOf(m.text) }
    val ctxF = LocalContext.current
    val big = remember(m.text) { if (m.reply == null && m.photo == null && m.voice == null) XcRich.bigEmojis(m.text) else 0 }
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val dip by animateFloatAsState(if (down) 0.97f else 1f, surfSpring(0.28f, 0.6f), label = "dip")
    fun Modifier.touch(tap: () -> Unit = {}) = if (!live) this else combinedClickable(src, null, onClick = tap, onLongClick = onLong, onDoubleClick = onDouble)
    val shape = shapeOf(mine, first)
    @Composable fun name() { if (group && !mine && first) Text(m.fromName, Modifier.padding(bottom = 1.dp), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = nameColor(m.fromName)) }
    Box(Modifier.graphicsLayer { scaleX = dip; scaleY = dip; transformOrigin = TransformOrigin(if (mine) 1f else 0f, 0.5f) }) {
        when {
            pic != null || gif != null || big > 0 -> Column(Modifier.touch().padding(vertical = 2.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                name()
                if (gif != null) Box {
                    AsyncImage(gif.first, if (gif.second) "Sticker" else "GIF", if (gif.second) Modifier.size(150.dp) else Modifier.width(236.dp).heightIn(min = 110.dp, max = 300.dp).clip(RoundedCornerShape(26.dp)).background(Color(0x14FFFFFF)), contentScale = if (gif.second) ContentScale.Fit else ContentScale.FillWidth)
                    if (!gif.second) Box(Modifier.align(Alignment.BottomEnd).padding(9.dp).clip(CircleShape).background(Color(0x8C000000)).padding(horizontal = 9.dp, vertical = 2.dp)) { XcMeta(m) }
                } else if (pic != null) XcPicView(pic, (if (pic.w > 150f) Modifier.size(210.dp, 145.dp).clip(RoundedCornerShape(26.dp)) else Modifier.size(136.dp)).semantics { contentDescription = "Sticker: ${pic.name}" })
                else Text(m.text.trim(), fontSize = (if (big == 1) 60 else 44).sp, lineHeight = (if (big == 1) 70 else 54).sp)
                if (gif?.second != false) Box(Modifier.clip(CircleShape).background(Color(0x8C000000)).padding(horizontal = 9.dp, vertical = 2.dp)) { XcMeta(m) }
            }
            song != null -> Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) { name(); SongCard(song, m, Modifier.touch()) }
            film != null -> Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) { name(); FilmCard(film, m, live, Modifier.touch()) { onFilm(film) } }
            file != null -> Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) { name(); FileCard(file, m, light, Modifier.clip(shape).touch { XcFiles.open(ctxF, file, m.at) }) }
            else -> Column(Modifier.widthIn(max = 300.dp).clip(shape).then(if (mine) Modifier.ink(light) else Modifier.background(Color(0xF22B2229))).touch { if (m.photo != null) onPhoto() }.then(if (m.photo != null && !m.viewOnce && m.reply == null) Modifier.padding(start = 5.dp, end = 5.dp, top = 3.dp, bottom = 5.dp) else Modifier.padding(start = 11.dp, end = 9.dp, top = 6.dp, bottom = 5.dp))) {
                name()
                if (m.forwarded) Row(Modifier.padding(bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.AutoMirrored.Filled.Forward, null, Modifier.size(13.dp), tint = Soft); Text(" Forwarded", fontSize = 12.sp, color = Soft) }
                m.reply?.let { q -> Column(Modifier.padding(top = 1.dp, bottom = 7.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x33000000)).padding(horizontal = 11.dp, vertical = 6.dp)) {
                    Text(q.who, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (mine) Color.White else androidx.compose.ui.graphics.lerp(light, Color.White, 0.4f), maxLines = 1)
                    Text(q.what, fontSize = 13.sp, color = Color(0xD1FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                m.photo?.let { p ->
                    if (m.viewOnce) XcOncePill(p.label)
                    else {
                        // An ordinary photo in its own shape; how long it still stays is on it.
                        val r = (if (p.ratio > 0f) p.ratio else 1.4f).coerceIn(0.62f, 1.9f); val w = if (r < 0.9f) 212.dp else 250.dp
                        Box(Modifier.padding(top = 2.dp, bottom = 5.dp).size(w, w / r).clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(XcSurf.deep(light, 0.6f), Color(0xFF241A21)))), Alignment.Center) {
                            if (p.file != null) AsyncImage(java.io.File(p.file), "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            else androidx.compose.material3.CircularProgressIndicator(Modifier.size(30.dp), color = Color.White, strokeWidth = 2.5.dp)
                            if (p.file != null && p.label.isNotBlank()) Text(p.label, Modifier.align(Alignment.BottomStart).padding(8.dp).clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 9.dp, vertical = 3.dp), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        }
                    }
                }
                m.voice?.let { v -> SurfVoice(m.id, v); if (v2t) XcVoiceText(m.id, v.file) }   // 0.9.85 (Voice to text, an extra)
                if (poll != null) PollCard(poll, m, light, live, onReaction)
                else if (m.text.isNotBlank()) SurfWords(XcRich.plain(m.text), m)
                if (m.text.isBlank() || poll != null) Box(Modifier.align(Alignment.End).padding(top = 3.dp, end = if (m.photo != null && !m.viewOnce) 8.dp else 0.dp)) { XcMeta(m) }
            }
        }
    }
}

/** 0.9.81: the words and their time. The bubble is only as wide as its longest line, and the time stands at the end of the last
 *  line when there is room, so a short message is a small bubble. */
@Composable
private fun SurfWords(words: String, m: XcMessage) {
    val seen = remember { arrayOfNulls<androidx.compose.ui.text.TextLayoutResult>(1) }
    androidx.compose.ui.layout.Layout({
        Text(words, fontSize = 15.5.sp, color = Color.White, lineHeight = 20.sp, onTextLayout = { seen[0] = it })
        XcMeta(m)
    }) { l, c ->
        val free = c.copy(minWidth = 0, minHeight = 0)
        val time = l[1].measure(free); val text = l[0].measure(free); val t = seen[0]; val gap = 9.dp.roundToPx()
        val rtl = t != null && t.lineCount > 0 && (0 until t.lineCount).any { t.getParagraphDirection(t.getLineStart(it)) == androidx.compose.ui.text.style.ResolvedTextDirection.Rtl }
        fun line(i: Int) = if (t == null || rtl) text.width else kotlin.math.ceil(t.getLineRight(i)).toInt()
        val n = t?.lineCount ?: 1
        val wide = (0 until n).maxOf { line(it) }.coerceAtMost(text.width); val last = line(n - 1)
        val beside = last + gap + time.width <= c.maxWidth
        val w = maxOf(if (beside) maxOf(wide, last + gap + time.width) else maxOf(wide, time.width), c.minWidth); val h = if (beside) maxOf(text.height, time.height) else text.height + time.height
        layout(w, h) { text.place(0, 0); time.place(w - time.width, h - time.height) }
    }
}

/** 0.9.81: a call in the chat, where it happened: which kind, how long, and a tap to call back when nobody answered. */
@Composable
internal fun SurfCallLine(r: com.example.streamnest.xconnect.XcCallRecord, light: Color, onCall: () -> Unit) {
    val mine = !r.incoming; val done = r.outcome == com.example.streamnest.xconnect.XcCallOutcome.Answered
    val missed = r.incoming && !done
    val long = (r.durationMs / 1000).let { s -> when { s < 60 -> if (s == 1L) "1 sec" else "$s secs"; s < 3600 -> (s / 60).let { if (it == 1L) "1 min" else "$it mins" }; else -> "${s / 3600} h ${s / 60 % 60} min" } }
    val note = when { done -> long; r.outcome == com.example.streamnest.xconnect.XcCallOutcome.Declined && r.incoming -> "Declined"; missed -> "Tap to call back"; r.outcome == com.example.streamnest.xconnect.XcCallOutcome.Busy -> "Busy"; r.outcome == com.example.streamnest.xconnect.XcCallOutcome.Cancelled -> "Cancelled"; else -> "No answer" }
    val kind = if (r.video) "video call" else "voice call"
    Box(Modifier.fillMaxWidth().padding(top = 7.dp), if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Row(Modifier.then(if (done) Modifier else Modifier.press(0.97f, onCall)).clip(shapeOf(mine, true)).then(if (mine) Modifier.ink(light) else Modifier.background(Color(0xF22B2229))).padding(start = 7.dp, end = 9.dp, top = 7.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(Color(0x2EFFFFFF)), Alignment.Center) { Icon(if (r.video) Icons.Outlined.Videocam else Icons.Outlined.Call, null, Modifier.size(22.dp), tint = if (missed) Color(0xFFFF6B74) else Color.White) }
            Column(Modifier.padding(start = 10.dp)) {
                Text(if (missed && r.outcome == com.example.streamnest.xconnect.XcCallOutcome.Missed) "Missed $kind" else kind.replaceFirstChar { it.uppercase() }, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(note, fontSize = 13.sp, color = Color(0xC7FFFFFF), maxLines = 1); Spacer(Modifier.width(22.dp))
                    Text(xcClock(r.at), fontSize = 11.sp, color = Soft, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun SurfVoice(id: String, v: XcVoice) {
    val on = XcVoicePlayer.playing == id
    val at = if (on) XcVoicePlayer.progress else 0f
    Row(Modifier.width(236.dp).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).xcPress { if (v.file == null) XcToast.show("This voice note is still loading") else XcVoicePlayer.toggle(id, v) }.clip(CircleShape).background(Color.White), Alignment.Center) { Icon(if (on) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (on) "Pause" else "Play", Modifier.size(24.dp), tint = Dark) }
        // The sticks stand up where the sound is; a finger on them moves through the note.
        Canvas(Modifier.weight(1f).padding(horizontal = 11.dp).height(34.dp).pointerInput(id, on) { if (on) awaitEachGesture { val d = awaitFirstDown(); d.consume(); XcVoicePlayer.seek(d.position.x / size.width); horizontalDrag(d.id) { it.consume(); XcVoicePlayer.seek(it.position.x / size.width) } } }) {
            val n = v.wave.size.coerceAtLeast(1); val gap = 2.4.dp.toPx(); val w = ((size.width - gap * (n - 1)) / n).coerceAtLeast(1.5f)
            v.wave.forEachIndexed { i, a -> val near = if (on) (1f - kotlin.math.abs(i + 0.5f - at * n) / 2.6f).coerceAtLeast(0f) else 0f
                val h = (size.height * (0.12f + 0.62f * a) * (1f + 0.55f * near)).coerceIn(3.dp.toPx(), size.height)
                drawRoundRect(if (on && (i + 0.5f) / n <= at) Color.White else Color(0x73FFFFFF), Offset(i * (w + gap), (size.height - h) / 2f), Size(w, h), CornerRadius(w / 2f)) }
        }
        if (on) Text(when (XcVoicePlayer.speed) { 1.5f -> "1.5x"; 2f -> "2x"; else -> "1x" }, Modifier.xcPress { XcVoicePlayer.nextSpeed() }.clip(CircleShape).background(Color(0x33FFFFFF)).padding(horizontal = 10.dp, vertical = 5.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
        else Text(durationLabel(v.durationMs), fontSize = 12.sp, color = Color(0xCCFFFFFF))
    }
}

/** 0.9.83 (C2), as in the preview: a file's name and size, how long it still stays (a ring that empties), "Expired" after. */
@Composable
private fun FileCard(f: XcRich.FileRef, m: XcMessage, light: Color, modifier: Modifier) {
    val ctx = LocalContext.current
    val getting by XcFiles.getting.collectAsState()
    val p = getting[f.id]
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(m.at) { while (true) { now = System.currentTimeMillis(); delay(60_000) } }
    val leftMs = XcFiles.KEEP_MS - (now - m.at); val gone = leftMs <= 0 && XcFiles.here(ctx, f) == null
    Column(modifier.width(252.dp).then(if (m.mine) Modifier.ink(light) else Modifier.background(Color(0xF22B2229))).padding(start = 11.dp, end = 11.dp, top = 10.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp, 54.dp).clip(RoundedCornerShape(13.dp)).background(Color(if (m.mine) 0x2BFFFFFF else 0x1FFFFFFF)), Alignment.Center) { Icon(Icons.Outlined.Description, null, Modifier.size(24.dp), tint = Color.White.copy(alpha = if (gone) 0.5f else 1f)) }
            Column(Modifier.weight(1f).padding(start = 11.dp)) {
                Text(f.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = if (gone) 0.6f else 1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(XcRich.sizeLabel(f.size), fontSize = 13.sp, color = Color(0xB8FFFFFF))
                Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (gone) Text("Expired", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color(0xA0FFFFFF))
                    else {
                        val h = (leftMs / 3_600_000L).coerceAtLeast(0); val part = (leftMs.toFloat() / XcFiles.KEEP_MS).coerceIn(0f, 1f)
                        Canvas(Modifier.size(14.dp)) { val w = 2.4.dp.toPx(); drawCircle(Color(0x40FFFFFF), style = androidx.compose.ui.graphics.drawscope.Stroke(w)); drawArc(Color.White, -90f, 360f * part, false, style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round)) }
                        Text(if (h >= 1) "  $h h left" else "  ${(leftMs / 60_000L).coerceAtLeast(1)} min left", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
            }
        }
        if (p != null) Box(Modifier.padding(top = 9.dp).fillMaxWidth().height(5.dp).clip(CircleShape).background(Color(0x33FFFFFF))) { Box(Modifier.fillMaxWidth(p.coerceIn(0.02f, 1f)).fillMaxHeight().clip(CircleShape).background(Color.White)) }
        Box(Modifier.align(Alignment.End).padding(top = 3.dp)) { XcMeta(m) }
    }
}

/** 0.9.83 (C2): a file on its way out, at the end of the chat, with how far it got. */
@Composable
internal fun SurfFileOut(o: XcFiles.Out, light: Color) {
    Box(Modifier.fillMaxWidth().padding(top = 4.dp), Alignment.CenterEnd) {
        Column(Modifier.width(252.dp).clip(shapeOf(true, true)).ink(light).padding(horizontal = 11.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(46.dp, 54.dp).clip(RoundedCornerShape(13.dp)).background(Color(0x2BFFFFFF)), Alignment.Center) { Icon(Icons.Outlined.Description, null, Modifier.size(24.dp), tint = Color.White) }
                Column(Modifier.weight(1f).padding(start = 11.dp)) {
                    Text(o.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(o.why ?: "Sending, ${XcRich.sizeLabel(o.size)}", fontSize = 13.sp, color = if (o.why != null) Color(0xFFFFB3AE) else Color(0xB8FFFFFF), maxLines = 2)
                }
            }
            val d by animateFloatAsState(o.done, surfSpring(0.5f), label = "out")
            if (o.why == null) Box(Modifier.padding(top = 9.dp).fillMaxWidth().height(5.dp).clip(CircleShape).background(Color(0x33FFFFFF))) { Box(Modifier.fillMaxWidth(d.coerceIn(0.02f, 1f)).fillMaxHeight().clip(CircleShape).background(Color.White)) }
        }
    }
}

@Composable
private fun SongCard(s: XcRich.Song, m: XcMessage, modifier: Modifier) {
    val ctx = LocalContext.current
    val now by MusicPlayer.now.collectAsState()
    val here = now.track?.id == "yt:" + s.id; val on = here && now.playing
    val art = "https://i.ytimg.com/vi/${s.id}/hqdefault.jpg"
    val turn = remember { Animatable(0f) }
    LaunchedEffect(on) { while (on) turn.animateTo(turn.value + 360f, tween(9_000, easing = androidx.compose.animation.core.LinearEasing)) }
    val round by animateFloatAsState(if (on) 1f else 0f, surfSpring(0.5f, 0.8f), label = "round")
    Box(modifier.width(264.dp).height(82.dp).clip(RoundedCornerShape(26.dp)).background(Color(0xFF2B2229))) {
        AsyncImage(art, null, Modifier.fillMaxSize().graphicsLayer { scaleX = 2.2f; scaleY = 2.2f; alpha = 0.75f; if (Build.VERSION.SDK_INT >= 31) renderEffect = androidx.compose.ui.graphics.BlurEffect(38f, 38f) }, contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color(0x7A0A080B)))
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(58.dp).graphicsLayer { rotationZ = turn.value % 360f; shape = RoundedCornerShape(lerp(16f, 50f, round.coerceIn(0f, 1f)).roundToInt()); clip = true }) { AsyncImage(art, null, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.36f; scaleY = 1.36f }, contentScale = ContentScale.Crop) }
            Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
                Text(s.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.by, fontSize = 13.sp, color = Color(0xCCFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                XcMeta(m)
            }
            Box(Modifier.size(42.dp).xcPress { if (here) MusicPlayer.toggle() else playSong(ctx, s.id, s.title, s.by) }.clip(CircleShape).background(Color.White), Alignment.Center) { Icon(if (on) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (on) "Pause" else "Play ${s.title}", Modifier.size(24.dp), tint = Dark) }
        }
    }
}

@Composable
private fun FilmCard(f: XcRich.Film, m: XcMessage, live: Boolean, modifier: Modifier, onGo: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(busy) { if (busy) { delay(9_000); busy = false } }
    Box(modifier.size(264.dp, 236.dp).clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(listOf(Color(0xFF3A2A33), Color(0xFF171217))))) {
        Icon(Icons.Outlined.Movie, null, Modifier.align(Alignment.Center).padding(bottom = 60.dp).size(46.dp), tint = Color(0x40FFFFFF))
        AsyncImage("https://images.metahub.space/background/medium/${f.id}/img", null, Modifier.fillMaxWidth().height(168.dp), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.25f to Color.Transparent, 0.66f to Color(0xFF1D161B), 1f to Color(0xFF1D161B))))
        Column(Modifier.align(Alignment.BottomStart).padding(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text(f.title, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis); XcMeta(m) }
            Row(Modifier.padding(top = 10.dp).fillMaxWidth().height(44.dp).xcPress { if (live && !busy) { busy = true; onGo() } }.clip(CircleShape).background(Color.White), Arrangement.Center, Alignment.CenterVertically) {
                if (busy) XcDots(Dark) else { Icon(Icons.Filled.PlayArrow, null, Modifier.size(22.dp), tint = Dark); Text(" Watch together", fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = Dark) }
            }
        }
    }
}

@Composable
private fun PollCard(p: XcRich.Poll, m: XcMessage, light: Color, live: Boolean, onVote: (String) -> Unit) {
    val all = p.options.indices.sumOf { m.reactions[XcRich.votes[it]]?.size ?: 0 }
    val haptic = LocalHapticFeedback.current
    Column(Modifier.width(262.dp)) {
        Text(p.ask, Modifier.padding(bottom = 4.dp), fontSize = 15.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
        p.options.forEachIndexed { i, o ->
            val who = m.reactions[XcRich.votes[i]].orEmpty(); val me = XcStore.ME in who
            val share by animateFloatAsState(if (all == 0) 0f else who.size / all.toFloat(), surfSpring(0.55f, 0.72f), label = "poll")
            Row(Modifier.padding(top = 6.dp).fillMaxWidth().heightIn(min = 44.dp).xcPress { if (live) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onVote(XcRich.votes[i]) } }.clip(RoundedCornerShape(16.dp)).background(Color(0x1FFFFFFF)).drawBehind { drawRect(if (m.mine) Color(0x3DFFFFFF) else XcSurf.deep(light, 0.66f), size = size.copy(width = size.width * share.coerceIn(0f, 1f))) }.padding(horizontal = 13.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(o, Modifier.weight(1f), fontSize = 14.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, color = Color.White)
                who.take(4).forEach { u -> val id = if (u == XcStore.ME) Social.me else u; Box(Modifier.padding(start = 1.dp).size(23.dp).clip(CircleShape).background(Color(0xFF1D161B)).padding(1.5.dp)) { XcAvatar(if (u == XcStore.ME) Social.myName.ifBlank { "Y" } else "•", Color(connectColor(id)), false, 20.dp, id) } }
                if (who.size > 4) Text(" ${who.size}", fontSize = 12.sp, color = Color.White)
                if (me) Icon(Icons.Filled.Check, "Your choice", Modifier.padding(start = 5.dp).size(17.dp), tint = Color.White)
            }
        }
    }
}

// ───────────── a held message ─────────────

/**
 * The message under the finger lifts, the rest steps back and blurs. Beside it only the reactions; what else it can do is at
 * the top. [v] is shared with the list behind (its blur).
 */
@Composable
internal fun BoxScope.SurfHold(target: XcMessage?, v: Animatable<Float, AnimationVector1D>, group: Boolean, first: Boolean, light: Color, acts: List<Triple<ImageVector, String, () -> Unit>>, onPick: (String) -> Unit, onMore: () -> Unit, onClose: () -> Unit) {
    var shown by remember { mutableStateOf<XcMessage?>(null) }
    var rect by remember { mutableStateOf(Rect.Zero) }
    val bits = remember { mutableStateListOf<Pair<Long, String>>() }
    LaunchedEffect(target) {
        if (target != null) { rect = XcSpots.of(target.key) ?: run { onClose(); return@LaunchedEffect }; shown = target; v.animateTo(1f, surfSpring(0.42f, 0.74f)) }
        else if (shown != null) { v.animateTo(0f, surfSpring(0.32f)); shown = null }
    }
    val m = shown
    val ctx = LocalContext.current; val den = LocalDensity.current
    BackHandler(target != null) { onClose() }
    BoxWithConstraints(Modifier.matchParentSize()) {
        var origin by remember { mutableStateOf(Offset.Zero) }
        val H = constraints.maxHeight.toFloat(); val W = constraints.maxWidth.toFloat()
        Spacer(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() })
        if (m != null) {
            val top = with(den) { WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx() + 150.dp.toPx() }
            val y0 = rect.top - origin.y; val y1 = y0.coerceIn(top, (H - rect.height - with(den) { 60.dp.toPx() }).coerceAtLeast(top)); val x0 = rect.left - origin.x
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = v.value.coerceIn(0f, 1f) }.background(Color(0x66050406)).pointerInput(Unit) { detectTapGestures { onClose() } })
            Box(Modifier.graphicsLayer { translationX = x0; translationY = lerp(y0, y1, v.value); val z = 1f + 0.035f * v.value; scaleX = z; scaleY = z; transformOrigin = TransformOrigin(if (m.mine) 1f else 0f, 0.5f) }.requiredWidthIn(max = with(den) { W.toDp() })) { SurfBody(m, group, first, light, false) }
            val favs = remember { XcEmojiFav.get(ctx) }; val all = remember(favs) { favs + reactionList.filter { it !in favs } }
            Row(Modifier.align(if (m.mine) Alignment.TopEnd else Alignment.TopStart).padding(horizontal = 12.dp).graphicsLayer { translationY = y1 - 66.dp.toPx(); val k = (v.value * 1.25f - 0.25f).coerceAtLeast(0f); scaleX = k; scaleY = k; alpha = (v.value * 3f - 1f).coerceIn(0f, 1f); transformOrigin = TransformOrigin(if (m.mine) 0.92f else 0.08f, 1f) }
                .xcGlass(CircleShape, Color(0xF7241B21)).padding(horizontal = 7.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.widthIn(max = 272.dp).horizontalScroll(rememberScrollState())) {
                    all.forEachIndexed { i, e ->
                        val pop = remember(m.key) { Animatable(0f) }; LaunchedEffect(m.key) { delay(50L + i.coerceAtMost(7) * 30L); pop.animateTo(1f, surfSpring(0.40f, 0.52f)) }
                        val mineToo = m.reactions[e]?.contains(XcStore.ME) == true
                        Box(Modifier.size(45.dp).graphicsLayer { val p = pop.value; scaleX = 0.2f + 0.8f * p; scaleY = scaleX; translationY = (1f - p) * 26.dp.toPx(); alpha = p.coerceIn(0f, 1f) }.clip(CircleShape).background(if (mineToo) Color(0x40FFFFFF) else Color.Transparent).xcPress { if (!mineToo) bits += List(7) { System.nanoTime() + it to e }; onPick(e) }, Alignment.Center) { Text(e, fontSize = 27.sp, maxLines = 1) }
                    }
                }
                Box(Modifier.padding(start = 3.dp).size(40.dp).xcPress(onMore).clip(CircleShape).background(Color(0x24FFFFFF)), Alignment.Center) { Icon(Icons.Filled.Add, "Any emoji", Modifier.size(22.dp), tint = Color.White) }
            }
            // 0.9.82: everything fits on the bar (it was cut at the right edge); what has no room goes under More.
            val room = with(den) { ((W.toDp() - 36.dp) / 62.dp).toInt() }.coerceAtLeast(3)
            val front = if (acts.size <= room) acts else acts.take(room - 1); val rest = if (acts.size <= room) emptyList() else acts.drop(room - 1)
            var more by remember(m.key) { mutableStateOf(false) }
            Row(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(horizontal = 10.dp, vertical = 5.dp).graphicsLayer { translationY = (v.value - 1f) * 130.dp.toPx() }.fillMaxWidth().height(64.dp).xcGlass(RoundedCornerShape(32.dp), Color(0xF7241B21)).padding(horizontal = 8.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                @Composable fun one(i: ImageVector, n: String, go: () -> Unit) = Column(Modifier.width(58.dp).xcPress(go).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) { Icon(i, null, Modifier.size(22.dp), tint = Color.White); Text(n, Modifier.padding(top = 3.dp), fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                front.forEach { (i, n, go) -> one(i, n, go) }
                if (rest.isNotEmpty()) one(Icons.Filled.MoreHoriz, "More") { more = !more }
            }
            androidx.compose.animation.AnimatedVisibility(more && rest.isNotEmpty(), Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 74.dp, end = 12.dp), enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(surfSpring(0.34f, 0.8f), 0.85f, TransformOrigin(1f, 0f)), exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut(surfSpring(0.3f), 0.9f, TransformOrigin(1f, 0f))) {
                Column(Modifier.width(210.dp).xcGlass(RoundedCornerShape(24.dp), Color(0xF7241B21)).padding(vertical = 6.dp)) {
                    rest.forEach { (i, n, go) -> Row(Modifier.fillMaxWidth().height(48.dp).xcPress { more = false; go() }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(i, null, Modifier.size(21.dp), tint = Color.White); Text(n, Modifier.padding(start = 14.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1) } }
                }
            }
        }
        // A few of them fly up from the message.
        bits.forEachIndexed { i, b -> key(b.first) {
            val p = remember { Animatable(0f) }
            LaunchedEffect(Unit) { delay(150L + (i % 7) * 26L); p.animateTo(1f, tween(1000, easing = LinearOutSlowInEasing)); bits.remove(b) }
            Text(b.second, Modifier.graphicsLayer { val k = i % 7; translationX = rect.center.x - origin.x - 14.dp.toPx() + kotlin.math.sin(k * 2.1f) * 62.dp.toPx() * p.value; translationY = rect.bottom - origin.y - (40 + k * 15).dp.toPx() * p.value - 20.dp.toPx(); rotationZ = (k - 3) * 16f * p.value; alpha = if (p.value == 0f) 0f else 1f - p.value }, fontSize = (15 + i % 3 * 5).sp)
        } }
    }
}

// ───────────── the name bar ─────────────

@Composable
internal fun SurfName(chat: XcChat, status: String, playing: Boolean, light: Color, onBack: () -> Unit, onInfo: () -> Unit, onCall: (Boolean) -> Unit) {
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        XcGlassIcon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", wide = 52.dp, onClick = onBack)
        Row(Modifier.weight(1f).padding(horizontal = 8.dp).height(56.dp).xcPress(onInfo).xcGlass().padding(start = 7.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).onGloballyPositioned { if (XcFly.x?.isRunning != true) it.positionInRoot().let { p -> XcFly.to = Rect(p, Size(it.size.width.toFloat(), it.size.height.toFloat())) } }.graphicsLayer { alpha = if (XcFly.who != null && (XcFly.x?.value ?: 0f) > 0.002f) 0f else 1f }) {
                XcAvatar(chat.name, Color(chat.color), chat.online && !chat.group, 42.dp, if (chat.group) "" else chat.peer) }
            Column(Modifier.weight(1f).padding(start = 11.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(chat.name, Modifier.weight(1f, fill = false), fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (chat.verified) Icon(Icons.Outlined.Verified, "Safety number verified", Modifier.padding(start = 4.dp).size(15.dp), tint = Color.White)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (playing) { XcSticks(colour = androidx.compose.ui.graphics.lerp(light, Color.White, 0.4f)); Spacer(Modifier.width(6.dp)) }
                    Text(status, fontSize = 12.5.sp, lineHeight = 16.sp, color = if (chat.typing.isNotEmpty()) androidx.compose.ui.graphics.lerp(light, Color.White, 0.4f) else Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (chat.typing.isNotEmpty()) { Spacer(Modifier.width(5.dp)); XcDots(androidx.compose.ui.graphics.lerp(light, Color.White, 0.4f), 4.dp) }
                }
            }
        }
        Row(Modifier.height(52.dp).xcGlass().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).xcPress { onCall(false) }, Alignment.Center) { Icon(Icons.Outlined.Call, "Voice call", Modifier.size(22.dp), tint = Color.White) }
            Box(Modifier.size(44.dp).xcPress { onCall(true) }, Alignment.Center) { Icon(Icons.Outlined.Videocam, "Video call", Modifier.size(24.dp), tint = Color.White) }
        }
    }
}

// ───────────── what the paperclip opens ─────────────

@Composable
internal fun SurfAttach(panels: SurfPanels, onPhoto: () -> Unit, onCamera: () -> Unit, onSong: () -> Unit, onFilm: () -> Unit, onPoll: () -> Unit, onRecent: ((android.net.Uri) -> Unit)? = null, onFile: (() -> Unit)? = null, onSticker: ((java.io.File) -> Unit)? = null) {
    Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 22.dp, bottom = 20.dp)) {
        if (onRecent != null) XcRecentStrip(onCamera = { panels.close(); onCamera() }) { u -> panels.close(); onRecent(u) }
        val l = listOf(Triple(Icons.Outlined.Image, "Photo", Color(0xFFB8435F)) to onPhoto, Triple(Icons.Outlined.PhotoCamera, "Camera", Color(0xFF6A5E70)) to onCamera, Triple(Icons.Outlined.MusicNote, "Song", Color(0xFF2F9F98)) to onSong,
            Triple(Icons.Outlined.Movie, "Film", Color(0xFFC4283A)) to onFilm, Triple(Icons.Outlined.BarChart, "Poll", Color(0xFFC98A1E)) to onPoll) +
            listOfNotNull(onFile?.let { Triple(Icons.Outlined.Description, "Any file", Color(0xFF3D6FB0)) to it })   // 0.9.83 (C2)
        l.chunked(3).forEachIndexed { r, row -> Row(Modifier.fillMaxWidth().padding(top = if (r > 0) 18.dp else 0.dp)) {
            row.forEachIndexed { c, (t, go) ->
                val pop = remember { Animatable(0f) }; LaunchedEffect(Unit) { delay(60L + (r * 3 + c) * 32L); pop.animateTo(1f, surfSpring(0.42f, 0.6f)) }
                Column(Modifier.weight(1f).graphicsLayer { val p = pop.value; scaleX = 0.6f + 0.4f * p; scaleY = scaleX; alpha = p.coerceIn(0f, 1f); translationY = (1f - p) * 26.dp.toPx() }.xcPress { panels.close(); go() }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(60.dp).clip(RoundedCornerShape(22.dp)).background(t.third), Alignment.Center) { Icon(t.first, null, Modifier.size(28.dp), tint = Color.White) }
                    Text(t.second, Modifier.padding(top = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White) }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        } }
        if (onSticker != null) XcStickerRow { f -> panels.close(); onSticker(f) }   // 0.9.85 (Your own stickers, an extra)
    }
}

@Composable
private fun Ask(text: String, hint: String, modifier: Modifier = Modifier, onText: (String) -> Unit) {
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0x17FFFFFF)).padding(horizontal = 17.dp, vertical = 15.dp)) {
        if (text.isEmpty()) Text(hint, color = Soft, fontSize = 16.sp)
        BasicTextField(text, onText, Modifier.fillMaxWidth(), singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(XcSurf.mine))
    }
}

private class Found(val id: String, val title: String, val line: String, val art: String?, val series: Boolean = false)

@Composable
private fun FoundRow(f: Found, tall: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().xcPress(onClick).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box((if (tall) Modifier.size(46.dp, 66.dp) else Modifier.size(52.dp)).clip(RoundedCornerShape(14.dp)).background(Color(0x1FFFFFFF))) { AsyncImage(f.art, null, Modifier.fillMaxSize().graphicsLayer { if (!tall) { scaleX = 1.36f; scaleY = 1.36f } }, contentScale = ContentScale.Crop) }
        Column(Modifier.weight(1f).padding(start = 13.dp)) { Text(f.title, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(f.line, fontSize = 13.sp, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** Pick a song: what plays, what you played, or a search. */
@Composable
internal fun ColumnScope.SurfSongPick(onPick: (String, String, String) -> Unit) {
    var q by remember { mutableStateOf("") }
    val now by MusicPlayer.now.collectAsState(); val recent by MusicPlayer.recent.collectAsState()
    fun row(t: LiveServer.Track) = t.id.takeIf { it.startsWith("yt:") }?.removePrefix("yt:")?.let { Found(it, t.title, t.artist, "https://i.ytimg.com/vi/$it/hqdefault.jpg") }
    val mine = remember(now.track, recent) { (listOfNotNull(now.track) + recent).mapNotNull(::row).distinctBy { it.id }.take(20) }
    var hits by remember { mutableStateOf<List<Found>?>(null) }
    LaunchedEffect(q) { if (q.trim().length < 2) { hits = null; return@LaunchedEffect }; delay(350); hits = runCatching { YtMusic.search(q.trim(), "songs").items }.getOrDefault(emptyList()).filter { it.kind == YtmKind.SONG || it.kind == YtmKind.VIDEO }.take(25).map { Found(it.id, it.title, it.subtitle.substringBefore(" • ").ifBlank { it.subtitle }, "https://i.ytimg.com/vi/${it.id}/hqdefault.jpg") } }
    Text("Send a song", Modifier.padding(bottom = 12.dp), fontSize = 21.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, color = Color.White)
    Ask(q, "Search songs") { q = it.take(60) }
    val l = hits ?: mine
    if (l.isEmpty()) Text(if (hits != null) "Nothing found" else "Search for a song to send it", Modifier.padding(20.dp), fontSize = 14.sp, color = Soft)
    LazyColumn(Modifier.padding(top = 8.dp).height(360.dp)) { items(l, key = { it.id }) { f -> FoundRow(f, false) { onPick(f.id, f.title, f.line) } } }
}

/** Pick a film or a series: what you were watching, or a search. */
@Composable
internal fun ColumnScope.SurfFilmPick(onPick: (Boolean, String, String) -> Unit) {
    var q by remember { mutableStateOf("") }
    val mine = remember { Public.vm?.progress?.value.orEmpty().filter { it.key.startsWith("tt") }.map { val id = it.key.substringBefore(':'); Found(id, it.title.substringBefore("  S"), if (it.key.contains(':')) "Series" else "Film", "https://images.metahub.space/poster/medium/$id/img", it.key.contains(':')) }.distinctBy { it.id }.take(20) }
    var hits by remember { mutableStateOf<List<Found>?>(null) }
    LaunchedEffect(q) {
        if (q.trim().length < 2) { hits = null; return@LaunchedEffect }; delay(400)
        hits = withContext(Dispatchers.IO) { listOf("movie", "series").flatMap { t -> runCatching { Api.fetch<CatalogResponse>("https://v3-cinemeta.strem.io/catalog/$t/top/search=${android.net.Uri.encode(q.trim())}.json").metas }.getOrDefault(emptyList()).filter { it.id.startsWith("tt") }.take(12) } }
            .map { Found(it.id, it.name, listOfNotNull(if (it.type == "series") "Series" else "Film", it.releaseInfo).joinToString(", "), "https://images.metahub.space/poster/medium/${it.id}/img", it.type == "series") }.distinctBy { it.id }.sortedByDescending { it.title.startsWith(q.trim(), true) }
    }
    Text("Send a film", Modifier.padding(bottom = 12.dp), fontSize = 21.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, color = Color.White)
    Ask(q, "Search films and series") { q = it.take(60) }
    val l = hits ?: mine
    if (l.isEmpty()) Text(if (hits != null) "Nothing found" else "Search for a film to send it", Modifier.padding(20.dp), fontSize = 14.sp, color = Soft)
    LazyColumn(Modifier.padding(top = 8.dp).height(360.dp)) { items(l, key = { it.id }) { f -> FoundRow(f, true) { onPick(f.series, f.id, f.title) } } }
}

@Composable
internal fun ColumnScope.SurfPollMake(onSend: (String, List<String>) -> Unit) {
    var ask by remember { mutableStateOf("") }
    val o = remember { mutableStateListOf("", "") }
    Text("Make a poll", Modifier.padding(bottom = 12.dp), fontSize = 21.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, color = Color.White)
    Ask(ask, "Ask something") { ask = it.take(120) }
    o.forEachIndexed { i, t -> Ask(t, "Choice ${i + 1}", Modifier.padding(top = 9.dp)) { o[i] = it.take(60); if (i == o.lastIndex && it.isNotBlank() && o.size < 4) o += "" } }
    val ok = ask.isNotBlank() && o.count { it.isNotBlank() } >= 2
    val k by animateFloatAsState(if (ok) 1f else 0.4f, surfSpring(0.3f), label = "send")
    Box(Modifier.padding(top = 16.dp).fillMaxWidth().height(52.dp).graphicsLayer { alpha = k }.xcPress { if (ok) onSend(ask, o.filter { it.isNotBlank() }) }.clip(CircleShape).background(Color.White), Alignment.Center) { Text("Send poll", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Dark) }
}

/** "Watch together" on a film card: everyone in the chat is told, Xstream opens the film and the room starts with it. */
internal suspend fun surfWatch(ctx: Context, chatId: String, f: XcRich.Film) {
    val c = Social.chats.value.firstOrNull { it.id == chatId } ?: Social.chat(chatId)
    val r = c?.let { withContext(Dispatchers.IO) { Social.nowTogether(Meta(id = f.id, type = f.type, name = f.title.substringBeforeLast(" ("), poster = "https://images.metahub.space/poster/medium/${f.id}/img"), it.members) } }
    if (r == null) { XcToast.show("Couldn't start. Check the connection"); return }
    SocialIntent.plan.value = r
    runCatching { ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
internal fun SurfQuick(muted: Boolean, group: Boolean, onCall: (Boolean) -> Unit, onSearch: () -> Unit, onMute: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        @Composable fun b(i: ImageVector, t: String, on: Boolean = false, go: () -> Unit) = Column(Modifier.weight(1f).height(74.dp).xcPress(go).clip(RoundedCornerShape(26.dp)).background(if (on) Color.White else Color(0x1FFFFFFF)), Arrangement.Center, Alignment.CenterHorizontally) { Icon(i, null, Modifier.size(24.dp), tint = if (on) Dark else Color.White); Text(t, Modifier.padding(top = 5.dp), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = if (on) Dark else Color.White) }
        if (!group) { b(Icons.Outlined.Call, "Call") { onCall(false) }; b(Icons.Outlined.Videocam, "Video") { onCall(true) } }
        b(Icons.Outlined.Search, "Search", go = onSearch)
        b(if (muted) Icons.Outlined.NotificationsOff else Icons.Outlined.Notifications, if (muted) "Muted" else "Mute", muted, onMute)
    }
}

/** 0.9.83 (C6): your newest photos above the attach buttons, as in the preview. The photo permission is asked only when you
 *  tap the first tile; without it the strip just offers that tile, and Photo and Camera work as before. */
object XcRecent {
    fun allowed(ctx: android.content.Context): Boolean {
        fun has(p: String) = androidx.core.content.ContextCompat.checkSelfPermission(ctx, p) == android.content.pm.PackageManager.PERMISSION_GRANTED
        return if (android.os.Build.VERSION.SDK_INT >= 33) has(android.Manifest.permission.READ_MEDIA_IMAGES) || android.os.Build.VERSION.SDK_INT >= 34 && has("android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
        else has(android.Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    val ask: Array<String> get() = when {
        android.os.Build.VERSION.SDK_INT >= 34 -> arrayOf(android.Manifest.permission.READ_MEDIA_IMAGES, "android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
        android.os.Build.VERSION.SDK_INT >= 33 -> arrayOf(android.Manifest.permission.READ_MEDIA_IMAGES)
        else -> arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    /** The newest [n] photos on the phone (only ids, read in the background). */
    fun newest(ctx: android.content.Context, n: Int = 24): List<android.net.Uri> = runCatching {
        val base = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        ctx.contentResolver.query(base, arrayOf(android.provider.MediaStore.Images.Media._ID), null, null, "${android.provider.MediaStore.Images.Media.DATE_ADDED} DESC")?.use { c ->
            val out = ArrayList<android.net.Uri>(); while (c.moveToNext() && out.size < n) out += android.content.ContentUris.withAppendedId(base, c.getLong(0)); out
        }.orEmpty()
    }.getOrDefault(emptyList())
}

@Composable
private fun XcRecentStrip(onCamera: () -> Unit, onPick: (android.net.Uri) -> Unit) {
    val ctx = LocalContext.current
    var ok by remember { mutableStateOf(XcRecent.allowed(ctx)) }
    val photos by produceState(emptyList<android.net.Uri>(), ok) { if (ok) value = withContext(kotlinx.coroutines.Dispatchers.IO) { XcRecent.newest(ctx) } }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { ok = XcRecent.allowed(ctx) }
    LazyRow(Modifier.fillMaxWidth().padding(bottom = 18.dp).clip(RoundedCornerShape(26.dp)), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item("cam") {
            Box(Modifier.size(84.dp, 104.dp).clip(RoundedCornerShape(21.dp)).background(Color(0x1FFFFFFF)).xcPress(onCamera).semantics { contentDescription = "Camera" }, Alignment.Center) { Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(30.dp), tint = Color.White) }
        }
        if (!ok) item("ask") {
            Column(Modifier.size(124.dp, 104.dp).clip(RoundedCornerShape(21.dp)).background(Color(0x1FFFFFFF)).xcPress { runCatching { ask.launch(XcRecent.ask) } }.padding(10.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.Image, null, Modifier.size(26.dp), tint = Color.White)
                Text("Recent photos", Modifier.padding(top = 6.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
            }
        }
        items(photos, key = { it.toString() }) { u ->
            Box(Modifier.size(84.dp, 104.dp).clip(RoundedCornerShape(21.dp)).background(Color(0x14FFFFFF)).xcPress { onPick(u) }.semantics { contentDescription = "Send this photo" }) {
                AsyncImage(coil.request.ImageRequest.Builder(ctx).data(u).size(252, 312).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
    }
}
