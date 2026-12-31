package com.example.streamnest

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Aiden and June in Surf UI (0.9.78): a face that listens, thinks and talks, and what it did for you below it.
 * The pictures are made once (Blender, in design/friends); the phone only shows one after the other, so it is light:
 * 10 pictures of one face are loaded while the page is open (about 8 MB, 2 MB on phones with little memory).
 */

private val FriendParts = listOf("blink", "mbp", "fv", "ah", "eh", "oh", "grin", "listen", "think")
private fun partsOf(june: Boolean) = if (june) listOf(R.drawable.friend_j_blink, R.drawable.friend_j_mbp, R.drawable.friend_j_fv, R.drawable.friend_j_ah, R.drawable.friend_j_eh, R.drawable.friend_j_oh, R.drawable.friend_j_grin, R.drawable.friend_j_listen, R.drawable.friend_j_think)
    else listOf(R.drawable.friend_a_blink, R.drawable.friend_a_mbp, R.drawable.friend_a_fv, R.drawable.friend_a_ah, R.drawable.friend_a_eh, R.drawable.friend_a_oh, R.drawable.friend_a_grin, R.drawable.friend_a_listen, R.drawable.friend_a_think)

internal class FriendArt(val body: ImageBitmap, val parts: Map<String, ImageBitmap>)

internal fun phoneIsSmall(ctx: android.content.Context): Boolean = (ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).let { it.isLowRamDevice || it.memoryClass <= 192 }

internal fun loadFriend(ctx: android.content.Context, june: Boolean): FriendArt? = runCatching {
    val o = android.graphics.BitmapFactory.Options().apply { inScaled = false; inSampleSize = if (phoneIsSmall(ctx)) 2 else 1 }
    fun pic(id: Int) = android.graphics.BitmapFactory.decodeResource(ctx.resources, id, o).apply { prepareToDraw() }.asImageBitmap()
    FriendArt(pic(if (june) R.drawable.friend_j_smile else R.drawable.friend_a_smile), partsOf(june).mapIndexed { i, r -> FriendParts[i] to pic(r) }.toMap())
}.getOrNull()

internal fun friendGround(june: Boolean): Brush = if (june) Brush.linearGradient(listOf(Color(0xFFB03A86), Color(0xFF5A2A62), Color(0xFF1F8A9A))) else Brush.linearGradient(listOf(Color(0xFF7A67B4), Color(0xFFA5718F), Color(0xFFCF9A72)))

/** The small round face, wherever they speak up. */
@Composable
internal fun FriendFace(size: Dp, modifier: Modifier = Modifier, june: Boolean? = null) {
    val texts = Public.vm?.texts?.collectAsStateWithLifecycle()?.value
    val j = june ?: Friend.june(texts)
    Box(modifier.size(size).clip(CircleShape).background(friendGround(j))) { Image(painterResource(if (j) R.drawable.friend_j_face else R.drawable.friend_a_face), if (j) "June" else "Aiden", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}

/** What the mouth and the eyes do now. */
private fun lookOf(s: XSession, words: Visemes?, rate: Float, now: Long, blink: Boolean): String = when (s.state) {
    XState.Speaking -> {
        val since = s.spokenSince
        val m = when {
            words == null -> ""
            s.liveOn -> if (s.level > 0.55f) "ah" else if (s.level > 0.3f) "eh" else if (s.level > 0.12f) "mbp" else ""
            since > 0L -> words.mouth(words.timeOf(s.spokenFrom) + (now - since) * rate)
            else -> ""
        }
        if (m.isEmpty() && blink) "blink" else m
    }
    XState.Thinking -> "think"
    XState.Listening -> if (blink) "blink" else "listen"
    XState.Idle -> if (blink) "blink" else ""
}

@Composable
private fun FriendBody(s: XSession, june: Boolean, text: String, doing: String?, modifier: Modifier) {
    val ctx = LocalContext.current
    val art by produceState<FriendArt?>(null, june) { value = null; value = withContext(Dispatchers.Default) { loadFriend(ctx, june) } }
    val words = remember(text) { if (text.isBlank()) null else Visemes(text) }
    var look by remember { mutableStateOf("") }
    val time = remember { mutableFloatStateOf(0f) }; val lean = remember { mutableFloatStateOf(0f) }; val gx = remember { mutableFloatStateOf(0f) }; val gy = remember { mutableFloatStateOf(0f) }
    // What they hold when you open them; it goes down out of the picture.
    val first = remember { june }; val thing by produceState<BusyArt?>(null, doing) { value = doing?.let { d -> withContext(Dispatchers.Default) { loadBusy(ctx, first, d) } } }
    val away = remember { Animatable(0f) }; var busy by remember { mutableStateOf(doing != null) }; var thumb by remember { mutableStateOf(false) }
    if (doing != null) {
        LaunchedEffect(s.state, june) { if (s.state != XState.Idle || june != first) busy = false }
        LaunchedEffect(Unit) { launch { kotlinx.coroutines.delay(650); repeat(6) { thumb = !thumb; kotlinx.coroutines.delay(120) } }; kotlinx.coroutines.delay(1_550); busy = false }
        LaunchedEffect(busy) { if (!busy) away.animateTo(1f, surfSpring(0.42f, 1f)) }
    }
    var tx by remember { mutableFloatStateOf(0f) }; var ty by remember { mutableFloatStateOf(0f) }
    val small = remember { phoneIsSmall(ctx) }
    val wordsNow by rememberUpdatedState(words)
    val still = remember { android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    LaunchedEffect(Unit) {
        val t0 = android.os.SystemClock.elapsedRealtime(); var next = 1_700L; var shut = -1_000L; var n = 0
        while (true) withFrameNanos { _ ->
            n++; if (small && n % 2 == 1) return@withFrameNanos   // 30 pictures a second are enough there
            val now = android.os.SystemClock.elapsedRealtime(); val t = now - t0
            if (t > next) { shut = t; next = t + 2_300L + (Math.random() * 3_000).toLong() }
            look = lookOf(s, wordsNow, s.pace, now, t - shut < 130)
            if (!still) {
                time.floatValue = t / 1000f
                val to = when (s.state) { XState.Listening -> -3.2f; XState.Thinking -> 2.4f; else -> 0f }
                lean.floatValue += (to - lean.floatValue) * 0.08f; gx.floatValue += (tx - gx.floatValue) * 0.07f; gy.floatValue += (ty - gy.floatValue) * 0.07f
            }
        }
    }
    Canvas(modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); e.changes.firstOrNull()?.let { tx = (it.position.x / size.width * 2f - 1f).coerceIn(-1f, 1f); ty = (it.position.y / size.height * 2f - 1f).coerceIn(-1f, 1f) } } } }
        .graphicsLayer {
            val t = time.floatValue; val nod = if (s.state == XState.Speaking) sin(t * 4.2f) * 1.1f else 0f
            translationX = gx.floatValue * 7f * density; translationY = (gy.floatValue * 4f + sin(t * 1.5f) * 2.2f + nod) * density
            rotationY = gx.floatValue * 6f; rotationX = -gy.floatValue * 3f; rotationZ = lean.floatValue + sin(t * 0.7f) * 0.7f; cameraDistance = 14f * density
            val z = 1.02f + sin(t * 1.5f) * 0.004f; scaleX = z; scaleY = z; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.8f)
        }) {
        val a = art ?: return@Canvas
        val w = size.width.roundToInt(); val h = (size.width * 1.2f).roundToInt()
        drawImage(a.body, dstSize = IntSize(w, h), filterQuality = FilterQuality.Medium)
        val th = thing?.takeIf { away.value < 0.999f }
        val now = if (busy && th != null) (if (doing == "call") a.parts[if ((time.floatValue * 6f).toInt() % 3 == 0) "eh" else if ((time.floatValue * 6f).toInt() % 3 == 1) "mbp" else "ah"] else th.down) else a.parts[look]
        now?.let { drawImage(it, dstOffset = IntOffset((w * 0.2f).roundToInt(), (h * 108f / 768f).roundToInt()), dstSize = IntSize((w * 0.6f).roundToInt(), (h * 430f / 768f).roundToInt()), filterQuality = FilterQuality.Medium) }
        if (th != null) drawImage(if (thumb) th.b else th.a, dstOffset = IntOffset(0, (away.value * h * 0.62f).roundToInt()), dstSize = IntSize(w, h), filterQuality = FilterQuality.Medium)
    }
}

/** A round hole that opens from the button they live in. */
private class FriendDoor(val at: Offset, val k: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val far = maxOf(hypot(at.x, at.y), hypot(size.width - at.x, at.y), hypot(at.x, size.height - at.y)); val r = 49 * density.density + (far - 49 * density.density) * k
        return Outline.Rounded(androidx.compose.ui.geometry.RoundRect(Rect(at, r), androidx.compose.ui.geometry.CornerRadius(r, r)))
    }
}

/** Where the round button stands (their page grows out of it). */
internal object FriendSpot { var at: Offset? = null; var look: () -> Unit = {} }

/** 0.9.80: they are doing something when you open them (typing, reading, on a call), then look up at you. The hello waits for it. */
internal object FriendBusy {
    @Volatile var until = 0L; private var turn = (0..2).random()
    fun next(): String? = if (VoiceAskBus.pending.value != null || AiPlayerBus.open) { until = 0L; null } else { until = android.os.SystemClock.elapsedRealtime() + 1_900L; listOf("phone", "book", "call")[turn++ % 3] }
}
private class BusyArt(val down: ImageBitmap, val a: ImageBitmap, val b: ImageBitmap)
private fun loadBusy(ctx: android.content.Context, june: Boolean, what: String): BusyArt? = runCatching {
    val o = android.graphics.BitmapFactory.Options().apply { inScaled = false; inSampleSize = if (phoneIsSmall(ctx)) 2 else 1 }
    fun pic(id: Int) = android.graphics.BitmapFactory.decodeResource(ctx.resources, id, o).apply { prepareToDraw() }.asImageBitmap()
    val a = pic(when (what) { "phone" -> if (june) R.drawable.fb_j_phone0 else R.drawable.fb_a_phone0; "book" -> if (june) R.drawable.fb_j_book else R.drawable.fb_a_book; else -> if (june) R.drawable.fb_j_call else R.drawable.fb_a_call })
    BusyArt(pic(if (june) R.drawable.fb_j_down else R.drawable.fb_a_down), a, if (what == "phone") pic(if (june) R.drawable.fb_j_phone1 else R.drawable.fb_a_phone1) else a)
}.getOrNull()

@Composable
internal fun SurfFriend(vm: AppViewModel, s: XSession, onClose: () -> Unit, onOpen: (Meta) -> Unit) {
    val texts by vm.texts.collectAsStateWithLifecycle(); val june = Friend.june(texts)
    val friends by Social.friends.collectAsStateWithLifecycle(); val progress by vm.progress.collectAsStateWithLifecycle()
    val doing = remember { FriendBusy.next() }
    DisposableEffect(Unit) { FriendRest.on.value = true; onDispose { FriendRest.on.value = false; FriendCall.place = "" } }
    val pop = remember { Animatable(0f) }; var going by remember { mutableStateOf(false) }
    LaunchedEffect(going) { if (going) { pop.animateTo(0f, surfSpring(0.34f)); onClose() } else pop.animateTo(1f, surfSpring(0.5f, 0.9f)) }
    s.onClose = { going = true }
    var typing by remember { mutableStateOf(false) }; var typed by remember { mutableStateOf("") }
    var plan by remember { mutableStateOf<Meta?>(null) }
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current; val den = LocalDensity.current
    BackHandler { if (typing) typing = false else going = true }
    val line = s.lines.lastOrNull { !it.user }; val asked = s.lines.lastOrNull { it.user }
    val waiting = s.lines.lastOrNull()?.user != false; val told = remember { mutableFloatStateOf(0f) }
    val vis = remember(line?.text) { line?.text?.takeIf { it.isNotBlank() }?.let { Visemes(it) } }
    if (line != null) FollowVoice(s, line.id, line.text, vis, told)
    val words = when (s.state) { XState.Listening -> s.partial; XState.Thinking -> if (waiting) asked?.text.orEmpty() else line?.text.orEmpty(); else -> line?.text.orEmpty() }
    val tall = cfg.screenHeightDp; val wide = minOf(cfg.screenWidthDp * 1.1f, (tall - 330) / 1.05f)
    Box(Modifier.fillMaxSize().graphicsLayer {
        val at = FriendSpot.at ?: Offset(size.width * 0.88f, size.height - 130 * density); val k = pop.value.coerceIn(0f, 1f)
        alpha = (pop.value * 6f).coerceIn(0f, 1f); if (k < 0.999f) { shape = FriendDoor(at, k); clip = true }
    }.background(SurfNight).pointerInput(Unit) { detectTapGestures { } }) {
        val fade by androidx.compose.animation.core.animateFloatAsState(if (june) 1f else 0f, tween(700), label = "who")
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - fade }.background(Brush.linearGradient(listOf(Color(0xFF7A67B4), Color(0xFFA5718F), Color(0xFFCF9A72)))))
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade }.background(Color(0xFF3A1A3E)).background(Brush.radialGradient(listOf(Color(0xFFB03A86), Color.Transparent), Offset(0f, cfg.screenHeightDp * den.density * 0.12f), cfg.screenWidthDp * den.density * 0.95f)).background(Brush.radialGradient(listOf(Color(0xFF1F9AA8), Color.Transparent), Offset(cfg.screenWidthDp * den.density, cfg.screenHeightDp * den.density * 0.3f), cfg.screenWidthDp * den.density * 0.85f)))
        FriendBody(s, june, line?.text.orEmpty(), doing, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 46.dp).requiredWidth(wide.dp).requiredHeight((wide * 1.2f).dp).semantics { contentDescription = if (june) "June" else "Aiden" })
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height((tall * 0.56f).dp).background(Brush.verticalGradient(0f to Color.Transparent, 0.26f to Color(0xC40A080B), 0.44f to SurfNight)))
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 16.dp, top = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { AiNameMark(25.sp) }
            Row(Modifier.clip(CircleShape).background(Color(0x660A080B)).padding(4.dp), Arrangement.spacedBy(2.dp)) {
                listOf(false, true).forEach { j ->
                    Box(Modifier.size(40.dp).press(0.88f) { if (j != june) { Friend.pick(vm, j); s.changed() } }.graphicsLayer { alpha = if (j == june) 1f else 0.55f }.border(2.5.dp, if (j == june) Color.White else Color.Transparent, CircleShape)) { FriendFace(40.dp, june = j) }
                }
            }
            SurfRound(Icons.Default.KeyboardArrowDown, "Close", wide = 44.dp) { going = true }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding().navigationBarsPadding().padding(bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 24.dp).padding(bottom = 10.dp), Alignment.Center) {
                val saying = line != null && s.state != XState.Listening && !(s.state == XState.Thinking && waiting)
                if (saying) SaidWords(line!!.text, told, Modifier.quietClick { if (s.state == XState.Speaking) s.tapOrb() })
                else Text(words.ifBlank { if (s.state == XState.Listening) "I\u2019m listening" else s.hint }, fontSize = if (words.length < 70) 22.sp else 18.sp, lineHeight = if (words.length < 70) 26.sp else 23.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp,
                    color = if (s.state == XState.Thinking || (s.state == XState.Listening && words.isBlank())) Color(0xB3FFFFFF) else Color.White, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (!typing) Box(Modifier.fillMaxWidth().height(156.dp), Alignment.TopCenter) {
                val busy = (s.state == XState.Thinking && waiting) || (s.more && line?.items.isNullOrEmpty()) || (s.state == XState.Listening && s.partial.isNotBlank())
                AnimatedContent(if (busy) null else line?.takeIf { it.items.isNotEmpty() || it.card.isNotEmpty() }, transitionSpec = { (fadeIn(tween(220)) + slideInVertically(surfSpring(0.42f, 0.74f)) { it / 5 }) togetherWith fadeOut(tween(140)) }, contentKey = { it?.id ?: if (busy) -2L else -1L }, label = "did") { l ->
                    if (l != null) FriendDid(vm, l, texts, onOpen = { s.openTitle(it) }, onPlan = { plan = it }, told = told) else if (!busy) FriendIdeas(vm, s, friends, progress) else Box(Modifier.fillMaxSize())
                }
            }
            if (typing) Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                val say = { val q = typed.trim(); if (q.isNotEmpty()) { typed = ""; typing = false; s.handleUser(q, voice = false) } }
                SurfField(typed, "Write to ${if (june) "June" else "Aiden"}", null, Modifier.weight(1f), go = androidx.compose.ui.text.input.ImeAction.Send, onGo = say) { typed = it.take(300) }
                SurfRound(Icons.Default.ArrowUpward, "Send", wide = 52.dp, on = true, onClick = say)
            } else Row(Modifier.fillMaxWidth().padding(horizontal = 34.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                SurfRound(Icons.Default.Edit, "Type instead", wide = 52.dp) { s.startTyping(); typing = true }
                Mic(s)
                SurfRound(if (s.voiceOut) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff, if (s.voiceOut) "Voice off" else "Voice on", wide = 52.dp) { s.toggleVoice() }
            }
        }
    }
    plan?.let { m -> val items by Social.items.collectAsStateWithLifecycle(); PlanFlow(m, items.firstOrNull { it.meta.id == m.id && it.by == Social.me }, friends, null, onDone = { plan = null }) }
}

@Composable
private fun Mic(s: XSession) {
    val wave = remember { mutableFloatStateOf(0f) }
    val on = s.state == XState.Listening
    LaunchedEffect(on) { if (on) while (true) withFrameNanos { wave.floatValue = (it / 1e9f) % 1000f } }
    Box(Modifier.size(84.dp).semantics { contentDescription = when (s.state) { XState.Listening -> "Done talking"; XState.Speaking -> "Stop and talk"; else -> "Talk" } }, Alignment.Center) {
        if (on) Canvas(Modifier.fillMaxSize()) { for (q in 0..1) { val u = (wave.floatValue * 0.9f + q * 0.5f) % 1f; drawCircle(Color.White.copy(alpha = 1f - u), size.minDimension / 2 * (1f + u * (0.5f + s.level * 0.5f)), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())) } }
        Box(Modifier.fillMaxSize().press(0.9f) { s.tapOrb() }.graphicsLayer { val z = 1f + (if (on) s.level * 0.07f else 0f); scaleX = z; scaleY = z }.clip(CircleShape).background(Color.White), Alignment.Center) {
            Icon(if (s.state == XState.Speaking || s.state == XState.Thinking) Icons.Default.Stop else Icons.Default.Mic, null, Modifier.size(34.dp), tint = SurfInk)
        }
    }
}

/** Things to ask, with one tap. Only what makes sense for you now. */
@Composable
private fun FriendIdeas(vm: AppViewModel, s: XSession, friends: List<Person>, progress: List<Progress>) {
    val last = progress.firstOrNull(); val name = last?.title?.substringBefore("  S")?.trim().orEmpty(); val pal = friends.firstOrNull()?.name?.substringBefore(" ")
    val place = FriendCall.place; val song = MusicPlayer.now.value.track?.title
    // 0.9.82: each app has its own ideas: Music only songs, Xconnect only friends and messages, Xpress only videos, Home films and series.
    val all = buildList<Triple<ImageVector, String, () -> Unit>> {
        if (place == "music") { if (song != null) add(Triple(Icons.Default.MusicNote, "More like this") { s.handleUser("Play songs like $song", voice = false) }); add(Triple(Icons.Default.Favorite, "Something calm") { s.handleUser("Play something calm", voice = false) })
            add(Triple(Icons.Default.Bolt, "Party songs") { s.handleUser("Play party songs", voice = false) }); add(Triple(Icons.Default.Nightlight, "To fall asleep") { s.handleUser("Play songs to fall asleep", voice = false) }); return@buildList }
        if (place == "chat") { if (friends.isNotEmpty()) add(Triple(Icons.Default.ChatBubble, "Message $pal") { s.handleUser("Write a message to ${friends.first().name}", voice = false) }); add(Triple(Icons.Default.Schedule, "Send later") { s.handleUser("I want to send a message later", voice = false) })
            friends.getOrNull(1)?.let { f -> add(Triple(Icons.Default.Cake, "Wish ${f.name.substringBefore(" ")}") { s.handleUser("Write a kind message to ${f.name}", voice = false) }) }; return@buildList }
        if (place == "xpress") { add(Triple(Icons.Default.School, "Learn something") { s.handleUser("Find a short video that teaches something", voice = false) }); add(Triple(Icons.Default.SentimentVerySatisfied, "Something funny") { s.handleUser("Find funny videos", voice = false) })
            add(Triple(Icons.Default.Restaurant, "A recipe") { s.handleUser("Find an easy recipe video", voice = false) }); return@buildList }
        add(Triple(Icons.Default.Movie, "Pick for tonight") { s.handleUser("Pick something for me tonight", voice = false) })
        add(Triple(Icons.Default.Groups, "Film with ${pal ?: "a friend"}") { s.handleUser("Plan a film tonight with ${pal ?: "a friend"}", voice = false) })
        add(Triple(Icons.Default.Download, "Next episodes") { val on = vm.texts.value["friendNext"] != "yes"; vm.setText("friendNext", if (on) "yes" else "no"); s.local("Get my next episodes ready", if (on) "Done. When you open the app on Wi-Fi, I\u2019ll have the next episode ready." else "Okay, I won\u2019t download by myself any more.", "auto") })
        if (last != null && last.key.contains(":")) add(Triple(Icons.Default.History, "What did I miss?") { val e = Regex("S(\\d+)E(\\d+)").find(last.title); s.handleUser("Remind me what happened so far in $name" + (e?.let { ", I am at season ${it.groupValues[1]} episode ${it.groupValues[2]}" } ?: ""), voice = false) })
        add(Triple(Icons.Default.Favorite, "What you know about me") { s.local("What do you know about me?", "This is what I noticed. Tap one and I forget it.", "know") })
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(all, key = { _, a -> a.second }) { _, (i, n, go) ->
            Column(Modifier.width(86.dp).press(0.92f, go), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0x24FFFFFF)).border(1.dp, Color(0x2EFFFFFF), CircleShape), Alignment.Center) { Icon(i, null, Modifier.size(28.dp), tint = Color.White) }
                Text(n, Modifier.padding(top = 7.dp), fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** What they found or did. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FriendDid(vm: AppViewModel, l: ChatLine, texts: Map<String, String>, onOpen: (Meta) -> Unit, onPlan: (Meta) -> Unit, told: androidx.compose.runtime.MutableFloatState) {
    val ctx = LocalContext.current
    when {
        l.card == "know" -> {
            val votes by vm.votes.collectAsStateWithLifecycle()
            var gone by remember { mutableStateOf(vm.store("friend_gone").orEmpty().split("\n").toSet()) }
            var told by remember { mutableStateOf(Friend.facts(vm)) }
            val seen = remember(votes, gone) {
                val g = votes.values.filter { it.v > 0 }.flatMap { it.genres }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(3).map { "Loves ${it.key.lowercase()}" }
                val no = votes.values.filter { it.v < 0 }.flatMap { it.genres }.groupingBy { it }.eachCount().entries.filter { e -> g.none { it.endsWith(e.key.lowercase()) } }.maxByOrNull { it.value }?.takeIf { it.value >= 2 }?.let { listOf("Not into ${it.key.lowercase()}") }.orEmpty()
                (g + no + listOfNotNull(vm.qsLangs().firstOrNull()?.let { "$it first" })).filter { it !in gone }
            }
            if (told.isEmpty() && seen.isEmpty()) Text("Nothing yet. We\u2019ll get to know each other.", Modifier.padding(24.dp), fontSize = 15.sp, color = SurfSoft)
            else FlowRow(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Arrangement.spacedBy(8.dp)) {
                (told + seen).take(9).forEach { f -> SurfChip(f, false) { if (f in told) { Friend.forget(vm, f); told = told - f } else { gone = gone + f; vm.storePut("friend_gone", gone.joinToString("\n")) } } }
            }
        }
        l.card == "auto" -> FriendCard(null, Icons.Default.Download, "Next episodes", "When you open the app on Wi-Fi") { val on = texts["friendNext"] == "yes"; Box(Modifier.quietClick { vm.setText("friendNext", if (on) "no" else "yes") }) { SurfToggle(on) } }
        l.card == "music" -> { val now by MusicPlayer.now.collectAsStateWithLifecycle(); val song = l.songs.first()
            FriendCard(now.track?.takeIf { t -> l.songs.any { it.id == t.id } }?.let { t -> l.songs.first { it.id == t.id }.thumb } ?: song.thumb, Icons.Default.MusicNote, now.track?.title ?: song.title, "${l.songs.size} songs, playing in ${Brand.NAME} Music") { SurfRound(if (now.playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", wide = 48.dp) { MusicPlayer.toggle() } } }
        l.card == "plan" -> { val m = l.items.firstOrNull(); if (m == null) FriendIdeasNone() else FriendCard(m.poster, Icons.Default.Groups, m.name, "Pick the time and who comes") { Box(Modifier.height(44.dp).press(0.94f) { onPlan(m) }.clip(CircleShape).background(Color.White).padding(horizontal = 18.dp), Alignment.Center) { Text("Plan it", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = SurfInk) } } }
        // 0.9.82: films and the songs that fit them (asked for both).
        // 0.9.82 review: one row the height of a poster: the songs first (a card that plays them), then the films.
        l.card == "fit" -> LazyRow(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            l.songs.firstOrNull()?.let { song -> item("songs") {
                Box(Modifier.width(146.dp).height(146.dp).press(0.96f) { MusicPlayer.playList(ctx, l.songs, 0, "From ${if (Friend.june()) "June" else "Aiden"}") }.clip(RoundedCornerShape(24.dp)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(24.dp))) {
                    AsyncImage(song.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color(0xE6000000))))
                    Box(Modifier.align(Alignment.TopEnd).padding(9.dp).size(38.dp).clip(CircleShape).background(Color.White), Alignment.Center) { Icon(Icons.Default.PlayArrow, "Play the songs", Modifier.size(22.dp), tint = SurfInk) }
                    Column(Modifier.align(Alignment.BottomStart).padding(11.dp)) {
                        Text("${l.songs.size} songs that fit", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
                        Text("In ${Brand.NAME} Music", fontSize = 12.sp, color = Color(0xB8FFFFFF), maxLines = 1)
                    }
                }
            } }
            itemsIndexed(l.items, key = { _, m -> m.type + m.id }) { _, m ->
                Box(Modifier.width(100.dp).height(146.dp).surfTap(m) { onOpen(m) }.clip(RoundedCornerShape(24.dp)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(24.dp))) { SurfArt(m, Modifier.fillMaxSize()) }
            }
        }
        // 0.9.82: videos he found: a tap opens one in Xpress.
        l.card == "video" -> LazyRow(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(l.videos, key = { _, v -> v.id }) { _, v ->
                Column(Modifier.width(210.dp).press(0.96f) { XpressGo.video.value = v }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(20.dp)).background(Color(0x24FFFFFF)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(20.dp))) { AsyncImage(v.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    Text(v.title, Modifier.padding(top = 7.dp, start = 2.dp), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(v.channel, Modifier.padding(start = 2.dp), fontSize = 12.sp, color = Color(0xB8FFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        l.post != null -> FriendPostCard(l.post)
        l.items.isNotEmpty() -> { val row = androidx.compose.foundation.lazy.rememberLazyListState()
        // The one they are talking about comes to the front.
        val hot by remember(l.items, l.text) { androidx.compose.runtime.derivedStateOf { val sofar = l.text.take(told.floatValue.toInt()); if (told.floatValue > l.text.length + 2f) -1 else l.items.indices.map { it to sofar.lastIndexOf(l.items[it].name, ignoreCase = true) }.filter { it.second >= 0 }.maxByOrNull { it.second }?.first ?: -1 } }
        LaunchedEffect(hot) { if (hot >= 0) row.animateScrollToItem(hot) }
        LazyRow(state = row, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(l.items, key = { _, m -> m.type + m.id }) { i, m ->
                val up by androidx.compose.animation.core.animateFloatAsState(if (hot == i) 1f else 0f, surfSpring(0.4f, 0.6f), label = "hot")
                Box(Modifier.width(100.dp).height(146.dp).graphicsLayer { scaleX = 1f + 0.07f * up; scaleY = scaleX; rotationZ = -2f * up }.surfTap(m) { onOpen(m) }.clip(RoundedCornerShape(24.dp)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(24.dp))) {
                    SurfArt(m, Modifier.fillMaxSize())
                    m.imdbRating?.toFloatOrNull()?.takeIf { it > 0 }?.let { Text("%.1f".format(java.util.Locale.ENGLISH, it), Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFF5C518)).padding(horizontal = 7.dp, vertical = 2.dp), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = SurfInk) }
                }
            }
        } }
        else -> FriendIdeasNone()
    }
}

@Composable private fun FriendIdeasNone() = Box(Modifier.fillMaxWidth().height(20.dp))

@Composable
private fun FriendCard(pic: String?, icon: ImageVector, a: String, b: String, lines: Int = 2, end: @Composable () -> Unit) {
    Row(Modifier.padding(horizontal = 18.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Color(0x1FFFFFFF)).border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(32.dp)).padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(if (lines > 2) 48.dp else 78.dp, if (lines > 2) 48.dp else 96.dp).clip(RoundedCornerShape(20.dp)).background(Color(0x24FFFFFF)), Alignment.Center) { if (pic != null) AsyncImage(pic, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(icon, null, Modifier.size(32.dp), tint = Color.White) }
        Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
            Text(a, fontSize = if (lines > 2) 15.sp else 17.sp, lineHeight = if (lines > 2) 19.sp else 21.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, color = Color.White, maxLines = lines, overflow = TextOverflow.Ellipsis)
            Text(b, Modifier.padding(top = 2.dp), fontSize = 13.sp, lineHeight = 17.sp, color = Color(0xC2FFFFFF), maxLines = 2)
        }
        end()
    }
}

/** A message they wrote for you. It goes out only when you tap. */
@Composable
private fun FriendPostCard(p: PostDraft) {
    val ctx = LocalContext.current; val friends by Social.friends.collectAsStateWithLifecycle(); val scope = rememberCoroutineScope()
    var who by remember(p) { mutableStateOf(friends.filter { it.name.equals(p.to, true) || it.name.substringBefore(" ").equals(p.to, true) }.singleOrNull()) }
    var state by remember(p) { mutableStateOf("") }; val f = who
    if (f == null) Column { Text(if (friends.isEmpty()) "Add friends in Xconnect first" else "Who is it for?", Modifier.fillMaxWidth().padding(bottom = 10.dp), fontSize = 15.sp, color = SurfSoft, textAlign = TextAlign.Center)
        LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { itemsIndexed(friends, key = { _, x -> x.uid }) { _, x -> SurfChip(x.name, false) { who = x } } } }
    else FriendCard(null, if (p.at > 0) Icons.Default.Schedule else Icons.Default.ChatBubble, p.text, "To ${f.name}" + if (p.at > 0) ", ${FriendPost.say(p.at)}" else "", lines = 4) {
        Box(Modifier.height(44.dp).press(0.94f) { if (state.isEmpty() || state == "Try again") { state = "\u2026"; scope.launch { state = if (FriendPost.send(ctx.applicationContext, f, p.text, p.at)) (if (p.at > 0) "Waiting" else "Sent") else "Try again" } } }.clip(CircleShape).background(if (state == "Sent" || state == "Waiting") Color(0xFF2FB866) else Color.White).padding(horizontal = 18.dp), Alignment.Center) {
            Text(state.ifEmpty { if (p.at > 0) "Schedule" else "Send" }, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (state == "Sent" || state == "Waiting") Color.White else SurfInk)
        }
    }
}

/** 0.9.80: they can be called from other parts of the app too, and know where you are. */
internal object FriendCall {
    /** The part that can show them is on the screen (not when Music or Xconnect runs as an app of its own). */
    var host by mutableStateOf(false)
    @Volatile var place = ""
    val wants = kotlinx.coroutines.flow.MutableStateFlow(false)
}

@Composable
internal fun FriendHere(place: String, modifier: Modifier = Modifier) {
    if (!FriendCall.host || BuildConfig.IS_TV || !XcSurf.look) return
    var at by remember { mutableStateOf<Offset?>(null) }
    Box(modifier.size(44.dp).onGloballyPositioned { val p = it.positionInRoot(); at = Offset(p.x + it.size.width / 2f, p.y + it.size.height / 2f) }.press(0.88f) { FriendSpot.at = at; FriendCall.place = place; FriendCall.wants.value = true }.semantics { contentDescription = "Ask ${if (Friend.june()) "June" else "Aiden"}" }, Alignment.Center) {
        Box(Modifier.size(34.dp).border(1.5.dp, Color(0xCCFFFFFF), CircleShape).padding(1.5.dp)) { FriendFace(31.dp) }
    }
}
