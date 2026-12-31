package com.example.streamnest

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.annotation.ExperimentalCoilApi
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Your profile and Pick a GIF in Surf UI (0.9.78).
 */

internal val SurfFaces = listOf(R.drawable.face_0, R.drawable.face_1, R.drawable.face_2, R.drawable.face_3, R.drawable.face_4, R.drawable.face_5, R.drawable.face_6, R.drawable.face_7, R.drawable.face_8)

/** A dialog's window that is really the whole screen, behind the clock and the buttons too. */
@Suppress("DEPRECATION")
internal fun surfWindow(w: android.view.Window) {
    w.setDimAmount(0f); w.setWindowAnimations(0); w.setLayout(-1, -1)
    w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
    w.statusBarColor = 0; w.navigationBarColor = 0
    if (android.os.Build.VERSION.SDK_INT >= 29) { w.isStatusBarContrastEnforced = false; w.isNavigationBarContrastEnforced = false }
    if (android.os.Build.VERSION.SDK_INT >= 28) w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
    androidx.core.view.WindowCompat.getInsetsController(w, w.decorView).apply { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
}

/** A window over the whole screen, under the clock and the gesture line too (Compose's own Dialog stops at the bars). */
@Composable
internal fun SurfDialog(onBack: () -> Unit, dim: Float = 0f, content: @Composable () -> Unit) {
    val view = androidx.compose.ui.platform.LocalView.current; val parent = rememberCompositionContext()
    val now by rememberUpdatedState(content); val back by rememberUpdatedState(onBack)
    DisposableEffect(view) {
        val d = androidx.activity.ComponentDialog(view.context, android.R.style.Theme_Translucent_NoTitleBar)
        val cv = androidx.compose.ui.platform.ComposeView(view.context).apply { setParentCompositionContext(parent); setContent { now() } }
        d.setContentView(cv, android.view.ViewGroup.LayoutParams(-1, -1)); d.setCanceledOnTouchOutside(false)
        d.onBackPressedDispatcher.addCallback(d, object : androidx.activity.OnBackPressedCallback(true) { override fun handleOnBackPressed() { back() } })
        d.window?.let { w ->
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false); w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0)); surfWindow(w)
            if (dim > 0f) { w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND); w.setDimAmount(dim) }
            @Suppress("DEPRECATION") w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        runCatching { d.show() }
        onDispose { runCatching { d.dismiss() }; cv.disposeComposition() }
    }
}

/** A whole page over everything: rises with a spring, sinks when it is closed. */
@Composable
internal fun SurfOver(light: Color, onClose: () -> Unit, content: @Composable BoxScope.(close: (() -> Unit) -> Unit) -> Unit) {
    val scope = rememberCoroutineScope(); val v = remember { Animatable(0f) }; var going by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { v.animateTo(1f, surfSpring(0.46f, 0.84f)) }
    fun leave(then: () -> Unit) { if (going) return; going = true; scope.launch { v.animateTo(0f, surfSpring(0.3f)); then() } }
    SurfDialog({ leave(onClose) }) {
        Box(Modifier.fillMaxSize().graphicsLayer { val p = v.value; alpha = (p * 2.4f).coerceIn(0f, 1f); translationY = (1f - p) * size.height * 0.16f; val s = 0.92f + 0.08f * p; scaleX = s; scaleY = s
            shape = RoundedCornerShape((34.dp.toPx() * (1f - p).coerceIn(0f, 1f))); clip = p < 0.999f }) {
            SurfRoom(light)
            XcType { content(::leave) }
        }
    }
}

@Composable
internal fun SurfTitle(text: String, onClose: () -> Unit, more: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), fontSize = 31.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.3).sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        more(); SurfRound(Icons.Default.Close, "Close", Modifier.padding(start = 8.dp), wide = 44.dp, onClick = onClose)
    }
}

/** A round button with its name under it. */
@Composable
internal fun SurfDo(icon: ImageVector, name: String, modifier: Modifier = Modifier, on: Boolean = false, wide: Dp = 58.dp, onClick: () -> Unit) {
    val bg by animateColorAsState(if (on) Color.White else Color(0x1FFFFFFF), label = "do")
    Column(modifier.press(0.92f, onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(wide).clip(CircleShape).background(bg).border(1.dp, Color(0x24FFFFFF), CircleShape), Alignment.Center) { Icon(icon, null, Modifier.size(wide * 0.43f), tint = if (on) SurfInk else Color.White) }
        Text(name, Modifier.padding(top = 7.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
    }
}

@Composable
internal fun SurfToggle(on: Boolean, modifier: Modifier = Modifier) {
    val k by animateFloatAsState(if (on) 1f else 0f, surfSpring(0.36f, 0.7f), label = "sw")
    val bg by animateColorAsState(if (on) Color(0xFF2FB866) else Color(0x2EFFFFFF), label = "swBg")
    Box(modifier.size(52.dp, 32.dp).clip(CircleShape).background(bg)) { Box(Modifier.padding(3.dp).graphicsLayer { translationX = k * 20.dp.toPx() }.size(26.dp).clip(CircleShape).background(Color.White)) }
}

@Composable
internal fun SurfSwitchRow(name: String, line: String, on: Boolean, first: Boolean = false, onChange: (Boolean) -> Unit) {
    if (!first) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).press(0.985f) { onChange(!on) }.semantics { role = Role.Switch; stateDescription = if (on) "On" else "Off" }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(name, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            if (line.isNotEmpty()) Text(line, Modifier.padding(top = 1.dp), fontSize = 13.sp, lineHeight = 17.sp, color = Color(0xA8FFFFFF))
        }
        SurfToggle(on)
    }
}

@Composable
internal fun SurfBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(Color(0x12FFFFFF)).border(1.dp, Color(0x12FFFFFF), RoundedCornerShape(30.dp)).padding(horizontal = 16.dp), content = content)

@Composable
internal fun SurfField(value: String, hint: String, icon: ImageVector?, modifier: Modifier = Modifier, go: ImeAction = ImeAction.Done, onGo: () -> Unit = {}, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    Row(modifier.fillMaxWidth().height(52.dp).clip(CircleShape).background(Color(0x1AFFFFFF)).padding(horizontal = 17.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, Modifier.size(22.dp), tint = Color(0xC4FFFFFF)); Spacer(Modifier.width(11.dp)) }
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, fontSize = 16.sp, color = Color(0x99FFFFFF), maxLines = 1)
            BasicTextField(value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = hint }, singleLine = true, textStyle = TextStyle(fontSize = 16.sp, color = Color.White, fontFamily = InterFont, fontWeight = FontWeight.Medium), cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(imeAction = go), keyboardActions = KeyboardActions { focus.clearFocus(); onGo() })
        }
        if (value.isNotEmpty()) Icon(Icons.Default.Close, "Clear", Modifier.size(20.dp).quietClick { onChange("") }, tint = Color(0xC4FFFFFF))
    }
}

@Composable
internal fun SurfBig(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, on: Boolean = true, onClick: () -> Unit) =
    SurfPill(text, icon, modifier.fillMaxWidth().graphicsLayer { alpha = if (on) 1f else 0.4f }, height = 56.dp) { if (on) onClick() }

/** What a new profile's picture will be, until there is a profile to give it to. */
private sealed interface NewPic { class File(val u: Uri) : NewPic; class Link(val u: String) : NewPic; class Face(val r: Int) : NewPic }

@Composable
internal fun SurfProfileEditor(vm: AppViewModel, p: Profile?, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val live = p?.let { c -> profiles.firstOrNull { it.id == c.id } }
    var name by remember { mutableStateOf(p?.name ?: "") }
    var kids by remember { mutableStateOf(p?.kids ?: false) }
    var pic by remember { mutableStateOf<NewPic?>(null) }
    var busy by remember { mutableStateOf(false) }
    var part by remember { mutableStateOf("") }   // "" | link | faces | delete
    var link by remember { mutableStateOf("") }
    var gifs by remember { mutableStateOf(false) }

    fun give(n: NewPic) {
        val to = live
        if (to == null) { pic = n; return }
        busy = true
        scope.launch {
            when (n) { is NewPic.File -> vm.setAvatar(to, n.u); is NewPic.Link -> vm.setAvatarFromUrl(to, n.u); is NewPic.Face -> { vm.setAvatarRes(to, n.r); null } }?.let { Snack.show(it, millis = 4000) }
            busy = false
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) give(NewPic.File(u)) }

    SurfOver(Color(0xFFA5603A), onDone) { close ->
        val focus = LocalFocusManager.current   // this window's own one
        Column(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { focus.clearFocus() } }.verticalScroll(rememberScrollState()).statusBarsPadding().imePadding().navigationBarsPadding().padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 26.dp)) {
            SurfTitle(if (p == null) "New profile" else "Your profile", { close(onDone) })
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp, bottom = 22.dp).size(190.dp).shadow(26.dp, CircleShape).clip(CircleShape).background(Color(0xFF232026)).border(4.dp, Color.White, CircleShape), Alignment.Center) {
                val n = pic
                when {
                    live != null -> ProfileAvatar(vm, live, 190.dp, animate = !gifs)
                    n is NewPic.File -> AsyncImage(n.u, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    n is NewPic.Link -> AsyncImage(n.u, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    n is NewPic.Face -> Image(painterResource(n.r), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else -> ProfileAvatar(vm, Profile("new", name.ifBlank { "?" }, kids), 190.dp)
                }
                if (busy) Box(Modifier.fillMaxSize().background(Color(0x80000000)), Alignment.Center) { CircularProgressIndicator(Modifier.size(40.dp), color = Color.White) }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                SurfDo(Icons.Default.Image, "Gallery") { pick.launch(arrayOf("image/*", "video/*")) }
                SurfDo(Icons.Default.GifBox, "GIFs") { focus.clearFocus(); gifs = true }
                SurfDo(Icons.Default.Link, "Link", on = part == "link") { part = if (part == "link") "" else "link" }
                SurfDo(Icons.Default.Face, "Faces", on = part == "faces") { part = if (part == "faces") "" else "faces" }
                if (live?.avatar?.isNotEmpty() == true || pic != null) SurfDo(Icons.Default.DeleteOutline, "Remove") { if (live != null) vm.clearAvatar(live) else pic = null }
            }
            androidx.compose.animation.AnimatedVisibility(part == "link") {
                Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
                    SurfField(link, "Paste a picture or GIF link", Icons.Default.Link, Modifier.weight(1f)) { link = it.trim() }
                    SurfRound(Icons.Default.Check, "Use this link", wide = 52.dp, on = link.startsWith("http")) {
                        focus.clearFocus(); scope.launch { val r = WebGifs.resolve(link); if (r == null) Snack.show("That link isn't a picture") else { give(NewPic.Link(r)); part = "" } }
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(part == "faces") {
                LazyRow(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(SurfFaces) { r -> Image(painterResource(r), "Face", Modifier.size(74.dp).press(0.9f) { give(NewPic.Face(r)) }.clip(CircleShape), contentScale = ContentScale.Crop) }
                }
            }
            Column(Modifier.padding(top = 20.dp, bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Color(0x17FFFFFF)).padding(horizontal = 18.dp, vertical = 11.dp)) {
                Text("Name", fontSize = 13.sp, color = Color(0xB0FFFFFF))
                BasicTextField(name, { name = it.take(20) }, Modifier.fillMaxWidth().semantics { contentDescription = "Name" }, singleLine = true, textStyle = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White, fontFamily = InterFont), cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { focus.clearFocus() })
            }
            SurfBox {
                SurfSwitchRow("Kids profile", "Only animated and family titles", kids, first = true) { kids = it }
                if (live != null) { Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF))); Box(Modifier.padding(bottom = 8.dp)) { ProfileLockRow(live) } }
            }
            SurfBig(if (p == null) "Add profile" else "Save", Modifier.padding(top = 16.dp)) {
                focus.clearFocus()
                if (live != null) vm.renameProfile(live, name, kids) else if (p == null) {
                    val made = vm.addProfile(name, kids); val n = pic
                    // Outlives this page: the picture can still be on its way when it closes.
                    if (n != null) vm.viewModelScope.launch { when (n) { is NewPic.File -> vm.setAvatar(made, n.u); is NewPic.Link -> vm.setAvatarFromUrl(made, n.u); is NewPic.Face -> { vm.setAvatarRes(made, n.r); null } }?.let { Snack.show(it, millis = 4000) } }
                }
                close(onDone)
            }
            if (live != null && profiles.size > 1) {
                Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(52.dp).press(0.96f) { if (part == "delete") { vm.deleteProfile(live); close(onDone) } else part = "delete" }.clip(CircleShape).background(if (part == "delete") Color(0xFFD8323C) else Color.Transparent), Alignment.Center) {
                    Text(if (part == "delete") "Tap again: ${live.name}, history and list go" else "Delete this profile", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (part == "delete") Color.White else Color(0xFFFF9A95), maxLines = 1)
                }
            }
        }
        if (gifs) SurfGifs({ gifs = false }) { u -> gifs = false; give(NewPic.Link(u)) }
    }
}

/** Search or paste a link, see it in the round frame, use it. Every tile says how sharp and how long it is. */
@OptIn(ExperimentalCoilApi::class)
@Composable
internal fun SurfGifs(onClose: () -> Unit, onUse: (String) -> Unit) {
    val ctx = LocalContext.current
    val texts = Public.vm?.texts?.collectAsStateWithLifecycle()?.value.orEmpty()
    val key = texts["giphyKey"].orEmpty().trim()
    var q by remember { mutableStateOf("") }; var kind by remember { mutableIntStateOf(0) }
    var all by remember { mutableStateOf<List<GifHit>>(emptyList()) }; var shown by remember { mutableStateOf<List<GifHit>>(emptyList()) }
    val facts = remember { mutableStateMapOf<String, GifFacts>() }
    var sel by remember { mutableStateOf<GifHit?>(null) }
    var loading by remember { mutableStateOf(true) }; var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope(); val grid = rememberLazyGridState()
    val low = remember { (ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).isLowRamDevice }
    val chips = listOf("Best quality", "Longest", "Films", "Anime", "Reactions", "Stickers")
    LaunchedEffect(q, kind, key) {
        delay(if (q.isBlank()) 0 else 450)
        if (q.startsWith("http")) { loading = true; val r = WebGifs.resolve(q); loading = false; if (r != null) { val h = GifHit(r, r, r); all = listOf(h); shown = all; sel = h } else { all = emptyList(); shown = all }; return@LaunchedEffect }
        if (kind == 1 && all.isNotEmpty()) { shown = all.sortedByDescending { facts[it.id]?.secs ?: 0f }; grid.scrollToItem(0); return@LaunchedEffect }
        loading = true
        val ask = (q.ifBlank { "movie scene" } + listOf("", "", " movie", " anime", " reaction", " sticker")[kind]).trim()
        val (w, t, g) = coroutineScope { val a = async { WebGifs.wide(ask) }; val b = async { TenorWeb.search(ask) }; val c = async { if (key.isNotEmpty()) Giphy.search(key, ask) else null }; Triple(a.await(), b.await(), c.await()) }
        failed = w == null && t == null && g == null
        all = mixGifs(w.orEmpty(), t.orEmpty(), g.orEmpty()); shown = all; loading = false
        android.util.Log.i("SURFT", "gif sizes w=${w?.map { it.side }} t=${t?.size} full=${t?.take(2)?.map { it.full }}"); ActLog.add("GIF", "\"$ask\": web ${w?.size ?: "x"}, tenor ${t?.size ?: "x"}, giphy ${g?.size ?: "-"}, sizes ${all.take(20).joinToString(" ") { it.side.toString() }}")
    }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
        BackHandler { onClose() }
        SurfRoom(Color(0xFFA5603A))
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().padding(start = 18.dp, end = 18.dp, top = 12.dp)) {
            SurfTitle("Pick a GIF", onClose)
            Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 14.dp).size(136.dp).clip(CircleShape).background(Color(0x24FFFFFF)).border(4.dp, Color.White, CircleShape), Alignment.Center) {
                val s = sel; if (s != null) AsyncImage(remember(s.full) { ImageRequest.Builder(ctx).data(s.full).placeholderMemoryCacheKey(s.preview).size(if (low) 320 else 720).listener(onSuccess = { _, r ->
                    // The file that will be used is measured, not its small copy in the list.
                    val k = r.diskCacheKey; if (k != null) scope.launch { withContext(Dispatchers.IO) { ctx.imageLoader.diskCache?.openSnapshot(k)?.use { GifFacts.of(it.data.toFile()) } }?.let { f -> if (f.side > 0) facts[s.id] = f } }
                }).build() }, "Your pick", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Icons.Default.GifBox, null, Modifier.size(40.dp), tint = Color.White)
            }
            SurfField(q, "Search, or paste a link", Icons.Default.Search, go = ImeAction.Search) { q = it.take(400) }
            LazyRow(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(chips.size) { i -> SurfChip(chips[i], kind == i) { kind = i } } }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (loading && shown.isEmpty()) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
                else if (shown.isEmpty()) Text(if (failed) "The search isn't answering. Paste a GIF's link instead." else "Nothing found. Try another word.", Modifier.align(Alignment.Center), fontSize = 15.sp, color = SurfSoft)
                LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)), state = grid, contentPadding = PaddingValues(bottom = 110.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(shown, key = { it.id }) { h ->
                        val on = sel?.id == h.id
                        Box(Modifier.animateItem().aspectRatio(1f).press(0.96f) { sel = h }.clip(RoundedCornerShape(28.dp)).background(Color(0x1FFFFFFF)).then(if (on) Modifier.border(3.5.dp, Color.White, RoundedCornerShape(28.dp)) else Modifier)) {
                            AsyncImage(remember(h.preview) { ImageRequest.Builder(ctx).data(h.preview).size(if (low) 260 else 480).listener(onSuccess = { _, r ->
                                val k = r.diskCacheKey; if (k != null && h.id !in facts) scope.launch { withContext(Dispatchers.IO) { ctx.imageLoader.diskCache?.openSnapshot(k)?.use { GifFacts.of(it.data.toFile()) } }?.let { f -> facts[h.id] = if (h.preview != h.full) f.copy(side = h.side) else f
                                    // Still pictures and tiny ones leave, as long as there are enough better ones.
                                    if ((f.secs < 0.3f || (h.preview == h.full && f.side in 1..319)) && shown.size > 10 && sel?.id != h.id) { shown = shown.filter { it.id != h.id }; all = all.filter { it.id != h.id } } } }
                            }).build() }, "GIF", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            val f = facts[h.id]; val good = f?.quality ?: GifFacts(h.side, 0f).quality
                            if (good.isNotEmpty()) GifTag(good, Modifier.align(Alignment.BottomStart))
                            if (f != null && f.secs > 0.4f) GifTag(if (f.secs < 9.5f) "%.1f s".format(java.util.Locale.ENGLISH, f.secs) else "${Math.round(f.secs)} s", Modifier.align(Alignment.BottomEnd))
                        }
                    }
                }
            }
        }
        if (sel != null) SurfBig("Use this one", Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 18.dp, end = 18.dp, bottom = 18.dp)) { sel?.let { onUse(it.full) } }
    }
}

@Composable
private fun GifTag(t: String, modifier: Modifier) = Text(t, modifier.padding(10.dp).clip(RoundedCornerShape(11.dp)).background(Color(0xB80A080B)).padding(horizontal = 9.dp, vertical = 3.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)

@Composable
internal fun SurfChip(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val a by animateFloatAsState(if (on) 1f else 0f, surfSpring(0.3f), label = "chip")
    Box(modifier.height(38.dp).press(0.93f, onClick).clip(CircleShape).background(androidx.compose.ui.graphics.lerp(Color(0x24FFFFFF), Color.White, a)).padding(horizontal = 17.dp), Alignment.Center) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = androidx.compose.ui.graphics.lerp(Color.White, SurfInk, a), maxLines = 1)
    }
}
