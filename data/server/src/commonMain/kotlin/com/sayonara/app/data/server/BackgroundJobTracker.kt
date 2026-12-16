package com.sayonara.app.data.server

import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobSummaryDto
import com.sayonara.app.api.TrackState
import com.sayonara.app.platform.BackgroundJobAlert
import com.sayonara.app.platform.BackgroundJobAlertKind
import com.sayonara.app.platform.BackgroundJobProgress

data class BackgroundJobSnapshot(
    val progress: BackgroundJobProgress?,
    val alerts: List<BackgroundJobAlert>,
    val activeJobIds: Set<String>,
    val handledSubmittedJobIds: Set<String>,
) {
    val hasActiveWork: Boolean
        get() = progress != null
}

/**
 * Pure state machine that derives ongoing progress and one-shot transition alerts from the
 * current list of jobs, loaded job details, and in-flight client submissions.
 */
class BackgroundJobTracker {
    private val knownStates = mutableMapOf<String, JobState>()
    private var seeded = false

    fun reset() {
        knownStates.clear()
        seeded = false
    }

    fun update(
        jobs: List<JobSummaryDto>,
        details: Map<String, JobDto>,
        submission: JobSubmissionActivity,
        resolveProgress: String?,
        submittedJobIds: Set<String>,
        initialListLoaded: Boolean,
    ): BackgroundJobSnapshot {
        val alerts = mutableListOf<BackgroundJobAlert>()
        val handledSubmitted = mutableSetOf<String>()

        if (!seeded && initialListLoaded) {
            // Seed existing server jobs without firing alerts for historical completed/failed jobs,
            // except jobs the user explicitly submitted during this session.
            for (job in jobs) {
                val display = job.effectiveState()
                if (job.id in submittedJobIds && display.isAlertState()) {
                    alerts += buildAlert(job, display)
                    handledSubmitted += job.id
                }
                knownStates[job.id] = display
            }
            seeded = true
        } else {
            val presentIds = HashSet<String>(jobs.size)
            for (job in jobs) {
                presentIds += job.id
                val display = job.effectiveState()
                val previous = knownStates[job.id]
                val wasActive = previous == JobState.Queued ||
                    previous == JobState.Running ||
                    job.id in submittedJobIds
                val transitioned = previous != display
                if (wasActive && transitioned && display.isAlertState()) {
                    alerts += buildAlert(job, display)
                    handledSubmitted += job.id
                } else if (job.id in submittedJobIds && display == JobState.Cancelled) {
                    handledSubmitted += job.id
                }
                knownStates[job.id] = display
            }
            if (seeded) {
                knownStates.keys.retainAll(presentIds)
            }
        }

        val activeJobs = jobs.filter { it.state == JobState.Running || it.state == JobState.Queued }
        val activeJobIds = activeJobs.map { it.id }.toSet()
        val progress = buildProgress(activeJobs, details, submission, resolveProgress)

        return BackgroundJobSnapshot(
            progress = progress,
            alerts = alerts,
            activeJobIds = activeJobIds,
            handledSubmittedJobIds = handledSubmitted,
        )
    }

    private fun buildProgress(
        activeJobs: List<JobSummaryDto>,
        details: Map<String, JobDto>,
        submission: JobSubmissionActivity,
        resolveProgress: String?,
    ): BackgroundJobProgress? {
        if (activeJobs.isNotEmpty()) {
            val primary = activeJobs.firstOrNull { it.state == JobState.Running } ?: activeJobs.first()
            val primaryTitle = primary.displayTitle()
            val title = if (activeJobs.size > 1) {
                "$primaryTitle (+${activeJobs.size - 1} more)"
            } else {
                primaryTitle
            }
            val counts = primary.counts
            val total = counts.total
            val done = (counts.published + counts.skipped + counts.failed + counts.cancelled)
                .coerceIn(0, total.coerceAtLeast(0))
            val activeTrack = details[primary.id]?.activeTrackLabel()
            val detail = when {
                submission !is JobSubmissionActivity.Idle && activeTrack != null ->
                    "$done/$total · $activeTrack"
                activeTrack != null && total > 0 ->
                    "$done/$total · $activeTrack"
                activeTrack != null ->
                    activeTrack
                primary.state == JobState.Queued && total > 0 ->
                    "Queued · $total track${if (total == 1) "" else "s"}"
                primary.state == JobState.Queued ->
                    "Queued on server…"
                total > 0 ->
                    "$done/$total tracks · ${counts.published} published"
                else ->
                    "Downloading on server…"
            }
            val indeterminate = total <= 0 || (primary.state == JobState.Queued && done == 0)
            return BackgroundJobProgress(
                title = title,
                detail = detail,
                completed = done,
                total = total,
                indeterminate = indeterminate,
                activeJobCount = activeJobs.size,
                primaryJobId = primary.id,
                canCancelPrimaryJob = true,
            )
        }

        return when (submission) {
            JobSubmissionActivity.Idle -> null
            is JobSubmissionActivity.Resolving -> BackgroundJobProgress(
                title = submission.label,
                detail = resolveProgress?.takeIf { it.isNotBlank() }
                    ?: if (submission.autoStart) "Resolving and starting job on server…" else "Resolving tracks on server…",
                completed = 0,
                total = 0,
                indeterminate = true,
                activeJobCount = 1,
                primaryJobId = null,
                canCancelPrimaryJob = false,
            )
            is JobSubmissionActivity.UploadingCsv -> BackgroundJobProgress(
                title = "Uploading ${submission.filename}",
                detail = resolveProgress?.takeIf { it.isNotBlank() } ?: "Resolving CSV tracks on server…",
                completed = 0,
                total = 0,
                indeterminate = true,
                activeJobCount = 1,
                primaryJobId = null,
                canCancelPrimaryJob = false,
            )
            is JobSubmissionActivity.Starting -> BackgroundJobProgress(
                title = submission.label,
                detail = "Starting job on server…",
                completed = 0,
                total = 0,
                indeterminate = true,
                activeJobCount = 1,
                primaryJobId = submission.jobId,
                canCancelPrimaryJob = false,
            )
        }
    }

    private fun buildAlert(job: JobSummaryDto, state: JobState): BackgroundJobAlert {
        val jobTitle = job.displayTitle()
        val counts = job.counts
        return when (state) {
            JobState.Completed -> {
                val body = when {
                    counts.skipped > 0 && counts.published > 0 ->
                        "$jobTitle — ${counts.published} published, ${counts.skipped} skipped"
                    counts.total > 0 ->
                        "$jobTitle — ${counts.published}/${counts.total} tracks published"
                    else ->
                        "$jobTitle finished."
                }
                BackgroundJobAlert(
                    jobId = job.id,
                    kind = BackgroundJobAlertKind.Completed,
                    title = "Download complete",
                    body = body,
                )
            }
            JobState.CompletedWithIssues -> {
                val parts = buildList {
                    if (counts.published > 0) add("${counts.published} published")
                    if (counts.failed > 0) add("${counts.failed} failed")
                    if (counts.unfinishedRunnable > 0) add("${counts.unfinishedRunnable} pending")
                }
                val summary = if (parts.isEmpty()) "Finished with issues" else parts.joinToString(", ")
                BackgroundJobAlert(
                    jobId = job.id,
                    kind = BackgroundJobAlertKind.CompletedWithIssues,
                    title = "Completed with issues",
                    body = "$jobTitle — $summary",
                )
            }
            JobState.AwaitingReview -> {
                val count = counts.needsReview.coerceAtLeast(1)
                BackgroundJobAlert(
                    jobId = job.id,
                    kind = BackgroundJobAlertKind.NeedsReview,
                    title = "Needs review",
                    body = "$jobTitle — $count track${if (count == 1) "" else "s"} waiting for review",
                )
            }
            else -> BackgroundJobAlert(
                jobId = job.id,
                kind = BackgroundJobAlertKind.Failed,
                title = "Download failed",
                body = "$jobTitle failed.",
            )
        }
    }

    private fun JobSummaryDto.effectiveState(): JobState =
        if (state == JobState.Completed && counts.unfinishedRunnable > 0) {
            JobState.CompletedWithIssues
        } else {
            state
        }

    private fun JobState.isAlertState(): Boolean =
        this == JobState.Completed ||
            this == JobState.CompletedWithIssues ||
            this == JobState.Failed ||
            this == JobState.AwaitingReview

    private fun JobSummaryDto.displayTitle(): String =
        source.title?.trim()?.takeIf { it.isNotEmpty() } ?: source.kind.name

    private fun JobDto.activeTrackLabel(): String? {
        val downloading = tracks.firstOrNull { it.state is TrackState.Downloading }
        if (downloading != null) return "Downloading ${downloading.metadata.title}"
        val publishing = tracks.firstOrNull { it.state === TrackState.Publishing || it.state === TrackState.Tagging }
        if (publishing != null) return "Finishing ${publishing.metadata.title}"
        val matching = tracks.firstOrNull { it.state === TrackState.Matching }
        if (matching != null) return "Matching ${matching.metadata.title}"
        return null
    }
}
