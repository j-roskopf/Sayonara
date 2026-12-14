package com.sayonara.app.backend.testing

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Creates a scenario directory for `backend/testing/fake-yt-dlp` and exposes the env the
 * server needs to run it. Test-only.
 */
class FakeYtDlp(
    val scenarioDir: Path,
    val script: Path = defaultScript(),
) {
    init {
        Files.createDirectories(scenarioDir)
        Files.writeString(scenarioDir.resolve("mode.txt"), "success")
        Files.writeString(scenarioDir.resolve("version.txt"), "2026.12.01")
        Files.copy(
            defaultSilenceFixture(),
            scenarioDir.resolve("download.mp3"),
            StandardCopyOption.REPLACE_EXISTING,
        )
    }

    fun mode(mode: String): FakeYtDlp {
        Files.writeString(scenarioDir.resolve("mode.txt"), mode)
        return this
    }

    fun version(version: String): FakeYtDlp {
        Files.writeString(scenarioDir.resolve("version.txt"), version)
        return this
    }

    fun search(json: String): FakeYtDlp {
        Files.writeString(scenarioDir.resolve("search.json"), json)
        return this
    }

    fun metadata(json: String): FakeYtDlp {
        Files.writeString(scenarioDir.resolve("metadata.json"), json)
        return this
    }

    fun flatPlaylistMetadata(json: String): FakeYtDlp {
        Files.writeString(scenarioDir.resolve("metadata-flat.json"), json)
        return this
    }

    fun video(json: String): FakeYtDlp {
        Files.writeString(scenarioDir.resolve("video.json"), json)
        return this
    }

    fun env(): Map<String, String> = mapOf(
        "FAKE_YTDLP_SCENARIO_DIR" to scenarioDir.toString(),
    )

    companion object {
        fun defaultScript(): Path = Path.of("../testing/fake-yt-dlp").toAbsolutePath().normalize()

        fun defaultPipScript(): Path = Path.of("../testing/fake-pip").toAbsolutePath().normalize()

        fun defaultSilenceFixture(): Path =
            Path.of("../testing/fixtures/silence.mp3").toAbsolutePath().normalize()

        fun candidate(
            videoId: String,
            title: String,
            channel: String,
            durationSeconds: Int,
            views: Long = 1_000_000,
        ): String = """
            {"id":"$videoId","title":"$title","channel":"$channel","duration":$durationSeconds,
             "view_count":$views,"webpage_url":"https://www.youtube.com/watch?v=$videoId"}
        """.trimIndent()

        fun searchJson(vararg candidates: String): String =
            """{"entries":[${candidates.joinToString(",")}]}"""

        const val FLAT_PLAYLIST_METADATA: String = """
        {
          "title": "Album - Test Album",
          "entries": [
            {
              "id": "yt1",
              "title": "Test Track One",
              "channel": "Test Artist - Topic",
              "duration": 200,
              "url": "https://music.youtube.com/watch?v=yt1",
              "thumbnails": [{"url": "https://example.test/art.jpg", "width": 1200, "height": 1200}]
            },
            {
              "id": "yt2",
              "title": "Test Track Two",
              "uploader": "Test Artist",
              "duration": 210,
              "url": "https://www.youtube.com/watch?v=yt2"
            }
          ]
        }
        """

        const val PLAYLIST_METADATA: String = """
        {
          "title": "Album - Test Album",
          "entries": [
            {
              "id": "yt1",
              "title": "Test Track One",
              "artist": "Test Artist - Topic",
              "album": "Test Album",
              "duration": 200,
              "track_number": 1,
              "release_year": 2020,
              "webpage_url": "https://www.youtube.com/watch?v=yt1",
              "thumbnails": [{"url": "https://example.test/art.jpg", "width": 1200, "height": 1200}]
            },
            {
              "id": "yt2",
              "title": "Test Track Two",
              "artist": "Test Artist",
              "album": "Test Album",
              "duration": 210,
              "track_number": 2,
              "release_year": 2020,
              "webpage_url": "https://www.youtube.com/watch?v=yt2"
            }
          ]
        }
        """
    }
}
