package com.sayonara.app.backend.publish

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.DuplicateStatus
import com.sayonara.app.api.ExternalIdsDto
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.backend.BackendConfig
import com.sayonara.app.backend.DatabaseFactory
import com.sayonara.app.backend.SayonaraDb
import com.sayonara.app.layout.RelativePath
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class PublishTest {
    private fun root(): Path = Files.createTempDirectory("library")

    private fun staged(): Path {
        val dir = Files.createTempDirectory("staged")
        return dir.resolve("track.mp3").also { Files.writeString(it, "audio") }
    }

    @Test
    fun `same filesystem publish is a move`() = runTest {
        val root = root()
        val destination = MountedPathDestination(root, "002")
        val staged = staged()
        val result = destination.publish(staged, RelativePath("Artist/Album/Track.mp3"), overwrite = false)
        assertTrue(Files.isRegularFile(result.absolutePath))
        assertFalse(Files.exists(staged))
        assertEquals("audio", Files.readString(result.absolutePath))
        assertEquals(5L, result.sizeBytes)
        assertTrue(destination.exists(RelativePath("Artist/Album/Track.mp3")))
    }

    @Test
    fun `cross filesystem publish copies verifies and renames`() = runTest {
        val root = root()
        val destination = MountedPathDestination(root, sameFileStore = { _, _ -> false })
        val staged = staged()
        val result = destination.publish(staged, RelativePath("A/B/C.mp3"), overwrite = false)
        assertTrue(Files.isRegularFile(result.absolutePath))
        assertFalse(Files.exists(staged))
        assertFalse(
            Files.list(result.absolutePath.parent).use { stream ->
                stream.anyMatch { it.fileName.toString().contains(".sayonara-part") }
            },
        )
    }

    @Test
    fun `already exists is rejected unless overwrite`() = runTest {
        val root = root()
        val destination = MountedPathDestination(root)
        val ladder = RelativePath("Artist/Album/Track.mp3")
        destination.publish(staged(), ladder, overwrite = false)
        assertFailsWith<AlreadyExistsException> {
            destination.publish(staged(), ladder, overwrite = false)
        }
        val replacement = staged().also { Files.writeString(it, "new") }
        destination.publish(replacement, ladder, overwrite = true)
        assertEquals("new", Files.readString(root.resolve(ladder.value)))
    }

    @Test
    fun `path escapes through dot dot or symlink are rejected`() = runTest {
        val root = root()
        val destination = MountedPathDestination(root)
        assertFailsWith<PathOutsideLibraryException> {
            destination.exists(RelativePath("../outside.mp3"))
        }
        val outside = Files.createTempDirectory("outside")
        Files.createSymbolicLink(root.resolve("escape"), outside)
        assertFailsWith<PathOutsideLibraryException> {
            destination.exists(RelativePath("escape/track.mp3"))
        }
    }

    @Test
    fun `delete removes the file and prunes empty parents but never the root`() = runTest {
        val root = root()
        val destination = MountedPathDestination(root)
        val rel = RelativePath("Artist/Album/Track.mp3")
        destination.publish(staged(), rel, overwrite = false)
        destination.delete(rel)
        assertFalse(Files.exists(root.resolve(rel.value)))
        assertFalse(Files.exists(root.resolve("Artist")))
        assertTrue(Files.isDirectory(root))
    }

    @Test
    fun `umask is applied to the published file`() = runTest {
        val root = root()
        val destination = MountedPathDestination(root, "077")
        val result = destination.publish(staged(), RelativePath("A/T.mp3"), overwrite = false)
        runCatching {
            assertEquals(
                PosixFilePermissions.fromString("rw-------"),
                Files.getPosixFilePermissions(result.absolutePath),
            )
        }
    }

    @Test
    fun `staging cleanup removes orphaned jobs`() {
        val stagingRoot = Files.createTempDirectory("staging")
        val staging = StagingArea(stagingRoot)
        Files.createDirectories(staging.trackDir("old-job", "track"))
        Files.createDirectories(staging.trackDir("active-job", "track"))
        staging.cleanupOrphans(setOf("active-job"))
        assertFalse(Files.exists(staging.jobDir("old-job")))
        assertTrue(Files.exists(staging.jobDir("active-job")))
    }
}

class DuplicateIndexTest {
    private fun setup(): Triple<SayonaraDb, MountedPathDestination, DuplicateIndex> {
        val config = BackendConfig(
            libraryDir = Files.createTempDirectory("lib"),
            stagingDir = Files.createTempDirectory("stage"),
            configDir = Files.createTempDirectory("cfg"),
            testMode = true,
        )
        val db = SayonaraDb(DatabaseFactory(config).openInMemory())
        val destination = MountedPathDestination(config.libraryDir)
        return Triple(db, destination, DuplicateIndex(db, destination))
    }

    private val metadata = TrackMetadataDto(
        title = "Track",
        artists = "Artist",
        album = "Album",
        externalIds = ExternalIdsDto(spotifyTrackId = "spotify-1", recordingMbid = "mbid-1"),
    )

    @Test
    fun `a file already at the path is a duplicate`() = runTest {
        val (db, destination, index) = setup()
        Files.createDirectories(destination.resolve(RelativePath("Artist/Album/Track.mp3")).parent)
        Files.writeString(destination.resolve(RelativePath("Artist/Album/Track.mp3")), "x")
        val status = index.check(RelativePath("Artist/Album/Track.mp3"), metadata)
        assertTrue(status is DuplicateStatus.ExistsAtPath)
    }

    @Test
    fun `records dedupe by norm key and external ids after a template change`() = runTest {
        val (db, destination, index) = setup()
        val old = RelativePath("Artist/Album/Track.mp3")
        Files.createDirectories(destination.resolve(old).parent)
        Files.writeString(destination.resolve(old), "x")
        index.record(old, metadata, jobId = "job-1", template = "{artist}/{album}/{title}", quality = AudioQuality.V0, sizeBytes = 1)

        val newPath = RelativePath("Other Layout/Track.mp3")
        val byNorm = index.check(newPath, metadata)
        assertTrue(byNorm is DuplicateStatus.PreviouslyPublished)
        assertEquals(old.value, (byNorm as DuplicateStatus.PreviouslyPublished).path)

        val bySpotify = index.check(RelativePath("Elsewhere.mp3"), metadata.copy(title = "Different", album = "Other"))
        assertTrue(bySpotify is DuplicateStatus.PreviouslyPublished)

        val byMbid = index.check(
            RelativePath("Elsewhere2.mp3"),
            TrackMetadataDto(title = "T", artists = "A", externalIds = ExternalIdsDto(recordingMbid = "mbid-1")),
        )
        assertTrue(byMbid is DuplicateStatus.PreviouslyPublished)
    }

    @Test
    fun `a missing file is marked missing and stops counting`() = runTest {
        val (db, destination, index) = setup()
        val rel = RelativePath("Artist/Album/Track.mp3")
        Files.createDirectories(destination.resolve(rel).parent)
        Files.writeString(destination.resolve(rel), "x")
        val record = index.record(rel, metadata, null, "{title}", AudioQuality.V0, 1)
        Files.delete(destination.resolve(rel))
        val status = index.check(RelativePath("Artist/Album/Track.mp3"), metadata)
        assertEquals(DuplicateStatus.None, status)
        assertTrue(index.find(record.id)!!.missing)
    }
}
