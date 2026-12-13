package com.sayonara.app.updates

import com.sayonara.app.api.SayonaraJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class AppUpdateCoordinatorTest {
    @Test
    fun checkForUpdatesPublishesAvailableUpdate() = runTest {
        val coordinator = AppUpdateCoordinator(
            repository = updateRepositoryForVersion("2026.12.13.1848"),
            installer = ConfirmingInstaller(UpdatePlatform.Android),
        )

        coordinator.checkForUpdates()

        val state = assertIs<AppUpdateState.Available>(coordinator.state.value)
        assertEquals("2026.12.13.1848", state.update.versionName)
        assertEquals("Sayonara 2026.12.13.1848", state.update.releaseName)
    }

    @Test
    fun installAvailableUpdateExposesConfirmationAndPublishesMessages() = runTest {
        val installer = ConfirmingInstaller(UpdatePlatform.MacOs)
        val coordinator = AppUpdateCoordinator(
            repository = updateRepositoryForVersion("2026.12.13.1848"),
            installer = installer,
        )
        val messages = mutableListOf<String>()
        coordinator.checkForUpdates()

        val installJob = backgroundScope.launch {
            coordinator.installAvailableUpdate(messages::add)
        }
        runCurrent()

        val pendingUpdate = assertNotNull(coordinator.pendingInstallConfirmation.value)
        assertEquals("2026.12.13.1848", pendingUpdate.versionName)
        val installing = assertIs<AppUpdateState.Installing>(coordinator.state.value)
        assertEquals("Ready to install Sayonara 2026.12.13.1848.", installing.message)
        assertEquals(1f, installing.progress)

        coordinator.respondToInstallConfirmation(true)
        installJob.join()

        assertEquals(
            listOf("Downloading Sayonara 2026.12.13.1848...", "Installer started"),
            messages,
        )
        val finalState = assertIs<AppUpdateState.Installing>(coordinator.state.value)
        assertEquals("Installer started", finalState.message)
        assertEquals(true, installer.confirmed)
    }

    @Test
    fun decliningConfirmationReturnsToAvailableState() = runTest {
        val installer = ConfirmingInstaller(UpdatePlatform.MacOs)
        val service = AppUpdateService(
            AppUpdateCoordinator(
                repository = updateRepositoryForVersion("2026.12.14.0900"),
                installer = installer,
            ),
        )

        service.checkForUpdates()
        val installJob = backgroundScope.launch {
            service.installAvailableUpdate()
        }
        runCurrent()

        assertEquals("2026.12.14.0900", service.pendingInstallConfirmation.value?.versionName)
        service.respondToInstallConfirmation(false)
        installJob.join()

        assertEquals(false, installer.confirmed)
        val available = assertIs<AppUpdateState.Available>(service.state.value)
        assertEquals("2026.12.14.0900", available.update.versionName)
    }
}

private class ConfirmingInstaller(
    override val platform: UpdatePlatform,
) : PlatformUpdateInstaller {
    var confirmed: Boolean? = null
        private set

    override suspend fun install(
        update: AvailableUpdate,
        onProgress: (UpdateInstallProgress) -> Unit,
        confirmInstall: suspend (AvailableUpdate) -> Boolean,
    ): UpdateInstallResult {
        onProgress(UpdateInstallProgress(UpdateInstallPhase.Downloading, "Downloading", 0.5f))
        confirmed = confirmInstall(update)
        return if (confirmed == true) {
            UpdateInstallResult.Started("Installer started")
        } else {
            UpdateInstallResult.RequiresUserAction("Install cancelled")
        }
    }
}

private fun updateRepositoryForVersion(version: String): GitHubReleaseUpdateRepository =
    GitHubReleaseUpdateRepository(
        httpClient = coordinatorTestHttpClient(
            MockEngine {
                respondJson(
                    """
                    {
                      "tag_name": "$version",
                      "html_url": "https://github.com/j-roskopf/Sayonara/releases/tag/$version",
                      "name": "Sayonara $version",
                      "body": "Bug fixes",
                      "draft": false,
                      "prerelease": false,
                      "assets": [
                        {
                          "name": "Sayonara-$version-android.apk",
                          "browser_download_url": "https://example.test/Sayonara-$version-android.apk",
                          "size": 42,
                          "digest": null,
                          "state": "uploaded"
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            },
        ),
        installer = ConfirmingInstaller(UpdatePlatform.Android),
        currentVersionName = "2026.12.12",
        githubOwner = "j-roskopf",
        githubRepo = "Sayonara",
    )

private fun MockRequestHandleScope.respondJson(content: String) = respond(
    content = content,
    headers = headersOf(HttpHeaders.ContentType, "application/json"),
)

private fun coordinatorTestHttpClient(engine: MockEngine): HttpClient =
    HttpClient(engine) {
        install(ContentNegotiation) {
            json(SayonaraJson)
        }
    }
