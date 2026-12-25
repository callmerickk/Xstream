package com.example.streamnest

fun timeLeft(positionMs: Long, durationMs: Long): String {
    if (durationMs <= 0L || positionMs >= durationMs) return ""
    val totalMinutes = (durationMs - positionMs.coerceAtLeast(0L)) / 60_000L
    if (totalMinutes < 1L) return "Less than 1m left"
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (hours == 0L) "${minutes}m left" else "${hours}h ${minutes}m left"
}
