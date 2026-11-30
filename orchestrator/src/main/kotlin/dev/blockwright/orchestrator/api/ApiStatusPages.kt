package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.api.dto.ErrorBody
import dev.blockwright.orchestrator.pool.PoolClosedException
import dev.blockwright.orchestrator.pool.PoolFullException
import dev.blockwright.orchestrator.session.SessionException
import dev.blockwright.orchestrator.session.Texts
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.statuspages.StatusPagesConfig
import io.ktor.server.response.respond
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException

/** Maps every failure of a route to the error body; only the class of an unexpected exception is ever reported. */
internal fun StatusPagesConfig.apiErrors() {
    exception<ApiError> { call, e -> call.fail(e.code, e.message.orEmpty()) }
    exception<SessionException> { call, e -> call.fail(sessionCode(e), e.message.orEmpty()) }
    exception<PoolFullException> { call, e -> call.fail(ApiErrorCode.POOL_FULL, e.message.orEmpty()) }
    exception<PoolClosedException> { call, e -> call.fail(ApiErrorCode.UNAVAILABLE, e.message.orEmpty()) }
    exception<SerializationException> { call, _ -> call.fail(ApiErrorCode.INVALID_REQUEST, "the request body is not valid for this operation") }
    exception<IllegalArgumentException> { call, e -> call.fail(ApiErrorCode.INVALID_REQUEST, Texts.cut(e.message).orEmpty()) }
    exception<Throwable> { call, e ->
        if (e is CancellationException) throw e
        call.fail(ApiErrorCode.INTERNAL_ERROR, "internal error: ${e::class.simpleName}")
    }
    status(HttpStatusCode.NotFound) { call, _ -> call.fail(ApiErrorCode.NOT_FOUND, "no such operation") }
}

private fun sessionCode(e: SessionException) = when (e) {
    is SessionException.NotFound -> ApiErrorCode.NOT_FOUND
    is SessionException.NotReady -> ApiErrorCode.SESSION_NOT_READY
    is SessionException.Ended -> ApiErrorCode.SESSION_ENDED
}

private suspend fun ApplicationCall.fail(code: ApiErrorCode, message: String) {
    respond(code.status, ErrorBody.of(code, message))
}
