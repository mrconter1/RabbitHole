package com.rabbithole.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember

data class ForwardEntry(val lang: String, val title: String, val fromId: String?)

/** Tracks a forward stack so the article top-bar Forward button works after Back. */
class BrowseHistory {
    private val forward = mutableStateListOf<ForwardEntry>()

    val canForward: Boolean get() = forward.isNotEmpty()

    /** A fresh forward navigation invalidates any forward history. */
    fun onForwardNavigation() = forward.clear()

    fun pushOnBack(entry: ForwardEntry) = forward.add(entry)

    fun popForward(): ForwardEntry? =
        if (forward.isEmpty()) null else forward.removeAt(forward.size - 1)
}

@Composable
fun rememberBrowseHistory(): BrowseHistory = remember { BrowseHistory() }
