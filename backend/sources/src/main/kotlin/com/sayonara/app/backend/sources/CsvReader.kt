package com.sayonara.app.backend.sources

import com.sayonara.app.api.ApiErrorCodes
import com.sayonara.app.api.CsvUpload
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.backend.ApiException
import com.sayonara.app.backend.BackendConfig
import com.sayonara.app.backend.Ids
import com.sayonara.app.backend.SayonaraDb
import com.sayonara.app.backend.Time
import io.ktor.http.HttpStatusCode
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant

object CsvReader {
    private val requiredColumns = listOf("Track Name", "Album Name", "Artist Name(s)")
    private val trackNumberColumns = listOf("Track Number", "Track #")
    private val yearColumns = listOf("Release Date", "Year")
    private val artworkColumns = listOf("Album Image URL", "Artwork URL", "Image URL", "Cover URL")

    fun read(text: String): List<TrackMetadataDto> {
        val rows = CsvTokenizer.tokenize(text.removePrefix("\uFEFF"))
        if (rows.isEmpty()) throw invalidCsv("The CSV file is empty.")
        val header = rows.first().map { it.trim() }
        val missing = requiredColumns.filter { it !in header }
        if (missing.isNotEmpty()) {
            throw invalidCsv(
                "The CSV is missing required column(s): ${missing.joinToString(", ")}.",
                missing.associateWith { "required" },
            )
        }
        val index = header.withIndex().associate { (position, name) -> name to position }
        fun rowValue(row: List<String>, name: String): String? =
            index[name]?.let { row.getOrNull(it)?.trim() }?.takeIf { it.isNotEmpty() }

        return rows.drop(1).mapNotNull { row ->
            val trackName = rowValue(row, "Track Name")
            val artists = rowValue(row, "Artist Name(s)")
            if (trackName.isNullOrBlank() || artists.isNullOrBlank()) return@mapNotNull null
            val album = rowValue(row, "Album Name").orEmpty()
            TrackMetadataDto(
                title = trackName,
                artists = artists,
                album = album,
                year = yearColumns.firstNotNullOfOrNull { column ->
                    releaseYear(rowValue(row, column))
                },
                trackNumber = trackNumberColumns.firstNotNullOfOrNull { column ->
                    numericValue(rowValue(row, column))
                },
                // MDL bug fix: Disc Number is the disc, never a fallback for the track number.
                discNumber = numericValue(rowValue(row, "Disc Number")),
                artworkUrl = artworkColumns.firstNotNullOfOrNull { rowValue(row, it) },
            )
        }
    }

    private fun releaseYear(value: String?): Int? =
        Regex("^\\d{4}").find(value.orEmpty())?.value?.toIntOrNull()

    private fun numericValue(value: String?): Int? =
        value?.trim()?.toIntOrNull()

    private fun invalidCsv(message: String, details: Map<String, String> = emptyMap()): ApiException =
        ApiException(ApiErrorCodes.CsvInvalid, message, HttpStatusCode.BadRequest, details)
}

/** Minimal RFC 4180 tokenizer: quoted fields, escaped quotes, embedded newlines. */
object CsvTokenizer {
    fun tokenize(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var index = 0
        fun endField() {
            row += field.toString()
            field.setLength(0)
        }
        fun endRow() {
            endField()
            if (row.any { it.isNotEmpty() } || row.size > 1) rows += row
            row = mutableListOf()
        }
        while (index < text.length) {
            val ch = text[index]
            when {
                inQuotes -> when {
                    ch == '"' && index + 1 < text.length && text[index + 1] == '"' -> {
                        field.append('"')
                        index++
                    }
                    ch == '"' -> inQuotes = false
                    else -> field.append(ch)
                }
                ch == '"' -> inQuotes = true
                ch == ',' -> endField()
                ch == '\r' -> Unit
                ch == '\n' -> endRow()
                else -> field.append(ch)
            }
            index++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }
}

class CsvUploadService(
    private val config: BackendConfig,
    private val db: SayonaraDb,
    private val clock: () -> Instant = Instant::now,
) {
    val uploadsDir: Path = config.configDir.resolve("uploads")

    fun upload(filename: String, bytes: ByteArray): CsvUpload {
        if (bytes.size > 5 * 1024 * 1024) {
            throw ApiException(
                ApiErrorCodes.CsvInvalid,
                "The CSV is larger than 5 MB.",
                HttpStatusCode.BadRequest,
            )
        }
        val text = bytes.toString(Charsets.UTF_8)
        val tracks = CsvReader.read(text)
        Files.createDirectories(uploadsDir)
        val id = Ids.newId()
        val path = uploadsDir.resolve("$id.csv")
        Files.write(path, bytes)
        val expiresAt = clock().plus(Duration.ofHours(24)).toString()
        db.withDb {
            it.uploadsQueries.insertUpload(id, filename, path.toString(), tracks.size.toLong(), expiresAt)
        }
        return CsvUpload(uploadId = id, filename = filename, rowCount = tracks.size, expiresAt = expiresAt)
    }

    fun resolve(uploadId: String): ResolvedSource {
        val upload = db.withDb { it.uploadsQueries.getUpload(uploadId).executeAsOneOrNull() }
            ?: throw ApiException(
                ApiErrorCodes.UploadExpired,
                "That CSV upload is gone. Upload it again.",
                HttpStatusCode.NotFound,
            )
        if (Instant.parse(upload.expires_at).isBefore(clock())) {
            delete(uploadId)
            throw ApiException(
                ApiErrorCodes.UploadExpired,
                "That CSV upload expired. Upload it again.",
                HttpStatusCode.Gone,
            )
        }
        val path = Path.of(upload.path)
        if (!Files.isRegularFile(path)) {
            delete(uploadId)
            throw ApiException(
                ApiErrorCodes.UploadExpired,
                "That CSV upload expired. Upload it again.",
                HttpStatusCode.Gone,
            )
        }
        val tracks = CsvReader.read(Files.readString(path))
        return ResolvedSource(
            kind = SourceKind.SpotifyCsv,
            title = upload.filename,
            playlistTitle = null,
            tracks = tracks,
        )
    }

    fun delete(uploadId: String) {
        val row = db.withDb { it.uploadsQueries.getUpload(uploadId).executeAsOneOrNull() }
        row?.let { Files.deleteIfExists(Path.of(it.path)) }
        db.withDb { it.uploadsQueries.deleteUpload(uploadId) }
    }

    fun purgeExpired() {
        val now = clock()
        db.withDb { database ->
            database.uploadsQueries.listExpiredUploads(now.toString()).executeAsList().forEach { row ->
                Files.deleteIfExists(Path.of(row.path))
            }
            database.uploadsQueries.purgeExpiredUploads(now.toString())
        }
    }
}
