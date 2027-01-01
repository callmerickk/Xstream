package com.lagradost.cloudstream3.utils

import android.content.Context

// Small stand-ins (our own code) for names CineStream and StreamPlay ask for when they load. Xstream has no CloudStream
// home page, accounts or watch lists, so nothing listens to these events and the lists are always empty.

class Event<T> {
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<(T) -> Unit>()
    val size: Int get() = listeners.size
    operator fun plusAssign(callback: (T) -> Unit) { listeners.add(callback) }
    operator fun minusAssign(callback: (T) -> Unit) { listeners.remove(callback) }
    operator fun invoke(value: T) { listeners.forEach { l -> runCatching { l(value) } } }
}

/** A text an app screen shows. */
open class UiText(private val value: String = "") {
    fun asString(context: Context): String = value
    override fun toString(): String = value
}

/** The provider list as newer plugins know it. */
open class AtomicMutableList<T> : java.util.concurrent.CopyOnWriteArrayList<T>()
