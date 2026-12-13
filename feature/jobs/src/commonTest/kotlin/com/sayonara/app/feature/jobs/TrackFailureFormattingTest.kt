package com.sayonara.app.feature.jobs

import com.sayonara.app.api.ApiErrorCodes
import com.sayonara.app.api.JobTrackDto
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.api.TrackState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrackFailureFormattingTest {
    private fun failedTrack(index: Int, state: TrackState.Failed) = JobTrackDto(
        id = "track-$index",
        index = index,
        selected = true,
        metadata = TrackMetadataDto(title = "Track $index", artists = "Artist"),
        plannedPath = "Artist/Album/$index.mp3",
        state = state,
    )

    @Test
    fun `legacy bare path failure is formatted as a clear permission error`() {
        val formatted = formatTrackFailure(
            TrackState.Failed(
                code = ApiErrorCodes.Internal,
                message = "/music/Zach Bryan/Young Manhood and Other Donatable Organs",
                hint = null,
            ),
        )
        assertEquals("Permission error", formatted.category)
        assertEquals(
            "Could not write to /music/Zach Bryan/Young Manhood and Other Donatable Organs.",
            formatted.message,
        )
        assertNotNull(formatted.hint)
        assertTrue(formatted.hint.contains("PUID/PGID"))
    }

    @Test
    fun `permission and download failures get clear categories`() {
        val perm = formatTrackFailure(
            TrackState.Failed(
                code = ApiErrorCodes.Internal,
                message = "Permission denied writing to /music/Artist/Album.",
                hint = "Check PUID/PGID.",
            ),
        )
        assertEquals("Permission error", perm.category)
        assertEquals("Permission denied writing to /music/Artist/Album.", perm.message)
        assertEquals("Check PUID/PGID.", perm.hint)

        val yt = formatTrackFailure(
            TrackState.Failed(
                code = ApiErrorCodes.YtDlpError,
                message = "SignInRequired: Sign in to confirm",
                hint = "Upload a cookies.txt in Settings › Credentials.",
            ),
        )
        assertEquals("Download error", yt.category)
        assertEquals("SignInRequired: Sign in to confirm", yt.message)
        assertEquals("Upload a cookies.txt in Settings › Credentials.", yt.hint)
    }

    @Test
    fun `summarizeJobFailures summarizes shared errors for multiple failed tracks`() {
        val error = TrackState.Failed(
            code = ApiErrorCodes.Internal,
            message = "Permission denied writing to /music/Zach Bryan/Album.",
            hint = "Check the server's PUID/PGID and folder permissions or ACLs on the music share.",
        )
        assertNull(summarizeJobFailures(listOf(failedTrack(0, error))))

        val summary = summarizeJobFailures(listOf(failedTrack(0, error), failedTrack(1, error)))
        assertNotNull(summary)
        assertEquals("Permission error", summary.category)
        assertTrue(summary.message.startsWith("2 tracks failed:"))
        assertEquals(error.hint, summary.hint)
    }

    @Test
    fun `summarizeJobFailures handles mixed errors`() {
        val perm = TrackState.Failed(ApiErrorCodes.Internal, "Permission denied writing to /music/a.", "Check ACLs.")
        val rate = TrackState.Failed(ApiErrorCodes.YtDlpError, "RateLimited: HTTP Error 429", "Wait a little.")
        val summary = summarizeJobFailures(listOf(failedTrack(0, perm), failedTrack(1, rate)))
        assertNotNull(summary)
        assertEquals("Multiple errors", summary.category)
        assertTrue(summary.message.contains("2 tracks failed"))
        assertNull(summary.hint)
    }
}
