package com.example.streamnest

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Any logo for any app of the family (phones). Xstream itself: the launcher aliases of [AppIcons]. Xconnect and Xpress: the same
 * aliases again with "Xc" / "Xp" in front (brand manifest), plus their home-screen shortcuts. Music the same since 0.9.80 ("Mu"): a launcher entry has no small Xstream logo on it, a pinned shortcut always has.
 */
enum class FamApp(val key: String, val label: String, val own: String, val prefix: String, val launcher: String?) {
    MAIN("main", Brand.NAME, AppIcons.OWN, "", null),
    MUSIC("music", "Music", if (Brand.X_FIRST) "phones" else "vinyl", "Mu", if (Brand.X_FIRST) "MusicLauncher" else null),
    XPRESS("xpress", "Xpress", "videos", "Xp", "XpressLauncher"),
    XCONNECT("xconnect", "Xconnect", "chatgold", "Xc", "XconnectLauncher"),
}

object FamilyIcons {
    private const val NS = "com.example.streamnest."
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("app_icon", 0)

    /** The logos to choose from for [app]: its own first. */
    fun options(app: FamApp): List<AppIconOpt> = AppIcons.all.sortedBy { if (it.id == app.own) 0 else 1 }

    fun chosen(ctx: Context, app: FamApp): String =
        if (app == FamApp.MAIN) AppIcons.pending(ctx) ?: AppIcons.active(ctx)
        else prefs(ctx).getString("fam_${app.key}", null)?.takeIf { id -> AppIcons.all.any { it.id == id } } ?: app.own

    /** The picture for [app]'s shortcut. */
    fun icon(ctx: Context, app: FamApp): Int = AppIcons.all.firstOrNull { it.id == chosen(ctx, app) }?.mip ?: R.mipmap.ic_launcher_signal

    /** Not for Xstream itself: that one needs a restart (AppIcons.applyAndRestart). */
    fun set(ctx: Context, app: FamApp, id: String) {
        if (app == FamApp.MAIN) return
        prefs(ctx).edit().apply { if (id == app.own) remove("fam_${app.key}") else putString("fam_${app.key}", id) }.commit()   // commit: Reset restarts the app right after
        launchers(ctx, app)
        shortcuts(ctx)
        // The phone looks through the shortcuts again a moment after an entry was switched: once more, so none stays grey.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ shortcuts(ctx.applicationContext) }, 2_500)
    }

    /** Exactly one launcher entry of [app] is on (none when [on] is false). The new one first. */
    fun launchers(ctx: Context, app: FamApp, on: Boolean = true) {
        val own = app.launcher ?: return
        val pm = ctx.packageManager
        val id = chosen(ctx, app)
        fun put(cls: String, want: Int) = runCatching {
            val cn = ComponentName(ctx.packageName, NS + cls)
            if (pm.getComponentEnabledSetting(cn) != want) pm.setComponentEnabledSetting(cn, want, PackageManager.DONT_KILL_APP)
        }.isSuccess
        val pick = AppIcons.all.firstOrNull { it.id == id && it.id != app.own }
        val ok = on && pick != null && put(app.prefix + pick.fam, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        put(own, if (on && !ok) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
        AppIcons.all.forEach { if (it.id != app.own && !(ok && it.id == id)) put(app.prefix + it.fam, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) }
    }

    private fun shortcuts(ctx: Context) {
        runCatching { MusicShortcut.publish(ctx) }
        runCatching { XconnectSetup.shortcut(ctx) }
        runCatching { XpressSetup.apply(ctx) }
    }

    /** Lists a shortcut under Xstream's present icon and gives the one already on the home screen the same picture. */
    fun publish(ctx: Context, info: ShortcutInfoCompat.Builder, app: FamApp) {
        val i = info.setIcon(IconCompat.createWithResource(ctx, icon(ctx, app))).setActivity(AppIcons.component(ctx)).build()
        ShortcutManagerCompat.pushDynamicShortcut(ctx, i)
        ShortcutManagerCompat.updateShortcuts(ctx, listOf(i))
        runCatching { ShortcutManagerCompat.enableShortcuts(ctx, listOf(i)) }
    }

    fun changed(ctx: Context) = FamApp.entries.any { chosen(ctx, it) != it.own }
}

/** Settings > Layout > App Icon on phones: pick the app, tap a logo; one button puts every icon back. */
@Composable
fun FamilyIconPicker() {
    val ctx = LocalContext.current
    val apps = remember { FamApp.entries.filter { when (it) { FamApp.MAIN -> true; FamApp.MUSIC -> Feature.music; FamApp.XPRESS -> Feature.xpress; FamApp.XCONNECT -> Feature.xconnect } } }
    var app by remember { mutableStateOf(FamApp.MAIN) }
    var tick by remember { mutableStateOf(0) }
    var ask by remember { mutableStateOf<String?>(null) }
    var reset by remember { mutableStateOf(false) }
    val chosen = remember(app, tick) { FamilyIcons.chosen(ctx, app) }
    val waiting = remember(app, tick) { if (app == FamApp.MAIN) AppIcons.pending(ctx) else null }
    SettingsCard {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                apps.forEach { a ->
                    val on = a == app
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (on) Color.White else Color.White.copy(alpha = 0.08f)).clickable { app = a }.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(a.label, fontSize = 13.sp, maxLines = 1, softWrap = false, color = if (on) Color.Black else Color.White, fontWeight = FontWeight.SemiBold) }
                }
            }
            FamilyIcons.options(app).chunked(4).forEachIndexed { r, row ->
                Row(Modifier.fillMaxWidth().padding(top = if (r == 0) 16.dp else 12.dp)) {
                    row.forEach { o ->
                        val on = o.id == chosen
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable {
                                when {
                                    on -> {}
                                    app != FamApp.MAIN -> { FamilyIcons.set(ctx, app, o.id); tick++; Snack.show("${app.label} has a new logo") }
                                    o.id == AppIcons.active(ctx) -> { AppIcons.setPending(ctx, null); tick++ }
                                    else -> ask = o.id
                                }
                            }.padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(Modifier.size(64.dp).then(if (on) Modifier.border(2.dp, Color.White, RoundedCornerShape(20.dp)) else Modifier).padding(4.dp)) { LogoPicture(o) }
                            Text(o.label, Modifier.padding(top = 5.dp), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                color = if (on) Color.White else Muted, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                            if (o.id == waiting) Text("After restart", fontSize = 10.sp, color = Accent)
                            else if (o.id == app.own) Text("Default", fontSize = 10.sp, color = Muted)
                        }
                    }
                    repeat(4 - row.size) { Box(Modifier.weight(1f)) }
                }
            }
            Text("Your phone may take a few seconds to show a new logo. If an icon leaves the home screen, add it again from the app list.",
                Modifier.padding(top = 14.dp, start = 4.dp, end = 4.dp), fontSize = 12.sp, color = Muted)
            Text("A small ${Brand.NAME} logo on an icon? Your phone adds it to shortcuts. Take that icon off your home screen, then hold the app in your app list and drag it out: it stays clean.",
                Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp), fontSize = 12.sp, color = Muted)
            if (remember(tick) { FamilyIcons.changed(ctx) }) OutlinedButton({ reset = true }, Modifier.fillMaxWidth().padding(top = 12.dp), shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))) { Text("Reset all logos", color = Color.White, fontWeight = FontWeight.SemiBold) }
        }
    }
    ask?.let { id ->
        PremiumAlert(
            onDismissRequest = { ask = null },
            title = { Text("Restart ${Brand.NAME} to apply the new icon?") },
            text = { Text("Restart now, or choose Later and it changes the next time ${Brand.NAME} is fully closed and opened again.") },
            confirmButton = {
                Button({ AppIcons.markPicked(ctx); (ctx as? android.app.Activity)?.let { AppIcons.applyAndRestart(it, id) } }, shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BtnColor, contentColor = OnBtn)) { Text("Restart now", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton({ AppIcons.markPicked(ctx); AppIcons.setPending(ctx, id); tick++; ask = null }) { Text("Later", color = Color.White) } },
        )
    }
    if (reset) PremiumAlert(
        onDismissRequest = { reset = false },
        title = { Text("Reset all logos?") },
        text = { Text("Every app gets its own logo back." + if (AppIcons.active(ctx) != FamApp.MAIN.own) " ${Brand.NAME} restarts once." else "") },
        confirmButton = {
            Button({
                reset = false
                FamApp.entries.forEach { if (it != FamApp.MAIN && FamilyIcons.chosen(ctx, it) != it.own) FamilyIcons.set(ctx, it, it.own) }
                AppIcons.setPending(ctx, null)
                if (AppIcons.active(ctx) != FamApp.MAIN.own) (ctx as? android.app.Activity)?.let { AppIcons.applyAndRestart(it, FamApp.MAIN.own) }
                tick++
            }, shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = BtnColor, contentColor = OnBtn)) { Text("Reset", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton({ reset = false }) { Text("Cancel", color = Color.White) } },
    )
}

/** The logo as this phone's home screen shows it (its own icon shape). */
@Composable
private fun LogoPicture(o: AppIconOpt) {
    val ctx = LocalContext.current
    val pic by produceState<ImageBitmap?>(null, o.id) {
        value = withContext(Dispatchers.Default) { runCatching { androidx.core.content.ContextCompat.getDrawable(ctx, o.mip)?.toBitmap(168, 168)?.asImageBitmap() }.getOrNull() }
    }
    pic?.let { Image(it, o.label, Modifier.size(56.dp)) }
}

/** 0.9.78: the logos that have a cut-out picture with no dark box (res/drawable-nodpi/logo_<id>.webp). */
private val CutoutLogos = mapOf(
    "carousel" to R.drawable.logo_carousel, "phones" to R.drawable.logo_phones, "videos" to R.drawable.logo_videos,
    "chatgold" to R.drawable.logo_chatgold, "popcorn" to R.drawable.logo_popcorn, "tv" to R.drawable.logo_tv,
    "vinyl" to R.drawable.logo_vinyl, "chip" to R.drawable.logo_chip,
)

/** An app of the family by the logo it has now, for the app's own pages (Surf UI): openings, headers, About. */
@Composable
fun FamLogo(app: FamApp, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val o = remember(app) { val id = if (app == FamApp.MAIN) (if (Brand.X_FIRST) AppIcons.shown(ctx) else "popcorn") else FamilyIcons.chosen(ctx, app); AppIcons.pictures.firstOrNull { it.id == id } ?: AppIcons.pictures.firstOrNull { it.id == app.own } ?: AppIcons.all.first() }
    // 0.9.78: a logo that has its cut-out picture (logo_<id>, from logos-3d) is drawn as it is: no box, no clip, no
    // background. Every other logo keeps its rounded square below. Launcher icons and the chooser keep art_<id>.
    CutoutLogos[o.id]?.let { res ->
        Image(androidx.compose.ui.res.painterResource(res), null, modifier.size(size), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
        return
    }
    // Drawn at once, so an opening never starts with an empty place.
    val pic = remember(o.id, size) { runCatching { val px = (size.value * ctx.resources.displayMetrics.density).toInt().coerceIn(48, 420)
        val d = androidx.core.content.ContextCompat.getDrawable(ctx, o.mip)
        // The whole square of an adaptive icon, cut by us: the same round corners on every phone.
        if (android.os.Build.VERSION.SDK_INT >= 26 && d is android.graphics.drawable.AdaptiveIconDrawable) {
            val big = px * 108 / 72; val b = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b); val i = (big - px) / 2
            listOfNotNull(d.background, d.foreground).forEach { l -> l.setBounds(-i, -i, px + i, px + i); l.draw(c) }; b
        } else d?.toBitmap(px, px) }.getOrNull()?.asImageBitmap() }
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.24f))) { pic?.let { Image(it, null, Modifier.size(size)) } }
}

/** Xstream's logo on its pages: in Surf UI the one on the home screen, in every other theme the one it always had. */
@Composable
fun AppMark(size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    if (XcSurf.look) FamLogo(FamApp.MAIN, size, modifier)
    else Image(androidx.compose.ui.res.painterResource(AppLook.logoRes(AppLook.logo.value)), null, modifier.size(size))
}
