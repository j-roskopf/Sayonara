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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.Lucide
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
    val onResume: (String) -> Unit = {},
    val onDeleteMany: (List<String>) -> Unit = {},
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
            onResume = viewModel::resume,
            onDeleteMany = viewModel::deleteMany,
        )
    }
    JobsListScreen(state, actions)
}

@Composable
fun JobsListScreen(
    state: JobsListUiState,
    actions: JobsListActions,
    modifier: Modifier = Modifier,
) {
    val filtered = state.jobs.filtered(state.filter)
    val hasDeletableJobs = state.jobs.any { it.canDelete }
    var showCleanupDialog by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize()) {
        PageHeader("Jobs", "${state.jobs.size} total") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasDeletableJobs) {
                    TextButton(
                        onClick = { showCleanupDialog = true },
                        enabled = "bulk" !in state.pendingActions,
                    ) {
                        Text("Clear…")
                    }
                }
                OutlinedButton(onClick = actions.onRefresh) { Text("Refresh") }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            JobFilter.entries.forEach { filter ->
                Surface(
                    color = if (filter == state.filter) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .clickable { actions.onFilter(filter) }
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
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
            ) {
                items(filtered, key = { it.id }) { job ->
                    JobRow(
                        job = job,
                        actions = actions,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    if (showCleanupDialog) {
        JobCleanupDialog(
            jobs = state.jobs,
            onDismiss = { showCleanupDialog = false },
            onConfirm = { ids ->
                showCleanupDialog = false
                actions.onDeleteMany(ids)
            },
        )
    }
}

@Composable
private fun JobCleanupDialog(
    jobs: List<JobSummaryDto>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    val countsByBucket = remember(jobs) {
        JobCleanupBucket.entries.associateWith { bucket ->
            jobs.count { it.cleanupBucket() == bucket }
        }
    }
    val availableBuckets = remember(countsByBucket) {
        JobCleanupBucket.entries.filter { (countsByBucket[it] ?: 0) > 0 }
    }
    var selectedBuckets by remember(availableBuckets) {
        mutableStateOf(
            availableBuckets
                .filter { it.defaultSelected }
                .toSet()
                .ifEmpty { availableBuckets.toSet() },
        )
    }
    val matchingJobs = jobs.jobsForCleanup(selectedBuckets)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clear old jobs") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Removes job history records only. Downloaded files in your library are kept.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                availableBuckets.forEach { bucket ->
                    val count = countsByBucket[bucket] ?: 0
                    val checked = bucket in selectedBuckets
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedBuckets = if (checked) {
                                    selectedBuckets - bucket
                                } else {
                                    selectedBuckets + bucket
                                }
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { isChecked ->
                                selectedBuckets = if (isChecked) {
                                    selectedBuckets + bucket
                                } else {
                                    selectedBuckets - bucket
                                }
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = bucket.label,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = count.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(matchingJobs.map { it.id }) },
                enabled = matchingJobs.isNotEmpty(),
            ) {
                Text(
                    text = if (matchingJobs.size == 1) "Delete 1 job" else "Delete ${matchingJobs.size} jobs",
                    color = if (matchingJobs.isNotEmpty()) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun JobRow(
    job: JobSummaryDto,
    actions: JobsListActions,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val shownState = job.displayState
    Row(
        modifier = modifier
            .clickable { actions.onOpen(job.id) }
            .padding(vertical = 12.dp),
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
                    (if (job.counts.unfinishedRunnable > 0 && job.state != JobState.Draft) {
                        " · ${job.counts.unfinishedRunnable} pending"
                    } else {
                        ""
                    }) +
                    (if (job.counts.needsReview > 0) " · ${job.counts.needsReview} to review" else "") +
                    (if (job.counts.failed > 0) " · ${job.counts.failed} failed" else ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        StateChip(shownState.label, shownState.tone())
        Box {
            IconButton(
                onClick = { menu = true },
                modifier = Modifier.semantics {
                    contentDescription = "Actions for ${job.source.title ?: job.source.kind.name}"
                },
            ) {
                Icon(
                    imageVector = Lucide.EllipsisVertical,
                    contentDescription = null,
                )
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (job.state == JobState.Running || job.state == JobState.Queued || job.state == JobState.AwaitingReview) {
                    DropdownMenuItem(text = { Text("Cancel") }, onClick = { menu = false; actions.onCancel(job.id) })
                }
                if (job.hasStuckPending) {
                    DropdownMenuItem(
                        text = { Text("Resume (${job.counts.unfinishedRunnable})") },
                        onClick = { menu = false; actions.onResume(job.id) },
                    )
                }
                if (job.counts.failed > 0 && job.state != JobState.Running && job.state != JobState.Queued) {
                    DropdownMenuItem(
                        text = { Text("Retry failed") },
                        onClick = { menu = false; actions.onRetryFailed(job.id) },
                    )
                }
                if (job.canDelete) {
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; actions.onDelete(job.id) },
                    )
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
    val onResume: () -> Unit = {},
    val onDeleteJob: () -> Unit = {},
)

@Composable
fun JobDetailRoute(viewModel: JobDetailViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsState()
    val actions = remember(viewModel, onBack) {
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
            onResume = viewModel::resume,
            onDeleteJob = { viewModel.delete(onBack) },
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
            Box(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp)) {
                ErrorBanner(error.text, error.hint)
            }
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
    var confirmDelete by remember { mutableStateOf(false) }
    val shownState = job.displayState
    SurfaceCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StateChip(shownState.label, shownState.tone())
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
        if (job.plexReport?.playlistTitle == null) {
            job.plexPlaylist?.let { target ->
                InfoLine("Plex playlist", target.title)
            }
        }
        job.plexReport?.let { report ->
            if (report.unmatched.isNotEmpty()) InfoLine("Plex unmatched", report.unmatched.joinToString(", "))
            report.playlistTitle?.let {
                val suffix = when {
                    report.playlistCreated -> " (created)"
                    report.playlistUpdated -> " (updated)"
                    else -> ""
                }
                InfoLine("Playlist", it + suffix)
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
            if (job.hasStuckPending) {
                Button(onClick = actions.onResume, enabled = "job" !in pending) {
                    Text("Resume (${job.counts.unfinishedRunnable} pending)")
                }
            }
            if (job.counts.failed > 0 && job.state != JobState.Running && job.state != JobState.Queued) {
                Button(onClick = actions.onRetryFailed, enabled = "job" !in pending) {
                    Text("Retry failed (${job.counts.failed})")
                }
            }
            if (shownState == JobState.Completed || shownState == JobState.CompletedWithIssues) {
                OutlinedButton(onClick = actions.onPlexSync, enabled = "job" !in pending) { Text("Re-run Plex sync") }
            }
            if (job.canDelete) {
                OutlinedButton(
                    onClick = { confirmDelete = true },
                    enabled = "job" !in pending,
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this job?") },
            text = {
                Text("Removes this job from history. Downloaded files in your library are kept.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        actions.onDeleteJob()
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            },
        )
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
