package com.example.streamnest

/**
 * 0.9.40: the audio language you hear never changes by itself. The quality may drop when the internet is slow, a source may
 * be replaced when it stops, a friend's phone may need another copy in a watch party: always in the same language.
 * Only a choice by hand changes it. Plain rules, no Android in them.
 */
object LangLock {
    enum class Fit { YES, UNKNOWN, NO }

    /**
     * Does a copy whose name lists [names] ("hindi", "english", "multi", "original"…) have the language [lock] ("hi")?
     * UNKNOWN: the name doesn't say (multi audio, no language, "original"): its real tracks decide after opening.
     */
    fun fit(names: List<String>, lock: String?, code: (String) -> String?): Fit {
        if (lock.isNullOrBlank()) return Fit.YES
        val said = names.filter { it != "multi" && it != "original" && it != "unlabelled" }
        return when {
            said.any { (code(it) ?: it.take(2)) == lock } -> Fit.YES
            "multi" in names || said.isEmpty() || "original" in names -> Fit.UNKNOWN
            else -> Fit.NO
        }
    }

    /** After opening: true when every audio track says its language and none is [lock]. */
    fun missing(trackCodes: List<String?>, lock: String?): Boolean =
        !lock.isNullOrBlank() && trackCodes.isNotEmpty() && trackCodes.all { it != null } && trackCodes.none { it == lock }
}
