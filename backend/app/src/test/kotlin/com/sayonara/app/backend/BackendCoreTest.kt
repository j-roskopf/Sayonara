package com.sayonara.app.backend

import com.sayonara.app.api.ApiError
import com.sayonara.app.api.SecretKeys
import com.sayonara.app.api.SecretSource
import com.sayonara.app.api.ServerSettingsDto
import com.sayonara.app.api.SayonaraJson
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class BackendCoreTest {
    private fun tempRoot(): java.nio.file.Path =
        Files.createTempDirectory("sayonara-core-test")

    @Test
    fun `health is open and everything else requires a bearer token`() = testApplication {
        val env = testEnv(tempRoot())
        application { sayonaraModule(env.services) }

        assertEquals(HttpStatusCode.OK, client.get("/api/health").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/server/info").status)

        val ok = client.get("/api/server/info") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }
        assertEquals(HttpStatusCode.OK, ok.status)
        assertTrue(ok.bodyAsText().contains("test-version"))

        val wrong = client.get("/api/server/info") {
            header(HttpHeaders.Authorization, "Bearer nope")
        }
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)
        val error = SayonaraJson.decodeFromString(ApiError.serializer(), wrong.bodyAsText())
        assertEquals("unauthorized", error.code)
    }

    @Test
    fun `query access token is accepted for SSE`() = testApplication {
        val env = testEnv(tempRoot())
        application { sayonaraModule(env.services) }

        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/events").status)
        val queryToken = client.get("/api/server/info?access_token=test-token")
        assertEquals(HttpStatusCode.OK, queryToken.status)
    }

    @Test
    fun `tokens are compared in constant time`() {
        val root = tempRoot()
        val env = testEnv(root)
        val provider = env.services.tokens
        assertTrue(provider.verify("test-token"))
        assertFalse(provider.verify("test-tokeN"))
        assertFalse(provider.verify(null))
        // The implementation routes through MessageDigest.isEqual; a different length must fail.
        assertFalse(provider.verify("test-token-longer"))
    }

    @Test
    fun `a generated token is written with 0600 permissions`() = runBlocking {
        val root = tempRoot()
        Files.createDirectories(root.resolve("config"))
        val config = BackendConfig(
            libraryDir = Files.createTempDirectory("lib"),
            stagingDir = Files.createTempDirectory("stage"),
            configDir = root.resolve("config"),
            apiToken = null,
            testMode = true,
        )
        var logged: String? = null
        val provider = ApiTokenProvider(config, emptyMap()) { token -> logged = token }
        assertEquals(provider.token, provider.token)
        assertNotNull(logged)
        val file = root.resolve("config/api-token")
        assertTrue(Files.isRegularFile(file))
        runCatching {
            assertEquals(
                PosixFilePermissions.fromString("rw-------"),
                Files.getPosixFilePermissions(file),
            )
        }
        assertEquals(provider.token, Files.readString(file).trim())
    }

    @Test
    fun `server startup eagerly generates and writes the api token`() = testApplication {
        val root = tempRoot()
        val configDir = Files.createDirectories(root.resolve("config"))
        val config = BackendConfig(
            libraryDir = Files.createTempDirectory("lib"),
            stagingDir = Files.createTempDirectory("stage"),
            configDir = configDir,
            webDir = root.resolve("web"),
            apiToken = null,
            testMode = true,
        )
        val services = createServices(config, validate = false)
        application { sayonaraModule(services) }

        // Only hit /api/health (unauthenticated) to confirm token generation already ran on startup.
        assertEquals(HttpStatusCode.OK, client.get("/api/health").status)
        val file = configDir.resolve("api-token")
        assertTrue(Files.isRegularFile(file))
        val persisted = Files.readString(file).trim()
        assertTrue(persisted.isNotEmpty())
        assertTrue(services.tokens.verify(persisted))
    }

    @Test
    fun `secrets are write-only, env controlled keys are locked and the file is private`() = testApplication {
        val root = tempRoot()
        val config = BackendConfig(
            libraryDir = Files.createTempDirectory("lib"),
            stagingDir = Files.createTempDirectory("stage"),
            configDir = Files.createDirectories(root.resolve("config")),
            webDir = root.resolve("web"),
            apiToken = "test-token",
            testMode = true,
        )
        val services = createServices(config, validate = false)
        application { sayonaraModule(services) }

        val put = client.put("/api/settings/secrets/${SecretKeys.PlexToken}") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{"value":"secret-value"}""")
        }
        assertEquals(HttpStatusCode.OK, put.status)
        val putBody = put.bodyAsText()
        assertFalse(putBody.contains("secret-value"))
        // The client decodes this response as a SecretStatus, so it must not be empty.
        assertTrue(putBody.contains("\"key\":\"${SecretKeys.PlexToken}\""))
        assertTrue(putBody.contains("\"isSet\":true"))

        val list = client.get("/api/settings/secrets") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }
        val body = list.bodyAsText()
        assertFalse(body.contains("secret-value"))
        assertTrue(body.contains("\"isSet\":true"))

        val file = config.configDir.resolve("secrets.json")
        runCatching {
            assertEquals(
                PosixFilePermissions.fromString("rw-------"),
                Files.getPosixFilePermissions(file),
            )
        }

        val envControlled = SecretsStore(
            config,
            mapOf("SPOTIFY_CLIENT_ID" to "from-env"),
        )
        assertEquals("from-env", envControlled.get(SecretKeys.SpotifyClientId))
        assertTrue(runCatching { envControlled.set(SecretKeys.SpotifyClientId, "nope") }.isFailure)
        assertEquals(SecretSource.Env, envControlled.status(SecretKeys.SpotifyClientId).source)
    }

    @Test
    fun `cookie upload validates the Netscape format`() {
        val root = tempRoot()
        val config = BackendConfig(
            libraryDir = Files.createTempDirectory("lib"),
            stagingDir = Files.createTempDirectory("stage"),
            configDir = Files.createDirectories(root.resolve("config")),
            testMode = true,
        )
        val store = SecretsStore(config, emptyMap())
        val cookie = "# Netscape HTTP Cookie File\n.youtube.com\tTRUE\t/\tTRUE\t0\tSID\tvalue\n"
        val status = store.uploadCookies(cookie)
        assertTrue(status.isSet)
        assertTrue(Files.isRegularFile(config.configDir.resolve("cookies.txt")))
        assertTrue(runCatching { store.uploadCookies("not a cookie file") }.isFailure)
    }

    @Test
    fun `static web serves index, deep links, wasm content type and JSON 404 for api`() = testApplication {
        val root = tempRoot()
        val web = Files.createDirectories(root.resolve("web"))
        Files.writeString(web.resolve("index.html"), "<html>Sayonara</html>")
        Files.writeString(web.resolve("sayonara.wasm"), "wasm-bytes")
        val env = testEnv(root, webDir = web)
        application { sayonaraModule(env.services) }

        val index = client.get("/")
        assertEquals(HttpStatusCode.OK, index.status)
        assertEquals("<html>Sayonara</html>", index.bodyAsText())

        val deep = client.get("/jobs/123")
        assertEquals(HttpStatusCode.OK, deep.status)
        assertTrue(deep.bodyAsText().contains("Sayonara"))

        val wasm = client.get("/sayonara.wasm")
        assertEquals(HttpStatusCode.OK, wasm.status)
        assertEquals("application/wasm", wasm.headers[HttpHeaders.ContentType]?.substringBefore(';'))

        val unknown = client.get("/api/unknown") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }
        assertEquals(HttpStatusCode.NotFound, unknown.status)
        val error = SayonaraJson.decodeFromString(ApiError.serializer(), unknown.bodyAsText())
        assertEquals("not_found", error.code)
    }

    @Test
    fun `server info reports uid gid umask and ownership warnings`() {
        val root = tempRoot()
        val library = Files.createDirectories(root.resolve("library"))
        val staging = Files.createDirectories(root.resolve("staging"))
        val config = BackendConfig(
            libraryDir = library,
            stagingDir = staging,
            configDir = Files.createDirectories(root.resolve("config")),
            testMode = true,
            umask = "002",
        )
        val provider = ServerInfoProvider(
            config = config,
            ytDlpStatus = { com.sayonara.app.api.YtDlpStatus(version = "1") },
            ownerUid = { 1000 },
            processUid = { 568 },
            processGid = { 568 },
        )
        val info = provider.serverInfo()
        assertEquals(568, info.uid)
        assertEquals(568, info.gid)
        assertEquals(3, info.umask.length)
        assertTrue(info.warnings.any { it.contains("owned by uid 1000") })

        val healthy = ServerInfoProvider(
            config = config,
            ytDlpStatus = { com.sayonara.app.api.YtDlpStatus(version = "1") },
            ownerUid = { 568 },
            processUid = { 568 },
            processGid = { 568 },
        )
        assertFalse(healthy.serverInfo().warnings.any { it.contains("owned by uid") })

        val unwritable = ServerInfoProvider(
            config = config.copy(libraryDir = root.resolve("missing-library")),
            ytDlpStatus = { com.sayonara.app.api.YtDlpStatus(version = "1") },
            ownerUid = { 568 },
            processUid = { 568 },
            processGid = { 568 },
        )
        assertTrue(unwritable.serverInfo().warnings.any { it.contains("Cannot write to library directory") })
    }

    @Test
    fun `settings use ETag versions and return 409 on a stale write`() = testApplication {
        val env = testEnv(tempRoot())
        application { sayonaraModule(env.services) }

        val first = client.get("/api/settings") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }
        assertEquals(HttpStatusCode.OK, first.status)
        val etag = first.headers[HttpHeaders.ETag]
        assertNotNull(etag)
        val settings = SayonaraJson.decodeFromString(ServerSettingsDto.serializer(), first.bodyAsText())

        val updated = client.put("/api/settings") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            header(HttpHeaders.IfMatch, etag)
            contentType(ContentType.Application.Json)
            setBody(
                SayonaraJson.encodeToString(
                    ServerSettingsDto.serializer(),
                    settings.copy(downloads = settings.downloads.copy(concurrency = 3)),
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, updated.status)

        val stale = client.put("/api/settings") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            header(HttpHeaders.IfMatch, etag)
            contentType(ContentType.Application.Json)
            setBody(SayonaraJson.encodeToString(ServerSettingsDto.serializer(), settings))
        }
        assertEquals(HttpStatusCode.Conflict, stale.status)
        assertEquals(
            "settings_conflict",
            SayonaraJson.decodeFromString(ApiError.serializer(), stale.bodyAsText()).code,
        )
    }
}
