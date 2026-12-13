package com.sayonara.app.backend.jobs

import com.sayonara.app.api.ApiErrorCodes
import com.sayonara.app.backend.ytdlp.YtDlpErrorKind
import com.sayonara.app.backend.ytdlp.YtDlpException
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.FileSystemException
import java.nio.file.NoSuchFileException
import java.nio.file.ReadOnlyFileSystemException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrackFailureTest {
    @Test
    fun `access denied produces permission message and PUID hint`() {
        val failure = describeTrackFailure(
            AccessDeniedException("/music/Zach Bryan/Young Manhood and Other Donatable Organs"),
        )
        assertEquals(ApiErrorCodes.Internal, failure.code)
        assertEquals(
            "Permission denied writing to /music/Zach Bryan/Young Manhood and Other Donatable Organs.",
            failure.message,
        )
        assertNotNull(failure.hint)
        assertTrue(failure.hint.contains("PUID/PGID"))
    }

    @Test
    fun `read-only filesystem produces actionable message and hint`() {
        val failure = describeTrackFailure(ReadOnlyFileSystemException())
        assertEquals(ApiErrorCodes.Internal, failure.code)
        assertTrue(failure.message.contains("read-only"))
        assertNotNull(failure.hint)
    }

    @Test
    fun `other filesystem and io exceptions include context`() {
        val missing = describeTrackFailure(NoSuchFileException("/staging/track.mp3"))
        assertTrue(missing.message.contains("Path not found: /staging/track.mp3"))
        assertNotNull(missing.hint)

        val exists = describeTrackFailure(FileAlreadyExistsException("/music/Artist/Album"))
        assertTrue(exists.message.contains("already exists at /music/Artist/Album"))
        assertNotNull(exists.hint)

        val fs = describeTrackFailure(FileSystemException("/music/a.mp3", null, "No space left on device"))
        assertTrue(fs.message.contains("No space left on device"))
        assertTrue(fs.message.contains("/music/a.mp3"))
        assertNotNull(fs.hint)

        val io = describeTrackFailure(IOException("Broken pipe"))
        assertEquals("I/O error: Broken pipe", io.message)
        assertNotNull(io.hint)
    }

    @Test
    fun `ytdlp and generic exceptions preserve details`() {
        val yt = describeTrackFailure(YtDlpException(YtDlpErrorKind.SignInRequired, "Sign in to confirm"))
        assertEquals(ApiErrorCodes.YtDlpError, yt.code)
        assertEquals("SignInRequired: Sign in to confirm", yt.message)
        assertNotNull(yt.hint)

        val generic = describeTrackFailure(IllegalStateException("Unexpected state"))
        assertEquals(ApiErrorCodes.Internal, generic.code)
        assertEquals("IllegalStateException: Unexpected state", generic.message)
        assertNull(generic.hint)
    }
}
