package com.sayonara.app.layout

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

class PathParityTest {
    @Serializable
    private data class Fixture(val inputs: List<PathInput>)

    @Serializable
    private data class PathInput(
        val track: String,
        val artists: String,
        val album: String,
        val expectedPath: String,
    )

    private val fixture: Fixture = Json { ignoreUnknownKeys = true }
        .decodeFromString(File("../../test-fixtures/mdl/paths.json").readText())

    @Test
    fun `artist-album-title preset matches MDL for every fixture`() {
        fixture.inputs.forEach { input ->
            val context = LayoutContext(
                title = input.track,
                artists = input.artists,
                album = input.album,
            )
            assertEquals(
                input.expectedPath,
                LayoutTemplate.renderPath(LayoutPresets.ArtistAlbumTitle.template, context).value,
                "input=$input",
            )
        }
    }
}
