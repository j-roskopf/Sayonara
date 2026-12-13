package com.sayonara.app.backend

import com.sayonara.app.backend.testing.FakeYtDlp
import java.nio.file.Files
import java.nio.file.Path

data class TestEnv(
    val root: Path,
    val config: BackendConfig,
    val fake: FakeYtDlp,
    val services: SayonaraServices,
)

fun testEnv(
    root: Path,
    token: String = "test-token",
    fake: FakeYtDlp = FakeYtDlp(root.resolve("fake")),
    webDir: Path = root.resolve("web"),
): TestEnv {
    val library = root.resolve("library")
    val staging = root.resolve("staging")
    val configDir = root.resolve("config")
    Files.createDirectories(library)
    Files.createDirectories(staging)
    Files.createDirectories(configDir)
    val config = BackendConfig(
        libraryDir = library,
        stagingDir = staging,
        configDir = configDir,
        webDir = webDir,
        apiToken = token,
        ytDlpPath = fake.script.toString(),
        pipPath = FakeYtDlp.defaultPipScript().toString(),
        testMode = true,
        spotifyApiBase = "http://localhost:1/v1",
        listenBrainzApiBase = "http://localhost:1/1",
        version = "test-version",
    )
    val services = createServices(config, httpClient = io.ktor.client.HttpClient(io.ktor.client.engine.mock.MockEngine {
        error("No outbound HTTP expected in this test")
    }), validate = false)
    return TestEnv(root, config, fake, services)
}
