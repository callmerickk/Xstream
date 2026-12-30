package com.example.streamnest

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/** Launcher icon choices. Each one is an <activity-alias> in AndroidManifest.xml. */
data class AppIconOpt(val id: String, val alias: String, val label: String, val res: Int, val mip: Int = R.mipmap.ic_launcher_signal) {
    /** Its name in the launcher entries of Xconnect and Xpress ("Xc" / "Xp" in front). */
    val fam get() = when (id) { "carousel" -> "Icon3dCarousel"; "signal" -> "IconSignalX"; else -> alias }
}

object AppIcons {
    private val classic = listOf(
        AppIconOpt("signal", "IconSignalX", "Signal X", R.drawable.logo_signal, R.mipmap.ic_launcher_signal),
        AppIconOpt("forward", "IconForwardX", "Forward X", R.drawable.logo_forward, R.mipmap.ic_launcher_forward),
        AppIconOpt("weave", "IconRibbonWeave", "Ribbon Weave", R.drawable.logo_weave, R.mipmap.ic_launcher_weave),
        AppIconOpt("mono", "IconSxMonogram", "SX Monogram", R.drawable.logo_mono, R.mipmap.ic_launcher_mono),
        AppIconOpt("screen", "IconPlayScreen", "Play Screen", R.drawable.logo_screen, R.mipmap.ic_launcher_screen),
        AppIconOpt("spark", "IconSparkX", "Spark X", R.drawable.logo_spark, R.mipmap.ic_launcher_spark),
        AppIconOpt("red", "IconRedGlow", "Red Glow", R.drawable.logo_mark, R.mipmap.ic_launcher_red),
        AppIconOpt("ribbon", "IconRibbonX", "Ribbon X", R.drawable.logo_ribbon, R.mipmap.ic_launcher_ribbon),
        AppIconOpt("halo", "IconHaloPlay", "Halo Play", R.drawable.logo_halo, R.mipmap.ic_launcher_halo),
    )
    /** 3D set (30 Dec 2026), phones only. Its launcher aliases are in the brand manifest, made by tools/family-icons.py. */
    private val art = listOf(
        // The owner's approved ones first (30 Dec 2026)
        AppIconOpt("carousel", "IconSignalX", "Poster Carousel", R.drawable.art_carousel, R.mipmap.ic_art_carousel),
        AppIconOpt("popcorn", "Icon3dPopcorn", "Popcorn", R.drawable.art_popcorn, R.mipmap.ic_art_popcorn),
        AppIconOpt("videos", "Icon3dVideos", "Video Stack", R.drawable.art_videos, R.mipmap.ic_art_videos),
        AppIconOpt("chatgold", "Icon3dChatgold", "Gold Chat", R.drawable.art_chatgold, R.mipmap.ic_art_chatgold),
        AppIconOpt("tv", "Icon3dTv", "Live TV", R.drawable.art_tv, R.mipmap.ic_art_tv),
        AppIconOpt("phones", "Icon3dPhones", "Headphones", R.drawable.art_phones, R.mipmap.ic_art_phones),
        AppIconOpt("vinyl", "Icon3dVinyl", "Gold Vinyl", R.drawable.art_vinyl, R.mipmap.ic_art_vinyl),
        AppIconOpt("chip", "Icon3dChip", "Chip", R.drawable.art_chip, R.mipmap.ic_art_chip),
        AppIconOpt("cards", "Icon3dCards", "Sliding Cards", R.drawable.art_cards, R.mipmap.ic_art_cards),
        AppIconOpt("fan", "Icon3dFan", "Poster Fan", R.drawable.art_fan, R.mipmap.ic_art_fan),
        AppIconOpt("tickets", "Icon3dTickets", "Tickets", R.drawable.art_tickets, R.mipmap.ic_art_tickets),
        AppIconOpt("curtain", "Icon3dCurtain", "Curtain", R.drawable.art_curtain, R.mipmap.ic_art_curtain),
        AppIconOpt("cinema", "Icon3dCinema", "Big Screen", R.drawable.art_cinema, R.mipmap.ic_art_cinema),
        AppIconOpt("signal3d", "Icon3dSignal3d", "Signal X 3D", R.drawable.art_signal3d, R.mipmap.ic_art_signal3d),
        AppIconOpt("player", "Icon3dPlayer", "Video Player", R.drawable.art_player, R.mipmap.ic_art_player),
        AppIconOpt("playx", "Icon3dPlayx", "Play Button", R.drawable.art_playx, R.mipmap.ic_art_playx),
        AppIconOpt("chatred", "Icon3dChatred", "Red Chat", R.drawable.art_chatred, R.mipmap.ic_art_chatred),
        AppIconOpt("chatblue", "Icon3dChatblue", "Blue Chat", R.drawable.art_chatblue, R.mipmap.ic_art_chatblue),
        AppIconOpt("chatsteel", "Icon3dChatsteel", "Steel Chat", R.drawable.art_chatsteel, R.mipmap.ic_art_chatsteel),
        AppIconOpt("reel", "Icon3dReel", "Film Reel", R.drawable.art_reel, R.mipmap.ic_art_reel),
        AppIconOpt("clapper", "Icon3dClapper", "Clapper", R.drawable.art_clapper, R.mipmap.ic_art_clapper),
        AppIconOpt("projector", "Icon3dProjector", "Projector", R.drawable.art_projector, R.mipmap.ic_art_projector),
        AppIconOpt("bubble", "Icon3dBubble", "Dark Chat", R.drawable.art_bubble, R.mipmap.ic_art_bubble),
        AppIconOpt("rocket", "Icon3dRocket", "Rocket", R.drawable.art_rocket, R.mipmap.ic_art_rocket),
        AppIconOpt("gauge", "Icon3dGauge", "Speed", R.drawable.art_gauge, R.mipmap.ic_art_gauge),
        AppIconOpt("music", "IconFamMusic", "Music X", R.drawable.logo_signal, R.mipmap.ic_music_x),
        AppIconOpt("xpress", "IconFamXpress", "Xpress X", R.drawable.logo_signal, R.mipmap.ic_xpress),
        AppIconOpt("xconnect", "IconFamXconnect", "Xconnect X", R.drawable.logo_signal, R.mipmap.ic_xconnect),
    )
    /** Xstream on phones (0.9.77): the poster carousel is its own logo. It sits on the entry that was always switched on
     *  (IconSignalX, its picture changed in the brand manifest), so icons already on the home screen keep their place and
     *  nobody ever has two; Signal X itself moved to an entry of its own. */
    private val family = !BuildConfig.IS_TV && BuildConfig.APPLICATION_ID == "com.example.xstream"
    val all = if (!family) classic else art + classic.map { if (it.id == "signal") it.copy(alias = "IconSignalOwn") else it }
    /** Every picture there is, also the ones StreamX has no home-screen icon for yet (its own pages show them). */
    val pictures = art + classic
    /** The logo of the entry that is on in the manifest. */
    val OWN = if (family) "carousel" else "signal"
    private const val PREFS = "app_icon"

    private fun cn(ctx: Context, o: AppIconOpt) = ComponentName(ctx.packageName, "com.example.streamnest.${o.alias}") // the class namespace, not the package (TV app = ...streamnest.tv)

    /** The launcher entry that is on right now. */
    fun component(ctx: Context): ComponentName = cn(ctx, all.firstOrNull { it.id == active(ctx) } ?: all.first())

    @Volatile private var now: String? = null
    /** [active], remembered: for the app's own pages that show the logo. */
    fun shown(ctx: Context): String = now ?: active(ctx).also { now = it }

    /** The icon the launcher shows right now. */
    fun active(ctx: Context): String {
        val pm = ctx.packageManager
        return all.firstOrNull { o ->
            when (runCatching { pm.getComponentEnabledSetting(cn(ctx, o)) }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> o.id == OWN // manifest default
                else -> false
            }
        }?.id ?: OWN
    }

    /** The person chose an icon themselves (then the developer's app-wide icon doesn't replace it). */
    fun picked(ctx: Context): Boolean = ctx.getSharedPreferences(PREFS, 0).getBoolean("picked", false)
    fun markPicked(ctx: Context) { ctx.getSharedPreferences(PREFS, 0).edit().putBoolean("picked", true).apply() }

    /** Icon chosen with "Later", waiting for the next fresh start (null = nothing pending). */
    fun pending(ctx: Context): String? = ctx.getSharedPreferences(PREFS, 0).getString("pending", null)?.takeIf { it != active(ctx) }

    fun setPending(ctx: Context, id: String?) {
        ctx.getSharedPreferences(PREFS, 0).edit().apply { if (id == null) remove("pending") else putString("pending", id) }.apply()
    }

    /** Switch the launcher alias. Enables the new one first so there is always a launcher entry. */
    private fun switchTo(ctx: Context, id: String) {
        now = null
        val pm = ctx.packageManager
        val target = all.firstOrNull { it.id == id } ?: return
        runCatching {
            pm.setComponentEnabledSetting(cn(ctx, target), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            all.filter { it.id != id }.forEach {
                pm.setComponentEnabledSetting(cn(ctx, it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            }
        }
    }

    /** 0.9.39: the launcher icon becomes Signal X once (after that, whatever is picked stays). */
    fun signalOnce(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, 0)
        if (p.getBoolean("signalOnce", false)) return
        p.edit().putBoolean("signalOnce", true).apply()
        if (pending(ctx) == null && !picked(ctx)) switchTo(ctx, OWN)
    }

    /** 0.9.77: someone who had picked Signal X themselves keeps it (its old entry now shows the carousel). Once. */
    fun keepSignal(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, 0)
        if (!family || p.getBoolean("own77", false)) return
        p.edit().putBoolean("own77", true).apply()
        if (updated(ctx) && picked(ctx) && pending(ctx) == null && active(ctx) == OWN) switchTo(ctx, "signal")
    }
    private fun updated(ctx: Context) = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).let { it.lastUpdateTime > it.firstInstallTime + 1_000 } }.getOrDefault(false)

    /**
     * Only one StreamX icon on the home screen. (Updating from 0.9.37 could leave the old icon switched on next to the
     * new one: two icons for the same app.) Keeps the icon the person picked, else its own.
     */
    fun keepOne(ctx: Context) {
        val pm = ctx.packageManager
        fun state(o: AppIconOpt) = runCatching { pm.getComponentEnabledSetting(cn(ctx, o)) }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        val on = all.filter { o -> state(o).let { it == PackageManager.COMPONENT_ENABLED_STATE_ENABLED || (it == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && o.id == OWN) } }
        if (on.size <= 1) { if (on.isEmpty()) switchTo(ctx, OWN); return }
        val keep = if (picked(ctx)) on.firstOrNull { it.id != OWN && state(it) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED } ?: on.first() else all.first { it.id == OWN }
        switchTo(ctx, keep.id)
    }

    /** Called on a fresh app start: applies an icon chosen with "Later". */
    fun applyPendingOnColdStart(ctx: Context) {
        val p = pending(ctx) ?: return
        switchTo(ctx, p)
        setPending(ctx, null)
    }

    /** "Restart now": switch the icon and relaunch StreamX through the new icon. */
    fun applyAndRestart(activity: Activity, id: String) {
        setPending(activity, null)
        switchTo(activity, id)
        val target = all.first { it.id == id }
        val intent = Intent.makeRestartActivityTask(cn(activity, target))
        activity.getSharedPreferences(PREFS, 0).edit().commit()   // what was just chosen is on disk before the app ends
        activity.startActivity(intent)
        activity.finishAffinity()
        Runtime.getRuntime().exit(0)
    }
}
