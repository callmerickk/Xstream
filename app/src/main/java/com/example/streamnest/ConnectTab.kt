package com.example.streamnest

import android.app.Activity
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Gif
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.BatteryFull
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.repeatOnLifecycle
import com.example.streamnest.xconnect.XcCall
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Xstream's Connect tab: the Xconnect app itself (0.9.41, the same screens as the shortcut), with an arrow back to Xstream.
 * Xstream's own bottom bar steps aside while it shows ([LiquidChrome.threadOpen]); the window resizes for the keyboard.
 */
@Composable
fun ConnectTab(onExit: () -> Unit, onTogether: () -> Unit) {
    val ctx = LocalContext.current
    val surf = LocalSurf.current
    DisposableEffect(Unit) {
        LiquidChrome.threadOpen.value = !surf
        val w = generateSequence(ctx) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()?.window
        w?.let { KeyFit.hold(it) }
        onDispose { LiquidChrome.threadOpen.value = false; w?.let { KeyFit.free(it) } }
    }
    ConnectScreens(onExit, onTogether, onJoin = {})
}

/** Xconnect with your real friends, for the shortcut app and for the Connect tab. [onJoin]: an invite was just set
 *  ([JoinIntent]); outside Xstream that opens Xstream, which then joins the room. */
@Composable
fun ConnectScreens(onExit: (() -> Unit)?, onTogether: () -> Unit, onJoin: () -> Unit) {
    val ctx = LocalContext.current
    remember { SocialXcStore.init(ctx); true }
    // Only while these screens are really on the phone's screen: no reading in the background, and a message that comes then
    // still gives a notification (an open chat used to keep it quiet).
    val life = androidx.compose.ui.platform.LocalLifecycleOwner.current
    LaunchedEffect(Unit) { Cloud.user.first { it != null }; XcNames.load(ctx) }
    LaunchedEffect(life) { life.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { SocialXcStore.live() } }
    androidx.compose.runtime.CompositionLocalProvider(LocalJoin provides onJoin) { XconnectHome(
        SocialXcStore,
        onExit = onExit,
        onCall = { c -> callAgain(c, onTogether, onJoin) },
        rooms = { ConnectRooms(onTogether, onJoin) },
        pickNew = { done -> NewChatSheet(done) },
    ) { ConnectYou() } }
}

/** A call entry was a ring to watch together: join that room if it's recent, else start a new one. */
private fun callAgain(c: XcCall, onTogether: () -> Unit, onJoin: () -> Unit) {
    val fresh = System.currentTimeMillis() - c.at < 3 * 3_600_000L
    if (c.code.isNotBlank() && fresh && Together.code.value != c.code) { joinRoom(c.code, c.name, c.title); onJoin() } else onTogether()
}

private fun joinRoom(code: String, from: String, title: String) {
    JoinIntent.from.value = from
    JoinIntent.title.value = title
    JoinIntent.asked = true
    JoinIntent.code.value = code
}

internal class LiveRoom(val code: String, val title: String, val who: String, val at: Long, val planned: Boolean, val image: String? = null) { var go: () -> Unit = {}; fun join() { joinRoom(code, who, title); go() } }

/** Friends' rooms that are on now. [LocalJoin]: how the room is reached from here. */
internal val LocalJoin = androidx.compose.runtime.staticCompositionLocalOf<() -> Unit> { {} }
@Composable
internal fun rememberLiveRooms(onJoin: () -> Unit = LocalJoin.current): List<LiveRoom> {
    val myRoom by Together.code.collectAsState()
    val items by Social.items.collectAsState()
    val calls by ConnectCalls.list.collectAsState()
    val now = System.currentTimeMillis()
    return remember(items, calls, myRoom) {
        val plans = items.flatMap { i -> i.plans.filter { p -> p.room != null && p.by != Social.me && now - p.at in -15 * 60_000L..4 * 3_600_000L }.map { p -> LiveRoom(p.room!!, i.meta.name, p.byName, p.at, true, i.meta.background ?: i.meta.poster) } }
        val rings = calls.filter { it.incoming && it.code.isNotBlank() && now - it.at < 2 * 3_600_000L }.map { LiveRoom(it.code, it.title, it.name, it.at, false) }
        (plans + rings).filter { it.code != myRoom }.sortedByDescending { it.at }.distinctBy { it.code }.onEach { it.go = onJoin }
    }
}

@Composable
private fun ConnectRooms(onTogether: () -> Unit, onJoin: () -> Unit) {
    if (XcSurf.look) { SurfRooms(onTogether, onJoin); return }
    val myRoom by Together.code.collectAsState()
    val music by ListenRoom.isMusicRoom.collectAsState()
    val remote by Together.remote.collectAsState()
    val members by Together.members.collectAsState()
    val items by Social.items.collectAsState()
    val calls by ConnectCalls.list.collectAsState()
    val now = System.currentTimeMillis()
    val rooms = remember(items, calls, myRoom) {
        val fromPlans = items.flatMap { i ->
            i.plans.filter { p -> p.room != null && p.by != Social.me && now - p.at in -15 * 60_000L..4 * 3_600_000L }
                .map { p -> LiveRoom(p.room!!, i.meta.name, p.byName, p.at, true) }
        }
        val fromRings = calls.filter { it.incoming && it.code.isNotBlank() && now - it.at < 2 * 3_600_000L }
            .map { LiveRoom(it.code, it.title, it.name, it.at, false) }
        (fromPlans + fromRings).filter { it.code != myRoom }.sortedByDescending { it.at }.distinctBy { it.code }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 130.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { TopBar("Rooms", brand = false) {} }
        item {
            val code = myRoom
            if (code != null) RoomCard(
                if (music) Icons.Outlined.Headphones else Icons.Outlined.Movie,
                remote?.title?.takeIf { it.isNotBlank() } ?: if (music) "Listen together" else "Watch together",
                "You're in this room · ${members.size.coerceAtLeast(1)} here · code $code",
                "Open", live = true, onClick = onTogether,
            ) else RoomCard(Icons.Outlined.Groups, "Start a room", "Watch or listen together and invite friends", "Start", live = false, onClick = onTogether)
        }
        item { Text("Friends' rooms", Modifier.padding(start = 4.dp, top = 8.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = XcColors.Sub) }
        if (rooms.isEmpty()) item {
            Text("No live rooms from friends right now. When a friend rings you or a watch plan starts, it shows here.",
                Modifier.padding(4.dp), fontSize = 14.sp, color = XcColors.Sub)
        }
        items(rooms, key = { it.code }) { r ->
            RoomCard(Icons.Outlined.Movie, r.title.ifBlank { "A room" },
                (if (r.planned) "Plan by ${r.who} · " else "${r.who} rang you · ") + xcListTime(r.at), "Join", live = true) { joinRoom(r.code, r.who, r.title); onJoin() }
        }
    }
}

@Composable
private fun RoomCard(icon: ImageVector, title: String, line: String, action: String, live: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0x14FFFFFF)).border(1.dp, XcColors.Line, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x29E8323F)), Alignment.Center) { Icon(icon, null, tint = XcColors.Accent) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (live) Box(Modifier.padding(end = 6.dp).size(8.dp).clip(CircleShape).background(XcColors.Red))
                Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(line, fontSize = 13.sp, color = XcColors.Sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text(action, Modifier.clip(CircleShape).background(XcColors.Accent).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
            color = XcColors.OnAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}

@Composable
private fun ConnectYou() {
    val user by Cloud.user.collectAsState()
    val friends by Social.friends.collectAsState()
    val seeMe by Social.seeMe.collectAsState()
    val iCanSee by Social.iCanSee.collectAsState()
    val changed by ConnectLocal.changed.collectAsState()
    val receipts = remember(changed) { ConnectLocal.readReceipts }
    val name = Social.myName
    val ctx = LocalContext.current
    val tones by XcTones.changed.collectAsState()
    var tone by remember { mutableStateOf<String?>(null) }
    tone?.let { XcToneSheet(it, "", null) { tone = null } }
    var picking by remember { mutableStateOf(false) }
    if (picking) XcPictureSheet { picking = false }
    var rename by remember { mutableStateOf(false) }
    if (rename) XcFull({ rename = false }) { close -> XcNameGate(change = true) { close() } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 130.dp)) {
        TopBar("You", brand = false) {}
        if (XcSurf.look) {
            val nick by XcNames.mine.collectAsState()
            SurfCard(name, nick, user?.email) { rename = true }
            SurfLights()
        } else Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(name, Color(connectColor(Social.me)), false, 64.dp, Social.me)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(name, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                val nick by XcNames.mine.collectAsState()
                nick?.let { Text(if (it.isBlank()) "Set your username" else "@$it · change", Modifier.clip(RoundedCornerShape(8.dp)).clickable { rename = true }.padding(vertical = 3.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = XcColors.Accent) }
                user?.email?.let { Text(it, fontSize = 13.sp, color = XcColors.Sub) }
            }
        }
        YouHeader("Privacy")
        if (XcSurf.look) {
            val nowN by XcNow.changed.collectAsState(); val now = remember(nowN) { XcNow.sharing(ctx) }
            YouRow(Icons.Outlined.Headphones, "What I watch and hear", if (now) "Friends see it under Right now while it plays" else "Off: friends don't see what you play") {
                Switch(now, { XcNow.setSharing(ctx, it) }, colors = SwitchDefaults.colors(checkedTrackColor = XcColors.Accent)) }
        }
        val onl = remember(changed) { ConnectLocal.showOnline }
        YouRow(Icons.Outlined.Circle, "Show when I'm online", if (onl) "Friends see it, and you see theirs" else "Nobody sees it, and you can't see theirs") {
            Switch(onl, { ConnectLocal.showOnline = it }, colors = SwitchDefaults.colors(checkedTrackColor = XcColors.Accent))
        }
        YouRow(Icons.Outlined.DoneAll, "Read receipts", if (receipts) "Friends see when you've read their messages" else "Off: you won't send read times either") {
            Switch(receipts, { ConnectLocal.readReceipts = it }, colors = SwitchDefaults.colors(checkedTrackColor = XcColors.Accent))
        }
        val typing = remember(changed) { ConnectLocal.showTyping }
        YouRow(Icons.Outlined.Keyboard, "Typing", if (typing) "Friends see when you're typing" else "Off: friends don't see when you're typing") {
            Switch(typing, { ConnectLocal.showTyping = it }, colors = SwitchDefaults.colors(checkedTrackColor = XcColors.Accent))
        }
        val faces by XcFaces.changed.collectAsState()
        val face = remember(faces) { XcFaces.sharing(ctx) }
        YouRow(Icons.Outlined.AccountCircle, "Profile picture", if (face) "Your friends see your Xstream picture" else "Off: friends see your first letter") {
            Switch(face, { XcFaces.setSharing(ctx, it) }, colors = SwitchDefaults.colors(checkedTrackColor = XcColors.Accent))
        }
        // 0.9.83 (C1): Xconnect's own picture (a GIF, a link or one from the phone); nothing chosen = the Xstream one.
        val own = remember(faces) { XcFaces.ownKind(ctx) }
        YouRow(Icons.Outlined.Image, "Your picture", when (own) { "" -> "Your Xstream picture · change"; "gif" -> "Your GIF · change"; "video" -> "Your video · change"; else -> "Your own picture · change" }, { picking = true }) {}
        YouRow(Icons.Outlined.Visibility, "Who can see you", "${seeMe.size} can see what you watch · you see ${iCanSee.size}") {}
        YouRow(Icons.Outlined.Person, "Friends", "${friends.size} friends") {}
        YouRow(Icons.Outlined.Lock, "Encryption", "Chats are end-to-end encrypted when both have the new Xstream. Each chat's info shows it") {}
        YouHeader("Sounds")
        YouRow(Icons.Outlined.Call, "Ringtone", remember(tones) { XcTones.label(ctx, "r_all") } + " · a friend's own is in their chat info", { tone = "r_all" }) {}
        YouRow(Icons.Outlined.MusicNote, "Message sound", remember(tones) { XcTones.label(ctx, "m_all") } + " · a chat's own is in its info", { tone = "m_all" }) {}
        YouHeader("Calls when Xstream is closed")
        val pushReady by XcPush.ready.collectAsState()
        LaunchedEffect(Unit) { XcPush.register(ctx) }
        val sc = rememberCoroutineScope()
        YouRow(Icons.Outlined.PhoneInTalk, "Try it", when (pushReady) { true -> "Tap, then close Xstream. A test note comes in 10 seconds"; false -> "Not on yet: the server waits for the Firebase key"; null -> "Checking…" },
            { sc.launch { Snack.show(XcPush.test(ctx) ?: "Close Xstream now. The test comes in 10 seconds") } }) {}
        YouRow(Icons.Outlined.BatteryFull, "If it doesn't ring", "Open Xstream's settings: turn on Auto launch, and set battery to Unrestricted",
            { runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }) {}
        // 0.9.86: one row for everything calls need; it opens the calls page with all its lines.
        var callsPage by remember { mutableStateOf(false) }
        var callsTick by remember { mutableStateOf(0) }
        val callsOff = remember(callsTick, callsPage) { CallsReady.lines(ctx).filter { it.state != CallsReady.State.OK } }
        YouRow(Icons.Outlined.PhoneAndroid, "Calls on the lock screen", when { callsOff.any { it.state == CallsReady.State.OFF } -> "Still off: " + callsOff.filter { it.state == CallsReady.State.OFF }.joinToString { it.name.lowercase() }; callsOff.isNotEmpty() -> "Please check: " + callsOff.joinToString { it.name.lowercase() }; else -> "All set" },
            { callsPage = true }) {}
        if (callsPage) CallsReadyPage(fromStart = false) { callsPage = false; callsTick++ }
        YouHeader("Linked devices")
        YouRow(Icons.Outlined.PhoneAndroid, "This phone", "Signed in now") {}
        YouRow(Icons.Outlined.Devices, "Other devices", "Sign in with the same account on a TV or tablet to see your chats there") {}
    }
}

@Composable
private fun YouHeader(text: String) = if (XcSurf.look) XcHead(text) else
    Text(text, Modifier.padding(start = 18.dp, top = 18.dp, bottom = 4.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = XcColors.Accent)

@Composable
private fun YouRow(icon: ImageVector, title: String, line: String, onClick: (() -> Unit)? = null, end: @Composable () -> Unit) {
    val look = XcSurf.look
    Row((if (look) Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp).then(if (onClick != null) Modifier.xcPress(onClick) else Modifier).clip(RoundedCornerShape(22.dp)).background(Color(0x12FFFFFF)).heightIn(min = 60.dp)
        else Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (look) Color.White else XcColors.Sub)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, color = Color.White)
            Text(line, fontSize = 13.sp, color = XcColors.Sub)
        }
        end()
    }
}

/** New chat: pick a friend, open (or make) your one-to-one chat with them. */
@Composable
private fun NewChatSheet(done: (String?) -> Unit) {
    val every by Social.friends.collectAsState()
    val friends = remember(every) { every.filter { !XcPriv.hiddenPeer(it.uid) } }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var who by remember { mutableStateOf("") }; var said by remember { mutableStateOf("") }
    var out by remember { mutableStateOf(false) }
    XcSheet(!out, { out = true }, { done(null) }) {
        Text("New chat", Modifier.padding(start = 18.dp, top = 6.dp, bottom = 8.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
        // 0.9.45: add a friend by their username.
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).clip(RoundedCornerShape(18.dp)).background(Color(0x14FFFFFF)).padding(start = 15.dp, end = 5.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("@", fontSize = 17.sp, color = XcColors.Sub)
            Box(Modifier.weight(1f).padding(vertical = 11.dp, horizontal = 2.dp)) {
                if (who.isEmpty()) Text("add by username", fontSize = 17.sp, color = XcColors.Sub)
                androidx.compose.foundation.text.BasicTextField(who, { who = XcNames.clean(it); said = "" }, Modifier.fillMaxWidth(), singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 17.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(XcColors.Accent))
            }
            if (XcNames.valid(who)) Text("Add", Modifier.clip(CircleShape).background(XcColors.Accent).clickable(enabled = !busy) {
                busy = true; said = "Looking…"
                scope.launch { val (p, why) = XcNames.find(who); busy = false
                    said = when { p == null -> why.orEmpty(); p.uid == Social.me -> "That's you"; Social.isFriend(p.uid) -> "You're already friends"; else -> { Social.requestFriend(p); who = ""; "Request sent to ${p.name}" } } }
            }.padding(horizontal = 18.dp, vertical = 10.dp), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Text(said, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), fontSize = 14.sp, color = XcColors.Seen)
        if (friends.isEmpty()) Text("Add a friend by username, then chat with them here.", Modifier.padding(18.dp), color = XcColors.Sub, fontSize = 14.sp)
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(friends, key = { it.uid }) { p ->
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = !busy) {
                        busy = true
                        scope.launch {
                            val c = runCatching { Social.dm(p) }.getOrNull()
                            val id = c?.id?.takeIf { id -> withTimeoutOrNull(6_000) { SocialXcStore.chats.first { l -> l.any { it.id == id } } } != null }
                            if (id == null) XcToast.show("Couldn't open the chat with ${p.name}")
                            busy = false
                            done(id)
                        }
                    }.padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(p.name, Color(connectColor(p.uid)), false, 42.dp, p.uid)
                    Spacer(Modifier.width(12.dp))
                    Text(p.name, fontSize = 16.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** 0.9.83 (C1): your picture in Xconnect, as in the preview: Xconnect's own (the Xstream one), a GIF, a link or the phone. */
@Composable
private fun XcPictureSheet(done: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var out by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }; var note by remember { mutableStateOf<String?>(null) }
    var link by remember { mutableStateOf<String?>(null) }; var gifs by remember { mutableStateOf(false) }
    fun go(w: suspend () -> String?) { busy = true; note = null; scope.launch { val why = runCatching { w() }.getOrDefault("Couldn't use that picture"); busy = false; if (why == null) { XcToast.show("Friends see your new picture"); out = true } else note = why } }
    val phone = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { u -> if (u != null) go { XcFaces.ownFromUri(ctx, u) } }
    if (gifs) XcGifSearch(false, { gifs = false }) { h -> gifs = false; go { XcFaces.ownFromLink(ctx, h.full) } }
    XcSheet(!out, { out = true }, { done() }) {
        Text("Your picture", Modifier.padding(start = 18.dp, top = 6.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text(note ?: if (busy) "Getting it ready…" else "Friends see it in Xconnect. A GIF or a short video moves.", Modifier.padding(start = 18.dp, end = 18.dp, top = 3.dp, bottom = 14.dp), fontSize = 13.sp, color = if (note != null) Color(0xFFFF9A95) else XcColors.Sub)
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), Arrangement.SpaceBetween) {
            listOf<Triple<ImageVector, String, () -> Unit>>(
                Triple(Icons.Outlined.AccountCircle, "Xconnect") { go { XcFaces.clearOwn(ctx); null } },
                Triple(Icons.Outlined.Gif, "GIFs") { gifs = true },
                Triple(Icons.Outlined.Link, "Link") { link = if (link == null) "" else null },
                Triple(Icons.Outlined.Image, "Phone") { runCatching { phone.launch(arrayOf("image/*", "video/*")) } },
            ).forEach { (i, t, act) ->
                Column(Modifier.width(72.dp).clip(RoundedCornerShape(18.dp)).clickable(enabled = !busy, onClick = act).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(60.dp).clip(CircleShape).background(Color(0x1FFFFFFF)), Alignment.Center) { Icon(i, null, Modifier.size(26.dp), tint = Color.White) }
                    Text(t, Modifier.padding(top = 6.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
                }
            }
        }
        link?.let { l ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Color(0x14FFFFFF)).padding(horizontal = 14.dp, vertical = 13.dp)) {
                    if (l.isEmpty()) Text("https://…", fontSize = 16.sp, color = XcColors.Sub)
                    androidx.compose.foundation.text.BasicTextField(l, { link = it.take(2000) }, Modifier.fillMaxWidth(), singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 16.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(XcColors.Accent))
                }
                Text("Use", Modifier.padding(start = 8.dp).clip(CircleShape).background(XcColors.Accent).clickable(enabled = !busy && l.isNotBlank()) { go { XcFaces.ownFromLink(ctx, l) } }.padding(horizontal = 18.dp, vertical = 12.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}
