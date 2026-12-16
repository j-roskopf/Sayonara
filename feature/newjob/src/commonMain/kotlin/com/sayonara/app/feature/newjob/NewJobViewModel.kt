package com.sayonara.app.feature.newjob

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.DuplicateStatus
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.LayoutPreset
import com.sayonara.app.api.ParseError
import com.sayonara.app.api.PlexPlaylistDto
import com.sayonara.app.api.PlexPlaylistTarget
import com.sayonara.app.api.SourceInput
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceParser
import com.sayonara.app.api.SourceRef
import com.sayonara.app.api.StartJobRequest
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.data.server.JobSubmissionActivity
import com.sayonara.app.data.server.JobSubmissionManager
import com.sayonara.app.data.server.JobsRepository
import com.sayonara.app.data.server.SayonaraApiException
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
    val plexEnabled: Boolean = false,
    val addToPlexPlaylist: Boolean = false,
    val plexPlaylists: List<PlexPlaylistDto> = emptyList(),
    val plexPlaylistsLoading: Boolean = false,
    val plexPlaylistsLoaded: Boolean = false,
    val plexPlaylistsError: String? = null,
    val selectedPlexPlaylist: PlexPlaylistTarget? = null,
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
    private val submissions: JobSubmissionManager,
    private val settings: SettingsRepository,
    private val preferences: LocalPreferences,
) : ViewModel() {
    private val _state = MutableStateFlow(
        NewJobUiState(downloadImmediately = preferences.downloadImmediately.value),
    )
    val state: StateFlow<NewJobUiState> = _state.asStateFlow()

    private var observingSubmissions = false

    fun load() {
        if (!observingSubmissions) {
            observingSubmissions = true
            viewModelScope.launch {
                submissions.state.collect { submissionState ->
                    val activity = submissionState.activity
                    _state.update { current ->
                        current.copy(
                            resolving = activity is JobSubmissionActivity.Resolving,
                            uploadingCsv = activity is JobSubmissionActivity.UploadingCsv,
                            busy = submissionState.isBusy,
                        )
                    }
                    val draft = submissionState.latestDraft
                    if (draft != null && draft.id != _state.value.draft?.id) {
                        applyDraft(draft)
                    }
                }
            }
        }
        viewModelScope.launch {
            if (settings.settings.value == null) {
                try {
                    settings.load()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Settings stay default until reachable.
                }
            }
            val current = settings.settings.value
            val plexEnabled = current?.plex?.enabled == true
            val template = preferences.lastTemplate.value
                ?: current?.layout?.defaultTemplate
                ?: "{artist}/{album}/{title}"
            _state.update {
                it.copy(
                    template = template,
                    quality = current?.downloads?.defaultQuality ?: it.quality,
                    presets = buildPresets(current?.layout?.customPresets.orEmpty()),
                    plexEnabled = plexEnabled,
                    addToPlexPlaylist = if (plexEnabled) it.addToPlexPlaylist else false,
                    selectedPlexPlaylist = if (plexEnabled) it.selectedPlexPlaylist else null,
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
    private var plexPlaylistsJob: Job? = null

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

    fun setAddToPlexPlaylist(enabled: Boolean) {
        val current = _state.value
        _state.update { state ->
            val selectedIds = if (
                enabled &&
                state.selectedIds.isEmpty() &&
                state.draft?.tracks?.size == 1
            ) {
                setOf(state.draft.tracks.first().id)
            } else {
                state.selectedIds
            }
            state.copy(
                addToPlexPlaylist = enabled,
                selectedIds = selectedIds,
                error = null,
            )
        }
        if (enabled && ((!current.plexPlaylistsLoaded && !current.plexPlaylistsLoading) || current.plexPlaylistsError != null)) {
            refreshPlexPlaylists()
        }
    }

    fun selectPlexPlaylist(playlist: PlexPlaylistDto) {
        _state.update {
            it.copy(
                selectedPlexPlaylist = PlexPlaylistTarget(playlist.ratingKey, playlist.title),
                error = null,
            )
        }
    }

    fun refreshPlexPlaylists() {
        plexPlaylistsJob?.cancel()
        _state.update {
            it.copy(
                plexPlaylistsLoading = true,
                plexPlaylistsError = null,
            )
        }
        plexPlaylistsJob = viewModelScope.launch {
            try {
                val playlists = settings.plexPlaylists()
                _state.update { state ->
                    val existingSelection = state.selectedPlexPlaylist?.let { chosen ->
                        playlists.firstOrNull { it.ratingKey == chosen.ratingKey }
                            ?.let { PlexPlaylistTarget(it.ratingKey, it.title) }
                    }
                    state.copy(
                        plexPlaylists = playlists,
                        plexPlaylistsLoading = false,
                        plexPlaylistsLoaded = true,
                        plexPlaylistsError = null,
                        selectedPlexPlaylist = existingSelection,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val message = if (error is SayonaraApiException && (error.status == 404 || error.status == 405)) {
                    "Your Sayonara server needs to be updated to list Plex playlists."
                } else {
                    error.message ?: "Could not load Plex playlists."
                }
                _state.update {
                    it.copy(
                        plexPlaylistsLoading = false,
                        plexPlaylistsError = message,
                    )
                }
            }
        }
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
        if (current.downloadImmediately && current.addToPlexPlaylist && current.selectedPlexPlaylist == null) {
            _state.update {
                it.copy(
                    resolving = false,
                    busy = false,
                    error = UserMessage("Choose a Plex playlist before starting."),
                )
            }
            return
        }
        resolveJob?.cancel()
        _state.update { it.copy(resolving = true, error = null, busy = true) }
        val inputText = current.input.trim()
        val sourceLabel = current.sourceRef.kind.label
        val targetPlaylist = current.selectedPlexPlaylist.takeIf { current.addToPlexPlaylist }
        resolveJob = viewModelScope.launch {
            try {
                if (current.downloadImmediately) {
                    val job = submissions.resolveAndStart(
                        input = SourceInput.Text(inputText),
                        template = current.template,
                        quality = current.quality,
                        forceRedownload = current.forceRedownload,
                        plexPlaylist = targetPlaylist,
                        label = "Starting $sourceLabel…",
                    )
                    viewModelScope.launch { preferences.setLastTemplate(current.template) }
                    _state.update { it.copy(resolving = false, busy = false, error = null) }
                    onStarted(job.id)
                } else {
                    val job = submissions.resolve(
                        input = SourceInput.Text(inputText),
                        template = current.template,
                        label = "Resolving $sourceLabel…",
                    )
                    applyDraft(job)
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
                val job = submissions.uploadAndResolveCsv(file.name, file.bytes, _state.value.template)
                applyDraft(job)
                _state.update { it.copy(uploadingCsv = false, busy = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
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
        val current = _state.value
        val draft = current.draft ?: return
        if (current.addToPlexPlaylist && current.selectedPlexPlaylist == null) {
            _state.update {
                it.copy(
                    resolving = false,
                    busy = false,
                    error = UserMessage("Choose a Plex playlist or turn off Add to Plex playlist."),
                )
            }
            return
        }
        val targetPlaylist = current.selectedPlexPlaylist.takeIf { current.addToPlexPlaylist }
        val template = current.template
        val label = draft.source.title ?: draft.source.kind.label
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val job = submissions.startJob(
                    jobId = draft.id,
                    label = label,
                    request = StartJobRequest(
                        selectedTrackIds = current.selectedIds.toList(),
                        template = template,
                        quality = current.quality,
                        forceRedownload = current.forceRedownload,
                        plexPlaylist = targetPlaylist,
                    ),
                )
                viewModelScope.launch { preferences.setLastTemplate(template) }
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
        _state.update { state ->
            val defaultSelected = if (state.addToPlexPlaylist && job.tracks.size == 1) {
                job.tracks.map { track -> track.id }.toSet()
            } else {
                job.tracks
                    .filter { track -> track.duplicate is DuplicateStatus.None }
                    .map { track -> track.id }
                    .toSet()
            }
            state.copy(
                draft = job,
                template = job.template,
                selectedIds = defaultSelected,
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
