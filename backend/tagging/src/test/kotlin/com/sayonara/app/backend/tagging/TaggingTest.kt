package com.sayonara.app.backend.tagging

import com.sayonara.app.api.TrackMetadataDto
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import org.jaudiotagger.audio.mp3.MP3File
import org.jaudiotagger.tag.FieldKey
import com.sayonara.app.backend.testing.FakeYtDlp

class TaggingTest {
    private val metadata = TrackMetadataDto(
        title = "Track Title",
        artists = "Artist One; Artist Two",
        album = "Album",
        albumArtist = "Album Artist",
        year = 2021,
        trackNumber = 3,
        discNumber = 2,
        sourceUrl = "https://www.youtube.com/watch?v=abc",
    )

    @Test
    fun `writes every ID3v2_3 frame and reads it back`() {
        val target = Files.createTempFile("sayonara-tag", ".mp3").also { file ->
            Files.copy(FakeYtDlp.defaultSilenceFixture(), file, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
        val artwork = Artwork(tinyPng, "image/png")
        val warnings = Mp3Tagger().tag(target, metadata, artwork)
        assertTrue(warnings.isEmpty())

        val audio = MP3File(target.toFile())
        val tag = audio.tag
        assertNotNull(tag)
        assertEquals("Track Title", tag.getFirst(FieldKey.TITLE))
        assertEquals("Artist One/Artist Two", tag.getFirst(FieldKey.ARTIST).replace("/ ", "/"))
        assertEquals("Album Artist", tag.getFirst(FieldKey.ALBUM_ARTIST))
        assertEquals("Album", tag.getFirst(FieldKey.ALBUM))
        assertEquals("2021", tag.getFirst(FieldKey.YEAR))
        assertEquals("3", tag.getFirst(FieldKey.TRACK))
        assertEquals("2", tag.getFirst(FieldKey.DISC_NO))
        assertFalse(tag.getFields(FieldKey.COVER_ART).isEmpty())
    }

    @Test
    fun `falls back to the primary artist for album artist`() {
        val target = Files.createTempFile("sayonara-tag2", ".mp3")
        Files.copy(FakeYtDlp.defaultSilenceFixture(), target, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        Mp3Tagger().tag(target, metadata.copy(albumArtist = null), null)
        assertEquals("Artist One", MP3File(target.toFile()).tag.getFirst(FieldKey.ALBUM_ARTIST))
    }

    @Test
    fun `downscales images over 1200 pixels`() {
        val image = BufferedImage(2400, 100, BufferedImage.TYPE_INT_RGB)
        val graphics = image.createGraphics()
        graphics.color = Color.BLUE
        graphics.fillRect(0, 0, 2400, 100)
        graphics.dispose()
        val buffer = ByteArrayOutputStream()
        ImageIO.write(image, "png", buffer)
        val scaled = ArtworkFetcher.downscaleIfNeeded(buffer.toByteArray())
        val decoded = ImageIO.read(java.io.ByteArrayInputStream(scaled))
        assertEquals(1200, decoded.width)
        assertEquals(50, decoded.height)
    }

    @Test
    fun `a failed artwork fetch still produces a tagged file and a warning`() = runTest {
        val client = HttpClient(MockEngine {
            respond("nope", HttpStatusCode.InternalServerError, headersOf(HttpHeaders.ContentType, "text/plain"))
        })
        val fetch = ArtworkFetcher(client).fetch("https://example.test/art.jpg")
        assertTrue(fetch.artwork == null)
        assertNotNull(fetch.warning)

        val target = Files.createTempFile("sayonara-tag3", ".mp3")
        Files.copy(FakeYtDlp.defaultSilenceFixture(), target, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        val warnings = Mp3Tagger().tag(target, metadata, fetch.artwork) + listOfNotNull(fetch.warning)
        assertTrue(warnings.isNotEmpty())
        assertEquals("Track Title", MP3File(target.toFile()).tag.getFirst(FieldKey.TITLE))
    }

    private val tinyPng: ByteArray = java.util.Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
    )
}
