package com.sayonara.app.backend

import com.sayonara.app.api.ApiError
import com.sayonara.app.api.ApiErrorCodes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.request.path
import io.ktor.server.response.respond
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import org.slf4j.LoggerFactory

private val tokenLog = LoggerFactory.getLogger("com.sayonara.app.backend.ApiToken")

class ApiTokenProvider(
    private val config: BackendConfig,
    private val env: Map<String, String> = System.getenv(),
    private val generatedLog: (String) -> Unit = { token ->
        tokenLog.warn("Generated API token (shown once): {}", token)
    },
) {
    val token: String by lazy { resolveToken() }

    private fun resolveToken(): String {
        env["SAYONARA_API_TOKEN"]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        config.apiToken?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val file = config.configDir.resolve("api-token")
        if (Files.isRegularFile(file)) {
            val value = Files.readString(file).trim()
            if (value.isNotEmpty()) return value
        }
        val generated = ByteArray(32).also { SecureRandom().nextBytes(it) }
            .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        Files.createDirectories(file.parent)
        Files.writeString(file, generated + "\n")
        runCatching {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"))
        }
        generatedLog(generated)
        return generated
    }

    fun verify(candidate: String?): Boolean {
        if (candidate.isNullOrEmpty()) return false
        return MessageDigest.isEqual(token.toByteArray(Charsets.UTF_8), candidate.toByteArray(Charsets.UTF_8))
    }

    fun tokenFile(): Path = config.configDir.resolve("api-token")
}

object TokenPrincipal : io.ktor.server.auth.Principal

fun Application.installApiAuth(tokens: ApiTokenProvider) {
    // Resolve eagerly on startup so first boot writes /config/api-token and logs it once
    // before any client connects.
    tokens.token
    intercept(io.ktor.server.application.ApplicationCallPipeline.Plugins) {
        val path = call.request.path()
        if (!path.startsWith("/api") || path == "/api/health") return@intercept
        val header = call.request.headers[HttpHeaders.Authorization]
        val fromHeader = header
            ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
            ?.substringAfter(' ')
            ?.trim()
        val fromQuery = call.request.queryParameters["access_token"]
        if (!tokens.verify(fromHeader ?: fromQuery)) {
            call.respond(
                HttpStatusCode.Unauthorized,
                ApiError(ApiErrorCodes.Unauthorized, "A valid bearer token is required."),
            )
            finish()
        }
    }
}
