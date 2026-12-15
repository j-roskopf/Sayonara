package com.sayonara.app.feature.newjob

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ClipboardPaste
import com.composables.icons.lucide.Lucide
import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.DuplicateStatus
import com.sayonara.app.api.PlexPlaylistDto
import com.sayonara.app.api.PlexPlaylistTarget
import com.sayonara.app.api.SourceRef
import com.sayonara.app.domain.UserMessage
import com.sayonara.app.platform.pickFile
import com.sayonara.app.platform.SharedLinkInbox
import com.sayonara.app.platform.readClipboardText
import com.sayonara.app.platform.readsClipboardAutomatically
import com.sayonara.app.ui.ErrorBanner
import com.sayonara.app.ui.MonospacePath
import com.sayonara.app.ui.PageHeader
import com.sayonara.app.ui.StateChip
import com.sayonara.app.ui.SurfaceCard
import com.sayonara.app.ui.formatDurationMs
import com.sayonara.app.ui.shortenMiddle

data class NewJobActions(
    val onInputChange: (String) -> Unit,
    val onResolve: () -> Unit,
    val onStart: () -> Unit,
    val onUploadCsv: (com.sayonara.app.platform.PickedFile) -> Unit,
    val onToggleTrack: (String) -> Unit,
    val onSelectAll: () -> Unit,
    val onSelectNone: () -> Unit,
    val onSelectNewOnly: () -> Unit,
    val onTemplateChange: (String) -> Unit,
    val onQualityChange: (AudioQuality) -> Unit,
    val onForceRedownloadChange: (Boolean) -> Unit,
    val onDownloadImmediatelyChange: (Boolean) -> Unit,
    val onUseClipboard: () -> Unit,
    val onPasteClipboard: () -> Unit = {},
    val onAddToPlexPlaylistChange: (Boolean) -> Unit = {},
    val onSelectPlexPlaylist: (PlexPlaylistDto) -> Unit = {},
    val onRefreshPlexPlaylists: () -> Unit = {},
)

@Composable
fun NewJobRoute(
    viewModel: NewJobViewModel,
    onJobStarted: (String) -> Unit,
) {
    val state by viewModel.state.collectAsState()

    val latestOnJobStarted by rememberUpdatedState(onJobStarted)

    LaunchedEffect(viewModel) {
        viewModel.load()
        if (readsClipboardAutomatically()) {
            viewModel.setClipboardSuggestion(readClipboardText())
        }
    }
    LaunchedEffect(viewModel) {
        SharedLinkInbox.links.collect { link ->
            if (viewModel.onSharedLink(link)) {
                // Share targets resolve immediately; Download immediately starts it from resolve().
                viewModel.resolve(latestOnJobStarted)
            }
        }
    }

    val scope = rememberCoroutineScope()
    val actions = remember(viewModel) {
        NewJobActions(
            onInputChange = viewModel::setInput,
            onResolve = { viewModel.resolve(onJobStarted) },
            onStart = { viewModel.start(onJobStarted) },
            onUploadCsv = viewModel::uploadCsv,
            onToggleTrack = viewModel::toggleTrack,
            onSelectAll = viewModel::selectAll,
            onSelectNone = viewModel::selectNone,
            onSelectNewOnly = viewModel::selectNewOnly,
            onTemplateChange = viewModel::setTemplate,
            onQualityChange = viewModel::setQuality,
            onForceRedownloadChange = viewModel::setForceRedownload,
            onDownloadImmediatelyChange = viewModel::setDownloadImmediately,
            onUseClipboard = viewModel::useClipboardSuggestion,
            onPasteClipboard = {
                scope.launch {
                    readClipboardText()?.let(viewModel::setInput)
                }
            },
            onAddToPlexPlaylistChange = viewModel::setAddToPlexPlaylist,
            onSelectPlexPlaylist = viewModel::selectPlexPlaylist,
            onRefreshPlexPlaylists = viewModel::refreshPlexPlaylists,
        )
    }

    NewJobScreen(
        state = state,
        actions = actions,
        previewPath = viewModel::previewPath,
        onPickCsv = {
            scope.launch {
                pickFile()?.let(actions.onUploadCsv)
            }
        },
    )
}

@Composable
fun NewJobScreen(
    state: NewJobUiState,
    actions: NewJobActions,
    previewPath: (com.sayonara.app.api.TrackMetadataDto) -> String,
    onPickCsv: () -> Unit = {},
) {
    Column(Modifier.fillMaxSize()) {
        PageHeader("New Job", "Paste a link or upload a Spotify CSV.")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            SurfaceCard {
                OutlinedTextField(
                    value = state.input,
                    onValueChange = actions.onInputChange,
                    label = { Text("Source") },
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Source URL" },
                    minLines = 2,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { actions.onResolve() }),
                    isError = state.parseError != null,
                )
                if (state.parseError != null) {
                    Text(
                        "That link isn't supported.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    val forms = state.parseError.supportedForms.take(4)
                    forms.forEach { form ->
                        Text(form, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else if (state.sourceRef != null) {
                    Text(
                        "Detected: ${state.sourceRef.kind.label} (${state.sourceRef.value})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!readsClipboardAutomatically()) {
                    TextButton(onClick = actions.onPasteClipboard) {
                        Icon(
                            imageVector = Lucide.ClipboardPaste,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Paste link from clipboard")
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (state.clipboardSuggestion != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.clickable(onClick = actions.onUseClipboard),
                    ) {
                        Text(
                            "Use link from clipboard: ${shortenMiddle(state.clipboardSuggestion, 48)}",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = actions.onResolve,
                        enabled = !state.busy && state.sourceRef != null,
                        modifier = Modifier.semantics { contentDescription = "Resolve source" },
                    ) {
                        if (state.resolving) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Resolve")
                    }
                    OutlinedButton(
                        onClick = { onPickCsv() },
                        enabled = !state.busy,
                    ) {
                        Text("Upload CSV")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = state.downloadImmediately,
                        onCheckedChange = actions.onDownloadImmediatelyChange,
                        modifier = Modifier.semantics { contentDescription = "Download immediately" },
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Download immediately", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Skip the preview and start as soon as the source resolves.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (state.plexEnabled) {
                    Spacer(Modifier.height(10.dp))
                    PlexPlaylistSection(
                        enabled = state.addToPlexPlaylist,
                        playlists = state.plexPlaylists,
                        loading = state.plexPlaylistsLoading,
                        loaded = state.plexPlaylistsLoaded,
                        error = state.plexPlaylistsError,
                        selected = state.selectedPlexPlaylist,
                        busy = state.busy,
                        onEnabledChange = actions.onAddToPlexPlaylistChange,
                        onSelect = actions.onSelectPlexPlaylist,
                        onRefresh = actions.onRefreshPlexPlaylists,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (state.error != null) {
                    Spacer(Modifier.height(10.dp))
                    ErrorBanner(state.error.text, state.error.hint)
                }
            }

            val draft = state.draft
            if (draft != null) {
                Spacer(Modifier.height(16.dp))
                PreviewSection(state, actions, previewPath)
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            "${state.selectedIds.size} of ${draft.tracks.size} selected",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (state.addToPlexPlaylist && state.selectedPlexPlaylist == null) {
                            Text(
                                "Choose a Plex playlist above to continue.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = actions.onStart,
                        enabled = !state.busy &&
                            state.selectedIds.isNotEmpty() &&
                            (!state.addToPlexPlaylist || state.selectedPlexPlaylist != null),
                        modifier = Modifier.semantics { contentDescription = "Download selected tracks" },
                    ) {
                        if (state.busy) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Download ${state.selectedIds.size} tracks")
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewSection(
    state: NewJobUiState,
    actions: NewJobActions,
    previewPath: (com.sayonara.app.api.TrackMetadataDto) -> String,
) {
    val draft = state.draft ?: return
    var layoutMenu by remember { mutableStateOf(false) }
    var qualityMenu by remember { mutableStateOf(false) }

    SurfaceCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(draft.source.title ?: "Resolved source", style = MaterialTheme.typography.titleLarge)
                Text(
                    "${draft.source.kind.label} · ${draft.tracks.size} tracks",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StateChip(if (state.selectedIds.isEmpty()) "None selected" else "${state.selectedIds.size} selected", com.sayonara.app.ui.ChipTone.Accent)
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box {
                OutlinedButton(onClick = { layoutMenu = true }) { Text("Layout") }
                DropdownMenu(expanded = layoutMenu, onDismissRequest = { layoutMenu = false }) {
                    state.presets.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(preset.name) },
                            onClick = {
                                actions.onTemplateChange(preset.template)
                                layoutMenu = false
                            },
                        )
                    }
                }
            }
            Box {
                OutlinedButton(onClick = { qualityMenu = true }) { Text(state.quality.label) }
                DropdownMenu(expanded = qualityMenu, onDismissRequest = { qualityMenu = false }) {
                    AudioQuality.entries.forEach { quality ->
                        DropdownMenuItem(
                            text = { Text(quality.label) },
                            onClick = {
                                actions.onQualityChange(quality)
                                qualityMenu = false
                            },
                        )
                    }
                }
            }
            OutlinedButton(onClick = actions.onSelectAll) { Text("All") }
            OutlinedButton(onClick = actions.onSelectNone) { Text("None") }
            OutlinedButton(onClick = actions.onSelectNewOnly) { Text("New only") }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = state.template,
            onValueChange = actions.onTemplateChange,
            label = { Text("Path template") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            isError = state.templateErrors.isNotEmpty(),
            supportingText = {
                if (state.templateErrors.isNotEmpty()) {
                    Text(state.templateErrors.first().message, color = MaterialTheme.colorScheme.error)
                } else {
                    Text("Example: ${state.previewRows.firstOrNull()?.path ?: ""}")
                }
            },
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(
                checked = state.forceRedownload,
                onCheckedChange = actions.onForceRedownloadChange,
                modifier = Modifier.semantics { contentDescription = "Force re-download" },
            )
            Spacer(Modifier.width(12.dp))
            Text("Force re-download (overwrite existing files)")
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider()
        draft.tracks.forEach { track ->
            val duplicate = track.duplicate
            val duplicatePath = when (duplicate) {
                is DuplicateStatus.ExistsAtPath -> duplicate.path
                is DuplicateStatus.PreviouslyPublished -> duplicate.path
                DuplicateStatus.None -> null
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp).clickable { actions.onToggleTrack(track.id) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = track.id in state.selectedIds,
                    onCheckedChange = { actions.onToggleTrack(track.id) },
                )
                Text(
                    (track.index + 1).toString().padStart(2, '0'),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.width(28.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(track.metadata.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        track.metadata.artists + (track.metadata.album?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    MonospacePath(previewPath(track.metadata))
                }
                Text(formatDurationMs(track.metadata.durationMs), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.width(8.dp))
                if (duplicatePath != null) {
                    StateChip("In library", com.sayonara.app.ui.ChipTone.Warning)
                }
            }
            HorizontalDivider()
        }
        if (duplicatePathHint(draft.tracks.any { it.duplicate !is DuplicateStatus.None })) {
            Text(
                "Tracks marked “In library” are skipped unless Force re-download is on.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

private fun duplicatePathHint(hasDuplicates: Boolean): Boolean = hasDuplicates

@Composable
private fun PlexPlaylistSection(
    enabled: Boolean,
    playlists: List<PlexPlaylistDto>,
    loading: Boolean,
    loaded: Boolean,
    error: String?,
    selected: PlexPlaylistTarget?,
    busy: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onSelect: (PlexPlaylistDto) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var filter by remember { mutableStateOf("") }
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(
                checked = enabled,
                onCheckedChange = onEnabledChange,
                enabled = !busy,
                modifier = Modifier.semantics { contentDescription = "Add to Plex playlist" },
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Add to Plex playlist", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = if (enabled && selected != null) {
                        "Will add to “${selected.title}” after Plex sync."
                    } else {
                        "Optionally add downloaded tracks straight to a Plex playlist."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (enabled && selected != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        if (enabled) {
            Spacer(Modifier.height(10.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Plex playlists",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onRefresh,
                            enabled = !loading && !busy,
                        ) {
                            Text("Refresh")
                        }
                    }
                    when {
                        loading && playlists.isEmpty() -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                                Text(
                                    text = "Loading Plex playlists…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        error != null -> {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                OutlinedButton(
                                    onClick = onRefresh,
                                    enabled = !loading && !busy,
                                ) {
                                    Text("Retry")
                                }
                            }
                        }
                        loaded && playlists.isEmpty() -> {
                            Text(
                                text = "No audio playlists found on your Plex server.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        else -> {
                            if (playlists.size > 6) {
                                OutlinedTextField(
                                    value = filter,
                                    onValueChange = { filter = it },
                                    label = { Text("Filter playlists") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            val query = filter.trim()
                            val visible = remember(playlists, query) {
                                if (query.isEmpty()) {
                                    playlists
                                } else {
                                    playlists.filter { it.title.contains(query, ignoreCase = true) }
                                }
                            }
                            if (visible.isEmpty()) {
                                Text(
                                    text = "No playlists match “$query”.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 220.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    visible.forEach { playlist ->
                                        PlexPlaylistRow(
                                            playlist = playlist,
                                            selected = selected?.ratingKey == playlist.ratingKey,
                                            enabled = !busy,
                                            onClick = { onSelect(playlist) },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlexPlaylistRow(
    playlist: PlexPlaylistDto,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = "Plex playlist ${playlist.title}" },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(
                selected = selected,
                onClick = if (enabled) onClick else null,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = playlist.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            playlist.trackCount?.let { count ->
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (count == 1) "1 track" else "$count tracks",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
