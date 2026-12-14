package com.sayonara.app.backend

import com.sayonara.app.api.PlexSettings
import com.sayonara.app.api.SecretKeys
import com.sayonara.app.backend.testing.FakePlexServer
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * The Plex client is wired with its own HTTP client on purpose: the shared one negotiates JSON,
 * which makes Plex answer with JSON and every XML parse fail.
 */
class PlexWiringTest {
    @Test
    fun `the connection test asks plex for xml`() = runBlocking {
        val env = testEnv(Files.createTempDirectory("sayonara-plex-wiring"))
        val fake = FakePlexServer()
        try {
            env.services.secrets.set(SecretKeys.PlexUrl, fake.url())
            env.services.secrets.set(SecretKeys.PlexToken, "token")
            env.services.settings.save(
                env.services.settings.load().copy(
                    plex = PlexSettings(enabled = true, sectionId = "1"),
                ),
                null,
            )

            val report = env.services.plexTest.run()

            assertEquals(emptyList(), fake.jsonRequests, "Plex was asked for JSON")
            assertTrue(report.passed, report.checks.toString())
        } finally {
            fake.stop()
        }
    }
}
