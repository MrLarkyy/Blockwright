package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.session.ImageFormat
import dev.blockwright.orchestrator.session.ScreenshotResult
import dev.blockwright.orchestrator.session.SessionService
import dev.blockwright.protocol.message.ScreenshotTaken
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

private const val FRAMES = "Blockwright-Frames"
private const val FRAMES_TOTAL = "Blockwright-Frames-Total"
private const val COMPLETE = "Blockwright-Complete"

internal fun Route.screenshotRoutes(service: SessionService) {
    get("$SESSION_PATH/screenshot") {
        val width = call.whole("width")
        val height = call.whole("height")
        val format = ImageFormat.parse(call.request.queryParameters["format"])
        when (val result = service.screenshot(call.sessionId(), width, height, format)) {
            is ScreenshotResult.Taken -> {
                val image = result.image
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.response.header(FRAMES, image.frames.toString())
                call.response.header(FRAMES_TOTAL, image.framesTotal.toString())
                call.response.header(COMPLETE, image.complete.toString())
                call.respondBytes(image.bytes, ContentType.parse(image.format.contentType))
            }
            is ScreenshotResult.Refused -> {
                result.outcome.expect<ScreenshotTaken>()
                throw ApiError(ApiErrorCode.AGENT_ERROR, "the client answered with an unexpected message")
            }
        }
    }
}

private fun ApplicationCall.whole(name: String): Int? {
    val raw = request.queryParameters[name] ?: return null
    return raw.toIntOrNull() ?: throw ApiError(ApiErrorCode.INVALID_REQUEST, "$name must be a whole number")
}
