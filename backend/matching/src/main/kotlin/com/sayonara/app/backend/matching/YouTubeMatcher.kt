package com.sayonara.app.backend.matching

import com.sayonara.app.api.CandidateDto
import com.sayonara.app.api.MatchDto
import com.sayonara.app.api.ReviewReason
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.backend.ytdlp.YtDlp
import com.sayonara.app.backend.ytdlp.YtDlpErrors
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class MatchOutcome(
    val match: MatchDto?,
    val candidates: List<CandidateDto>,
    val reviewReason: ReviewReason?,
)

class YouTubeMatcher(
    private val ytDlp: YtDlp,
) {
    suspend fun match(
        track: TrackMetadataDto,
        searchResults: Int,
        minScore: Int,
    ): MatchOutcome {
        val query = YtDlpErrors.searchQuery(track.artists, track.title, track.album)
        val raw = ytDlp.search(query, searchResults.coerceIn(1, 25))
        val candidates = raw.mapNotNull { mapCandidate(it) }
        if (candidates.isEmpty()) {
            return MatchOutcome(null, emptyList(), ReviewReason.NoCandidates)
        }

        val expectedDuration = track.durationMs
        val withinGate = mutableListOf<CandidateDto>()
        val rejected = mutableListOf<Pair<Long, CandidateDto>>()
        candidates.forEach { candidate ->
            val delta = durationDelta(expectedDuration, candidate.durationMs)
            if (expectedDuration != null && delta != null && delta > 10_000) {
                rejected += delta to candidate.copy(durationDeltaMs = delta)
            } else {
                withinGate += candidate.copy(durationDeltaMs = delta)
            }
        }

        if (withinGate.isEmpty()) {
            val closest = rejected.minByOrNull { it.first }?.second
            return MatchOutcome(
                match = null,
                candidates = listOfNotNull(closest),
                reviewReason = ReviewReason.DurationMismatch,
            )
        }

        val scored = withinGate
            .map { candidate -> MatchScorer.scoreAndRank(track, candidate) }
            .sortedWith(RankComparator.reversed())

        val best = scored.first()
        val threshold = minScore.coerceIn(0, 200)
        val bestCandidate = withDelta(track, best)
        return if (best.score >= threshold) {
            MatchOutcome(
                match = MatchDto(
                    videoId = bestCandidate.videoId,
                    url = bestCandidate.url,
                    title = bestCandidate.title,
                    channel = bestCandidate.channel,
                    score = best.score,
                    reasons = best.reasons,
                ),
                candidates = emptyList(),
                reviewReason = null,
            )
        } else {
            MatchOutcome(
                match = null,
                candidates = scored.take(5).map { withDelta(track, it) },
                reviewReason = ReviewReason.BelowThreshold,
            )
        }
    }

    private fun withDelta(track: TrackMetadataDto, scored: ScoredCandidate): CandidateDto {
        val candidate = scored.candidate
        return candidate.copy(
            score = scored.score,
            reasons = scored.reasons,
            durationDeltaMs = durationDelta(track.durationMs, candidate.durationMs) ?: candidate.durationDeltaMs,
        )
    }

    fun mapCandidate(entry: JsonObject): CandidateDto? {
        val videoId = entry.string("id") ?: return null
        val url = candidateUrl(entry) ?: return null
        val title = entry.string("title") ?: url
        return CandidateDto(
            videoId = videoId,
            url = url,
            title = title,
            channel = entry.string("channel") ?: entry.string("uploader"),
            durationMs = candidateDurationMs(entry),
            viewCount = entry.long("view_count"),
            thumbnailUrl = thumbnailUrl(entry),
            score = 0,
        )
    }

    companion object {
        fun candidateUrl(entry: JsonObject): String? {
            listOf("webpage_url", "original_url", "url").forEach { key ->
                entry.string(key)?.let { value ->
                    if (value.startsWith("http://") || value.startsWith("https://")) return value
                }
            }
            val id = entry.string("id") ?: return null
            return "https://www.youtube.com/watch?v=$id"
        }

        fun candidateDurationMs(entry: JsonObject): Long? {
            val duration = entry["duration"]
            if (duration is JsonPrimitive) {
                val seconds = duration.content.toDoubleOrNull()
                if (seconds != null) return (seconds * 1000).toLong()
            }
            val durationString = entry.string("duration_string") ?: return null
            if (':' !in durationString) return null
            var total = 0L
            durationString.split(':').forEach { part ->
                val value = part.toLongOrNull() ?: return null
                total = total * 60 + value
            }
            return total * 1000
        }

        private fun durationDelta(expected: Long?, actual: Long?): Long? =
            if (expected != null && expected > 0 && actual != null && actual > 0) {
                kotlin.math.abs(expected - actual)
            } else {
                null
            }

        private fun thumbnailUrl(entry: JsonObject): String? {
            val thumbnails = entry["thumbnails"]
            if (thumbnails is JsonArray) {
                return thumbnails.mapNotNull { it as? JsonObject }
                    .maxByOrNull { image ->
                        (image.long("width") ?: 0) * (image.long("height") ?: 0)
                    }
                    ?.string("url")
            }
            return entry.string("thumbnail")
        }

        private fun JsonObject.string(key: String): String? {
            val element = this[key] ?: return null
            val primitive = element as? kotlinx.serialization.json.JsonPrimitive ?: return null
            if (primitive is kotlinx.serialization.json.JsonNull) return null
            return primitive.content.takeIf { it.isNotBlank() }
        }

        private fun JsonObject.long(key: String): Long? =
            this[key]?.jsonPrimitive?.content?.toLongOrNull()
    }
}
