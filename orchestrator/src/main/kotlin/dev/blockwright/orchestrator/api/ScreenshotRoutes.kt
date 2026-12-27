package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.session.ImageFormat
import dev.blockwright.orchestrator.session.ScreenshotOptions
import dev.blockwright.orchestrator.session.ScreenshotResult
import dev.blockwright.orchestrator.session.SessionService
import dev.blockwright.protocol.message.CameraMode
import dev.blockwright.protocol.message.CameraView
import dev.blockwright.protocol.message.ScreenshotTaken
import dev.blockwright.protocol.message.ScreenshotView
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
private const val CAMERA = "camera"
private val CAMERA_FIELDS = listOf("mode", "x", "y", "z", "relative", "yaw", "pitch", "roll", "fov")

internal fun Route.screenshotRoutes(service: SessionService) {
    get("$SESSION_PATH/screenshot") {
        val options = call.screenshotOptions()
        val format = ImageFormat.parse(call.request.queryParameters["format"])
        when (val result = service.screenshot(call.sessionId(), options, format)) {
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

private fun ApplicationCall.screenshotOptions(): ScreenshotOptions {
    val plain = ScreenshotView()
    val view = ScreenshotView(
        hud = flag("hud") ?: plain.hud,
        tabList = flag("tabList") ?: plain.tabList,
        screen = flag("screen") ?: plain.screen,
        guiScale = whole("guiScale"),
        tooltipSlot = whole("tooltipSlot"),
    )
    return ScreenshotOptions(whole("width"), whole("height"), view, camera())
}

/** `camera[<field>]=...`, the `deepObject` form of the camera object; null when the query names no camera. */
private fun ApplicationCall.camera(): CameraView? {
    val names = request.queryParameters.names().filter { it == CAMERA || it.startsWith("$CAMERA[") }
    if (names.isEmpty()) return null
    val unknown = names - CAMERA_FIELDS.mapTo(mutableSetOf()) { "$CAMERA[$it]" }
    if (unknown.isNotEmpty()) throw ApiError(ApiErrorCode.INVALID_REQUEST, "unknown camera parameter; known are ${CAMERA_FIELDS.joinToString()}")
    val mode = request.queryParameters["$CAMERA[mode]"]
    return CameraView(
        mode = CameraMode.entries.firstOrNull { it.name.lowercase() == mode }
            ?: throw ApiError(ApiErrorCode.INVALID_REQUEST, "camera[mode] must be ${CameraMode.entries.joinToString { it.name.lowercase() }}"),
        x = decimal("$CAMERA[x]"),
        y = decimal("$CAMERA[y]"),
        z = decimal("$CAMERA[z]"),
        relative = flag("$CAMERA[relative]") ?: false,
        yaw = decimal("$CAMERA[yaw]")?.toFloat(),
        pitch = decimal("$CAMERA[pitch]")?.toFloat(),
        roll = decimal("$CAMERA[roll]")?.toFloat(),
        fov = decimal("$CAMERA[fov]")?.toFloat(),
    )
}

private fun ApplicationCall.decimal(name: String): Double? {
    val raw = request.queryParameters[name] ?: return null
    return raw.toDoubleOrNull() ?: throw ApiError(ApiErrorCode.INVALID_REQUEST, "$name must be a number")
}

private fun ApplicationCall.whole(name: String): Int? {
    val raw = request.queryParameters[name] ?: return null
    return raw.toIntOrNull() ?: throw ApiError(ApiErrorCode.INVALID_REQUEST, "$name must be a whole number")
}

private fun ApplicationCall.flag(name: String): Boolean? {
    val raw = request.queryParameters[name] ?: return null
    return raw.toBooleanStrictOrNull() ?: throw ApiError(ApiErrorCode.INVALID_REQUEST, "$name must be true or false")
}
