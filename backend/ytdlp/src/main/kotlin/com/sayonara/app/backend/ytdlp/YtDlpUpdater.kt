package com.sayonara.app.backend.ytdlp

import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.api.YtDlpStatus
import com.sayonara.app.api.YtDlpUpdateResult
import com.sayonara.app.backend.BackendConfig
import com.sayonara.app.backend.SayonaraDb
import com.sayonara.app.backend.Time
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json

class YtDlpStateStore(
    private val db: SayonaraDb,
    private val json: Json = SayonaraJson,
) {
    fun load(updating: Boolean = false): YtDlpStatus = db.withDb { database ->
        val row = database.ytDlpQueries.getYtDlpState().executeAsOneOrNull()
        if (row == null) {
            YtDlpStatus(updating = updating)
        } else {
            YtDlpStatus(
                version = row.version,
                lastCheckAt = row.last_check_at,
                lastResult = row.last_result?.let {
                    runCatching { json.decodeFromString(YtDlpUpdateResult.serializer(), it) }.getOrNull()
                },
                updating = updating,
            )
        }
    }

    fun save(status: YtDlpStatus) {
        db.withDb { database ->
            database.ytDlpQueries.upsertYtDlpState(
                status.version,
                status.lastCheckAt,
                status.lastResult?.let { json.encodeToString(YtDlpUpdateResult.serializer(), it) },
            )
        }
    }
}

data class PipResult(val exitCode: Int, val stdout: String, val stderr: String)

/**
 * Daily + manual yt-dlp updates. A failed update leaves the current binary and version in
 * place, and only records a warning in the status.
 */
class YtDlpUpdater(
    private val config: BackendConfig,
    private val ytDlp: YtDlp,
    private val store: YtDlpStateStore,
    private val gate: DownloadGate,
    private val runPip: suspend () -> PipResult = {
        runPipInstall(
            pipPath = config.pipPath,
            processEnv = config.processEnv,
        )
    },
    private val onStatus: (YtDlpStatus) -> Unit = {},
    private val clock: () -> String = Time::nowIso,
    private val random: Random = Random.Default,
) {
    private val _updating = MutableStateFlow(false)
    val updating: StateFlow<Boolean> = _updating.asStateFlow()

    suspend fun currentStatus(): YtDlpStatus {
        val stored = store.load(_updating.value)
        if (stored.version == null) {
            val detected = safeVersion()
            if (detected != null) {
                val updated = stored.copy(version = detected)
                store.save(updated)
                return updated
            }
        }
        return stored
    }

    suspend fun update(force: Boolean = false, jobsRunning: Boolean = false): YtDlpStatus {
        if (!force && jobsRunning) {
            com.sayonara.app.backend.jobsRunning()
        }
        if (!_updating.compareAndSet(expect = false, update = true)) {
            _updating.first { !it }
            return currentStatus()
        }
        var emittedFinalStatus = false
        try {
            onStatus(store.load(updating = true))
            gate.pauseAndWaitIdle()
            val before = safeVersion()
            val result: Result<PipResult> = try {
                Result.success(runPip())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Result.failure(error)
            }
            val after = safeVersion()
            val updateResult: YtDlpUpdateResult = result.fold(
                onSuccess = { pip ->
                    when {
                        pip.exitCode != 0 -> YtDlpUpdateResult.Failed(
                            pip.stderr.lineSequence().lastOrNull { it.isNotBlank() }?.trim()
                                ?: pip.stdout.lineSequence().lastOrNull { it.isNotBlank() }?.trim()
                                ?: "pip exited with ${pip.exitCode}",
                        )
                        before != null && after != null && before == after -> YtDlpUpdateResult.UpToDate
                        else -> YtDlpUpdateResult.Updated(before, after ?: before ?: "unknown")
                    }
                },
                onFailure = { error ->
                    YtDlpUpdateResult.Failed(error.message ?: "Update failed")
                },
            )
            val status = YtDlpStatus(
                version = after ?: before,
                lastCheckAt = clock(),
                lastResult = updateResult,
                updating = false,
            )
            store.save(status)
            onStatus(status)
            emittedFinalStatus = true
            return status
        } finally {
            gate.resume()
            _updating.value = false
            if (!emittedFinalStatus) {
                runCatching { onStatus(store.load(updating = false)) }
            }
        }
    }

    private suspend fun safeVersion(): String? = try {
        ytDlp.version()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    /** Launches the daily idle check. The random minute is chosen once per app run. */
    fun startDaily(scope: CoroutineScope, jobsRunning: () -> Boolean) {
        if (!config.autoUpdate) return
        scope.launch {
            while (true) {
                val waitMinutes = random.nextInt(0, 24 * 60).coerceAtLeast(1)
                delay(waitMinutes * 60_000L)
                if (!jobsRunning()) {
                    try {
                        update(force = false, jobsRunning = jobsRunning())
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Daily update errors are recorded in status by update(); keep the loop alive.
                    }
                }
            }
        }
    }

    companion object {
        const val DefaultPipTimeoutMillis: Long = 10 * 60_000L

        suspend fun runPipInstall(
            pipPath: String,
            processEnv: Map<String, String> = emptyMap(),
            timeoutMillis: Long = DefaultPipTimeoutMillis,
        ): PipResult = withContext(Dispatchers.IO) {
            val process = ProcessBuilder(
                listOf(
                    pipPath,
                    "install",
                    "--no-cache-dir",
                    "--disable-pip-version-check",
                    "--timeout",
                    "30",
                    "--retries",
                    "2",
                    "-U",
                    "yt-dlp[default]",
                ),
            )
                .redirectErrorStream(false)
                .apply { environment().putAll(processEnv) }
                .start()
            val stdout = BoundedBuffer(256 * 1024)
            val stderr = BoundedBuffer(256 * 1024)
            try {
                coroutineScope {
                    val stdoutJob = launch {
                        process.inputStream.use { stream -> stdout.copyFrom(stream) }
                    }
                    val stderrJob = launch {
                        process.errorStream.use { stream -> stderr.copyFrom(stream) }
                    }
                    withTimeout(timeoutMillis) {
                        suspendCancellableCoroutine { continuation ->
                            process.onExit().whenComplete { _, _ ->
                                if (continuation.isActive) continuation.resume(Unit)
                            }
                            continuation.invokeOnCancellation {
                                destroyProcessTree(process)
                            }
                        }
                    }
                    stdoutJob.join()
                    stderrJob.join()
                }
                PipResult(process.exitValue(), stdout.text(), stderr.text())
            } catch (_: TimeoutCancellationException) {
                destroyProcessTree(process)
                PipResult(-1, stdout.text(), "pip timed out")
            } catch (cancelled: CancellationException) {
                destroyProcessTree(process)
                throw cancelled
            }
        }

        private fun destroyProcessTree(process: Process) {
            runCatching {
                process.descendants().forEach { child -> child.destroyForcibly() }
                process.destroyForcibly()
            }
            runCatching { process.waitFor(5, TimeUnit.SECONDS) }
        }
    }
}
