package com.example.streamnest

import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/** YouTube's Shorts feed, one under the other. [from] = opened with this Short, else the Shorts tab. A Short never comes twice. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ShortsTab(st: XpState, active: Boolean, from: XpItem? = null, surface: @Composable () -> Unit) {
    // 0.9.85 (Quiet hours, an extra): no Shorts between the times set in You.
    val qctx = androidx.compose.ui.platform.LocalContext.current
    if (remember { XpQuiet.now(qctx) }) { Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) { Message("Quiet hours. Shorts are back at ${XpQuiet.label(XpQuiet.end(qctx))}.", null) {} }; return }
    val f = st.shorts(from)
    val key = from?.id.orEmpty()
    LaunchedEffect(f) { f.start() }
    if (f.items.isEmpty()) {
        Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
            if (f.failed || (f.loaded && !f.loading)) Message(if (f.failed) "Couldn't load Shorts." else "No new Shorts right now.", "Try again") { f.reload() } else XpWait()
        }
        return
    }
    val pager = rememberPagerState(st.shortAt[key]?.coerceIn(0, f.items.size - 1) ?: 0) { f.items.size }
    LaunchedEffect(pager.settledPage, active, f.items.size) {
        val i = pager.settledPage; st.shortAt[key] = i
        if (i >= f.items.size - 5) f.more()
        if (!active) return@LaunchedEffect
        f.items.getOrNull(i)?.let { st.play.open(it, repeat = true); st.store.shortShown(it.id) }
        for (n in listOf(i, i + 1)) f.items.getOrNull(n)?.let { v -> if (st.shortInfo[v.id] == null) XpressApi.short(v.id)?.let { st.shortInfo[v.id] = it } }
    }
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    Box {
        VerticalPager(pager, Modifier.fillMaxSize().background(Color.Black), beyondViewportPageCount = 1, key = { f.items.getOrNull(it)?.id ?: it }) { i ->
            val v = f.items.getOrNull(i) ?: return@VerticalPager
            val now = st.play.item?.id == v.id && active && pager.settledPage == i
            val about = st.shortInfo[v.id]
            val spot = rememberSpot()
            Box(Modifier.fillMaxSize().spot(st.hold, spot).combinedClickable(remember { MutableInteractionSource() }, null,
                onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); st.hold.show(v, spot, 0.dp, XpFrom.SHORTS) }) { if (now) st.play.toggle() }, Alignment.Center) {
                AsyncImage(v.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (now) {
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (st.play.firstFrame) 1f else 0f }.background(if (st.play.ratio > 0.8f) Color(0x99000000) else Color.Black), Alignment.Center) { FillVideo(st.play.ratio, st.play.ratio <= 0.8f) { surface() } }
                    if (st.play.loading && st.play.error == null) XpWait()
                    if (st.play.error == null) WeakLine(st.play.weakLine, Modifier.padding(top = 110.dp))
                    if (!st.play.playing && !st.play.loading && st.play.firstFrame) Icon(Icons.Default.PlayArrow, "Play", Modifier.size(72.dp), tint = Color(0xCCFFFFFF))
                    st.play.error?.let { e -> Box(Modifier.background(Color(0xB3000000))) { if (st.play.needsSignIn) Message(e, "Sign in") { st.go(XpRoute.SignIn) } else Message(e, "Try again") { st.play.again() } } }
                }
                Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000)))).padding(start = 16.dp, end = 10.dp, top = 60.dp, bottom = 16.dp).navigationBarsPadding().padding(bottom = 84.dp), verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        val name = about?.channel?.ifEmpty { null } ?: v.channel
                        if (name.isNotEmpty()) Row(Modifier.press(0.95f) { st.goChannel(v) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(about?.avatar?.ifEmpty { null } ?: v.avatar, null, Modifier.size(34.dp).clip(CircleShape).background(XpCard), contentScale = ContentScale.Crop)
                            Text(name, Modifier.padding(start = 10.dp), fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(about?.title?.ifEmpty { null } ?: v.title, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val facts = if (about != null && about.likes.isNotEmpty()) "${about.likes} likes" else v.meta
                        if (facts.isNotEmpty()) Text(facts, Modifier.padding(top = 3.dp), fontSize = 12.sp, color = Color(0xFFDDDDDD))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (about?.talk != null) Side(Icons.Default.ChatBubble, "Comments", about.comments, Modifier.then(if (now) Modifier.grows(st.panel, "sc") else Modifier)) { st.panel.toggle("sc") }
                        Side(Icons.Default.Share, "Share", "Share") {
                            runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://www.youtube.com/shorts/${v.id}"), "Share")) }
                        }
                        Side(Icons.Default.MoreHoriz, "More", "") { st.hold.show(v, spot, 0.dp, XpFrom.SHORTS) }
                    }
                }
            }
        }
        if (from != null) GlassIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back", Modifier.statusBarsPadding().padding(start = 16.dp, top = 8.dp)) { if (st.pages.isNotEmpty()) st.pages.removeAt(st.pages.lastIndex) }
    }
}

@Composable
private fun Side(icon: ImageVector, what: String, words: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(Modifier.padding(top = 14.dp).widthIn(min = 52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        GlassIcon(icon, what, modifier, 46.dp, onClick)
        if (words.isNotEmpty()) Text(words, Modifier.padding(top = 4.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** The comments of the Short on screen, in a panel. */
@Composable
internal fun ShortComments(st: XpState) {
    val token = st.play.item?.id?.let { st.shortInfo[it]?.talk }
    var talk by remember(token) { mutableStateOf<XpTalk?>(null) }
    var tried by remember(token) { mutableStateOf(false) }
    LaunchedEffect(token) { if (token != null) talk = XpressApi.talk(token); tried = true }
    Text("Comments", Modifier.padding(start = 6.dp, bottom = 8.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold)
    val l = talk?.list.orEmpty()
    if (l.isEmpty()) Box(Modifier.fillMaxWidth().padding(28.dp), Alignment.Center) { if (tried) Text("No comments to show.", fontSize = 14.sp, color = XpSub) else XpWait(28.dp) }
    l.forEach { c ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp)) {
            AsyncImage(c.avatar, null, Modifier.size(30.dp).clip(CircleShape).background(XpCard), contentScale = ContentScale.Crop)
            Column(Modifier.padding(start = 11.dp)) {
                Text(listOf(c.name, c.date).filter { it.isNotEmpty() }.joinToString(" · "), fontSize = 12.sp, color = XpSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(c.text, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 12, overflow = TextOverflow.Ellipsis)
                if (c.likes.isNotEmpty() && c.likes != "0") Text("${c.likes} likes", Modifier.padding(top = 3.dp), fontSize = 12.sp, color = XpSub)
            }
        }
    }
}
