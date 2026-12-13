package com.sayonara.app.backend.matching

import com.sayonara.app.api.CandidateDto
import com.sayonara.app.api.TrackMetadataDto
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class MatchParityTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val fixtures = File("../../test-fixtures/mdl/matching")
        .listFiles()
        .orEmpty()
        .filter { it.extension == "json" }
        .sortedBy { it.name }

    @Test
    fun `has thirty MDL fixtures`() {
        assertEquals(30, fixtures.size)
    }

    @Test
    fun `scores reasons and ranking match MDL for every fixture`() {
        fixtures.forEach { file ->
            val root = json.parseToJsonElement(file.readText()).jsonObject
            val trackJson = root["track"]!!.jsonObject
            val track = TrackMetadataDto(
                title = trackJson["title"]!!.jsonPrimitive.content,
                artists = trackJson["artists"]!!.jsonPrimitive.content,
                album = trackJson["album"]!!.jsonPrimitive.content,
                durationMs = trackJson["durationMs"]!!.jsonPrimitive.content.toLong(),
            )
            val candidates = root["candidates"]!!.jsonArray.map { element ->
                val candidate = element.jsonObject
                CandidateDto(
                    videoId = candidate["videoId"]!!.jsonPrimitive.content,
                    url = candidate["url"]!!.jsonPrimitive.content,
                    title = candidate["title"]!!.jsonPrimitive.content,
                    channel = candidate["channel"]?.jsonPrimitive?.content,
                    durationMs = candidate["durationMs"]?.jsonPrimitive?.content?.toLong(),
                    viewCount = candidate["viewCount"]?.jsonPrimitive?.content?.toLong(),
                    score = 0,
                )
            }
            val expectedScores = root["expectedScores"]!!.jsonObject
            val scored = candidates.map { MatchScorer.scoreAndRank(track, it) }

            scored.forEach { result ->
                val expected = expectedScores[result.candidate.videoId]!!.jsonObject
                assertEquals(
                    expected["score"]!!.jsonPrimitive.content.toInt(),
                    result.score,
                    "${file.name} ${result.candidate.videoId} score",
                )
                assertEquals(
                    expected["reasons"]!!.jsonArray.map { it.jsonPrimitive.content }.sorted(),
                    result.reasons.sorted(),
                    "${file.name} ${result.candidate.videoId} reasons",
                )
                assertEquals(
                    expected["rank"]!!.jsonArray.map { it.jsonPrimitive.content.toInt() },
                    result.rank,
                    "${file.name} ${result.candidate.videoId} rank",
                )
            }

            val ranked = scored.sortedWith(RankComparator.reversed())
            assertEquals(
                root["rankedVideoIds"]!!.jsonArray.map { it.jsonPrimitive.content },
                ranked.map { it.candidate.videoId },
                "${file.name} ranking",
            )

            val chosen = root["chosen"]
            val minScore = root["minScore"]!!.jsonPrimitive.content.toInt()
            if (chosen == null || chosen.toString() == "null") {
                assertEquals(true, ranked.first().score < minScore, "${file.name} expected no selection")
            } else {
                val chosenJson = chosen.jsonObject
                assertEquals(
                    chosenJson["url"]!!.jsonPrimitive.content,
                    ranked.first().candidate.url,
                    "${file.name} chosen url",
                )
                assertEquals(
                    chosenJson["score"]!!.jsonPrimitive.content.toInt(),
                    ranked.first().score,
                    "${file.name} chosen score",
                )
                assertEquals(
                    chosenJson["reasons"]!!.jsonArray.map { it.jsonPrimitive.content }.sorted(),
                    ranked.first().reasons.sorted(),
                    "${file.name} chosen reasons",
                )
            }
        }
    }
}
