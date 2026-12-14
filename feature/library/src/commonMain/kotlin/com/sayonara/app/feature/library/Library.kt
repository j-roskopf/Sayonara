package com.sayonara.app.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.Lucide
import com.sayonara.app.api.PublishedTrackDto
import com.sayonara.app.data.server.JobsRepository
import com.sayonara.app.data.server.LibraryRepository
import com.sayonara.app.domain.UserMessage
import com.sayonara.app.layout.primaryArtistRaw
import com.sayonara.app.ui.EmptyMessage
import com.sayonara.app.ui.ErrorBanner
import com.sayonara.app.ui.MonospacePath
import com.sayonara.app.ui.PageHeader
import com.sayonara.app.ui.StateChip
import com.sayonara.app.ui.SurfaceCard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryUiState(
    val tracks: List<PublishedTrackDto> = emptyList(),
    val query: String = "",
    val loading: Boolean = true,
    val error: UserMessage? = null,
)

class LibraryViewModel(
    private val library: LibraryRepository,
    private val jobs: JobsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            library.tracks.collect { tracks -> _state.update { it.copy(tracks = tracks, loading = false) } }
        }
        refresh()
    }

    fun setQuery(value: String) {
        _state.update { it.copy(query = value) }
    }

    fun search() {
        refresh(_state.value.query)
    }

    fun refresh(query: String = _state.value.query) {
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            try {
                library.load(query)
                _state.update { it.copy(loading = false, error = null) }
            } catch (error: Throwable) {
                _state.update { it.copy(loading = false, error = UserMessage(error.message ?: "Could not load the library.")) }
            }
        }
    }

    fun delete(trackId: String) {
        viewModelScope.launch {
            try {
                library.delete(trackId)
            } catch (error: Throwable) {
                _state.update { it.copy(error = UserMessage(error.message ?: "Could not delete that track.")) }
            }
        }
    }

    fun redownload(trackId: String, onJob: (String) -> Unit) {
        viewModelScope.launch {
            try {
                val job = library.redownload(trackId)
                jobs.refresh()
                onJob(job.id)
            } catch (error: Throwable) {
                _state.update { it.copy(error = UserMessage(error.message ?: "Could not re-download that track.")) }
            }
        }
    }
}

data class DownloadedActions(
    val onQueryChange: (String) -> Unit,
    val onSearch: () -> Unit,
    val onRedownload: (String) -> Unit,
    val onDelete: (String) -> Unit,
    val onOpenJob: (String) -> Unit = {},
)

@Composable
fun DownloadedRoute(viewModel: LibraryViewModel, onOpenJob: (String) -> Unit) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(Unit) { viewModel.refresh() }
    DownloadedScreen(
        state = state,
        actions = DownloadedActions(
            onQueryChange = viewModel::setQuery,
            onSearch = viewModel::search,
            onRedownload = { id -> viewModel.redownload(id, onOpenJob) },
            onDelete = viewModel::delete,
            onOpenJob = onOpenJob,
        ),
    )
}

@Composable
fun DownloadedScreen(
    state: LibraryUiState,
    actions: DownloadedActions,
    modifier: Modifier = Modifier,
) {
    var deleteTarget by remember { mutableStateOf<PublishedTrackDto?>(null) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val compact = maxWidth < 600.dp
        Column(Modifier.fillMaxSize()) {
            PageHeader("Downloaded", "What Sayonara has published to the library.")
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = state.query,
                        onValueChange = actions.onQueryChange,
                        label = { Text("Search title, artist or album") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { actions.onSearch() }),
                        modifier = Modifier
                            .weight(1f)
                            .semantics { contentDescription = "Search downloaded tracks" },
                    )
                    TextButton(onClick = actions.onSearch) { Text("Search") }
                }
                val error = state.error
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    ErrorBanner(error.text, error.hint)
                }
                if (state.tracks.isEmpty() && !state.loading) {
                    EmptyMessage("Nothing published yet.")
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        state.tracks
                            // Group by the same primary artist used for the library folder, so
                            // "Zach Bryan;Lana Del Rey" stays under Zach Bryan instead of creating
                            // a second artist section for a guest credit.
                            .groupBy { primaryArtistRaw(it.artists).ifBlank { "Unknown Artist" } }
                            .entries
                            .sortedBy { it.key.lowercase() }
                            .forEach { (artist, artistTracks) ->
                                item(key = "artist-$artist") {
                                    ArtistHeader(
                                        artist = artist,
                                        tracks = artistTracks,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                artistTracks
                                    .groupBy { it.album?.trim()?.takeIf(String::isNotEmpty) ?: "Unknown Album" }
                                    .entries
                                    .sortedBy { it.key.lowercase() }
                                    .forEach { (album, albumTracks) ->
                                        item(key = "album-$artist-$album") {
                                            AlbumHeader(
                                                album = album,
                                                tracks = albumTracks,
                                                compact = compact,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                        items(
                                            albumTracks.sortedBy { it.relativePath },
                                            key = { it.id },
                                        ) { track ->
                                            DownloadedRow(
                                                track = track,
                                                sectionArtist = artist,
                                                compact = compact,
                                                onRedownload = { actions.onRedownload(track.id) },
                                                onDelete = { deleteTarget = track },
                                                onOpenJob = { track.jobId?.let(actions.onOpenJob) },
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                            HorizontalDivider()
                                        }
                                    }
                            }
                        item(key = "bottom-spacer") { Spacer(Modifier.height(16.dp)) }
                    }
                }
            }
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete from library?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(target.title, style = MaterialTheme.typography.titleSmall)
                    MonospacePath(target.relativePath)
                    Text("This removes the file and any empty album folders. It cannot be undone.")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        actions.onDelete(target.id)
                        deleteTarget = null
                    },
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ArtistHeader(
    artist: String,
    tracks: List<PublishedTrackDto>,
    modifier: Modifier = Modifier,
) {
    val albums = tracks.mapNotNull { it.album?.trim()?.takeIf(String::isNotEmpty) }.distinct().size
        .coerceAtLeast(1)
    Column(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 22.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                artist,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                "$albums album${if (albums == 1) "" else "s"} · ${tracks.size} track${if (tracks.size == 1) "" else "s"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        HorizontalDivider()
    }
}

@Composable
private fun AlbumHeader(
    album: String,
    tracks: List<PublishedTrackDto>,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val summary = "${tracks.size} track${if (tracks.size == 1) "" else "s"} · ${formatBytes(tracks.sumOf { it.sizeBytes })}"
    if (compact) {
        Column(
            modifier = modifier.padding(top = 14.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                album,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    } else {
        Row(
            modifier = modifier.padding(top = 14.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                album,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DownloadedRow(
    track: PublishedTrackDto,
    sectionArtist: String,
    compact: Boolean,
    onRedownload: () -> Unit,
    onDelete: () -> Unit,
    onOpenJob: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (compact) {
        var menu by remember { mutableStateOf(false) }
        val fileName = track.relativePath.substringAfterLast('/')
        val showArtistCredit = track.artists.trim().let { credit ->
            credit.isNotEmpty() && !credit.equals(sectionArtist, ignoreCase = true)
        }
        Row(
            modifier = modifier.padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showArtistCredit) {
                    Text(
                        track.artists,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                MonospacePath(fileName)
                Text(
                    "${track.publishedAt.take(10)} · ${track.quality.shortLabel} · ${formatBytes(track.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                IconButton(
                    onClick = { menu = true },
                    modifier = Modifier.semantics { contentDescription = "Actions for ${track.title}" },
                ) {
                    Icon(
                        imageVector = Lucide.EllipsisVertical,
                        contentDescription = null,
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (track.jobId != null) {
                        DropdownMenuItem(
                            text = { Text("Source job") },
                            onClick = { menu = false; onOpenJob() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Re-download") },
                        onClick = { menu = false; onRedownload() },
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        }
    } else {
        Row(
            modifier = modifier.padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MonospacePath(track.relativePath)
                Text(
                    "${track.publishedAt.take(10)} · ${track.quality.label} · ${formatBytes(track.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (track.jobId != null) {
                    TextButton(onClick = onOpenJob) { Text("Source job") }
                }
                TextButton(onClick = onRedownload) { Text("Re-download") }
                TextButton(onClick = onDelete) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_048_576 -> {
        val mb = bytes / 1_048_576.0
        val text = (kotlin.math.round(mb * 10) / 10).toString()
        if (text.endsWith(".0")) "${text.dropLast(2)} MB" else "$text MB"
    }
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes B"
}
