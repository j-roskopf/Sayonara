package com.sayonara.app.feature.newjob

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.DuplicateStatus
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.LayoutPreset
import com.sayonara.app.api.ParseError
import com.sayonara.app.api.SourceInput
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceParser
import com.sayonara.app.api.SourceRef
import com.sayonara.app.api.StartJobRequest
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.data.server.JobsRepository
import com.sayonara.app.data.server.SettingsRepository
import com.sayonara.app.data.settings.LocalPreferences
import com.sayonara.app.domain.UserMessage
import com.sayonara.app.layout.LayoutContext
import com.sayonara.app.layout.LayoutPreview
import com.sayonara.app.layout.LayoutTemplate
import com.sayonara.app.layout.LayoutValidationError
import com.sayonara.app.platform.PickedFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NewJobUiState(
    val input: String = "",
    val sourceRef: SourceRef? = null,
    val parseError: ParseError.Unsupported? = null,
    val resolving: Boolean = false,
    val uploadingCsv: Boolean = false,
    val draft: JobDto? = null,
    val selectedIds: Set<String> = emptySet(),
    val template: String = "{artist}/{album}/{title}",
    val quality: AudioQuality = AudioQuality.V0,
    val forceRedownload: Boolean = false,
    val downloadImmediately: Boolean = false,
    val presets: List<LayoutPreset> = emptyList(),
    val templateErrors: List<LayoutValidationError> = emptyList(),
    val previewRows: List<LayoutPreviewRow> = emptyList(),
    val error: UserMessage? = null,
    val clipboardSuggestion: String? = null,
    val busy: Boolean = false,
)

data class LayoutPreviewRow(val label: String, val path: String)

class NewJobViewModel(
    private val jobs: JobsRepository,
    private val settings: SettingsRepository,
    private val preferences: LocalPreferences,
) : ViewModel() {
    private val _state = MutableStateFlow(
        NewJobUiState(downloadImmediately = preferences.downloadImmediately.value),
    )
    val state: StateFlow<NewJobUiState> = _state.asStateFlow()

    fun load() {
        viewModelScope.launch {
            if (settings.settings.value == null) {
                runCatching { settings.load() }
            }
            val current = settings.settings.value
            val template = preferences.lastTemplate.value
                ?: current?.layout?.defaultTemplate
                ?: "{artist}/{album}/{title}"
            _state.update {
                it.copy(
                    template = template,
                    quality = current?.downloads?.defaultQuality ?: it.quality,
                    presets = buildPresets(current?.layout?.customPresets.orEmpty()),
                )
            }
            validation(_state.value.template)
        }
    }

    fun setInput(value: String) {
        val parsed = if (value.isBlank()) null else SourceParser.parse(value)
        _state.update {
            it.copy(
                input = value,
                sourceRef = parsed as? SourceRef,
                parseError = parsed as? ParseError.Unsupported,
                error = null,
            )
        }
    }

    private var lastSharedLink: String? = null
    private var resolveJob: Job? = null

    /** Returns true when the link is new (so the route should resolve it). */
    fun onSharedLink(link: String): Boolean {
        if (link == lastSharedLink) return false
        lastSharedLink = link
        setInput(link)
        return true
    }

    fun setClipboardSuggestion(value: String?) {
        val trimmed = value?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (SourceParser.parse(trimmed) !is SourceRef) return
        _state.update { it.copy(clipboardSuggestion = trimmed) }
    }

    fun useClipboardSuggestion() {
        _state.value.clipboardSuggestion?.let { setInput(it) }
    }

    fun setTemplate(value: String) {
        _state.update { it.copy(template = value) }
        validation(value)
    }

    fun setQuality(value: AudioQuality) {
        _state.update { it.copy(quality = value) }
    }

    fun setForceRedownload(value: Boolean) {
        _state.update { it.copy(forceRedownload = value) }
    }

    fun setDownloadImmediately(value: Boolean) {
        _state.update { it.copy(downloadImmediately = value) }
        viewModelScope.launch { preferences.setDownloadImmediately(value) }
    }

    fun toggleTrack(trackId: String) {
        _state.update { state ->
            val selected = state.selectedIds.toMutableSet().apply {
                if (!add(trackId)) remove(trackId)
            }
            state.copy(selectedIds = selected)
        }
    }

    fun selectAll() {
        _state.update { it.copy(selectedIds = it.draft?.tracks?.map { track -> track.id }?.toSet() ?: emptySet()) }
    }

    fun selectNone() {
        _state.update { it.copy(selectedIds = emptySet()) }
    }

    fun selectNewOnly() {
        _state.update { state ->
            state.copy(
                selectedIds = state.draft?.tracks
                    ?.filter { it.duplicate is DuplicateStatus.None }
                    ?.map { it.id }
                    ?.toSet()
                    ?: emptySet(),
            )
        }
    }

    fun resolve(onStarted: (String) -> Unit = {}) {
        val current = _state.value
        if (current.sourceRef == null) {
            _state.update { it.copy(error = UserMessage("Paste a supported Spotify, YouTube Music or ListenBrainz link first.")) }
            return
        }
        if (current.templateErrors.isNotEmpty()) {
            _state.update { it.copy(error = UserMessage(current.templateErrors.first().message)) }
            return
        }
        resolveJob?.cancel()
        _state.update { it.copy(resolving = true, error = null, busy = true) }
        resolveJob = viewModelScope.launch {
            try {
                val job = jobs.resolve(
                    SourceInput.Text(current.input.trim()),
                    current.template,
                )
                applyDraft(job)
                if (_state.value.downloadImmediately) {
                    _state.update { it.copy(resolving = false) }
                    startDraft(onStarted)
                } else {
                    _state.update { it.copy(resolving = false, busy = false) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _state.update {
                    it.copy(
                        resolving = false,
                        busy = false,
                        error = UserMessage(error.message ?: "Could not resolve that source."),
                    )
                }
            }
        }
    }

    fun uploadCsv(file: PickedFile) {
        _state.update { it.copy(uploadingCsv = true, busy = true, error = null) }
        viewModelScope.launch {
            try {
                val upload = jobs.uploadCsv(file.name, file.bytes)
                val job = jobs.resolveCsv(upload.uploadId, _state.value.template)
                applyDraft(job)
                _state.update { it.copy(uploadingCsv = false, busy = false) }
            } catch (error: Throwable) {
                _state.update {
                    it.copy(
                        uploadingCsv = false,
                        busy = false,
                        error = UserMessage(error.message ?: "Could not read that CSV."),
                    )
                }
            }
        }
    }

    fun start(onStarted: (String) -> Unit) {
        startDraft(onStarted)
    }

    private fun startDraft(onStarted: (String) -> Unit) {
        val draft = _state.value.draft ?: return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val job = jobs.start(
                    draft.id,
                    StartJobRequest(
                        selectedTrackIds = _state.value.selectedIds.toList(),
                        template = _state.value.template,
                        quality = _state.value.quality,
                        forceRedownload = _state.value.forceRedownload,
                    ),
                )
                viewModelScope.launch { preferences.setLastTemplate(_state.value.template) }
                _state.update { it.copy(busy = false) }
                onStarted(job.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _state.update {
                    it.copy(
                        resolving = false,
                        busy = false,
                        error = UserMessage(error.message ?: "Could not start the job."),
                    )
                }
            }
        }
    }

    private fun applyDraft(job: JobDto) {
        _state.update {
            it.copy(
                draft = job,
                template = job.template,
                selectedIds = job.tracks
                    .filter { track -> track.duplicate is DuplicateStatus.None }
                    .map { track -> track.id }
                    .toSet(),
                error = null,
            )
        }
        validation(_state.value.template)
    }

    fun previewPath(metadata: TrackMetadataDto): String {
        val draft = _state.value.draft
        if (draft == null) return ""
        val context = LayoutContext(
            title = metadata.title,
            artists = metadata.artists,
            album = metadata.album,
            albumArtist = metadata.albumArtist,
            year = metadata.year,
            trackNumber = metadata.trackNumber,
            discNumber = metadata.discNumber,
            playlistTitle = draft.source.playlistTitle,
        )
        return LayoutTemplate.renderPath(_state.value.template, context).value
    }

    private fun validation(template: String) {
        val errors = LayoutTemplate.validate(template)
        val rows = if (errors.isEmpty()) {
            LayoutPreview.rows(template).map { LayoutPreviewRow(it.label, it.relativePath) }
        } else {
            emptyList()
        }
        _state.update { it.copy(templateErrors = errors, previewRows = rows) }
    }

    private fun buildPresets(custom: List<LayoutPreset>): List<LayoutPreset> =
        (com.sayonara.app.layout.LayoutPresets.all.map { LayoutPreset(it.id, it.name, it.template) } + custom)
            .distinctBy { it.id }
}

val SourceKind.label: String
    get() = when (this) {
        SourceKind.SpotifyTrack -> "Spotify track"
        SourceKind.SpotifyAlbum -> "Spotify album"
        SourceKind.SpotifyPlaylist -> "Spotify playlist"
        SourceKind.SpotifyCsv -> "Spotify CSV"
        SourceKind.YouTubeMusicVideo -> "YouTube Music video"
        SourceKind.YouTubeMusicPlaylist -> "YouTube Music playlist"
        SourceKind.ListenBrainzPlaylist -> "ListenBrainz playlist"
        SourceKind.ListenBrainzWeekly -> "ListenBrainz weekly"
        SourceKind.ListenBrainzUserPlaylists -> "ListenBrainz playlists"
    }
