package com.sayonara.app.backend.jobs

import com.sayonara.app.api.JobState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JobStateMachineTest {
    private val allowed = mapOf(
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

    @Test
    fun `every allowed transition is accepted`() {
        allowed.forEach { (from, tos) ->
            assertEquals(tos, JobStateMachine.allowedFrom(from), from.name)
            tos.forEach { to -> assertTrue(JobStateMachine.canTransition(from, to), "$from -> $to") }
        }
    }

    @Test
    fun `every disallowed transition is rejected`() {
        JobState.entries.forEach { from ->
            JobState.entries.forEach { to ->
                if (to !in allowed.getValue(from)) {
                    assertFalse(JobStateMachine.canTransition(from, to), "$from -> $to")
                }
            }
        }
    }

    @Test
    fun `terminal states stay terminal`() {
        listOf(JobState.Completed, JobState.CompletedWithIssues, JobState.Failed, JobState.Cancelled)
            .forEach { state ->
                assertTrue(state.isTerminal)
                assertTrue(JobStateMachine.allowedFrom(state).isEmpty())
            }
    }
}
