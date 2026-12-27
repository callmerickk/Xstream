package com.example.streamnest

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * 0.9.45: GIF and sticker search inside Xconnect chats (the same Tenor search page as Xstream's profile pictures, Gifs.kt).
 * Only addresses on Tenor's own picture servers can be sent or shown, so a message can't make a friend's phone open any
 * other server.
 */
object XcGifs {
    data class Hit(val small: String, val full: String)
    private val rx = Regex("""https://media\d*\.tenor\.com/(?:m/)?([A-Za-z0-9_-]{8,}?)(AAAA[A-Za-z0-9])/[A-Za-z0-9._%-]+\.gif""")
    private val cache = java.util.Collections.synchronizedMap(HashMap<String, List<Hit>>())

    fun hits(html: String): List<Hit> = rx.findAll(html.replace("\\u002F", "/")).groupBy { it.groupValues[1] }.values.map { ms ->
        fun kind(k: String) = ms.firstOrNull { it.groupValues[2] == k }?.value
        val full = kind("AAAAC") ?: kind("AAAAd") ?: ms.first().value
        Hit(kind("AAAAM") ?: kind("AAAA1") ?: full, full)
    }.take(36)

    /** Null = the search didn't answer. */
    suspend fun search(q: String, sticker: Boolean): List<Hit>? = withContext(Dispatchers.IO) {
        val slug = q.ifBlank { if (sticker) "love" else "reaction" }.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(60).ifBlank { "reaction" } + if (sticker) "-stickers" else "-gifs"
        cache[slug]?.let { return@withContext it }
        runCatching {
            val req = okhttp3.Request.Builder().url("https://tenor.com/search/$slug")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36").header("Accept-Language", "en-US,en;q=0.9").build()
            Api.http.newCall(req).execute().use { r -> if (!r.isSuccessful) null else hits(r.body?.string().orEmpty()) }
        }.getOrNull()?.also { if (it.isNotEmpty()) cache[slug] = it } ?: run { ActLog.add("GIF", "chat search didn't answer"); null }
    }
}

/** The grid in the chat's panel and in the search page. [q] is looked up a moment after the last letter. */
@Composable
internal fun XcGifGrid(q: String, sticker: Boolean, modifier: Modifier, onPick: (XcGifs.Hit) -> Unit) {
    var list by remember(sticker) { mutableStateOf<List<XcGifs.Hit>?>(null) }
    var bad by remember(sticker) { mutableStateOf(false) }
    var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(q, sticker, again) { if (q.isNotBlank()) delay(420); bad = false; val r = XcGifs.search(q, sticker); if (r == null) bad = true else list = r }
    val l = list
    Box(modifier, Alignment.TopCenter) {
        when {
            bad -> Text("Search isn't answering. Tap to try again", Modifier.clip(CircleShape).clickable { again++ }.padding(24.dp), fontSize = 14.sp, color = XcColors.Sub)
            l == null -> Text("Searching…", Modifier.padding(24.dp), fontSize = 14.sp, color = XcColors.Sub)
            l.isEmpty() -> Text("Nothing found. Try another word", Modifier.padding(24.dp), fontSize = 14.sp, color = XcColors.Sub)
            else -> LazyVerticalGrid(GridCells.Fixed(if (sticker) 3 else 2), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(l, key = { it.full }) { g ->
                    AsyncImage(g.small, if (sticker) "Send this sticker" else "Send this GIF", Modifier.fillMaxWidth().aspectRatio(if (sticker) 1f else 1.35f).clip(RoundedCornerShape(12.dp))
                        .background(if (sticker) Color.Transparent else Color(0x14FFFFFF)).clickable { onPick(g) }, contentScale = if (sticker) ContentScale.Fit else ContentScale.Crop)
                }
            }
        }
    }
}

/** Full-page search with the keyboard: the panel itself sits where the keyboard goes. */
@Composable
internal fun XcGifSearch(sticker: Boolean, onClose: () -> Unit, onPick: (XcGifs.Hit) -> Unit) {
    var q by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(XcColors.Bg).statusBarsPadding().imePadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClose)
                Row(Modifier.weight(1f).padding(start = 8.dp).clip(CircleShape).background(XcColors.Card).padding(horizontal = 15.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Search, null, Modifier.size(20.dp), tint = XcColors.Sub)
                    Box(Modifier.padding(start = 10.dp)) {
                        if (q.isEmpty()) Text(if (sticker) "Search stickers" else "Search GIFs", fontSize = 16.sp, color = XcColors.Sub)
                        BasicTextField(q, { q = it.take(60) }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = SolidColor(XcColors.Accent))
                    }
                }
            }
            XcGifGrid(q, sticker, Modifier.weight(1f).fillMaxWidth()) { onPick(it) }
        }
        LaunchedEffect(Unit) { delay(120); runCatching { focus.requestFocus() } }
    }
}
