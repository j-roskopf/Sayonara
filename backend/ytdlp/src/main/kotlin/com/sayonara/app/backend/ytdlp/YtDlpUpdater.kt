package com.sayonara.app.backend.ytdlp

import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.api.YtDlpStatus
import com.sayonara.app.api.YtDlpUpdateResult
import com.sayonara.app.backend.BackendConfig
import com.sayonara.app.backend.SayonaraDb
import com.sayonara.app.backend.Time
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.random.Random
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
    private val runPip: suspend () -> PipResult = { runPipInstall(config.pipPath) },
    private val onStatus: (YtDlpStatus) -> Unit = {},
    private val clock: () -> String = Time::nowIso,
    private val random: Random = Random.Default,
) {
    private val _updating = MutableStateFlow(false)
    val updating: StateFlow<Boolean> = _updating.asStateFlow()

    suspend fun currentStatus(): YtDlpStatus {
        val stored = store.load(_updating.value)
        if (stored.version == null) {
            val detected = runCatching { ytDlp.version() }.getOrNull()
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
        if (_updating.value) {
            while (_updating.value) delay(100)
            return currentStatus()
        }
        _updating.value = true
        gate.pauseAndWaitIdle()
        try {
            val before = runCatching { ytDlp.version() }.getOrNull()
            val result = runCatching { runPip() }
            val after = runCatching { ytDlp.version() }.getOrNull()
            val updateResult: YtDlpUpdateResult = result.fold(
                onSuccess = { pip ->
                    when {
                        pip.exitCode != 0 -> YtDlpUpdateResult.Failed(
                            pip.stderr.lineSequence().lastOrNull { it.isNotBlank() }?.trim()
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
            return status
        } finally {
            gate.resume()
            _updating.value = false
        }
    }

    /** Launches the daily idle check. The random minute is chosen once per app run. */
    fun startDaily(scope: CoroutineScope, jobsRunning: () -> Boolean) {
        if (!config.autoUpdate) return
        scope.launch {
            while (true) {
                val waitMinutes = random.nextInt(0, 24 * 60).coerceAtLeast(1)
                delay(waitMinutes * 60_000L)
                if (!jobsRunning()) {
                    runCatching { update(force = false, jobsRunning = jobsRunning()) }
                }
            }
        }
    }

    companion object {
        suspend fun runPipInstall(pipPath: String): PipResult = kotlinx.coroutines.withContext(
            kotlinx.coroutines.Dispatchers.IO,
        ) {
            val process = ProcessBuilder(listOf(pipPath, "install", "-U", "yt-dlp[default]"))
                .redirectErrorStream(false)
                .start()
            val stdout = process.inputStream.bufferedReader().readText()
            val stderr = process.errorStream.bufferedReader().readText()
            if (!process.waitFor(10, TimeUnit.MINUTES)) {
                process.destroyForcibly()
                return@withContext PipResult(-1, stdout, "pip timed out")
            }
            PipResult(process.exitValue(), stdout, stderr)
        }
    }
}
