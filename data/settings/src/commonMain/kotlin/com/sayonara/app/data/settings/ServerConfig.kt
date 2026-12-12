package com.sayonara.app.data.settings

import com.sayonara.app.platform.PlatformKeys
import com.sayonara.app.platform.PlatformStorage
import com.sayonara.app.platform.SecureCredentialStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The only state a client persists: the server URL and the API token in secure storage.
 */
class ServerConfig(
    private val storage: PlatformStorage,
    private val secure: SecureCredentialStore,
) {
    private val _serverUrl = MutableStateFlow<String?>(null)
    val serverUrl: StateFlow<String?> = _serverUrl.asStateFlow()

    private val _token = MutableStateFlow<String?>(null)
    val token: StateFlow<String?> = _token.asStateFlow()

    suspend fun load() {
        _serverUrl.value = storage.readText(PlatformKeys.ServerUrl)?.takeIf { it.isNotBlank() }
        _token.value = securedReadToken()
    }

    suspend fun save(serverUrl: String, token: String?) {
        val normalized = normalizeServerUrl(serverUrl)
        storage.writeText(PlatformKeys.ServerUrl, normalized)
        _serverUrl.value = normalized
        if (!token.isNullOrBlank()) {
            secure.writeToken(token.trim())
            _token.value = token.trim()
        }
    }

    suspend fun replaceToken(token: String) {
        secure.writeToken(token.trim())
        _token.value = token.trim()
    }

    suspend fun disconnect() {
        storage.delete(PlatformKeys.ServerUrl)
        secure.clearToken()
        _serverUrl.value = null
        _token.value = null
    }

    val isConnected: Boolean
        get() = !_serverUrl.value.isNullOrBlank() && !_token.value.isNullOrBlank()

    private suspend fun securedReadToken(): String? =
        runCatching { secure.readToken() }.getOrNull()?.takeIf { it.isNotBlank() }

    companion object {
        fun normalizeServerUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return trimmed
            return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                "http://$trimmed"
            }
        }
    }
}

class LocalPreferences(private val storage: PlatformStorage) {
    val theme = MutableStateFlow(com.sayonara.app.domain.ThemePreference.System)
    val lastTemplate = MutableStateFlow<String?>(null)
    val downloadImmediately = MutableStateFlow(false)

    suspend fun load() {
        theme.value = storage.readText(PlatformKeys.Theme)
            ?.let { runCatching { com.sayonara.app.domain.ThemePreference.valueOf(it) }.getOrNull() }
            ?: com.sayonara.app.domain.ThemePreference.System
        lastTemplate.value = storage.readText(PlatformKeys.LastTemplate)?.takeIf { it.isNotBlank() }
        downloadImmediately.value = storage.readText(PlatformKeys.DownloadImmediately) == "true"
    }

    suspend fun setTheme(value: com.sayonara.app.domain.ThemePreference) {
        theme.value = value
        storage.writeText(PlatformKeys.Theme, value.name)
    }

    suspend fun setLastTemplate(template: String) {
        lastTemplate.value = template
        storage.writeText(PlatformKeys.LastTemplate, template)
    }

    suspend fun setDownloadImmediately(value: Boolean) {
        downloadImmediately.value = value
        storage.writeText(PlatformKeys.DownloadImmediately, value.toString())
    }
}
