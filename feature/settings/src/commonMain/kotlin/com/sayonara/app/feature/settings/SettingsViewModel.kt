package com.sayonara.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.CheckReport
import com.sayonara.app.api.LayoutPreset
import com.sayonara.app.api.PlexSettings
import com.sayonara.app.api.SecretKeys
import com.sayonara.app.api.SecretSource
import com.sayonara.app.api.SecretStatus
import com.sayonara.app.api.ServerInfo
import com.sayonara.app.api.ServerSettingsDto
import com.sayonara.app.api.YtDlpStatus
import com.sayonara.app.api.YtDlpUpdateResult
import com.sayonara.app.data.server.ServerRepository
import com.sayonara.app.data.server.SettingsRepository
import com.sayonara.app.data.settings.LocalPreferences
import com.sayonara.app.data.settings.ServerConfig
import com.sayonara.app.domain.SettingsCategory
import com.sayonara.app.domain.ThemePreference
import com.sayonara.app.domain.UserMessage
import com.sayonara.app.layout.LayoutContext
import com.sayonara.app.layout.LayoutPreview
import com.sayonara.app.layout.LayoutTemplate
import com.sayonara.app.layout.LayoutValidationError
import com.sayonara.app.platform.updateRoutePath
import com.sayonara.app.updates.AppUpdateService
import com.sayonara.app.updates.AppUpdateState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val category: SettingsCategory = SettingsCategory.Server,
    val draft: ServerSettingsDto? = null,
    val presets: List<LayoutPreset> = emptyList(),
    val secrets: List<SecretStatus> = emptyList(),
    val ytDlp: YtDlpStatus? = null,
    val serverInfo: ServerInfo? = null,
    val serverUrl: String = "",
    val saving: Boolean = false,
    val error: UserMessage? = null,
    val message: String? = null,
    val spotifyReport: CheckReport? = null,
    val spotifyTesting: Boolean = false,
    val plexReport: CheckReport? = null,
    val plexTesting: Boolean = false,
    val ytDlpUpdating: Boolean = false,
    val templateErrors: List<LayoutValidationError> = emptyList(),
    val previewRows: List<com.sayonara.app.layout.PreviewRow> = emptyList(),
    val theme: ThemePreference = ThemePreference.System,
    val appUpdateState: AppUpdateState = AppUpdateState.Idle,
)

class SettingsViewModel(
    private val settings: SettingsRepository,
    private val server: ServerRepository,
    private val config: ServerConfig,
    private val preferences: LocalPreferences,
    private val updates: AppUpdateService,
    initialCategory: SettingsCategory = SettingsCategory.Server,
) : ViewModel() {
    private val _state = MutableStateFlow(
        SettingsUiState(
            category = initialCategory,
            theme = preferences.theme.value,
            appUpdateState = updates.state.value,
        ),
    )
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            settings.settings.collect { value ->
                if (value != null) {
                    _state.update { it.copy(draft = value) }
                    preview(value.layout.defaultTemplate)
                }
            }
        }
        viewModelScope.launch {
            settings.secrets.collect { secrets -> _state.update { it.copy(secrets = secrets) } }
        }
        viewModelScope.launch {
            settings.ytDlp.collect { status -> _state.update { it.copy(ytDlp = status) } }
        }
        viewModelScope.launch {
            settings.error.collect { error ->
                if (error != null) _state.update { it.copy(error = error) }
            }
        }
        viewModelScope.launch {
            server.info.collect { info -> _state.update { it.copy(serverInfo = info) } }
        }
        viewModelScope.launch {
            updates.state.collect { updateState ->
                _state.update { it.copy(appUpdateState = updateState) }
            }
        }
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(serverUrl = config.serverUrl.value.orEmpty()) }
            try {
                settings.load()
                server.loadInfo()
                _state.update {
                    it.copy(
                        presets = settings.presets.value,
                        secrets = settings.secrets.value,
                        ytDlp = settings.ytDlp.value,
                        serverInfo = server.info.value,
                    )
                }
            } catch (error: Throwable) {
                _state.update { it.copy(error = UserMessage(error.message ?: "Could not load settings.")) }
            }
        }
    }

    fun selectCategory(category: SettingsCategory) {
        _state.update { it.copy(category = category) }
        updateRoutePath("/settings/${category.routeId}")
    }

    fun updateDraft(transform: (ServerSettingsDto) -> ServerSettingsDto) {
        _state.update { state ->
            val draft = state.draft ?: return@update state
            state.copy(draft = transform(draft))
        }
    }

    fun save(message: String = "Saved.") {
        val draft = _state.value.draft ?: return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val saved = settings.save(draft)
            _state.update {
                it.copy(
                    saving = false,
                    draft = saved ?: it.draft,
                    message = if (saved != null) message else null,
                    error = if (saved == null) settings.error.value else null,
                )
            }
        }
    }

    fun setDefaultTemplate(template: String) {
        updateDraft { it.copy(layout = it.layout.copy(defaultTemplate = template)) }
        preview(template)
    }

    fun setCustomPresets(presets: List<LayoutPreset>) {
        updateDraft { it.copy(layout = it.layout.copy(customPresets = presets)) }
    }

    fun setQuality(quality: AudioQuality) {
        updateDraft { it.copy(downloads = it.downloads.copy(defaultQuality = quality)) }
    }

    fun setConcurrency(value: Int) {
        updateDraft { it.copy(downloads = it.downloads.copy(concurrency = value.coerceIn(1, 4))) }
    }

    fun setPoliteMode(value: Boolean) {
        updateDraft { it.copy(downloads = it.downloads.copy(politeMode = value)) }
    }

    fun setSearchResults(value: Int) {
        updateDraft { it.copy(matching = it.matching.copy(searchResults = value.coerceIn(1, 25))) }
    }

    fun setMinScore(value: Int) {
        updateDraft { it.copy(matching = it.matching.copy(minScore = value.coerceIn(0, 200))) }
    }

    fun updatePlex(transform: (PlexSettings) -> PlexSettings) {
        updateDraft { it.copy(plex = transform(it.plex)) }
    }

    fun setAutoUpdate(value: Boolean) {
        updateDraft { it.copy(ytDlp = it.ytDlp.copy(autoUpdate = value)) }
    }

    fun setSecret(key: String, value: String) {
        viewModelScope.launch {
            if (settings.setSecret(key, value)) {
                _state.update { it.copy(message = "Credential saved.", error = null) }
            } else {
                _state.update { it.copy(error = settings.error.value) }
            }
        }
    }

    fun clearSecret(key: String) {
        viewModelScope.launch {
            if (settings.clearSecret(key)) {
                _state.update { it.copy(message = "Credential cleared.", error = null) }
            } else {
                _state.update { it.copy(error = settings.error.value) }
            }
        }
    }

    fun uploadCookies(text: String) {
        viewModelScope.launch {
            if (settings.uploadCookies(text)) {
                _state.update { it.copy(message = "Cookies saved.", error = null) }
            } else {
                _state.update { it.copy(error = settings.error.value) }
            }
        }
    }

    fun testSpotify() {
        if (_state.value.spotifyTesting) return
        viewModelScope.launch {
            _state.update { it.copy(spotifyTesting = true, spotifyReport = null) }
            val report = settings.testSpotify()
            _state.update { it.copy(spotifyTesting = false, spotifyReport = report) }
        }
    }

    fun testPlex() {
        if (_state.value.plexTesting) return
        viewModelScope.launch {
            _state.update { it.copy(plexTesting = true, plexReport = null) }
            val report = settings.testPlex()
            _state.update { it.copy(plexTesting = false, plexReport = report) }
        }
    }

    fun updateYtDlp() {
        if (_state.value.ytDlpUpdating || _state.value.ytDlp?.updating == true) return
        _state.update { it.copy(ytDlpUpdating = true, error = null, message = null) }
        viewModelScope.launch {
            try {
                val updated = settings.updateYtDlp(force = true)
                if (updated != null) {
                    try {
                        server.loadInfo()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Keep the updated yt-dlp status even if refreshing server info fails.
                    }
                    val message = when (val result = updated.lastResult) {
                        is YtDlpUpdateResult.Updated -> "Updated yt-dlp to ${result.to}."
                        YtDlpUpdateResult.UpToDate -> "yt-dlp is already up to date."
                        is YtDlpUpdateResult.Failed, null -> null
                    }
                    _state.update {
                        it.copy(
                            ytDlp = updated,
                            serverInfo = server.info.value,
                            message = message,
                            error = null,
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            ytDlp = settings.ytDlp.value,
                            error = settings.error.value ?: UserMessage("Could not update yt-dlp."),
                        )
                    }
                }
            } finally {
                _state.update { it.copy(ytDlpUpdating = false) }
            }
        }
    }

    fun setTheme(theme: ThemePreference) {
        _state.update { it.copy(theme = theme) }
        viewModelScope.launch { preferences.setTheme(theme) }
    }

    fun replaceToken(token: String) {
        viewModelScope.launch {
            if (token.isBlank()) return@launch
            runCatching { config.replaceToken(token) }
                .onSuccess { _state.update { it.copy(message = "Token replaced.") } }
                .onFailure { _state.update { it.copy(error = UserMessage(it.message ?: "Could not save the token.")) } }
        }
    }

    fun disconnect(onDisconnected: () -> Unit) {
        viewModelScope.launch {
            server.disconnect()
            onDisconnected()
        }
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            updates.checkForUpdates()
        }
    }

    fun installAvailableUpdate() {
        viewModelScope.launch {
            updates.installAvailableUpdate { statusMessage ->
                _state.update { it.copy(message = statusMessage) }
            }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private fun preview(template: String) {
        val errors = LayoutTemplate.validate(template)
        val rows = if (errors.isEmpty()) LayoutPreview.rows(template) else emptyList()
        _state.update { it.copy(templateErrors = errors, previewRows = rows) }
    }

    fun secretStatus(key: String): SecretStatus? = _state.value.secrets.firstOrNull { it.key == key }
}

val SecretStatus.description: String
    get() = when (source) {
        SecretSource.Env -> "Set by the environment (read-only)"
        SecretSource.App -> "Set in the app"
        SecretSource.None -> "Not set"
    }

val CredentialKeys = listOf(
    SecretKeys.SpotifyClientId,
    SecretKeys.SpotifyClientSecret,
    SecretKeys.PlexUrl,
    SecretKeys.PlexToken,
    SecretKeys.YoutubeCookies,
)
