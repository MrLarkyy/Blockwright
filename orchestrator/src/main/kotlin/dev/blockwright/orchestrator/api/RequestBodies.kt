package dev.blockwright.orchestrator.api

import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentLength
import io.ktor.server.request.receiveChannel
import io.ktor.utils.io.readBuffer
import kotlinx.io.readByteArray
import kotlinx.serialization.decodeFromString

/** Decodes the JSON body, reading at most [limit] bytes: a longer body is refused before or while it is read. */
internal suspend inline fun <reified T> ApplicationCall.jsonBody(limit: Int): T {
    val declared = request.contentLength()
    if (declared != null && declared > limit) throw tooLarge(limit)
    val bytes = receiveChannel().readBuffer(limit.toLong() + 1).readByteArray()
    if (bytes.size > limit) throw tooLarge(limit)
    return ApiJson.format.decodeFromString<T>(bytes.decodeToString())
}

@PublishedApi
internal fun tooLarge(limit: Int) = ApiError(ApiErrorCode.PAYLOAD_TOO_LARGE, "the request body may have at most $limit bytes")
