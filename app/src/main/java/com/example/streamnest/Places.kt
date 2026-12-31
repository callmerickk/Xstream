package com.example.streamnest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder

/**
 * 0.9.81: Back returns to the exact place. A page of a stack keeps what it saved (scroll places, the picked tab, an
 * open section) while other pages are open above it. A page that was closed forgets it, so it opens at its top the next
 * time. [open] says whether this page is still in its stack when it leaves the screen.
 */
@Composable
internal fun PageKeep(holder: SaveableStateHolder, key: String, open: () -> Boolean, content: @Composable () -> Unit) {
    val me = remember { key }
    DisposableEffect(me) { onDispose { if (!open()) holder.removeState(me) } }
    holder.SaveableStateProvider(me, content)
}
