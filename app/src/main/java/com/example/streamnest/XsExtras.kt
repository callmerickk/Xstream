package com.example.streamnest

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sqrt

// ───────────── 0.9.85 Xstream extras: surprise me, pick together (bedtime mode is in the player's sleep timer) ─────────────

/** The films the extras may offer: on Home now, not disliked, not already started (as the genie does). */
internal fun homeFilms(vm: AppViewModel, n: Int): List<Meta> {
    val gone = vm.votes.value.values.filter { it.v < 0 }.map { it.id }.toSet() + vm.progress.value.map { it.key.substringBefore(":") }
    return vm.shelves.value.flatMap { it.items }.filter { (it.type == "movie" || it.type == "series") && it.name.isNotBlank() && it.id.substringBefore(":") !in gone }
        .distinctBy { it.id.substringBefore(":") }.shuffled().take(n)
}

/** Surprise me: while Home is in front, a shake of the phone starts one film from it (one shake, then a pause). */
@Composable
internal fun SurpriseShake(vm: AppViewModel, active: Boolean, onPlay: (Meta) -> Unit) {
    val ctx = LocalContext.current
    val xt by Extras.changed.collectAsStateWithLifecycleSafe()
    val on = active && remember(xt) { Extras.on(ctx, "surprise") }
    val play by rememberUpdatedState(onPlay)
    if (!on) return
    DisposableEffect(Unit) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var last = 0L; var hits = 0; var firstHit = 0L
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / SensorManager.GRAVITY_EARTH
                val t = android.os.SystemClock.elapsedRealtime()
                if (g < 2.4f || t - last < 4_000) return
                if (t - firstHit > 900) { hits = 0; firstHit = t }
                if (++hits < 3) return   // a real shake, not one bump
                last = t; hits = 0
                val m = homeFilms(vm, 1).firstOrNull() ?: return
                ActLog.add("APP", "surprise me: a shake started a film from Home")
                play(m)
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        if (acc != null) sm.registerListener(l, acc, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm.unregisterListener(l) }
    }
}

@Composable
private fun <T> kotlinx.coroutines.flow.StateFlow<T>.collectAsStateWithLifecycleSafe() = androidx.lifecycle.compose.collectAsStateWithLifecycle(this)

/** Pick together on one phone: each of you swipes the same films (passing the phone), the film you both like wins. */
object PickTogether { val open = MutableStateFlow(false) }

@Composable
internal fun PickTogetherLayer(vm: AppViewModel, onPlay: (Meta) -> Unit) {
    val open by PickTogether.open.collectAsStateWithLifecycleSafe()
    if (!open) return
    var round by remember { mutableIntStateOf(0) }
    var films by remember(round) { mutableStateOf(homeFilms(vm, 8)) }
    var who by remember(round) { mutableIntStateOf(0) }         // 0 = the first of you, 1 = the second, 2 = the answer
    var at by remember(round) { mutableIntStateOf(0) }
    var pass by remember(round) { mutableStateOf(false) }
    val yes = remember(round) { arrayOf(mutableSetOf<String>(), mutableSetOf()) }
    val scope = rememberCoroutineScope()
    val dx = remember(round, who, at) { Animatable(0f) }
    fun close() { PickTogether.open.value = false; round++ }
    BackHandler { close() }
    fun answer(like: Boolean) {
        val f = films.getOrNull(at) ?: return
        if (like) yes[who].add(f.id)
        scope.launch {
            dx.animateTo(if (like) 900f else -900f, surfSpring(0.35f))
            if (at + 1 < films.size) at++ else if (who == 0) { pass = true; who = 1; at = 0 } else who = 2
        }
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF241628), Color(0xFF0B080E)))).pointerInput(Unit) {}) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Pick together", Modifier.weight(1f), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0x1FFFFFFF)).press(0.9f) { close() }, Alignment.Center) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
            }
            when {
                films.size < 2 -> Text("Home needs a few more films first.", Modifier.padding(top = 40.dp), fontSize = 18.sp, color = Color.White)
                pass -> Column(Modifier.weight(1f), Arrangement.Center, Alignment.CenterHorizontally) {
                    Text("Now give the phone to the other one", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
                    Text("Your answers stay hidden.", Modifier.padding(top = 8.dp), fontSize = 15.sp, color = Color(0xB3FFFFFF))
                    Text("I have the phone", Modifier.padding(top = 28.dp).clip(CircleShape).background(Color.White).press(0.95f) { pass = false }.padding(horizontal = 26.dp, vertical = 14.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFF17121F))
                }
                who == 2 -> {
                    val both = films.filter { it.id in yes[0] && it.id in yes[1] }
                    Column(Modifier.weight(1f), Arrangement.Center, Alignment.CenterHorizontally) {
                        if (both.isEmpty()) {
                            Text("No film you both liked", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            Text("Try again with other films", Modifier.padding(top = 22.dp).clip(CircleShape).background(Color.White).press(0.95f) { round++ }.padding(horizontal = 24.dp, vertical = 14.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFF17121F))
                        } else {
                            val w = both.first()
                            Text(if (both.size > 1) "You both like ${both.size}. This one first:" else "You both like this one", fontSize = 18.sp, color = Color(0xCCFFFFFF))
                            AsyncImage(hdPoster(w), w.name, Modifier.padding(top = 16.dp).width(220.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(26.dp)), contentScale = ContentScale.Crop)
                            Text(w.name, Modifier.padding(top = 14.dp), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            Text("Play", Modifier.padding(top = 18.dp).clip(CircleShape).background(Color.White).press(0.95f) { close(); onPlay(w) }.padding(horizontal = 40.dp, vertical = 14.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFF17121F))
                        }
                    }
                }
                else -> {
                    val f = films[at]
                    Text("${if (who == 0) "First" else "Second"} of you · ${at + 1} of ${films.size}", Modifier.padding(top = 6.dp), fontSize = 15.sp, color = Color(0xB3FFFFFF))
                    Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 18.dp), Alignment.Center) {
                        Box(Modifier.fillMaxWidth(0.78f).aspectRatio(2f / 3f).graphicsLayer { translationX = dx.value; rotationZ = dx.value / 40f }
                            .clip(RoundedCornerShape(30.dp)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(30.dp))
                            .pointerInput(f.id) { detectHorizontalDragGestures(onDragEnd = { if (abs(dx.value) > 220f) answer(dx.value > 0) else scope.launch { dx.animateTo(0f, surfSpring(0.4f)) } }) { c, d -> c.consume(); scope.launch { dx.snapTo(dx.value + d) } } }) {
                            AsyncImage(hdPoster(f), f.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color(0xCC000000))))
                            Text(f.name, Modifier.align(Alignment.BottomStart).padding(18.dp), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                        Box(Modifier.size(68.dp).clip(CircleShape).background(Color(0x26FFFFFF)).press(0.9f) { answer(false) }, Alignment.Center) { Icon(Icons.Default.Close, "No", Modifier.size(30.dp), tint = Color.White) }
                        Box(Modifier.size(68.dp).clip(CircleShape).background(Color.White).press(0.9f) { answer(true) }, Alignment.Center) { Icon(Icons.Default.Favorite, "Yes", Modifier.size(30.dp), tint = Color(0xFFE0455A)) }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

/**
 * Scene clips: the last 15 seconds again, made into a short video file (the picture only: the sound of a stream can't be
 * taken from the player) that the phone's share sheet sends anywhere. The picture is copied from the screen 8 times a
 * second while it plays and put straight into the phone's own video encoder, so nothing piles up in memory.
 */
internal object XsClip {
    val left = MutableStateFlow(0)   // seconds still to go while one is being made
    private suspend fun frame(root: android.view.View): android.graphics.Bitmap? = kotlinx.coroutines.suspendCancellableCoroutine { c ->
        root.post { captureFrame(root) { b -> if (c.isActive) c.resumeWith(Result.success(b)) } }
    }
    suspend fun record(ctx: Context, root: android.view.View, seconds: Int = 15): java.io.File? {
        val first = frame(root) ?: return null
        val scale = minOf(1f, 640f / first.width)
        val w = ((first.width * scale).toInt() / 16 * 16).coerceAtLeast(160); val h = ((first.height * scale).toInt() / 16 * 16).coerceAtLeast(96)
        val out = java.io.File(java.io.File(ctx.cacheDir, "clips").apply { mkdirs(); listFiles()?.forEach { it.delete() } }, "clip-${System.currentTimeMillis()}.mp4")
        val fmt = android.media.MediaFormat.createVideoFormat("video/avc", w, h).apply {
            setInteger(android.media.MediaFormat.KEY_COLOR_FORMAT, android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(android.media.MediaFormat.KEY_BIT_RATE, 1_800_000); setInteger(android.media.MediaFormat.KEY_FRAME_RATE, 8); setInteger(android.media.MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = runCatching { android.media.MediaCodec.createEncoderByType("video/avc").apply { configure(fmt, null, null, android.media.MediaCodec.CONFIGURE_FLAG_ENCODE) } }.getOrNull() ?: return null
        val surface = codec.createInputSurface(); codec.start()
        val mux = android.media.MediaMuxer(out.path, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1; var started = false; val info = android.media.MediaCodec.BufferInfo()
        fun drain(end: Boolean) {
            while (true) {
                val i = codec.dequeueOutputBuffer(info, if (end) 10_000 else 0)
                if (i == android.media.MediaCodec.INFO_TRY_AGAIN_LATER) { if (!end) return else continue }
                if (i == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = mux.addTrack(codec.outputFormat); mux.start(); started = true; continue }
                if (i < 0) continue
                val b = codec.getOutputBuffer(i)!!
                if (info.flags and android.media.MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                if (info.size > 0 && started) { b.position(info.offset); b.limit(info.offset + info.size); mux.writeSampleData(track, b, info) }
                codec.releaseOutputBuffer(i, false)
                if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        }
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG); val dst = android.graphics.Rect(0, 0, w, h)
        var ok = false
        try {
            val t0 = android.os.SystemClock.elapsedRealtime(); var bmp: android.graphics.Bitmap? = first
            while (true) {
                val t = android.os.SystemClock.elapsedRealtime() - t0
                left.value = ((seconds * 1000L - t) / 1000L).toInt().coerceAtLeast(0) + 1
                if (t >= seconds * 1000L) break
                bmp?.let { b -> val c = if (android.os.Build.VERSION.SDK_INT >= 23) surface.lockHardwareCanvas() else surface.lockCanvas(null); c.drawBitmap(b, null, dst, paint); surface.unlockCanvasAndPost(c); b.recycle() }
                drain(false)
                kotlinx.coroutines.delay((125L - (android.os.SystemClock.elapsedRealtime() - t0 - t)).coerceAtLeast(10L))
                bmp = frame(root)
            }
            codec.signalEndOfInputStream(); drain(true); ok = started
        } catch (e: Exception) { ActLog.add("APP", "scene clip: ${e.javaClass.simpleName}") }
        finally { left.value = 0; runCatching { codec.stop() }; runCatching { codec.release() }; runCatching { surface.release() }; runCatching { if (started) mux.stop() }; runCatching { mux.release() } }
        return out.takeIf { ok && it.length() > 1000 }
    }
    fun share(ctx: Context, f: java.io.File, title: String) {
        runCatching {
            val u = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", f)
            ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("video/mp4").putExtra(android.content.Intent.EXTRA_STREAM, u)
                .putExtra(android.content.Intent.EXTRA_TEXT, title).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), "Send the clip").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { ActLog.add("APP", "scene clip: share didn't open (${it.message})") }
    }
}
