package com.sayonara.app.backend.sources

import com.sayonara.app.api.ApiErrorCodes
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.api.ExternalIdsDto
import com.sayonara.app.backend.ApiException
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Spotify client-credentials reader. Mirrors MDL's mapping, plus the deliberate fixes:
 * disc numbers are mapped, and album artist comes from the album's first artist.
 */
class SpotifyClient(
    private val httpClient: HttpClient,
    private val apiBase: String,
    private val tokenUrl: String,
    private val credentials: () -> Pair<String?, String?>,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    private var cachedToken: String? = null
    private var expiresAtMs: Long = 0

    suspend fun resolve(kind: SourceKind, id: String): ResolvedSource {
        val token = token()
        return when (kind) {
            SourceKind.SpotifyTrack -> resolveTrack(id, token)
            SourceKind.SpotifyAlbum -> resolveAlbum(id, token)
            SourceKind.SpotifyPlaylist -> resolvePlaylist(id, token)
            else -> error("Not a Spotify source: $kind")
        }
    }

    private suspend fun resolveTrack(id: String, token: String): ResolvedSource {
        val track = getJson("$apiBase/tracks/$id", token).jsonObject
        val mapped = mapTrack(track, albumArtist = null)
            ?: throw spotifyError("That Spotify item is not a playable track.", null)
        val album = track["album"]?.jsonObject
        return ResolvedSource(
            kind = SourceKind.SpotifyTrack,
            title = mapped.title,
            playlistTitle = null,
            tracks = listOf(mapped.copy(
                album = album?.get("name")?.jsonPrimitive?.content ?: mapped.album,
                year = releaseYear(album?.get("release_date")?.jsonPrimitive?.content),
                artworkUrl = largestImageUrl(album?.get("images") as? JsonArray),
                albumArtist = albumArtistName(album),
            )),
        )
    }

    private suspend fun resolveAlbum(id: String, token: String): ResolvedSource {
        val album = getJson("$apiBase/albums/$id", token).jsonObject
        val albumName = album.string("name").orEmpty()
        val year = releaseYear(album.string("release_date"))
        val artwork = largestImageUrl(album["images"] as? JsonArray)
        val albumArtist = albumArtistName(album)
        val tracks = mutableListOf<TrackMetadataDto>()
        var next: String? = "$apiBase/albums/$id/tracks?limit=50"
        while (next != null) {
            val page = getJson(next, token).jsonObject
            page["items"]?.jsonArray.orEmpty().forEach { item ->
                val track = item.jsonObject
                val mapped = mapTrack(track, albumArtist)
                if (mapped != null) {
                    tracks += mapped.copy(
                        album = albumName,
                        albumArtist = albumArtist,
                        year = year,
                        artworkUrl = artwork,
                        trackNumber = numericValue(track["track_number"]) ?: mapped.trackNumber,
                        discNumber = numericValue(track["disc_number"]) ?: mapped.discNumber,
                    )
                }
            }
            next = page.string("next")
        }
        return ResolvedSource(SourceKind.SpotifyAlbum, albumName, null, tracks)
    }

    private suspend fun resolvePlaylist(id: String, token: String): ResolvedSource {
        val playlist = getJson("$apiBase/playlists/$id", token).jsonObject
        val title = playlist.string("name").orEmpty()
        val tracks = mutableListOf<TrackMetadataDto>()
        var next: String? = "$apiBase/playlists/$id/tracks?limit=100"
        while (next != null) {
            val page = getJson(next, token).jsonObject
            page["items"]?.jsonArray.orEmpty().forEach { element ->
                val item = element.jsonObject
                val track = item["track"]?.jsonObject ?: return@forEach
                val album = track["album"]?.jsonObject
                val mapped = mapTrack(track, albumArtistName(album)) ?: return@forEach
                tracks += mapped.copy(
                    album = album?.string("name") ?: mapped.album,
                    albumArtist = albumArtistName(album),
                    year = releaseYear(album?.string("release_date")),
                    artworkUrl = largestImageUrl(album?.get("images") as? JsonArray),
                )
            }
            next = page.string("next")
        }
        return ResolvedSource(SourceKind.SpotifyPlaylist, title, title, tracks)
    }

    private fun mapTrack(track: JsonObject, albumArtist: String?): TrackMetadataDto? {
        if (track.string("type") != "track") return null
        if (track["is_local"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() == true) return null
        val title = track.string("name")?.trim().orEmpty()
        val artists = artistNames(track["artists"] as? JsonArray)
        if (title.isEmpty() || artists.isEmpty()) return null
        return TrackMetadataDto(
            title = title,
            artists = artists,
            albumArtist = albumArtist,
            year = releaseYear(track["album"]?.jsonObject?.string("release_date")),
            trackNumber = numericValue(track["track_number"]),
            discNumber = numericValue(track["disc_number"]),
            durationMs = numericValue(track["duration_ms"])?.toLong(),
            artworkUrl = largestImageUrl(track["album"]?.jsonObject?.get("images") as? JsonArray),
            externalIds = ExternalIdsDto(spotifyTrackId = track.string("id")),
        )
    }

    private suspend fun token(): String {
        val (clientId, clientSecret) = credentials()
        if (clientId.isNullOrBlank() || clientSecret.isNullOrBlank()) {
            throw ApiException(
                ApiErrorCodes.SpotifyCredentialsMissing,
                "Spotify needs a client ID and secret. Add them in Settings › Credentials.",
                HttpStatusCode.BadRequest,
            )
        }
        val now = clockMs()
        cachedToken?.let { if (now < expiresAtMs - 60_000) return it }
        val basic = Base64.getEncoder().encodeToString("$clientId:$clientSecret".toByteArray())
        val response = httpClient.post(tokenUrl) {
            contentType(ContentType.Application.FormUrlEncoded)
            header("Authorization", "Basic $basic")
            setBody("grant_type=client_credentials")
        }
        val body = response.bodyAsText()
        if (response.status.value >= 400) {
            throw spotifyError("Spotify authentication failed.", body)
        }
        val parsed = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        val token = parsed?.string("access_token")
            ?: throw spotifyError("Spotify authentication failed.", body)
        val expiresIn = parsed["expires_in"]?.jsonPrimitive?.content?.toLongOrNull() ?: 3600
        cachedToken = token
        expiresAtMs = now + expiresIn * 1000
        return token
    }

    suspend fun testConnection(): com.sayonara.app.api.CheckReport {
        val checks = mutableListOf<com.sayonara.app.api.CheckResult>()
        val token = runCatching { token() }
        checks += com.sayonara.app.api.CheckResult(
            name = "token",
            passed = token.isSuccess,
            detail = token.exceptionOrNull()?.message,
        )
        if (token.isSuccess) {
            val album = runCatching { getJson("$apiBase/albums/4aawyAB9vmqN3uQ7FjRGTy", token.getOrThrow()) }
            checks += com.sayonara.app.api.CheckResult(
                name = "album",
                passed = album.isSuccess,
                detail = album.exceptionOrNull()?.message ?: "Read a public album.",
            )
        }
        return com.sayonara.app.api.CheckReport(checks.all { it.passed }, checks)
    }

    private suspend fun getJson(url: String, token: String): JsonObject {
        val response = httpClient.get(url) {
            header("Authorization", "Bearer $token")
        }
        val body = response.bodyAsText()
        if (response.status.value >= 400) {
            throw spotifyError("Spotify API error ${response.status.value}.", body)
        }
        return runCatching { json.parseToJsonElement(body).jsonObject }
            .getOrElse { throw spotifyError("Spotify returned unreadable data.", body) }
    }

    private fun spotifyError(message: String, body: String?): ApiException {
        val detail = body?.let {
            runCatching {
                json.parseToJsonElement(it).jsonObject["error"]?.jsonObject?.string("message")
            }.getOrNull()
        }
        return ApiException(
            ApiErrorCodes.SpotifyError,
            if (detail.isNullOrBlank()) message else "$message $detail",
            HttpStatusCode.BadGateway,
        )
    }

    private fun artistNames(artists: JsonArray?): String =
        artists.orEmpty().mapNotNull { it.jsonObject.string("name") }.joinToString(";")

    private fun albumArtistName(album: JsonObject?): String? =
        album?.get("artists")?.jsonArray?.firstOrNull()?.jsonObject?.string("name")

    private fun largestImageUrl(images: JsonArray?): String? =
        images.orEmpty()
            .map { it.jsonObject }
            .maxByOrNull { image ->
                (numericValue(image["width"]) ?: 0) * (numericValue(image["height"]) ?: 0)
            }
            ?.string("url")

    private fun releaseYear(value: String?): Int? =
        Regex("^\\d{4}").find(value.orEmpty())?.value?.toIntOrNull()

    private fun numericValue(element: kotlinx.serialization.json.JsonElement?): Int? =
        element?.jsonPrimitive?.intOrNull
            ?: element?.jsonPrimitive?.content?.toIntOrNull()

    private fun JsonObject.string(key: String): String? {
        val element = this[key] ?: return null
        val primitive = element as? kotlinx.serialization.json.JsonPrimitive ?: return null
        if (primitive is kotlinx.serialization.json.JsonNull) return null
        return primitive.content.takeIf { it.isNotEmpty() }
    }
}
