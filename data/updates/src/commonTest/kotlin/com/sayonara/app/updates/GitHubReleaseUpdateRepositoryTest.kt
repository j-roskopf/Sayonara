package com.sayonara.app.updates

import com.sayonara.app.api.SayonaraJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class GitHubReleaseUpdateRepositoryTest {
    @Test
    fun releaseVersionParsesTimestampAndSemanticTagsAndCompares() {
        val timestamp = assertNotNull(ReleaseVersion.parse("2026.12.13.0905"))
        assertEquals(listOf(2026, 12, 13, 905), timestamp.parts)
        assertEquals("2026.12.13.0905", timestamp.toString())

        assertTrue(ReleaseVersion.parse("2026.12.13.1848")!! > ReleaseVersion.parse("2026.12.13.1758")!!)
        assertTrue(ReleaseVersion.parse("2026.12.13.1848")!! > ReleaseVersion.parse("2026.12.12")!!)
        assertTrue(ReleaseVersion.parse("2026.12.13.0001")!! > ReleaseVersion.parse("2026.12.13")!!)
        assertEquals(0, ReleaseVersion.parse("2026.12.13.1848-debug")!!.compareTo(ReleaseVersion.parse("2026.12.13.1848")!!))

        assertEquals("1.2.3", ReleaseVersion.parse("release/1.2.3")?.toString())
        assertEquals("1.2.3", ReleaseVersion.parse("v1.2.3")?.toString())
        assertEquals("1.2.3", ReleaseVersion.parse("1.2.3+45")?.toString())
        assertTrue(ReleaseVersion.parse("1.2.4")!! > ReleaseVersion.parse("1.2.3")!!)
        assertNull(ReleaseVersion.parse("not-a-version"))
        assertNull(ReleaseVersion.parse("1"))
    }

    @Test
    fun normalizesOnlyGithubSha256Digests() {
        val digest = "A".repeat(64)
        assertEquals(digest.lowercase(), "sha256:$digest".normalizedSha256Digest())
        assertNull("sha512:$digest".normalizedSha256Digest())
        assertNull("sha256:not-a-digest".normalizedSha256Digest())
    }

    @Test
    fun selectsPlatformSpecificUploadedAssetsIncludingArchPreference() {
        val assets = listOf(
            GitHubAssetDto("Sayonara-2026.12.13.1848-macos-x86_64.dmg", "https://example.test/x86.dmg", state = "uploaded"),
            GitHubAssetDto("Sayonara-2026.12.13.1848-macos-arm64.dmg", "https://example.test/arm64.dmg", state = "uploaded"),
            GitHubAssetDto("Sayonara-2026.12.13.1848-windows-x64.msi", "https://example.test/win.msi", state = "uploaded"),
            GitHubAssetDto("Sayonara-2026.12.13.1848-android.apk", "https://example.test/android.apk", state = "uploaded"),
            GitHubAssetDto("Sayonara-2026.12.13.1848-android.aab", "https://example.test/android.aab", state = "uploaded"),
            GitHubAssetDto("Sayonara-2026.12.13.1848-linux-amd64.deb", "https://example.test/linux.deb", state = "uploaded"),
            GitHubAssetDto("Sayonara-2026.12.13.1848-linux.flatpak", "https://example.test/linux.flatpak", state = "uploaded"),
            GitHubAssetDto("Sayonara-2026.12.13.1848.pkg", "https://example.test/new.pkg", state = "new"),
        )

        assertEquals(
            "Sayonara-2026.12.13.1848-macos-arm64.dmg",
            selectUpdateAsset(UpdatePlatform.MacOs, assets, preferredArch = "aarch64")?.name,
        )
        assertEquals(
            "Sayonara-2026.12.13.1848-macos-x86_64.dmg",
            selectUpdateAsset(UpdatePlatform.MacOs, assets, preferredArch = "x86_64")?.name,
        )
        assertEquals("Sayonara-2026.12.13.1848-windows-x64.msi", selectUpdateAsset(UpdatePlatform.Windows, assets)?.name)
        assertEquals("Sayonara-2026.12.13.1848-android.apk", selectUpdateAsset(UpdatePlatform.Android, assets)?.name)
        assertEquals("Sayonara-2026.12.13.1848-linux.flatpak", selectUpdateAsset(UpdatePlatform.LinuxFlatpak, assets)?.name)
        assertEquals("Sayonara-2026.12.13.1848-linux-amd64.deb", selectUpdateAsset(UpdatePlatform.LinuxDeb, assets)?.name)
        assertNull(selectUpdateAsset(UpdatePlatform.Ios, assets))
    }

    @Test
    fun latestStableReleaseReturnsAvailableUpdate() = runTest {
        val digest = "b".repeat(64)
        val repository = GitHubReleaseUpdateRepository(
            httpClient = testHttpClient(
                MockEngine { request ->
                    assertEquals("/repos/j-roskopf/Sayonara/releases/latest", request.url.encodedPath)
                    assertEquals("Sayonara/2026.12.12", request.headers[HttpHeaders.UserAgent])
                    assertNull(request.headers[HttpHeaders.Authorization])
                    respondJson(
                        """
                        {
                          "tag_name": "2026.12.13.1848",
                          "html_url": "https://github.com/j-roskopf/Sayonara/releases/tag/2026.12.13.1848",
                          "name": "Sayonara 2026.12.13.1848",
                          "body": "Bug fixes",
                          "draft": false,
                          "prerelease": false,
                          "assets": [
                            {
                              "name": "Sayonara-2026.12.13.1848-android.apk",
                              "browser_download_url": "https://example.test/Sayonara-2026.12.13.1848-android.apk",
                              "size": 42,
                              "digest": "sha256:$digest",
                              "state": "uploaded"
                            }
                          ]
                        }
                        """.trimIndent(),
                    )
                },
            ),
            installer = FakeInstaller(UpdatePlatform.Android),
            currentVersionName = "2026.12.12",
            githubOwner = "j-roskopf",
            githubRepo = "Sayonara",
        )

        val update = assertNotNull(repository.checkForUpdate())

        assertEquals("2026.12.13.1848", update.versionName)
        assertEquals("Sayonara 2026.12.13.1848", update.releaseName)
        assertEquals("Bug fixes", update.releaseNotes)
        assertEquals("Sayonara-2026.12.13.1848-android.apk", update.asset?.name)
        assertEquals(digest, update.asset?.sha256Digest)
    }

    @Test
    fun latestReleaseReturnsNullWhenCurrentOrPrerelease() = runTest {
        val currentRepository = repositoryForJson(
            currentVersionName = "2026.12.13.1848",
            json = """
                {
                  "tag_name": "2026.12.13.1848",
                  "html_url": "https://github.com/j-roskopf/Sayonara/releases/tag/2026.12.13.1848",
                  "draft": false,
                  "prerelease": false,
                  "assets": []
                }
            """.trimIndent(),
        )
        val prereleaseRepository = repositoryForJson(
            currentVersionName = "2026.12.12",
            json = """
                {
                  "tag_name": "2026.12.13.1848",
                  "html_url": "https://github.com/j-roskopf/Sayonara/releases/tag/2026.12.13.1848",
                  "draft": false,
                  "prerelease": true,
                  "assets": []
                }
            """.trimIndent(),
        )

        assertNull(currentRepository.checkForUpdate())
        assertNull(prereleaseRepository.checkForUpdate())
    }

    @Test
    fun latestReleaseHttpFailureIsReported() = runTest {
        val repository = GitHubReleaseUpdateRepository(
            httpClient = testHttpClient(MockEngine { respond("rate limited", HttpStatusCode.Forbidden) }),
            installer = FakeInstaller(UpdatePlatform.Windows),
            currentVersionName = "2026.12.12",
        )

        val error = assertFailsWith<IllegalStateException> {
            repository.checkForUpdate()
        }
        assertTrue(error.message.orEmpty().contains("HTTP 403"))
    }

    private fun repositoryForJson(
        currentVersionName: String,
        json: String,
    ): GitHubReleaseUpdateRepository =
        GitHubReleaseUpdateRepository(
            httpClient = testHttpClient(MockEngine { respondJson(json) }),
            installer = FakeInstaller(UpdatePlatform.MacOs),
            currentVersionName = currentVersionName,
        )
}

private class FakeInstaller(
    override val platform: UpdatePlatform,
) : PlatformUpdateInstaller {
    override suspend fun install(
        update: AvailableUpdate,
        onProgress: (UpdateInstallProgress) -> Unit,
        confirmInstall: suspend (AvailableUpdate) -> Boolean,
    ): UpdateInstallResult =
        UpdateInstallResult.Started("started")
}

private fun MockRequestHandleScope.respondJson(content: String) = respond(
    content = content,
    headers = headersOf(HttpHeaders.ContentType, "application/json"),
)

private fun testHttpClient(engine: MockEngine): HttpClient =
    HttpClient(engine) {
        install(ContentNegotiation) {
            json(SayonaraJson)
        }
    }
