package dev.blockwright.agent.capture

import dev.blockwright.agent.control.ControlFailure
import dev.blockwright.protocol.message.CameraMode
import dev.blockwright.protocol.message.CameraView
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.Screenshot
import dev.blockwright.protocol.message.ScreenshotTaken
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class ScreenshotCaptureTest {
    @TempDir lateinit var dir: Path
    private val frames = FrameCounter()
    private val replies = LinkedBlockingQueue<ControlMessage>()
    private val pool = Executors.newSingleThreadExecutor()
    private lateinit var host: FakeCaptureHost
    private var now = 0L

    @AfterEach
    fun stop() {
        pool.shutdownNow()
    }

    private fun capture(encoder: Executor = Executor { it.run() }, limits: CaptureLimits = CaptureLimits(settleFrames = 1, imageFrames = 1)): ScreenshotCapture {
        host = FakeCaptureHost(dir.resolve("shots")).also { it.resourcesLoaded = true }
        return ScreenshotCapture(host, frames, encoder, limits) { now }
    }

    private fun frame(capture: ScreenshotCapture, rendered: Boolean = capture.active) {
        if (rendered) frames.onRendered()
        capture.onFrameEnd()
    }

    private fun ScreenshotCapture.begin(id: Long = 1) = start(Screenshot(id, 640, 360)) { replies.add(it) }

    @Test
    fun `renders only while a capture is active and then answers with the file`(): Unit {
        val capture = capture()
        assertFalse(capture.active)
        capture.begin()
        assertTrue(capture.active)
        frame(capture)
        assertEquals(listOf("begin:640x360"), host.calls)
        frame(capture)
        assertEquals(listOf("begin:640x360", "readback"), host.calls)
        host.deliver(FakeImage())
        frame(capture, rendered = false)
        assertFalse(capture.active)
        val taken = replies.poll() as ScreenshotTaken
        assertEquals(1, taken.id)
        assertEquals(640, taken.width)
        assertTrue(taken.complete)
        assertEquals("png-bytes".length.toLong(), taken.bytes)
        assertEquals(listOf("begin:640x360", "readback", "end"), host.calls)
        assertTrue(Files.exists(dir.resolve("shots/1.png")))
        assertFalse(Files.exists(dir.resolve("shots/1.part.png")))
    }

    @Test
    fun `the camera is placed again on every frame the image waits`(): Unit {
        val capture = capture(limits = CaptureLimits(settleFrames = 1, imageFrames = 3))
        capture.begin()
        frame(capture)
        frame(capture)
        frame(capture)
        assertEquals(2, host.followed)
        frame(capture)
        assertEquals(listOf("begin:640x360", "readback"), host.calls)
        assertEquals(2, host.followed)
    }

    @Test
    fun `a second request while one runs is busy`(): Unit {
        val capture = capture()
        capture.begin(1)
        val failure = assertThrows(ControlFailure::class.java) { capture.begin(2) }
        assertEquals(ErrorCode.BUSY, failure.code)
        assertTrue(capture.active)
    }

    @Test
    fun `the first capture reloads the resources and renders nothing until they are there`(): Unit {
        val capture = capture()
        host.resourcesLoaded = false
        capture.begin()
        assertEquals(listOf("reload"), host.calls)
        frame(capture)
        assertEquals(listOf("reload"), host.calls)
        assertFalse(capture.active, "a world drawn before the reload ends has no entity renderers")
        host.resourcesLoaded = true
        host.reload.complete(Unit)
        frame(capture)
        assertTrue(capture.active)
        frame(capture)
        assertTrue("begin:640x360" in host.calls)
    }

    @Test
    fun `a failed reload ends the capture with an error`(): Unit {
        val capture = capture()
        host.resourcesLoaded = false
        capture.begin()
        host.reload.completeExceptionally(IllegalStateException("x"))
        frame(capture)
        assertEquals(ErrorCode.INTERNAL_ERROR, (replies.poll() as ErrorMessage).code)
        assertFalse(capture.active)
    }

    @Test
    fun `a reload that never finishes times out`(): Unit {
        val capture = capture()
        host.resourcesLoaded = false
        capture.begin()
        now = CaptureLimits().meshingDeadlineMillis
        frame(capture)
        assertEquals(ErrorCode.INTERNAL_ERROR, (replies.poll() as ErrorMessage).code)
        assertFalse(capture.active)
    }

    @Test
    fun `an unmeshed world is captured after 300 frames and flagged incomplete`(): Unit {
        val capture = capture()
        host.sectionsReadyAfter = Int.MAX_VALUE - 1
        capture.begin()
        repeat(299) { frame(capture) }
        assertTrue(host.calls.isEmpty())
        frame(capture)
        assertEquals(listOf("begin:640x360"), host.calls)
        frame(capture)
        host.deliver(FakeImage())
        frame(capture)
        val taken = replies.poll() as ScreenshotTaken
        assertFalse(taken.complete)
        assertEquals(302, taken.frames)
    }

    @Test
    fun `an empty mesh queue counts only once it stayed empty over several frames`(): Unit {
        val capture = capture(limits = CaptureLimits(settleFrames = 3))
        capture.begin()
        repeat(2) { frame(capture) }
        host.overlayShown = true
        frame(capture)
        host.overlayShown = false
        repeat(2) { frame(capture) }
        assertTrue(host.calls.isEmpty())
        frame(capture)
        assertEquals(listOf("begin:640x360"), host.calls)
    }

    @Test
    fun `a loading overlay over a meshed world is waited out`(): Unit {
        val capture = capture()
        host.overlayShown = true
        capture.begin()
        repeat(5) { frame(capture) }
        assertTrue(host.calls.isEmpty())
        host.overlayShown = false
        frame(capture)
        assertEquals(listOf("begin:640x360"), host.calls)
    }

    @Test
    fun `an overlay that never leaves ends meshing at its deadline and the capture is incomplete`(): Unit {
        val capture = capture()
        host.overlayShown = true
        capture.begin()
        frame(capture)
        assertTrue(host.calls.isEmpty())
        now = CaptureLimits().meshingDeadlineMillis
        frame(capture)
        assertEquals(listOf("begin:640x360"), host.calls)
        frame(capture)
        host.deliver(FakeImage())
        frame(capture)
        assertFalse((replies.poll() as ScreenshotTaken).complete)
    }

    @Test
    fun `the image is read back only after two ready frames at its size`(): Unit {
        val capture = capture(limits = CaptureLimits(settleFrames = 1))
        capture.begin()
        frame(capture)
        frame(capture)
        assertEquals(listOf("begin:640x360"), host.calls)
        frame(capture)
        assertEquals(listOf("begin:640x360", "readback"), host.calls)
    }

    @Test
    fun `a section pending at the image size restarts the ready streak`(): Unit {
        val capture = capture(limits = CaptureLimits(settleFrames = 1))
        capture.begin()
        frame(capture)
        frame(capture)
        host.sectionsBlocked = true
        frame(capture)
        host.sectionsBlocked = false
        frame(capture)
        assertEquals(listOf("begin:640x360"), host.calls)
        frame(capture)
        assertEquals(listOf("begin:640x360", "readback"), host.calls)
    }

    @Test
    fun `a world never ready at the image size is read back at frame 300 and flagged incomplete`(): Unit {
        val capture = capture(limits = CaptureLimits(settleFrames = 1))
        capture.begin()
        frame(capture)
        host.sectionsBlocked = true
        repeat(298) { frame(capture) }
        assertEquals(listOf("begin:640x360"), host.calls)
        frame(capture)
        assertEquals(listOf("begin:640x360", "readback"), host.calls)
        host.deliver(FakeImage())
        frame(capture)
        assertFalse((replies.poll() as ScreenshotTaken).complete)
    }

    @Test
    fun `an image size frame that is never rendered fails at the total deadline`(): Unit {
        val capture = capture()
        capture.begin()
        frame(capture)
        now = CaptureLimits().totalTimeoutMillis
        frame(capture, rendered = false)
        assertEquals(ErrorCode.INTERNAL_ERROR, (replies.poll() as ErrorMessage).code)
        assertFalse(capture.active)
    }

    @Test
    fun `a readback past the total deadline answers an error before the api gives up`(): Unit {
        val capture = capture()
        capture.begin()
        frame(capture)
        frame(capture)
        now = CaptureLimits().totalTimeoutMillis
        frame(capture, rendered = false)
        assertEquals(ErrorCode.INTERNAL_ERROR, (replies.poll() as ErrorMessage).code)
        assertFalse(capture.active)
    }

    @Test
    fun `an image that arrives after the capture failed is closed and answers nothing`(): Unit {
        val capture = capture()
        capture.begin()
        frame(capture)
        frame(capture)
        now = CaptureLimits().totalTimeoutMillis
        frame(capture, rendered = false)
        assertEquals(ErrorCode.INTERNAL_ERROR, (replies.poll() as ErrorMessage).code)
        val late = FakeImage()
        host.deliver(late)
        assertTrue(late.closed)
        assertNull(replies.poll())
        assertFalse(capture.active)
        capture.begin(2)
        assertTrue(capture.active)
    }

    @Test
    fun `the png is written off the client thread`(): Unit {
        val capture = capture(pool)
        val image = FakeImage()
        capture.begin()
        frame(capture)
        frame(capture)
        host.deliver(image)
        frame(capture, rendered = false)
        assertTrue(replies.poll(5, TimeUnit.SECONDS) is ScreenshotTaken)
        assertNotSame(Thread.currentThread(), image.writer)
        assertTrue(image.closed)
    }

    @Test
    fun `the image is already released when a written screenshot is answered`(): Unit {
        val capture = capture()
        val image = FakeImage()
        var releasedAtReply: Pair<Class<*>, Boolean>? = null
        capture.start(Screenshot(1, 640, 360)) { releasedAtReply = it.javaClass to image.closed }
        frame(capture)
        frame(capture)
        host.deliver(image)
        frame(capture, rendered = false)
        assertEquals(ScreenshotTaken::class.java to true, releasedAtReply)
    }

    @Test
    fun `the image is already released when a failed write is answered`(): Unit {
        val capture = capture()
        Files.createFile(host.directory)
        val image = FakeImage()
        var releasedAtReply: Pair<Class<*>, Boolean>? = null
        capture.start(Screenshot(1, 640, 360)) { releasedAtReply = it.javaClass to image.closed }
        frame(capture)
        frame(capture)
        host.deliver(image)
        frame(capture, rendered = false)
        assertEquals(ErrorMessage::class.java to true, releasedAtReply)
    }

    @Test
    fun `the client is restored the moment the copy is in hand, before encoding ends`(): Unit {
        val capture = capture(pool)
        val gate = CountDownLatch(1)
        capture.begin()
        frame(capture)
        frame(capture)
        host.deliver(FakeImage(gate = gate))
        frame(capture, rendered = false)
        assertFalse(capture.active)
        assertEquals("end", host.calls.last())
        assertTrue(replies.isEmpty())
        gate.countDown()
        assertTrue(replies.poll(5, TimeUnit.SECONDS) is ScreenshotTaken)
    }

    @Test
    fun `leaving the world aborts with not_in_world and restores the client`(): Unit {
        val capture = capture()
        capture.begin()
        frame(capture)
        capture.tick(inWorld = false)
        assertEquals(ErrorCode.NOT_IN_WORLD, (replies.poll() as ErrorMessage).code)
        assertFalse(capture.active)
        assertEquals("end", host.calls.last())
        frame(capture, rendered = false)
        assertTrue(replies.isEmpty())
    }

    @Test
    fun `leaving the world during the encode deletes the temp file and replies once`(): Unit {
        val capture = capture(pool)
        val gate = CountDownLatch(1)
        val image = FakeImage(gate = gate)
        var releasedAtReply: Boolean? = null
        capture.start(Screenshot(1, 640, 360)) {
            releasedAtReply = image.closed
            replies.add(it)
        }
        frame(capture)
        frame(capture)
        host.deliver(image)
        frame(capture, rendered = false)
        capture.tick(inWorld = false)
        assertTrue(replies.isEmpty())
        gate.countDown()
        assertEquals(ErrorCode.NOT_IN_WORLD, (replies.poll(5, TimeUnit.SECONDS) as ErrorMessage).code)
        assertEquals(true, releasedAtReply)
        pool.shutdown()
        assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS))
        assertTrue(replies.isEmpty())
        assertFalse(Files.exists(dir.resolve("shots/1.png")))
        assertFalse(Files.exists(dir.resolve("shots/1.part.png")))
    }

    @Test
    fun `an exception while starting the render restores the client and answers an error`(): Unit {
        val capture = capture()
        capture.begin()
        host.beginFailure = IllegalStateException("begin failed")
        frame(capture)
        assertEquals(ErrorCode.INTERNAL_ERROR, (replies.poll() as ErrorMessage).code)
        assertFalse(capture.active)
        assertEquals("end", host.calls.last())
        capture.begin(2)
        assertTrue(capture.active)
    }

    @Test
    fun `a view the client cannot draw is answered with its own error code and restores the client`(): Unit {
        val capture = capture()
        capture.begin()
        host.beginFailure = ControlFailure(ErrorCode.NO_TOOLTIP, "slot 3 shows no item")
        frame(capture)
        assertEquals(ErrorMessage(ErrorCode.NO_TOOLTIP, "slot 3 shows no item", 1), replies.poll())
        assertEquals(listOf("begin:640x360", "end"), host.calls)
        assertFalse(capture.active)
    }

    @Test
    fun `with a camera the frame is taken only after two frames were rendered from it`(): Unit {
        val capture = capture()
        capture.start(Screenshot(1, 640, 360, camera = CameraView(CameraMode.THIRD_PERSON_BACK))) { replies.add(it) }
        frame(capture)
        assertEquals(emptyList<String>(), host.calls)
        frame(capture)
        assertEquals(listOf("begin:640x360"), host.calls)
    }

    @Test
    fun `a camera that cannot be drawn is answered with its own error code and restores the view`(): Unit {
        val capture = capture()
        host.resourcesLoaded = false
        capture.begin()
        host.prepareFailure = ControlFailure(ErrorCode.CAMERA_UNAVAILABLE, "the camera is inside a block")
        host.reload.complete(Unit)
        frame(capture)
        assertEquals(ErrorMessage(ErrorCode.CAMERA_UNAVAILABLE, "the camera is inside a block", 1), replies.poll())
        assertEquals(1, host.restored)
        assertFalse(capture.active)
    }

    @ParameterizedTest
    @ValueSource(strings = ["reload failed", "meshing", "readback failed", "left the world"])
    fun `a capture that ends early restores the view`(end: String): Unit {
        val capture = capture(limits = CaptureLimits(settleFrames = 1, imageFrames = 1, maxReadbackFrames = 3))
        host.resourcesLoaded = end != "reload failed"
        capture.begin()
        endEarly(capture, end)
        assertEquals(1, host.restored)
    }

    private fun endEarly(capture: ScreenshotCapture, end: String) {
        when (end) {
            "reload failed" -> {
                host.reload.completeExceptionally(IllegalStateException("broken pack"))
                frame(capture)
            }
            "meshing" -> {
                host.beginFailure = IllegalStateException("begin failed")
                frame(capture)
            }
            "readback failed" -> {
                frame(capture)
                frame(capture)
                host.failReadback()
                frame(capture)
            }
            else -> capture.tick(inWorld = false)
        }
    }

    @Test
    fun `a failed readback ends the capture with an error`(): Unit {
        val capture = capture()
        capture.begin()
        frame(capture)
        frame(capture)
        host.failReadback()
        frame(capture, rendered = false)
        assertEquals(ErrorCode.INTERNAL_ERROR, (replies.poll() as ErrorMessage).code)
        assertFalse(capture.active)
    }

    @Test
    fun `a readback that never arrives gives up`(): Unit {
        val capture = capture(limits = CaptureLimits(settleFrames = 1, imageFrames = 1, maxReadbackFrames = 3))
        capture.begin()
        frame(capture)
        frame(capture)
        repeat(3) { frame(capture, rendered = false) }
        assertEquals(ErrorCode.INTERNAL_ERROR, (replies.poll() as ErrorMessage).code)
        assertFalse(capture.active)
    }
}
