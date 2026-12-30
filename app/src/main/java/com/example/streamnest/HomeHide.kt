package com.example.streamnest

/**
 * 0.9.78: which Home sections are turned off (Settings › Layout › Home Layout), in one place.
 *
 * Rows: "rowsHidden" keeps each row's title and, since 0.9.78, also "src=<a short fingerprint of its catalogue link>" (never the link: it may hold a private key), so a row whose add-on renames
 * it (or a published row whose name changed) stays off. Published (pinned) rows follow the switch too.
 * Sections: big cards (showHero), continue watching (cwShow), picks for you (showRecs), collections (showCollections),
 * service rows (svcRows: "Top on Netflix …"); the taste rows ("Anime for you", "K-Drama for you") are rows in rowsHidden.
 */
object HomeHide {
    const val ROWS = "rowsHidden"
    /** On/off switches of Home, "yes"/"no" (svcRows: "off" = off). Nothing published or synced turns one back on. */
    val SWITCHES = listOf("showHero", "cwShow", "showRecs", "showCollections", "svcRows")
    /** Every Home on/off setting: kept on this phone when a profile's settings arrive from another device. */
    val KEYS = setOf(ROWS) + SWITCHES

    fun set(value: String?): Set<String> = value.orEmpty().split("|").filter { it.isNotBlank() }.toSet()
    private fun srcKey(src: String) = "src=" + java.security.MessageDigest.getInstance("SHA-256").digest(src.toByteArray()).take(6).joinToString("") { "%02x".format(it) }

    fun hidden(sh: Shelf, h: Set<String>): Boolean = sh.title in h || (sh.src != null && srcKey(sh.src) in h)

    /** rowsHidden after turning [sh] on or off. */
    fun toggled(sh: Shelf, h: Set<String>, on: Boolean): String {
        val m = h.toMutableSet()
        val ks = listOfNotNull(sh.title, sh.src?.let { srcKey(it) })
        if (on) m.removeAll(ks.toSet()) else m.addAll(ks)
        return m.joinToString("|")
    }

    /** A switch's value means "off". */
    fun isOff(key: String, v: String?): Boolean = if (key == "svcRows") v?.trim()?.lowercase() == "off" else v != null && !isOn(v)

    /**
     * A published (Developer's Corner) value for one Home setting, without turning anything on that this profile
     * turned off: rows hidden here stay hidden (both lists together); a switch that is off here stays off.
     * [last]: what the previous publish put here. That part isn't the profile's own choice, so a section published as off
     * can be published as on again.
     */
    fun merged(key: String, mine: String?, published: String, last: String?): String = when {
        key == ROWS -> (set(mine) - set(last) + set(published)).joinToString("|")
        key in SWITCHES && isOff(key, mine) && mine != last -> mine!!
        else -> published
    }
}
