package com.sayonara.app.platform

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

sealed interface JobNotificationTarget {
    data object JobsList : JobNotificationTarget
    data class JobDetail(val jobId: String) : JobNotificationTarget
}

/**
 * Single-consumer navigation handoff from OS notifications (Android notification tap,
 * iOS UNUserNotificationCenter delegate, Desktop tray).
 */
object JobNavigationInbox {
    private val _targets = Channel<JobNotificationTarget>(Channel.BUFFERED)
    val targets: Flow<JobNotificationTarget> = _targets.receiveAsFlow()

    fun open(target: JobNotificationTarget) {
        _targets.trySend(target)
    }
}

data class BackgroundJobProgress(
    val title: String,
    val detail: String,
    val completed: Int,
    val total: Int,
    val indeterminate: Boolean,
    val activeJobCount: Int,
    val primaryJobId: String?,
    val canCancelPrimaryJob: Boolean,
)

enum class BackgroundJobAlertKind {
    Completed,
    CompletedWithIssues,
    NeedsReview,
    Failed,
}

data class BackgroundJobAlert(
    val jobId: String,
    val kind: BackgroundJobAlertKind,
    val title: String,
    val body: String,
)

/**
 * Semantic platform boundary for keeping long-running resolve/download tracking alive
 * outside the UI and surfacing progress or completion alerts in the platform-native way.
 */
interface BackgroundJobPlatform {
    /**
     * Request platform notification permission or background readiness on an explicit
     * user action (resolving or starting a job). Best-effort and non-blocking.
     */
    fun prepareForBackgroundWork() {}

    /**
     * Reflect ongoing work (resolving/starting or active server jobs).
     * Passing null marks the app idle so foreground services or progress indicators stop.
     */
    fun updateProgress(progress: BackgroundJobProgress?)

    /** Deliver a completion, failure, or manual-review alert for a job. */
    fun postAlert(alert: BackgroundJobAlert)

    /**
     * Request a short OS background execution grace window for an in-flight network call
     * (e.g. iOS beginBackgroundTask). Returns a release callback safe to call once or more.
     */
    fun beginShortBackgroundWork(name: String): () -> Unit = {}
}

expect fun createBackgroundJobPlatform(): BackgroundJobPlatform
