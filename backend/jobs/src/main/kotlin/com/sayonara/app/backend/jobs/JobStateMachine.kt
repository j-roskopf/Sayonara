package com.sayonara.app.backend.jobs

import com.sayonara.app.api.JobState

/** The job lifecycle from SPEC §7.10 R1. */
object JobStateMachine {
    private val transitions: Map<JobState, Set<JobState>> = mapOf(
        JobState.Draft to setOf(JobState.Queued, JobState.Cancelled),
        JobState.Queued to setOf(JobState.Running, JobState.Cancelled, JobState.Failed),
        JobState.Running to setOf(
            JobState.Completed,
            JobState.CompletedWithIssues,
            JobState.AwaitingReview,
            JobState.Failed,
            JobState.Cancelled,
        ),
        JobState.AwaitingReview to setOf(
            JobState.Running,
            JobState.Completed,
            JobState.CompletedWithIssues,
            JobState.Cancelled,
        ),
        JobState.Completed to emptySet(),
        JobState.CompletedWithIssues to emptySet(),
        JobState.Failed to emptySet(),
        JobState.Cancelled to emptySet(),
    )

    fun allowedFrom(state: JobState): Set<JobState> = transitions[state].orEmpty()

    fun canTransition(from: JobState, to: JobState): Boolean = to in allowedFrom(from)

    fun requireTransition(from: JobState, to: JobState) {
        require(canTransition(from, to)) { "Illegal job transition $from -> $to" }
    }
}
