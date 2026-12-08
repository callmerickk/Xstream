package com.xcoder.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

// ───────────────────────────── shared bits ─────────────────────────────

@Composable
fun Header(title: String, right: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f)); right()
    }
}

@Composable
fun Chip(text: String, dot: Color? = null) {
    Row(Modifier.glass(RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (dot != null) Dot(dot)
        Text(text, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().glass().padding(horizontal = 16.dp, vertical = 14.dp), content = content)
}

@Composable
fun Lbl(t: String) = Text(t, color = X.Sub, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)

@Composable
fun Field(value: String, onChange: (String) -> Unit, hint: String, secret: Boolean = false, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0x0FFFFFFF)).padding(horizontal = 14.dp, vertical = 13.dp)) {
        if (value.isEmpty()) Text(hint, color = X.Sub, fontSize = 15.sp)
        BasicTextField(value, onChange, singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 15.sp), cursorBrush = SolidColor(X.Blue),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun Btn(text: String, white: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(16.dp)).background(if (white) Color.White else Color(0x14FFFFFF)).press().clickable(onClick = onClick),
        contentAlignment = Alignment.Center) { Text(text, color = if (white) X.Void else Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
}

// ───────────────────────────── login ─────────────────────────────

@Composable
fun LoginScreen(onDone: () -> Unit) {
    var url by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().padding(22.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        Logo(96.dp)
        Spacer(Modifier.height(18.dp))
        Text("Xcoder AI", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
        Text("Connect your hub once. Only you can use this app.", color = X.Sub, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, bottom = 22.dp))
        Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(28.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Field(url, { url = it }, "Hub address")
            Field(key, { key = it }, "Owner key", secret = true)
            err?.let { Text(it, color = X.Glow, fontSize = 13.sp) }
            Btn(if (busy) "Checking…" else "Connect") {
                if (busy) return@Btn
                busy = true; err = null
                Store.hubUrl = url.trim(); Store.ownerKey = key.trim()
                scope.launch {
                    runCatching { Hub.models() }.onSuccess { onDone() }.onFailure { Store.ownerKey = ""; err = it.message ?: "Couldn't reach the hub." }
                    busy = false
                }
            }
        }
    }
}

// ───────────────────────────── chat ─────────────────────────────

data class Msg(val role: String, val text: String, val model: String = "", val note: Boolean = false)

object ChatState {
    val msgs = mutableStateListOf<Msg>()
    var mode by mutableStateOf("chat")
    var models by mutableStateOf<List<ModelInfo>>(emptyList())
    var picked by mutableStateOf<Int?>(null)   // null = auto (strongest healthy)
    var busy by mutableStateOf(false)
}

@Composable
fun ChatScreen(sheet: MutableState<(@Composable () -> Unit)?>) {
    val s = ChatState
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var input by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { while (true) { runCatching { Hub.models() }.onSuccess { s.models = it }; delay(60_000) } }
    val current = s.models.firstOrNull { it.id == s.picked } ?: s.models.firstOrNull()
    LaunchedEffect(s.msgs.size, s.msgs.lastOrNull()?.text?.length) { if (s.msgs.isNotEmpty()) list.animateScrollToItem(s.msgs.lastIndex) }

    fun send() {
        val q = input.trim(); if (q.isEmpty() || s.busy) return
        input = ""; s.busy = true
        s.msgs += Msg("user", q)
        val history = s.msgs.filter { !it.note }.map { (if (it.role == "user") "user" else "assistant") to it.text }
        s.msgs += Msg("ai", "", current?.name ?: "")
        scope.launch {
            runCatching {
                Hub.chat(history, s.mode, s.picked) { kind, v ->
                    val i = s.msgs.lastIndex
                    when (kind) {
                        "model" -> s.msgs[i] = s.msgs[i].copy(model = v)
                        "note" -> s.msgs.add(i, Msg("note", v, note = true))
                        "text" -> s.msgs[i] = s.msgs[i].copy(text = s.msgs[i].text + v)
                        "reset" -> s.msgs[i] = s.msgs[i].copy(text = "")
                    }
                }
            }.onFailure { e -> val i = s.msgs.lastIndex; s.msgs[i] = s.msgs[i].copy(text = e.message ?: "Couldn't reach the hub.") }
            s.busy = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Logo(36.dp)
            Row(Modifier.widthIn(max = 220.dp).glass(RoundedCornerShape(50)).press().clickable { sheet.value = { ModelSheet { sheet.value = null } } }
                .padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Dot(healthColor(current?.health ?: "warn"))
                Text(current?.name ?: "Loading models…", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                Icon(Icons.Default.KeyboardArrowDown, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(38.dp).glass(RoundedCornerShape(50)).press().clickable { if (!s.busy) s.msgs.clear() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Add, "New chat", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
        Row(Modifier.padding(start = 16.dp, bottom = 8.dp).glass(RoundedCornerShape(50)).padding(4.dp)) {
            listOf("chat" to "Chat", "code" to "Code").forEach { (k, l) ->
                Box(Modifier.clip(RoundedCornerShape(50)).background(if (s.mode == k) Color.White else Color.Transparent).clickable { s.mode = k }
                    .padding(horizontal = 16.dp, vertical = 7.dp)) { Text(l, color = if (s.mode == k) X.Void else X.Sub, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 170.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (s.msgs.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Logo(72.dp); Spacer(Modifier.height(14.dp))
                    Text("Ask Xcoder anything", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("The strongest healthy model answers; if it's busy, the next one carries on.", color = X.Sub, fontSize = 13.sp,
                        modifier = Modifier.padding(top = 4.dp, start = 20.dp, end = 20.dp))
                }
            }
            items(s.msgs) { m -> Bubble(m) }
        }
    }
    // Composer: a glass pill above the dock.
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Row(Modifier.navigationBarsPadding().imePadding().padding(start = 12.dp, end = 12.dp, bottom = 84.dp).fillMaxWidth()
            .glass(RoundedCornerShape(26.dp), lifted = true).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(horizontal = 10.dp).heightIn(min = 24.dp), contentAlignment = Alignment.CenterStart) {
                if (input.isEmpty()) Text("Ask Xcoder anything…", color = X.Sub, fontSize = 15.sp)
                BasicTextField(input, { input = it }, textStyle = TextStyle(color = Color.White, fontSize = 15.sp), cursorBrush = SolidColor(X.Blue),
                    maxLines = 6, modifier = Modifier.fillMaxWidth())
            }
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(50)).background(if (s.busy) Color(0x33FFFFFF) else X.Red).press().clickable { send() },
                contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = Color.White, modifier = Modifier.size(18.dp)) }
        }
    }
}

@Composable
fun Bubble(m: Msg) {
    when (m.role) {
        "user" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)).background(X.UserBubble).padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(m.text, color = Color.White, fontSize = 15.sp)
            }
        }
        "note" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Text(m.text, color = X.Sub, fontSize = 11.5.sp, modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0x0DFFFFFF)).padding(horizontal = 12.dp, vertical = 5.dp))
        }
        else -> Column(Modifier.widthIn(max = 340.dp).glass(RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)).padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Dot(X.Ok, 6.dp); Text(m.model.ifBlank { "Thinking" }, color = X.Sub, fontSize = 11.sp)
            }
            Spacer(Modifier.height(4.dp))
            if (m.text.isEmpty()) Text("…", color = Color.White, fontSize = 18.sp) else Rich(m.text)
        }
    }
}

/** Plain text with ``` code blocks in a dark mono box (copy by long-press later). */
@Composable
fun Rich(text: String) {
    val parts = text.split("```")
    parts.forEachIndexed { i, part ->
        if (i % 2 == 1) {
            val code = part.substringAfter('\n', part)
            Box(Modifier.padding(vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0x59000000)).horizontalScroll(rememberScrollState()).padding(10.dp)) {
                Text(code.trimEnd(), color = Color(0xFFC9D6F2), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            }
        } else if (part.isNotBlank()) Text(part.trim(), color = Color.White, fontSize = 15.sp, lineHeight = 21.sp)
    }
}

@Composable
fun ModelSheet(onClose: () -> Unit) {
    val s = ChatState
    Text("Models · strongest first", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (s.picked == null) Color(0x297FA6FF) else Color(0x0DFFFFFF))
        .clickable { s.picked = null; onClose() }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Auto: the strongest healthy model, then the next in order", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Box(Modifier.size(44.dp, 26.dp).clip(RoundedCornerShape(13.dp)).background(if (s.picked == null) X.Ok else Color(0x33FFFFFF)))
    }
    Spacer(Modifier.height(8.dp))
    LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(s.models) { i, m ->
            val on = s.picked == m.id
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (on) Color(0x297FA6FF) else Color(0x0AFFFFFF)).press()
                .clickable { s.picked = m.id; onClose() }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${i + 1}", color = X.Sub, fontWeight = FontWeight.ExtraBold, modifier = Modifier.width(22.dp))
                Column(Modifier.weight(1f)) {
                    Text(m.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Dot(healthColor(m.health), 7.dp)
                        Text("${m.provider} · strength ${m.strength}${m.ms?.let { " · ${it} ms" } ?: ""}", color = X.Sub, fontSize = 11.5.sp, maxLines = 1)
                    }
                }
                Box(Modifier.size(64.dp, 6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x1AFFFFFF))) {
                    Box(Modifier.fillMaxWidth(m.limitPct.coerceIn(0, 100) / 100f).height(6.dp).background(if (m.limitPct > 80) X.Red else X.Blue))
                }
            }
        }
    }
}

// ───────────────────────────── dashboard ─────────────────────────────

@Composable
fun DashScreen() {
    var st by remember { mutableStateOf<JSONObject?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { while (true) { runCatching { Hub.stats() }.onSuccess { st = it; err = null }.onFailure { err = it.message }; delay(30_000) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 100.dp)) {
        item { Header("Dashboard") { Chip(if (err == null) "Hub online" else "Hub offline", if (err == null) X.Ok else X.Red) } }
        val s = st
        if (s == null) { item { Card { Lbl(err ?: "Loading…") } }; return@LazyColumn }
        item {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val up = s.optInt("modelsUp"); val tot = s.optInt("modelsTotal").coerceAtLeast(1)
                val a = s.optJSONObject("answers"); val ok = a?.optInt("ok") ?: 0; val all = (a?.optInt("total") ?: 0)
                RingStat(100 * up / tot, X.Ok, "Models up", "$up of $tot", Modifier.weight(1f).glass().padding(vertical = 12.dp))
                RingStat(s.optInt("limitsPct"), X.Blue, "Limits used", "today", Modifier.weight(1f).glass().padding(vertical = 12.dp))
                RingStat(if (all == 0) 100 else 100 * ok / all, X.Glow, "Answers", "0 errors shown", Modifier.weight(1f).glass().padding(vertical = 12.dp))
            }
        }
        item {
            Card {
                Lbl("Requests today · by hour")
                val h = s.optJSONArray("hours"); val vals = (0 until (h?.length() ?: 0)).map { h!!.optInt(it) }
                Curve(vals, Modifier.fillMaxWidth().height(90.dp).padding(top = 8.dp))
            }
        }
        item {
            Card {
                Lbl("Limits used today"); Spacer(Modifier.height(8.dp))
                val l = s.optJSONArray("limits")
                for (i in 0 until (l?.length() ?: 0)) { val o = l!!.getJSONObject(i); BarRow(o.optString("name"), o.optInt("pct")) }
            }
        }
        item {
            Card {
                Lbl("Health check · every 30 min")
                val h = s.optJSONArray("health")
                for (i in 0 until (h?.length() ?: 0)) {
                    val o = h!!.getJSONObject(i)
                    InfoRow(o.optString("name"), if (o.isNull("ms")) o.optString("health") else "${o.optInt("ms")} ms", healthColor(o.optString("health")))
                }
            }
        }
        item {
            Card {
                Lbl("Workers and tasks")
                val t = s.optJSONArray("tasks")
                for (i in 0 until (t?.length() ?: 0)) {
                    val o = t!!.getJSONObject(i); val stt = o.optString("status")
                    InfoRow("#${o.optInt("id")} ${o.optString("title")}", stt, when (stt) { "done" -> X.Ok; "failed" -> X.Red; else -> X.Warn })
                }
            }
        }
    }
}

@Composable
fun BarRow(name: String, pct: Int) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, color = Color.White, fontSize = 12.5.sp, modifier = Modifier.width(100.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x14FFFFFF))) {
            Box(Modifier.fillMaxWidth(pct.coerceIn(0, 100) / 100f).height(10.dp).clip(RoundedCornerShape(6.dp))
                .background(Brush.horizontalGradient(if (pct > 80) listOf(Color(0xFF8A0B12), X.Red) else listOf(Color(0xFF2B4A8C), X.Blue))))
        }
        Text("$pct%", color = X.Sub, fontSize = 12.sp, modifier = Modifier.width(40.dp))
    }
}

@Composable
fun InfoRow(text: String, right: String, dot: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Dot(dot); Text(text, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(right, color = X.Sub, fontSize = 12.sp)
    }
}

// ───────────────────────────── keys ─────────────────────────────

@Composable
fun KeysScreen() {
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    var keys by remember { mutableStateOf<List<KeyInfo>>(emptyList()) }
    val shown = remember { mutableStateMapOf<Int, String>() }
    var host by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    var detect by remember { mutableStateOf("The provider is recognised from the key.") }
    var busy by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) { runCatching { Hub.keys() }.onSuccess { keys = it } }
    LaunchedEffect(value, host) {
        if (value.length < 6) { detect = "The provider is recognised from the key."; return@LaunchedEffect }
        delay(350); runCatching { Hub.detect(value, host) }.onSuccess { detect = if (it.isNotBlank()) "Recognised: $it" else "Add the host for this key." }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 100.dp)) {
        item { Header("Keys") { Chip("${keys.size} keys") } }
        item {
            Card {
                Lbl("Add a key · any provider, any host"); Spacer(Modifier.height(10.dp))
                Field(host, { host = it }, "Host (optional), e.g. api.example.com/v1"); Spacer(Modifier.height(10.dp))
                Field(value, { value = it }, "Paste the key", secret = true); Spacer(Modifier.height(8.dp))
                Text(detect, color = X.Sub, fontSize = 12.5.sp); Spacer(Modifier.height(10.dp))
                Btn(if (busy) "Testing…" else "Test and add") {
                    if (busy || value.isBlank()) return@Btn
                    busy = true
                    scope.launch {
                        runCatching { Hub.addKey(value.trim(), host.trim()) }
                            .onSuccess { detect = "Added. New models from this key are ranked into the model pill."; value = ""; host = ""; tick++ }
                            .onFailure { detect = it.message ?: "That key didn't work." }
                        busy = false
                    }
                }
            }
        }
        item {
            Card {
                if (keys.isEmpty()) Lbl("No keys yet.")
                keys.forEachIndexed { i, k ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x0FFFFFFF)))
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(X.Blue.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                            Text(k.provider.take(1), color = X.Blue, fontWeight = FontWeight.ExtraBold)
                        }
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(k.provider, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Dot(if (k.status == "ready") X.Ok else if (k.status == "disabled") X.Red else X.Warn, 7.dp)
                            }
                            Text(shown[k.id] ?: k.masked, color = X.Sub, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                            if (k.host.isNotBlank()) Text(k.host, color = X.Sub.copy(alpha = 0.7f), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                        }
                        RoundIcon(if (shown.containsKey(k.id)) Icons.Default.VisibilityOff else Icons.Default.Visibility) {
                            if (shown.containsKey(k.id)) shown.remove(k.id) else scope.launch { runCatching { Hub.reveal(k.id) }.onSuccess { shown[k.id] = it } }
                        }
                        RoundIcon(Icons.Default.ContentCopy) { scope.launch { runCatching { Hub.reveal(k.id) }.onSuccess { clip.setText(AnnotatedString(it)) } } }
                        RoundIcon(Icons.Default.Delete) { scope.launch { runCatching { Hub.deleteKey(k.id) }; tick++ } }
                    }
                }
            }
        }
    }
}

@Composable
fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Box(Modifier.size(32.dp).clip(RoundedCornerShape(50)).background(Color(0x0FFFFFFF)).press().clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp))
    }
}

// ───────────────────────────── server ─────────────────────────────

data class ServerApp(val name: String, val emoji: String, val id: String)
val SERVER_APPS = listOf(ServerApp("Files", "🗂", "files"), ServerApp("Terminal", "⌨", "term"), ServerApp("Android", "🤖", "android"),
    ServerApp("Test lab", "🧪", "lab"), ServerApp("Windows", "🪟", "win"), ServerApp("iPhone", "📱", "ios"), ServerApp("Browser", "🌐", "browser"),
    ServerApp("Hub", "⚙", "hub"), ServerApp("Logs", "📜", "logs"), ServerApp("Backups", "☁", "backup"), ServerApp("Deploys", "🚀", "deploy"),
    ServerApp("Developer", "🛠", "dev"))

@Composable
fun ServerScreen(act: MainActivity, sheet: MutableState<(@Composable () -> Unit)?>) {
    var sv by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(Unit) { while (true) { runCatching { Hub.server() }.onSuccess { sv = it }; delay(10_000) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 100.dp)) {
        val cores = sv?.optJSONObject("cpu")?.optInt("cores") ?: 0
        val gb = { b: Long -> (b / 1_073_741_824.0).let { "%.0f".format(it) } }
        val mem = sv?.optJSONObject("mem"); val disk = sv?.optJSONObject("disk")
        Header("Oracle server") { Chip(if (sv == null) "Connecting" else "$cores cores · ${gb(mem?.optLong("total") ?: 0)} GB", if (sv == null) X.Warn else X.Ok) }
        Card {
            Lbl("Live")
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val pct = { u: Long, t: Long -> if (t > 0) (100 * u / t).toInt() else 0 }
                RingStat(sv?.optJSONObject("cpu")?.optInt("pct") ?: 0, X.Blue, "CPU", "$cores cores", Modifier.weight(1f))
                RingStat(pct(mem?.optLong("used") ?: 0, mem?.optLong("total") ?: 0), X.Ok, "Memory", "${gb(mem?.optLong("used") ?: 0)} / ${gb(mem?.optLong("total") ?: 0)} GB", Modifier.weight(1f))
                RingStat(pct(disk?.optLong("used") ?: 0, disk?.optLong("total") ?: 0), X.Warn, "Disk", "${gb(disk?.optLong("used") ?: 0)} / ${gb(disk?.optLong("total") ?: 0)} GB", Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(6.dp))
        val rows = SERVER_APPS.chunked(4)
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { a ->
                    Column(Modifier.width(74.dp).clickable {
                        if (a.id == "dev") openDeveloper(act, sheet)
                        else sheet.value = { ComingSheet(a, sv?.optString("android").orEmpty()) }
                    }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(58.dp).glass(RoundedCornerShape(18.dp)).press(), contentAlignment = Alignment.Center) {
                            Text(a.emoji, fontSize = 24.sp)
                            if (a.id == "dev") Text("🔒", fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp))
                        }
                        Text(a.name, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun ComingSheet(a: ServerApp, android: String) {
    Text(a.name, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    Text("Coming in the next update.", color = X.Sub, fontSize = 14.sp)
    if (a.id == "android" || a.id == "lab") {
        Spacer(Modifier.height(10.dp))
        InfoRow("Android on the server", android.ifBlank { "setting up…" }.substringAfter(' ').substringAfter(' '),
            if (android.contains("READY")) X.Ok else if (android.contains("FAILED")) X.Red else X.Warn)
    }
}

// Developer settings: fingerprint first, PIN backup (set on first use).
fun openDeveloper(act: MainActivity, sheet: MutableState<(@Composable () -> Unit)?>) {
    if (!Store.hasPin()) { sheet.value = { PinPad("Set a backup PIN", setting = true) { sheet.value = { DevSettings() } } }; return }
    act.fingerprint(onOk = { sheet.value = { DevSettings() } }, onUsePin = { sheet.value = { PinPad("Enter your PIN") { sheet.value = { DevSettings() } } } })
}

@Composable
fun PinPad(title: String, setting: Boolean = false, onOk: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var first by remember { mutableStateOf<String?>(null) }
    var msg by remember { mutableStateOf(if (setting) "Used when the fingerprint can't open it." else "") }
    Text(if (setting && first != null) "Enter it again" else title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
    Text(msg, color = X.Sub, fontSize = 13.sp)
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.Center) {
        repeat(4) { i -> Box(Modifier.padding(horizontal = 6.dp).size(14.dp).clip(RoundedCornerShape(50)).background(if (i < pin.length) X.Ice else Color(0x33FFFFFF))) }
    }
    val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "⌫")
    keys.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.Center) {
            row.forEach { k ->
                Box(Modifier.padding(horizontal = 8.dp).size(64.dp, 56.dp).clip(RoundedCornerShape(50)).background(if (k.isEmpty()) Color.Transparent else Color(0x12FFFFFF))
                    .clickable(enabled = k.isNotEmpty()) {
                        pin = if (k == "⌫") pin.dropLast(1) else (pin + k).take(4)
                        if (pin.length == 4) {
                            if (setting) {
                                if (first == null) { first = pin; pin = "" }
                                else if (first == pin) { Store.setPin(pin); onOk() } else { msg = "They didn't match. Try again."; first = null; pin = "" }
                            } else if (Store.pinOk(pin)) onOk() else { msg = "Wrong PIN."; pin = "" }
                        }
                    }, contentAlignment = Alignment.Center) { Text(k, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
fun DevSettings() {
    Text("Developer settings", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(10.dp))
    listOf("Hub code and updates", "Workers and playbooks", "Raw logs and digest", "Memory and bank", "Deploy keys", "Danger zone").forEach {
        InfoRow("🛠 $it", "next update", X.Warn)
    }
    Spacer(Modifier.height(8.dp))
    Btn("Sign out of this hub", white = false) { Store.ownerKey = "" }
}
