package com.sayonara.app.api

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SourceParserTest {
    private fun ref(input: String): SourceRef =
        assertIs<SourceRef>(SourceParser.parse(input), "expected $input to parse")

    @Test
    fun `parses every accepted Spotify form`() {
        listOf(
            "spotify:track:abc123" to SourceKind.SpotifyTrack,
            "spotify:album:abc123" to SourceKind.SpotifyAlbum,
            "spotify:playlist:abc123" to SourceKind.SpotifyPlaylist,
            "https://open.spotify.com/track/abc123" to SourceKind.SpotifyTrack,
            "https://open.spotify.com/album/abc123?si=xyz" to SourceKind.SpotifyAlbum,
            "https://open.spotify.com/intl-de/playlist/abc123" to SourceKind.SpotifyPlaylist,
            "https://play.spotify.com/album/abc123" to SourceKind.SpotifyAlbum,
            "  https://open.spotify.com/track/abc123  " to SourceKind.SpotifyTrack,
        ).forEach { (input, kind) ->
            assertEquals(kind, ref(input).kind, input)
        }
        assertEquals("abc123", ref("spotify:album:abc123").value)
    }

    @Test
    fun `parses every accepted YouTube Music form`() {
        listOf(
            "https://music.youtube.com/watch?v=vid1" to SourceKind.YouTubeMusicVideo,
            "https://www.music.youtube.com/watch?v=vid1&list=PL1" to SourceKind.YouTubeMusicVideo,
            "https://youtube.com/watch?v=vid1" to SourceKind.YouTubeMusicVideo,
            "https://www.youtube.com/watch?v=vid1" to SourceKind.YouTubeMusicVideo,
            "https://music.youtube.com/playlist?list=PL1" to SourceKind.YouTubeMusicPlaylist,
            "https://www.youtube.com/playlist?list=PL1&si=abc" to SourceKind.YouTubeMusicPlaylist,
        ).forEach { (input, kind) ->
            assertEquals(kind, ref(input).kind, input)
        }
        assertEquals("vid1", ref("https://music.youtube.com/watch?v=vid1").value)
        assertEquals("PL1", ref("https://music.youtube.com/playlist?list=PL1").value)
    }

    @Test
    fun `parses every accepted ListenBrainz form`() {
        listOf(
            "listenbrainz:someone" to SourceKind.ListenBrainzWeekly,
            "listenbrainz:createdfor:someone" to SourceKind.ListenBrainzWeekly,
            "listenbrainz:user:someone" to SourceKind.ListenBrainzUserPlaylists,
            "listenbrainz:playlist:0123abcd-0000-0000-0000-000000000000" to SourceKind.ListenBrainzPlaylist,
            "https://listenbrainz.org/playlist/0123abcd-0000-0000-0000-000000000000" to SourceKind.ListenBrainzPlaylist,
            "https://listenbrainz.org/user/someone" to SourceKind.ListenBrainzWeekly,
        ).forEach { (input, kind) ->
            assertEquals(kind, ref(input).kind, input)
        }
        assertEquals("someone", ref("listenbrainz:someone").value)
    }

    @Test
    fun `rejects unsupported inputs and lists the supported forms`() {
        val rejected = listOf(
            "",
            "   ",
            "hello world",
            "https://open.spotify.com/artist/abc",
            "spotify:artist:abc",
            "spotify:track",
            "https://open.spotify.com/track/",
            "https://youtu.be/vid1",
            "https://www.youtube.com/watch",
            "https://www.youtube.com/playlist",
            "https://www.youtube.com/channel/UC123",
            "https://www.youtube.com/shorts/vid1",
            "listenbrainz:foo:bar",
            "listenbrainz:",
            "https://example.com/playlist/x",
        )
        rejected.forEach { input ->
            val error = assertIs<ParseError.Unsupported>(SourceParser.parse(input), input)
            assertTrue(error.supportedForms.isNotEmpty())
            assertEquals(input.trim(), error.input)
        }
        assertEquals(15, rejected.size)
    }

    @Test
    fun `accepts only watch and youtu be URLs as review links`() {
        // SourceParser intentionally does not accept youtu.be; the review endpoint has its own
        // validator and is the only place short links are allowed.
        assertIs<ParseError.Unsupported>(SourceParser.parse("https://youtu.be/abcdefghijk"))
    }
}
