package com.sayonara.app.backend.sources

import com.sayonara.app.api.ApiErrorCodes
import com.sayonara.app.api.ParseError
import com.sayonara.app.api.SourceInput
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceParser
import com.sayonara.app.api.SourceRef
import com.sayonara.app.backend.ApiException
import io.ktor.http.HttpStatusCode

class DefaultSourceResolver(
    private val spotify: SpotifyClient,
    private val youTubeMusic: YouTubeMusicReader,
    private val listenBrainz: ListenBrainzClient,
    private val csv: CsvUploadService,
) : SourceResolver {
    override suspend fun resolve(source: SourceInput, templateHint: String?): ResolvedSource =
        when (source) {
            is SourceInput.Csv -> csv.resolve(source.uploadId)
            is SourceInput.Text -> resolveText(source.value)
        }

    private suspend fun resolveText(value: String): ResolvedSource {
        val parsed = SourceParser.parse(value)
        val ref = parsed as? SourceRef ?: run {
            val error = parsed as ParseError.Unsupported
            throw ApiException(
                ApiErrorCodes.UnsupportedSource,
                "That link isn't a supported source.",
                HttpStatusCode.BadRequest,
                mapOf(
                    "supported" to error.supportedForms.joinToString(" | "),
                ),
            )
        }
        return when (ref.kind) {
            SourceKind.SpotifyTrack,
            SourceKind.SpotifyAlbum,
            SourceKind.SpotifyPlaylist,
            -> spotify.resolve(ref.kind, ref.value)

            SourceKind.YouTubeMusicVideo -> youTubeMusic.resolveVideo(ref.value)
            SourceKind.YouTubeMusicPlaylist -> youTubeMusic.resolvePlaylist(ref.value)
            SourceKind.ListenBrainzPlaylist -> listenBrainz.resolvePlaylist(ref.value)
            SourceKind.ListenBrainzWeekly -> listenBrainz.resolveUserPlaylists(ref.value, "createdfor")
            SourceKind.ListenBrainzUserPlaylists -> listenBrainz.resolveUserPlaylists(ref.value, "user")
            SourceKind.SpotifyCsv -> throw ApiException(
                ApiErrorCodes.UnsupportedSource,
                "CSV sources arrive as uploads.",
                HttpStatusCode.BadRequest,
            )
        }
    }
}
