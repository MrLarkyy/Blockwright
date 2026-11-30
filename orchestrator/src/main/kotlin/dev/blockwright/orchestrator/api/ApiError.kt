package dev.blockwright.orchestrator.api

/** An error with its documented code; the status pages turn it into the error body. */
class ApiError(val code: ApiErrorCode, message: String) : RuntimeException(message)
