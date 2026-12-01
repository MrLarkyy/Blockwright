package dev.blockwright.agent.pack

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class HttpPackDownloaderTest {
    private val release = CountDownLatch(1)
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = Executors.newCachedThreadPool { task -> Thread(task).apply { isDaemon = true } }
    }
    private val limits = PackLimits(maxBytes = 1000, connect = Duration.ofSeconds(2), deadline = Duration.ofSeconds(3), stall = Duration.ofMillis(500))
    private val downloader = HttpPackDownloader()
    private val body = ByteArray(600) { it.toByte() }
    private val sha1 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(body))

    init {
        server.start()
    }

    @AfterEach
    fun stop() {
        release.countDown()
        server.stop(0)
        (server.executor as java.util.concurrent.ExecutorService).shutdownNow()
    }

    private fun url(path: String) = "http://127.0.0.1:${server.address.port}$path"

    private fun serve(path: String, handler: (HttpExchange) -> Unit) {
        server.createContext(path) { exchange ->
            try {
                handler(exchange)
            } catch (_: IOException) {
                // the client hung up, which is what the tests provoke
            } finally {
                exchange.close()
            }
        }
    }

    private fun fetch(path: String, hash: String? = sha1, cancel: PackCancel = PackCancel()) = downloader.download(url(path), hash, limits, cancel)

    private fun serveBody(path: String) = serve(path) {
        it.sendResponseHeaders(200, body.size.toLong())
        it.responseBody.write(body)
    }

    @Test
    fun `a pack with the right hash is verified`() {
        serveBody("/ok")
        assertEquals(PackDownloadResult.Verified(600), fetch("/ok"))
    }

    @Test
    fun `the hash compares without regard to case and a missing hash skips the check`() {
        serveBody("/ok")
        assertEquals(PackDownloadResult.Verified(600), fetch("/ok", sha1.uppercase()))
        assertEquals(PackDownloadResult.Verified(600), fetch("/ok", null))
    }

    @Test
    fun `the request carries the given headers and no cookie or authorization`() {
        val seen = java.util.concurrent.atomic.AtomicReference<com.sun.net.httpserver.Headers>()
        serve("/h") {
            seen.set(it.requestHeaders)
            it.sendResponseHeaders(200, body.size.toLong())
            it.responseBody.write(body)
        }
        val headers = PackRequestHeaders.of("bw_pack", java.util.UUID(1, 2), "26.3", "26.3-id", "84.0")
        assertEquals(PackDownloadResult.Verified(600), HttpPackDownloader { headers }.download(url("/h"), sha1, limits, PackCancel()))
        val received = seen.get()
        headers.forEach { (name, value) -> assertEquals(value, received.getFirst(name), name) }
        assertEquals(null, received.getFirst("Authorization"))
        assertEquals(null, received.getFirst("Cookie"))
    }

    @Test
    fun `headers that cannot be built do not stop the download`() {
        serveBody("/ok")
        assertEquals(PackDownloadResult.Verified(600), HttpPackDownloader { error("no client yet") }.download(url("/ok"), sha1, limits, PackCancel()))
    }

    @Test
    fun `a wrong hash is a hash mismatch`() {
        serveBody("/ok")
        assertEquals(PackDownloadResult.Failed(PackFailure.HASH_MISMATCH), fetch("/ok", "0".repeat(40)))
    }

    @Test
    fun `a content length above the limit is refused without waiting for the body`() {
        serve("/big") {
            it.sendResponseHeaders(200, 10_000_000)
            it.responseBody.write(ByteArray(100))
            it.responseBody.flush()
            release.await()
        }
        val started = System.nanoTime()
        assertEquals(PackDownloadResult.Failed(PackFailure.TOO_LARGE), fetch("/big"))
        assertTrue(elapsedMillis(started) < 400, "returned before the stall limit")
    }

    @Test
    fun `a chunked body past the limit is cut`() {
        serve("/chunked") {
            it.sendResponseHeaders(200, 0)
            repeat(100) { _ -> it.responseBody.write(ByteArray(100)) }
        }
        assertEquals(PackDownloadResult.Failed(PackFailure.TOO_LARGE), fetch("/chunked"))
    }

    @Test
    fun `a body that stalls times out near the stall limit`() {
        serve("/stall") {
            it.sendResponseHeaders(200, 1000)
            it.responseBody.write(ByteArray(10))
            it.responseBody.flush()
            release.await()
        }
        val started = System.nanoTime()
        assertEquals(PackDownloadResult.Failed(PackFailure.TIMEOUT), fetch("/stall"))
        assertTrue(elapsedMillis(started) in 400..1500, "took ${elapsedMillis(started)} ms")
    }

    @Test
    fun `a trickle that never stalls still ends at the deadline`() {
        val short = limits.copy(deadline = Duration.ofMillis(900), maxBytes = 1_000_000)
        serve("/trickle") {
            it.sendResponseHeaders(200, 0)
            while (!release.await(50, TimeUnit.MILLISECONDS)) {
                it.responseBody.write(1)
                it.responseBody.flush()
            }
        }
        val started = System.nanoTime()
        assertEquals(PackDownloadResult.Failed(PackFailure.TIMEOUT), downloader.download(url("/trickle"), null, short, PackCancel()))
        assertTrue(elapsedMillis(started) in 800..2000, "took ${elapsedMillis(started)} ms")
    }

    @Test
    fun `an error status is http_ plus the code`() {
        serve("/missing") { it.sendResponseHeaders(404, -1) }
        assertEquals(PackDownloadResult.Failed("http_404"), fetch("/missing"))
    }

    @Test
    fun `a redirect within http is followed`() {
        serveBody("/final")
        serve("/start") {
            it.responseHeaders.add("Location", url("/final"))
            it.sendResponseHeaders(302, -1)
        }
        assertEquals(PackDownloadResult.Verified(600), fetch("/start"))
    }

    @Test
    fun `a redirect that cannot be followed is refused`() {
        serve("/nowhere") { it.sendResponseHeaders(300, -1) }
        assertEquals(PackDownloadResult.Failed(PackFailure.REDIRECT_REFUSED), fetch("/nowhere"))
    }

    @Test
    fun `a redirect loop ends`() {
        serve("/loop") {
            it.responseHeaders.add("Location", url("/loop"))
            it.sendResponseHeaders(302, -1)
        }
        assertEquals(PackDownloadResult.Failed(PackFailure.REDIRECT_REFUSED), fetch("/loop"))
    }

    @Test
    fun `cancel returns at once and closes the connection`() {
        val closed = CountDownLatch(1)
        serve("/hang") {
            it.sendResponseHeaders(200, 100_000_000)
            try {
                while (true) {
                    it.responseBody.write(ByteArray(1000))
                    it.responseBody.flush()
                    Thread.sleep(20)
                }
            } catch (_: IOException) {
                closed.countDown()
            }
        }
        val cancel = PackCancel()
        val limitsWithRoom = limits.copy(maxBytes = 1_000_000_000, deadline = Duration.ofSeconds(30), stall = Duration.ofSeconds(30))
        var result: PackDownloadResult? = null
        val worker = thread { result = downloader.download(url("/hang"), null, limitsWithRoom, cancel) }
        Thread.sleep(300)
        cancel.cancel()
        worker.join(2000)
        assertEquals(PackDownloadResult.Failed(PackFailure.CANCELLED), result)
        assertTrue(closed.await(3, TimeUnit.SECONDS), "the server saw the connection close")
    }

    private fun elapsedMillis(startNanos: Long) = (System.nanoTime() - startNanos) / 1_000_000
}
