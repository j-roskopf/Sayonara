package com.sayonara.app.backend.testing

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.path
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A small Plex HTTP stand-in that records calls and can delay indexing. Test-only.
 */
class FakePlexServer {
    data class Playlist(
        val id: String,
        val title: String,
        val playlistType: String = "audio",
        val smart: Boolean = false,
        val itemKeys: MutableList<String> = mutableListOf(),
    )

    val refreshedPaths = mutableListOf<String>()
    val wholeSectionRefreshes = mutableListOf<Boolean>()
    val lockedTitles = mutableListOf<Pair<String, String>>()
    val createdPlaylists = mutableListOf<Pair<String, String>>()
    val addedPlaylistItems = mutableListOf<Pair<String, String>>()
    val deletedPlaylists = mutableListOf<String>()
    val requestedPaths = mutableListOf<String>()
    val sectionListingCalls = mutableListOf<String>()

    /** Paths that were answered with JSON because the caller asked for it. */
    val jsonRequests = mutableListOf<String>()

    var indexedFiles: MutableList<String> = mutableListOf()
    var pendingFiles: MutableList<String> = mutableListOf()
    var indexDelayMillis: Long = 0
    var forceFailure: Boolean = false
    var failSearch: Boolean = false
    var failSectionListing: Boolean = false

    /** Title a file answers to under /search, when it differs from the file name. */
    var searchTitles: MutableMap<String, String> = mutableMapOf()
    var playlists: MutableList<Playlist> = mutableListOf()

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val server = embeddedServer(Netty, port = 0) {
        install(ContentNegotiation)
        routing {
            get("/identity") {
                if (forceFailure) {
                    call.respondText("boom", status = HttpStatusCode.InternalServerError)
                    return@get
                }
                call.respondXml("""<MediaContainer machineIdentifier="machine-1" />""")
            }
            get("/library/sections") {
                if (forceFailure) {
                    call.respondText("boom", status = HttpStatusCode.InternalServerError)
                    return@get
                }
                call.respondXml(
                    """<MediaContainer><Directory key="1" type="artist" title="Music" /></MediaContainer>""",
                )
            }
            get("/library/sections/1/refresh") {
                if (forceFailure) {
                    call.respondText("boom", status = HttpStatusCode.InternalServerError)
                    return@get
                }
                val path = call.request.queryParameters["path"]
                requestedPaths += path.orEmpty()
                if (path == null) wholeSectionRefreshes += true else refreshedPaths += path
                if (indexDelayMillis > 0 && pendingFiles.isNotEmpty()) {
                    val files = pendingFiles.toList()
                    scope.launch {
                        delay(indexDelayMillis)
                        indexedFiles = files.toMutableList()
                    }
                }
                call.respondXml("""<MediaContainer />""")
            }
            get("/library/sections/1/all") {
                sectionListingCalls += call.request.path()
                if (forceFailure || failSectionListing) {
                    call.respondText("boom", status = HttpStatusCode.InternalServerError)
                    return@get
                }
                call.respondXml(tracksXml(indexedFiles.mapIndexed { index, file ->
                    Triple("key-$index", file.substringAfterLast('/').removeSuffix(".mp3"), file)
                }))
            }
            get("/search") {
                if (forceFailure || failSearch) {
                    call.respondText("boom", status = HttpStatusCode.InternalServerError)
                    return@get
                }
                val query = call.request.queryParameters["query"].orEmpty()
                call.respondXml(tracksXml(indexedFiles.mapIndexed { index, file ->
                    val title = searchTitles[file] ?: file.substringAfterLast('/').removeSuffix(".mp3")
                    Triple("key-$index", title, file)
                }.filter { query.isBlank() || it.second.contains(query, ignoreCase = true) }))
            }
            put("/library/sections/1/all") {
                val id = call.request.queryParameters["id"].orEmpty()
                val title = call.request.queryParameters["title.value"].orEmpty()
                lockedTitles += id to title
                call.respondXml("""<MediaContainer />""")
            }
            get("/playlists") {
                if (forceFailure) {
                    call.respondText("boom", status = HttpStatusCode.InternalServerError)
                    return@get
                }
                call.respondXml(
                    "<MediaContainer>" + playlists.joinToString("") {
                        val smartFlag = if (it.smart) "1" else "0"
                        """<Playlist ratingKey="${it.id}" title="${escape(it.title)}" playlistType="${escape(it.playlistType)}" smart="$smartFlag" leafCount="${it.itemKeys.size}" />"""
                    } + "</MediaContainer>",
                )
            }
            get("/playlists/{id}/items") {
                if (forceFailure) {
                    call.respondText("boom", status = HttpStatusCode.InternalServerError)
                    return@get
                }
                val id = call.parameters["id"].orEmpty()
                val playlist = playlists.firstOrNull { it.id == id }
                if (playlist == null) {
                    call.respondText("not found", status = HttpStatusCode.NotFound)
                    return@get
                }
                val xml = "<MediaContainer>" + playlist.itemKeys.joinToString("") { key ->
                    """<Track ratingKey="${escape(key)}" title="${escape(key)}" />"""
                } + "</MediaContainer>"
                call.respondXml(xml)
            }
            put("/playlists/{id}/items") {
                if (forceFailure) {
                    call.respondText("boom", status = HttpStatusCode.InternalServerError)
                    return@put
                }
                val id = call.parameters["id"].orEmpty()
                val playlist = playlists.firstOrNull { it.id == id }
                if (playlist == null) {
                    call.respondText("not found", status = HttpStatusCode.NotFound)
                    return@put
                }
                val uri = call.request.queryParameters["uri"].orEmpty()
                addedPlaylistItems += id to uri
                val keys = uri.substringAfterLast("/metadata/", missingDelimiterValue = "")
                    .split(',')
                    .filter { it.isNotBlank() }
                playlist.itemKeys += keys
                call.respondXml("""<MediaContainer />""")
            }
            post("/playlists") {
                if (forceFailure) {
                    call.respondText("boom", status = HttpStatusCode.InternalServerError)
                    return@post
                }
                val title = call.request.queryParameters["title"].orEmpty()
                val uri = call.request.queryParameters["uri"].orEmpty()
                createdPlaylists += title to uri
                playlists += Playlist("playlist-${playlists.size + 1}", title)
                call.respondXml("""<MediaContainer />""")
            }
            delete("/playlists/{id}") {
                val id = call.parameters["id"].orEmpty()
                deletedPlaylists += id
                playlists.removeAll { it.id == id }
                call.respondXml("""<MediaContainer />""")
            }
        }
    }.start(wait = false)

    suspend fun url(): String =
        "http://127.0.0.1:${server.engine.resolvedConnectors().first().port}"

    fun stop() {
        server.stop(500, 1_000)
    }

    private fun tracksXml(tracks: List<Triple<String, String, String>>): String =
        "<MediaContainer>" + tracks.joinToString("") { (key, title, file) ->
            """<Track ratingKey="$key" title="${escape(title)}"><Media><Part file="${escape(file)}" /></Media></Track>"""
        } + "</MediaContainer>"

    /** Plex serves JSON instead of XML whenever the request accepts it; real servers do this too. */
    private suspend fun io.ktor.server.application.ApplicationCall.respondXml(xml: String) {
        val acceptsJson = request.headers.getAll(HttpHeaders.Accept)
            .orEmpty()
            .any { it.contains("application/json", ignoreCase = true) }
        if (acceptsJson) {
            jsonRequests += request.path()
            respondText("""{"MediaContainer":{"size":0}}""", ContentType.Application.Json)
            return
        }
        respondText(xml, ContentType.parse("application/xml"))
    }

    private fun escape(value: String): String = value
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}
