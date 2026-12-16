package com.sayonara.app.data.server

import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobSummaryDto
import com.sayonara.app.platform.BackgroundJobPlatform
import com.sayonara.app.platform.BackgroundJobProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coordinates live job streaming and platform background notifications (Android foreground
 * service, Desktop taskbar/tray/OS alerts, iOS background refresh/local notifications, Web
 * tab title/Browser Notifications).
 *
 * Lifecycle is explicit: nothing launches in `init`. Call [attachUi], [detachUi],
 * [onConnected], and [onDisconnected] from the application shell.
 */
class BackgroundJobMonitor(
    private val jobs: JobsRepository,
    private val submissions: JobSubmissionManager,
    private val platform: BackgroundJobPlatform,
    private val appScope: CoroutineScope,
) {
    private val tracker = BackgroundJobTracker()
    private val stateMutex = Mutex()

    private val _progress = MutableStateFlow<BackgroundJobProgress?>(null)
    val progress: StateFlow<BackgroundJobProgress?> = _progress.asStateFlow()

    private val detailFetchInFlight = MutableStateFlow<Set<String>>(emptySet())

    private var uiAttached = false
    private var connected = false
    private var monitorJob: Job? = null

    val hasActiveWork: Boolean
        get() = _progress.value != null

    fun attachUi(isConnected: Boolean) {
        uiAttached = true
        connected = isConnected
        if (isConnected) {
            ensureStarted()
        }
    }

    fun detachUi() {
        uiAttached = false
        if (!hasActiveWork) {
            stopInternal(clearProgress = true)
        }
    }

    fun onConnected() {
        connected = true
        ensureStarted()
    }

    fun onDisconnected() {
        connected = false
        submissions.reset()
        stopInternal(clearProgress = true)
        tracker.reset()
    }

    suspend fun cancelJob(jobId: String) {
        jobs.cancel(jobId)
    }

    /**
     * One-shot refresh used by OS background refresh hooks (such as iOS `BGAppRefreshTask`)
     * to check server state while suspended, deliver any completion/review alerts, and report
     * whether active jobs still remain.
     */
    suspend fun refreshOnce(): Boolean {
        return try {
            jobs.refresh()
            stateMutex.withLock {
                val snapshot = tracker.update(
                    jobs = jobs.jobs.value,
                    details = jobs.jobDetails.value,
                    submission = submissions.state.value.activity,
                    resolveProgress = jobs.resolveProgress.value,
                    submittedJobIds = submissions.trackedJobIds.value,
                    initialListLoaded = jobs.hasLoadedInitialList.value,
                )
                applySnapshotLocked(snapshot)
                snapshot.hasActiveWork
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            hasActiveWork
        }
    }

    private fun ensureStarted() {
        jobs.start()
        if (monitorJob?.isActive == true) return
        monitorJob = appScope.launch {
            combine(
                jobs.jobs,
                jobs.jobDetails,
                submissions.state,
                jobs.resolveProgress,
                jobs.hasLoadedInitialList,
            ) { jobList, details, submissionState, resolveProgress, loaded ->
                MonitorInputs(
                    jobs = jobList,
                    details = details,
                    submission = submissionState.activity,
                    resolveProgress = resolveProgress,
                    initialListLoaded = loaded,
                )
            }.collect { inputs ->
                val snapshot = stateMutex.withLock {
                    val computed = tracker.update(
                        jobs = inputs.jobs,
                        details = inputs.details,
                        submission = inputs.submission,
                        resolveProgress = inputs.resolveProgress,
                        submittedJobIds = submissions.trackedJobIds.value,
                        initialListLoaded = inputs.initialListLoaded,
                    )
                    applySnapshotLocked(computed)
                    computed
                }
                fetchMissingActiveJobDetails(snapshot.activeJobIds, inputs.details)
                if (!uiAttached && !snapshot.hasActiveWork) {
                    stopInternal(clearProgress = false)
                }
            }
        }
    }

    private fun applySnapshotLocked(snapshot: BackgroundJobSnapshot) {
        snapshot.handledSubmittedJobIds.forEach(submissions::clearTrackedJob)
        snapshot.alerts.forEach(platform::postAlert)
        val previous = _progress.value
        if (previous == null && snapshot.progress != null && uiAttached) {
            platform.prepareForBackgroundWork()
        }
        if (previous != snapshot.progress) {
            _progress.value = snapshot.progress
            platform.updateProgress(snapshot.progress)
        }
    }

    private fun fetchMissingActiveJobDetails(
        activeJobIds: Set<String>,
        details: Map<String, JobDto>,
    ) {
        for (jobId in activeJobIds) {
            if (jobId !in details && markDetailFetchStarted(jobId)) {
                appScope.launch {
                    try {
                        jobs.loadJob(jobId)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Throwable) {
                        // Summary counts remain available even if detail fetch fails.
                    } finally {
                        detailFetchInFlight.update { it - jobId }
                    }
                }
            }
        }
    }

    private fun markDetailFetchStarted(jobId: String): Boolean {
        var added = false
        detailFetchInFlight.update { current ->
            if (jobId in current) {
                added = false
                current
            } else {
                added = true
                current + jobId
            }
        }
        return added
    }

    private fun stopInternal(clearProgress: Boolean) {
        monitorJob?.cancel()
        monitorJob = null
        jobs.stop()
        if (clearProgress && _progress.value != null) {
            _progress.value = null
            platform.updateProgress(null)
        }
    }

    private data class MonitorInputs(
        val jobs: List<JobSummaryDto>,
        val details: Map<String, JobDto>,
        val submission: JobSubmissionActivity,
        val resolveProgress: String?,
        val initialListLoaded: Boolean,
    )
}
