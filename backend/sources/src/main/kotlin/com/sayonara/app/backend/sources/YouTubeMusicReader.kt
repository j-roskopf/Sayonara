package com.sayonara.app.backend.sources

import com.sayonara.app.api.ApiErrorCodes
import com.sayonara.app.api.ExternalIdsDto
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.backend.ApiException
import com.sayonara.app.backend.ytdlp.YtDlp
import com.sayonara.app.backend.ytdlp.YtDlpException
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class YouTubeMusicReader(
    private val ytDlp: YtDlp,
) {
    suspend fun resolveVideo(videoId: String): ResolvedSource {
        val url = "https://www.youtube.com/watch?v=$videoId"
        val data = dump(url)
        val title = cleanAlbumTitle(data.string("title").orEmpty()).ifBlank { "YouTube Music" }
        val track = mapEntry(data, title)
            ?: throw ApiException(
                ApiErrorCodes.YtDlpError,
                "That YouTube Music video is not readable.",
                HttpStatusCode.BadGateway,
            )
        return ResolvedSource(SourceKind.YouTubeMusicVideo, title, null, listOf(track))
    }

    suspend fun resolvePlaylist(listId: String): ResolvedSource {
        val url = "https://www.youtube.com/playlist?list=$listId"
        // Flat extraction lists every entry from the playlist pages without resolving each
        // video's full metadata. Full extraction costs ~1-2 s per track, so a long playlist
        // took minutes (and often hit the resolve timeout). Playlist order gives us the
        // track number, and flat entries still carry title, channel, id, duration and art.
        val data = dump(url, flatPlaylist = true)
        val playlistTitle = cleanAlbumTitle(data.string("title").orEmpty()).ifBlank { "YouTube Music" }
        val entries = data["entries"]?.jsonArray
        val tracks = if (entries.isNullOrEmpty()) {
            listOfNotNull(mapEntry(data, playlistTitle))
        } else {
            entries.mapIndexedNotNull { index, element ->
                (element as? JsonObject)?.let { mapEntry(it, playlistTitle, trackNumber = index + 1) }
            }
        }
        if (tracks.isEmpty()) {
            throw ApiException(
                ApiErrorCodes.YtDlpError,
                "No readable YouTube Music tracks were found. The playlist may contain private videos; " +
                    "upload cookies in Settings › Credentials.",
                HttpStatusCode.BadGateway,
                mapOf("kind" to "SignInRequired"),
            )
        }
        return ResolvedSource(
            kind = SourceKind.YouTubeMusicPlaylist,
            title = playlistTitle,
            playlistTitle = playlistTitle,
            tracks = tracks,
        )
    }

    private suspend fun dump(url: String, flatPlaylist: Boolean = false): JsonObject = try {
        ytDlp.dumpJson(url, flatPlaylist = flatPlaylist).jsonObject
    } catch (error: YtDlpException) {
        throw ApiException(
            ApiErrorCodes.YtDlpError,
            error.message,
            HttpStatusCode.BadGateway,
            mapOf("kind" to error.kind.name, "hint" to error.hint.orEmpty()),
        )
    }

    private fun mapEntry(
        entry: JsonObject,
        fallbackAlbum: String,
        trackNumber: Int? = null,
    ): TrackMetadataDto? {
        val title = (entry.string("track") ?: entry.string("alt_title") ?: entry.string("title"))
            ?.trim()
            .orEmpty()
        if (title.isEmpty() || title.startsWith("[")) return null

        val artistsElement = entry["artists"]
        val artist = when (artistsElement) {
            is JsonArray -> artistsElement.mapNotNull { it.jsonPrimitive.contentOrNull }
                .filter { it.isNotBlank() }
                .joinToString(";")
            else -> listOfNotNull(
                entry.string("artist"),
                entry.string("creator"),
                entry.string("uploader"),
                entry.string("channel"),
            ).firstOrNull()
        }.orEmpty()
        val cleanedArtist = cleanArtist(artist)
        if (cleanedArtist.isEmpty()) return null

        val album = listOfNotNull(
            entry.string("album"),
            fallbackAlbum.takeIf { it.isNotBlank() },
            entry.string("playlist_title"),
            "YouTube Music",
        ).first()

        val videoId = entry.string("id")
        val sourceUrl = youtubeEntryUrl(entry)
        return TrackMetadataDto(
            title = title,
            artists = cleanedArtist,
            album = album,
            year = releaseYear(
                entry.string("release_year")
                    ?: entry.string("release_date")
                    ?: entry.string("upload_date"),
            ),
            // Full extraction sometimes reports track_number; flat entries don't, and playlist
            // order is the track order for albums and playlists alike.
            trackNumber = entry.string("track_number")?.toIntOrNull() ?: trackNumber,
            artworkUrl = thumbnailUrl(entry),
            sourceUrl = sourceUrl,
            externalIds = ExternalIdsDto(youtubeVideoId = videoId),
        )
    }

    private fun youtubeEntryUrl(entry: JsonObject): String? {
        listOf("webpage_url", "original_url", "url").forEach { key ->
            val value = entry.string(key)
            if (value != null && (value.startsWith("http://") || value.startsWith("https://"))) return value
        }
        val id = entry.string("id") ?: return null
        return "https://music.youtube.com/watch?v=$id"
    }

    private fun thumbnailUrl(entry: JsonObject): String? {
        val thumbnails = entry["thumbnails"]
        if (thumbnails is JsonArray) {
            return thumbnails.mapNotNull { it as? JsonObject }
                .maxByOrNull { image ->
                    (image.string("width")?.toIntOrNull() ?: 0) *
                        (image.string("height")?.toIntOrNull() ?: 0)
                }
                ?.string("url")
        }
        return entry.string("thumbnail")
    }

    companion object {
        fun cleanAlbumTitle(title: String): String {
            val trimmed = title.trim()
            listOf("Album - ", "Playlist - ").forEach { prefix ->
                if (trimmed.startsWith(prefix)) return trimmed.removePrefix(prefix).trim()
            }
            return trimmed
        }

        fun cleanArtist(value: String): String =
            value.trim().replace(Regex("\\s+-\\s+Topic$", RegexOption.IGNORE_CASE), "").trim()

        private fun releaseYear(value: String?): Int? =
            Regex("^\\d{4}").find(value.orEmpty())?.value?.toIntOrNull()
    }
}

private fun JsonObject.string(key: String): String? =
    this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

private val kotlinx.serialization.json.JsonPrimitive.contentOrNull: String?
    get() = runCatching { content }.getOrNull()

private fun List<JsonElement>.orEmpty(): List<JsonElement> = this
