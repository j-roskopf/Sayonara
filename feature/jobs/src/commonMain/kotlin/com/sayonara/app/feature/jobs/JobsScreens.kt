package com.sayonara.app.feature.jobs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sayonara.app.api.CandidateDto
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobSummaryDto
import com.sayonara.app.api.JobTrackDto
import com.sayonara.app.api.PlexJobStatus
import com.sayonara.app.api.ReviewChoice
import com.sayonara.app.api.TrackState
import com.sayonara.app.ui.ChipTone
import com.sayonara.app.ui.EmptyMessage
import com.sayonara.app.ui.ErrorBanner
import com.sayonara.app.ui.MonospacePath
import com.sayonara.app.ui.PageHeader
import com.sayonara.app.ui.StateChip
import com.sayonara.app.ui.SurfaceCard
import com.sayonara.app.ui.formatDurationMs
import com.sayonara.app.ui.shortenMiddle

data class JobsListActions(
    val onOpen: (String) -> Unit,
    val onFilter: (JobFilter) -> Unit,
    val onRefresh: () -> Unit,
    val onCancel: (String) -> Unit,
    val onRetryFailed: (String) -> Unit,
    val onDelete: (String) -> Unit,
)

@Composable
fun JobsListRoute(viewModel: JobsListViewModel, onOpenJob: (String) -> Unit) {
    val state by viewModel.state.collectAsState()
    val actions = remember(viewModel) {
        JobsListActions(
            onOpen = onOpenJob,
            onFilter = viewModel::setFilter,
            onRefresh = viewModel::refresh,
            onCancel = viewModel::cancel,
            onRetryFailed = viewModel::retryFailed,
            onDelete = viewModel::delete,
        )
    }
    JobsListScreen(state, actions)
}

@Composable
fun JobsListScreen(state: JobsListUiState, actions: JobsListActions) {
    val filtered = state.jobs.filtered(state.filter)
    Column(Modifier.fillMaxSize()) {
        PageHeader("Jobs", "${state.jobs.size} total") {
            OutlinedButton(onClick = actions.onRefresh) { Text("Refresh") }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            JobFilter.entries.forEach { filter ->
                Surface(
                    color = if (filter == state.filter) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.clickable { actions.onFilter(filter) }
                        .semantics { contentDescription = "Filter ${filter.label}" },
                ) {
                    Text(
                        filter.label,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
        val error = state.error
        if (error != null) {
            Box(Modifier.padding(24.dp)) { ErrorBanner(error.text, error.hint) }
        }
        if (filtered.isEmpty()) {
            EmptyMessage("No jobs here yet. Resolve a source on New Job.")
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
                items(filtered, key = { it.id }) { job ->
                    JobRow(job, actions)
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun JobRow(job: JobSummaryDto, actions: JobsListActions) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { actions.onOpen(job.id) }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                job.source.title ?: job.source.kind.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${job.createdAt.take(16).replace('T', ' ')} · ${job.counts.published}/${job.counts.total} published" +
                    (if (job.counts.needsReview > 0) " · ${job.counts.needsReview} to review" else "") +
                    (if (job.counts.failed > 0) " · ${job.counts.failed} failed" else ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        StateChip(job.state.label, job.state.tone())
        Spacer(Modifier.width(8.dp))
        Box {
            TextButton(onClick = { menu = true }) { Text("…") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (job.state == JobState.Running || job.state == JobState.Queued || job.state == JobState.AwaitingReview) {
                    DropdownMenuItem(text = { Text("Cancel") }, onClick = { menu = false; actions.onCancel(job.id) })
                }
                if (job.counts.failed > 0) {
                    DropdownMenuItem(text = { Text("Retry failed") }, onClick = { menu = false; actions.onRetryFailed(job.id) })
                }
                if (job.state.isTerminal) {
                    DropdownMenuItem(text = { Text("Delete record") }, onClick = { menu = false; actions.onDelete(job.id) })
                }
            }
        }
    }
}

data class JobDetailActions(
    val onReviewChoice: (String, ReviewChoice) -> Unit,
    val onReviewUrlChange: (String, String) -> Unit,
    val onReviewUrlSubmit: (String) -> Unit,
    val onRetryTrack: (String) -> Unit,
    val onRematch: (String) -> Unit,
    val onCancelJob: () -> Unit,
    val onFinishJob: () -> Unit,
    val onPlexSync: () -> Unit,
    val onBack: () -> Unit,
    val onRetryFailed: () -> Unit = {},
)

@Composable
fun JobDetailRoute(viewModel: JobDetailViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsState()
    val actions = remember(viewModel) {
        JobDetailActions(
            onReviewChoice = viewModel::review,
            onReviewUrlChange = viewModel::setReviewUrl,
            onReviewUrlSubmit = viewModel::submitReviewUrl,
            onRetryTrack = viewModel::retryTrack,
            onRematch = viewModel::rematch,
            onCancelJob = viewModel::cancel,
            onFinishJob = viewModel::finish,
            onPlexSync = viewModel::plexSync,
            onBack = onBack,
            onRetryFailed = viewModel::retryFailed,
        )
    }
    JobDetailScreen(state, actions)
}

@Composable
fun JobDetailScreen(state: JobDetailUiState, actions: JobDetailActions) {
    val job = state.job
    Column(Modifier.fillMaxSize()) {
        PageHeader(job?.source?.title ?: "Job", job?.source?.kind?.name) {
            TextButton(onClick = actions.onBack) { Text("Back") }
        }
        if (state.loading && job == null) {
            EmptyMessage("Loading job…")
            return@Column
        }
        if (job == null) {
            EmptyMessage("This job was deleted.")
            return@Column
        }
        val error = state.error
        if (error != null) {
            Box(Modifier.padding(horizontal = 24.dp)) { ErrorBanner(error.text, error.hint) }
        }
        val failureSummary = summarizeJobFailures(job.tracks)
        LazyColumn(Modifier.weight(1f).padding(horizontal = 24.dp)) {
            item { JobHeader(job, actions, state.pendingActions) }
            if (failureSummary != null) {
                item {
                    Spacer(Modifier.height(12.dp))
                    ErrorBanner(failureSummary.message, failureSummary.hint)
                }
            }
            val reviewTracks = job.tracks.filter { it.state is TrackState.NeedsReview }
            if (reviewTracks.isNotEmpty()) {
                item { SectionTitle("Needs review (${reviewTracks.size})") }
                items(reviewTracks, key = { "review-${it.id}" }) { track ->
                    ReviewCard(track, state, actions)
                }
            }
            item { SectionTitle("Tracks") }
            items(job.tracks, key = { it.id }) { track ->
                TrackRow(
                    track = track,
                    pending = state.pendingActions,
                    actions = actions,
                    modifier = Modifier.fillMaxWidth(),
                )
                HorizontalDivider()
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun JobHeader(job: JobDto, actions: JobDetailActions, pending: Set<String>) {
    SurfaceCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StateChip(job.state.label, job.state.tone())
            Spacer(Modifier.width(10.dp))
            Text("${job.counts.published}/${job.counts.total} published", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.weight(1f))
            PlexChip(job.plex)
        }
        Spacer(Modifier.height(8.dp))
        InfoLine("Template", job.template)
        InfoLine("Quality", job.quality.label)
        InfoLine(
            "Counts",
            "pending ${job.counts.pending} · matching ${job.counts.matching} · review ${job.counts.needsReview} · " +
                "failed ${job.counts.failed} · skipped ${job.counts.skipped}",
        )
        job.plexReport?.let { report ->
            if (report.unmatched.isNotEmpty()) InfoLine("Plex unmatched", report.unmatched.joinToString(", "))
            report.playlistTitle?.let {
                InfoLine("Playlist", it + if (report.playlistCreated) " (created)" else "")
            }
            report.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!job.state.isTerminal) {
                OutlinedButton(onClick = actions.onCancelJob, enabled = "job" !in pending) { Text("Cancel job") }
            }
            if (job.state == JobState.AwaitingReview) {
                Button(onClick = actions.onFinishJob, enabled = "job" !in pending) { Text("Finish job") }
            }
            if (job.counts.failed > 0 && job.state != JobState.Running && job.state != JobState.Queued) {
                Button(onClick = actions.onRetryFailed, enabled = "job" !in pending) {
                    Text("Retry failed (${job.counts.failed})")
                }
            }
            if (job.state == JobState.Completed || job.state == JobState.CompletedWithIssues) {
                OutlinedButton(onClick = actions.onPlexSync, enabled = "job" !in pending) { Text("Re-run Plex sync") }
            }
        }
    }
}

@Composable
private fun PlexChip(status: PlexJobStatus) {
    when (status) {
        PlexJobStatus.NotConfigured -> StateChip("Plex off", ChipTone.Neutral)
        PlexJobStatus.Pending -> StateChip("Plex pending", ChipTone.Neutral)
        PlexJobStatus.Running -> StateChip("Plex syncing", ChipTone.Accent)
        PlexJobStatus.Done -> StateChip("Plex done", ChipTone.Success)
        is PlexJobStatus.Failed -> StateChip("Plex failed", ChipTone.Error)
    }
}

@Composable
private fun ReviewCard(track: JobTrackDto, state: JobDetailUiState, actions: JobDetailActions) {
    SurfaceCard {
        Text(track.metadata.title, style = MaterialTheme.typography.titleMedium)
        Text(
            "${track.metadata.artists} · ${track.metadata.album ?: "unknown album"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        val reason = (track.state as? TrackState.NeedsReview)?.reason
        Text(
            when (reason) {
                com.sayonara.app.api.ReviewReason.DurationMismatch ->
                    "No candidate was within 10 seconds of the expected duration."
                com.sayonara.app.api.ReviewReason.NoCandidates -> "No usable YouTube results."
                else -> "The best match scored below your threshold."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        track.candidates.forEachIndexed { index, candidate ->
            CandidateRow(index + 1, candidate) {
                actions.onReviewChoice(track.id, ReviewChoice.Candidate(candidate.videoId))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.reviewUrlDraft[track.id].orEmpty(),
                onValueChange = { actions.onReviewUrlChange(track.id, it) },
                label = { Text("Paste a YouTube URL") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { actions.onReviewUrlSubmit(track.id) }) { Text("Use URL") }
        }
        TextButton(onClick = { actions.onReviewChoice(track.id, ReviewChoice.Skip) }) {
            Text("Skip this track")
        }
    }
}

@Composable
private fun CandidateRow(index: Int, candidate: CandidateDto, onUse: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("#$index", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(32.dp))
        Column(Modifier.weight(1f)) {
            Text(candidate.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${candidate.channel ?: "unknown channel"} · ${formatDurationMs(candidate.durationMs)}" +
                    (candidate.durationDeltaMs?.let { " (Δ ${it / 1000}s)" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StateChip("score ${candidate.score}", if (candidate.score >= 50) ChipTone.Success else ChipTone.Warning)
                candidate.reasons.take(3).forEach { reason -> StateChip(reason) }
            }
        }
        TextButton(
            onClick = onUse,
            modifier = Modifier.semantics { contentDescription = "Use candidate $index" },
        ) { Text("Use") }
    }
}

@Composable
private fun TrackRow(
    track: JobTrackDto,
    pending: Set<String>,
    actions: JobDetailActions,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                (track.index + 1).toString().padStart(2, '0'),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.width(30.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(track.metadata.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    track.metadata.artists,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                when (val state = track.state) {
                    is TrackState.Downloading -> {
                        val total = state.totalBytes
                        if (total != null && total > 0) {
                            LinearProgressIndicator(
                                progress = { (state.bytes.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            )
                            Text(
                                "${state.bytes / 1024 / 1024} / ${total / 1024 / 1024} MB",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    is TrackState.Published -> MonospacePath(state.relativePath)
                    is TrackState.Skipped -> {
                        Text(state.reason.name.lowercase(), style = MaterialTheme.typography.bodySmall)
                        state.existingPath?.let { MonospacePath(it) }
                    }
                    else -> Unit
                }
                track.warnings.firstOrNull()?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.width(8.dp))
            StateChip(track.state.label, track.state.tone())
        }
        val failed = track.state as? TrackState.Failed
        if (failed != null) {
            TrackFailureCallout(
                state = failed,
                actionsEnabled = track.id !in pending,
                onRetry = { actions.onRetryTrack(track.id) },
                onRematch = { actions.onRematch(track.id) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun TrackFailureCallout(
    state: TrackState.Failed,
    actionsEnabled: Boolean,
    onRetry: () -> Unit,
    onRematch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val failure = formatTrackFailure(state)
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
        shape = MaterialTheme.shapes.small,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = failure.category,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
            Text(
                text = failure.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (failure.hint != null) {
                Text(
                    text = failure.hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onRetry,
                    enabled = actionsEnabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text("Retry")
                }
                TextButton(
                    onClick = onRematch,
                    enabled = actionsEnabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text("Re-match")
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(110.dp),
        )
        Text(shortenMiddle(value, 96), style = MaterialTheme.typography.bodySmall)
    }
}

val JobState.label: String
    get() = when (this) {
    JobState.Draft -> "Draft"
    JobState.Queued -> "Queued"
    JobState.Running -> "Running"
    JobState.AwaitingReview -> "Needs review"
    JobState.Completed -> "Completed"
    JobState.CompletedWithIssues -> "Completed with issues"
    JobState.Failed -> "Failed"
    JobState.Cancelled -> "Cancelled"
}

private fun JobState.tone(): ChipTone = when (this) {
    JobState.Completed -> ChipTone.Success
    JobState.CompletedWithIssues -> ChipTone.Warning
    JobState.Failed -> ChipTone.Error
    JobState.Running, JobState.Queued, JobState.AwaitingReview -> ChipTone.Accent
    JobState.Draft, JobState.Cancelled -> ChipTone.Neutral
}

private fun TrackState.tone(): ChipTone = when (this) {
    is TrackState.Published -> ChipTone.Success
    is TrackState.Failed -> ChipTone.Error
    is TrackState.NeedsReview -> ChipTone.Warning
    is TrackState.Skipped -> ChipTone.Neutral
    TrackState.Cancelled -> ChipTone.Neutral
    else -> ChipTone.Accent
}
