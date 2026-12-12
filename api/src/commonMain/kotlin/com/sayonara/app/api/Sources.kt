package com.sayonara.app.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface SourceInput {
    @Serializable
    @SerialName("text")
    data class Text(val value: String) : SourceInput

    @Serializable
    @SerialName("csv")
    data class Csv(val uploadId: String) : SourceInput
}

@Serializable
enum class SourceKind {
    @SerialName("spotifyTrack")
    SpotifyTrack,

    @SerialName("spotifyAlbum")
    SpotifyAlbum,

    @SerialName("spotifyPlaylist")
    SpotifyPlaylist,

    @SerialName("spotifyCsv")
    SpotifyCsv,

    @SerialName("youtubeMusicVideo")
    YouTubeMusicVideo,

    @SerialName("youtubeMusicPlaylist")
    YouTubeMusicPlaylist,

    @SerialName("listenBrainzPlaylist")
    ListenBrainzPlaylist,

    @SerialName("listenBrainzWeekly")
    ListenBrainzWeekly,

    @SerialName("listenBrainzUserPlaylists")
    ListenBrainzUserPlaylists,
}

/**
 * Result of parsing a text source. The parser lives in `:api` commonMain so clients get
 * live feedback and the server uses exactly the same rules.
 */
@Serializable
sealed interface SourceParseResult

@Serializable
data class SourceRef(
    val kind: SourceKind,
    val value: String,
) : SourceParseResult

@Serializable
sealed interface ParseError : SourceParseResult {
    data class Unsupported(
        val input: String,
        val supportedForms: List<String>,
    ) : ParseError
}

object SourceParser {
    val supportedForms: List<String> = listOf(
        "https://open.spotify.com/album/{id}",
        "https://open.spotify.com/track/{id}",
        "https://open.spotify.com/playlist/{id}",
        "spotify:album:{id}",
        "spotify:track:{id}",
        "spotify:playlist:{id}",
        "https://music.youtube.com/watch?v={id}",
        "https://music.youtube.com/playlist?list={id}",
        "https://www.youtube.com/watch?v={id}",
        "https://www.youtube.com/playlist?list={id}",
        "listenbrainz:USER",
        "listenbrainz:createdfor:USER",
        "listenbrainz:user:USER",
        "listenbrainz:playlist:MBID",
        "https://listenbrainz.org/playlist/{mbid}",
        "https://listenbrainz.org/user/{username}",
    )

    fun parse(input: String): SourceParseResult {
        val value = input.trim()
        if (value.isEmpty()) return unsupported(value)
        spotifyUri(value)?.let { return it }
        listenBrainzUri(value)?.let { return it }
        spotifyUrl(value)?.let { return it }
        listenBrainzUrl(value)?.let { return it }
        youTubeUrl(value)?.let { return it }
        return unsupported(value)
    }

    /** Client-side convenience: only surface an error once the user has typed something. */
    fun parseOrNull(input: String): SourceRef? = (parse(input) as? SourceRef)

    private fun unsupported(input: String): ParseError.Unsupported =
        ParseError.Unsupported(input = input, supportedForms = supportedForms)

    private fun spotifyUri(value: String): SourceRef? {
        val parts = value.split(':')
        if (parts.size != 3 || !parts[0].equals("spotify", ignoreCase = true)) return null
        val kind = when (parts[1].lowercase()) {
            "track" -> SourceKind.SpotifyTrack
            "album" -> SourceKind.SpotifyAlbum
            "playlist" -> SourceKind.SpotifyPlaylist
            else -> return null
        }
        val id = parts[2].trim()
        if (id.isEmpty()) return null
        return SourceRef(kind, id)
    }

    private fun listenBrainzUri(value: String): SourceRef? {
        if (!value.startsWith("listenbrainz:", ignoreCase = true)) return null
        val rest = value.substringAfter(':')
        val parts = rest.split(':')
        return when {
            parts.size == 1 -> parts[0].ifBlank { null }?.let { SourceRef(SourceKind.ListenBrainzWeekly, it) }
            parts.size == 2 -> when (parts[0].lowercase()) {
                "createdfor" -> parts[1].ifBlank { null }?.let { SourceRef(SourceKind.ListenBrainzWeekly, it) }
                "user" -> parts[1].ifBlank { null }?.let { SourceRef(SourceKind.ListenBrainzUserPlaylists, it) }
                "playlist" -> parts[1].ifBlank { null }?.let { SourceRef(SourceKind.ListenBrainzPlaylist, it) }
                "weekly" -> parts[1].ifBlank { null }?.let { SourceRef(SourceKind.ListenBrainzWeekly, it) }
                else -> null
            }
            else -> null
        }
    }

    private fun spotifyUrl(value: String): SourceRef? {
        val url = UrlParts.parse(value) ?: return null
        val host = url.host.lowercase()
        if (host != "open.spotify.com" && host != "play.spotify.com") return null
        val intlPrefix = Regex("^intl-[a-z]{2}$", RegexOption.IGNORE_CASE)
        val segments = url.pathSegments.dropWhile { intlPrefix.matches(it) }
        if (segments.size < 2) return null
        val kind = when (segments[0].lowercase()) {
            "track" -> SourceKind.SpotifyTrack
            "album" -> SourceKind.SpotifyAlbum
            "playlist" -> SourceKind.SpotifyPlaylist
            else -> return null
        }
        return segments[1].ifBlank { null }?.let { SourceRef(kind, it) }
    }

    private fun listenBrainzUrl(value: String): SourceRef? {
        val url = UrlParts.parse(value) ?: return null
        val host = url.host.lowercase()
        if (host != "listenbrainz.org" && host != "www.listenbrainz.org") return null
        val segments = url.pathSegments
        if (segments.size < 2) return null
        return when (segments[0].lowercase()) {
            "playlist" -> segments[1].ifBlank { null }?.let { SourceRef(SourceKind.ListenBrainzPlaylist, it) }
            "user" -> segments[1].ifBlank { null }?.let { SourceRef(SourceKind.ListenBrainzWeekly, it) }
            else -> null
        }
    }

    private fun youTubeUrl(value: String): SourceRef? {
        val url = UrlParts.parse(value) ?: return null
        val host = url.host.lowercase()
        if (host !in YouTubeHosts) return null
        return when (url.path.trimEnd('/').lowercase()) {
            "/watch" -> url.query["v"]?.ifBlank { null }?.let { SourceRef(SourceKind.YouTubeMusicVideo, it) }
            "/playlist" -> url.query["list"]?.ifBlank { null }?.let { SourceRef(SourceKind.YouTubeMusicPlaylist, it) }
            else -> null
        }
    }

    private val YouTubeHosts = setOf(
        "music.youtube.com",
        "www.music.youtube.com",
        "youtube.com",
        "www.youtube.com",
    )
}

/** Minimal URL splitter that works in commonMain without java.net.URI. */
internal data class UrlParts(
    val scheme: String,
    val host: String,
    val path: String,
    val query: Map<String, String>,
) {
    val pathSegments: List<String>
        get() = path.split('/').filter { it.isNotBlank() }

    companion object {
        fun parse(raw: String): UrlParts? {
            val trimmed = raw.trim()
            val schemeIndex = trimmed.indexOf("://")
            if (schemeIndex <= 0) return null
            val scheme = trimmed.substring(0, schemeIndex).lowercase()
            if (scheme != "http" && scheme != "https") return null
            val afterScheme = trimmed.substring(schemeIndex + 3)
            val authority = afterScheme.substringBefore('/')
            val remainder = afterScheme.substringAfter('/', missingDelimiterValue = "")
            val path = "/" + remainder.substringBefore('?').substringBefore('#')
            val query = remainder.substringAfter('?', missingDelimiterValue = "")
                .substringBefore('#')
                .split('&')
                .filter { it.isNotBlank() }
                .associate { pair ->
                    val key = pair.substringBefore('=')
                    val value = pair.substringAfter('=', missingDelimiterValue = "")
                    key to value
                }
            val host = authority.substringAfter('@').substringBefore(':')
            if (host.isBlank()) return null
            return UrlParts(scheme = scheme, host = host, path = path, query = query)
        }
    }
}

@Serializable
data class SourceSummary(
    val kind: SourceKind,
    val title: String? = null,
    val playlistTitle: String? = null,
    val input: String,
)

@Serializable
data class ExternalIdsDto(
    val spotifyTrackId: String? = null,
    val recordingMbid: String? = null,
    val youtubeVideoId: String? = null,
)

@Serializable
data class TrackMetadataDto(
    val title: String,
    val artists: String,
    val album: String? = null,
    val albumArtist: String? = null,
    val year: Int? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val durationMs: Long? = null,
    val artworkUrl: String? = null,
    val sourceUrl: String? = null,
    val externalIds: ExternalIdsDto = ExternalIdsDto(),
)
