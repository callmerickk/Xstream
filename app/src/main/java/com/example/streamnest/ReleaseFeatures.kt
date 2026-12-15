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

    // Xstream 0.9.33 (batch 2): this version's new features.
    private val xstream = buildList {
        if (Feature.wtSplit) add(NewFeature("wtSplit", "Watch together, side by side", "In the Liquid glass theme the video sits on one side and People, Chat and Queue on the other. Tap the split button to switch; Xstream remembers it.", Demo.WATCH_TOGETHER))
        if (Feature.connect32) add(NewFeature("connect32", "Connect, all new", "In the Liquid glass theme, Connect has Chats, Calls, Rooms and You: pin, archive, star, forward, search in a chat, chat info and disappearing messages.", Demo.GENERIC))
    }
}
