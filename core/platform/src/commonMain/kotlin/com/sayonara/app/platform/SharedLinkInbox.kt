package com.sayonara.app.platform

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Incoming shared text from the OS (Android ACTION_SEND, iOS Share Extension via the App
 * Group). Desktop and web never publish.
 */
object SharedLinkInbox {
    private val _links = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 8)
    val links: SharedFlow<String> = _links.asSharedFlow()

    fun publish(text: String) {
        val value = text.trim()
        if (value.isNotEmpty()) _links.tryEmit(value)
    }
}
