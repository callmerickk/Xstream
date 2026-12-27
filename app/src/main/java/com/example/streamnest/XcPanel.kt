package com.example.streamnest

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * 0.9.41: what the message box's left button opens, where the keyboard sits: Emoji, GIFs and Stickers. The stickers and
 * loops are Xconnect's own drawings (XcArt.kt); a GIF search needs a GIF service, which isn't chosen yet.
 */

internal val XC_PANEL = 300.dp

private val emojiSets: List<Pair<String, List<String>>> = listOf(
    "Smileys" to "😀 😃 😄 😁 😆 😅 😂 🤣 🥹 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😋 😛 😜 🤪 🤨 🧐 🤓 😎 🥸 🤩 🥳 😏 😒 😞 😔 😟 😕 🙁 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤬 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤔 🫣 🤭 🤫 🤥 😶 😐 😑 😬 🙄 😯 😦 😮 😲 🥱 😴 🤤 😪 😵 🤐 🥴 🤢 🤮 🤧 😷 🤒 🤕 🤠 😈 👻 💀 🤖 🎃",
    "Hands and hearts" to "👋 🤚 ✋ 👌 🤌 🤏 ✌️ 🤞 🫰 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 🫶 👐 🤝 🙏 💪 ❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❤️‍🔥 💕 💞 💓 💗 💖 💘 💝 💯 💥 💫 💦 💤",
    "Watch and play" to "🎬 🍿 🎥 📺 🎞️ 🎟️ 🎧 🎵 🎶 🎤 🎸 🥁 🎹 🎮 🕹️ 🎲 🏏 ⚽ 🏀 🏈 🎾 🏸 🏆 🥇 🎯 🎨 🎭 🎉 🎊 🎁 🎂 🎈 🔥 ⭐ 🌟 ✨ ⚡ 🌈 ☀️ 🌙 ⛅ 🌧️ ❄️ 🌊",
    "Food, animals, places" to "☕ 🍵 🥤 🍺 🍕 🍔 🍟 🌮 🍜 🍛 🍚 🍗 🥗 🍩 🍪 🍫 🍦 🍎 🍌 🍉 🍇 🥭 🐶 🐱 🐭 🐰 🦊 🐻 🐼 🐯 🦁 🐮 🐷 🐸 🐵 🐔 🦄 🐝 🦋 🐢 🐬 🌹 🌸 🌻 🌴 🚗 🏍️ 🚌 🚆 ✈️ 🚀 🏠 🏖️ ⛰️ 🗺️ ⏰ 📱 💻 📷 💡 🔒 🔑 ✅ ❌ ❓ ❗",
).map { (n, s) -> n to s.split(' ') }

private object XcEmojiRecent {
    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences("xcEmoji", Context.MODE_PRIVATE)
    fun get(ctx: Context): List<String> = p(ctx).getString("recent", "").orEmpty().split(' ').filter { it.isNotBlank() }
    fun add(ctx: Context, e: String) { p(ctx).edit().putString("recent", (listOf(e) + get(ctx).filter { it != e }).take(16).joinToString(" ")).apply() }
}

/** Shrinks a little while pressed, then springs back. */
@Composable
internal fun Modifier.xcPress(onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val s = animateFloatAsState(if (down) 0.86f else 1f, spring(dampingRatio = 0.5f, stiffness = 700f), label = "xcPress")
    return this.graphicsLayer { scaleX = s.value; scaleY = s.value }.clickable(src, null, onClick = onClick)
}

@Composable
internal fun XcPanel(onEmoji: (String) -> Unit, onPic: (XcPic) -> Unit) {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    val names = listOf("Emoji", "GIFs", "Stickers")
    val recent = remember { XcEmojiRecent.get(ctx) }
    Column(Modifier.fillMaxWidth().height(XC_PANEL).background(Color(0xFF0D1017))) {
        BoxWithConstraints(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp).width(270.dp).height(42.dp).clip(CircleShape).background(Color(0xFF1A1E28)).padding(3.dp)) {
            val w = maxWidth / 3
            val at = animateFloatAsState(tab.toFloat(), spring(dampingRatio = 0.72f, stiffness = 420f), label = "xcPanelTab")
            Box(Modifier.width(w).fillMaxHeight().graphicsLayer { translationX = at.value * w.toPx() }.clip(CircleShape).background(XcColors.Accent2))
            Row(Modifier.fillMaxSize()) {
                names.forEachIndexed { i, n -> Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).clickable { tab = i }, Alignment.Center) { Text(n, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White) } }
            }
        }
        AnimatedContent(tab, Modifier.weight(1f).fillMaxWidth(), transitionSpec = {
            val d = if (targetState > initialState) 1 else -1
            val m = spring<IntOffset>(dampingRatio = 0.95f, stiffness = 420f)
            (slideInHorizontally(m) { d * it } + fadeIn()) togetherWith (slideOutHorizontally(m) { -d * it } + fadeOut())
        }, label = "xcPanel") { t ->
            when (t) {
                0 -> LazyVerticalGrid(GridCells.Fixed(8), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 12.dp)) {
                    fun part(title: String, l: List<String>) {
                        item(key = "h$title", span = { GridItemSpan(maxLineSpan) }) { Text(title, Modifier.padding(start = 6.dp, top = 8.dp, bottom = 2.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = XcColors.Sub) }
                        items(l, key = { "$title$it" }) { e ->
                            Box(Modifier.height(42.dp).xcPress { XcEmojiRecent.add(ctx, e); onEmoji(e) }, Alignment.Center) { Text(e, fontSize = 25.sp, maxLines = 1) }
                        }
                    }
                    if (recent.isNotEmpty()) part("Recent", recent)
                    emojiSets.forEach { (n, l) -> part(n, l) }
                }
                1 -> LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(xcLoops, key = { it.id }) { p ->
                        XcPicView(p, Modifier.aspectRatio(200f / 138f).xcPress { onPic(p) }.clip(RoundedCornerShape(14.dp)).semantics { contentDescription = "Send ${p.name}" })
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) { Text("GIF search comes once we've picked a GIF service.", Modifier.padding(4.dp), fontSize = 12.sp, color = XcColors.Sub) }
                }
                else -> LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                    items(xcStickers, key = { it.id }) { p ->
                        Box(Modifier.height(104.dp).xcPress { onPic(p) }.semantics { contentDescription = "Send ${p.name}" }, Alignment.Center) { XcPicView(p, Modifier.size(90.dp)) }
                    }
                }
            }
        }
    }
}
