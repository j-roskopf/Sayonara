@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.sayonara.app.backend.ytdlp

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.YtDlpStatus
import com.sayonara.app.api.YtDlpUpdateResult
import com.sayonara.app.backend.BackendConfig
import com.sayonara.app.backend.SayonaraDb
import com.sayonara.app.backend.DatabaseFactory
import com.sayonara.app.backend.testing.FakeYtDlp
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class YtDlpTest {
    private fun fake(mode: String = "success"): FakeYtDlp =
        FakeYtDlp(Files.createTempDirectory("fake-ytdlp")).mode(mode).apply {
            search(FakeYtDlp.searchJson(FakeYtDlp.candidate("v1", "Artist - Track", "Artist", 200)))
            metadata(FakeYtDlp.PLAYLIST_METADATA)
        }

    private fun ytDlp(fake: FakeYtDlp, gate: DownloadGate = DownloadGate()) = ProcessYtDlp(
        config = BackendConfig(
            libraryDir = Files.createTempDirectory("lib"),
            stagingDir = Files.createTempDirectory("stage"),
            configDir = Files.createTempDirectory("cfg"),
            ytDlpPath = fake.script.toString(),
            testMode = true,
            processEnv = fake.env(),
        ),
        cookiesFile = { null },
        downloadGate = gate,
    )

    @Test
    fun `reads the version`() = runTest {
        val fake = fake().version("2026.12.99")
        assertEquals("2026.12.99", ytDlp(fake).version())
    }

    @Test
    fun `parses search entries`() = runTest {
        val fake = fake()
        val results = ytDlp(fake).search("Artist - Track Album", 10)
        assertEquals(1, results.size)
        assertEquals("v1", results.first()["id"].toString().trim('"'))
    }

    @Test
    fun `parses dump json`() = runTest {
        val fake = fake()
        val json = ytDlp(fake).dumpJson("https://www.youtube.com/playlist?list=PL1")
        assertEquals(2, json.toString().let { Regex("\"id\"").findAll(it).count() })
    }

    @Test
    fun `flat playlist dump uses the flat fixture`() = runTest {
        val fake = fake().flatPlaylistMetadata(FakeYtDlp.FLAT_PLAYLIST_METADATA)
        val json = ytDlp(fake).dumpJson(
            "https://www.youtube.com/playlist?list=PL1",
            flatPlaylist = true,
        ).jsonObject
        val entry = json["entries"]!!.jsonArray.first().jsonObject
        assertEquals("Test Track One", entry["title"]!!.jsonPrimitive.content)
        assertNull(entry["track_number"])
    }

    @Test
    fun `null dump json output classifies stderr instead of returning JsonNull`() = runTest {
        val fake = fake("null_metadata")
        val error = assertFailsWith<YtDlpException> {
            ytDlp(fake).dumpJson("https://www.youtube.com/playlist?list=OLAK5uy_test")
        }
        assertEquals(YtDlpErrorKind.SignInRequired, error.kind)
    }

    @Test
    fun `downloads an mp3 and reports progress`() = runTest {
        val fake = fake()
        val outDir = Files.createTempDirectory("download")
        val progress = mutableListOf<DownloadProgress>()
        val file = ytDlp(fake).downloadAudio(
            "https://www.youtube.com/watch?v=v1",
            outDir,
            AudioQuality.V0,
        ) { progress += it }
        assertTrue(Files.isRegularFile(file))
        assertTrue(progress.isNotEmpty())
        assertEquals(100L, progress.last().totalBytes)
    }

    @Test
    fun `classifies every error kind`() = runTest {
        val cases = mapOf(
            "forbidden" to YtDlpErrorKind.Forbidden403,
            "signin" to YtDlpErrorKind.SignInRequired,
            "ratelimit" to YtDlpErrorKind.RateLimited,
            "unavailable" to YtDlpErrorKind.Unavailable,
        )
        cases.forEach { (mode, expected) ->
            val fake = fake(mode)
            val error = assertFailsWith<YtDlpException> {
                ytDlp(fake).downloadAudio(
                    "https://www.youtube.com/watch?v=v1",
                    Files.createTempDirectory("download-$mode"),
                    AudioQuality.V0,
                )
            }
            assertEquals(expected, error.kind, mode)
        }
    }

    @Test
    fun `a download timeout destroys the process and reports Timeout`() = runTest {
        val fake = fake("slow")
        val ytDlp = ProcessYtDlp(
            config = BackendConfig(
                libraryDir = Files.createTempDirectory("lib"),
                stagingDir = Files.createTempDirectory("stage"),
                configDir = Files.createTempDirectory("cfg"),
                ytDlpPath = fake.script.toString(),
                testMode = true,
                processEnv = fake.env(),
            ),
            cookiesFile = { null },
            timeouts = YtDlpTimeouts(downloadMillis = 300),
        )
        val error = assertFailsWith<YtDlpException> {
            ytDlp.downloadAudio(
                "https://www.youtube.com/watch?v=v1",
                Files.createTempDirectory("timeout-download"),
                AudioQuality.V0,
            )
        }
        assertEquals(YtDlpErrorKind.Timeout, error.kind)
    }

    @Test
    fun `timeouts are classified`() {
        assertFailsWith<YtDlpException> {
            throw YtDlpErrors.classify("", timedOut = true)
        }.also { assertEquals(YtDlpErrorKind.Timeout, it.kind) }
    }

    @Test
    fun `cancelling the coroutine kills the child process`() = runTest {
        val fake = fake("slow")
        val ytDlp = ytDlp(fake)
        val outDir = Files.createTempDirectory("cancel")
        val job = launch(Dispatchers.IO) {
            ytDlp.downloadAudio("https://www.youtube.com/watch?v=v1", outDir, AudioQuality.V0)
        }
        delay(400)
        job.cancel()
        runCatching { job.join() }
        delay(300)
        val pidFile = fake.scenarioDir.resolve("pid")
        if (Files.isRegularFile(pidFile)) {
            val pid = Files.readString(pidFile).trim().toLongOrNull()
            if (pid != null) {
                val alive = ProcessHandle.of(pid).map { it.isAlive }.orElse(false)
                assertTrue(!alive, "the fake yt-dlp child should be gone")
            }
        }
        assertTrue(
            Files.list(outDir).use { stream -> !stream.anyMatch { it.fileName.toString().endsWith(".mp3") } },
        )
    }

    @Test
    fun `updater success, no-op, failure and force`() = runTest {
        val fake = fake().version("2026.1.1")
        val ytDlp = ytDlp(fake)
        val db = SayonaraDb(DatabaseFactory(testConfig()).openInMemory())
        val store = YtDlpStateStore(db)
        val gate = DownloadGate()
        val updater = YtDlpUpdater(
            config = testConfig(),
            ytDlp = ytDlp,
            store = store,
            gate = gate,
            runPip = {
                Files.writeString(fake.scenarioDir.resolve("version.txt"), "2026.2.2")
                PipResult(0, "", "")
            },
            onStatus = {},
        )
        val updated = updater.update(force = false, jobsRunning = false)
        assertEquals(YtDlpUpdateResult.Updated("2026.1.1", "2026.2.2"), updated.lastResult)

        val noOpUpdater = YtDlpUpdater(
            config = testConfig(),
            ytDlp = ytDlp,
            store = store,
            gate = gate,
            runPip = { PipResult(0, "", "") },
        )
        assertEquals(YtDlpUpdateResult.UpToDate, noOpUpdater.update().lastResult)

        val failing = YtDlpUpdater(
            config = testConfig(),
            ytDlp = ytDlp,
            store = store,
            gate = gate,
            runPip = { PipResult(1, "", "boom") },
        )
        val failed = failing.update()
        assertEquals(YtDlpUpdateResult.Failed("boom"), failed.lastResult)
        assertEquals("2026.2.2", failed.version)

        assertFailsWith<com.sayonara.app.backend.ApiException> {
            failing.update(force = false, jobsRunning = true)
        }
        // force ignores the running-job check
        failing.update(force = true, jobsRunning = true)

        // falls back to stdout when stderr is blank
        val stdoutFailing = YtDlpUpdater(
            config = testConfig(),
            ytDlp = ytDlp,
            store = store,
            gate = gate,
            runPip = { PipResult(1, "Permission denied\n", "") },
        )
        assertEquals(YtDlpUpdateResult.Failed("Permission denied"), stdoutFailing.update().lastResult)
    }

    @Test
    fun `updater emits updating status and cleans up gate if cancelled while waiting`() = runTest {
        val fake = fake().version("2026.1.1")
        val ytDlp = ytDlp(fake)
        val db = SayonaraDb(DatabaseFactory(testConfig()).openInMemory())
        val store = YtDlpStateStore(db)
        val gate = DownloadGate()
        val statuses = mutableListOf<YtDlpStatus>()
        val updater = YtDlpUpdater(
            config = testConfig(),
            ytDlp = ytDlp,
            store = store,
            gate = gate,
            runPip = { PipResult(0, "", "") },
            onStatus = { statuses += it },
        )

        val downloadStarted = CompletableDeferred<Unit>()
        val releaseDownload = CompletableDeferred<Unit>()
        val downloadJob = launch {
            gate.withDownload {
                downloadStarted.complete(Unit)
                releaseDownload.await()
            }
        }
        downloadStarted.await()

        val updateJob = launch {
            updater.update(force = true, jobsRunning = true)
        }
        withContext(Dispatchers.Default) {
            val deadline = System.currentTimeMillis() + 3_000
            while (!updater.updating.value && System.currentTimeMillis() < deadline) {
                delay(10)
            }
        }
        assertTrue(updater.updating.value)
        assertTrue(statuses.any { it.updating })

        updateJob.cancel()
        updateJob.join()
        releaseDownload.complete(Unit)
        downloadJob.join()

        assertFalse(updater.updating.value)
        assertFalse(statuses.last().updating)
        // A new download must not hang after the cancelled update.
        val resumed = gate.withDownload { "ok" }
        assertEquals("ok", resumed)
    }

    @Test
    fun `runPipInstall enforces timeout and terminates hanging pip process`() = runTest {
        val dir = Files.createTempDirectory("hang-pip")
        val script = dir.resolve("pip")
        Files.writeString(
            script,
            """
            #!/bin/sh
            echo "starting pip"
            sleep 30
            """.trimIndent() + "\n",
        )
        Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"))

        val result = YtDlpUpdater.runPipInstall(
            pipPath = script.toString(),
            timeoutMillis = 250,
        )
        assertEquals(-1, result.exitCode)
        assertEquals("pip timed out", result.stderr)
    }

    private fun testConfig() = BackendConfig(
        libraryDir = Files.createTempDirectory("lib"),
        stagingDir = Files.createTempDirectory("stage"),
        configDir = Files.createTempDirectory("cfg"),
        testMode = true,
    )
}
