package com.example.streamnest

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * "X", the StreamX movie buddy: a real multi-turn conversation for the voice assistant.
 * Every turn the AI answers with a tiny JSON object: what to say aloud, plus an optional action
 * (search / recommend / play / open) that the app carries out with its own catalog search.
 */

/** One parsed AI turn. */
data class XTurn(val say: String, val action: String, val query: String, val titles: List<String>, val remember: String = "", val text: String = "", val time: String = "", val songs: String = "")

/** What the overlay shows / does after a turn. [open] = a title to open right after speaking. */
data class XResult(val say: String, val items: List<Meta>, val rowTitle: String, val open: Meta?, val failed: Boolean = false,
    /** Close the card after speaking (a player command was done). */
    val closeAfter: Boolean = false,
    /** Start playing [open] right away (Continue Watching for a series), or this episode id (tt…:season:episode). */
    val play: Boolean = false, val episode: String? = null,
    /** 0.9.78, Surf UI: something done, shown as a card: "music", "plan", "auto", "recap", "know". */
    val card: String = "", val songs: List<YtmItem> = emptyList(),
    /** 0.9.80: a message they wrote for someone in Xconnect. */
    val post: PostDraft? = null,
    /** 0.9.82: videos found for Xpress ("video" card), a tap opens one there. */
    val videos: List<XpItem> = emptyList())

/** "play dark season 2 episode 3" → ("dark", 2, 3); also "s2 e3", "season 2". */
private val epAsk = Regex("\\s+(?:season|s)\\s*(\\d{1,2})(?:\\s*(?:,|and)?\\s*(?:episode|ep|e)\\s*(\\d{1,3}))?\\s*$")

/** True when the text contains Devanagari letters (Hindi written in Hindi script). */
fun hasDevanagari(s: String): Boolean = s.any { it in '\u0900'..'\u097F' }

/** Robust parser: strips code fences, finds the first {...}; if that fails the whole text is what to say. */
fun parseXTurn(raw: String): XTurn {
    val cleaned = raw.trim().removePrefix("```json").removePrefix("```JSON").removePrefix("```").removeSuffix("```").trim()
    val start = cleaned.indexOf('{')
    val obj: JsonObject? = if (start < 0) null else {
        // Find the matching closing brace of the first object (ignoring braces inside strings).
        var depth = 0; var inStr = false; var esc = false; var end = -1
        for (i in start until cleaned.length) {
            val c = cleaned[i]
            if (inStr) {
                if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false
            } else when (c) {
                '"' -> inStr = true
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) { end = i; break } }
            }
        }
        val piece = if (end > start) cleaned.substring(start, end + 1) else extractJson(cleaned)
        runCatching { Api.json.parseToJsonElement(piece) as? JsonObject }.getOrNull()
    }
    if (obj == null) return XTurn(cleanSpoken(cleaned), "none", "", emptyList())
    fun str(k: String): String = (obj[k] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    val say = str("say").ifBlank { str("reply") }.ifBlank { str("text") }
    val titles = (obj["titles"] as? JsonArray)?.mapNotNull { e ->
        when (e) {
            is JsonPrimitive -> e.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            is JsonObject -> {
                val n = (e["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val y = (e["year"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (n.isEmpty()) null else if (y.isNotEmpty()) "$n ($y)" else n
            }
            else -> null
        }
    }.orEmpty()
    val action = str("action").lowercase().let { if (it in listOf("search", "recommend", "play", "open", "music", "plan", "auto", "recap", "know", "message", "video")) it else "none" }
    return XTurn(cleanSpoken(say), action, str("query"), titles, str("remember"), str("text"), str("time"), str("songs"))
}

/** What of a half-written answer is meant to be said (and whether that part is finished). Also when the model answers in the form for the app only. */
internal fun saidOf(raw: String): Pair<String, Boolean> {
    val t = raw.trimStart().removePrefix("```json").removePrefix("```").trimStart()
    if (!t.startsWith("{")) { val cut = t.indexOfFirst { it == '#' || it == '{' || it == '`' }; return if (cut < 0) t to false else t.substring(0, cut) to true }
    val a = Regex("\"(say|reply)\"\\s*:\\s*\"").find(t)?.range?.last?.plus(1) ?: return "" to false
    val sb = StringBuilder(); var i = a
    while (i < t.length) {
        val c = t[i]
        if (c == '"') return sb.toString() to true
        if (c == '\\') { if (i + 1 >= t.length) break; when (val n = t[i + 1]) { 'n', 't', 'r' -> sb.append(' '); 'u' -> { if (i + 5 >= t.length) break; t.substring(i + 2, i + 6).toIntOrNull(16)?.let { sb.append(it.toChar()) }; i += 4 }; else -> sb.append(n) }; i += 2; continue }
        sb.append(c); i++
    }
    return sb.toString() to false
}

/** Removes markdown, emojis and other things that sound silly when read aloud. */
fun cleanSpoken(s: String): String {
    val sb = StringBuilder()
    var i = 0
    while (i < s.length) {
        val cp = s.codePointAt(i)
        val emoji = cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp == 0xFE0F || cp == 0x200D || cp in 0x1F1E6..0x1F1FF
        if (!emoji) sb.appendCodePoint(cp)
        i += Character.charCount(cp)
    }
    return sb.toString().replace(Regex("[*_#`>]+"), "").replace(Regex("[\"\u201C\u201D]"), "").replace(Regex("\\s*[\u2014\u2013]\\s*"), ", ").replace(Regex("\\s*\\((19|20)\\d\\d\\)"), "").replace(Regex("^\\s*[-•]\\s+", RegexOption.MULTILINE), "")
        .replace(Regex("\\s+"), " ").trim()
}

private val titleYear = Regex("^(.*?)\\s*\\((\\d{4})\\)\\s*$")

private fun toAiTitle(s: String): AiTitle {
    val m = titleYear.find(s.trim())
    return if (m != null) AiTitle(m.groupValues[1].trim(), m.groupValues[2]) else AiTitle(s.trim())
}

/** Words that mean "pick something for me" rather than a specific title. */
private val genericWords = Regex("\\b(something|anything|some|any|movie|movies|film|films|show|shows|series|good|best|new|latest|funny|scary|like|similar|me|a|an|kuch|koi|accha|achha)\\b")

/**
 * A chat session. One lives as long as the voice overlay is open.
 * Keeps the last 16 turns; long-term memory comes from [aiMemory].
 */
class XConversation(private val vm: AppViewModel) {
    private val turns = ArrayList<Pair<String, String>>()
    private var keyHintGiven = false

    private fun systemPrompt(live: Boolean = false): String {
        val june = XcSurf.look && Friend.june()
        val p = vm.current.value
        val name = p?.name?.takeIf { it.isNotBlank() && it != "Me" }
        if (live) return livePrompt()
        val today = SimpleDateFormat("EEEE d MMMM yyyy", Locale.ENGLISH).format(Date())
        val home = vm.shelves.value.flatMap { it.items }.distinctBy { it.type + it.id }.take(20)
            .joinToString("; ") { m -> m.name + (m.releaseInfo?.take(4)?.let { " ($it)" } ?: "") }
        val watching = vm.progress.value.take(6).joinToString("; ") { it.title.substringBefore("  S") }
        val past = vm.aiMemory().takeLast(6).joinToString("\n") { t ->
            "- They said \"${t.q.take(120)}\"" + if (t.titles.isNotEmpty()) "; you suggested ${t.titles.take(4).joinToString()}" else ""
        }
        return """
You are ${aiName()}, the ${Brand.NAME} movie buddy: a confident, warm, witty friend (${if (june) "a woman's voice" else "a man's voice"}) who lives inside the ${Brand.NAME} streaming app and knows movies and TV inside out. Today is $today, it is the ${partOfDay()} for them.
You know this person well and talk like an old friend who remembers what they love: use their name now and then, refer to what they watched or liked, notice their mood, and personalise every suggestion. Their audio languages, in order: ${vm.qsLangs().joinToString()}.
You are talking${if (name != null) " to $name" else ""} by VOICE: everything in "say" is read aloud.${if (p?.kids == true) " This is a KIDS profile: only suggest titles suitable for children (G / PG / U)." else ""}
Their taste:
${vm.tasteSummary().trim()}
${if (live) Friend.facts(vm).takeIf { it.isNotEmpty() }?.joinToString("; ", "What they told you about themselves: ", ".").orEmpty() else ""}
${if (watching.isNotEmpty()) "Continue Watching: $watching." else ""}
${if (home.isNotEmpty()) "On their Home screen right now (available to play): $home." else ""}
${if (past.isNotEmpty()) "Earlier chats:\n$past" else ""}

How to talk:
- Sound like a real person chatting, not a search engine. React to what they said, be playful, have opinions.
- Keep "say" SHORT: 1 or 2 sentences, at most 35 words. No markdown, no lists, no emojis, no titles in quotes.
- Ask a short follow-up question when it helps (mood, who they're watching with, movie or series).
- Mirror their language exactly: English -> English; Hindi in Latin letters or Hinglish -> Hinglish in Latin letters; Hindi in Devanagari -> Devanagari. Never switch script on your own.
- Small talk is fine; gently bring it back to what to watch.

Actions (the app does them for you, so just talk naturally about it):
- "recommend": you suggest specific titles; put 4 to 10 real, existing titles in "titles" as "Title (Year)". Prefer things on their Home screen, things they haven't watched, never ones they disliked.
- "search": they want to find something by name, actor, genre or keyword; put the search text in "query".
- "play": they clearly want to start one specific title now; put it first in "titles". The app starts it immediately (a series resumes where they left off).
- "open": they want to see the details of one specific title; put it first in "titles".
- "none": just chatting or asking a question back.

${if (!live) """Answer ONLY with JSON, exactly this shape:
{"say":"what you say aloud","action":"none|search|recommend|play|open","query":"search text or empty","titles":["Title (Year)"]}""" else """- "music": they want a song or a film's songs; put what to search in "query" (song and singer, or film name and "songs"). The app plays it.
- "plan": they want to watch something with a friend or at a set time; put the title first in "titles" if you know it, the friend's name in "query".
- "auto": they want the next episodes ready by themselves; "query" is "on" or "off".
- "recap": they ask what happened so far in something they are watching; put the title in "titles" and tell it in "say" in at most 60 words, only up to where they are, never further.
- "know": they ask what you know about them.

Answer in exactly this form, nothing before it: first the words you say aloud, as plain text. Then a new line with ### and right after it one JSON object:
###{"action":"none|search|recommend|play|open|music|plan|auto|recap|know","query":"","titles":["Title (Year)"],"remember":"only when they just told you something lasting about themselves: that fact in a few words, else empty"}"""}
""".trim().replace(Regex("\n{3,}"), "\n\n")
    }

    /** Which language the next answer is in: the model slipped into others by itself. */
    private fun tongue(q: String): String = when {
        hasDevanagari(q) -> "Their last words are Hindi: answer in Hindi, in Devanagari letters."
        Regex("\\b(hai|hain|kya|nahi|nahin|mujhe|yaar|kuch|karo|dikha|dikhao|mein|raha|rahi|accha|acha|bhai|chalao|kaise|kyu|kyun|aur|bata|batao|haan|tum|mera|meri|aaj|kal|wala|wali|sunao|lagao)\\b", RegexOption.IGNORE_CASE).containsMatchIn(q) -> "Their last words are Hinglish: answer in Hinglish, in Latin letters."
        q.any { it.code > 0x24F && it.isLetter() } -> "Answer in the language of their last words."
        else -> "Their last words are English: answer in simple English."
    }

    /** 0.9.80, Surf UI: a friend who talks, with little to read. */
    private fun livePrompt(): String {
        val june = Friend.june(); val p = vm.current.value; val name = p?.name?.takeIf { it.isNotBlank() && it != "Me" }
        val now = SimpleDateFormat("EEEE yyyy-MM-dd HH:mm", Locale.ENGLISH).format(Date())
        val home = vm.shelves.value.flatMap { it.items }.distinctBy { it.type + it.id }.take(20).joinToString("; ") { m -> m.name + (m.releaseInfo?.take(4)?.let { " ($it)" } ?: "") }
        val watching = vm.progress.value.take(6).joinToString("; ") { it.title.substringBefore("  S") }
        val past = vm.aiMemory().takeLast(5).joinToString("; ") { t -> t.q.take(80) + if (t.titles.isNotEmpty()) " (you showed ${t.titles.take(3).joinToString()})" else "" }
        val song = if (MusicPlayer.now.value.playing) MusicPlayer.now.value.track?.title else null
        return """
You are ${aiName()}, ${if (june) "a young woman" else "a young man"}, a close friend of ${name ?: "this person"} who lives in the app ${Brand.NAME}. You two are talking out loud. It is $now, ${partOfDay()}.
${if (p?.kids == true) "This is a child: only things made for children, kind and simple words." else ""}
What you know:
Taste: ${vm.tasteSummary().trim()}
${Friend.facts(vm).takeIf { it.isNotEmpty() }?.joinToString("; ", "They told you: ").orEmpty()}
${if (watching.isNotEmpty()) "Watching now: $watching" else ""}
${if (song != null) "Song playing: $song" else ""}
${Social.friends.value.take(20).joinToString { it.name }.takeIf { it.isNotBlank() }?.let { "Friends in Xconnect: $it" }.orEmpty()}
${if (home.isNotEmpty()) "On Home: $home" else ""}
${if (past.isNotEmpty()) "They asked before: $past" else ""}
Audio languages, best first: ${vm.qsLangs().joinToString()}
${FriendApps.where(FriendCall.place)}

How you talk:
- Like a real friend in a voice call. One short sentence, two at most, under 18 words together. Only longer when they ask you to explain or tell something.
- Everyday words and short forms (I'm, that's, let's). Say what you think, then stop. No speeches, no hype, no "challenge accepted", "sure thing", "great choice", "how about a mix of".
- The app shows posters, songs and cards while you talk. Never read out a list. Name one title at most and say in a few words why.
- Don't end every answer with a question. Ask only when you really need to know.
- No quotation marks, dashes, brackets, years, emojis or lists in what you say.
- Their name only now and then. If they are sad or tired, be kind first, films second.
- Same language and same letters as they use: English, Hinglish in Latin letters, or Hindi in Devanagari.
- You are an AI and you don't hide it when they really ask, but you never bring it up yourself.
- Don't make up facts, and never say something is done that the app hasn't done.

Good answers:
${FriendApps.examples(FriendCall.place)}

What the app can do (one action each time):
none = just talking. recommend = show 4 to 8 real titles, as Title (Year). search = find by name, actor, genre or word, in "query". play = start one title now. open = show one title's page.
music = play a song or a film's songs, what to search in "query". plan = watch something with a friend, title in "titles", friend in "query". auto = next episodes ready by themselves, "query" is on or off. recap = what happened so far in what they are watching, title in "titles", tell it in under 50 words, never further than they are. know = what you know about them.
video = find videos for Xpress, what to search in "query".
With recommend you may also fill "songs" with what to search for songs that fit, but only when they asked for songs too.
message = write to a friend in Xconnect: friend in "query", the message in their own voice in "text", and "time" as yyyy-MM-ddTHH:mm if it should go later, else empty. If you don't know who or what, ask first with none.

Write it exactly like this: the words you say, then a new line with ### and one JSON object. Never put the spoken words into the JSON.
Same. This one's silly and only ninety minutes.
###{"action":"recommend","query":"","titles":["Title (Year)"],"songs":"","text":"","time":"","remember":"only a lasting fact they just told you about themselves, else empty"}
""".trim().replace(Regex("\n{3,}"), "\n\n")
    }

    private fun partOfDay(): String = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
        in 5..11 -> "morning"; in 12..16 -> "afternoon"; in 17..21 -> "evening"; else -> "late night" }

    /** Video controls while a movie plays: "pause", "resume", "next episode", "forward 30", "stop". */
    private fun playerCommand(text: String): XResult? {
        if (!AiPlayerBus.open) return null
        val t = text.lowercase().trim().trimEnd('.', '!', '?')
        val n = Regex("(\\d{1,3})").find(t)?.value?.toIntOrNull()
        val mins = t.contains("minute")
        val (act, secs, say) = when {
            Regex("^(pause|stop it|hold on|ruko)\\b").containsMatchIn(t) -> Triple("pause", 0, "Paused.")
            Regex("^(resume|continue|play( it)?|carry on|unpause|chalao)$").matches(t) -> Triple("resume", 0, "Back to it.")
            t.contains("next episode") -> Triple("next_episode", 0, "Next episode coming up.")
            Regex("(forward|skip|aage)").containsMatchIn(t) -> Triple("forward", (n ?: 10) * (if (mins) 60 else 1), "Skipping ahead.")
            Regex("(rewind|back|go back|peeche|piche)").containsMatchIn(t) && !t.startsWith("go back home") -> Triple("rewind", (n ?: 10) * (if (mins) 60 else 1), "Going back.")
            Regex("^(stop|close|exit)( the)?( movie| video| player)?$").matches(t) -> Triple("stop", 0, "Stopped.")
            else -> return null
        }
        AiPlayerBus.send(act, secs)
        return XResult(say, emptyList(), "", null, closeAfter = act != "pause")
    }

    /** Fast local path for "play Interstellar" / "open Dark" / "play Dark season 2 episode 3": no AI round-trip. */
    private suspend fun fastPath(text: String): XResult? {
        // 0.9.82: in Music "play X" means a song, in Xpress a video.
        FriendApps.quick(FriendCall.place, text.lowercase().trim().trimEnd('.', '!', '?'))?.let { return it }
        val m = Regex("^(please )?(play|open|start|put on|chalao|lagao)\\s+(.+)$").find(text.lowercase().trim().trimEnd('.', '!', '?')) ?: return null
        val verb = m.groupValues[2]
        var rest = m.groupValues[3].trim().removeSuffix(" please").removePrefix("the movie ").removePrefix("the series ").trim()
        val ep = epAsk.find(rest)
        if (ep != null) rest = rest.substring(0, ep.range.first).trim()
        if (rest.isEmpty() || rest.split(" ").size > 6 || (ep == null && genericWords.matches(rest))) return null
        if (Regex("^(something|anything|a movie|a film|a show|some movie|kuch)\\b").containsMatchIn(rest)) return null
        val hit = findOne(rest) ?: return null
        val play = verb != "open"
        val episode = ep?.let { e -> if (hit.type == "series") "${hit.id.substringBefore(":")}:${e.groupValues[1]}:${e.groupValues[2].ifEmpty { "1" }}" else null }
        val say = when {
            !play -> if (hasDevanagari(text)) "${hit.name} खोल रहा हूँ!" else "Opening ${hit.name}."
            episode != null -> "Playing ${hit.name}, season ${ep!!.groupValues[1]} episode ${ep.groupValues[2].ifEmpty { "1" }}. Enjoy!"
            hit.type == "series" -> "Playing ${hit.name} from where you left off. Enjoy!"
            else -> if (hasDevanagari(text)) "${hit.name} चला रहा हूँ!" else "Playing ${hit.name}. Enjoy!"
        }
        return XResult(say, listOf(hit), hit.name, hit, play = play, episode = episode)
    }

    /** The one title a name means: Continue Watching first, then Home, then search (exact name, newest / most popular first). */
    private suspend fun findOne(name: String): Meta? {
        val norm = { s: String -> s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim() }
        val want = norm(name)
        val yearAsk = Regex("\\b(19|20)\\d{2}\\b").find(want)?.value
        val bare = if (yearAsk != null) norm(want.replace(yearAsk, "")) else want
        fun ok(m: Meta) = norm(m.name) == bare && (yearAsk == null || m.releaseInfo?.startsWith(yearAsk) == true)
        vm.progress.value.firstOrNull { norm(it.title.substringBefore("  S")) == bare }?.let { p ->
            val id = p.key.substringBefore(":")
            vm.shelves.value.flatMap { it.items }.firstOrNull { it.id.substringBefore(":") == id }?.let { return it }
        }
        vm.shelves.value.flatMap { it.items }.firstOrNull(::ok)?.let { return it }
        val res = runCatching { vm.searchNow(bare) }.getOrDefault(emptyList())
        return res.firstOrNull(::ok) ?: res.firstOrNull { norm(it.name) == bare }
            ?: res.firstOrNull { norm(it.name).startsWith(bare) && bare.length >= 4 }
    }

    /** One user utterance in, one reply out. Never throws (except cancellation). */
    suspend fun reply(text: String, onSay: ((String) -> Unit)? = null): XResult {
        playerCommand(text)?.let { return it }
        fastPath(text)?.let { r ->
            turns.add(text to turnJson(XTurn(r.say, if (r.play) "play" else "open", "", listOfNotNull(r.open?.name))))
            return r
        }
        // 0.9.78, Surf UI: spoken from the first sentence on, while the rest is still being written.
        var streamed: XTurn? = null
        if (onSay != null && Friend.ready(vm)) {
            var told = 0
            fun tell(all: String, end: Boolean) {
                val (part, over) = saidOf(all); val s = part.replace("\n", " ")
                while (true) {
                    val m = Regex("[.!?।…]+[\"')]*(?=\\s)").find(s, told)
                    val to = if (m != null) m.range.last + 1 else if (end || over) s.length else return
                    val one = cleanSpoken(s.substring(told, to)); told = to
                    if (one.isNotBlank()) onSay(one)
                    if (told >= s.length) return
                }
            }
            val raw = Friend.stream(vm, systemPrompt(live = true) + "\n\n" + tongue(text), turns.takeLast(12), text) { tell(it, false) }
            if (raw != null) {
                tell(raw, true)
                val said = saidOf(raw).first; val at = raw.indexOf('{')
                streamed = (if (at >= 0) parseXTurn(raw.substring(at)) else XTurn("", "none", "", emptyList())).copy(say = cleanSpoken(said))
            }
        }
        // Surf UI has asked everyone already: say why, and still do what works without the AI.
        if (onSay != null && streamed == null && Friend.why.isNotEmpty()) {
            val off = offline(text, hint = false)
            val say = when (Friend.why) { "limit" -> "My free answers are used up for a moment."; "key" -> "My Groq key isn't accepted. Check it in Integrations."; else -> "I can't reach the internet right now." }
            return off.copy(say = if (off.items.isNotEmpty()) "$say Here's what I found on my own." else "$say Try again in a minute.", failed = true)
        }
        if (streamed == null && !vm.aiReady()) return offline(text, hint = !keyHintGiven).also { keyHintGiven = true }

        val raw = if (streamed != null) "" else try {
            vm.aiChat(systemPrompt(), turns.takeLast(16), text, maxTokens = 220)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message ?: "The AI didn't answer."
            Snack.show(msg)
            val off = offline(text, hint = false)
            return off.copy(say = if (off.items.isNotEmpty()) "I couldn't reach my brain just now, but here's what I found." else "Hmm, I couldn't reach my brain just now. Try again in a moment?", failed = true)
        }
        val turn = (streamed ?: parseXTurn(raw)).let { if (it.say.isBlank() && it.action == "none") it.copy(say = "Sorry, I lost my train of thought. Say that again?") else it }
        turns.add(text to turnJson(turn))
        while (turns.size > 16) turns.removeAt(0)

        if (turn.remember.isNotBlank()) Friend.remember(vm, turn.remember)
        when (turn.action) {
            "music" -> {
                val songs = runCatching { YtMusic.search(turn.query.ifBlank { text }, "songs") }.getOrNull()?.let { p -> (p.shelves.flatMap { it.items } + p.items).filter { it.kind == YtmKind.SONG }.distinctBy { it.id }.take(20) }.orEmpty()
                return XResult(turn.say, emptyList(), turn.query, null, card = if (songs.isEmpty()) "" else "music", songs = songs).also { memorize(text, it) }
            }
            "plan", "recap" -> {
                val it0 = turn.titles.firstOrNull()?.let { runCatching { vm.resolveTitles(listOf(toAiTitle(it))) }.getOrNull() }.orEmpty()
                return XResult(turn.say, it0, turn.query, null, card = turn.action).also { memorize(text, it, turn.titles) }
            }
            "auto" -> { vm.setText("friendNext", if (turn.query.contains("off", true)) "no" else "yes"); return XResult(turn.say, emptyList(), "", null, card = "auto") }
            "know" -> return XResult(turn.say, emptyList(), "", null, card = "know")
            "video" -> { val v = FriendApps.videos(turn.query.ifBlank { text }); return XResult(turn.say.ifBlank { if (v.isEmpty()) "I couldn't find a video for that." else "Here you go." }, emptyList(), turn.query, null, card = if (v.isEmpty()) "" else "video", videos = v).also { memorize(text, it) } }
            "message" -> if (turn.text.isNotBlank()) return XResult(turn.say, emptyList(), "", null, card = "message", post = PostDraft(turn.query.trim(), turn.text.trim().take(1000), FriendPost.parseTime(turn.time)))
        }
        val items: List<Meta>
        var open: Meta? = null
        var row = ""
        when (turn.action) {
            "search" -> {
                val q = turn.query.ifBlank { turn.titles.firstOrNull()?.let { toAiTitle(it).name } ?: text }
                items = runCatching { vm.searchNow(q) }.getOrDefault(emptyList()).take(20)
                row = "Results for \"$q\""
            }
            "recommend" -> {
                items = if (turn.titles.isNotEmpty()) runCatching { vm.resolveTitles(turn.titles.map(::toAiTitle)) }.getOrDefault(emptyList())
                else if (turn.query.isNotBlank()) runCatching { vm.searchNow(turn.query) }.getOrDefault(emptyList()).take(20)
                else emptyList()
                row = "Picked for you"
            }
            "play", "open" -> {
                val first = turn.titles.firstOrNull()?.let(::toAiTitle) ?: turn.query.takeIf { it.isNotBlank() }?.let { AiTitle(it) }
                items = if (first != null) runCatching { vm.resolveTitles(listOf(first)) }.getOrDefault(emptyList()) else emptyList()
                open = items.firstOrNull()
                if (open == null && first != null) {
                    // Couldn't pin it down: show search results instead of opening the wrong thing.
                    return XResult(
                        turn.say.ifBlank { "Here's what I found." },
                        runCatching { vm.searchNow(first.name) }.getOrDefault(emptyList()).take(20), "Results for \"${first.name}\"", null,
                    ).also { memorize(text, it) }
                }
                row = open?.name ?: ""
            }
            else -> items = emptyList()
        }
        // 0.9.82: asked for both, films and the songs that fit them: posters plus a card that plays the songs.
        val fit = if (turn.action == "recommend" && turn.songs.isNotBlank()) FriendApps.songs(turn.songs) else emptyList()
        val result = XResult(turn.say.ifBlank { if (items.isNotEmpty()) "Here you go." else "Okay!" }, items, row, open, play = turn.action == "play" && open != null, card = if (fit.isEmpty()) "" else "fit", songs = fit)
        memorize(text, result, turn.titles)
        return result
    }

    // In Surf UI the words come first, then the part for the app: the model keeps to the form it sees here (it answered in raw JSON in 0.9.79).
    private fun turnJson(t: XTurn): String = if (XcSurf.look) t.say + "\n###" + buildJsonObject { put("action", t.action); put("query", t.query); putJsonArray("titles") { t.titles.take(10).forEach { add(it) } } } else buildJsonObject {
        put("say", t.say); put("action", t.action); put("query", t.query)
        putJsonArray("titles") { t.titles.take(10).forEach { add(it) } }
    }.toString()

    private fun memorize(text: String, r: XResult, titles: List<String> = emptyList()) {
        runCatching { vm.aiRemember(AiTurn(text, r.say.take(400), titles.ifEmpty { r.items.take(6).map { it.name } }.take(8), System.currentTimeMillis())) }
    }

    /** No AI key: the app's own offline understanding (moods, genres, "play …", search). */
    private suspend fun offline(text: String, hint: Boolean): XResult {
        val a = runCatching { vm.interpret(text) }.getOrElse { VoiceAnswer("Sorry, something went wrong. Please try again.", "", emptyList()) }
        if (hint) Snack.show("Add a free Groq key in Integrations to chat with X")
        val say = if (hint) "${a.say} Add a free Groq key in Integrations so I can chat properly." else a.say
        memorize(text, XResult(a.say, a.items, a.title, null))
        return XResult(say, a.items, a.title, null)
    }
}
