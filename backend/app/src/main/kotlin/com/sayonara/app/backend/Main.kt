package com.sayonara.app.backend

import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.api.ServerEvent
import com.sayonara.app.api.YtDlpUpdateResult
import com.sayonara.app.api.toSummary
import com.sayonara.app.backend.jobs.JobEngine
import com.sayonara.app.backend.jobs.JobStore
import com.sayonara.app.backend.jobs.PlexSyncer
import com.sayonara.app.backend.matching.YouTubeMatcher
import com.sayonara.app.backend.plex.PlexClient
import com.sayonara.app.backend.plex.PlexConnectionTest
import com.sayonara.app.backend.plex.PlexPlaylistsService
import com.sayonara.app.backend.plex.PlexSync
import com.sayonara.app.backend.publish.DuplicateIndex
import com.sayonara.app.backend.publish.MountedPathDestination
import com.sayonara.app.backend.publish.StagingArea
import com.sayonara.app.backend.sources.CsvUploadService
import com.sayonara.app.backend.sources.DefaultSourceResolver
import com.sayonara.app.backend.sources.ListenBrainzClient
import com.sayonara.app.backend.sources.SpotifyClient
import com.sayonara.app.backend.sources.YouTubeMusicReader
import com.sayonara.app.backend.tagging.ArtworkFetcher
import com.sayonara.app.backend.tagging.Mp3Tagger
import com.sayonara.app.backend.ytdlp.DownloadGate
import com.sayonara.app.backend.ytdlp.ProcessYtDlp
import com.sayonara.app.backend.ytdlp.YtDlpStateStore
import com.sayonara.app.backend.ytdlp.YtDlpUpdater
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation as ServerContentNegotiation
import io.ktor.server.plugins.partialcontent.PartialContent
import io.ktor.server.routing.routing
import io.ktor.server.sse.SSE
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

fun main() {
    val config = BackendConfig.fromEnv()
    config.validateForStartup()
    val services = createServices(config)
    embeddedServer(Netty, host = "0.0.0.0", port = config.port) {
        sayonaraModule(services)
    }.start(wait = true)
}

fun createBackendHttpClient(): HttpClient = HttpClient(CIO) {
    install(HttpTimeout) {
        requestTimeoutMillis = 30_000
        connectTimeoutMillis = 8_000
        socketTimeoutMillis = 30_000
    }
    install(ContentNegotiation) { json(SayonaraJson) }
}

/**
 * Plex speaks XML. It serves JSON instead whenever the request accepts it, and the JSON content
 * negotiation on the shared client adds exactly that Accept header, so Plex gets its own client.
 */
fun createPlexHttpClient(): HttpClient = HttpClient(CIO) {
    install(HttpTimeout) {
        requestTimeoutMillis = 30_000
        connectTimeoutMillis = 8_000
        socketTimeoutMillis = 30_000
    }
}

fun createServices(
    config: BackendConfig,
    httpClient: HttpClient = createBackendHttpClient(),
    plexHttpClient: HttpClient = createPlexHttpClient(),
    validate: Boolean = false,
): SayonaraServices {
    if (validate) config.validateForStartup()
    val databaseFactory = DatabaseFactory(config)
    val db = SayonaraDb(databaseFactory.open())
    val settings = SettingsStore(config, db)
    val secrets = SecretsStore(config)
    val tokens = ApiTokenProvider(config)
    val events = ServerEventBus(db)
    val gate = DownloadGate()
    val ytDlp = ProcessYtDlp(
        config = config,
        cookiesFile = { secrets.cookiesFile() },
        politeMode = { settings.load().downloads.politeMode },
        downloadGate = gate,
    )
    val ytState = YtDlpStateStore(db)
    val ytUpdater = YtDlpUpdater(
        config = config,
        ytDlp = ytDlp,
        store = ytState,
        gate = gate,
        onStatus = { status -> events.emit(ServerEvent.YtDlpStatusChanged(0, status)) },
    )

    val tokenUrl = if (config.testMode) {
        config.spotifyApiBase.trimEnd('/') + "/token"
    } else {
        "https://accounts.spotify.com/api/token"
    }
    val spotify = SpotifyClient(
        httpClient = httpClient,
        apiBase = config.spotifyApiBase,
        tokenUrl = tokenUrl,
        credentials = {
            secrets.get(com.sayonara.app.api.SecretKeys.SpotifyClientId) to
                secrets.get(com.sayonara.app.api.SecretKeys.SpotifyClientSecret)
        },
    )
    val youTubeMusic = YouTubeMusicReader(ytDlp)
    val listenBrainz = ListenBrainzClient(
        httpClient = httpClient,
        apiBase = config.listenBrainzApiBase,
        userAgent = "Sayonara/${config.version}",
    )
    val csvUploads = CsvUploadService(config, db)
    val resolver = DefaultSourceResolver(spotify, youTubeMusic, listenBrainz, csvUploads)
    val matcher = YouTubeMatcher(ytDlp)

    val stage = StagingArea(config.stagingDir, config.umask)
    val destination = MountedPathDestination(config.libraryDir, config.umask)
    val duplicates = DuplicateIndex(db, destination)
    val jobStore = JobStore(db)
    val engine = JobEngine(
        config = config,
        store = jobStore,
        settingsStore = settings,
        sourceResolver = resolver,
        matcher = matcher,
        ytDlp = ytDlp,
        tagger = Mp3Tagger(),
        artworkFetcher = ArtworkFetcher(httpClient),
        staging = stage,
        destination = destination,
        duplicates = duplicates,
        events = events,
    )
    val plexSync = PlexSync(
        settingsStore = settings,
        secrets = secrets,
        jobStore = jobStore,
        duplicates = duplicates,
        libraryDir = config.libraryDir,
        onJobUpdated = { updated -> events.emit(ServerEvent.JobUpdated(0, updated.toSummary())) },
    ).apply {
        createClient = { url, token -> PlexClient(plexHttpClient, url, token) }
    }
    engine.plexSyncer = PlexSyncer { jobId ->
        plexSync.sync(jobId)
    }
    val plexTest = PlexConnectionTest(
        settingsStore = settings,
        secrets = secrets,
        duplicates = duplicates,
        libraryDir = config.libraryDir,
        createClient = { url, token -> PlexClient(plexHttpClient, url, token) },
    )
    val plexPlaylists = PlexPlaylistsService(
        settingsStore = settings,
        secrets = secrets,
        createClient = { url, token -> PlexClient(plexHttpClient, url, token) },
    )

    val serverInfo = ServerInfoProvider(
        config = config,
        ytDlpStatus = {
            val status = ytState.load(ytUpdater.updating.value)
            if (status.lastResult is YtDlpUpdateResult.Failed) {
                status
            } else {
                status
            }
        },
        extraWarnings = {
            val status = ytState.load(ytUpdater.updating.value)
            val result = status.lastResult
            if (result is YtDlpUpdateResult.Failed) {
                listOf("The last yt-dlp update failed: ${result.message}")
            } else {
                emptyList()
            }
        },
    )

    return SayonaraServices(
        config = config,
        db = db,
        settings = settings,
        secrets = secrets,
        tokens = tokens,
        events = events,
        serverInfo = serverInfo,
        jobStore = jobStore,
        engine = engine,
        duplicates = duplicates,
        csvUploads = csvUploads,
        updater = ytUpdater,
        plexTest = plexTest,
        plexPlaylists = plexPlaylists,
        spotifyTest = { spotify.testConnection() },
    )
}

fun Application.sayonaraModule(services: SayonaraServices) {
    install(ServerContentNegotiation) {
        json(SayonaraJson)
    }
    installErrorHandling()
    installCallLogging()
    installApiAuth(services.tokens)
    install(SSE)
    install(PartialContent)

    routing {
        apiRoutes(services)
        staticWeb(services.config.webDir)
    }

    launch {
        runCatching { services.engine.recoverOnStart() }
        services.engine.pruneDrafts()
        runCatching { services.updater.currentStatus() }
        services.updater.startDaily(this) { services.engine.isJobRunning() }
        while (isActive) {
            delay(Duration.ofHours(1).toMillis())
            runCatching {
                services.events.pruneOlderThan(Instant.now().minus(Duration.ofDays(7)).toString())
                services.engine.pruneDrafts()
                services.csvUploads.purgeExpired()
            }
        }
    }
}
