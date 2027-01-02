package com.example.streamnest

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

/**
 * Tablet look (Surf UI on tablets and unfolded phones). One place decides the sizes; pages ask it and never copy
 * themselves. Decided by the window, not the device: also in split screen and when the tablet turns.
 *  - under 600 dp: the phone, unchanged;
 *  - 600 to 839 dp (tablet upright, unfolded phone): the phone's order, wider, 2 columns where useful, bottom bar;
 *  - 840 dp and more (tablet lying): the side bar on the left and two panes.
 * A real TV, StreamX and phones never see any of it.
 */
object SurfWide {
    /** 0 = phone, 1 = upright tablet (600 to 839 dp), 2 = lying tablet (840 dp and more). */
    @Composable fun size(): Int { val w = LocalConfiguration.current.screenWidthDp; return if (!Surf.EVERYONE) 0 else if (w >= 840) 2 else if (w >= 600) 1 else 0 }
    @Composable fun rail(): Boolean = size() == 2
    /** Outer margin of pages. */
    @Composable fun margin(): Dp = when (size()) { 2 -> 32.dp; 1 -> 24.dp; else -> 0.dp }
    const val GAP = 16
    /** Text never runs wider than this. */
    val TEXT = 640.dp
    /** Pages that are not made for width sit in the middle at most this wide. */
    val PAGE = 720.dp
    /** Sheets and dialogs. */
    val SHEET = 560.dp
    /** The film page's fixed left pane (part of the page's width). */
    const val PANE = 0.42f
    /** Posters in a grid: 3 on the phone, 4 upright, 6 lying (set by the app's frame, read by the lists). */
    val gridCols = androidx.compose.runtime.mutableIntStateOf(3)
    /** The side bar: 72 dp wide, floating 16 dp from the edge; pages keep this much free on the left. */
    val RAIL = 72.dp
    val RAIL_SPACE = 72.dp + 16.dp + 8.dp
    /** Set once by the app's frame: a weak tablet (4 GB and less) gets 5 cards in the fan and no lean in the rows. */
    @Volatile var weakNow = false
    /** Sheets and dialogs on a tablet: in the middle, at most [SHEET] wide; on the phone nothing changes. */
    @Composable fun sheet(): Modifier = if (size() > 0) Modifier.widthIn(max = SHEET) else Modifier
    /** Phones stay upright; a tablet (smallest side 600 dp and more, Surf UI) turns freely. */
    fun upright(ctx: android.content.Context): Int =
        if (Surf.EVERYONE && ctx.resources.configuration.smallestScreenWidthDp >= 600) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    /** Weak tablets (4 GB and less): fewer cards in the fan, no lean in rows. */
    fun weak(ctx: android.content.Context) = runCatching {
        val am = ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.totalMem <= 4L * 1024 * 1024 * 1024
    }.getOrDefault(false)
}

/**
 * The side bar (840 dp and more): the phone's capsule standing upright at the left, 72 dp wide, white line icons. The
 * selector follows the finger up and down with the phone's spring. Scrolling down it glides out to the left, scrolling
 * up it comes back. Me, with its moving picture, at the bottom.
 */
@Composable
fun SurfRail(vm: AppViewModel, tab: Int, hide: State<Float>, onTab: (Int) -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val main = remember {
        buildList {
            add(MainTab(0, SurfTab("Home", SurfIcons.home))); add(MainTab(1, SurfTab("Search", SurfIcons.search)))
            if (Feature.music) add(MainTab(Surf.MUSIC, SurfTab("Music", SurfIcons.music), "music"))
            if (Feature.xpress) add(MainTab(Surf.XPRESS, SurfTab("Xpress", SurfIcons.xpress), "xpress"))
            if (Feature.connect32) add(MainTab(4, SurfTab("Xconnect", SurfIcons.xconnect), "xconnect"))
        }
    }
    val me = tab == 3
    val at = main.indexOfFirst { it.tab == tab }
    val f = remember { Animatable(at.coerceAtLeast(0).toFloat()) }
    LaunchedEffect(at) { if (at >= 0) f.animateTo(at.toFloat(), surfSpring(0.40f, 0.86f)) }
    // Glides out to the left while scrolling down; its own spring, always seen through to the end.
    val out = remember { Animatable(0f) }
    LaunchedEffect(Unit) { snapshotFlow { hide.value > 0.5f }.collect { h -> launch { out.animateTo(if (h) 1f else 0f, if (h) surfSpring(0.62f) else surfSpring(0.52f, 0.86f)) } } }
    val profile by vm.current.collectAsStateWithLifecycle()
    val step = 64.dp
    fun choose(i: Int) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); scope.launch { f.animateTo(i.toFloat(), surfSpring(0.40f, 0.86f)) }; onTab(main[i].tab) }
    Column(modifier.padding(start = 16.dp, top = 16.dp, bottom = 16.dp).fillMaxHeight().width(SurfWide.RAIL)
        .graphicsLayer { translationX = -(size.width + 24.dp.toPx()) * out.value; alpha = 1f - 0.4f * out.value },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.width(SurfWide.RAIL).height(step * main.size + 16.dp).clip(RoundedCornerShape(36.dp)).background(Color(0xE61A1418))
            .border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(36.dp))
            // The finger slides up and down the bar: the selector follows and the page under it opens when it rests.
            .pointerInput(main.size) {
                detectVerticalSlide(stepPx = step.toPx(), top = 8.dp.toPx(), count = main.size,
                    move = { y -> scope.launch { f.snapTo(y) } }, done = { i -> choose(i) })
            }) {
            // the selector
            // no selector on a page that is not on the bar (Library): a white pill with no icon would show
            if (!me && at >= 0) Box(Modifier.padding(start = 8.dp, top = 8.dp).size(56.dp).graphicsLayer { translationY = f.value * step.toPx() }.clip(RoundedCornerShape(28.dp)).background(Color.White))
            Column(Modifier.padding(top = 8.dp)) {
                main.forEachIndexed { i, t ->
                    val on = !me && i == at
                    Box(Modifier.size(SurfWide.RAIL, step).clickable(remember { MutableInteractionSource() }, null) { choose(i) }, Alignment.Center) {
                        Canvas(Modifier.size(26.dp)) { t.look.icon?.draw(this, Offset(size.width / 2, size.height / 2), size.width, if (on) SurfInk else Color.White, on, if (on) Color.White else Color(0xFF1A1418)) }
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Box(Modifier.size(56.dp).clip(CircleShape).background(if (me) Color.White else Color(0xE61A1418)).border(1.dp, Color(0x2EFFFFFF), CircleShape)
            .clickable { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onTab(3) }, Alignment.Center) {
            ProfileAvatar(vm, profile, 40.dp, animate = true)
        }
    }
}

/** A finger dragged along the bar: [move] gets the selector's place (0..count-1, with give at the ends), [done] the chosen one. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.detectVerticalSlide(stepPx: Float, top: Float, count: Int, move: (Float) -> Unit, done: (Int) -> Unit) {
    var y = 0f
    fun place() = (y - top) / stepPx - 0.5f
    detectVerticalDragGestures(
        onDragStart = { o -> y = o.y; move(place().coerceIn(0f, count - 1f)) },
        onDragEnd = { done(Math.round(place()).coerceIn(0, count - 1)) },
        onDragCancel = { done(Math.round(place()).coerceIn(0, count - 1)) },
    ) { ch, dy -> ch.consume(); y += dy; move(place().coerceIn(-0.3f, count - 0.7f)) }
}

/** In Music and Xpress on the side-bar layout: the section's own tabs as pills at the top of the page. */
@Composable
fun SurfWideSectionTabs(tab: Int, modifier: Modifier = Modifier) {
    val key = when (tab) { Surf.MUSIC -> "music"; Surf.XPRESS -> "xpress"; else -> null } ?: return
    val info = SurfChrome.sections[key] ?: return
    if (info.hidden) return
    val tabs = SurfSections.getValue(key)
    Box(modifier.padding(top = 12.dp).widthIn(max = 480.dp).fillMaxWidth()) { SurfTabs(tabs.map { it.name }, info.on) { info.pick(it) } }
}

/** Tablet look (lying), in Music: the song that plays as a small player at the bottom right, 420 dp wide (the phone keeps it in its bar). */
@Composable
fun SurfWideMini(tab: Int, modifier: Modifier = Modifier) {
    if (tab != Surf.MUSIC) return
    val now by MusicPlayer.now.collectAsStateWithLifecycle()
    val t = now.track ?: return
    androidx.compose.animation.AnimatedVisibility(true, modifier, enter = androidx.compose.animation.slideInVertically(surfSpring(0.46f, 0.86f)) { it } + androidx.compose.animation.fadeIn()) {
        Row(Modifier.padding(end = 24.dp, bottom = 20.dp).width(420.dp).height(72.dp).clip(RoundedCornerShape(36.dp)).background(Color(0xF21A1418)).border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(36.dp))
            .clickable { MusicPlayer.openNowTick.value++ }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            SurfCover(t.artworkURL, t.title, t.artist, shadeOf(t.title), Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)), px = 160)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(splitFrom(t.title).first, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(t.artist, fontSize = 13.sp, color = Color(0xB3FFFFFF), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Box(Modifier.size(52.dp).clip(CircleShape).background(Color.White).clickable { MusicPlayer.toggle() }, Alignment.Center) { SurfPlayMark(now.playing, 26.dp, Color.Black) }
        }
    }
}

/** A page that is not made for width (Downloads, Calendar, Watch together, ...): on a tablet it sits in the middle, at most 720 dp wide. */
@Composable
fun SurfMiddle(bg: Color = Color.Transparent, content: @Composable () -> Unit) {
    if (SurfWide.size() == 0) { content(); return }
    // The sides take a soft light from the top, so the page reads as one sheet in the middle, not as two empty halves.
    Box(Modifier.fillMaxSize().background(bg).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0x40FF9EB0), Color(0x10FF9EB0), Color.Transparent))), Alignment.TopCenter) {
        Box(Modifier.fillMaxHeight().widthIn(max = SurfWide.PAGE).clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))) { content() }
    }
}
