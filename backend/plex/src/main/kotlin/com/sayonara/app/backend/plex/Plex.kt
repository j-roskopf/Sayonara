package com.sayonara.app.backend.plex

import com.sayonara.app.api.ApiErrorCodes
import com.sayonara.app.api.CheckReport
import com.sayonara.app.api.CheckResult
import com.sayonara.app.api.PlexPlaylistDto
import com.sayonara.app.api.PlexReport
import com.sayonara.app.api.PlexSettings
import com.sayonara.app.backend.ApiException
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.pluginOrNull
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import java.nio.file.Path
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

data class PlexTrack(
    val ratingKey: String,
    val title: String,
    val file: String?,
)

data class PlexSection(
    val key: String,
    val title: String,
    val type: String,
)

class PlexException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class PlexClient(
    private val httpClient: HttpClient,
    baseUrl: String,
    private val token: String,
) {
    private val base = baseUrl.trimEnd('/')

    private suspend fun requestRaw(
        path: String,
        httpMethod: HttpMethod = HttpMethod.Get,
        timeoutMillis: Long? = null,
    ): String {
        val response = httpClient.request("$base$path") {
            method = httpMethod
            header("X-Plex-Token", token)
            // Plex answers JSON whenever the request accepts it, so ask for XML explicitly.
            // The client must also be free of JSON content negotiation; see createPlexHttpClient.
            header(HttpHeaders.Accept, ContentType.Application.Xml)
            if (timeoutMillis != null && httpClient.pluginOrNull(HttpTimeout) != null) {
                timeout {
                    requestTimeoutMillis = timeoutMillis
                    socketTimeoutMillis = timeoutMillis
                }
            }
        }
        val body = response.bodyAsText()
        if (response.status.value >= 400) {
            throw PlexException("Plex returned ${response.status.value} for $path.")
        }
        return body
    }

    suspend fun identityMachineId(): String {
        val xml = parse(requestRaw("/identity"))
        val container = xml.documentElement
        return container.getAttribute("machineIdentifier")
            .takeIf { it.isNotBlank() }
            ?: throw PlexException("Plex identity did not include a machine identifier.")
    }

    suspend fun sections(): List<PlexSection> {
        val document = parse(requestRaw("/library/sections"))
        val nodes = document.getElementsByTagName("Directory")
        return (0 until nodes.length).mapNotNull { index ->
            val node = nodes.item(index)
            val key = node.attributes?.getNamedItem("key")?.nodeValue ?: return@mapNotNull null
            val title = node.attributes?.getNamedItem("title")?.nodeValue.orEmpty()
            val type = node.attributes?.getNamedItem("type")?.nodeValue.orEmpty()
            PlexSection(key, title, type)
        }
    }

    suspend fun refreshSection(sectionId: String, plexPath: String?) {
        val query = if (plexPath != null) {
            "?path=" + URLEncoder.encode(plexPath, Charsets.UTF_8)
        } else {
            ""
        }
        requestRaw("/library/sections/$sectionId/refresh$query")
    }

    suspend fun tracks(sectionId: String): List<PlexTrack> =
        parseTracks(
            parse(
                requestRaw(
                    path = "/library/sections/$sectionId/all?type=10",
                    timeoutMillis = SectionListingTimeoutMillis,
                ),
            ),
        )

    private companion object {
        const val SectionListingTimeoutMillis = 180_000L
    }

    suspend fun searchTracks(query: String): List<PlexTrack> {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8)
        return parseTracks(parse(requestRaw("/search?query=$encoded&type=10")))
    }

    suspend fun lockTitle(sectionId: String, ratingKey: String, title: String) {
        val encodedTitle = URLEncoder.encode(title, Charsets.UTF_8)
        requestRaw(
            "/library/sections/$sectionId/all?type=10&id=$ratingKey&title.value=$encodedTitle&title.locked=1",
            HttpMethod.Put,
        )
    }

    data class Playlist(
        val ratingKey: String,
        val title: String,
        val playlistType: String? = null,
        val smart: Boolean = false,
        val leafCount: Int? = null,
    )

    suspend fun playlists(): List<Playlist> {
        val document = parse(requestRaw("/playlists"))
        val nodes = document.getElementsByTagName("Playlist")
        return (0 until nodes.length).mapNotNull { index ->
            val node = nodes.item(index)
            val attrs = node.attributes ?: return@mapNotNull null
            val ratingKey = attrs.getNamedItem("ratingKey")?.nodeValue ?: return@mapNotNull null
            val title = attrs.getNamedItem("title")?.nodeValue.orEmpty()
            val playlistType = attrs.getNamedItem("playlistType")?.nodeValue
            val smartAttr = attrs.getNamedItem("smart")?.nodeValue
            val smart = smartAttr == "1" || smartAttr.equals("true", ignoreCase = true)
            val leafCount = attrs.getNamedItem("leafCount")?.nodeValue?.toIntOrNull()
            Playlist(ratingKey, title, playlistType, smart, leafCount)
        }
    }

    suspend fun playlistItemKeys(ratingKey: String): Set<String> =
        parseTracks(parse(requestRaw("/playlists/$ratingKey/items"))).map { it.ratingKey }.toSet()

    suspend fun deletePlaylist(ratingKey: String) {
        requestRaw("/playlists/$ratingKey", HttpMethod.Delete)
    }

    suspend fun createPlaylist(title: String, machineId: String, trackKeys: List<String>) {
        if (trackKeys.isEmpty()) return
        val uri = "server://$machineId/com.plexapp.plugins.library/library/metadata/" +
            trackKeys.joinToString(",")
        val encodedTitle = URLEncoder.encode(title, Charsets.UTF_8)
        val encodedUri = URLEncoder.encode(uri, Charsets.UTF_8)
        requestRaw(
            "/playlists?type=audio&title=$encodedTitle&smart=0&uri=$encodedUri",
            HttpMethod.Post,
        )
    }

    suspend fun addToPlaylist(ratingKey: String, machineId: String, trackKeys: List<String>) {
        if (trackKeys.isEmpty()) return
        val uri = "server://$machineId/com.plexapp.plugins.library/library/metadata/" +
            trackKeys.joinToString(",")
        val encodedUri = URLEncoder.encode(uri, Charsets.UTF_8)
        requestRaw(
            "/playlists/$ratingKey/items?uri=$encodedUri",
            HttpMethod.Put,
        )
    }

    private fun parse(xml: String) = runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
    }.getOrElse { throw PlexException("Plex returned unreadable XML.", it) }

    private fun parseTracks(document: org.w3c.dom.Document): List<PlexTrack> {
        val nodes = document.getElementsByTagName("Track")
        return (0 until nodes.length).mapNotNull { index ->
            val node = nodes.item(index)
            val ratingKey = node.attributes?.getNamedItem("ratingKey")?.nodeValue ?: return@mapNotNull null
            val title = node.attributes?.getNamedItem("title")?.nodeValue.orEmpty()
            var file: String? = null
            val parts = (node as org.w3c.dom.Element).getElementsByTagName("Part")
            for (partIndex in 0 until parts.length) {
                val part = parts.item(partIndex)
                file = part.attributes?.getNamedItem("file")?.nodeValue
                if (file != null) break
            }
            PlexTrack(ratingKey, title, file)
        }
    }
}

object PathMap {
    /** MDL `plex_path_for_local_path`. */
    fun plexPathForLocal(local: Path, maps: List<String>): String {
        val value = local.toAbsolutePath().normalize().toString()
        maps.forEach { item ->
            if ('=' !in item) throw PlexException("Invalid Plex path map '$item'. Use LOCAL=PLEX.")
            val localPrefix = Path.of(item.substringBefore('=')).toAbsolutePath().normalize().toString().trimEnd('/')
            val plexPrefix = item.substringAfter('=').trimEnd('/')
            if (value == localPrefix) return plexPrefix
            if (value.startsWith("$localPrefix/")) {
                val suffix = value.removePrefix(localPrefix).trimStart('/')
                return "$plexPrefix/$suffix"
            }
        }
        return value
    }
}

/**
 * Plex stores the tag title, so a query carrying "(feat. …)" or a remix suffix finds nothing.
 * Widening it costs only recall in the result set; the exact path comparison still decides.
 */
internal fun plexSearchQuery(title: String): String =
    title.substringBefore(" (").trim().ifBlank { title }

internal fun plexSearchQueries(title: String): List<String> = buildList {
    val primary = plexSearchQuery(title)
    add(primary)
    if (" - " in primary) {
        val beforeDash = primary.substringBefore(" - ").trim()
        if (beforeDash.isNotEmpty() && beforeDash != primary) {
            add(beforeDash)
        }
    }
}

object PlexPaths {
    private val replacements = listOf(
        "\uFEFF" to "",
        "\u00A0" to " ",
        "\u2010" to "-", "\u2011" to "-", "\u2012" to "-", "\u2013" to "-",
        "\u2014" to "-", "\u2212" to "-",
        "\u2018" to "'", "\u2019" to "'", "\u201A" to "'", "\u201B" to "'",
        "\u2032" to "'", "\u2035" to "'",
        "\u201C" to "\"", "\u201D" to "\"", "\u201E" to "\"", "\u2033" to "\"",
    )

    /** MDL `plex_normalized_path`. */
    fun normalize(path: String): String {
        var result = com.sayonara.app.layout.normalizeNfc(path)
        replacements.forEach { (old, new) -> result = result.replace(old, new) }
        result = result.replace('\\', '/')
        result = result.replace(Regex("\\s+"), " ")
        return result.trimEnd('/').lowercase()
    }
}

/**
 * Post-job sync. Targeted album refreshes, waits for indexing, locks titles and creates the
 * playlist. A Plex failure only marks the Plex status; it never changes the job outcome.
 */
class PlexSync(
    private val settingsStore: com.sayonara.app.backend.SettingsStore,
    private val secrets: com.sayonara.app.backend.SecretsStore,
    private val jobStore: com.sayonara.app.backend.jobs.JobStore,
    private val duplicates: com.sayonara.app.backend.publish.DuplicateIndex,
    private val libraryDir: Path,
    private val clientFactory: (String, String) -> PlexClient = { url, token ->
        // The real client is created by the app and passed through PlexSyncHolder.
        throw IllegalStateException("PlexClient factory not configured")
    },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val onJobUpdated: suspend (com.sayonara.app.api.JobDto) -> Unit = {},
) {
    var createClient: (String, String) -> PlexClient = clientFactory

    suspend fun sync(jobId: String): com.sayonara.app.api.JobDto {
        val job = jobStore.get(jobId) ?: return jobStore.get(jobId) ?: error("Job $jobId disappeared")
        val settings = settingsStore.load()
        val plexSettings = settings.plex
        val url = secrets.get(com.sayonara.app.api.SecretKeys.PlexUrl)?.trimEnd('/')
        val token = secrets.get(com.sayonara.app.api.SecretKeys.PlexToken)
        if (!plexSettings.enabled || url.isNullOrBlank() || token.isNullOrBlank() || plexSettings.sectionId.isNullOrBlank()) {
            jobStore.setPlex(jobId, com.sayonara.app.api.PlexJobStatus.NotConfigured, null)
            return (jobStore.get(jobId) ?: job).also { onJobUpdated(it) }
        }
        jobStore.setPlex(jobId, com.sayonara.app.api.PlexJobStatus.Pending, null)
        jobStore.setPlex(jobId, com.sayonara.app.api.PlexJobStatus.Running, null)
        jobStore.get(jobId)?.let { onJobUpdated(it) }
        return try {
            val client = createClient(url, token)
            val report = performSync(client, job, plexSettings, settings)
            jobStore.setPlex(jobId, com.sayonara.app.api.PlexJobStatus.Done, report)
            (jobStore.get(jobId) ?: job).also { onJobUpdated(it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            val message = error.message ?: "Plex sync failed."
            jobStore.setPlex(
                jobId,
                com.sayonara.app.api.PlexJobStatus.Failed(message),
                com.sayonara.app.api.PlexReport(message = message),
            )
            (jobStore.get(jobId) ?: job).also { onJobUpdated(it) }
        }
    }

    private suspend fun performSync(
        client: PlexClient,
        job: com.sayonara.app.api.JobDto,
        plexSettings: PlexSettings,
        settings: com.sayonara.app.api.ServerSettingsDto,
    ): PlexReport {
        val sectionId = plexSettings.sectionId!!
        val published = job.tracks.filter { it.state is com.sayonara.app.api.TrackState.Published }
        val localFiles = published.map { track ->
            val state = track.state as com.sayonara.app.api.TrackState.Published
            libraryDir.resolve(state.relativePath)
        }
        val folders = if (plexSettings.pathMaps.isEmpty() || localFiles.isEmpty()) {
            emptyList()
        } else {
            localFiles.map { PathMap.plexPathForLocal(it.parent, plexSettings.pathMaps) }.distinct()
        }

        val fileMap = mutableMapOf<String, String>()
        val searchFallback = mutableMapOf<String, List<PlexTrack>>()
        val needsPlaylist = job.plexPlaylist != null ||
            (settings.plex.createPlaylists && !job.source.playlistTitle.isNullOrBlank())
        val duplicateTracks = if (needsPlaylist) {
            job.tracks.filter { track ->
                val state = track.state
                state is com.sayonara.app.api.TrackState.Skipped && state.existingPath != null
            }
        } else {
            emptyList()
        }

        suspend fun searchIntoMap(track: com.sayonara.app.api.JobTrackDto, expectedNormalizedPath: String) {
            val combined = mutableListOf<PlexTrack>()
            for (query in plexSearchQueries(track.metadata.title)) {
                val results = try {
                    client.searchTracks(query)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList()
                }
                combined += results
                results.forEach { result ->
                    result.file?.let { fileMap[PlexPaths.normalize(it)] = result.ratingKey }
                }
                if (expectedNormalizedPath in fileMap) break
            }
            searchFallback[track.id] = combined
        }

        if (published.isNotEmpty()) {
            if (folders.isEmpty()) {
                client.refreshSection(sectionId, null)
            } else {
                folders.forEach { folder -> client.refreshSection(sectionId, folder) }
            }

            sleep(plexSettings.scanWaitSeconds * 1000L)

            val deadline = System.currentTimeMillis() + plexSettings.matchTimeoutSeconds * 1000L
            while (true) {
                published.forEach { track ->
                    val state = track.state as com.sayonara.app.api.TrackState.Published
                    val plexPath = PathMap.plexPathForLocal(libraryDir.resolve(state.relativePath), plexSettings.pathMaps)
                    val normalized = PlexPaths.normalize(plexPath)
                    if (normalized !in fileMap) {
                        searchIntoMap(track, normalized)
                    }
                }
                val missing = localFiles.filter { local ->
                    val plexPath = PathMap.plexPathForLocal(local, plexSettings.pathMaps)
                    PlexPaths.normalize(plexPath) !in fileMap
                }
                if (missing.isEmpty() || System.currentTimeMillis() >= deadline) break
                sleep(plexSettings.matchWaitSeconds * 1000L)
            }
        }

        duplicateTracks.forEach { track ->
            val state = track.state as com.sayonara.app.api.TrackState.Skipped
            val existingPath = state.existingPath ?: return@forEach
            val plexPath = PathMap.plexPathForLocal(libraryDir.resolve(existingPath), plexSettings.pathMaps)
            val normalized = PlexPaths.normalize(plexPath)
            if (normalized !in fileMap) {
                searchIntoMap(track, normalized)
            }
        }

        // Only pull the full music section listing if targeted search couldn't match every track
        // by exact path (e.g., when Plex indexed a different tag title than the source metadata).
        val unresolvedPaths = localFiles.any { local ->
            val plexPath = PathMap.plexPathForLocal(local, plexSettings.pathMaps)
            PlexPaths.normalize(plexPath) !in fileMap
        } || duplicateTracks.any { track ->
            val existingPath = (track.state as com.sayonara.app.api.TrackState.Skipped).existingPath
            existingPath != null && PlexPaths.normalize(
                PathMap.plexPathForLocal(libraryDir.resolve(existingPath), plexSettings.pathMaps),
            ) !in fileMap
        }
        if (unresolvedPaths) {
            val sectionTracks = try {
                client.tracks(sectionId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            sectionTracks.forEach { track ->
                track.file?.let { fileMap[PlexPaths.normalize(it)] = track.ratingKey }
            }
        }

        val matchedKeys = mutableListOf<String>()
        val unmatched = mutableListOf<String>()
        published.forEach { track ->
            val state = track.state as com.sayonara.app.api.TrackState.Published
            val local = libraryDir.resolve(state.relativePath)
            val plexPath = PathMap.plexPathForLocal(local, plexSettings.pathMaps)
            var key = fileMap[PlexPaths.normalize(plexPath)]
            if (key == null) {
                val search = searchFallback[track.id] ?: emptyList()
                key = search.firstOrNull { result ->
                    result.file?.let {
                        PlexPaths.normalize(it) == PlexPaths.normalize(plexPath)
                    } ?: false
                }?.ratingKey ?: search.firstOrNull()?.ratingKey
            }
            if (key == null) {
                unmatched += track.metadata.title
            } else {
                matchedKeys += key
                if (settings.plex.lockTitles) {
                    try {
                        client.lockTitle(sectionId, key, track.metadata.title)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Best-effort title lock.
                    }
                }
            }
        }

        val duplicateKeys = duplicateTracks.mapNotNull { track ->
            val existingPath = (track.state as com.sayonara.app.api.TrackState.Skipped).existingPath ?: return@mapNotNull null
            val local = libraryDir.resolve(existingPath)
            val plexPath = PathMap.plexPathForLocal(local, plexSettings.pathMaps)
            fileMap[PlexPaths.normalize(plexPath)]
        }
        val trackKeys = (matchedKeys + duplicateKeys).distinct()

        val targetPlaylist = job.plexPlaylist
        if (targetPlaylist != null) {
            if (trackKeys.isEmpty()) {
                return PlexReport(
                    refreshedFolders = folders,
                    matched = matchedKeys.size,
                    unmatched = unmatched,
                    playlistTitle = targetPlaylist.title,
                    playlistCreated = false,
                    playlistUpdated = false,
                    message = "No matched tracks to add to '${targetPlaylist.title}'.",
                )
            }
            val existingKeys = try {
                client.playlistItemKeys(targetPlaylist.ratingKey)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptySet()
            }
            val keysToAdd = trackKeys.filterNot { it in existingKeys }
            if (keysToAdd.isEmpty()) {
                return PlexReport(
                    refreshedFolders = folders,
                    matched = matchedKeys.size,
                    unmatched = unmatched,
                    playlistTitle = targetPlaylist.title,
                    playlistCreated = false,
                    playlistUpdated = false,
                    message = "Already in '${targetPlaylist.title}'.",
                )
            }
            client.addToPlaylist(
                ratingKey = targetPlaylist.ratingKey,
                machineId = client.identityMachineId(),
                trackKeys = keysToAdd,
            )
            val noun = if (keysToAdd.size == 1) "track" else "tracks"
            return PlexReport(
                refreshedFolders = folders,
                matched = matchedKeys.size,
                unmatched = unmatched,
                playlistTitle = targetPlaylist.title,
                playlistCreated = false,
                playlistUpdated = true,
                message = "Added ${keysToAdd.size} $noun to '${targetPlaylist.title}'.",
            )
        }

        var playlistCreated = false
        val playlistTitle = job.source.playlistTitle
        if (settings.plex.createPlaylists && !playlistTitle.isNullOrBlank()) {
            val existing = client.playlists().filter { it.title == playlistTitle }
            if (existing.isNotEmpty()) {
                if (settings.plex.replacePlaylists) {
                    existing.forEach { client.deletePlaylist(it.ratingKey) }
                } else {
                    return PlexReport(
                        refreshedFolders = folders,
                        matched = matchedKeys.size,
                        unmatched = unmatched,
                        playlistTitle = playlistTitle,
                        playlistCreated = false,
                        message = "Playlist left in place (replace is off).",
                    )
                }
            }
            if (trackKeys.isNotEmpty()) {
                client.createPlaylist(
                    title = playlistTitle,
                    machineId = client.identityMachineId(),
                    trackKeys = trackKeys,
                )
                playlistCreated = true
            }
        }

        return PlexReport(
            refreshedFolders = folders,
            matched = matchedKeys.size,
            unmatched = unmatched,
            playlistTitle = playlistTitle,
            playlistCreated = playlistCreated,
        )
    }
}

class PlexPlaylistsService(
    private val settingsStore: com.sayonara.app.backend.SettingsStore,
    private val secrets: com.sayonara.app.backend.SecretsStore,
    private val createClient: (String, String) -> PlexClient,
) {
    suspend fun list(): List<PlexPlaylistDto> {
        val plexSettings = settingsStore.load().plex
        val url = secrets.get(com.sayonara.app.api.SecretKeys.PlexUrl)?.trimEnd('/')
        val token = secrets.get(com.sayonara.app.api.SecretKeys.PlexToken)
        if (!plexSettings.enabled || url.isNullOrBlank() || token.isNullOrBlank()) {
            throw ApiException(
                ApiErrorCodes.InvalidState,
                "Plex is not enabled or configured.",
                HttpStatusCode.Conflict,
            )
        }
        val client = createClient(url, token)
        return try {
            client.playlists()
                .filter { (it.playlistType == null || it.playlistType == "audio") && !it.smart }
                .sortedBy { it.title.lowercase() }
                .map { PlexPlaylistDto(ratingKey = it.ratingKey, title = it.title, trackCount = it.leafCount) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: PlexException) {
            throw ApiException(
                ApiErrorCodes.Internal,
                error.message ?: "Could not load Plex playlists.",
                HttpStatusCode.BadGateway,
            )
        } catch (error: Exception) {
            throw ApiException(
                ApiErrorCodes.Internal,
                "Could not reach Plex: ${error.message ?: "unknown error"}",
                HttpStatusCode.BadGateway,
            )
        }
    }
}

class PlexConnectionTest(
    private val settingsStore: com.sayonara.app.backend.SettingsStore,
    private val secrets: com.sayonara.app.backend.SecretsStore,
    private val duplicates: com.sayonara.app.backend.publish.DuplicateIndex,
    private val libraryDir: Path,
    private val createClient: (String, String) -> PlexClient,
) {
    suspend fun run(): CheckReport {
        val checks = mutableListOf<CheckResult>()
        val url = secrets.get(com.sayonara.app.api.SecretKeys.PlexUrl)?.trimEnd('/')
        val token = secrets.get(com.sayonara.app.api.SecretKeys.PlexToken)
        val settings = settingsStore.load()
        if (url.isNullOrBlank() || token.isNullOrBlank()) {
            return CheckReport(
                passed = false,
                checks = listOf(CheckResult("credentials", false, "Set the Plex URL and token in Settings › Credentials.")),
            )
        }
        val client = createClient(url, token)
        val machineId = runCatching { client.identityMachineId() }
        checks += CheckResult("reachable", machineId.isSuccess, machineId.exceptionOrNull()?.message)
        val sections = runCatching { client.sections() }
        checks += CheckResult("token", sections.isSuccess, sections.exceptionOrNull()?.message)
        val section = sections.getOrNull()?.firstOrNull { it.key == settings.plex.sectionId }
        checks += if (section == null) {
            CheckResult("section", false, "Section ${settings.plex.sectionId ?: "(none)"} was not found.")
        } else {
            CheckResult(
                "section",
                section.type == "artist",
                if (section.type == "artist") {
                    "Music section '${section.title}'."
                } else {
                    "Section '${section.title}' has type '${section.type}', not 'artist'."
                },
            )
        }
        if (section != null && machineId.isSuccess) {
            checks += pathMapCheck(client, section.key, settings.plex)
        }
        return CheckReport(passed = checks.all { it.passed }, checks = checks)
    }

    private data class Sample(val title: String, val expected: String, val candidates: List<PlexTrack>)

    /**
     * Searches per sampled track first, because a section listing grows with the library and is by
     * far the slowest call the test can make. A search miss is not proof of absence though — Plex
     * indexes the tag title, which rarely carries the "(feat. …)" suffix the source metadata does —
     * so anything still unaccounted for is settled against one section listing, and only then.
     */
    private suspend fun pathMapCheck(
        client: PlexClient,
        sectionId: String,
        plexSettings: PlexSettings,
    ): CheckResult {
        val records = duplicates.list(null, PathMapSampleSize, 0)
        if (records.isEmpty()) {
            return CheckResult("pathMap", true, "No published tracks to check yet.")
        }
        val samples = records.map { record ->
            val expected = PathMap.plexPathForLocal(libraryDir.resolve(record.relativePath), plexSettings.pathMaps)
            // A search failure is not a path problem; saying so beats blaming every sampled track.
            val candidates = try {
                client.searchTracks(plexSearchQuery(record.title))
            } catch (error: Exception) {
                return CheckResult("pathMap", false, "Could not search Plex: ${error.message}")
            }
            Sample(record.title, expected, candidates)
        }
        val unresolved = samples.filterNot { sample -> sample.candidates.any { holds(it, sample.expected) } }
        val listing = if (unresolved.isEmpty()) {
            emptyList()
        } else {
            try {
                client.tracks(sectionId)
            } catch (error: Exception) {
                return CheckResult("pathMap", false, "Could not list the Plex section: ${error.message}")
            }
        }
        val problems = unresolved.mapNotNull { sample ->
            if (listing.any { holds(it, sample.expected) }) return@mapNotNull null
            // A file indexed under the same name but a different root is a path map problem, and
            // naming the root Plex uses is the whole answer.
            val expectedName = sample.expected.substringAfterLast('/')
            val elsewhere = (sample.candidates + listing)
                .mapNotNull { it.file }
                .firstOrNull { it.substringAfterLast('/') == expectedName }
            if (elsewhere != null) {
                "'${sample.title}' is indexed at '$elsewhere', not '${sample.expected}'"
            } else {
                "'${sample.title}' was not found in Plex (expected '${sample.expected}')"
            }
        }
        return when {
            problems.isEmpty() -> CheckResult("pathMap", true, "Checked ${records.size} published tracks.")
            else -> CheckResult("pathMap", false, summarize(problems, records.size))
        }
    }

    private fun holds(track: PlexTrack, expected: String): Boolean =
        track.file != null && PlexPaths.normalize(track.file) == PlexPaths.normalize(expected)

    /** The detail renders as one line of body text, so only the first few problems are useful. */
    private fun summarize(problems: List<String>, sampled: Int): String {
        val shown = problems.take(ProblemsShown).joinToString("; ")
        val hidden = problems.size - ProblemsShown
        val suffix = if (hidden > 0) " (and $hidden more of $sampled checked)" else ""
        return shown + suffix
    }

    private companion object {
        const val PathMapSampleSize = 10
        const val ProblemsShown = 3
    }
}
