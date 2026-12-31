package com.example.streamnest

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/*
 * Settings in Surf UI (0.9.78): the same settings as in every theme, sorted by what they are for.
 */

@Composable
internal fun SurfSettingsPage(title: String, onBack: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize()) {
    SurfRoom(Color(0xFF3D5A78))
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(bottom = 40.dp)) { PageHeader(title, onBack); content() }
}

@Composable
internal fun SurfSetting(icon: ImageVector?, title: String, sub: String, enabled: Boolean, badge: String?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).press(0.985f) { if (enabled) onClick() }.graphicsLayer { alpha = if (enabled) 1f else 0.45f }.padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, Modifier.size(23.dp), tint = Color.White); Spacer(Modifier.width(15.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp, color = Color.White)
            if (sub.isNotBlank()) Text(sub, Modifier.padding(top = 1.dp), fontSize = 13.sp, lineHeight = 17.sp, color = Color(0xADFFFFFF))
        }
        if (badge != null) Text(badge, Modifier.padding(start = 10.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(horizontal = 10.dp, vertical = 3.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = SurfInk)
        Icon(Icons.Default.ChevronRight, null, Modifier.padding(start = 8.dp).size(19.dp), tint = Color(0x8CFFFFFF))
    }
}

@Composable
internal fun ColumnScope.SurfSettingsRoot(vm: AppViewModel, open: (String) -> Unit, query: String, onQuery: (String) -> Unit) {
    val texts by vm.texts.collectAsStateWithLifecycle()
    val me by vm.current.collectAsStateWithLifecycle(); val user by Cloud.user.collectAsStateWithLifecycle()
    val newer by Updater.available.collectAsStateWithLifecycle()
    fun v(k: String) = texts[k] ?: Defaults[k] ?: ""
    if (query.isBlank()) Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().press(0.98f) { open("account") }.clip(RoundedCornerShape(32.dp)).background(Color(0x1AFFFFFF)).border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(32.dp)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        ProfileAvatar(vm, me, 62.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(me?.name.orEmpty(), fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (user != null) "Signed in, phone and TV share this account" else "Sign in to keep everything", fontSize = 13.sp, color = Color(0xBDFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Default.ChevronRight, null, Modifier.size(20.dp), tint = Color(0x8CFFFFFF))
    }
    Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) { SurfField(query, "Search settings", Icons.Default.Search, go = androidx.compose.ui.text.input.ImeAction.Search, onChange = onQuery) }
    if (query.isNotBlank()) { SettingsSearchResults(query, open); return }
    val off = HomeHide.set(v("rowsHidden")).size
    val june = Friend.june(texts)
    Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("Look", "Theme, icon, bar", { open("layout") }) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) { listOf(Color(0xFF4F86A8), Color(0xFF39476B), Color(0xFF16204A)).forEach { c -> Box(Modifier.weight(1f).height(66.dp).clip(RoundedCornerShape(14.dp)).background(Brush.verticalGradient(listOf(c, SurfNight))).border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(14.dp))) } }
            }
            Tile("Home", if (off == 0) "Every section is on" else "$off off", { open("homeLayout") }) { Column(verticalArrangement = Arrangement.spacedBy(5.dp)) { listOf(1f to 28, 0.88f to 13, 0.7f to 13).forEach { (w, h) -> Box(Modifier.fillMaxWidth(w).height(h.dp).clip(RoundedCornerShape(7.dp)).background(Color(0x4AFFFFFF))) } } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("Playback", "Quality, player, next episode", { open("play") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(46.dp).clip(CircleShape).background(Color.White), Alignment.Center) { Icon(Icons.Default.PlayArrow, null, Modifier.size(28.dp), tint = SurfInk) }
                    Box(Modifier.padding(start = 12.dp).weight(1f).height(8.dp).clip(CircleShape).background(Color(0x4AFFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(0.5f).clip(CircleShape).background(Color.White)) }
                }
            }
            val size = v("subSize").toFloatOrNull() ?: 20f
            Tile("Subtitles", v("subLangs").split(",").firstOrNull()?.trim()?.replaceFirstChar { it.uppercase() }.orEmpty() + ", size ${size.toInt()}", { open("subs") }) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Wait for me", Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xB00A080B)).padding(horizontal = 12.dp, vertical = 7.dp), fontSize = 17.sp, fontWeight = if (isOn(v("subBold"))) FontWeight.Bold else FontWeight.Medium, color = parseColor(v("subColor")) ?: Color.White) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("AI friend", if (june) "June" else "Aiden", { open("friend") }) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(false, true).forEach { j -> FriendFace(62.dp, Modifier.graphicsLayer { alpha = if (j == june) 1f else 0.45f }, j) } } }
            Tile("Touch and sound", "Swipes, brightness, volume", { open("touch") }) {
                Canvas(Modifier.fillMaxSize()) {
                    drawRoundRect(Color(0x1FFFFFFF), size = Size(size.width, 60.dp.toPx()), cornerRadius = CornerRadius(14.dp.toPx()))
                    val h = 60.dp.toPx(); listOf(0.34f, 0.66f).forEach { drawLine(Color(0x33FFFFFF), Offset(size.width * it, 0f), Offset(size.width * it, h), 2.dp.toPx()) }
                    val st = 3.5.dp.toPx(); val a = 6.dp.toPx()
                    fun arrow(x: Float, up: Boolean) { val t = h * 0.3f; val b = h * 0.7f; val tip = if (up) t else b; val s = if (up) 1 else -1; drawLine(Color.White, Offset(x, t), Offset(x, b), st, androidx.compose.ui.graphics.StrokeCap.Round); drawLine(Color.White, Offset(x, tip), Offset(x - a, tip + a * s), st, androidx.compose.ui.graphics.StrokeCap.Round); drawLine(Color.White, Offset(x, tip), Offset(x + a, tip + a * s), st, androidx.compose.ui.graphics.StrokeCap.Round) }
                    arrow(size.width * 0.17f, true); arrow(size.width * 0.83f, false)
                }
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    SettingsCard {
        SettingRow(Icons.Default.Extension, "Sources and extensions", "Your sources, extensions and filters") { open("content") }
        RowDivider(18.dp)
        SettingRow(Icons.Default.Dns, "Network", (DnsProviders[texts["dns"] ?: "cloudflare"]?.first ?: "System default") + ", VPN") { open("network") }
        RowDivider(18.dp)
        SettingRow(Icons.Default.Link, "Integrations", "Keys, ratings, debrid services") { open("integrations") }
        RowDivider(18.dp)
        SettingRow(Icons.Default.Notifications, "Notifications", "New episodes of what is in My list") { open("notifications") }
        RowDivider(18.dp)
        SettingRow(Icons.Default.AutoAwesome, "Extras", "Bedtime mode, Pick together and more: each off until you turn it on") { open("extras") }   // 0.9.85
    }
    Spacer(Modifier.height(12.dp))
    SettingsCard {
        SettingRow(Icons.Default.NewReleases, "What\u2019s new", if (newer != null) "Version ${newer?.versionName} is ready" else "Version ${vm.appVersion}", badge = if (newer != null) "Update" else null) { open("updates") }
        RowDivider(18.dp)
        SettingRow(Icons.Default.Tune, "Start-up and storage", if (Public.dev) "Opening, profiles, cache, Developer\u2019s Corner" else "Opening, profiles, cache") { open("advanced") }
        RowDivider(18.dp)
        SettingRow(Icons.Default.Info, "Licences and thanks", "") { open("about") }
    }
    Row(Modifier.fillMaxWidth().padding(top = 30.dp), Arrangement.Center, Alignment.CenterVertically) { AppLogo(vm, 28.dp); if (t("appName") == Brand.NAME) SurfOwnName(21.sp, Modifier.padding(start = 7.dp)) else Text(t("appName"), Modifier.padding(start = 7.dp), fontSize = 21.sp, fontFamily = BrandFont, fontWeight = FontWeight.Bold); Text("by Rick", Modifier.padding(start = 7.dp, top = 4.dp), fontSize = 13.sp, color = Color(0xADFFFFFF)) }
}

@Composable
private fun RowScope.Tile(name: String, line: String, onClick: () -> Unit, picture: @Composable () -> Unit) {
    Column(Modifier.weight(1f).height(160.dp).press(0.96f, onClick).surfEdge(32.dp, 18.dp).clip(RoundedCornerShape(32.dp)).background(Color(0x17FFFFFF)).border(1.dp, Color(0x17FFFFFF), RoundedCornerShape(32.dp)).padding(16.dp)) {
        Box(Modifier.fillMaxWidth().weight(1f)) { picture() }
        Text(name, fontSize = 17.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, color = Color.White, maxLines = 1)
        Text(line, fontSize = 13.sp, color = Color(0xBDFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Who your AI friend is, how they sound and what they may do. */
@Composable
internal fun ColumnScope.SurfFriendSettings(vm: AppViewModel, open: (String) -> Unit) {
    val texts by vm.texts.collectAsStateWithLifecycle(); val june = Friend.june(texts)
    var voice by remember { mutableStateOf(vm.store("aiVoiceOut") != "no") }
    var facts by remember { mutableStateOf(Friend.facts(vm)) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp)) {
        listOf(false to "Aiden", true to "June").forEach { (j, n) ->
            val on = j == june
            Column(Modifier.weight(1f).press(0.96f) { Friend.pick(vm, j) }.clip(RoundedCornerShape(34.dp)).background(if (on) Color(0x2EFFFFFF) else Color(0x12FFFFFF)).border(if (on) 3.dp else 1.dp, if (on) Color.White else Color(0x17FFFFFF), RoundedCornerShape(34.dp)).padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                FriendFace(112.dp, june = j); Text(n, Modifier.padding(top = 11.dp), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Color.White); Text(if (j) "Her voice" else "His voice", fontSize = 13.sp, color = Color(0xBDFFFFFF))
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    SettingsCard {
        ToggleRow("Speak out loud", "Off: answers are only written", voice) { voice = it; vm.storePut("aiVoiceOut", if (it) "yes" else "no") }
        RowDivider(18.dp)
        ToggleRow("Next episodes ready", "On Wi-Fi, when you open the app: the next episode of what you watch is downloaded", texts["friendNext"] == "yes") { vm.setText("friendNext", if (it) "yes" else "no") }
        RowDivider(18.dp)
        ToggleRow("Picks on Home", "A row built from what you love", isOn(texts["showRecs"] ?: Defaults["showRecs"] ?: "yes")) { vm.setText("showRecs", if (it) "yes" else "no") }
        RowDivider(18.dp)
        ToggleRow("Ask how it was", "After a film: Go for it, Skip, Just surfing", isOn(texts["askVote"] ?: "yes")) { vm.setText("askVote", if (it) "yes" else "no") }
    }
    // 0.9.82: after long scrolling on Home without choosing.
    SectionLabel("When you can't choose")
    Box(Modifier.padding(horizontal = 16.dp)) { SurfTabs(listOf("Comes out", "Only knocks", "Never"), listOf("out", "knock", "never").indexOf(Genie.mode(texts))) { vm.setText("friendGenie", listOf("out", "knock", "never")[it]) } }
    if (facts.isNotEmpty()) {
        SectionLabel("What you told ${if (june) "June" else "Aiden"}")
        SettingsCard { facts.forEachIndexed { i, f -> if (i > 0) RowDivider(18.dp); Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text(f, Modifier.weight(1f), fontSize = 15.sp, color = Color.White); Box(Modifier.size(44.dp).press(0.86f) { Friend.forget(vm, f); facts = facts - f }, Alignment.Center) { Icon(Icons.Default.Close, "Forget this", Modifier.size(19.dp), tint = Color(0xBDFFFFFF)) } } } }
    }
    if (!june) { SectionLabel("Aiden\u2019s voice"); SettingsCard { Box(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) { AiVoicePicker(vm) } } }
    Spacer(Modifier.height(14.dp))
    SettingsCard { SettingRow(Icons.Default.Key, "Keys and memory", "Provider, model, forget what we talked about") { open("integrations") } }
}
