package dev.blockwright.agent.capture

import dev.blockwright.protocol.message.Screenshot
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture

class FakeCaptureHost(override val directory: Path) : CaptureHost {
    override var resourcesLoaded = false
    val reload = CompletableFuture<Unit>()
    val calls = mutableListOf<String>()
    var sectionsReadyAfter = 0
    var sectionsBlocked = false
    override var overlayShown = false
    var beginFailure: RuntimeException? = null
    var prepareFailure: RuntimeException? = null
    var prepared = 0
    var restored = 0
    private var sectionChecks = 0
    private var onImage: ((CapturedImage) -> Unit)? = null
    private var onFailure: ((String) -> Unit)? = null

    override fun reloadResources(): CompletableFuture<*> = reload.also { calls += "reload" }

    override fun sectionsReady(): Boolean = ++sectionChecks > sectionsReadyAfter && !sectionsBlocked

    override fun prepare(request: Screenshot) {
        prepared++
        prepareFailure?.let { throw it }
    }

    override fun restore() {
        restored++
    }

    var followed = 0

    override fun followCamera(request: Screenshot) {
        followed++
    }

    override fun beginRender(request: Screenshot) {
        calls += "begin:${request.width}x${request.height}"
        beginFailure?.let { throw it }
    }

    override fun endRender() {
        calls += "end"
    }

    override fun readback(onImage: (CapturedImage) -> Unit, onFailure: (String) -> Unit) {
        calls += "readback"
        this.onImage = onImage
        this.onFailure = onFailure
    }

    fun deliver(image: CapturedImage) = onImage!!(image)

    fun failReadback() = onFailure!!("boom")
}

class FakeImage(override val width: Int = 640, override val height: Int = 360, private val gate: java.util.concurrent.CountDownLatch? = null) : CapturedImage {
    var writer: Thread? = null
    var closed = false

    override fun writePng(target: Path) {
        writer = Thread.currentThread()
        gate?.await()
        Files.writeString(target, "png-bytes")
    }

    override fun close() {
        closed = true
    }
}
