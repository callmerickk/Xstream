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

    // Xstream 0.9.35 (Xconnect X3): this version's new features.
    private val xstream = buildList {
        if (Feature.xconnect) add(NewFeature("xconnectX3", "Xconnect, really encrypted", "Your Xconnect chats, photos and voice notes are now sealed with your own keys on your phone. Test build: until the server is live, try it with the test contact.", Demo.GENERIC))
    }
}
