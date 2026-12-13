package com.sayonara.app.backend

import com.sayonara.app.api.ApiError
import com.sayonara.app.api.ApiErrorCodes
import io.ktor.http.ContentType
import io.ktor.http.withCharset
import io.ktor.server.request.path
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.http.content.LocalFileContent
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import java.nio.file.Files
import java.nio.file.Path

private val contentTypes = mapOf(
    "html" to ContentType.Text.Html.withCharset(Charsets.UTF_8),
    "htm" to ContentType.Text.Html.withCharset(Charsets.UTF_8),
    "js" to ContentType.parse("text/javascript"),
    "mjs" to ContentType.parse("text/javascript"),
    "css" to ContentType.Text.CSS,
    "wasm" to ContentType.parse("application/wasm"),
    "json" to ContentType.Application.Json,
    "png" to ContentType.Image.PNG,
    "jpg" to ContentType.Image.JPEG,
    "jpeg" to ContentType.Image.JPEG,
    "svg" to ContentType.parse("image/svg+xml"),
    "ico" to ContentType.parse("image/x-icon"),
    "webmanifest" to ContentType.parse("application/manifest+json"),
    "woff" to ContentType.parse("font/woff"),
    "woff2" to ContentType.parse("font/woff2"),
    "map" to ContentType.Application.Json,
    "txt" to ContentType.Text.Plain,
)

fun Route.staticWeb(webDir: Path) {
    get("{...}") {
        val path = call.request.path()
        if (path.startsWith("/api")) {
            call.respond(HttpStatusCode.NotFound, ApiError(ApiErrorCodes.NotFound, "No such endpoint."))
            return@get
        }
        if (!Files.isDirectory(webDir)) {
            call.respondMissingWebUi()
            return@get
        }
        val relative = path.removePrefix("/").trimStart('/')
        val resolved = runCatching { webDir.resolve(relative).normalize() }.getOrNull()
        val candidate = resolved?.takeIf { it.startsWith(webDir.normalize()) && Files.isRegularFile(it) }
            ?: webDir.resolve("index.html").takeIf { Files.isRegularFile(it) }
        if (candidate == null) {
            call.respondMissingWebUi()
            return@get
        }
        call.respondWebFile(candidate)
    }
}

private suspend fun ApplicationCall.respondMissingWebUi() {
    respondText(
        """
        <!doctype html>
        <html><head><title>Sayonara</title></head>
        <body style="font-family: system-ui; max-width: 40rem; margin: 4rem auto;">
          <h1>Sayonara</h1>
          <p>The web UI isn't bundled in this server image.</p>
          <p>Build it with <code>./gradlew :composeApp:wasmJsBrowserDistribution</code> and place the
          output in <code>SAYONARA_WEB_DIR</code> (default <code>/app/web</code>).</p>
        </body></html>
        """.trimIndent(),
        ContentType.Text.Html,
        HttpStatusCode.OK,
    )
}

private suspend fun ApplicationCall.respondWebFile(file: Path) {
    val extension = file.fileName.toString().substringAfterLast('.', "").lowercase()
    val type = contentTypes[extension] ?: ContentType.Application.OctetStream
    respond(LocalFileContent(file.toFile(), type))
}
