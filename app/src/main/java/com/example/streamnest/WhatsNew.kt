package com.example.streamnest

import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch

data class NewFeature(val key: String, val title: String, val line: String, val demo: Demo)

enum class Demo { MUSIC, FASTER_START, WATCH_TOGETHER, HOME_PICKS, BETTER_PICTURE, BIG_SCREEN, GENERIC }

object WhatsNew {
    private const val PREFS = "whatsnew"

    fun pending(ctx: Context, versionCode: Int, features: List<NewFeature>): Boolean {
        if (features.isEmpty()) return false
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return !prefs.getBoolean("seen_$versionCode", false)
    }

    fun markSeen(ctx: Context, versionCode: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("seen_$versionCode", true)
            .apply()
    }
}

private val AccentRed = Color(0xFFE50914)
private val BgDark = Color(0xFF0B0B0F)
private val CardWhite = Color.White.copy(alpha = 0.08f)
private val CardBorder = Color.White.copy(alpha = 0.12f)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WhatsNewShowcase(
    brandName: String,
    versionName: String,
    features: List<NewFeature>,
    onDone: () -> Unit
) {
    if (features.isEmpty()) {
        LaunchedEffect(Unit) { onDone() }
        Box(Modifier.fillMaxSize().background(BgDark))
        return
    }

    val pagerState = rememberPagerState(pageCount = { features.size })
    val scope = rememberCoroutineScope()
    val isLast = pagerState.currentPage == features.lastIndex

    Box(
        Modifier
            .fillMaxSize()
            .background(BgDark)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height * 0.15f)
            val radius = size.maxDimension * 0.8f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(AccentRed.copy(alpha = 0.25f), Color.Transparent),
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center
            )
        }

        Column(Modifier.fillMaxSize().padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .background(AccentRed, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("NEW FEATURE", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDone) {
                    Text("Skip", color = Color.White.copy(alpha = 0.7f))
                }
            }

            Text(
                "New in $brandName $versionName",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 8.dp, bottom = 12.dp)
            )

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f),
                pageSpacing = 12.dp
            ) { page ->
                FeatureCard(features[page], Modifier.fillMaxWidth())
            }

            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    features.indices.forEach { i ->
                        val active = i == pagerState.currentPage
                        Box(
                            Modifier
                                .size(if (active) 8.dp else 6.dp)
                                .background(
                                    if (active) AccentRed else Color.White.copy(alpha = 0.3f),
                                    RoundedCornerShape(50)
                                )
                        )
                    }
                }
            }

            Button(
                onClick = {
                    scope.launch {
                        if (pagerState.currentPage < features.lastIndex) {
                            pagerState.animateScrollToPage(pagerState.currentPage + 1)
                        } else {
                            onDone()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White)
            ) {
                Text(if (isLast) "Let's go" else "Next", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun FeatureCard(feature: NewFeature, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(28.dp))
            .background(CardWhite)
            .border(1.dp, CardBorder, RoundedCornerShape(28.dp))
            .padding(16.dp)
    ) {
        Box(Modifier.fillMaxWidth().height(220.dp).clipToBounds()) {
            DemoArea(feature.demo, Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(12.dp))
        Text(feature.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(feature.line, color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp)
    }
}

@Composable
private fun DemoArea(demo: Demo, modifier: Modifier = Modifier) {
    when (demo) {
        Demo.MUSIC -> DemoMusic(modifier)
        Demo.FASTER_START -> DemoFasterStart(modifier)
        Demo.WATCH_TOGETHER -> DemoWatchTogether(modifier)
        Demo.HOME_PICKS -> DemoHomePicks(modifier)
        Demo.BETTER_PICTURE -> DemoBetterPicture(modifier)
        Demo.BIG_SCREEN -> DemoBigScreen(modifier)
        Demo.GENERIC -> DemoGeneric(modifier)
    }
}

@Composable
private fun rememberLoopProgress(durationMs: Int = 3000): State<Float> {
    val transition = rememberInfiniteTransition(label = "whatsnew-demo")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "progress"
    )
}

@Composable
private fun DemoMusic(modifier: Modifier = Modifier) {
    val p = rememberLoopProgress().value
    Canvas(modifier) {
        val cx = size.width / 2f
        val cy = size.height * 0.36f
        val rx = size.width * 0.3f
        val rz = size.width * 0.07f
        val tau = (2f * PI).toFloat()
        val covers = (0 until 7).map { i ->
            val theta = p * tau + i * (tau / 7f)
            val depth = sin(theta)
            Triple(cx + rx * cos(theta), rz * depth, depth)
        }.sortedBy { it.third }
        covers.forEach { (x, z, depth) ->
            val t = (depth + 1f) / 2f
            val side = 34.dp.toPx() * (0.6f + 0.4f * t)
            drawRoundRect(
                color = AccentRed.copy(alpha = 0.25f + 0.7f * t),
                topLeft = Offset(x - side / 2f, cy + z - side / 2f),
                size = Size(side, side),
                cornerRadius = CornerRadius(side * 0.25f)
            )
        }
        val barW = 10.dp.toPx()
        val gap = 8.dp.toPx()
        val totalW = 5 * barW + 4 * gap
        val baseY = size.height * 0.82f
        for (i in 0 until 5) {
            val h = (0.4f + 0.6f * abs(sin(p * tau + i * 1.3f))) * size.height * 0.14f
            val x = cx - totalW / 2f + i * (barW + gap)
            drawRoundRect(
                color = Color.White.copy(alpha = 0.85f),
                topLeft = Offset(x, baseY - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f)
            )
        }
    }
}

@Composable
private fun DemoFasterStart(modifier: Modifier = Modifier) {
    val p = rememberLoopProgress().value
    Canvas(modifier) {
        val barW = size.width * 0.7f
        val barH = 14.dp.toPx()
        val x0 = (size.width - barW) / 2f
        val y0 = size.height * 0.4f - barH / 2f
        drawRoundRect(
            Color.White.copy(alpha = 0.15f),
            Offset(x0, y0), Size(barW, barH), CornerRadius(barH / 2f)
        )
        val fill = (p / 0.6f).coerceIn(0f, 1f)
        if (fill > 0f) {
            drawRoundRect(
                AccentRed,
                Offset(x0, y0), Size(barW * fill, barH), CornerRadius(barH / 2f)
            )
        }
        if (fill > 0.02f && fill < 1f) {
            drawPath(
                boltPath(Offset(x0 + barW * fill, size.height * 0.4f), 26.dp.toPx()),
                Color(0xFFFFD54F)
            )
        }
        val pop = ((p - 0.7f) / 0.2f).coerceIn(0f, 1f)
        if (pop > 0f) {
            val s = 30.dp.toPx() * (0.5f + 0.5f * pop)
            val c = Offset(size.width / 2f, size.height * 0.75f)
            val tri = Path().apply {
                moveTo(c.x - s / 3f, c.y - s / 2f)
                lineTo(c.x - s / 3f, c.y + s / 2f)
                lineTo(c.x + s / 2f, c.y)
                close()
            }
            drawPath(tri, Color.White.copy(alpha = pop))
        }
    }
}

@Composable
private fun DemoWatchTogether(modifier: Modifier = Modifier) {
    val p = rememberLoopProgress().value
    val tau = (2f * PI).toFloat()
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val cy = size.height * 0.42f
            val drift = 6.dp.toPx()
            val dx = drift * sin(p * tau)
            val a = Offset(size.width * 0.32f + dx, cy + drift * 0.5f * cos(p * 2f * tau))
            val b = Offset(size.width * 0.68f - dx, cy - drift * 0.5f * cos(p * 2f * tau))
            listOf(a, b).forEach { c ->
                drawCircle(Color.White.copy(alpha = 0.2f), radius = 30.dp.toPx(), center = c)
                drawCircle(AccentRed.copy(alpha = 0.8f), radius = 22.dp.toPx(), center = c)
            }
            val ty = size.height * 0.8f
            drawLine(
                Color.White.copy(alpha = 0.25f),
                Offset(size.width * 0.15f, ty),
                Offset(size.width * 0.85f, ty),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(
                AccentRed,
                radius = 6.dp.toPx(),
                center = Offset(size.width * (0.15f + 0.7f * p), ty)
            )
        }
        val bubbleAlpha = if (p < 0.1f) p / 0.1f else if (p > 0.9f) (1f - p) / 0.1f else 1f
        Text(
            "🎉",
            fontSize = 20.sp,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(x = 48.dp, y = ((1f - p) * 80f - 40f).dp)
                .alpha(bubbleAlpha.coerceIn(0f, 1f))
                .background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun DemoHomePicks(modifier: Modifier = Modifier) {
    val p = rememberLoopProgress().value
    val tau = (2f * PI).toFloat()
    Canvas(modifier) {
        val pw = size.width * 0.16f
        val ph = pw * 1.5f
        val gap = size.width * 0.03f
        val totalW = 4 * pw + 3 * gap
        val x0 = (size.width - totalW) / 2f
        val cy = size.height * 0.5f
        var firstPosterX = x0
        for (i in 0 until 4) {
            val stagger = (p * 1.6f - i * 0.15f).coerceIn(0f, 1f)
            val ease = 1f - (1f - stagger) * (1f - stagger)
            val x = x0 + i * (pw + gap) - (1f - ease) * size.width * 0.7f
            if (i == 0) firstPosterX = x
            drawRoundRect(
                Color.White.copy(alpha = 0.12f + 0.08f * ease),
                Offset(x, cy - ph / 2f),
                Size(pw, ph),
                CornerRadius(8.dp.toPx())
            )
        }
        val pulse = 1f + 0.15f * sin(p * tau * 2f)
        drawPath(
            heartPath(Offset(firstPosterX + pw * 0.5f, cy + ph * 0.2f), 11.dp.toPx() * pulse),
            AccentRed
        )
    }
}

@Composable
private fun DemoBetterPicture(modifier: Modifier = Modifier) {
    val p = rememberLoopProgress().value
    val labels = listOf("720p", "1080p", "4K HDR")
    val idx = (p * 3f).toInt().coerceIn(0, 2)
    val frac = p * 3f - idx
    val labelAlpha = when {
        frac < 0.15f -> frac / 0.15f
        frac > 0.85f -> (1f - frac) / 0.15f
        else -> 1f
    }
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width * 0.72f
            val h = size.height * 0.55f
            val tl = Offset((size.width - w) / 2f, size.height * 0.1f)
            drawRoundRect(Color.White.copy(alpha = 0.08f), tl, Size(w, h), CornerRadius(12.dp.toPx()))
            clipRect(tl.x, tl.y, tl.x + w, tl.y + h) {
                val sweep = 60.dp.toPx()
                val sx = tl.x + (w + sweep) * p - sweep
                drawRect(
                    Brush.linearGradient(
                        colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.18f), Color.Transparent),
                        start = Offset(sx, 0f),
                        end = Offset(sx + sweep, 0f)
                    ),
                    topLeft = Offset(sx, tl.y),
                    size = Size(sweep, h)
                )
            }
            drawRoundRect(
                AccentRed.copy(alpha = 0.35f), tl, Size(w, h), CornerRadius(12.dp.toPx()),
                style = Stroke(width = 2.dp.toPx())
            )
        }
        Text(
            labels[idx],
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = 62.dp)
                .alpha(labelAlpha.coerceIn(0f, 1f))
        )
    }
}

@Composable
private fun DemoBigScreen(modifier: Modifier = Modifier) {
    val p = rememberLoopProgress().value
    val t = (1f - cos(p * (2f * PI).toFloat())) / 2f
    Canvas(modifier) {
        val w = size.width * 0.28f + (size.width * 0.8f - size.width * 0.28f) * t
        val h = size.height * 0.55f + (size.height * 0.45f - size.height * 0.55f) * t
        val tl = Offset((size.width - w) / 2f, (size.height - h) / 2f)
        val corner = 18.dp.toPx() + (10.dp.toPx() - 18.dp.toPx()) * t
        drawRoundRect(Color.White.copy(alpha = 0.1f), tl, Size(w, h), CornerRadius(corner))
        drawRoundRect(
            AccentRed.copy(alpha = 0.35f), tl, Size(w, h), CornerRadius(corner),
            style = Stroke(width = 2.dp.toPx())
        )
        val s = 22.dp.toPx()
        val c = Offset(size.width / 2f, size.height / 2f)
        val tri = Path().apply {
            moveTo(c.x - s / 3f, c.y - s / 2f)
            lineTo(c.x - s / 3f, c.y + s / 2f)
            lineTo(c.x + s / 2f, c.y)
            close()
        }
        drawPath(tri, Color.White)
    }
}

@Composable
private fun DemoGeneric(modifier: Modifier = Modifier) {
    val p = rememberLoopProgress().value
    val pulse = 0.8f + 0.2f * sin(p * (2f * PI).toFloat())
    Canvas(modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val s = 34.dp.toPx() * pulse
        drawCircle(AccentRed.copy(alpha = 0.15f), radius = s * 1.6f, center = c)
        drawPath(sparklePath(c, s), AccentRed.copy(alpha = 0.9f))
    }
}

private fun boltPath(center: Offset, s: Float): Path = Path().apply {
    moveTo(center.x - s * 0.15f, center.y - s * 0.5f)
    lineTo(center.x + s * 0.2f, center.y - s * 0.5f)
    lineTo(center.x + s * 0.02f, center.y - s * 0.05f)
    lineTo(center.x + s * 0.25f, center.y - s * 0.05f)
    lineTo(center.x - s * 0.2f, center.y + s * 0.5f)
    lineTo(center.x - s * 0.02f, center.y + s * 0.08f)
    close()
}

private fun heartPath(c: Offset, s: Float): Path = Path().apply {
    moveTo(c.x, c.y + s * 0.45f)
    cubicTo(c.x - s, c.y - s * 0.1f, c.x - s * 0.5f, c.y - s * 0.75f, c.x, c.y - s * 0.25f)
    cubicTo(c.x + s * 0.5f, c.y - s * 0.75f, c.x + s, c.y - s * 0.1f, c.x, c.y + s * 0.45f)
    close()
}

private fun sparklePath(c: Offset, s: Float): Path = Path().apply {
    moveTo(c.x, c.y - s)
    quadraticBezierTo(c.x + s * 0.12f, c.y - s * 0.12f, c.x + s, c.y)
    quadraticBezierTo(c.x + s * 0.12f, c.y + s * 0.12f, c.x, c.y + s)
    quadraticBezierTo(c.x - s * 0.12f, c.y + s * 0.12f, c.x - s, c.y)
    quadraticBezierTo(c.x - s * 0.12f, c.y - s * 0.12f, c.x, c.y - s)
    close()
}
