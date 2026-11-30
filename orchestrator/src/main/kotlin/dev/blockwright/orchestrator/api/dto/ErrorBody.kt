package dev.blockwright.orchestrator.api.dto

import dev.blockwright.orchestrator.api.ApiErrorCode
import kotlinx.serialization.Serializable

/** `{"error":{"code","message"}}`, the body of every non-2xx answer. */
@Serializable
data class ErrorBody(val error: ErrorDetail) {
    companion object {
        fun of(code: ApiErrorCode, message: String) = ErrorBody(ErrorDetail(code.wire, message))
    }
}
