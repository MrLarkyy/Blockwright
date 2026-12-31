package dev.blockwright.agent.capture

import dev.blockwright.agent.control.ControlFailure
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.Screenshot
import dev.blockwright.protocol.message.ScreenshotTaken
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One screenshot at a time: reload the render assets (the first time), render frames until the world is meshed, render one
 * frame at the requested size, copy it, put the client back, then encode on [encoder]. The client thread drives it through
 * [start], [onFrameEnd] and [tick]; [active] is what makes the profile render at all. Every capture ends, with an image or an
 * error, within [CaptureLimits.totalTimeoutMillis] of [start] plus the encode, so the caller's own timeout never fires first.
 */
class ScreenshotCapture(
    private val host: CaptureHost,
    private val frames: FrameCounter,
    private val encoder: Executor,
    private val limits: CaptureLimits = CaptureLimits(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    /**
     * True from the moment the render assets are loaded until the client is restored; the profile renders frames only then.
     * Not during the first reload: the world would be drawn with the renderers that reload has yet to build.
     */
    @Volatile var active: Boolean = false
        private set

    private var job: Job? = null
    private val encoding: MutableSet<Job> = ConcurrentHashMap.newKeySet()

    /** Throws [ControlFailure] `busy` while another capture runs; [finished] gets the reply once, from any thread. */
    fun start(request: Screenshot, finished: (ControlMessage) -> Unit) {
        if (job != null) throw ControlFailure(ErrorCode.BUSY, "a screenshot is already being taken")
        val started = Job(request, finished, frames.total, nowMillis())
        job = started
        try {
            if (host.resourcesLoaded) {
                startMeshing(started)
            } else {
                started.reload = host.reloadResources()
                started.phase = Phase.RELOADING
            }
        } catch (e: RuntimeException) {
            release(started)
            throw e
        }
    }

    /** End of every client frame, rendered or not. */
    fun onFrameEnd() {
        val current = job ?: return
        try {
            advance(current)
        } catch (e: ControlFailure) {
            fail(current, e.code, e.message.orEmpty())
        } catch (e: RuntimeException) {
            fail(current, ErrorCode.INTERNAL_ERROR, "screenshot failed: ${e.javaClass.simpleName}")
        }
    }

    /** Every client tick: leaving the world ends the capture and drops what is still being encoded. */
    fun tick(inWorld: Boolean) {
        if (inWorld) return
        job?.let { fail(it, ErrorCode.NOT_IN_WORLD, "the client left the world") }
        // answered by the encoder, once it has released the image
        encoding.forEach { it.cancelled.set(true) }
    }

    private fun advance(current: Job) {
        when (current.phase) {
            Phase.RELOADING -> awaitReload(current)
            Phase.MESHING -> mesh(current)
            Phase.RENDERING -> awaitRenderedFrame(current)
            Phase.READBACK -> awaitReadback(current)
        }
    }

    private fun awaitReload(current: Job) {
        val reload = current.reload!!
        when {
            reload.isCompletedExceptionally -> fail(current, ErrorCode.INTERNAL_ERROR, "the resource reload failed")
            reload.isDone -> startMeshing(current)
            nowMillis() >= current.startedAt + limits.meshingDeadlineMillis -> fail(current, ErrorCode.INTERNAL_ERROR, "the resource reload took too long")
        }
    }

    private fun startMeshing(current: Job) {
        active = true
        current.phase = Phase.MESHING
        current.meshingFrom = frames.total
        host.prepare(current.request)
    }

    private fun mesh(current: Job) {
        // what is meshed answers for the camera only once frames were drawn from it
        val seen = current.request.camera == null || frames.total - current.meshingFrom >= CAMERA_FRAMES
        countFrame(current, seen)
        val ready = current.readyFrames >= limits.settleFrames
        if (ready || outOfBound(current)) {
            current.complete = ready
            current.rendering = true
            current.readyFrames = 0
            host.beginRender(current.request)
            current.renderedFrom = frames.total
            current.phase = Phase.RENDERING
        }
    }

    private fun countFrame(current: Job, seen: Boolean) {
        current.meshingFrames++
        current.readyFrames = if (seen && !host.overlayShown && host.sectionsReady()) current.readyFrames + 1 else 0
    }

    private fun outOfBound(current: Job): Boolean =
        current.meshingFrames >= limits.maxMeshingFrames || nowMillis() >= current.startedAt + limits.meshingDeadlineMillis

    private fun awaitRenderedFrame(current: Job) {
        if (frames.total <= current.renderedFrom) {
            if (nowMillis() >= current.startedAt + limits.totalTimeoutMillis) fail(current, ErrorCode.INTERNAL_ERROR, "the frame was never rendered")
            return
        }
        current.renderedFrom = frames.total
        // meshing that already gave up takes the first frame
        if (current.complete) {
            countFrame(current, seen = true)
            if (current.readyFrames < limits.imageFrames) {
                if (!outOfBound(current)) {
                    host.followCamera(current.request)
                    return
                }
                current.complete = false
            }
        }
        current.phase = Phase.READBACK
        host.readback({ if (current.replied.get()) it.close() else current.image = it }, { current.readbackError = it })
    }

    private fun awaitReadback(current: Job) {
        current.readbackFrames++
        val image = current.image
        val error = current.readbackError
        when {
            error != null -> fail(current, ErrorCode.INTERNAL_ERROR, "the frame could not be read back")
            image != null -> {
                current.image = null
                release(current)
                encode(current, image)
            }
            current.readbackFrames >= limits.maxReadbackFrames || nowMillis() >= current.startedAt + limits.totalTimeoutMillis -> fail(current, ErrorCode.INTERNAL_ERROR, "the frame readback took too long")
        }
    }

    private fun encode(current: Job, image: CapturedImage) {
        val request = current.request
        val framesTotal = frames.total
        val framesTaken = framesTotal - current.framesAtStart
        val directory = host.directory
        encoding += current
        try {
            encoder.execute {
                // The reply comes last: whoever receives it may rely on the image being released.
                val outcome = try {
                    PngWriter.write(directory, request.id, image, current.cancelled)
                        ?.let { ScreenshotTaken(request.id, image.width, image.height, it, framesTaken, framesTotal, current.complete) }
                } catch (e: IOException) {
                    ErrorMessage(ErrorCode.INTERNAL_ERROR, "the screenshot could not be written", request.id)
                } catch (e: RuntimeException) {
                    ErrorMessage(ErrorCode.INTERNAL_ERROR, "screenshot failed: ${e.javaClass.simpleName}", request.id)
                } finally {
                    image.close()
                    encoding -= current
                }
                if (current.cancelled.get()) {
                    runCatching { Files.deleteIfExists(directory.resolve("${request.id}.png")) }
                    reply(current, ErrorMessage(ErrorCode.NOT_IN_WORLD, "the client left the world", request.id))
                } else if (outcome != null) {
                    reply(current, outcome)
                }
            }
        } catch (e: RuntimeException) {
            image.close()
            encoding -= current
            reply(current, ErrorMessage(ErrorCode.INTERNAL_ERROR, "the screenshot could not be encoded", request.id))
        }
    }

    private fun fail(current: Job, code: ErrorCode, message: String) {
        release(current)
        current.image?.close()
        current.image = null
        reply(current, ErrorMessage(code, message, current.request.id))
    }

    /** Puts the client back; the capture no longer owns the render loop afterwards. */
    private fun release(current: Job) {
        if (job === current) job = null
        try {
            if (current.rendering) host.endRender()
        } finally {
            current.rendering = false
            try {
                host.restore()
            } finally {
                if (job == null) active = false
            }
        }
    }

    private fun reply(current: Job, message: ControlMessage) {
        if (current.replied.compareAndSet(false, true)) current.finished(message)
    }

    private companion object {
        const val CAMERA_FRAMES = 2
    }

    private enum class Phase { RELOADING, MESHING, RENDERING, READBACK }

    private class Job(val request: Screenshot, val finished: (ControlMessage) -> Unit, val framesAtStart: Long, val startedAt: Long) {
        var phase = Phase.MESHING
        var reload: CompletableFuture<*>? = null
        var meshingFrom = 0L
        var meshingFrames = 0
        var readyFrames = 0
        var readbackFrames = 0
        var complete = true
        var rendering = false
        var renderedFrom = 0L
        var image: CapturedImage? = null
        var readbackError: String? = null
        val cancelled = AtomicBoolean()
        val replied = AtomicBoolean()
    }
}
