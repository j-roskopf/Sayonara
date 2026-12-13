package com.sayonara.app.backend

import app.cash.sqldelight.db.SqlDriver
import com.sayonara.app.api.LayoutPreset
import com.sayonara.app.api.ServerSettingsDto
import com.sayonara.app.db.SayonaraServerDatabase
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlinx.serialization.json.Json

class SettingsConflictException(message: String) : RuntimeException(message)

/**
 * Server settings live as a single JSON row with an integer version. The version is the
 * `If-Match`/ETag value; a mismatch is a 409, never a silent overwrite.
 */
class SettingsStore(
    private val config: BackendConfig,
    private val db: SayonaraDb,
    private val env: Map<String, String> = System.getenv(),
    private val json: Json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true },
) {
    private val lock = Any()

    fun load(): ServerSettingsDto = synchronized(lock) {
        val row = db.withDb { it.settingsQueries.getSettings().executeAsOneOrNull() }
        if (row != null) {
            return@synchronized runCatching {
                json.decodeFromString<ServerSettingsDto>(row.json)
            }.getOrElse { ServerSettingsDto() }
        }
        val seeded = seedFromEnv()
        db.withDb {
            it.settingsQueries.upsertSettings(
                seeded.version.toLong(),
                json.encodeToString(ServerSettingsDto.serializer(), seeded),
            )
        }
        seeded
    }

    fun save(settings: ServerSettingsDto, expectedVersion: Int?): ServerSettingsDto = synchronized(lock) {
        val current = load()
        if (expectedVersion != null && expectedVersion != current.version) {
            throw SettingsConflictException(
                "Settings changed since you loaded them (expected version $expectedVersion, current ${current.version}).",
            )
        }
        val next = settings.copy(version = current.version + 1)
        db.withDb {
            it.settingsQueries.upsertSettings(
                next.version.toLong(),
                json.encodeToString(ServerSettingsDto.serializer(), next),
            )
        }
        next
    }

    fun encode(settings: ServerSettingsDto): String =
        json.encodeToString(ServerSettingsDto.serializer(), settings)

    fun decode(raw: String): ServerSettingsDto =
        json.decodeFromString(ServerSettingsDto.serializer(), raw)

    private fun seedFromEnv(): ServerSettingsDto {
        val pathMaps = env["PLEX_PATH_MAP"]
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()
        val sectionId = env["PLEX_SECTION_ID"]?.trim()?.takeIf { it.isNotEmpty() }
        return ServerSettingsDto(
            layout = com.sayonara.app.api.LayoutSettings(
                defaultTemplate = "{artist}/{album}/{title}",
                customPresets = emptyList<LayoutPreset>(),
            ),
            plex = com.sayonara.app.api.PlexSettings(
                enabled = sectionId != null,
                sectionId = sectionId,
                pathMaps = pathMaps,
            ),
            ytDlp = com.sayonara.app.api.YtDlpSettings(
                autoUpdate = config.autoUpdate,
            ),
        )
    }
}

class DatabaseFactory(
    private val config: BackendConfig,
) {
    fun databaseFile(): Path = config.configDir.resolve("sayonara.db")

    fun open(): SayonaraServerDatabase {
        Files.createDirectories(config.configDir)
        return open("jdbc:sqlite:${databaseFile().toAbsolutePath()}")
    }

    fun openInMemory(): SayonaraServerDatabase =
        open(app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver.IN_MEMORY)

    fun open(url: String): SayonaraServerDatabase {
        val driver: SqlDriver = app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver(url)
        configure(driver)
        val version = driver.executeQuery(
            identifier = null,
            sql = "PRAGMA user_version",
            mapper = { cursor -> app.cash.sqldelight.db.QueryResult.Value(if (cursor.next().value) cursor.getLong(0) ?: 0 else 0L) },
            parameters = 0,
        ).value
        val currentVersion = SayonaraServerDatabase.Schema.version
        if (version == 0L) {
            SayonaraServerDatabase.Schema.create(driver)
            driver.execute(null, "PRAGMA user_version = $currentVersion", 0)
        } else if (version < currentVersion) {
            SayonaraServerDatabase.Schema.migrate(driver, version, currentVersion)
            driver.execute(null, "PRAGMA user_version = $currentVersion", 0)
        }
        return SayonaraServerDatabase(driver)
    }

    private fun configure(driver: SqlDriver) {
        driver.execute(null, "PRAGMA journal_mode = WAL", 0)
        driver.execute(null, "PRAGMA foreign_keys = ON", 0)
        driver.execute(null, "PRAGMA busy_timeout = 5000", 0)
        // Docker Desktop's virtiofs/gRPC bind mounts can SIGBUS on SQLite mmap reads.
        driver.execute(null, "PRAGMA mmap_size = 0", 0)
    }
}
