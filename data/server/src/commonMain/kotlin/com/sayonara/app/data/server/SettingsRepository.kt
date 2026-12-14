package com.sayonara.app.data.server

import com.sayonara.app.api.CheckReport
import com.sayonara.app.api.LayoutPreview
import com.sayonara.app.api.LayoutPreviewRequest
import com.sayonara.app.api.LayoutPreset
import com.sayonara.app.api.SecretStatus
import com.sayonara.app.api.ServerSettingsDto
import com.sayonara.app.api.YtDlpStatus
import com.sayonara.app.domain.UserMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(private val api: SayonaraApi) {
    private val _settings = MutableStateFlow<ServerSettingsDto?>(null)
    val settings: StateFlow<ServerSettingsDto?> = _settings.asStateFlow()

    private val _secrets = MutableStateFlow<List<SecretStatus>>(emptyList())
    val secrets: StateFlow<List<SecretStatus>> = _secrets.asStateFlow()

    private val _presets = MutableStateFlow<List<LayoutPreset>>(emptyList())
    val presets: StateFlow<List<LayoutPreset>> = _presets.asStateFlow()

    private val _ytDlp = MutableStateFlow<YtDlpStatus?>(null)
    val ytDlp: StateFlow<YtDlpStatus?> = _ytDlp.asStateFlow()

    private val _error = MutableStateFlow<UserMessage?>(null)
    val error: StateFlow<UserMessage?> = _error.asStateFlow()

    private var etag: String? = null

    suspend fun load() {
        val (settings, tag) = api.getSettings()
        _settings.value = settings
        etag = tag
        _secrets.value = runCatching { api.secrets() }.getOrDefault(emptyList())
        _presets.value = runCatching { api.layoutPresets() }.getOrDefault(emptyList())
        _ytDlp.value = runCatching { api.ytDlpStatus() }.getOrNull()
    }

    suspend fun loadSecrets() {
        _secrets.value = api.secrets()
    }

    suspend fun save(settings: ServerSettingsDto): ServerSettingsDto? {
        val previous = _settings.value
        _settings.value = settings
        return try {
            val saved = api.updateSettings(settings, etag)
            _settings.value = saved
            api.getSettings().second?.let { etag = it }
            _error.value = null
            saved
        } catch (error: SayonaraApiException) {
            _settings.value = previous
            _error.value = UserMessage(error.error.message, error.error.details["hint"])
            null
        }
    }

    suspend fun setSecret(key: String, value: String): Boolean = try {
        val status = api.setSecret(key, value)
        _secrets.value = _secrets.value.map { if (it.key == key) status else it }
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        _error.value = secretError(error)
        false
    }

    suspend fun clearSecret(key: String): Boolean = try {
        val status = api.clearSecret(key)
        _secrets.value = _secrets.value.map { if (it.key == key) status else it }
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        _error.value = secretError(error)
        false
    }

    suspend fun uploadCookies(text: String): Boolean = try {
        val status = api.uploadCookies(text)
        _secrets.value = _secrets.value.map {
            if (it.key == com.sayonara.app.api.SecretKeys.YoutubeCookies) status else it
        }
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        _error.value = secretError(error)
        false
    }

    private fun secretError(error: Exception): UserMessage = when (error) {
        is SayonaraApiException -> UserMessage(error.error.message, error.error.details["hint"])
        else -> UserMessage(error.message ?: "Could not update the credential.")
    }

    suspend fun testSpotify(): CheckReport = runCatching { api.spotifyTest() }
        .getOrElse { CheckReport(false, emptyList()) }

    suspend fun testPlex(): CheckReport = runCatching { api.plexTest() }
        .getOrElse { CheckReport(false, emptyList()) }

    suspend fun preview(template: String, jobId: String? = null): LayoutPreview =
        api.layoutPreview(LayoutPreviewRequest(template, jobId))

    suspend fun updateYtDlp(force: Boolean = false): YtDlpStatus? = try {
        api.updateYtDlp(force).also { _ytDlp.value = it }
    } catch (error: SayonaraApiException) {
        _error.value = UserMessage(error.error.message)
        null
    }

    suspend fun refreshYtDlp() {
        _ytDlp.value = runCatching { api.ytDlpStatus() }.getOrNull()
    }

    fun clearError() {
        _error.value = null
    }
}
