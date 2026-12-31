package com.example.streamnest

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * 0.9.84 (B1): the update page in Surf UI, as in the preview: Home's posters circle round the logo (faster while it
 * downloads), the version big, what is new as cards to swipe, one Update button that fills as it loads and shows the size,
 * then "In the background" and "Later". Other themes keep today's window.
 */
@Composable
internal fun SurfUpdatePage(i: UpdateInfo, posters: List<String>, onLater: () -> Unit, onBackground: () -> Unit, onUpdate: () -> Unit) {
    val prog by Updater.progress.collectAsState()
    val err by Updater.error.collectAsState(null)
    BackHandler { onLater() }
    val come = remember { Animatable(0f) }
    LaunchedEffect(Unit) { come.animateTo(1f, surfSpring(1.1f, 0.7f)) }
    val fast by animateFloatAsState(if (prog != null && (prog ?: 0f) < 1f) 1f else 0f, surfSpring(0.6f), label = "fast")
    var spin by remember { mutableFloatStateOf(0f) }; var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { var last = 0L; while (true) withFrameNanos { n -> if (last != 0L) { val d = (n - last) / 1e9f; spin += d * (0.32f + fast * 3.2f); t += d }; last = n } }
    val notes = remember(i.notes) { whatsNew(i.notes) }
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF2A1015), Color(0xFF0A080B)), radius = 1500f)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(330.dp)) {
            val cx = maxWidth / 2; val k = come.value
            val n = 9
            for (j in 0 until n) {
                val a = j / n.toFloat() * 2f * PI.toFloat() + spin; val z = cos(a)
                Box(Modifier.zIndex(50f + z * 40f).offset(x = cx - 50.dp, y = 130.dp).size(100.dp, 146.dp).graphicsLayer {
                    val r = (170f - fast * 46f) * k
                    translationX = sin(a) * r * density; translationY = (z * 66f - 6f + sin(t * 1.3f + j) * 4f + (1f - k) * 180f) * density
                    rotationY = sin(a) * -38f; rotationZ = sin(a) * 7f; cameraDistance = 12f * density
                    val s = (0.5f + 0.3f * (z + 1f) / 2f) * k; scaleX = s; scaleY = s
                }.clip(RoundedCornerShape(19.dp)).background(Color(0xFF2B2229))) {
                    posters.getOrNull(j % posters.size.coerceAtLeast(1))?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (1f - (0.38f + 0.62f * (z + 1f) / 2f)).coerceIn(0f, 1f))))
                }
            }
            Box(Modifier.zIndex(52f).offset(x = cx - 90.dp, y = 96.dp).size(180.dp), Alignment.Center) { AppMark(150.dp) }
        }
        Column(Modifier.fillMaxSize().padding(top = 360.dp).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(Brand.NAME, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp, color = Color.White)
            Text(i.versionName, fontSize = 64.sp, lineHeight = 66.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-4.5).sp, color = Color.White)
            val list = rememberLazyListState()
            LazyRow(Modifier.padding(top = 14.dp).fillMaxWidth(), state = list, contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                flingBehavior = androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior(list)) {
                itemsIndexed(notes) { _, (a, b) ->
                    Box(Modifier.width(262.dp).height(132.dp).clip(RoundedCornerShape(32.dp)).background(Brush.linearGradient(listOf(Color(0x1FFFFFFF), Color(0x0AFFFFFF)))).padding(18.dp)) {
                        Box(Modifier.size(42.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFFFF6A5C), Color(0xFFA80712)))), Alignment.Center) { Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(22.dp), tint = Color.White) }
                        Column(Modifier.align(Alignment.BottomStart)) {
                            Text(a, fontSize = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (b.isNotBlank()) Text(b, fontSize = 13.sp, lineHeight = 17.sp, color = Color(0xB3FFFFFF), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Box(Modifier.weight(1f))
            err?.let { Text(it, Modifier.padding(horizontal = 24.dp, vertical = 6.dp), fontSize = 13.sp, color = Color(0xFFFF8A80)) }
            // One button: Update and its size; while it loads it fills from the left with the percent; then it says it opens.
            val p = prog
            val fill by animateFloatAsState(p ?: 0f, surfSpring(0.4f), label = "fill")
            Box(Modifier.padding(horizontal = 24.dp).fillMaxWidth().height(66.dp).clip(CircleShape).background(if (p == null) Color.White else Color(0x24FFFFFF)).press(0.97f) { if (p == null) onUpdate() }, Alignment.Center) {
                if (p != null) Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(fill.coerceIn(0.001f, 1f)).background(Color.White))
                val dark = p == null || fill > 0.55f
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when {
                        p == null -> { Icon(Icons.Filled.Download, null, Modifier.size(22.dp), tint = Color(0xFF141012)); Text("  Update", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF141012))
                            if (i.size > 0) Text("  %.0f MB".format(i.size / 1_048_576f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color(0x8C141012)) }
                        p >= 1f -> Text("Opens by itself in a second", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFF141012))
                        else -> Text("${(p * 100).toInt()} %", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (dark) Color(0xFF141012) else Color.White)
                    }
                }
            }
            Row(Modifier.padding(top = 6.dp, bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                Text("In the background", Modifier.clip(CircleShape).press(0.96f) { onBackground() }.padding(horizontal = 6.dp, vertical = 12.dp), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Color(0xC4FFFFFF))
                if (p == null) Text("Later", Modifier.clip(CircleShape).press(0.96f) { onLater() }.padding(horizontal = 6.dp, vertical = 12.dp), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = Color(0xC4FFFFFF))
            }
        }
    }
}

/** What is new, as short cards: the release notes' list lines (title before a colon or full stop, the rest under it). */
internal fun whatsNew(notes: String): List<Pair<String, String>> {
    val lines = notes.replace("**", "").lines().map { it.trim() }.filter { it.startsWith("-") || it.startsWith("*") || it.startsWith("•") }
        .map { it.trimStart('-', '*', '•', ' ') }.filter { it.length > 3 }.take(6)
    if (lines.isEmpty()) return listOf("Fixes and improvements" to notes.replace("**", "").lines().firstOrNull { it.isNotBlank() }.orEmpty().take(90))
    return lines.map { l ->
        val cut = listOf(l.indexOf(": "), l.indexOf(". ")).filter { it in 4..48 }.minOrNull()
        if (cut != null) l.substring(0, cut) to l.substring(cut + 2) else (if (l.length <= 40) l to "" else l.take(40).substringBeforeLast(' ') to l.drop(l.take(40).substringBeforeLast(' ').length).trim())
    }
}

