package com.sayonara.app.backend

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.BulkDeleteJobsRequest
import com.sayonara.app.api.BulkDeleteJobsResponse
import com.sayonara.app.api.CsvUpload
import com.sayonara.app.api.Health
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.LayoutError
import com.sayonara.app.api.LayoutPreset
import com.sayonara.app.api.LayoutPreview
import com.sayonara.app.api.LayoutPreviewRequest
import com.sayonara.app.api.Page
import com.sayonara.app.api.PreviewRow
import com.sayonara.app.api.PublishedTrackDto
import com.sayonara.app.api.ResolveRequest
import com.sayonara.app.api.SecretStatus
import com.sayonara.app.api.SecretValue
import com.sayonara.app.api.ServerEvent
import com.sayonara.app.api.ServerInfo
import com.sayonara.app.api.ServerSettingsDto
import com.sayonara.app.api.StartJobRequest
import com.sayonara.app.api.YtDlpStatus
import com.sayonara.app.backend.jobs.JobEngine
import com.sayonara.app.backend.jobs.JobStore
import com.sayonara.app.backend.publish.DuplicateIndex
import com.sayonara.app.backend.publish.PublishedRecord
import com.sayonara.app.backend.sources.CsvUploadService
import com.sayonara.app.backend.ytdlp.YtDlpUpdater
import com.sayonara.app.layout.LayoutContext
import com.sayonara.app.layout.LayoutPresets
import com.sayonara.app.layout.LayoutPreview as SharedPreview
import com.sayonara.app.layout.LayoutTemplate
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.request.receiveMultipart
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.sse.ServerSSESession
import io.ktor.sse.ServerSentEvent
import com.sayonara.app.api.eventType
import io.ktor.server.sse.sse
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.io.readByteArray
import io.ktor.utils.io.readRemaining

class SayonaraServices(
    val config: BackendConfig,
    val db: SayonaraDb,
    val settings: SettingsStore,
    val secrets: SecretsStore,
    val tokens: ApiTokenProvider,
    val events: ServerEventBus,
    val serverInfo: ServerInfoProvider,
    val jobStore: JobStore,
    val engine: JobEngine,
    val duplicates: DuplicateIndex,
    val csvUploads: CsvUploadService,
    val updater: YtDlpUpdater,
    val plexTest: com.sayonara.app.backend.plex.PlexConnectionTest,
    val plexPlaylists: com.sayonara.app.backend.plex.PlexPlaylistsService,
    val spotifyTest: suspend () -> com.sayonara.app.api.CheckReport,
) {
    suspend fun ytDlpStatus(): YtDlpStatus = updater.currentStatus()
}

fun Route.apiRoutes(services: SayonaraServices) {
    route("/api") {
        get("/health") {
            call.respond(Health("ok", services.config.version))
        }
            get("/server/info") {
            call.respond(services.serverInfo.serverInfo())
        }

        post("/sources/csv") {
            val file = readMultipartFile(call)
            val upload: CsvUpload = services.csvUploads.upload(file.first, file.second)
            call.respond(HttpStatusCode.Created, upload)
        }

        post("/jobs/resolve") {
            val request = call.receive<ResolveRequest>()
            call.respond(services.engine.resolve(request.source, request.template))
        }

        post("/jobs/bulk-delete") {
            val request = call.receive<BulkDeleteJobsRequest>()
            val deletedIds = services.engine.deleteMany(request.ids, request.states)
            call.respond(BulkDeleteJobsResponse(deletedIds))
        }

        post("/jobs") {
            val request = call.receive<com.sayonara.app.api.CreateJobRequest>()
            val job = if (request.autoStart) {
                services.engine.createAndStart(
                    source = request.source,
                    template = request.template,
                    quality = request.quality,
                    forceRedownload = request.forceRedownload,
                    plexPlaylist = request.plexPlaylist,
                )
            } else {
                services.engine.resolve(request.source, request.template)
            }
            call.respond(HttpStatusCode.Created, job)
        }

        get("/jobs") {
            val state = call.request.queryParameters["state"]?.let { runCatching { JobState.valueOf(it) }.getOrNull() }
            val updatedSince = call.request.queryParameters["updatedSince"]
            val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 200) ?: 50
            val offset = call.request.queryParameters["cursor"]?.toIntOrNull() ?: 0
            val items = services.jobStore.list(state, updatedSince, limit, offset)
            call.respond(
                Page(
                    items = items,
                    nextCursor = if (items.size == limit) (offset + limit).toString() else null,
                ),
            )
        }

        get("/jobs/{id}") {
            call.respond(services.jobStore.get(call.jobId()) ?: notFound("No such job."))
        }

        post("/jobs/{id}/start") {
            val id = call.jobId()
            val request = call.receive<StartJobRequest>()
            call.respond(services.engine.start(id, request))
        }

        post("/jobs/{id}/cancel") {
            call.respond(services.engine.cancel(call.jobId()))
        }

        post("/jobs/{id}/retry-failed") {
            call.respond(services.engine.retryFailed(call.jobId()))
        }

        post("/jobs/{id}/resume") {
            call.respond(services.engine.resume(call.jobId()))
        }

        post("/jobs/{id}/finish") {
            call.respond(services.engine.finish(call.jobId()))
        }

        post("/jobs/{id}/plex-sync") {
            call.respond(services.engine.runPlexSync(call.jobId()))
        }

        delete("/jobs/{id}") {
            services.engine.delete(call.jobId())
            call.respond(HttpStatusCode.NoContent)
        }

        post("/jobs/{jobId}/tracks/{trackId}/review") {
            val choice = call.receive<com.sayonara.app.api.ReviewChoice>()
            call.respond(services.engine.review(call.jobId("jobId"), call.trackId(), choice))
        }

        post("/jobs/{jobId}/tracks/{trackId}/retry") {
            call.respond(services.engine.retryTrack(call.jobId("jobId"), call.trackId()))
        }

        post("/jobs/{jobId}/tracks/{trackId}/rematch") {
            call.respond(services.engine.rematch(call.jobId("jobId"), call.trackId()))
        }

        get("/library/tracks") {
            val query = call.request.queryParameters["query"]
            val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 200) ?: 50
            val offset = call.request.queryParameters["cursor"]?.toIntOrNull() ?: 0
            val items = services.duplicates.list(query, limit, offset).map { it.toDto() }
            call.respond(
                Page(
                    items = items,
                    nextCursor = if (items.size == limit) (offset + limit).toString() else null,
                ),
            )
        }

        post("/library/tracks/{id}/redownload") {
            val id = call.parameters["id"] ?: validationFailed("Missing track id.")
            val record = services.duplicates.find(id) ?: notFound("No such published track.")
            call.respond(HttpStatusCode.Created, services.engine.redownload(record))
        }

        delete("/library/tracks/{id}") {
            val id = call.parameters["id"] ?: validationFailed("Missing track id.")
            services.duplicates.deleteFromLibrary(id) ?: notFound("No such published track.")
            call.respond(HttpStatusCode.NoContent)
        }

        get("/settings") {
            val settings = services.settings.load()
            call.response.header(HttpHeaders.ETag, "\"${settings.version}\"")
            call.respond(settings)
        }

        put("/settings") {
            val settings = call.receive<ServerSettingsDto>()
            val expected = call.request.headers[HttpHeaders.IfMatch]?.trim('"')?.toIntOrNull()
                ?: settings.version
            val saved = try {
                services.settings.save(settings, expected)
            } catch (conflict: SettingsConflictException) {
                throw ApiException(
                    com.sayonara.app.api.ApiErrorCodes.SettingsConflict,
                    conflict.message ?: "Settings changed.",
                    HttpStatusCode.Conflict,
                )
            }
            services.events.emit(ServerEvent.SettingsChanged(0, saved.version))
            call.response.header(HttpHeaders.ETag, "\"${saved.version}\"")
            call.respond(saved)
        }

        get("/settings/secrets") {
            call.respond(services.secrets.statuses())
        }

        put("/settings/secrets/{key}") {
            val key = call.parameters["key"] ?: validationFailed("Missing secret key.")
            val value = call.receive<SecretValue>().value
            services.secrets.set(key, value)
            call.respond(services.secrets.status(key))
        }

        delete("/settings/secrets/{key}") {
            val key = call.parameters["key"] ?: validationFailed("Missing secret key.")
            services.secrets.clear(key)
            call.respond(services.secrets.status(key))
        }

        post("/settings/cookies") {
            val text = if (call.request.contentType().match(ContentType.MultiPart.FormData)) {
                readMultipartFile(call).second.toString(Charsets.UTF_8)
            } else {
                call.receiveText()
            }
            call.respond(services.secrets.uploadCookies(text))
        }

        post("/settings/spotify/test") {
            call.respond(services.spotifyTest())
        }

        post("/settings/plex/test") {
            call.respond(services.plexTest.run())
        }

        get("/plex/playlists") {
            call.respond(services.plexPlaylists.list())
        }

        get("/layout/presets") {
            val custom = services.settings.load().layout.customPresets
            call.respond((LayoutPresets.all.map { it.toDto() } + custom).distinctBy { it.id })
        }

        post("/layout/preview") {
            val request = call.receive<LayoutPreviewRequest>()
            call.respond(buildPreview(services, request))
        }

        get("/ytdlp") {
            call.respond(services.ytDlpStatus())
        }

        post("/ytdlp/update") {
            val force = call.request.queryParameters["force"]?.toBooleanStrictOrNull() ?: false
            val status = services.updater.update(force = force, jobsRunning = services.engine.isJobRunning())
            services.events.emit(ServerEvent.YtDlpStatusChanged(0, status))
            call.respond(status)
        }

        sse("/events") {
            streamEvents(services, this)
        }
    }
}

suspend fun streamEvents(services: SayonaraServices, session: ServerSSESession) {
    val since = session.call.request.headers["Last-Event-ID"]?.toLongOrNull()
        ?: session.call.request.queryParameters["since"]?.toLongOrNull()
        ?: 0L
    var last = since
    services.events.replayFrom(since).forEach { event ->
        if (event.seq > last) {
            session.sendEvent(event)
            last = event.seq
        }
    }
    // Flush the response headers immediately. Some clients/proxies drop an SSE request that
    // has produced no bytes, and Ktor only commits the streaming response on the first send.
    try {
        session.send(ServerSentEvent(event = "heartbeat", data = "{}"))
    } catch (disconnected: Throwable) {
        if (disconnected is kotlinx.coroutines.CancellationException) throw disconnected
        return
    }
    val heartbeat = session.launch {
        while (isActive) {
            delay(15_000)
            try {
                session.send(ServerSentEvent(event = "heartbeat", data = "{}"))
            } catch (disconnected: Throwable) {
                if (disconnected is kotlinx.coroutines.CancellationException) throw disconnected
                return@launch
            }
        }
    }
    try {
        services.events.events.collect { event ->
            if (event.seq > last) {
                try {
                    session.sendEvent(event)
                    last = event.seq
                } catch (disconnected: Throwable) {
                    if (disconnected is kotlinx.coroutines.CancellationException) throw disconnected
                    // The browser closed the tab; stop this stream without a 500.
                    throw kotlinx.coroutines.CancellationException("SSE client disconnected")
                }
            }
        }
    } catch (_: kotlinx.coroutines.CancellationException) {
        // expected on navigation/disconnect
    } finally {
        heartbeat.cancel()
    }
}

private suspend fun ServerSSESession.sendEvent(event: ServerEvent) {
    send(
        ServerSentEvent(
            data = com.sayonara.app.api.SayonaraJson.encodeToString(ServerEvent.serializer(), event),
            event = event.eventType,
            id = event.seq.toString(),
        ),
    )
}

private suspend fun readMultipartFile(call: ApplicationCall): Pair<String, ByteArray> {
    var filename = "upload"
    var bytes: ByteArray? = null
    val multipart = call.receiveMultipart()
    multipart.forEachPart { part ->
        if (part is PartData.FileItem && bytes == null) {
            filename = part.originalFileName ?: filename
            bytes = part.provider().readRemaining().readByteArray()
        }
        part.dispose()
    }
    return filename to (bytes ?: validationFailed("No file was uploaded."))
}

private fun buildPreview(services: SayonaraServices, request: LayoutPreviewRequest): LayoutPreview {
    val errors = LayoutTemplate.validate(request.template).map { LayoutError(it.code, it.message) }
    if (errors.isNotEmpty()) return LayoutPreview(request.template, emptyList(), errors)
    val jobId = request.jobId
    val samples = if (jobId != null) {
        val job = services.jobStore.get(jobId)
        job?.tracks?.map { track ->
            LayoutContext(
                title = track.metadata.title,
                artists = track.metadata.artists,
                album = track.metadata.album,
                albumArtist = track.metadata.albumArtist,
                year = track.metadata.year,
                trackNumber = track.metadata.trackNumber,
                discNumber = track.metadata.discNumber,
                playlistTitle = job.source.playlistTitle,
            )
        }.orEmpty().ifEmpty { SharedPreview.defaultSamples() }
    } else {
        SharedPreview.defaultSamples()
    }
    return LayoutPreview(
        template = request.template,
        rows = SharedPreview.rows(request.template, samples).map { PreviewRow(it.label, it.relativePath) },
        errors = emptyList(),
    )
}

private fun ApplicationCall.jobId(name: String = "id"): String =
    parameters[name] ?: validationFailed("Missing job id.")

private fun ApplicationCall.trackId(): String =
    parameters["trackId"] ?: validationFailed("Missing track id.")

private fun com.sayonara.app.layout.LayoutPreset.toDto(): LayoutPreset =
    LayoutPreset(id, name, template)

private fun PublishedRecord.toDto(): PublishedTrackDto = PublishedTrackDto(
    id = id,
    relativePath = relativePath,
    title = title,
    artists = artists,
    album = album,
    jobId = jobId,
    template = template,
    quality = quality,
    sizeBytes = sizeBytes,
    publishedAt = publishedAt,
    missing = missing,
)
