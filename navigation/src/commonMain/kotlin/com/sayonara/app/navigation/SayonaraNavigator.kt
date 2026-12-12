package com.sayonara.app.navigation

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList

/**
 * Owns the back stack. The UI and web routes both drive this single navigator.
 */
class SayonaraNavigator(start: SayonaraRoute = SayonaraRoute.Connect) {
    val backStack: SnapshotStateList<SayonaraRoute> = mutableStateListOf(start)

    val current: SayonaraRoute
        get() = backStack.lastOrNull() ?: SayonaraRoute.Connect

    fun push(route: SayonaraRoute) {
        if (current == route) return
        backStack.add(route)
    }

    fun pop(): Boolean {
        if (backStack.size <= 1) return false
        backStack.removeAt(backStack.lastIndex)
        return true
    }

    fun replaceRoot(route: SayonaraRoute) {
        backStack.clear()
        backStack.add(route)
    }

    fun replace(route: SayonaraRoute) {
        if (backStack.isEmpty()) {
            backStack.add(route)
        } else {
            backStack[backStack.lastIndex] = route
        }
    }

    fun canGoBack(): Boolean = backStack.size > 1
}
