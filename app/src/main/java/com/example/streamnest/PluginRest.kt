package com.example.streamnest

/**
 * 0.9.39 (phone): a plugin whose site doesn't answer in time, or sends its own check page instead of results, for two
 * titles in a row is left alone for 10 minutes, then 20, 40 and at most 60. "This title isn't here" is a normal answer and
 * never rests a plugin; neither does your own internet being down. One good answer clears it.
 */
object PluginRest {
    const val FIRST_MS = 10 * 60_000L
    const val MAX_MS = 60 * 60_000L
    private class S { var title = ""; var fails = 0; var rests = 0; var until = 0L }
    private val m = HashMap<String, S>()

    @Synchronized fun resting(key: String, now: Long): Boolean = (m[key]?.until ?: 0L) > now

    /** The site failed for [title]. Returns how long it now rests, or 0. */
    @Synchronized fun failed(key: String, title: String, now: Long): Long {
        val s = m.getOrPut(key) { S() }
        if (s.until > now || s.title == title) return 0L   // the same title asked again is one failure
        s.title = title; s.fails++
        if (s.fails < 2) return 0L
        val ms = minOf(MAX_MS, FIRST_MS shl minOf(s.rests, 3))
        s.rests++; s.fails = 1; s.until = now + ms       // after the rest one more failure is enough
        return ms
    }

    @Synchronized fun ok(key: String) { m.remove(key) }
    /** You were in the plugins' own pages (its check page, settings): everything is asked again. */
    @Synchronized fun wakeAll() = m.clear()
}
