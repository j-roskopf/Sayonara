package com.sayonara.app

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ShareIntentTest {
    @Test
    fun `extracts the first URL from an ACTION_SEND intent`() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "Listening to https://open.spotify.com/album/abc123 right now")
        }
        assertEquals("https://open.spotify.com/album/abc123", ShareIntentParser.sourceFrom(intent))
    }

    @Test
    fun `keeps a bare Spotify URI`() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            putExtra(Intent.EXTRA_TEXT, "spotify:album:abc123")
        }
        assertEquals("spotify:album:abc123", ShareIntentParser.sourceFrom(intent))
    }

    @Test
    fun `ignores other intents and blank text`() {
        assertNull(ShareIntentParser.sourceFrom(Intent(Intent.ACTION_VIEW)))
        assertNull(ShareIntentParser.sourceFrom(Intent(Intent.ACTION_SEND).apply { putExtra(Intent.EXTRA_TEXT, "  ") }))
        assertNull(ShareIntentParser.sourceFrom(null))
    }
}
