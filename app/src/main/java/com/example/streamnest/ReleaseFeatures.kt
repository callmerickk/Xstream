package com.example.streamnest

/**
 * 10 Dec 2026 (owner rule): every release lists its new features here, and the app shows them once after the update
 * as an animated "New feature" showcase (WhatsNew.kt). Empty list = no showcase for this version.
 */
object ReleaseFeatures {
    fun current(): List<NewFeature> = if (!Brand.IS_BETA) streamX else xstream

    // StreamX 0.9.80: everything from the test app arrives at once.
    private val streamX = listOf(
        NewFeature("music", "StreamX Music", "YouTube Music inside StreamX: your library, every section, lyrics, Up next and the Spatial look.", Demo.MUSIC),
        NewFeature("fast", "Faster starts", "Links are checked ahead, the best copy plays first and backups are ready.", Demo.FASTER_START),
        NewFeature("wt2", "Watch together, all new", "Movable video bubbles, chat, emoji, raised hands and rooms that reconnect.", Demo.WATCH_TOGETHER),
        NewFeature("home", "Picked for you", "A calmer Home with picks for your taste, Anime and K-Drama rows.", Demo.HOME_PICKS),
        NewFeature("picture", "Better pictures", "4K, 60 fps and HDR when your screen can show them — and less mobile data.", Demo.BETTER_PICTURE),
        NewFeature("big", "Big screens", "Tablets and laptops get the TV look, with mouse support.", Demo.BIG_SCREEN),
    )

    // Xstream: this version's new features.
    private val xstream = listOf(
        NewFeature("liquid25look", "Liquid glass", "A new look with glass you can see through. Turn it on in Settings, Layout, Theme.", Demo.GENERIC),
        NewFeature("liquid25deck", "A deck that moves", "Swipe through picks on Home. Watch Now is glass that bends the poster behind it.", Demo.HOME_PICKS),
        NewFeature("liquid25chats", "Chats and the Island", "A Chats tab for your friends and rooms, and an Island that shows what's on.", Demo.WATCH_TOGETHER),
        NewFeature("music24words", "Lyrics word by word", "Each word lights up as it is sung, the line in focus grows, and the rest go soft.", Demo.MUSIC),
        NewFeature("music24mini", "Lyrics under the cover", "Two lines right on the player. Tap them for the full lyrics.", Demo.MUSIC),
        NewFeature("music24opts", "Lyrics your way", "Fix the timing for a song, change the size, romanise, translate or try another source.", Demo.MUSIC),
        NewFeature("music24open", "A smoother player", "It grows out of the mini player and follows your finger.", Demo.MUSIC),
        NewFeature("music231tray", "A calmer tray", "Up next, Lyrics and Related on smoky glass. Swipe down to go back to the player.", Demo.MUSIC),
        NewFeature("music231mix", "A fresh Up next every play", "Play a song again and its Up next comes in a new order. Songs you added stay put.", Demo.MUSIC),
        NewFeature("music231open", "One tap to the player", "The notification, Island and widget open the Music player, every time.", Demo.MUSIC),
        NewFeature("music23src", "More places to find a song", "If YouTube won't play a song, Music tries your account, SimpMusic and JioSaavn, and tells you what it's doing.", Demo.MUSIC),
        NewFeature("music23art", "Sharp album covers", "HD covers from iTunes when YouTube Music has none, ready as the song starts.", Demo.MUSIC),
    )
}
