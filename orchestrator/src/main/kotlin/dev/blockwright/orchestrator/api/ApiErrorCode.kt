package dev.blockwright.orchestrator.api

import io.ktor.http.HttpStatusCode

/** Every error the API answers with: the [wire] code of the error body and the HTTP [status] it comes with. */
enum class ApiErrorCode(val wire: String, val status: HttpStatusCode) {
    UNAUTHORIZED("unauthorized", HttpStatusCode.Unauthorized),
    NOT_FOUND("not_found", HttpStatusCode.NotFound),
    METHOD_NOT_ALLOWED("method_not_allowed", HttpStatusCode.MethodNotAllowed),
    INVALID_REQUEST("invalid_request", HttpStatusCode.BadRequest),
    PAYLOAD_TOO_LARGE("payload_too_large", HttpStatusCode.PayloadTooLarge),
    SESSION_NOT_READY("session_not_ready", HttpStatusCode.Conflict),
    SESSION_ENDED("session_ended", HttpStatusCode.Gone),
    IDENTITY_IN_USE("identity_in_use", HttpStatusCode.Conflict),
    POOL_FULL("pool_full", HttpStatusCode.ServiceUnavailable),
    UNAVAILABLE("unavailable", HttpStatusCode.ServiceUnavailable),
    NOT_IN_WORLD("not_in_world", HttpStatusCode.Conflict),
    UNSUPPORTED_PROFILE("unsupported_profile", HttpStatusCode.Conflict),
    NO_TOOLTIP("no_tooltip", HttpStatusCode.Conflict),
    CAMERA_UNAVAILABLE("camera_unavailable", HttpStatusCode.Conflict),
    BUSY("busy", HttpStatusCode.TooManyRequests),
    MOVE_FAILED("move_failed", HttpStatusCode.UnprocessableEntity),
    UNSUPPORTED_FORMAT("unsupported_format", HttpStatusCode.NotImplemented),
    AGENT_TIMEOUT("agent_timeout", HttpStatusCode.GatewayTimeout),
    AGENT_ERROR("agent_error", HttpStatusCode.BadGateway),
    INTERNAL_ERROR("internal_error", HttpStatusCode.InternalServerError),
}
