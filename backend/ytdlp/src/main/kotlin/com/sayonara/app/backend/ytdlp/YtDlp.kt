package com.sayonara.app.backend.ytdlp

import com.sayonara.app.api.AudioQuality
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.nio.file.Path

data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long?,
)

interface YtDlp {
    suspend fun version(): String

    suspend fun dumpJson(
        url: String,
        flatPlaylist: Boolean = false,
        playlistEnd: Int? = null,
    ): JsonElement

    suspend fun search(query: String, n: Int): List<JsonObject>

    suspend fun downloadAudio(
        url: String,
        outDir: Path,
        quality: AudioQuality,
        onProgress: (DownloadProgress) -> Unit = {},
    ): Path
}

enum class YtDlpErrorKind {
    SignInRequired,
    Forbidden403,
    Unavailable,
    RateLimited,
    Timeout,
    Unknown,
}

data class YtDlpException(
    val kind: YtDlpErrorKind,
    override val message: String,
    val hint: String? = kind.defaultHint,
) : RuntimeException(message)

private val YtDlpErrorKind.defaultHint: String?
    get() = when (this) {
        YtDlpErrorKind.SignInRequired -> "Upload a cookies.txt in Settings › Credentials."
        YtDlpErrorKind.Forbidden403 -> "YouTube refused the request (403). Update yt-dlp or add cookies in Settings › Credentials."
        YtDlpErrorKind.Unavailable -> "That video is unavailable or private."
        YtDlpErrorKind.RateLimited -> "YouTube is rate limiting. Wait a little, or turn on polite mode in Settings › Downloads."
        YtDlpErrorKind.Timeout -> "yt-dlp took too long to respond."
        YtDlpErrorKind.Unknown -> null
    }

object YtDlpErrors {
    fun classify(stderr: String, timedOut: Boolean = false): YtDlpException {
        val text = stderr.trim()
        val kind = when {
            timedOut -> YtDlpErrorKind.Timeout
            text.contains("Sign in to confirm", ignoreCase = true) ||
                text.contains("Private video", ignoreCase = true) -> YtDlpErrorKind.SignInRequired
            text.contains("HTTP Error 403", ignoreCase = true) ||
                text.contains("403 Forbidden", ignoreCase = true) -> YtDlpErrorKind.Forbidden403
            text.contains("HTTP Error 429", ignoreCase = true) ||
                text.contains("Too Many Requests", ignoreCase = true) -> YtDlpErrorKind.RateLimited
            text.contains("Video unavailable", ignoreCase = true) ||
                text.contains("This video is unavailable", ignoreCase = true) ||
                text.contains("has been removed", ignoreCase = true) -> YtDlpErrorKind.Unavailable
            else -> YtDlpErrorKind.Unknown
        }
        val message = when (kind) {
            YtDlpErrorKind.Timeout -> "yt-dlp timed out."
            else -> text.lineSequence().lastOrNull { it.isNotBlank() }
                ?.removePrefix("ERROR: ")
                ?.trim()
                ?: "yt-dlp failed."
        }
        return YtDlpException(kind, message)
    }

    fun searchQuery(artists: String, title: String, album: String?): String {
        // MDL parity: "{artists} - {title} {album}" with PUNCTUATION_TRANSLATION applied.
        val raw = buildString {
            append(artists)
            append(" - ")
            append(title)
            if (!album.isNullOrBlank()) {
                append(' ')
                append(album)
            }
        }
        return raw
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace('\u201C', '"')
            .replace('\u201D', '"')
            .replace("\u2026", "")
    }
}

object ProgressParser {
    private const val Prefix = "SAYONARA|"

    fun parse(line: String): DownloadProgress? {
        val value = line.removePrefix("download:")
        if (!value.startsWith(Prefix)) return null
        val parts = value.removePrefix(Prefix).split('|')
        if (parts.size < 2) return null
        val downloaded = parts[0].toLongOrNull() ?: return null
        val total = parts[1].toLongOrNull()?.takeIf { it > 0 }
            ?: parts.getOrNull(2)?.toLongOrNull()?.takeIf { it > 0 }
        return DownloadProgress(downloaded, total)
    }
}
