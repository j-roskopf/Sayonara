package com.sayonara.app.backend.ytdlp

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.backend.BackendConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Runs the yt-dlp binary with an argv list. There is never a shell, so user strings are only
 * ever single arguments.
 */
data class YtDlpTimeouts(
    val metadataMillis: Long = 4 * 60_000,
    val searchMillis: Long = 60_000,
    val downloadMillis: Long = 15 * 60_000,
)

class ProcessYtDlp(
    private val config: BackendConfig,
    private val cookiesFile: () -> Path?,
    private val politeMode: () -> Boolean = { false },
    private val executable: String = config.ytDlpPath,
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val downloadGate: DownloadGate = DownloadGate(),
    private val timeouts: YtDlpTimeouts = YtDlpTimeouts(),
) : YtDlp {
    override suspend fun version(): String =
        processRunner(listOf(executable, "--version"), timeoutMillis = 30_000).stdout.trim()

    override suspend fun dumpJson(
        url: String,
        flatPlaylist: Boolean,
        playlistEnd: Int?,
    ): JsonElement {
        val args = buildList {
            add(executable)
            add("--dump-single-json")
            add("--ignore-errors")
            add("--no-warnings")
            if (flatPlaylist) add("--flat-playlist")
            if (playlistEnd != null) {
                add("--playlist-end")
                add(playlistEnd.toString())
            }
            addCookies(this)
            add(url)
        }
        val result = processRunner(args, timeoutMillis = timeouts.metadataMillis)
        val output = result.stdout.trim()
        if (output.isEmpty()) {
            throw YtDlpErrors.classify(result.stderr)
        }
        val parsed = runCatching { json.parseToJsonElement(output) }
            .getOrElse { throw YtDlpException(YtDlpErrorKind.Unknown, "Could not parse yt-dlp metadata.") }
        if (parsed is JsonNull) {
            throw YtDlpErrors.classify(result.stderr)
        }
        return parsed
    }

    override suspend fun search(query: String, n: Int): List<JsonObject> {
        val args = buildList {
            add(executable)
            add("--flat-playlist")
            add("--dump-single-json")
            add("--skip-download")
            add("--ignore-errors")
            add("--no-warnings")
            addCookies(this)
            add("ytsearch$n:$query")
        }
        val result = processRunner(args, timeoutMillis = timeouts.searchMillis)
        val output = result.stdout.trim()
        if (output.isEmpty()) throw YtDlpErrors.classify(result.stderr)
        val element = runCatching { json.parseToJsonElement(output) }.getOrNull()
            ?: throw YtDlpException(YtDlpErrorKind.Unknown, "Could not parse yt-dlp search results.")
        return element.jsonObject["entries"]?.jsonArray
            ?.mapNotNull { it as? JsonObject }
            ?: emptyList()
    }

    override suspend fun downloadAudio(
        url: String,
        outDir: Path,
        quality: AudioQuality,
        onProgress: (DownloadProgress) -> Unit,
    ): Path {
        return downloadGate.withDownload {
            Files.createDirectories(outDir)
            val args = buildList {
                add(executable)
                add("--no-warnings")
                add("--newline")
                add("--progress-template")
                add("download:SAYONARA|%(progress.downloaded_bytes)s|%(progress.total_bytes)s|%(progress.total_bytes_estimate)s")
                if (politeMode()) {
                    add("--sleep-requests")
                    add("1")
                    add("--sleep-interval")
                    add("3")
                    add("--max-sleep-interval")
                    add("8")
                }
                addCookies(this)
                add("-x")
                add("--audio-format")
                add("mp3")
                add("--audio-quality")
                add(quality.ytDlpArgument)
                add("--no-playlist")
                add("-o")
                add(outDir.resolve("%(title).200B [%(id)s].%(ext)s").toString())
                add(url)
            }
            val result = processRunner(
                args = args,
                timeoutMillis = timeouts.downloadMillis,
                onStdoutLine = { line -> ProgressParser.parse(line)?.let(onProgress) },
            )
            if (result.exitCode != 0) throw YtDlpErrors.classify(result.stderr)
            val produced = Files.list(outDir).use { stream ->
                stream.filter { it.fileName.toString().endsWith(".mp3", ignoreCase = true) }
                    .toList()
            }
            produced.maxByOrNull { Files.getLastModifiedTime(it).toMillis() }
                ?: throw YtDlpException(
                    YtDlpErrorKind.Unknown,
                    "yt-dlp did not produce an mp3.",
                )
        }
    }

    private fun MutableList<String>.addCookies(list: MutableList<String>) {
        cookiesFile()?.let { path ->
            list += "--cookies"
            list += path.toString()
        }
    }

    private data class ProcessResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
    )

    private suspend fun processRunner(
        args: List<String>,
        timeoutMillis: Long,
        onStdoutLine: (String) -> Unit = {},
    ): ProcessResult = withContext(Dispatchers.IO) {
        val process = ProcessBuilder(args).redirectErrorStream(false).apply {
            environment().putAll(config.processEnv)
        }.start()
        val stdout = ByteArrayOutputStream()
        val stderr = BoundedBuffer(64 * 1024)
        try {
            coroutineScope {
                val stdoutJob = launch {
                    process.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            synchronized(stdout) {
                                stdout.write(line.toByteArray())
                                stdout.write('\n'.code)
                            }
                            onStdoutLine(line)
                        }
                    }
                }
                val stderrJob = launch {
                    process.errorStream.use { stream -> stderr.copyFrom(stream) }
                }
                withTimeout(timeoutMillis) { awaitExit(process) }
                stdoutJob.join()
                stderrJob.join()
            }
            ProcessResult(
                exitCode = process.exitValue(),
                stdout = stdout.toString(Charsets.UTF_8),
                stderr = stderr.text(),
            )
        } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
            destroyTree(process)
            throw YtDlpErrors.classify(stderr.text(), timedOut = true)
        } catch (cancelled: CancellationException) {
            destroyTree(process)
            throw cancelled
        }
    }

    private suspend fun awaitExit(process: Process) = suspendCancellableCoroutine { continuation ->
        process.onExit().whenComplete { _, _ ->
            if (continuation.isActive) continuation.resume(Unit)
        }
        continuation.invokeOnCancellation {
            destroyTree(process)
        }
    }

    private fun destroyTree(process: Process) {
        runCatching {
            process.descendants().forEach { child -> child.destroyForcibly() }
            process.destroyForcibly()
        }
        runCatching { process.waitFor(5, TimeUnit.SECONDS) }
    }
}

class BoundedBuffer(private val maxBytes: Int) {
    private val buffer = ByteArrayOutputStream()
    private var dropped = false

    @Synchronized
    fun copyFrom(stream: InputStream) {
        val chunk = ByteArray(4096)
        while (true) {
            val read = stream.read(chunk)
            if (read < 0) break
            val remaining = maxBytes - buffer.size()
            if (remaining <= 0) {
                dropped = true
                continue
            }
            buffer.write(chunk, 0, minOf(read, remaining))
            if (read > remaining) dropped = true
        }
    }

    @Synchronized
    fun text(): String = buffer.toString(Charsets.UTF_8)
}

/**
 * Coordinates yt-dlp updates with in-flight downloads. A forced update pauses new downloads
 * and waits for the active ones to finish.
 */
class DownloadGate {
    private val active = MutableStateFlow(0)
    private val paused = MutableStateFlow(false)

    suspend fun <T> withDownload(block: suspend () -> T): T {
        while (paused.value) paused.first { !it }
        active.value += 1
        try {
            return block()
        } finally {
            active.value -= 1
        }
    }

    suspend fun pauseAndWaitIdle() {
        paused.value = true
        while (active.value > 0) delay(50)
    }

    fun resume() {
        paused.value = false
    }

    fun activeCount(): Int = active.value
}
