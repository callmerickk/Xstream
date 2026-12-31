package com.example.streamnest

import android.content.Intent
import android.graphics.Rect
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 0.9.84 (B7): Xstream, Music, Xpress and Xconnect slide out of the Xstream icon, as in the preview ("App icon").
 * Surf UI only, Settings › Layout › Look › "Apps come out of the icon", off by default because it costs one more tap.
 * They open their real launcher entries' activities (MusicLauncher, XpressLauncher, XconnectLauncher stay as they are);
 * nothing is pinned. Xstream itself, a tap beside them or Back simply lets Xstream open.
 */
object IconFan {
    /** Where the phone's icon was when Xstream was started from it (screen pixels; empty when the launcher didn't say). */
    val from = MutableStateFlow<Rect?>(null)

    /** Called from MainActivity's first start: only a start from the launcher's icon counts. */
    fun take(i: Intent?) {
        if (i == null || BuildConfig.IS_TV) return
        if (i.action == Intent.ACTION_MAIN && i.hasCategory(Intent.CATEGORY_LAUNCHER)) from.value = i.sourceBounds ?: Rect()
    }
}

private class FanApp(val app: FamApp, val label: String, val res: Int, val open: () -> Unit)

@Composable
fun IconFanLayer() {
    val vm: AppViewModel = viewModel()
    val texts by vm.texts.collectAsState()
    val src by IconFan.from.collectAsState()
    val s = src ?: return
    if (!Surf.on(texts) || texts["iconFan"] != "on") { LaunchedEffect(Unit) { IconFan.from.value = null }; return }
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    fun pic(a: FamApp) = AppIcons.all.firstOrNull { it.id == FamilyIcons.chosen(ctx, a) }?.res ?: R.drawable.logo_signal
    val apps = remember {
        buildList {
            add(FanApp(FamApp.MAIN, Brand.NAME, pic(FamApp.MAIN)) {})
            if (Feature.music) add(FanApp(FamApp.MUSIC, "Music", pic(FamApp.MUSIC)) {
                ctx.startActivity(Intent(ctx, MusicActivity::class.java).apply {
                    action = Intent.ACTION_VIEW; flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra("musicHome", true); MusicLibraryStore.currentProfileId()?.let { putExtra("profileId", it) }
                })
            })
            if (Feature.xpress) add(FanApp(FamApp.XPRESS, "Xpress", pic(FamApp.XPRESS)) { XpressSetup.open(ctx) })
            if (Feature.xconnect) add(FanApp(FamApp.XCONNECT, "Xconnect", pic(FamApp.XCONNECT)) { ctx.startActivity(XconnectSetup.intent(ctx)) })
        }
    }
    val springs = remember { apps.map { Animatable(0f) } }
    val shade = remember { Animatable(0f) }
    val reveal = remember { Animatable(0f) }
    var hit by remember { mutableStateOf<Offset?>(null) }
    var closing by remember { mutableStateOf(false) }
    fun close(then: (() -> Unit)? = null) {
        if (closing) return
        closing = true
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            if (then != null) {
                runCatching { then() }.onFailure { ActLog.add("APP", "app from the icon didn't open: ${it.message}") }
                delay(700)   // the other app is in front by now; Xstream is ready behind it
            } else {
                launch { shade.animateTo(0f, tween(300)) }
                springs.indices.reversed().forEachIndexed { k, i -> launch { delay(k * 38L); springs[i].animateTo(0f, spring(1f, Spring.StiffnessMediumLow)) } }
                delay(springs.size * 38L + 380)
            }
            IconFan.from.value = null
        }
    }
    LaunchedEffect(Unit) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        launch { shade.animateTo(0.72f, tween(300)) }
        springs.forEachIndexed { i, a -> launch { delay(i * 38L); a.animateTo(1f, spring(0.66f, Spring.StiffnessMediumLow)) } }
    }
    BackHandler { close() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val d = LocalDensity.current
        val wPx = with(d) { maxWidth.toPx() }; val hPx = with(d) { maxHeight.toPx() }
        val tile = with(d) { 62.dp.toPx() }
        // The icon's middle; without it, the lower right corner, where the preview has it.
        val cx = if (s.isEmpty) wPx - with(d) { 68.dp.toPx() } else s.exactCenterX()
        val cy = if (s.isEmpty) hPx - with(d) { 100.dp.toPx() } else s.exactCenterY()
        val up = cy > hPx * 0.4f          // an icon high on the screen sends them downwards
        val labelLeft = cx > wPx / 2f     // and one on the left puts the names on their right
        val step = with(d) { 84.dp.toPx() }; val sway = with(d) { 36.dp.toPx() }
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(alpha = shade.value)) }
            .clickable(remember { MutableInteractionSource() }, null) { close() })
        // The icon itself stays where it was: tapping it again lets Xstream open.
        FanTile(apps.first().res, Modifier.offset { IntOffset((cx - tile / 2).roundToInt(), (cy - tile / 2).roundToInt()) }.clickable { close() })
        apps.forEachIndexed { i, a ->
            val v = springs[i].value
            val a2 = i * 0.13f
            val x = cx - sin(a2 * 2) * sway * v * (if (labelLeft) 1 else -1)
            val y = cy + (if (up) -1 else 1) * (i + 1) * step * v
            Box(Modifier.offset { IntOffset((x - tile / 2).roundToInt(), (y - tile / 2).roundToInt()) }
                .graphicsLayer { rotationZ = (1 - v) * 30f; val k = 0.4f + 0.6f * v; scaleX = k; scaleY = k; alpha = (v * 2).coerceIn(0f, 1f) }) {
                FanTile(a.res, Modifier.clickable(enabled = v > 0.6f && !closing) {
                    if (a.app == FamApp.MAIN) close() else { hit = Offset(x, y); scope.launch { reveal.animateTo(1f, tween(420)) }; close(a.open) }
                })
                Text(a.label, Modifier.align(if (labelLeft) Alignment.CenterEnd else Alignment.CenterStart)
                    .offset { IntOffset(((if (labelLeft) -1 else 1) * (tile + with(d) { 16.dp.toPx() })).roundToInt(), 0) }
                    .wrapContentSize(unbounded = true)
                    .graphicsLayer { alpha = (v * 3 - 2).coerceIn(0f, 1f) }
                    .clip(RoundedCornerShape(19.dp)).background(Color(0xE61A1619)).border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(19.dp))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                    color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        // Opening another app: night grows out of the icon that was tapped, then the app is there.
        hit?.let { c -> Box(Modifier.fillMaxSize().drawBehind { drawCircle(Color(0xFF0A080B), radius = 24f + reveal.value * (size.maxDimension * 1.5f), center = c) }) }
    }
}

@Composable
private fun FanTile(res: Int, mod: Modifier) {
    Box(mod.size(62.dp).clip(RoundedCornerShape(22.dp)).background(Color(0xFF0F0C10)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(22.dp)), Alignment.Center) {
        Image(painterResource(res), null, Modifier.size(54.dp))
    }
}
