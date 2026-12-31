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
import androidx.compose.foundation.combinedClickable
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

/** 0.9.49: your favourite emojis: hold one in the panel. They come first when you hold a message. */
internal object XcEmojiFav {
    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences("xcEmoji", Context.MODE_PRIVATE)
    fun get(ctx: Context): List<String> = p(ctx).getString("fav", "").orEmpty().split(' ').filter { it.isNotBlank() }
    /** Adds it (newest first, 12 at most) or takes it off again. True = it is a favourite now. */
    fun toggle(ctx: Context, e: String): Boolean { val l = get(ctx); val on = e !in l; p(ctx).edit().putString("fav", (if (on) (listOf(e) + l).take(12) else l - e).joinToString(" ")).apply(); return on }
}

/** Shrinks a little while pressed, then springs back. */
@Composable
internal fun Modifier.xcPress(onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val s = animateFloatAsState(if (down) 0.86f else 1f, spring(dampingRatio = 0.5f, stiffness = 700f), label = "xcPress")
    return this.graphicsLayer { scaleX = s.value; scaleY = s.value }.clickable(src, null, onClick = onClick)
}

/** Every emoji: a tap picks it, holding it adds it to your favourites (or takes it off). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun XcEmojiGrid(onEmoji: (String) -> Unit) {
    val ctx = LocalContext.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val recent = remember { XcEmojiRecent.get(ctx) }
    var fav by remember { mutableStateOf(XcEmojiFav.get(ctx)) }
    LazyVerticalGrid(GridCells.Fixed(8), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 12.dp)) {
        fun title(t: String) = item(key = "h$t", span = { GridItemSpan(maxLineSpan) }) { Text(t, Modifier.padding(start = 6.dp, top = 8.dp, bottom = 2.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = XcColors.Sub) }
        fun part(t: String, l: List<String>) {
            title(t)
            items(l, key = { "$t$it" }) { e ->
                val src = remember { MutableInteractionSource() }
                val down by src.collectIsPressedAsState()
                val s = animateFloatAsState(if (down) 1.35f else 1f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "emo")
                Box(Modifier.height(42.dp).graphicsLayer { scaleX = s.value; scaleY = s.value }.combinedClickable(src, null, onLongClickLabel = "Add to favourites or remove", onLongClick = {
                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    val on = XcEmojiFav.toggle(ctx, e); fav = XcEmojiFav.get(ctx); XcToast.show(if (on) "$e added to favourites" else "$e removed from favourites")
                }) { XcEmojiRecent.add(ctx, e); onEmoji(e) }, Alignment.Center) { Text(e, fontSize = 25.sp, maxLines = 1) }
            }
        }
        if (fav.isNotEmpty()) part("Favourites", fav) else title("Hold an emoji to add it to your favourites")
        if (recent.isNotEmpty()) part("Recent", recent)
        emojiSets.forEach { (n, l) -> part(n, l) }
    }
}

@Composable
internal fun XcPanel(onEmoji: (String) -> Unit, onPic: (XcPic) -> Unit, onGif: (String, Boolean) -> Unit, modifier: Modifier = Modifier, grip: Modifier = Modifier) {
    var search by remember { mutableStateOf<Boolean?>(null) }   // full-page search: false = GIFs, true = stickers
    search?.let { st -> XcGifSearch(st, { search = null }) { h -> search = null; onGif(h.full, st) } }
    var tab by remember { mutableIntStateOf(0) }
    val names = listOf("Emoji", "GIFs", "Stickers")
    val look = XcSurf.look
    Column(modifier.fillMaxWidth().height(XC_PANEL).padding(horizontal = 10.dp).padding(bottom = 6.dp).clip(RoundedCornerShape(if (look) 32.dp else 28.dp)).background(if (look) Color(0xF21F171D) else Color(0xE617131A))) {
        if (look) Box(grip.fillMaxWidth(), Alignment.TopCenter) {
            Box(Modifier.padding(top = 7.dp).size(38.dp, 4.dp).clip(CircleShape).background(Color(0x40FFFFFF)))
            Box(Modifier.padding(start = 12.dp, end = 12.dp, top = 18.dp, bottom = 8.dp)) { SurfTabs(names, tab) { tab = it } }
        } else
        BoxWithConstraints(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 8.dp).width(270.dp).height(42.dp).clip(CircleShape).background(if (XcSurf.look) Color(0x17FFFFFF) else Color(0xFF1A1E28)).padding(3.dp)) {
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
                0 -> XcEmojiGrid(onEmoji)
                // 0.9.45: real search. The app's own drawings stay as the first row of stickers.
                1 -> Column(Modifier.fillMaxSize()) { SearchPill("Search GIFs") { search = false }; XcGifGrid("", false, Modifier.weight(1f).fillMaxWidth()) { onGif(it.full, false) } }
                else -> Column(Modifier.fillMaxSize()) {
                    SearchPill("Search stickers") { search = true }
                    androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(xcStickers.size) { k -> val p = xcStickers[k]; Box(Modifier.size(66.dp).xcPress { onPic(p) }.semantics { contentDescription = "Send ${p.name}" }, Alignment.Center) { XcPicView(p, Modifier.size(56.dp)) } }
                    }
                    XcGifGrid("", true, Modifier.weight(1f).fillMaxWidth()) { onGif(it.full, true) }
                }
            }
        }
    }
}

@Composable
private fun SearchPill(text: String, onClick: () -> Unit) {
    Text(text, Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp).fillMaxWidth().clip(CircleShape).background(if (XcSurf.look) Color(0x17FFFFFF) else Color(0xFF1A1E28)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp), fontSize = 15.sp, color = XcColors.Sub)
}

/** 0.9.82 (C9): the pinned message of each chat, kept on this phone. */
internal object XcPins {
    val changed = kotlinx.coroutines.flow.MutableStateFlow(0)
    private fun prefs(ctx: android.content.Context) = ctx.getSharedPreferences("xc-pins", android.content.Context.MODE_PRIVATE)
    fun of(ctx: android.content.Context, chatId: String): String? = prefs(ctx).getString(chatId, null)
    fun toggle(ctx: android.content.Context, chatId: String, messageId: String) = set(ctx, chatId, if (of(ctx, chatId) == messageId) null else messageId)
    fun set(ctx: android.content.Context, chatId: String, messageId: String?) {
        val p = prefs(ctx); if (messageId == null) p.edit().remove(chatId).apply() else p.edit().putString(chatId, messageId).apply(); changed.value++
    }
}
