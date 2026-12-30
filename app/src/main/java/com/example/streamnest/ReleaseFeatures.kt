package com.example.streamnest

/**
 * 10 Dec 2026 (owner rule): every release lists its new features here, and the app shows them once after the update
 * as an animated "New feature" showcase (WhatsNew.kt). Empty list = no showcase for this version.
 */
object ReleaseFeatures {
    fun current(): List<NewFeature> = if (!Brand.IS_BETA) streamX else xstream

    // StreamX 0.9.81: the newest Music for everyone (0.9.80 was a test version, so its news is new to most people).
    private val streamX = listOf(
        NewFeature("lyrics81", "Lyrics word by word", "Music shows each word as it's sung, with two lines under the cover. Tap them for the full page.", Demo.MUSIC),
        NewFeature("music", "${Brand.NAME} Music", "YouTube Music inside ${Brand.NAME}: your library, every section, lyrics, Up next and the Spatial look.", Demo.MUSIC),
        NewFeature("fast", "Faster starts", "Links are checked ahead, the best copy plays first and backups are ready.", Demo.FASTER_START),
        NewFeature("wt2", "Watch together, all new", "Movable video bubbles, chat, emoji, raised hands and rooms that reconnect.", Demo.WATCH_TOGETHER),
        NewFeature("home", "Picked for you", "A calmer Home with picks for your taste, Anime and K-Drama rows.", Demo.HOME_PICKS),
        NewFeature("picture", "Better pictures", "4K, 60 fps and HDR when your screen can show them — and less mobile data.", Demo.BETTER_PICTURE),
        NewFeature("big", "Big screens", "Tablets and laptops get the TV look, with mouse support.", Demo.BIG_SCREEN),
    )

    // Xstream 0.9.37 (Xconnect calls v1 + X3): this version's new features.
    private val xstream = buildList {
        if (Feature.surf) add(NewFeature("surfMusic74", "Surf UI: the new Music", "A new player, video over the whole phone with lyrics on it, new pages and two widgets with a power button. For the Surf UI theme.", Demo.MUSIC))
        if (Feature.surf) add(NewFeature("surf69", "Surf UI, a new theme", "One bar for the whole app, panels that follow your finger, and a new player. Turn it on in Settings › Layout › Theme.", Demo.GENERIC))
        if (Feature.xpress) add(NewFeature("xpress65", "Xpress: new look, new player", "Swipe big cards on Home, pull the video down to a small player, and use all of Xstream's player gestures in full screen.", Demo.GENERIC))
        if (Feature.xcCalls) add(NewFeature("xconnectCalls1", "Call your friends", "Voice and video calls in Xconnect: tap the phone or camera in a chat, or New call in Calls. Encrypted between the phones. Your friend's phone rings while the app is open on it.", Demo.GENERIC))
        if (Feature.xconnect) add(NewFeature("xconnect41", "Xconnect: one app, new look", "The same chats and friends inside Xstream and from its own icon, with stickers, voice notes, and video you can turn on or off in any call.", Demo.GENERIC))
    }
}
