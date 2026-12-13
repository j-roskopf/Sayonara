package com.sayonara.app.backend.sources

import com.sayonara.app.api.ApiErrorCodes
import com.sayonara.app.api.ExternalIdsDto
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.backend.ApiException
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

class ListenBrainzClient(
    private val httpClient: HttpClient,
    private val apiBase: String,
    private val userAgent: String,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    data class PlaylistSummary(
        val mbid: String,
        val title: String,
        val plexTitle: String,
        val sourcePatch: String?,
        val date: String?,
    )

    suspend fun resolvePlaylist(mbid: String): ResolvedSource {
        val data = getJson("$apiBase/playlist/$mbid")
        val playlist = data["playlist"]?.jsonObject ?: JsonObject(emptyMap())
        val title = playlist.string("title") ?: "ListenBrainz $mbid"
        val plexTitle = plexPlaylistTitle(playlist)
        val tracks = playlist["track"]?.jsonArray.orEmpty()
            .mapNotNull { element -> (element as? JsonObject)?.let { mapTrack(it, plexTitle) } }
        return ResolvedSource(SourceKind.ListenBrainzPlaylist, title, plexTitle, tracks)
    }

    suspend fun resolveUserPlaylists(username: String, mode: String): ResolvedSource {
        val endpoint = if (mode == "user") "playlists" else "playlists/createdfor"
        val summaries = mutableListOf<PlaylistSummary>()
        var offset = 0
        val count = 100
        while (true) {
            val data = getJson("$apiBase/user/$username/$endpoint?count=$count&offset=$offset")
            val page = data["playlists"]?.jsonArray.orEmpty()
            page.forEach { element ->
                val wrapper = element.jsonObject
                val playlist = wrapper["playlist"]?.jsonObject ?: return@forEach
                val mbid = playlistMbid(playlist["identifier"]) ?: return@forEach
                val title = playlist.string("title") ?: return@forEach
                summaries += PlaylistSummary(
                    mbid = mbid,
                    title = title,
                    plexTitle = plexPlaylistTitle(playlist),
                    sourcePatch = playlistSourcePatch(playlist),
                    date = playlistDate(playlist),
                )
            }
            if (page.size < count) break
            offset += count
        }
        val selected = if (mode == "createdfor") selectCurrentWeekly(summaries) else summaries
        if (selected.isEmpty()) {
            return ResolvedSource(
                kind = if (mode == "createdfor") SourceKind.ListenBrainzWeekly else SourceKind.ListenBrainzUserPlaylists,
                title = "ListenBrainz playlists for $username",
                playlistTitle = null,
                tracks = emptyList(),
            )
        }
        val tracks = mutableListOf<TrackMetadataDto>()
        selected.forEach { summary ->
            val data = getJson("$apiBase/playlist/${summary.mbid}")
            val playlist = data["playlist"]?.jsonObject ?: return@forEach
            playlist["track"]?.jsonArray.orEmpty().forEach { element ->
                (element as? JsonObject)?.let { track ->
                    mapTrack(track, summary.plexTitle)?.let(tracks::add)
                }
            }
        }
        val weekly = mode == "createdfor"
        return ResolvedSource(
            kind = if (weekly) SourceKind.ListenBrainzWeekly else SourceKind.ListenBrainzUserPlaylists,
            title = if (weekly) selected.first().title else "ListenBrainz playlists for $username",
            playlistTitle = if (weekly) selected.first().plexTitle else null,
            tracks = tracks,
        )
    }

    fun selectCurrentWeekly(playlists: List<PlaylistSummary>): List<PlaylistSummary> {
        val weekly = playlists.filter { it.sourcePatch == "weekly-exploration" }
        if (weekly.isEmpty()) return emptyList()
        val dated = weekly.filter { it.date != null }
        return if (dated.isNotEmpty()) listOf(dated.maxBy { it.date.orEmpty() }) else listOf(weekly.first())
    }

    private fun mapTrack(track: JsonObject, playlistTitle: String): TrackMetadataDto? {
        val title = track.string("title")?.trim().orEmpty()
        val artists = artistCredit(track)
        if (title.isEmpty() || artists.isEmpty()) return null
        val jspf = track["extension"]?.jsonObject
            ?.get("https://musicbrainz.org/doc/jspf#track")?.jsonObject
        val metadata = jspf?.get("additional_metadata")?.jsonObject
        val releaseMbid = metadata?.string("caa_release_mbid")
        val caaId = metadata?.string("caa_id")
        val artwork = if (releaseMbid != null && caaId != null) {
            "https://coverartarchive.org/release/$releaseMbid/$caaId.jpg"
        } else {
            null
        }
        val recordingMbid = recordingMbidFromIdentifier(track["identifier"])
        return TrackMetadataDto(
            title = title,
            artists = artists,
            album = track.string("album") ?: playlistTitle,
            durationMs = track["duration"]?.jsonPrimitive?.longOrNull,
            artworkUrl = artwork,
            externalIds = ExternalIdsDto(recordingMbid = recordingMbid),
        )
    }

    private fun artistCredit(track: JsonObject): String {
        val metadata = track["extension"]?.jsonObject
            ?.get("https://musicbrainz.org/doc/jspf#track")?.jsonObject
            ?.get("additional_metadata")?.jsonObject
        val artists = metadata?.get("artists") as? JsonArray
        if (!artists.isNullOrEmpty()) {
            val credit = artists.mapNotNull { element ->
                val artist = element as? JsonObject ?: return@mapNotNull null
                val name = artist.string("artist_credit_name").orEmpty()
                val join = artist.string("join_phrase").orEmpty()
                name + join
            }.joinToString("").trim()
            if (credit.isNotEmpty()) return credit
        }
        return track.string("creator")?.trim().orEmpty()
    }

    private fun plexPlaylistTitle(playlist: JsonObject): String {
        val sourcePatch = playlistSourcePatch(playlist)
        val date = playlistDate(playlist)
        return if (sourcePatch == "weekly-exploration" && date != null) {
            "Weekly Playlist $date"
        } else {
            playlist.string("title") ?: "ListenBrainz Playlist"
        }
    }

    private fun playlistSourcePatch(playlist: JsonObject): String? =
        playlist["extension"]?.jsonObject
            ?.get("https://musicbrainz.org/doc/jspf#playlist")?.jsonObject
            ?.get("additional_metadata")?.jsonObject
            ?.get("algorithm_metadata")?.jsonObject
            ?.string("source_patch")

    private fun playlistDate(playlist: JsonObject): String? {
        playlist.string("date")?.let { date ->
            Regex("^\\d{4}-\\d{2}-\\d{2}").find(date)?.value?.let { return it }
        }
        Regex("\\b(\\d{4}-\\d{2}-\\d{2})\\b").find(playlist.string("title").orEmpty())
            ?.groupValues?.get(1)?.let { return it }
        return null
    }

    private fun playlistMbid(identifier: kotlinx.serialization.json.JsonElement?): String? {
        val raw = identifier?.jsonPrimitive?.content ?: return null
        val parts = raw.substringAfter("://", raw).substringAfter('/', "").split('/')
            .filter { it.isNotEmpty() }
        if (parts.size >= 2 && parts[0] == "playlist") return parts[1]
        if (Regex("^[0-9a-fA-F-]{36}$").matches(raw)) return raw
        return null
    }

    private fun recordingMbidFromIdentifier(identifier: kotlinx.serialization.json.JsonElement?): String? {
        val raw = identifier?.jsonPrimitive?.content ?: return null
        val match = Regex("/recording/([0-9a-fA-F-]{36})").find(raw)
        if (match != null) return match.groupValues[1]
        if (Regex("^[0-9a-fA-F-]{36}$").matches(raw)) return raw
        return null
    }

    private suspend fun getJson(url: String): JsonObject {
        val response = httpClient.get(url) {
            header("User-Agent", userAgent)
            header("Accept", "application/json")
        }
        val body = response.bodyAsText()
        if (response.status.value >= 400) {
            throw ApiException(
                ApiErrorCodes.ListenBrainzError,
                "ListenBrainz returned ${response.status.value}.",
                HttpStatusCode.BadGateway,
            )
        }
        return runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse {
            throw ApiException(
                ApiErrorCodes.ListenBrainzError,
                "ListenBrainz returned unreadable data.",
                HttpStatusCode.BadGateway,
            )
        }
    }
}

private fun JsonObject.string(key: String): String? {
    val element = this[key] ?: return null
    val primitive = element as? kotlinx.serialization.json.JsonPrimitive ?: return null
    if (primitive is kotlinx.serialization.json.JsonNull) return null
    return primitive.content.takeIf { it.isNotBlank() }
}
