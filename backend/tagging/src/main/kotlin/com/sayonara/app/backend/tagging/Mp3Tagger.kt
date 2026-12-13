package com.sayonara.app.backend.tagging

import com.sayonara.app.api.TrackMetadataDto
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.contentType
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Path
import javax.imageio.ImageIO
import org.jaudiotagger.audio.mp3.MP3File
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.id3.ID3v23Frame
import org.jaudiotagger.tag.id3.ID3v23Tag
import org.jaudiotagger.tag.id3.framebody.FrameBodyWOAS
import org.jaudiotagger.tag.images.StandardArtwork
import org.jaudiotagger.tag.reference.ID3V2Version

data class Artwork(
    val bytes: ByteArray,
    val mimeType: String,
)

data class ArtworkFetch(
    val artwork: Artwork? = null,
    val warning: String? = null,
)

class ArtworkFetcher(
    private val httpClient: HttpClient,
    private val timeoutMillis: Long = 15_000,
    private val maxBytes: Long = 10L * 1024 * 1024,
) {
    suspend fun fetch(url: String?): ArtworkFetch {
        if (url.isNullOrBlank()) return ArtworkFetch()
        return runCatching {
            val response = httpClient.get(url) {
                timeout { requestTimeoutMillis = timeoutMillis }
            }
            if (response.status.value >= 400) {
                return@runCatching ArtworkFetch(warning = "Artwork fetch failed (${response.status.value}).")
            }
            val channel = response.bodyAsChannel()
            val packet = channel.readRemaining(maxBytes + 1)
            val bytes = packet.readByteArray()
            if (bytes.size > maxBytes) {
                return@runCatching ArtworkFetch(warning = "Artwork skipped: larger than 10 MB.")
            }
            val headerType = response.headers["Content-Type"]?.substringBefore(';')?.trim()?.lowercase()
            val mime = detectMimeType(headerType, url)
            val resized = downscaleIfNeeded(bytes)
            ArtworkFetch(Artwork(resized, mime))
        }.getOrElse { error ->
            ArtworkFetch(warning = "Artwork skipped: ${error.message ?: "download failed"}.")
        }
    }

    companion object {
        const val MaxDimension = 1200

        fun detectMimeType(contentType: String?, url: String): String {
            val type = contentType?.substringBefore(';')?.trim()?.lowercase()
            if (type == "image/jpeg" || type == "image/png") return type
            val path = url.substringBefore('?').lowercase()
            return if (path.endsWith(".png")) "image/png" else "image/jpeg"
        }

        fun downscaleIfNeeded(bytes: ByteArray): ByteArray {
            val image = runCatching { ImageIO.read(ByteArrayInputStream(bytes)) }.getOrNull() ?: return bytes
            if (image.width <= MaxDimension && image.height <= MaxDimension) return bytes
            val scale = minOf(
                MaxDimension.toDouble() / image.width,
                MaxDimension.toDouble() / image.height,
            )
            val width = (image.width * scale).toInt().coerceAtLeast(1)
            val height = (image.height * scale).toInt().coerceAtLeast(1)
            val output = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
            val graphics = output.createGraphics()
            try {
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                graphics.drawImage(image, 0, 0, width, height, null)
            } finally {
                graphics.dispose()
            }
            val buffer = ByteArrayOutputStream()
            val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
            val params = writer.defaultWriteParam.apply {
                compressionMode = javax.imageio.ImageWriteParam.MODE_EXPLICIT
                compressionQuality = 0.9f
            }
            javax.imageio.ImageIO.createImageOutputStream(buffer).use { stream ->
                writer.output = stream
                writer.write(null, javax.imageio.IIOImage(output, null, null), params)
            }
            writer.dispose()
            return buffer.toByteArray()
        }
    }
}

class Mp3Tagger {
    fun tag(file: Path, metadata: TrackMetadataDto, artwork: Artwork?): List<String> {
        val warnings = mutableListOf<String>()
        TagOptionSingleton.getInstance().setID3V2Version(ID3V2Version.ID3_V23)
        val audioFile = MP3File(file.toFile())
        runCatching { audioFile.delete() }
        val tag = ID3v23Tag()
        tag.setField(FieldKey.TITLE, metadata.title)
        tag.setField(FieldKey.ARTIST, metadata.artists.replace(";", "/"))
        val albumArtist = metadata.albumArtist?.takeIf { it.isNotBlank() }
            ?: metadata.artists.split(';').firstOrNull()?.trim().orEmpty()
        if (albumArtist.isNotEmpty()) tag.setField(FieldKey.ALBUM_ARTIST, albumArtist)
        metadata.album?.takeIf { it.isNotBlank() }?.let { tag.setField(FieldKey.ALBUM, it) }
        metadata.year?.let { tag.setField(FieldKey.YEAR, it.toString()) }
        metadata.trackNumber?.let { tag.setField(FieldKey.TRACK, it.toString()) }
        metadata.discNumber?.let { tag.setField(FieldKey.DISC_NO, it.toString()) }
        metadata.sourceUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let { url ->
            val frame = ID3v23Frame("WOAS")
            frame.body = FrameBodyWOAS(url)
            tag.setFrame(frame)
        }
        if (artwork != null) {
            runCatching {
                val image = StandardArtwork()
                image.binaryData = artwork.bytes
                image.mimeType = artwork.mimeType
                image.pictureType = 3
                image.description = "Front cover"
                tag.setField(image)
            }.onFailure { warnings += "Artwork could not be attached: ${it.message}" }
        }
        audioFile.tag = tag
        audioFile.commit()
        return warnings
    }
}
