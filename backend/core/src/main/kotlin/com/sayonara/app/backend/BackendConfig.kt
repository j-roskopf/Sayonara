package com.sayonara.app.backend

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.ZoneId

data class BackendConfig(
    val port: Int = 8080,
    val libraryDir: Path = Paths.get("/music"),
    val stagingDir: Path = Paths.get("/staging"),
    val configDir: Path = Paths.get("/config"),
    val webDir: Path = Paths.get("/app/web"),
    val apiToken: String? = null,
    val ytDlpPath: String = "/opt/yt-dlp/bin/yt-dlp",
    val pipPath: String = "/opt/yt-dlp/bin/pip",
    val autoUpdate: Boolean = true,
    val cookiesFile: Path? = null,
    val spotifyClientId: String? = null,
    val spotifyClientSecret: String? = null,
    val plexUrl: String? = null,
    val plexToken: String? = null,
    val plexSectionId: String? = null,
    val plexPathMap: String? = null,
    val puid: Int = 568,
    val pgid: Int = 568,
    val umask: String = "002",
    val timezone: ZoneId = ZoneId.of("UTC"),
    val testMode: Boolean = false,
    val spotifyApiBase: String = "https://api.spotify.com/v1",
    val listenBrainzApiBase: String = "https://api.listenbrainz.org/1",
    val version: String = SayonaraServerVersion,
    val processEnv: Map<String, String> = emptyMap(),
) {
    fun validateForStartup() {
        require(Files.isDirectory(libraryDir)) {
            "SAYONARA_LIBRARY_DIR does not exist or is not a directory: $libraryDir"
        }
        require(Files.isWritable(libraryDir)) {
            "SAYONARA_LIBRARY_DIR is not writable: $libraryDir"
        }
        Files.createDirectories(stagingDir)
        require(Files.isWritable(stagingDir)) {
            "SAYONARA_STAGING_DIR is not writable: $stagingDir"
        }
        Files.createDirectories(configDir)
        require(Files.isWritable(configDir)) {
            "SAYONARA_CONFIG_DIR is not writable: $configDir"
        }
    }

    companion object {
        fun fromEnv(env: Map<String, String> = System.getenv()): BackendConfig {
            fun value(name: String): String? = env[name]?.trim()?.takeIf { it.isNotEmpty() }
            val testMode = value("SAYONARA_TEST_MODE")?.toBooleanStrictOrNull() ?: false
            return BackendConfig(
                port = value("SAYONARA_PORT")?.toIntOrNull() ?: 8080,
                libraryDir = Paths.get(value("SAYONARA_LIBRARY_DIR") ?: "/music"),
                stagingDir = Paths.get(value("SAYONARA_STAGING_DIR") ?: "/staging"),
                configDir = Paths.get(value("SAYONARA_CONFIG_DIR") ?: "/config"),
                webDir = Paths.get(value("SAYONARA_WEB_DIR") ?: "/app/web"),
                apiToken = value("SAYONARA_API_TOKEN"),
                ytDlpPath = value("SAYONARA_YTDLP_PATH") ?: "/opt/yt-dlp/bin/yt-dlp",
                pipPath = value("SAYONARA_PIP_PATH") ?: "/opt/yt-dlp/bin/pip",
                autoUpdate = value("SAYONARA_YTDLP_AUTO_UPDATE")?.toBooleanStrictOrNull() ?: true,
                cookiesFile = value("SAYONARA_COOKIES_FILE")?.let(Paths::get),
                spotifyClientId = value("SPOTIFY_CLIENT_ID"),
                spotifyClientSecret = value("SPOTIFY_CLIENT_SECRET"),
                plexUrl = value("PLEX_URL"),
                plexToken = value("PLEX_TOKEN"),
                plexSectionId = value("PLEX_SECTION_ID"),
                plexPathMap = value("PLEX_PATH_MAP"),
                puid = value("PUID")?.toIntOrNull() ?: 568,
                pgid = value("PGID")?.toIntOrNull() ?: 568,
                umask = value("UMASK") ?: "002",
                timezone = value("TZ")?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.of("UTC"),
                testMode = testMode,
                spotifyApiBase = value("SAYONARA_SPOTIFY_API_BASE")
                    ?.takeIf { testMode }
                    ?: "https://api.spotify.com/v1",
                listenBrainzApiBase = value("SAYONARA_LISTENBRAINZ_API_BASE")
                    ?.takeIf { testMode }
                    ?: "https://api.listenbrainz.org/1",
            )
        }
    }
}

const val SayonaraServerVersion = "2026.12.12"

/** Effective umask as reported by the OS, falling back to the configured value. */
fun effectiveUmask(configured: String): String {
    return runCatching {
        val status = Paths.get("/proc/self/status")
        if (!Files.isReadable(status)) return@runCatching configured
        Files.readAllLines(status)
            .firstOrNull { it.startsWith("Umask:") }
            ?.substringAfter(':')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { raw -> if (raw.length == 4 && raw.startsWith("0")) raw.drop(1) else raw }
            ?: configured
    }.getOrDefault(configured)
}

fun unixUid(path: Path): Int? = runCatching {
    (Files.getAttribute(path, "unix:uid") as Number).toInt()
}.getOrNull()

fun unixGid(path: Path): Int? = runCatching {
    (Files.getAttribute(path, "unix:gid") as Number).toInt()
}.getOrNull()

fun currentUid(): Int? =
    // /proc/self is owned by the process's effective uid on Linux; on macOS fall back to the cwd.
    unixUid(Paths.get("/proc/self")) ?: unixUid(Paths.get("."))

fun currentGid(): Int? =
    unixGid(Paths.get("/proc/self")) ?: unixGid(Paths.get("."))
