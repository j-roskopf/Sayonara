package com.sayonara.app.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LayoutTemplateTest {
    private fun render(template: String, context: LayoutContext): String =
        LayoutTemplate.renderPath(template, context).value

    @Test
    fun `renders every token`() {
        val context = LayoutContext(
            title = "Midnight City",
            artists = "M83; Anthony Gonzalez",
            album = "Hurry Up, We're Dreaming",
            albumArtist = "M83",
            year = 2011,
            trackNumber = 1,
            discNumber = 2,
            playlistTitle = "Weekly Playlist 2026-05-05",
        )
        assertEquals("M83", render("{artist}", context).removeSuffix(".mp3"))
        assertEquals("M83, Anthony Gonzalez", render("{artists}", context).removeSuffix(".mp3"))
        assertEquals("M83", render("{albumArtist}", context).removeSuffix(".mp3"))
        assertEquals("Hurry Up, We're Dreaming", render("{album}", context).removeSuffix(".mp3"))
        assertEquals("Midnight City", render("{title}", context).removeSuffix(".mp3"))
        assertEquals("01", render("{track:02}", context).removeSuffix(".mp3"))
        assertEquals("2", render("{disc}", context).removeSuffix(".mp3"))
        assertEquals("2011", render("{year}", context).removeSuffix(".mp3"))
        assertEquals("Weekly Playlist 2026-05-05", render("{playlist}", context).removeSuffix(".mp3"))
    }

    @Test
    fun `uses fallbacks for blank values`() {
        val blank = LayoutContext(title = "", artists = "", album = null, albumArtist = null)
        assertEquals("Unknown Artist", primaryArtistName(""))
        assertEquals("Unknown Album", render("{album}", blank).removeSuffix(".mp3"))
        assertEquals("Unknown Track", render("{title}", blank).removeSuffix(".mp3"))
        assertEquals("Unknown Artist", render("{albumArtist}", blank).removeSuffix(".mp3"))
    }

    @Test
    fun `primary artist splits on every MDL separator`() {
        val artists = listOf(
            "A; B",
            "A, B",
            "A & B",
            "A feat. B",
            "A featuring B",
            "A ft. B",
            "A with B",
            "A FEAT B",
        )
        artists.forEach { credit ->
            assertEquals("A", primaryArtistName(credit), credit)
        }
    }

    @Test
    fun `artists token keeps full credit with commas`() {
        val context = LayoutContext(title = "T", artists = "A; B; C")
        assertEquals("A, B, C", render("{artists}", context).removeSuffix(".mp3"))
    }

    @Test
    fun `cleans artist prefixes and suffixes from the title`() {
        assertEquals(
            "Song",
            cleanTrackFilename("Artist - Song", "Artist"),
        )
        assertEquals(
            "Song",
            cleanTrackFilename("Song - Artist", "Artist"),
        )
        assertEquals(
            "Song",
            cleanTrackFilename("Artist – Song", "Artist"),
        )
        assertEquals(
            "Song",
            cleanTrackFilename("Other - Song", "Artist; Other"),
        )
        assertEquals(
            "Artist - Song",
            cleanTrackFilename("Artist - Song", "Different Artist"),
        )
    }

    @Test
    fun `collapses empty track number with following separator`() {
        val context = LayoutContext(title = "Title", artists = "Artist", trackNumber = null)
        assertEquals("Title.mp3", render("{track:02} - {title}", context))
    }

    @Test
    fun `collapses empty year with following separator`() {
        val context = LayoutContext(title = "T", artists = "A", album = "Album", year = null)
        assertEquals("Album", render("{year} - {album}", context).removeSuffix(".mp3"))
    }

    @Test
    fun `collapses empty disc with following separator`() {
        val context = LayoutContext(
            title = "Title",
            artists = "Artist",
            trackNumber = 7,
            discNumber = null,
        )
        assertEquals("07 - Title.mp3", render("{disc}-{track:02} - {title}", context))
    }

    @Test
    fun `keeps separators when track number exists`() {
        val context = LayoutContext(title = "Title", artists = "Artist", trackNumber = 7)
        assertEquals("07 - Title.mp3", render("{track:02} - {title}", context))
    }

    @Test
    fun `drops empty segments`() {
        val context = LayoutContext(
            title = "Title",
            artists = "Artist",
            playlistTitle = null,
            trackNumber = null,
        )
        assertEquals(
            "Playlists/Artist - Title.mp3",
            render("Playlists/{playlist}/{artist} - {title}", context),
        )
    }

    @Test
    fun `sanitizes every illegal character`() {
        assertEquals(
            "A-B-C-D-E-F-G-H-I-J",
            sanitizePathPart("A/B:C*D?E\"F<G>H|I\\J"),
        )
        assertEquals("A-B", sanitizePathPart("A\u0000B"))
        assertEquals("A-B", sanitizePathPart("A\u007FB"))
    }

    @Test
    fun `strips leading and trailing dots dashes underscores and spaces`() {
        assertEquals("name", sanitizePathPart("  .-_name-_.  "))
    }

    @Test
    fun `collapses whitespace`() {
        assertEquals("a b c", sanitizePathPart("a    b   c"))
    }

    @Test
    fun `strips BOM and normalizes NFC`() {
        assertEquals("Album", sanitizePathPart("\uFEFFAlbum"))
        assertEquals("café", sanitizePathPart("cafe\u0301"))
    }

    @Test
    fun `protects every Windows reserved name`() {
        val reserved = listOf(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
        )
        reserved.forEach { name ->
            assertEquals("${name}_", sanitizePathPart(name))
            assertEquals("${name.lowercase()}_", sanitizePathPart(name.lowercase()))
        }
        assertEquals("CONCERT", sanitizePathPart("CONCERT"))
    }

    @Test
    fun `truncates to 200 UTF-8 bytes without splitting a code point`() {
        val ascii = "a".repeat(250)
        assertEquals(200, sanitizePathPart(ascii).encodeToByteArray().size)

        val accented = "é".repeat(150)
        val truncated = sanitizePathPart(accented)
        assertEquals(200, truncated.encodeToByteArray().size)

        val emoji = "🎵".repeat(80)
        val truncatedEmoji = sanitizePathPart(emoji)
        assertTrue(truncatedEmoji.encodeToByteArray().size <= 200)
        assertTrue(truncatedEmoji.encodeToByteArray().size % 4 == 0)
    }

    @Test
    fun `validates every error case`() {
        fun codes(template: String) = LayoutTemplate.validate(template).map { it.code }.toSet()

        assertEquals(setOf("empty_template"), codes("   "))
        assertEquals(setOf("unclosed_brace", "missing_title"), codes("{title"))
        assertEquals(setOf("unclosed_brace", "unknown_token", "missing_title"), codes("{nope}/{title"))
        assertEquals(setOf("unknown_token"), codes("{nope}/{title}"))
        assertEquals(setOf("bad_format_spec", "missing_title"), codes("{title:02}"))
        assertEquals(setOf("absolute_path"), codes("/{artist}/{title}"))
        assertEquals(setOf("absolute_path"), codes("C:/{artist}/{title}"))
        assertEquals(setOf("parent_segment"), codes("../{title}"))
        assertEquals(setOf("missing_title", "missing_title_in_filename"), codes("{artist}/{album}"))
        assertEquals(setOf("missing_title", "missing_title_in_filename"), codes("Artist/{album}"))
        assertEquals(setOf("extension_not_allowed"), codes("{artist}/{title}.mp3"))
        assertTrue(codes("{artist}/{album}/{track:02} - {title}").isEmpty())
    }

    @Test
    fun `preset ids are stable and unique`() {
        val ids = LayoutPresets.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(
            listOf(
                "artist-album-title",
                "artist-album-numbered",
                "albumartist-year-album-numbered",
                "albumartist-album-disc-numbered",
                "playlist-flat",
            ),
            ids,
        )
        LayoutPresets.all.forEach { preset ->
            assertTrue(LayoutTemplate.validate(preset.template).isEmpty(), preset.id)
        }
    }

    @Test
    fun `preview renders rows for valid templates and nothing for invalid ones`() {
        assertEquals(5, LayoutPreview.rows("{artist}/{album}/{title}").size)
        assertTrue(LayoutPreview.preview("{artist}").isEmpty())
    }
}
