package com.example.streamnest

/** 0.9.49: how large a call's picture is sent, by what the line can carry. Going down is at once; going up needs clearly more
 *  than the step asks for, so it doesn't swing between two sizes. Plain rules, checked without a phone. */
object CallSteps {
    class Step(val scale: Double, val fps: Int, val max: Int, val need: Long)
    private val all = listOf(
        Step(1.0, 30, 2_500_000, 700_000),   // 720p
        Step(1.5, 30, 1_200_000, 380_000),   // 480p
        Step(2.0, 24, 600_000, 200_000),     // 360p
        Step(3.0, 20, 300_000, 100_000),     // 240p
        Step(4.0, 15, 150_000, 0),           // 180p
    )
    val last = all.size - 1
    fun of(i: Int) = all[i.coerceIn(0, last)]
    fun step(can: Long, now: Int): Int {
        val fit = all.indexOfFirst { can >= it.need }
        if (fit >= now) return fit
        // Up: 30 % above what the next larger step needs.
        return if (can >= all[now - 1].need * 13 / 10) now - 1 else now
    }
}
