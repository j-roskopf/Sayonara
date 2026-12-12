package com.sayonara.app.backend.publish

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.DuplicateStatus
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.backend.Ids
import com.sayonara.app.backend.SayonaraDb
import com.sayonara.app.backend.Time
import com.sayonara.app.layout.RelativePath
import com.sayonara.app.layout.cleanTrackFilename
import com.sayonara.app.layout.normalizedText
import com.sayonara.app.layout.primaryArtistRaw

data class PublishedRecord(
    val id: String,
    val relativePath: String,
    val normKey: String,
    val spotifyTrackId: String?,
    val recordingMbid: String?,
    val youtubeVideoId: String?,
    val title: String,
    val artists: String,
    val album: String?,
    val jobId: String?,
    val template: String,
    val quality: AudioQuality,
    val sizeBytes: Long,
    val publishedAt: String,
    val missing: Boolean,
)

/**
 * Dedupe keys from MDL: the planned path, the normalized artist/title/album tuple, and the
 * external IDs. A record whose file disappeared is marked missing and stops counting.
 */
class DuplicateIndex(
    private val db: SayonaraDb,
    private val destination: Destination,
) {
    suspend fun check(relativePath: RelativePath, metadata: TrackMetadataDto): DuplicateStatus {
        if (destination.exists(relativePath)) {
            return DuplicateStatus.ExistsAtPath(relativePath.value)
        }
        val candidates = mutableListOf<PublishedRecord>()
        db.withDb { database ->
            database.publishedQueries.getPublishedByPath(relativePath.value).executeAsOneOrNull()
                ?.let { candidates += it.toRecord() }
            database.publishedQueries.getPublishedByNorm(normKey(metadata)).executeAsOneOrNull()
                ?.let { candidates += it.toRecord() }
            metadata.externalIds.spotifyTrackId?.let { id ->
                database.publishedQueries.getPublishedBySpotify(id).executeAsOneOrNull()
                    ?.let { candidates += it.toRecord() }
            }
            metadata.externalIds.recordingMbid?.let { id ->
                database.publishedQueries.getPublishedByMbid(id).executeAsOneOrNull()
                    ?.let { candidates += it.toRecord() }
            }
            metadata.externalIds.youtubeVideoId?.let { id ->
                database.publishedQueries.getPublishedByYouTube(id).executeAsOneOrNull()
                    ?.let { candidates += it.toRecord() }
            }
        }
        for (record in candidates.distinctBy { it.id }) {
            if (record.missing) continue
            if (destination.exists(RelativePath(record.relativePath))) {
                return DuplicateStatus.PreviouslyPublished(
                    path = record.relativePath,
                    jobId = record.jobId,
                    publishedAt = record.publishedAt,
                )
            }
            markMissing(record.id)
        }
        return DuplicateStatus.None
    }

    fun record(
        relativePath: RelativePath,
        metadata: TrackMetadataDto,
        jobId: String?,
        template: String,
        quality: AudioQuality,
        sizeBytes: Long,
        publishedAt: String = Time.nowIso(),
    ): PublishedRecord {
        val existing = db.withDb {
            it.publishedQueries.getPublishedByPath(relativePath.value).executeAsOneOrNull()
        }
        val record = PublishedRecord(
            id = existing?.id ?: Ids.newId(),
            relativePath = relativePath.value,
            normKey = normKey(metadata),
            spotifyTrackId = metadata.externalIds.spotifyTrackId,
            recordingMbid = metadata.externalIds.recordingMbid,
            youtubeVideoId = metadata.externalIds.youtubeVideoId,
            title = metadata.title,
            artists = metadata.artists,
            album = metadata.album,
            jobId = jobId,
            template = template,
            quality = quality,
            sizeBytes = sizeBytes,
            publishedAt = publishedAt,
            missing = false,
        )
        db.withDb { database ->
            if (existing == null) {
                database.publishedQueries.insertPublished(
                    record.id,
                    record.relativePath,
                    record.normKey,
                    record.spotifyTrackId,
                    record.recordingMbid,
                    record.youtubeVideoId,
                    record.title,
                    record.artists,
                    record.album,
                    record.jobId,
                    record.template,
                    record.quality.name,
                    record.sizeBytes,
                    record.publishedAt,
                    if (record.missing) 1 else 0,
                )
            } else {
                database.publishedQueries.updatePublished(
                    record.relativePath,
                    record.normKey,
                    record.spotifyTrackId,
                    record.recordingMbid,
                    record.youtubeVideoId,
                    record.title,
                    record.artists,
                    record.album,
                    record.jobId,
                    record.template,
                    record.quality.name,
                    record.sizeBytes,
                    record.publishedAt,
                    if (record.missing) 1 else 0,
                    record.id,
                )
            }
        }
        return record
    }

    fun find(id: String): PublishedRecord? =
        db.withDb { it.publishedQueries.getPublished(id).executeAsOneOrNull()?.toRecord() }

    fun markMissing(id: String) {
        db.withDb { it.publishedQueries.markPublishedMissing(id) }
    }

    fun deleteRecord(id: String) {
        db.withDb { it.publishedQueries.deletePublished(id) }
    }

    fun deleteRecordByPath(relativePath: String) {
        db.withDb { it.publishedQueries.deletePublishedByPath(relativePath) }
    }

    suspend fun deleteFromLibrary(id: String): PublishedRecord? {
        val record = find(id) ?: return null
        destination.delete(RelativePath(record.relativePath))
        deleteRecord(id)
        return record
    }

    fun list(query: String?, limit: Int, offset: Int): List<PublishedRecord> = db.withDb { database ->
        if (query.isNullOrBlank()) {
            database.publishedQueries.listPublished(limit.toLong(), offset.toLong())
                .executeAsList()
                .map { it.toRecord() }
        } else {
            database.publishedQueries.searchPublished("%$query%", limit.toLong(), offset.toLong())
                .executeAsList()
                .map { it.toRecord() }
        }
    }

    companion object {
        fun normKey(metadata: TrackMetadataDto): String = listOf(
            normalizedText(primaryArtistRaw(metadata.artists)),
            normalizedText(cleanTrackFilename(metadata.title, metadata.artists)),
            normalizedText(metadata.album.orEmpty()),
        ).joinToString("|")
    }
}

internal fun com.sayonara.app.db.Published_tracks.toRecord(): PublishedRecord = PublishedRecord(
    id = id,
    relativePath = relative_path,
    normKey = norm_key,
    spotifyTrackId = spotify_track_id,
    recordingMbid = recording_mbid,
    youtubeVideoId = youtube_video_id,
    title = title,
    artists = artists,
    album = album,
    jobId = job_id,
    template = template,
    quality = runCatching { AudioQuality.valueOf(quality) }.getOrDefault(AudioQuality.V0),
    sizeBytes = size_bytes,
    publishedAt = published_at,
    missing = missing != 0L,
)
