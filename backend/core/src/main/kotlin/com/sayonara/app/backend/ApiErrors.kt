package com.sayonara.app.backend

import com.sayonara.app.api.ApiError
import com.sayonara.app.api.ApiErrorCodes
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import org.slf4j.LoggerFactory

open class ApiException(
    val code: String,
    override val message: String,
    val status: HttpStatusCode,
    val details: Map<String, String> = emptyMap(),
    cause: Throwable? = null,
) : RuntimeException(message, cause)

fun apiError(
    code: String,
    message: String,
    status: HttpStatusCode,
    details: Map<String, String> = emptyMap(),
): Nothing = throw ApiException(code, message, status, details)

fun notFound(message: String = "Not found"): Nothing =
    apiError(ApiErrorCodes.NotFound, message, HttpStatusCode.NotFound)

fun validationFailed(message: String, details: Map<String, String> = emptyMap()): Nothing =
    apiError(ApiErrorCodes.ValidationFailed, message, HttpStatusCode.BadRequest, details)

fun invalidState(message: String): Nothing =
    apiError(ApiErrorCodes.InvalidState, message, HttpStatusCode.Conflict)

fun jobsRunning(): Nothing =
    apiError(ApiErrorCodes.JobsRunning, "A job is running.", HttpStatusCode.Conflict)

fun envLocked(key: String): Nothing = apiError(
    ApiErrorCodes.SecretEnvLocked,
    "This secret is controlled by an environment variable and cannot be changed here.",
    HttpStatusCode.Conflict,
    mapOf("key" to key),
)

private val log = LoggerFactory.getLogger("com.sayonara.app.backend.Errors")

fun Application.installErrorHandling() {
    install(StatusPages) {
        exception<ApiException> { call, cause ->
            call.respond(
                cause.status,
                ApiError(code = cause.code, message = cause.message, details = cause.details),
            )
        }
        exception<BadRequestException> { call, cause ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiError(ApiErrorCodes.ValidationFailed, cause.message ?: "Bad request."),
            )
        }
        exception<IllegalArgumentException> { call, cause ->
            call.respond(
                HttpStatusCode.BadRequest,
                ApiError(ApiErrorCodes.ValidationFailed, cause.message ?: "Bad request."),
            )
        }
        exception<Throwable> { call, cause ->
            log.error("Unhandled server error", cause)
            call.respond(
                HttpStatusCode.InternalServerError,
                ApiError(ApiErrorCodes.Internal, "The server hit an unexpected error."),
            )
        }
        status(HttpStatusCode.Unauthorized) { call, status ->
            call.respond(status, ApiError(ApiErrorCodes.Unauthorized, "A valid bearer token is required."))
        }
        status(HttpStatusCode.NotFound) { call, status ->
            if (call.request.local.uri.startsWith("/api")) {
                call.respond(status, ApiError(ApiErrorCodes.NotFound, "No such endpoint."))
            }
        }
    }
}
