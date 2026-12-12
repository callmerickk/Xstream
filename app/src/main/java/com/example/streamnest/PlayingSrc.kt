package com.example.streamnest

// Moved out of Models.kt when the models went to the shared module (@Volatile here is the JVM one).
/** 0.9.69 (from Xstream 0.8.9): the link playing now and where it came from (saved with Continue watching). */
object PlayingSrc { /** players on screen */ @Volatile var open = 0; @Volatile var url: String? = null; @Volatile var source: String? = null; @Volatile var addon: String? = null }
