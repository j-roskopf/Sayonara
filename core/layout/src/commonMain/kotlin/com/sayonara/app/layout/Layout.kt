package com.sayonara.app.layout

/**
 * NFC normalization for path parts. Kotlin common has no normalizer, so each target
 * provides the platform implementation.
 */
expect fun normalizeNfc(value: String): String

data class LayoutContext(
    val title: String,
    val artists: String,
    val album: String? = null,
    val albumArtist: String? = null,
    val year: Int? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val playlistTitle: String? = null,
)

/** A relative path under the library root, always including the `.mp3` extension. */
data class RelativePath(val value: String) {
    override fun toString(): String = value
}

data class LayoutPreset(
    val id: String,
    val name: String,
    val template: String,
)

object LayoutPresets {
    val ArtistAlbumTitle = LayoutPreset(
        id = "artist-album-title",
        name = "Artist / Album / Title (MDL default)",
        template = "{artist}/{album}/{title}",
    )
    val ArtistAlbumNumbered = LayoutPreset(
        id = "artist-album-numbered",
        name = "Artist / Album / NN - Title",
        template = "{artist}/{album}/{track:02} - {title}",
    )
    val AlbumArtistYearAlbumNumbered = LayoutPreset(
        id = "albumartist-year-album-numbered",
        name = "Album Artist / Year - Album / NN - Title",
        template = "{albumArtist}/{year} - {album}/{track:02} - {title}",
    )
    val AlbumArtistAlbumDiscNumbered = LayoutPreset(
        id = "albumartist-album-disc-numbered",
        name = "Album Artist / Album / D-NN - Title",
        template = "{albumArtist}/{album}/{disc}-{track:02} - {title}",
    )
    val PlaylistFlat = LayoutPreset(
        id = "playlist-flat",
        name = "Playlists / Playlist / Artist - Title",
        template = "Playlists/{playlist}/{artist} - {title}",
    )

    val all: List<LayoutPreset> = listOf(
        ArtistAlbumTitle,
        ArtistAlbumNumbered,
        AlbumArtistYearAlbumNumbered,
        AlbumArtistAlbumDiscNumbered,
        PlaylistFlat,
    )

    fun byId(id: String): LayoutPreset? = all.firstOrNull { it.id == id }
}

object LayoutTokens {
    const val Artist = "artist"
    const val Artists = "artists"
    const val AlbumArtist = "albumArtist"
    const val Album = "album"
    const val Title = "title"
    const val Track = "track"
    const val Disc = "disc"
    const val Year = "year"
    const val Playlist = "playlist"

    val all = setOf(Artist, Artists, AlbumArtist, Album, Title, Track, Disc, Year, Playlist)
    val formatting = setOf(Track, Disc)
    val collapsing = setOf(Track, Disc, Year, Playlist)
}

sealed interface LayoutValidationError {
    val code: String
    val message: String

    data object EmptyTemplate : LayoutValidationError {
        override val code = "empty_template"
        override val message = "The template is empty."
    }

    data class UnclosedBrace(val segmentIndex: Int) : LayoutValidationError {
        override val code = "unclosed_brace"
        override val message = "A '{' is not closed with '}'."
    }

    data class UnknownToken(val token: String) : LayoutValidationError {
        override val code = "unknown_token"
        override val message = "Unknown token '{${token}}'."
    }

    data class BadFormatSpec(val spec: String) : LayoutValidationError {
        override val code = "bad_format_spec"
        override val message = "Invalid format specifier '{$spec}'. Only {track:NN} and {disc:NN} are supported."
    }

    data class AbsolutePath(val value: String) : LayoutValidationError {
        override val code = "absolute_path"
        override val message = "The template must be a relative path."
    }

    data object ParentSegment : LayoutValidationError {
        override val code = "parent_segment"
        override val message = "The template may not contain a '..' segment."
    }

    data object MissingTitle : LayoutValidationError {
        override val code = "missing_title"
        override val message = "The template must contain {title}."
    }

    data object MissingTitleInFileName : LayoutValidationError {
        override val code = "missing_title_in_filename"
        override val message = "The file name segment must contain {title}."
    }

    data object ExtensionNotAllowed : LayoutValidationError {
        override val code = "extension_not_allowed"
        override val message = "Do not add a file extension; .mp3 is added automatically."
    }
}

object LayoutTemplate {
    private val separatorChars = charArrayOf(' ', '-', '_', '.', '\u2013', '\u2014')

    fun validate(template: String): List<LayoutValidationError> {
        if (template.isBlank()) return listOf(LayoutValidationError.EmptyTemplate)
        val errors = mutableListOf<LayoutValidationError>()

        if (template.startsWith("/") || template.startsWith("\\") ||
            Regex("^[A-Za-z]:[/\\\\]").containsMatchIn(template)
        ) {
            errors += LayoutValidationError.AbsolutePath(template)
        }
        val rawSegments = template.split('/')
        if (rawSegments.any { it == ".." }) {
            errors += LayoutValidationError.ParentSegment
        }

        var sawTitle = false
        rawSegments.forEachIndexed { index, segment ->
            val parsed = parseSegment(segment)
            when (parsed) {
                is SegmentParseResult.Ok -> {
                    if (parsed.tokens.any { it is TemplateToken.Value && it.name == LayoutTokens.Title }) {
                        sawTitle = true
                    }
                    parsed.tokens.forEach { token ->
                        if (token is TemplateToken.Unknown) {
                            errors += LayoutValidationError.UnknownToken(token.name)
                        }
                    }
                }
                is SegmentParseResult.UnclosedBrace -> errors +=
                    LayoutValidationError.UnclosedBrace(index)
                is SegmentParseResult.BadFormat -> errors +=
                    LayoutValidationError.BadFormatSpec(parsed.spec)
                is SegmentParseResult.Unknown -> errors +=
                    LayoutValidationError.UnknownToken(parsed.name)
            }
        }

        val lastSegment = rawSegments.last()
        val lastParsed = parseSegment(lastSegment)
        if (lastParsed is SegmentParseResult.Ok &&
            lastParsed.tokens.none { it is TemplateToken.Value && it.name == LayoutTokens.Title }
        ) {
            errors += LayoutValidationError.MissingTitleInFileName
        }
        if (!sawTitle) errors += LayoutValidationError.MissingTitle
        if (lastSegment.matches(Regex(".+\\.[A-Za-z0-9]{2,5}$"))) {
            errors += LayoutValidationError.ExtensionNotAllowed
        }
        return errors.distinct()
    }

    fun renderPath(template: String, context: LayoutContext): RelativePath {
        val segments = renderSegments(template, context)
        return RelativePath(segments.joinToString("/") + ".mp3")
    }

    fun renderSegments(template: String, context: LayoutContext): List<String> {
        return template.split('/')
            .map { segment -> renderSegment(segment, context) }
            .filter { it.isNotEmpty() }
    }

    private fun renderSegment(segment: String, context: LayoutContext): String {
        val tokens = when (val parsed = parseSegment(segment)) {
            is SegmentParseResult.Ok -> parsed.tokens
            else -> return sanitizePathPart(segment)
        }
        val builder = StringBuilder()
        tokens.forEachIndexed { index, token ->
            when (token) {
                is TemplateToken.Text -> builder.append(token.value)
                is TemplateToken.Value -> {
                    val rendered = token.value(context)
                    if (rendered.isEmpty() && token.collapsing) {
                        val next = tokens.getOrNull(index + 1)
                        if (next is TemplateToken.Text) {
                            // Drop the separator run that follows the empty token.
                            val trimmed = next.value.trimStart(*separatorChars)
                            builder.append(trimmed)
                        } else {
                            // The token is the last thing in its segment: trim what precedes it.
                            var end = builder.length
                            while (end > 0 && builder[end - 1] in separatorChars) end--
                            builder.setLength(end)
                        }
                    } else {
                        builder.append(rendered)
                    }
                }
                else -> Unit
            }
        }
        // collapse runs of whitespace, then sanitize
        val collapsed = builder.toString().replace(Regex("\\s+"), " ").trim()
        return sanitizePathPart(collapsed)
    }

    private sealed interface SegmentParseResult {
        data class Ok(val tokens: List<TemplateToken>) : SegmentParseResult
        data object UnclosedBrace : SegmentParseResult
        data class BadFormat(val spec: String) : SegmentParseResult
        data class Unknown(val name: String) : SegmentParseResult
    }

    private sealed interface TemplateToken {
        val collapsing: Boolean

        data class Text(val value: String) : TemplateToken {
            override val collapsing = false
        }

        data class Value(
            val name: String,
            val width: Int?,
            override val collapsing: Boolean,
            val value: (LayoutContext) -> String,
        ) : TemplateToken

        data class Unknown(val name: String) : TemplateToken {
            override val collapsing = false
        }

    }

    private fun parseSegment(segment: String): SegmentParseResult {
        val tokens = mutableListOf<TemplateToken>()
        var index = 0
        while (index < segment.length) {
            val open = segment.indexOf('{', index)
            if (open < 0) {
                tokens += TemplateToken.Text(segment.substring(index))
                break
            }
            if (open > index) tokens += TemplateToken.Text(segment.substring(index, open))
            val close = segment.indexOf('}', open + 1)
            if (close < 0) return SegmentParseResult.UnclosedBrace
            val body = segment.substring(open + 1, close)
            if (body.isEmpty()) return SegmentParseResult.Unknown(body)
            val parts = body.split(':')
            val name = parts[0]
            if (name !in LayoutTokens.all) return SegmentParseResult.Unknown(name)
            val width = when {
                parts.size == 1 -> null
                parts.size == 2 -> {
                    if (name !in LayoutTokens.formatting) return SegmentParseResult.BadFormat(body)
                    val digits = parts[1]
                    if (!digits.all { it.isDigit() } || digits.isEmpty() || digits.length > 3) {
                        return SegmentParseResult.BadFormat(body)
                    }
                    digits.toInt()
                }
                else -> return SegmentParseResult.BadFormat(body)
            }
            tokens += tokenFor(name, width)
            index = close + 1
        }
        return SegmentParseResult.Ok(tokens)
    }

    private fun tokenFor(name: String, width: Int?): TemplateToken = when (name) {
        LayoutTokens.Artist -> TemplateToken.Value(
            name = name,
            width = null,
            collapsing = false,
        ) { ctx -> sanitizePathPart(primaryArtistRaw(ctx.artists), "Unknown Artist") }
        LayoutTokens.Artists -> TemplateToken.Value(
            name = name,
            width = null,
            collapsing = false,
        ) { ctx -> sanitizePathPart(ctx.artists.replace(";", ", "), "Unknown Artist") }
        LayoutTokens.AlbumArtist -> TemplateToken.Value(
            name = name,
            width = null,
            collapsing = false,
        ) { ctx ->
            val value = ctx.albumArtist?.takeIf { it.isNotBlank() } ?: primaryArtistRaw(ctx.artists)
            sanitizePathPart(value, "Unknown Artist")
        }
        LayoutTokens.Album -> TemplateToken.Value(
            name = name,
            width = null,
            collapsing = false,
        ) { ctx -> sanitizePathPart(ctx.album.orEmpty(), "Unknown Album") }
        LayoutTokens.Title -> TemplateToken.Value(
            name = name,
            width = null,
            collapsing = false,
        ) { ctx -> sanitizePathPart(cleanTrackFilename(ctx.title, ctx.artists), "Unknown Track") }
        LayoutTokens.Track -> TemplateToken.Value(
            name = name,
            width = width,
            collapsing = true,
        ) { ctx -> formatNumber(ctx.trackNumber, width) }
        LayoutTokens.Disc -> TemplateToken.Value(
            name = name,
            width = width,
            collapsing = true,
        ) { ctx -> formatNumber(ctx.discNumber, width) }
        LayoutTokens.Year -> TemplateToken.Value(
            name = name,
            width = null,
            collapsing = true,
        ) { ctx -> ctx.year?.takeIf { it in 1..9999 }?.toString().orEmpty() }
        LayoutTokens.Playlist -> TemplateToken.Value(
            name = name,
            width = null,
            collapsing = true,
        ) { ctx -> sanitizePathPart(ctx.playlistTitle.orEmpty()) }
        else -> TemplateToken.Unknown(name)
    }

    private fun formatNumber(value: Int?, width: Int?): String {
        if (value == null) return ""
        val text = value.toString()
        return if (width != null && text.length < width) {
            text.padStart(width, '0')
        } else {
            text
        }
    }
}

/** MDL `primary_artist_name`, before sanitizing. */
fun primaryArtistRaw(artists: String): String =
    splitArtists(artists).firstOrNull().orEmpty()

fun splitArtists(artists: String): List<String> =
    artists.split(Regex("(?i);|,|&|\\bfeat\\.?\\b|\\bfeaturing\\b|\\bft\\.?\\b|\\bwith\\b"))
        .map { it.trim() }
        .filter { it.isNotEmpty() }

/** MDL `primary_artist_name`. */
fun primaryArtistName(artists: String): String =
    sanitizePathPart(primaryArtistRaw(artists), "Unknown Artist")

/** MDL `clean_path_part` plus NFC/byte-truncation extras. */
fun sanitizePathPart(value: String, fallback: String = ""): String {
    var result = normalizeNfc(value).replace("\uFEFF", "")
    result = buildString(result.length) {
        result.forEach { ch ->
            append(
                if (ch in "<>:\"/\\|?*" || ch.code < 0x20 || ch.code == 0x7F) '-' else ch,
            )
        }
    }
    result = result.replace(Regex("\\s+"), " ").trim()
    result = result.trim(' ', '.', '-', '_')
    if (result.isEmpty()) return fallback
    if (result.uppercase() in WindowsReservedNames) {
        result += "_"
    }
    return truncateUtf8(result, 200)
}

/** MDL `clean_track_filename`. */
fun cleanTrackFilename(track: String, artists: String): String {
    var name = sanitizePathPart(track, "Unknown Track")
    val artistNames = artists.split(Regex("(?i),|;|&|\\bfeat\\.?\\b|\\bft\\.?\\b"))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    for (artist in artistNames) {
        val cleanedArtist = sanitizePathPart(artist)
        if (cleanedArtist.isEmpty()) continue
        val pattern = Regex.escape(cleanedArtist)
        name = name.replace(
            Regex("(?i)^\\s*$pattern\\s*[-_\u2013\u2014:]+\\s*"),
            "",
        )
        name = name.replace(
            Regex("(?i)\\s*[-_\u2013\u2014:]+\\s*$pattern\\s*$"),
            "",
        )
    }
    return sanitizePathPart(name, "Unknown Track")
}

/** MDL `normalized_text`: lowercased, punctuation collapsed to single spaces. */
fun normalizedText(value: String): String =
    value.lowercase()
        .map { ch -> if (ch in 'a'..'z' || ch in '0'..'9') ch else ' ' }
        .joinToString("")
        .split(' ')
        .filter { it.isNotEmpty() }
        .joinToString(" ")

fun normalizedCompactText(value: String): String =
    value.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }

private val WindowsReservedNames = setOf(
    "CON", "PRN", "AUX", "NUL",
    "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
    "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
)

private fun truncateUtf8(value: String, maxBytes: Int): String {
    if (value.encodeToByteArray().size <= maxBytes) return value
    val builder = StringBuilder()
    var bytes = 0
    var index = 0
    while (index < value.length) {
        val high = value[index]
        val codePoint: Int
        val length: Int
        if (high.isHighSurrogate() && index + 1 < value.length && value[index + 1].isLowSurrogate()) {
            codePoint = ((high.code - 0xD800) shl 10) + (value[index + 1].code - 0xDC00) + 0x10000
            length = 2
        } else {
            codePoint = high.code
            length = 1
        }
        val bytesNeeded = when {
            codePoint <= 0x7F -> 1
            codePoint <= 0x7FF -> 2
            codePoint <= 0xFFFF -> 3
            else -> 4
        }
        if (bytes + bytesNeeded > maxBytes) break
        builder.append(value, index, index + length)
        bytes += bytesNeeded
        index += length
    }
    return builder.toString()
}

data class PreviewRow(
    val label: String,
    val relativePath: String,
)

object LayoutPreview {
    fun defaultSamples(): List<LayoutContext> = listOf(
        LayoutContext(
            title = "Midnight City",
            artists = "M83",
            album = "Hurry Up, We're Dreaming",
            albumArtist = "M83",
            year = 2011,
            trackNumber = 1,
            discNumber = 1,
            playlistTitle = "Weekly Playlist 2026-05-05",
        ),
        LayoutContext(
            title = "Motion Picture Soundtrack",
            artists = "Radiohead",
            album = "Kid A",
            year = null,
            trackNumber = null,
        ),
        LayoutContext(
            title = "Never Let Me Down Again",
            artists = "Depeche Mode; Martin L. Gore",
            album = "Music for the Masses",
            albumArtist = "Depeche Mode",
            year = 1987,
            trackNumber = 2,
            discNumber = 1,
        ),
        LayoutContext(
            title = "AC/DC: Back in Black?",
            artists = "AC/DC",
            album = "Back in Black: The Hits",
            year = 1980,
            trackNumber = 3,
        ),
        LayoutContext(
            title = "A Very Long Track Name That Keeps Going And Going And Going Until It Becomes Absurd And Deliberately Exceeds The Normal Segment Length In Order To Exercise The Sanitizer And Truncation Rules Properly",
            artists = "Some Artist",
            album = "Some Album With A Really Long Name That Also Goes On And On For A While",
            year = 1999,
            trackNumber = 12,
            discNumber = 2,
        ),
    )

    fun rows(template: String, samples: List<LayoutContext> = defaultSamples()): List<PreviewRow> =
        samples.mapIndexed { index, context ->
            PreviewRow(
                label = "Example ${index + 1}",
                relativePath = LayoutTemplate.renderPath(template, context).value,
            )
        }

    fun preview(template: String, samples: List<LayoutContext> = defaultSamples()): List<PreviewRow> {
        if (LayoutTemplate.validate(template).isNotEmpty()) return emptyList()
        return rows(template, samples)
    }
}
