package com.example.streamnest

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 0.9.82: each app has its own hello. Where Aiden (or June) was opened ([FriendCall.place]: "" = Home, "music",
 * "chat" = Xconnect, "xpress") decides what he talks about: Home films and series, Music only songs, singers and moods,
 * Xconnect only friends and messages, Xpress only videos. He knows the other apps but speaks of them only when asked.
 */
internal object FriendApps {
    /** The line for the prompt: what this place is about. */
    fun where(place: String): String = when (place) {
        "music" -> "They opened you in Music. Talk only about songs, singers and moods. Films, videos and messages only when they ask; then join them (for a film that fits a song: recommend with titles)."
        "chat" -> "They opened you in Xconnect. Talk only about their friends and messages. Films, songs and videos only when they ask."
        "xpress" -> "They opened you in Xpress. Talk only about videos: to find some, use the action video. Films, songs and messages only when they ask."
        else -> "They opened you on Home. Talk about films and series. Songs, videos and messages only when they ask; for songs that fit a film use recommend with titles and fill songs."
    }

    /** The good answers in the prompt, for this place. */
    fun examples(place: String): String = when (place) {
        "music" -> """They: I'm bored. You: Same. This one's loud and happy, give it ten seconds.
They: rough day. You: Ugh, sorry. Something slow and warm, then.
They: kuch mast bajao. You: Ye sun, pehli line se hi mood ban jayega.
They: a film for this song? You: This one has the same feeling, and it's short."""
        "chat" -> """They: tell Meera I'm late. You: Wrote it. Have a look and tap send.
They: wish Kabir a happy birthday at nine. You: Done, it goes at nine. Check it first.
They: rough day. You: Ugh, sorry. Want to tell someone, or just talk to me?"""
        "xpress" -> """They: I'm bored. You: These are short and funny.
They: how to make chai? You: This one's quick and clear.
They: kuch seekhna hai. You: Ye dekh, dus minute mein samajh aa jayega."""
        else -> """They: I'm bored. You: Same. This one's silly and only ninety minutes.
They: rough day. You: Ugh, sorry. Want to talk, or just switch off with something warm?
They: kuch mast dikha. You: Ye dekh, first scene mein hi hook kar legi.
They: songs from this film? You: Here, they play in a second."""
    }

    /** His hello in this place, or null on Home (Home keeps its own). [n] = " name" or "". */
    fun hello(place: String, n: String, part: String, hindi: Boolean): String? {
        val song = MusicPlayer.now.value.track?.title?.takeIf { MusicPlayer.now.value.playing }
        val pal = Social.friends.value.firstOrNull()?.name?.substringBefore(" ")
        return when (place) {
            "music" -> if (hindi) listOfNotNull("Hey$n! Kya sunna hai aaj?", "Hi$n! Koi mood, ya koi singer?", song?.let { "$it, badhiya! Aise aur gaane?" }).random()
                else listOfNotNull("$part$n! What do you want to hear?", "Hi$n! A mood or a singer?", song?.let { "Nice, $it. More like that?" }).random()
            "chat" -> if (hindi) listOfNotNull("Hey$n! Kisko likhna hai?", pal?.let { "Hi$n! $it ko kuch bhejein?" }).random()
                else listOfNotNull("$part$n! Who do you want to write to?", pal?.let { "Hi$n! Want to send $it something?" }, "Hey$n! A message now, or one for later?").random()
            "xpress" -> if (hindi) listOf("Hey$n! Kis cheez ka video dekhna hai?", "Hi$n! Kuch seekhna hai, ya bas hasna?").random()
                else listOf("$part$n! What kind of video?", "Hi$n! Something to learn, or just something funny?").random()
            else -> null
        }
    }

    /** "play X" in Music = a song, in Xpress = a video. Done locally, so it also works without the AI. */
    suspend fun quick(place: String, t: String): XResult? {
        if (place != "music" && place != "xpress") return null
        val m = Regex("^(?:please\\s+)?(play|put on|start|watch|find|search|search for|show me|chalao|chala do|lagao|bajao|sunao)\\s+(.+)$").find(t) ?: return null
        val what = m.groupValues[2].trim().removeSuffix(" please").trim()
        if (what.length < 2 || what in setOf("something", "anything", "music", "a song", "a video", "some songs", "kuch")) return null
        // 0.9.82 review: moods, "like …", genres and other apps' things go to him (the AI); only a real name is searched here.
        val w = " ${what.lowercase()} "
        if (askHim.any { w.contains(it) } || (place == "music" && (w.contains(" video") || w.contains(" clip"))) || (place == "xpress" && (w.contains(" song") || w.contains(" album") || w.contains(" singer")))) return null
        if (place == "music") {
            val l = songs(what.removePrefix("the song ").removeSuffix(" song"))
            ActLog.add("AI", "quick command in Music: ${l.size} songs")
            return if (l.isEmpty()) XResult("I couldn't find that song.", emptyList(), "", null)
                else XResult("Playing ${l.first().title}.", emptyList(), what, null, card = "music", songs = l)
        }
        val v = videos(what.removePrefix("the video ").removeSuffix(" video"))
        ActLog.add("AI", "quick command in Xpress: ${v.size} videos")
        return XResult(if (v.isEmpty()) "I couldn't find a video for that." else "Here are some videos.", emptyList(), what, null, card = if (v.isEmpty()) "" else "video", videos = v)
    }

    private val askHim = listOf(" like ", " similar", " songs ", " song for ", " for this ", " something ", " some ", " calm", " chill", " party", " sleep", " sad", " happy", " romantic", " love songs", " mood",
        " workout", " gym", " study", " focus", " relax", " old ", " new ", " latest", " best ", " top ", " hits", " playlist", " mix ", " genre", " lofi", " lo-fi", " pop ", " rock", " jazz", " hip hop", " rap ",
        " classical", " bollywood", " punjabi", " sufi", " ghazal", " devotional", " bhajan", " instrumental", " film", " movie", " series", " show ", " message", " friend", " send ", " write ",
        " music for", " songs to", " to fall asleep", " to sleep", " for a ", " for my ", " ke liye", " jaisa", " jaise", " wala", " wale", " gaane", " gana ")
    suspend fun songs(q: String): List<YtmItem> = runCatching { YtMusic.search(q, "songs") }.getOrNull()
        ?.let { p -> (p.shelves.flatMap { it.items } + p.items).filter { it.kind == YtmKind.SONG }.distinctBy { it.id }.take(20) }.orEmpty()

    suspend fun videos(q: String): List<XpItem> = runCatching { XpressApi.search(q) }.getOrNull()?.items.orEmpty().filter { it.kind == XpKind.VIDEO && !it.live }.distinctBy { it.id }.take(12)
}

/** 0.9.82: a video he found: Xstream opens it in its Xpress tab. */
internal object XpressGo { val video = MutableStateFlow<XpItem?>(null) }
