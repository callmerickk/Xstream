package com.example.streamnest

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.ShortcutManagerCompat

/**
 * 0.9.18: Xstream Music no longer puts its own icon on the phone at install. The first time Music is opened from
 * Xstream, this asks once: "Add to home screen" or "Explore here". Until it is on the home screen, a small banner on
 * Music's Home offers it again. Drafted by an Xcoder worker (#71), finished here.
 */
object MusicShortcutAsk {
    private const val ID = "xstream_music"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("music", Context.MODE_PRIVATE)

    fun pinned(ctx: Context): Boolean = runCatching {
        ShortcutManagerCompat.getShortcuts(ctx, ShortcutManagerCompat.FLAG_MATCH_PINNED).any { it.id == ID }
    }.getOrDefault(false)

    fun shouldAsk(ctx: Context): Boolean = !pinned(ctx) && !prefs(ctx).getBoolean("sc_asked", false)
    fun markAsked(ctx: Context) { prefs(ctx).edit().putBoolean("sc_asked", true).apply(); MusicLog.add("Shortcut: asked, explore here") }
    fun add(ctx: Context) { prefs(ctx).edit().putBoolean("sc_asked", true).apply(); MusicLog.add("Shortcut: add to home screen"); MusicShortcut.pin(ctx) }
}

private val SheetShape = RoundedCornerShape(28.dp)

@Composable
private fun XTile(size: Int, corner: Int, font: Int) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(corner.dp)).background(Brush.linearGradient(listOf(Color(0xFF7A0A10), Color(0xFFE50914)))),
        contentAlignment = Alignment.Center) { Text("X", fontSize = font.sp, fontWeight = FontWeight.ExtraBold, color = Color.White) }
}

@Composable
fun MusicShortcutSheet(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val shown = remember { MutableTransitionState(false) }
    LaunchedEffect(Unit) { shown.targetState = true }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
            .clickable(remember { MutableInteractionSource() }, null) { MusicShortcutAsk.markAsked(ctx); onDone() })
        AnimatedVisibility(shown, enter = slideInVertically(tween(380)) { it } + fadeIn(tween(300))) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(14.dp).clip(SheetShape)
                .background(Brush.verticalGradient(listOf(Color(0xF2141C30), Color(0xF2070A12))))
                .border(1.dp, Brush.verticalGradient(listOf(Color(0x59FFFFFF), Color(0x0DFFFFFF))), SheetShape)
                .clickable(remember { MutableInteractionSource() }, null) { }
                .padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    XTile(64, 18, 30)
                    Text("Add ${Brand.NAME} Music to your home screen?", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White, lineHeight = 24.sp)
                }
                Text("Open your music in one tap, like its own app. You can always add it later from Music.",
                    Modifier.padding(top = 12.dp), fontSize = 14.sp, color = Color(0xFFB6C2DB), lineHeight = 20.sp)
                Box(Modifier.padding(top = 20.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(16.dp)).background(Color.White)
                    .clickable { MusicShortcutAsk.add(ctx); onDone() }, contentAlignment = Alignment.Center) {
                    Text("Add to home screen", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x1AFFFFFF))
                    .clickable { MusicShortcutAsk.markAsked(ctx); onDone() }, contentAlignment = Alignment.Center) {
                    Text("Explore here", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }
    }
}

/** A slim glass row on Music's Home while Xstream Music isn't on the home screen. */
@Composable
fun MusicShortcutBanner(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var show by remember { mutableStateOf(!MusicShortcutAsk.pinned(ctx)) }
    LaunchedEffect(Unit) { show = !MusicShortcutAsk.pinned(ctx) }
    if (!show) return
    Row(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(Color(0x14FFFFFF))
        .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(18.dp)).clickable { MusicShortcutAsk.add(ctx); show = false }
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        XTile(28, 8, 14)
        Text("Add ${Brand.NAME} Music to your home screen", Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        Text("Add", color = Color(0xFFFF6B73), fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}
