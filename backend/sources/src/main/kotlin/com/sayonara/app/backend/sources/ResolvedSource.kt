package com.sayonara.app.backend.sources

import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.TrackMetadataDto

data class ResolvedSource(
    val kind: SourceKind,
    val title: String,
    val playlistTitle: String?,
    val tracks: List<TrackMetadataDto>,
)

fun interface SourceResolver {
    suspend fun resolve(source: com.sayonara.app.api.SourceInput, templateHint: String?): ResolvedSource
}

internal fun String?.nullIfBlank(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
