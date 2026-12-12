package com.sayonara.app.backend

import com.sayonara.app.api.SecretKeys
import com.sayonara.app.api.SecretSource
import com.sayonara.app.api.SecretStatus
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Secrets are write-only through the API. Values may come from the environment (which wins
 * and locks the key) or from `/config/secrets.json`. Nothing outside the server ever reads
 * a secret value back.
 */
class SecretsStore(
    private val config: BackendConfig,
    private val env: Map<String, String> = System.getenv(),
    private val json: Json = Json { ignoreUnknownKeys = true; prettyPrint = true },
) {
    @Serializable
    private data class Stored(
        val value: String,
        val updatedAt: String? = null,
    )

    private val file: Path = config.configDir.resolve("secrets.json")
    private val lock = Any()

    private fun envValue(key: String): String? = when (key) {
        SecretKeys.SpotifyClientId ->
            env["SPOTIFY_CLIENT_ID"]?.takeIf { it.isNotBlank() } ?: config.spotifyClientId
        SecretKeys.SpotifyClientSecret ->
            env["SPOTIFY_CLIENT_SECRET"]?.takeIf { it.isNotBlank() } ?: config.spotifyClientSecret
        SecretKeys.PlexUrl ->
            env["PLEX_URL"]?.takeIf { it.isNotBlank() } ?: config.plexUrl
        SecretKeys.PlexToken ->
            env["PLEX_TOKEN"]?.takeIf { it.isNotBlank() } ?: config.plexToken
        SecretKeys.YoutubeCookies -> config.cookiesFile?.takeIf { Files.isRegularFile(it) }?.toString()
            ?: env["SAYONARA_COOKIES_FILE"]?.takeIf { it.isNotBlank() }
        else -> null
    }

    fun isEnvControlled(key: String): Boolean = envValue(key) != null

    fun status(key: String): SecretStatus = synchronized(lock) {
        val envControlled = isEnvControlled(key)
        val stored = readStored()[key]
        val cookiesFile = if (key == SecretKeys.YoutubeCookies) {
            cookiesPath().takeIf { Files.isRegularFile(it) }
        } else {
            null
        }
        when {
            envControlled -> SecretStatus(key, true, SecretSource.Env, null)
            stored != null -> SecretStatus(key, true, SecretSource.App, stored.updatedAt)
            cookiesFile != null -> SecretStatus(
                key,
                true,
                SecretSource.App,
                Time.iso(Files.getLastModifiedTime(cookiesFile).toMillis()),
            )
            else -> SecretStatus(key, false, SecretSource.None, null)
        }
    }

    fun statuses(): List<SecretStatus> = SecretKeys.all.map(::status)

    fun get(key: String): String? = synchronized(lock) {
        envValue(key) ?: readStored()[key]?.value
    }

    fun set(key: String, value: String) = synchronized(lock) {
        if (isEnvControlled(key)) envLocked(key)
        if (key !in SecretKeys.all) validationFailed("Unknown secret key '$key'.")
        writeStored(readStored() + (key to Stored(value, Time.nowIso())))
    }

    fun clear(key: String) = synchronized(lock) {
        if (isEnvControlled(key)) envLocked(key)
        if (key !in SecretKeys.all) validationFailed("Unknown secret key '$key'.")
        val stored = readStored()
        writeStored(stored - key)
        if (key == SecretKeys.YoutubeCookies) {
            Files.deleteIfExists(cookiesPath())
        }
    }

    fun cookiesPath(): Path = config.configDir.resolve("cookies.txt")

    /** The file yt-dlp should read, if cookies are configured. */
    fun cookiesFile(): Path? {
        val envPath = config.cookiesFile
        if (envPath != null) return envPath.takeIf { Files.isRegularFile(it) }
        return cookiesPath().takeIf { Files.isRegularFile(it) }
    }

    fun uploadCookies(text: String): SecretStatus {
        if (isEnvControlled(SecretKeys.YoutubeCookies)) envLocked(SecretKeys.YoutubeCookies)
        if (text.toByteArray().size > 1_048_576) {
            validationFailed("The cookie file is larger than 1 MB.")
        }
        if (!isValidCookieFile(text)) {
            validationFailed(
                "That does not look like a Netscape cookies.txt file.",
                mapOf("format" to "Netscape HTTP Cookie File, or 7 tab-separated fields per line"),
            )
        }
        val path = cookiesPath()
        Files.createDirectories(path.parent)
        writePrivate(path, text)
        return status(SecretKeys.YoutubeCookies)
    }

    private fun isValidCookieFile(text: String): Boolean {
        val lines = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()
        if (text.startsWith("# Netscape HTTP Cookie File") || text.startsWith("# HTTP Cookie File")) {
            return true
        }
        return lines.isNotEmpty() && lines.all { it.split('\t').size == 7 }
    }

    private fun readStored(): Map<String, Stored> {
        if (!Files.isRegularFile(file)) return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, Stored>>(Files.readString(file))
        }.getOrDefault(emptyMap())
    }

    private fun writeStored(value: Map<String, Stored>) {
        Files.createDirectories(file.parent)
        writePrivate(file, json.encodeToString(value))
    }

    private fun writePrivate(path: Path, content: String) {
        Files.writeString(path, content)
        runCatching {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
        }
    }
}

internal fun privateFilePermissions(): Set<PosixFilePermission> =
    PosixFilePermissions.fromString("rw-------")
