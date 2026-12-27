package com.example.streamnest.xconnect

/**
 * The private space's 6-digit code, by the owner's own rule: the exact code opens the real space; a wrong code with at least one
 * digit in its right place opens an empty one; no digit right at all = "Wrong passcode".
 */
object XcCode {
    enum class Result { Real, Empty, Wrong }
    const val LENGTH = 6
    fun check(code: String, typed: String): Result = when {
        typed.length != code.length || code.isEmpty() -> Result.Wrong
        typed == code -> Result.Real
        typed.indices.any { typed[it] == code[it] } -> Result.Empty
        else -> Result.Wrong
    }
    /** The pause after the [bad]th wrong try in a row (both kinds count): every 5th, 30 s, then double, one hour at most. */
    fun pauseMs(bad: Int): Long = if (bad < 5 || bad % 5 != 0) 0L else (30_000L shl (bad / 5 - 1).coerceAtMost(7)).coerceAtMost(3_600_000L)
}
