package com.example.streamnest

// 0.9.25 Liquid glass theme: the glass tab bar, the endless Home deck, the Island and the Chats tab.
// Only used when Settings › Layout › Theme › Liquid glass is on; every other theme is unchanged.

import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** The screen-wide backdrop that the bars, the Island and sheets bend. null = not in the Liquid glass theme. */
val LocalLiquidBackdrop = staticCompositionLocalOf<Backdrop?> { null }

// ───────────────────────────── tab bar ─────────────────────────────

private data class LiquidSlot(val tab: Int, val label: String, val icon: ImageVector?)

/**
 * Home · Search · Music · Chats · Me. The glass lens follows your finger and the tab is chosen when you lift it.
 * Music opens Xstream Music. Hides while you scroll down ([hide] 0 = shown, 1 = hidden).
 */
@Composable
fun LiquidTabBar(tab: Int, hide: State<Float>, initial: String, onTab: (Int) -> Unit, onMusic: () -> Unit, modifier: Modifier = Modifier) {
    // 0.9.26 (rewritten): the selector is a glass drop measured on the real icons (always centred under them). It follows
    // the finger, stretches in the direction it moves and settles with a spring; the tab is chosen when you lift.
    // The bar slides away while you scroll down, inside a chat, and while the keyboard is open.
    val backdrop = LocalLiquidBackdrop.current
    val slots = remember {
        listOf(LiquidSlot(0, "Home", Icons.Outlined.Home), LiquidSlot(1, "Search", Icons.Outlined.Search), LiquidSlot(-1, "Music", Icons.Outlined.MusicNote),
            LiquidSlot(4, "Connect", Icons.Outlined.ChatBubbleOutline), LiquidSlot(3, "Me", null))
    }
    val selected = slots.indexOfFirst { it.tab == tab }.coerceAtLeast(0)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val threadOpen by LiquidChrome.threadOpen.collectAsState()
    val ime = androidx.compose.foundation.layout.WindowInsets.ime.getBottom(density) > 0
    val away by animateFloatAsState(if (threadOpen || ime) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 420f), label = "barAway")
    // Centre x of every slot, measured after layout (px, inside the bar).
    val centers = remember { mutableStateMapOf<Int, Float>() }
    val widths = remember { mutableStateMapOf<Int, Float>() }
    val iconX = remember { mutableStateMapOf<Int, Float>() }   // 0.9.35: icon centres (screen x), for the red half-moon
    var rowX by remember { mutableFloatStateOf(0f) }
    var slotW by remember { mutableFloatStateOf(0f) }
    val x = remember { Animatable(Float.NaN) }
    var dragging by remember { mutableStateOf(false) }
    var lastX by remember { mutableFloatStateOf(0f) }
    var velocity by remember { mutableFloatStateOf(0f) }   // px per frame, smoothed (stretch)
    val press by animateFloatAsState(if (dragging) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = 520f), label = "dropPress")
    val settle = spring<Float>(dampingRatio = 0.68f, stiffness = 360f)
    fun target(i: Int) = centers[i] ?: Float.NaN
    LaunchedEffect(selected, centers[selected]) {
        val t = target(selected)
        if (t.isNaN() || dragging) return@LaunchedEffect
        if (x.value.isNaN()) x.snapTo(t) else x.animateTo(t, settle)
    }
    // Stretch decays back to round when the drop stops.
    LaunchedEffect(Unit) { while (true) { withFrameNanos { }; velocity *= 0.82f; val v = x.value; if (!v.isNaN()) { if (lastX == 0f) lastX = v; velocity += (v - lastX) * 0.18f; lastX = v } } }
    fun nearest(px: Float): Int = centers.entries.minByOrNull { abs(it.value - px) }?.key ?: selected
    fun choose(i: Int) {
        val s = slots[i]
        if (s.tab == -1) { onMusic(); scope.launch { target(selected).takeIf { !it.isNaN() }?.let { x.animateTo(it, settle) } } }
        else { onTab(s.tab); scope.launch { target(i).takeIf { !it.isNaN() }?.let { x.animateTo(it, settle) } } }
    }
    // 0.9.26b: icons only, in a compact pill centred at the bottom.
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 14.dp)
        .graphicsLayer { translationY = maxOf(hide.value, away) * (size.height + 60.dp.toPx()); alpha = 1f - away * 0.6f }, Alignment.Center) {
        Box(Modifier.width((slots.size * 56 + 84).dp).height(62.dp)
            .shadow(24.dp, RoundedCornerShape(31.dp), ambientColor = Color.Black, spotColor = Color.Black)
            .clip(RoundedCornerShape(31.dp))
            // 0.9.34: thicker glass (stronger bend, light edge on top) instead of a dark tinted pill.
            // 0.9.35: frosted enough that the icons always read (the page no longer shows through as clear text).
            .liquidGlass(backdrop, 31.dp, tint = Color(0xA60C0C11), level = 1f, blur = 24.dp, chroma = 0.04f)
            .border(1.dp, Brush.verticalGradient(listOf(Color(0x59FFFFFF), Color(0x14FFFFFF), Color(0x26FFFFFF))), RoundedCornerShape(31.dp))
            .padding(horizontal = 6.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startI = nearest(down.position.x)
                    var moved = false
                    dragging = true
                    scope.launch { if (x.value.isNaN()) x.snapTo(down.position.x); x.animateTo(down.position.x.coerceIn(target(0).takeIf { !it.isNaN() } ?: 0f, target(slots.lastIndex).takeIf { !it.isNaN() } ?: size.width.toFloat()), spring(dampingRatio = 0.8f, stiffness = 900f)) }
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        if (abs(ch.position.x - down.position.x) > 6.dp.toPx()) moved = true
                        if (moved) {
                            ch.consume()
                            val lo = target(0).takeIf { !it.isNaN() } ?: 0f
                            val hi = target(slots.lastIndex).takeIf { !it.isNaN() } ?: size.width.toFloat()
                            // past the ends the drop rubber-bands instead of stopping dead
                            val raw = ch.position.x
                            val band = when { raw < lo -> lo - (lo - raw) * 0.25f; raw > hi -> hi + (raw - hi) * 0.25f; else -> raw }
                            scope.launch { x.snapTo(band) }
                        }
                    }
                    dragging = false
                    choose(if (moved) nearest(x.value) else startI)
                }
            }) {
            // The drop: a brighter glass lens under the chosen icon; it grows while held and stretches as it moves.
            // 0.9.31: the drop takes the width of the chosen tab (which opens up to show its name) and has a red tint.
            val dropPx by animateFloatAsState(((if (dragging) slotW else widths[selected] ?: slotW) - with(density) { 6.dp.toPx() }).coerceAtLeast(0f),
                spring(dampingRatio = 0.75f, stiffness = 420f), label = "dropW")
            if (!x.value.isNaN() && slotW > 0f) {
                val w = with(density) { dropPx.toDp() }
                Box(Modifier.width(w).fillMaxHeight().padding(vertical = 6.dp)
                    .graphicsLayer {
                        translationX = x.value - dropPx / 2f
                        val st = (abs(velocity) / 40f).coerceAtMost(0.35f)
                        scaleX = 1f + 0.10f * press + st
                        scaleY = 1f + 0.10f * press - st * 0.45f
                    }
                    .clip(RoundedCornerShape(25.dp))
                    // 0.9.34: clear, thick glass lens (no red fill); the red is a small bar underneath.
                    // 0.9.35: a thick clear lens like the reference videos: frosted inside so the label reads, bright rim,
                    // a specular sheen on top, a darker lower edge; it swells while pressed and stretches while it moves.
                    .liquidGlass(backdrop, 25.dp, tint = Color(0x2EFFFFFF), level = 1f, blur = 14.dp, chroma = 0.07f + 0.04f * press)
                    .background(Brush.verticalGradient(0f to Color(0x40FFFFFF), 0.35f to Color(0x0AFFFFFF), 0.8f to Color.Transparent, 1f to Color(0x1A000000)))
                    .border(1.4.dp, Brush.verticalGradient(listOf(Color(0xA6FFFFFF), Color(0x1AFFFFFF), Color(0x0DFFFFFF), Color(0x59FFFFFF))), RoundedCornerShape(25.dp)))
                // 0.9.35: a small red half-moon under the chosen tab's ICON only (not under its name), with a glow.
                val iconAt = iconX[if (dragging) -1 else selected]?.minus(rowX)
                val moonX by animateFloatAsState(if (dragging || iconAt == null) x.value else iconAt, spring(dampingRatio = 0.7f, stiffness = 500f), label = "moon")
                Box(Modifier.align(Alignment.BottomStart).padding(bottom = 2.dp).width(20.dp).height(5.dp)
                    .graphicsLayer { translationX = moonX - 10.dp.toPx(); alpha = 1f - 0.4f * press; scaleX = 1f + 0.3f * press }
                    .shadow(8.dp, RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp), ambientColor = Color(0xFFFF1A2B), spotColor = Color(0xFFFF1A2B))
                    .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFFFF3B4A), Color(0xFFC00812)))))
            }
            Row(Modifier.fillMaxSize().onGloballyPositioned { slotW = it.size.width / slots.size.toFloat(); rowX = it.positionInRoot().x }) {
                slots.forEachIndexed { i, s ->
                    val near = if (x.value.isNaN() || slotW <= 0f) (if (i == selected) 1f else 0f)
                        else (1f - abs(x.value - (target(i).takeIf { !it.isNaN() } ?: 0f)) / slotW).coerceIn(0f, 1f)
                    val open = i == selected && !dragging
                    val wgt by animateFloatAsState(if (open) 2.3f else 1f, spring(dampingRatio = 0.78f, stiffness = 380f), label = "slotW$i")
                    Row(Modifier.weight(wgt).fillMaxHeight().onGloballyPositioned { c -> centers[i] = c.positionInParent().x + c.size.width / 2f; widths[i] = c.size.width.toFloat() },
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        val tint = lerp(Color(0x99FFFFFF), Color.White, near)
                        Box(Modifier.size(30.dp).onGloballyPositioned { c -> iconX[i] = c.positionInRoot().x + c.size.width / 2f }
                            .graphicsLayer { val sc = 1f + 0.14f * near; scaleX = sc; scaleY = sc }, Alignment.Center) {
                            if (s.icon != null) Icon(s.icon, s.label, Modifier.size(26.dp), tint = tint)
                            else {
                                // 0.9.32: your own profile picture (photo, GIF or video), like on the Me page.
                                val pvm = Public.vm
                                val prof = pvm?.current?.collectAsState()?.value
                                if (pvm != null && prof != null) ProfileAvatar(pvm, prof, 27.dp, Modifier.clip(CircleShape), animate = true)
                                else Box(Modifier.size(27.dp).clip(CircleShape).background(Color(0xFFD81B60)), Alignment.Center) {
                                    Text(initial.take(1).uppercase(), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                }
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(open, enter = androidx.compose.animation.fadeIn(tween(220)) + androidx.compose.animation.expandHorizontally(spring(dampingRatio = 0.8f, stiffness = 420f)),
                            exit = androidx.compose.animation.fadeOut(tween(120)) + androidx.compose.animation.shrinkHorizontally(tween(160))) {
                            Text(s.label, Modifier.padding(start = 7.dp), fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** 0.9.26: what the Liquid glass chrome (tab bar, Island) should step aside for. */
object LiquidChrome {
    val threadOpen = kotlinx.coroutines.flow.MutableStateFlow(false)
}

// ───────────────────────────── Home deck ─────────────────────────────

private const val PEEK = 15

/**
 * The endless deck: cards behind peek out on the right; a swiped card slides left, fades and goes to the back.
 * The page is tinted by the front poster. Watch Now is real glass with jelly physics.
 */
@Composable
internal fun LiquidDeck(vm: AppViewModel, items: List<DeckItem>, onScreen: State<Boolean>, onOpen: (Meta) -> Unit) {
    if (items.isEmpty()) return
    val n = items.size
    val p = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var held by remember { mutableStateOf(false) }
    val myList by vm.myList.collectAsState()
    val front = (((p.value.roundToInt() % n) + n) % n)
    val frontArt = items[front].meta.let { backdropOf(it) ?: it.poster }
    val cover by rememberMusicCover(frontArt)
    LaunchedEffect(cover) { if (cover.found) Liquid.tint.value = cover.deep }
    // 0.9.52: the card at rest in front has its link looked up, so its page opens ready.
    LaunchedEffect(front, onScreen.value) { if (onScreen.value) LookAhead.peek(vm, items[front].meta, 1_500) }
    fun go(k: Float) { scope.launch { p.animateTo(k, spring(dampingRatio = 0.86f, stiffness = 260f)) } }
    LaunchedEffect(onScreen.value, held, n) {
        if (!onScreen.value || n < 2) return@LaunchedEffect
        while (true) { delay(6500); if (!held) go(p.value.roundToInt() + 1f) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        val density = LocalDensity.current
        val cardWdp = maxWidth - (PEEK * 2.4f).dp
        val cardW = with(density) { cardWdp.toPx() }
        val cardHdp = cardWdp * 1.3f
        val peekPx = with(density) { PEEK.dp.toPx() }
        Box(Modifier.fillMaxWidth().height(cardHdp)
            .pointerInput(n, cardW) {
                val vt = VelocityTracker()
                var start = 0f
                detectHorizontalDragGestures(
                    onDragStart = { held = true; start = p.value; vt.resetTracking(); scope.launch { p.stop() } },
                    onDragEnd = {
                        held = false
                        val v = vt.calculateVelocity().x
                        val projected = p.value - (v * 0.18f) / (cardW * 0.85f)
                        go(projected.coerceIn(start - 1f, start + 1f).roundToInt().toFloat())
                    },
                    onDragCancel = { held = false; go(p.value.roundToInt().toFloat()) },
                ) { ch, dx ->
                    ch.consume(); vt.addPosition(ch.uptimeMillis, ch.position)
                    scope.launch { p.snapTo(p.value - dx / (cardW * 0.85f)) }
                }
            }) {
            for (i in 0 until n) {
                // d: 0 = in front, 1.. = behind (peeking right), -1 = slid off to the left.
                var d = ((i - p.value) % n + n) % n
                if (d > n - 1) d -= n
                if (d < -1.15f || d > 3.2f) continue
                val item = items[i]
                Box(Modifier.zIndex(20f - abs(d) * 4f - if (d < 0) 1f else 0f).width(cardWdp).height(cardHdp)
                    .graphicsLayer {
                        translationX = if (d < 0) d * (cardW - 8f) else d.coerceAtMost(3f) * peekPx
                        val s = if (d < 0) 1f + d * 0.06f else 1f - d.coerceAtMost(3f) * 0.075f
                        scaleX = s; scaleY = s
                        alpha = if (d < 0) (1f + d).coerceIn(0f, 1f) else 1f
                        transformOrigin = TransformOrigin(1f, 0.5f)
                    }) {
                    DeckCard(item, d, item.meta.id in myList.map { it.id }, onOpen, onList = { vm.toggleList(item.meta) }, front = abs(d) < 0.5f)
                }
            }
        }
        // Dots under the deck.
        Row(Modifier.align(Alignment.BottomCenter).offset(y = 18.dp).width(cardWdp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
            for (i in 0 until n.coerceAtMost(8)) {
                val on = i == front % 8
                val w by animateFloatAsState(if (on) 16f else 5f, spring(dampingRatio = 0.8f, stiffness = 400f), label = "dot")
                Box(Modifier.size(w.dp, 5.dp).clip(CircleShape).background(Color.White.copy(alpha = if (on) 0.9f else 0.3f)))
            }
        }
    }
    Spacer(Modifier.height(24.dp))
}

@Composable
private fun DeckCard(item: DeckItem, d: Float, inList: Boolean, onOpen: (Meta) -> Unit, onList: () -> Unit, front: Boolean = true) {
    val m = item.meta
    val art = remember(m.id) { backdropOf(m)?.takeIf { m.posterShape == "landscape" } ?: m.poster ?: backdropOf(m) }
    val cardBackdrop = rememberBackdrop()
    val at = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val words = m.name.uppercase().split(" ").filter { it.isNotBlank() }
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(26.dp)).border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(26.dp))
        .onGloballyPositioned { at[0] = it }.clickable {
            // The film page grows out of this card.
            at[0]?.takeIf { it.isAttached }?.let { PosterOrigin.rect = it.boundsInRoot(); PosterOrigin.at = System.currentTimeMillis() }
            onOpen(m)
        }) {
        // What the glass buttons bend: the poster and its shading.
        // 0.9.26: only the front card records its poster for real glass; the cards behind use light glass (the lag).
        Box(Modifier.fillMaxSize().then(if (front) Modifier.backdropSource(cardBackdrop) else Modifier)) {
            AsyncImage(hiResArt(art), m.name, Modifier.fillMaxSize().graphicsLayer { translationX = d.coerceIn(-1f, 1f) * -28.dp.toPx(); scaleX = 1.12f; scaleY = 1.12f },
                contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x33000000), 0.45f to Color.Transparent, 1f to Color(0xCC000000))))
        }
        Row(Modifier.padding(14.dp).clip(RoundedCornerShape(50)).background(Color(0x8C000000)).border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AutoAwesome, null, Modifier.size(13.dp), tint = Color.White)
            Text(if (item.catalog == AIDEN_PICK) "Aiden picked for you" else item.catalog.ifBlank { "Picked for you" },
                Modifier.padding(start = 6.dp), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp)) {
            val big = if (words.size > 2) 38.sp else 50.sp
            words.take(4).forEach { w ->
                Text(w, fontSize = big, lineHeight = big * 0.9f, fontWeight = FontWeight.Black, color = Color.White, maxLines = 1,
                    style = TextStyle(shadow = Shadow(Color(0x99000000), blurRadius = 30f)))
            }
            val info = listOfNotNull(m.releaseInfo?.take(4), m.genres?.take(2)?.joinToString(" · ")).joinToString(" · ")
            if (info.isNotBlank()) Text(info, Modifier.padding(top = 8.dp), fontSize = 12.sp, color = Color(0xBFFFFFFF), fontWeight = FontWeight.Medium)
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Watch Now: real glass that bends the poster, with jelly physics.
                Row(Modifier.weight(1f).height(52.dp)
                    .jelly { pendingDetailPlay.value = m.id; onOpen(m) }
                    .liquidGlass(if (front) cardBackdrop else null, 26.dp, tint = Color(0x1FFFFFFF), level = 1f, blur = 2.dp),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.PlayArrow, null, Modifier.size(22.dp), tint = Color.White)
                    Text("Watch Now", Modifier.padding(start = 6.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
                Box(Modifier.size(52.dp).jelly(onList).liquidGlass(if (front) cardBackdrop else null, 26.dp, tint = Color(0x1FFFFFFF), level = 0.6f, blur = 2.dp), Alignment.Center) {
                    Icon(if (inList) Icons.Default.Check else Icons.Default.Add, if (inList) "Remove from My List" else "Add to My List", Modifier.size(24.dp), tint = Color.White)
                }
            }
        }
        // Cards behind are darker.
        if (d != 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (d < 0) (-d * 0.55f).coerceAtMost(0.55f) else (d * 0.3f).coerceAtMost(0.62f))))
    }
}

/** The page colour taken from the front poster, as a soft gradient behind Home. */
@Composable
fun LiquidPageTint(modifier: Modifier = Modifier) {
    val t by Liquid.tint.collectAsState()
    val c by animateColorAsState(t, tween(900), label = "pageTint")
    Box(modifier.fillMaxSize().background(Brush.verticalGradient(0f to c, 0.55f to c.copy(alpha = 0.35f).compositeOverBlack(), 1f to Color(0xFF07070B))))
}

private fun Color.compositeOverBlack(): Color = Color(red * alpha, green * alpha, blue * alpha, 1f)

// ───────────────────────────── Island ─────────────────────────────

/** The Island at the top: hello when the app opens, then what is playing or the room you are in. */
@Composable
fun LiquidIsland(name: String, onMusic: () -> Unit, onRoom: () -> Unit, modifier: Modifier = Modifier) {
    val backdrop = LocalLiquidBackdrop.current
    val now by MusicPlayer.now.collectAsState()
    val room by Together.code.collectAsState()
    val roomTitle = Together.remote.collectAsState().value?.title
    var hello by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(3200); hello = false }
    val state = when {
        hello -> "hello"
        room != null -> "room"
        now.track != null -> "music"
        else -> "idle"
    }
    Box(modifier.fillMaxWidth().padding(top = 4.dp), Alignment.TopCenter) {
        AnimatedContent(state, transitionSpec = {
            (fadeIn(tween(220)) + scaleIn(spring(dampingRatio = 0.7f, stiffness = 380f), initialScale = 0.85f)) togetherWith
                (fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.9f))
        }, label = "island") { s ->
            val pill = Modifier.height(30.dp).clip(RoundedCornerShape(15.dp)).liquidGlass(backdrop, 15.dp, tint = Color(0xCC000000), level = 1f, blur = 4.dp)
            when (s) {
                "hello" -> Row(pill.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Hello, ${name.ifBlank { "there" }}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
                "room" -> Row(pill.clickable(onClick = onRoom).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Groups, null, Modifier.size(16.dp), tint = Color(0xFF7CFFB2))
                    Text("Room ${room.orEmpty()}" + (roomTitle?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), Modifier.padding(start = 7.dp).width(200.dp),
                        fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                "music" -> Row(pill.clickable(onClick = onMusic).padding(start = 5.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(now.track?.artworkURL, null, Modifier.size(26.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                    Text(now.track?.title.orEmpty(), Modifier.padding(start = 8.dp).width(170.dp), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                        color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(if (now.playing) Icons.Default.PlayArrow else Icons.Outlined.MusicNote, null, Modifier.size(16.dp), tint = Color(0xFFFF6B6B))
                }
                else -> Box(Modifier.size(width = 110.dp, height = 30.dp).clip(RoundedCornerShape(15.dp)).background(Color.Black))
            }
        }
    }
}

// ───────────────────────────── Chats ─────────────────────────────

// Chats: see LiquidChats.kt (0.9.26).
