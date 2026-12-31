package com.example.streamnest

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 0.9.82: Aiden comes out of his window when you can't choose. */
internal object Genie {
    private val isOpen = MutableStateFlow(false)
    private val knocking = MutableStateFlow(false)
    /** He is out of the window (the window itself is empty then). */
    val open: StateFlow<Boolean> = isOpen.asStateFlow()
    /** He knocks on the glass from inside: a tap calls him out. */
    val knock: StateFlow<Boolean> = knocking.asStateFlow()

    /** Call him out now. */
    fun come() { knocking.value = false; isOpen.value = true }
    /** He goes back into the window. */
    fun back() { isOpen.value = false }
}
