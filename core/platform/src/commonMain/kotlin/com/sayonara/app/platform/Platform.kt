package com.sayonara.app.platform

import io.ktor.client.engine.HttpClientEngine

expect fun platformHttpClientEngine(): HttpClientEngine

expect fun isWebPlatform(): Boolean

/** The page origin on web, empty elsewhere. */
expect fun pageOrigin(): String

expect fun currentTimeMs(): Long

expect class PlatformStorage() {
    suspend fun readText(name: String): String?
    suspend fun writeText(name: String, value: String)
    suspend fun delete(name: String)
    fun appDataDirectory(): String?
}

object PlatformKeys {
    const val ServerUrl = "server-url"
    const val Theme = "theme"
    const val LastTemplate = "last-template"
    const val DownloadImmediately = "download-immediately"
}

data class PickedFile(val name: String, val bytes: ByteArray)

expect suspend fun pickFile(): PickedFile?

expect suspend fun readClipboardText(): String?

/**
 * Whether the clipboard may be read unprompted. iOS shows a paste-permission prompt and
 * Android shows a clipboard preview, so both read only from an explicit paste action.
 */
expect fun readsClipboardAutomatically(): Boolean

/** Browser deep-link helpers. Desktop, Android and iOS return null / no-op. */
expect fun initialRoutePath(): String?

expect fun updateRoutePath(path: String)

expect fun openExternalUrl(url: String)

expect fun isDebugBuild(): Boolean
