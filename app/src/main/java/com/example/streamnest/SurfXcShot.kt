package com.example.streamnest

// 0.9.81 Xconnect: a screenshot or photo taken a moment ago is offered in the open chat ("Send photo?"), above the message box.
// It only asks: nothing leaves the phone until you choose how to send it. The permission is asked for the first time a new
// picture appears while a chat is open, never before.

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal object XcShots {
    private const val FRESH = 120L   // seconds
    val need: String = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
    /** Sent or put away: never offered twice. */
    val done = HashSet<Long>()
    fun may(ctx: Context) = ContextCompat.checkSelfPermission(ctx, need) == PackageManager.PERMISSION_GRANTED
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("xcShots", Context.MODE_PRIVATE)
    fun asked(ctx: Context) = prefs(ctx).getBoolean("asked", false)
    fun setAsked(ctx: Context) = prefs(ctx).edit().putBoolean("asked", true).apply()

    /** The newest screenshot or camera photo of the last two minutes. */
    suspend fun newest(ctx: Context): Long? = withContext(Dispatchers.IO) {
        runCatching {
            val where = if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.RELATIVE_PATH else @Suppress("DEPRECATION") MediaStore.Images.Media.DATA
            ctx.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Images.Media._ID, where, MediaStore.Images.Media.DATE_ADDED),
                "${MediaStore.Images.Media.DATE_ADDED} > ?", arrayOf((System.currentTimeMillis() / 1000 - FRESH).toString()), "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext()) { val path = c.getString(1).orEmpty(); if (path.contains("screenshot", true) || path.contains("DCIM/", true)) return@use c.getLong(0) }
                null
            }
        }.getOrNull()?.takeIf { it !in done }
    }
    fun uri(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
}

/** The line above the message box: "Send photo?" with the picture and a cross. */
@Composable
internal fun XcShotOffer(modifier: Modifier, onSend: (Uri) -> Unit) {
    val ctx = LocalContext.current
    var shot by remember { mutableStateOf<Long?>(null) }
    var ask by remember { mutableStateOf(false) }
    var look by remember { mutableIntStateOf(0) }   // counts up when something may have changed
    var moved by remember { mutableStateOf(false) }
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ask = false; look++ }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val h = Handler(Looper.getMainLooper())
        val o = object : ContentObserver(h) { override fun onChange(self: Boolean) { moved = true; look++ } }
        runCatching { ctx.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, o) }
        val e = LifecycleEventObserver { _, ev -> if (ev == Lifecycle.Event.ON_RESUME) look++ }
        owner.lifecycle.addObserver(e)
        onDispose { ctx.contentResolver.unregisterContentObserver(o); owner.lifecycle.removeObserver(e) }
    }
    LaunchedEffect(look) {
        delay(500)   // several changes come for one picture
        if (XcShots.may(ctx)) XcShots.newest(ctx)?.let { shot = it }
        else if (moved && !XcShots.asked(ctx)) ask = true
    }
    LaunchedEffect(shot) { val s = shot ?: return@LaunchedEffect; delay(60_000); XcShots.done += s; shot = null }
    val on = shot != null || ask
    var last by remember { mutableStateOf<Long?>(null) }; if (on) last = shot
    AnimatedVisibility(on, modifier, enter = fadeIn() + scaleIn(surfSpring(0.42f, 0.7f), 0.6f, TransformOrigin(0.1f, 1f)), exit = fadeOut() + scaleOut(surfSpring(0.26f, 1f), 0.8f, TransformOrigin(0.1f, 1f))) {
        Row(Modifier.xcGlass(RoundedCornerShape(22.dp)).press(0.96f) {
            val s = shot
            if (s != null) { XcShots.done += s; shot = null; onSend(XcShots.uri(s)) } else { XcShots.setAsked(ctx); allow.launch(XcShots.need) }
        }.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            val s = last
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(Color(0x26FFFFFF)), Alignment.Center) {
                if (s != null) AsyncImage(XcShots.uri(s), "The new picture", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Icons.Outlined.Image, null, Modifier.size(21.dp), tint = Color.White)
            }
            Text(if (s != null) "Send photo?" else "Offer new screenshots here?", Modifier.padding(start = 11.dp, end = 8.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
            Box(Modifier.size(34.dp).press(0.85f) { shot?.let { XcShots.done += it }; if (ask) XcShots.setAsked(ctx); shot = null; ask = false }.clip(CircleShape).background(Color(0x1FFFFFFF)), Alignment.Center) { Icon(Icons.Filled.Close, "No", Modifier.size(18.dp), tint = Color.White) }
        }
    }
}
