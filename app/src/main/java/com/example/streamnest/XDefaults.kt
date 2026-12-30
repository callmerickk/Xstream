package com.example.streamnest

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * StreamX: defaults the developer publishes for everyone from Developer's Corner (shared/devDefaults in the cloud, readable
 * by signed-in users only): the API keys (AI, TMDB, MDBList, GIPHY, Trakt), the AI's logo and its voice. Every phone
 * applies them when a profile opens, so nobody has to get their own keys.
 */
object DevDefaults {
    private fun textKeys(): List<String> = listOf("aiOn", "aiProvider", "aiLogoUrl", "tmdbKey", "mdbKey", "giphyKey", "traktClientId", "codeNames", "homeRows", "tagRules", "rowNames", "rowStyles", "liveVoice_June", "liveVoice_Aiden", "liveModel", "aiName", "aiNameStyle", "appNameStyle", "dns", "autoPlayMode", "autoRegex") +
        AiProviders.flatMap { listOf("aiKey_${it.id}", "aiModel_${it.id}") }
    private val storeKeys = listOf("aiVoice", "aiVoiceEn", "aiVoiceHi", "aiVoiceRate", "aiVoiceOut")
    /**
     * Every setting of the app as the developer has it (look, Home, player, subtitles, Quick Play, sources, filters…),
     * published with "Publish everything" and put on every other account once per publish, replacing what they had.
     * Not included: personal things (18+, profile memory, likes, AI chats and faces, sign-in and first-run state).
     * 0.9.78: nor "appName" (each app keeps its own name; an old published "StreamX" is dropped by AppViewModel).
     */
    private val settingKeys = listOf(
        "accent", "accent2", "addonPosters", "addonsOff", "addonsPinned", "amoled", "askVote", "autoOnlineSubs", "autoProfileSecs",
        "autoQuality", "autoSkipIntro", "autoSlide", "avLayout", "background", "badgePack", "btnColor", "btnText", "cardCorner", "cardTrailers",
        "colHidden", "colOrder", "customThemes", "cwShow", "cwStyle", "deckBorder", "deckTint", "detailCast", "detailMore", "detailRatings",
        "eliteWifiStrict", "extExclude", "extOn", "fastStart", "fusionBadges", "gestMidWidth", "hideDead", "hideLabels", "landscapePosters",
        "navBar", "navStyle", "nextThreshold", "notifyOn", "parallelDl", "pauseInfo", "picMatch", "picPref", "playerChoice", "playerEngine",
        "posterCorner", "posterPattern", "posterWidth", "qpUrl", "qsAddons", "qsHideDupes", "qsLangs", "qsOn", "qsPreload", "qsQuality",
        "qsUpgrade", "recsAfterCw", "reuseLastLink", "rowsHidden", "rowsOrder", "showAddonName", "showAdvisory", "showCollections", "showHero",
        "showRecs", "shuffleRows", "svcRows", "skipIntro", "slideSeconds", "splash", "srcAutoManage", "srcMode", "startBright", "startBrightLevel",
        "startBrightMode", "startVol", "startVolLevel", "startVolMode", "subAutoSync", "subBg", "subBold", "subColor", "subFollow", "subLangs",
        "subNetflix", "subOutline", "subOutlineColor", "subSize", "testedOnly", "theme", "userRegexIn", "userRegexOut",
    )

    /**
     * 0.9.78: the Home layout and look that also go to phones that are NOT signed in, as a public copy (field
     * "homePublic" of the shared appLook, which every phone reads without signing in). Never any key or sign-in data.
     */
    private val publicKeys = listOf("homeRows", "rowNames", "rowStyles", "rowsOrder") + HomeHide.KEYS

    /**
     * A published row whose link carries a private key or a personal setup (an add-on's own config in the link, a key
     * or token in it) stays out of the public copy.
     */
    fun privateLink(url: String): Boolean {
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return true
        if (u.scheme != "https" && u.scheme != "http") return true
        if (!u.rawUserInfo.isNullOrEmpty()) return true
        val keyWords = Regex("(?i)(key|token|auth|pass|secret|uid|user|session|debrid|premiumize|torbox)")
        if (u.rawQuery?.split("&")?.any { keyWords.containsMatchIn(it.substringBefore("=")) } == true) return true
        val raw = url.lowercase()
        if ("%7b" in raw || "{" in raw || "eyj" in raw || keyWords.containsMatchIn(u.rawPath.orEmpty().substringBefore("/catalog/"))) return true
        // A long opaque part of the add-on's address (an encoded or encrypted setup, a key) before /catalog/.
        val base = u.rawPath.orEmpty().substringBefore("/catalog/").split("/").filter { it.isNotBlank() }
        return base.any { seg -> seg.length >= 24 && seg.count { it.isLetterOrDigit() } >= seg.length * 0.8 && seg.any { it.isDigit() } }
    }

    /** The public copy of this phone's Home layout and look, and the published rows left out of it (by name). */
    private fun publicCopy(vm: AppViewModel): Pair<String, List<String>> {
        val texts = vm.texts.value
        val left = ArrayList<String>()
        val body = buildJsonObject {
            publicKeys.forEach { k ->
                var v = texts[k] ?: return@forEach
                if (k == "homeRows") {
                    val rows = runCatching { Api.json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(PushedRow.serializer()), v) }.getOrNull() ?: return@forEach
                    val (bad, ok) = rows.partition { privateLink(it.src) }
                    left += bad.map { rowName(it.title) ?: it.title }
                    v = Api.json.encodeToString(kotlinx.serialization.builtins.ListSerializer(PushedRow.serializer()), ok)
                }
                put("a_$k", v)
            }
            put("at", System.currentTimeMillis())
        }
        return body.toString() to left
    }

    /**
     * Publishes what this phone has now (only the owner's account may write): everything for signed-in people, and
     * (0.9.78) the Home layout and look for signed-out people too. Null = both done with nothing left out; otherwise
     * the result in words (what was published for whom, which rows were left out, or why not).
     */
    suspend fun publish(vm: AppViewModel): String? = withContext(Dispatchers.IO) {
        val t = Cloud.token() ?: return@withContext "Sign in first."
        val texts = vm.texts.value
        val body = buildJsonObject {
            textKeys().forEach { k -> texts[k]?.let { put("t_$k", it) } }
            storeKeys.forEach { k -> vm.store(k)?.let { put("s_$k", it) } }
            settingKeys.forEach { k -> texts[k]?.let { put("a_$k", it) } }
            put("at", System.currentTimeMillis())
        }
        val signedIn = runCatching {
            Api.http.newCall(Request.Builder().url(XNs.url("devDefaults", t))
                .put(body.toString().toRequestBody("application/json".toMediaType())).build()).execute().use { r ->
                if (r.isSuccessful) null else if (r.code == 401 || r.code == 403) "Not allowed: add the Firebase rule for shared/devDefaults (write: owner only, read: signed-in)." else "HTTP ${r.code}"
            }
        }.getOrElse { "Couldn't reach the cloud." }
        if (signedIn != null) return@withContext "Not published: $signedIn"
        // 0.9.78: the public copy for signed-out phones (only Home's layout and look, never keys).
        val (pub, left) = publicCopy(vm)
        val signedOut = AppLook.publishHome(pub)
        val leftLine = if (left.isEmpty()) "" else " Left out for signed-out people (their link holds a private key or setup): ${left.joinToString(", ")}."
        when {
            signedOut != null -> "Published for signed-in people. Not for signed-out people: $signedOut"
            left.isNotEmpty() -> "Published for signed-in and signed-out people.$leftLine"
            else -> null
        }
    }

    /**
     * 0.9.78: a phone that is not signed in gets the public Home copy (AppLook.homePublic), on every profile except
     * Kids, once per publish; what a profile turned off stays off (HomeHide.merged). Signed-in phones use [sync].
     */
    private suspend fun syncPublic(vm: AppViewModel) {
        if (BuildConfig.IS_TV || Public.dev || Cloud.user.value != null || vm.current.value?.kids == true) return
        val o = runCatching { Api.json.parseToJsonElement(AppLook.homePublic.value ?: return) as? JsonObject }.getOrNull() ?: return
        val at = runCatching { o["at"]?.jsonPrimitive?.contentOrNull?.toLong() }.getOrNull() ?: return
        if (at <= (vm.store("homePublicAt")?.toLongOrNull() ?: 0L)) return
        var n = 0; var rows = false
        withContext(Dispatchers.Main) {
            o.forEach { (k, v) ->
                if (!k.startsWith("a_")) return@forEach
                val key = k.removePrefix("a_"); if (key !in publicKeys) return@forEach
                val value = runCatching { v.jsonPrimitive.contentOrNull }.getOrNull() ?: return@forEach
                val v2 = homeValue(vm, key, value)
                if (vm.texts.value[key] != v2) { vm.setText(key, v2); n++; if (key == "homeRows") rows = true }
            }
            vm.storePut("homePublicAt", at.toString())
            if (rows) vm.refresh()
        }
        ActLog.add("APP", "published Home (signed out) applied: $n changed")
    }

    /** A published value as this profile takes it; for Home's on/off settings the published one is remembered. */
    private fun homeValue(vm: AppViewModel, key: String, value: String): String {
        if (key !in HomeHide.KEYS) return value
        val v = HomeHide.merged(key, vm.texts.value[key], value, vm.store("pubHome_$key"))
        vm.storePut("pubHome_$key", value)
        return v
    }

    /** Applies the published defaults on this phone (keys that changed only). */
    suspend fun sync(vm: AppViewModel) {
        val t = Cloud.token() ?: return syncPublic(vm)
        val o = withContext(Dispatchers.IO) {
            runCatching { Api.json.parseToJsonElement(XNs.read("devDefaults", t)!!) as? JsonObject }.getOrNull()
        } ?: return
        val changed = ArrayList<String>()
        // All settings: put on this profile once per publish, replacing its own (the developer's phone is left alone).
        val at = runCatching { o["at"]?.jsonPrimitive?.contentOrNull?.toLong() }.getOrNull() ?: 0L
        val allOnce = !Public.dev && o.keys.any { it.startsWith("a_") } && at > (vm.store("devSettingsAt")?.toLongOrNull() ?: 0L)
        withContext(Dispatchers.Main) {
            if (allOnce) {
                var n = 0
                o.forEach { (k, v) ->
                    if (!k.startsWith("a_")) return@forEach
                    val key = k.removePrefix("a_"); val value = runCatching { v.jsonPrimitive.contentOrNull }.getOrNull() ?: return@forEach
                    // 0.9.78: Home's on/off settings never turn on what this profile turned off (HomeHide.merged).
                    val v2 = homeValue(vm, key, value)
                    if (vm.texts.value[key] != v2) { vm.setText(key, v2); n++ }
                    vm.storePut("ownKey_$key", null)
                }
                vm.storePut("devSettingsAt", at.toString())
                ActLog.add("APP", "published settings applied: $n changed")
            }
            o.forEach { (k, v) ->
                val value = runCatching { v.jsonPrimitive.contentOrNull }.getOrNull() ?: return@forEach
                when {
                    // The developer's filters are the base; the user's own filter changes stay on top (never replaced).
                    k == "t_tagRules" -> if (vm.texts.value["devTagRules"] != value) { vm.setText("devTagRules", value); changed += "devTagRules" }
                    // The developer's DNS: for everyone who hasn't picked one themselves.
                    k == "t_dns" -> if (vm.store("ownKey_dns") != "1" && vm.texts.value["dns"] != value) { vm.setDns(value, byUser = false); changed += "dns" }
                    k.startsWith("t_") -> { val key = k.removePrefix("t_")
                        val own = vm.store("ownKey_$key") == "1" && !vm.texts.value[key].isNullOrBlank()
                        if (!own && vm.texts.value[key] != value) { vm.setText(key, value); changed += key } }
                    k.startsWith("a_") -> {}
                    k.startsWith("s_") -> { val key = k.removePrefix("s_"); if (vm.store(key) != value) { vm.storePut(key, value); changed += key } }
                }
            }
        }
        if (changed.isNotEmpty()) ActLog.add("APP", "published defaults applied: ${changed.size} setting(s)")
    }
}
