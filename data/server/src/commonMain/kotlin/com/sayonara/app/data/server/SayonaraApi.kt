package com.sayonara.app.data.server

import com.sayonara.app.api.ApiError
import com.sayonara.app.api.ApiRoutes
import com.sayonara.app.api.BulkDeleteJobsRequest
import com.sayonara.app.api.BulkDeleteJobsResponse
import com.sayonara.app.api.CheckReport
import com.sayonara.app.api.CreateJobRequest
import com.sayonara.app.api.CsvUpload
import com.sayonara.app.api.Health
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobSummaryDto
import com.sayonara.app.api.LayoutPreset
import com.sayonara.app.api.LayoutPreview
import com.sayonara.app.api.LayoutPreviewRequest
import com.sayonara.app.api.Page
import com.sayonara.app.api.PlexPlaylistDto
import com.sayonara.app.api.PublishedTrackDto
import com.sayonara.app.api.ResolveRequest
import com.sayonara.app.api.ReviewChoice
import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.api.SecretStatus
import com.sayonara.app.api.SecretValue
import com.sayonara.app.api.ServerInfo
import com.sayonara.app.api.ServerSettingsDto
import com.sayonara.app.api.SourceInput
import com.sayonara.app.api.StartJobRequest
import com.sayonara.app.api.YtDlpStatus
import com.sayonara.app.data.network.ConnectionTestTimeoutMillis
import com.sayonara.app.data.network.CsvUploadTimeoutMillis
import com.sayonara.app.data.network.LongRequestTimeoutMillis
import com.sayonara.app.data.network.YtDlpUpdateTimeoutMillis
import com.sayonara.app.data.network.applyLongRequestTimeout
import com.sayonara.app.data.settings.ServerConfig
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.serialization.builtins.ListSerializer

class SayonaraApiException(
    val error: ApiError,
    val status: Int,
) : RuntimeException(error.message)

class SayonaraApi(
    private val client: HttpClient,
    private val baseUrlProvider: () -> String?,
) {
    constructor(client: HttpClient, config: ServerConfig) : this(client, { config.serverUrl.value })

    private fun base(): String =
        baseUrlProvider()?.trimEnd('/') ?: throw IllegalStateException("Not connected to a server.")

    suspend fun health(): Health = get(ApiRoutes.Health)

    suspend fun serverInfo(): ServerInfo = get(ApiRoutes.ServerInfo)

    suspend fun uploadCsv(filename: String, bytes: ByteArray): CsvUpload {
        val response = client.submitFormWithBinaryData(
            url = base() + ApiRoutes.SourcesCsv,
            formData = formData {
                append(
                    "file",
                    bytes,
                    io.ktor.http.Headers.build {
                        append(HttpHeaders.ContentDisposition, "filename=\"$filename\"")
                        append(HttpHeaders.ContentType, "text/csv")
                    },
                )
            },
        ) {
            applyLongRequestTimeout(CsvUploadTimeoutMillis)
        }
        return decode(response)
    }

    suspend fun resolve(source: SourceInput, template: String?): JobDto {
        val response = client.post(base() + ApiRoutes.JobsResolve) {
            applyLongRequestTimeout(LongRequestTimeoutMillis)
            contentType(ContentType.Application.Json)
            setBody(ResolveRequest(source, template))
        }
        return decode(response)
    }

    suspend fun createJob(request: CreateJobRequest): JobDto {
        val response = client.post(base() + ApiRoutes.Jobs) {
            applyLongRequestTimeout(LongRequestTimeoutMillis)
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        return decode(response)
    }

    suspend fun startJob(jobId: String, request: StartJobRequest): JobDto {
        val response = client.post(base() + "/api/jobs/$jobId/start") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        return decode(response)
    }

    suspend fun listJobs(
        state: JobState? = null,
        cursor: String? = null,
        limit: Int = 50,
        updatedSince: String? = null,
    ): Page<JobSummaryDto> {
        val response = client.get(base() + ApiRoutes.Jobs) {
            state?.let { parameter("state", it.name) }
            cursor?.let { parameter("cursor", it) }
            updatedSince?.let { parameter("updatedSince", it) }
            parameter("limit", limit)
        }
        return decodePage(response, JobSummaryDto.serializer())
    }

    suspend fun getJob(jobId: String): JobDto = get(ApiRoutes.job(jobId))

    suspend fun cancelJob(jobId: String): JobDto = postEmpty(ApiRoutes.cancelJob(jobId))

    suspend fun retryFailed(jobId: String): JobDto = postEmpty(ApiRoutes.retryFailed(jobId))

    suspend fun resumeJob(jobId: String): JobDto = postEmpty(ApiRoutes.resumeJob(jobId))

    suspend fun finishJob(jobId: String): JobDto = postEmpty(ApiRoutes.finishJob(jobId))

    suspend fun plexSync(jobId: String): JobDto {
        val response = client.post(base() + ApiRoutes.plexSync(jobId)) {
            applyLongRequestTimeout(LongRequestTimeoutMillis)
        }
        return decode(response)
    }

    suspend fun deleteJob(jobId: String) {
        val response = client.delete(base() + ApiRoutes.job(jobId))
        expectNoContent(response)
    }

    suspend fun bulkDeleteJobs(request: BulkDeleteJobsRequest): BulkDeleteJobsResponse {
        val response = client.post(base() + ApiRoutes.JobsBulkDelete) {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        return decode(response)
    }

    suspend fun review(jobId: String, trackId: String, choice: ReviewChoice): com.sayonara.app.api.JobTrackDto {
        val response = client.post(base() + ApiRoutes.reviewTrack(jobId, trackId)) {
            contentType(ContentType.Application.Json)
            setBody(choice)
        }
        return decode(response)
    }

    suspend fun retryTrack(jobId: String, trackId: String): com.sayonara.app.api.JobTrackDto =
        postEmpty(ApiRoutes.retryTrack(jobId, trackId))

    suspend fun rematch(jobId: String, trackId: String): com.sayonara.app.api.JobTrackDto =
        postEmpty(ApiRoutes.rematchTrack(jobId, trackId))

    suspend fun listPublished(query: String? = null, cursor: String? = null, limit: Int = 50): Page<PublishedTrackDto> {
        val response = client.get(base() + ApiRoutes.LibraryTracks) {
            query?.takeIf { it.isNotBlank() }?.let { parameter("query", it) }
            cursor?.let { parameter("cursor", it) }
            parameter("limit", limit)
        }
        return decodePage(response, PublishedTrackDto.serializer())
    }

    suspend fun redownload(id: String): JobDto = postEmpty(ApiRoutes.redownloadTrack(id))

    suspend fun deletePublished(id: String) {
        val response = client.delete(base() + ApiRoutes.libraryTrack(id))
        expectNoContent(response)
    }

    suspend fun getSettings(): Pair<ServerSettingsDto, String?> {
        val response = client.get(base() + ApiRoutes.Settings)
        val body = decode<ServerSettingsDto>(response)
        return body to response.headers[HttpHeaders.ETag]
    }

    suspend fun updateSettings(settings: ServerSettingsDto, etag: String?): ServerSettingsDto {
        val response = client.put(base() + ApiRoutes.Settings) {
            contentType(ContentType.Application.Json)
            etag?.let { header(HttpHeaders.IfMatch, it) }
            setBody(settings)
        }
        return decode(response)
    }

    suspend fun secrets(): List<SecretStatus> {
        val response = client.get(base() + ApiRoutes.SettingsSecrets)
        return decodeList(response, SecretStatus.serializer())
    }

    suspend fun setSecret(key: String, value: String): SecretStatus {
        val response = client.put(base() + ApiRoutes.secret(key)) {
            contentType(ContentType.Application.Json)
            setBody(SecretValue(value))
        }
        return decode(response)
    }

    suspend fun clearSecret(key: String): SecretStatus {
        val response = client.delete(base() + ApiRoutes.secret(key))
        return decode(response)
    }

    suspend fun uploadCookies(text: String): SecretStatus {
        val response = client.post(base() + ApiRoutes.SettingsCookies) {
            contentType(ContentType.Text.Plain)
            setBody(text)
        }
        return decode(response)
    }

    suspend fun spotifyTest(): CheckReport = postEmpty(ApiRoutes.SpotifyTest, ConnectionTestTimeoutMillis)

    suspend fun plexTest(): CheckReport = postEmpty(ApiRoutes.PlexTest, ConnectionTestTimeoutMillis)

    suspend fun plexPlaylists(): List<PlexPlaylistDto> {
        val response = client.get(base() + ApiRoutes.PlexPlaylists)
        return decodeList(response, PlexPlaylistDto.serializer())
    }

    suspend fun layoutPresets(): List<LayoutPreset> {
        val response = client.get(base() + ApiRoutes.LayoutPresets)
        return decodeList(response, LayoutPreset.serializer())
    }

    suspend fun layoutPreview(request: LayoutPreviewRequest): LayoutPreview {
        val response = client.post(base() + ApiRoutes.LayoutPreview) {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        return decode(response)
    }

    suspend fun ytDlpStatus(): YtDlpStatus = get(ApiRoutes.YtDlp)

    suspend fun updateYtDlp(force: Boolean): YtDlpStatus {
        val response = client.post(base() + ApiRoutes.YtDlpUpdate) {
            applyLongRequestTimeout(YtDlpUpdateTimeoutMillis)
            parameter("force", force)
        }
        return decode(response)
    }

    private suspend inline fun <reified T> get(path: String): T {
        val response = client.get(base() + path)
        return decode(response)
    }

    private suspend inline fun <reified T> postEmpty(path: String, timeoutMillis: Long? = null): T {
        val response = client.post(base() + path) {
            if (timeoutMillis != null) applyLongRequestTimeout(timeoutMillis)
        }
        return decode(response)
    }

    private suspend inline fun <reified T> decode(response: HttpResponse): T {
        val text = response.bodyAsText()
        if (response.status.value !in 200..299) {
            throw toException(response.status.value, text)
        }
        return SayonaraJson.decodeFromString(text)
    }

    private suspend fun <T> decodePage(
        response: HttpResponse,
        serializer: kotlinx.serialization.KSerializer<T>,
    ): Page<T> {
        val text = response.bodyAsText()
        if (response.status.value !in 200..299) throw toException(response.status.value, text)
        return SayonaraJson.decodeFromString(Page.serializer(serializer), text)
    }

    private suspend fun <T> decodeList(
        response: HttpResponse,
        serializer: kotlinx.serialization.KSerializer<T>,
    ): List<T> {
        val text = response.bodyAsText()
        if (response.status.value !in 200..299) throw toException(response.status.value, text)
        return SayonaraJson.decodeFromString(ListSerializer(serializer), text)
    }

    private suspend fun expectNoContent(response: HttpResponse) {
        if (response.status.value == 401 || response.status.value >= 400) {
            throw toException(response.status.value, response.bodyAsText())
        }
    }

    private fun toException(status: Int, text: String): SayonaraApiException {
        val error = runCatching { SayonaraJson.decodeFromString(ApiError.serializer(), text) }
            .getOrElse { ApiError("internal", text.ifBlank { "Request failed." }) }
        return SayonaraApiException(error, status)
    }
}
