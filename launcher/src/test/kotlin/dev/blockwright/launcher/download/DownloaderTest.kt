package dev.blockwright.launcher.download

import dev.blockwright.launcher.FakeTransport
import dev.blockwright.launcher.cache.CacheLayout
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class DownloaderTest {
    @TempDir
    lateinit var dir: Path

    private val transport = FakeTransport()
    private val sleeps = CopyOnWriteArrayList<Duration>()
    private val downloader = Downloader(transport, DownloadPolicy(), sleeps::add)
    private val payload = ByteArray(200_000) { (it * 31 % 251).toByte() }
    private val url = transport.put("https://libraries.minecraft.net/test/lib/1.0/lib-1.0.jar", payload)

    private val target by lazy { dir.resolve("libraries/test/lib-1.0.jar") }
    private val part by lazy { target.resolveSibling("lib-1.0.jar.part") }

    private fun lockOf(file: Path): Path = CacheLayout(dir).lockFile(file)

    private fun spec(uri: URI = url, size: Long? = payload.size.toLong(), sha1: String? = Sha1.of(payload)) =
        DownloadSpec(uri, target, sha1, size, size ?: 1_000_000, lockOf(target))

    private fun assertVerified() {
        assertArrayEquals(payload, Files.readAllBytes(target))
        assertFalse(Files.exists(part))
    }

    @Test
    fun downloadsAndVerifiesAFreshFile() {
        assertEquals(target, downloader.ensure(spec()))
        assertVerified()
        assertEquals(listOf(FakeTransport.Call(url, 0)), transport.calls)
    }

    @Test
    fun validCachedFileMakesNoRequest() {
        downloader.ensure(spec())
        transport.calls.clear()
        transport.offline = true
        downloader.ensure(spec())
        assertEquals(0, transport.calls.size)
        assertVerified()
    }

    @Test
    fun corruptCachedFileIsDownloadedAgain() {
        downloader.ensure(spec())
        val corrupt = payload.copyOf().also { it[1234] = (it[1234] + 1).toByte() }
        Files.write(target, corrupt)
        transport.calls.clear()
        downloader.ensure(spec())
        assertVerified()
        assertEquals(1, transport.calls.size)
    }

    @Test
    fun truncatedCachedFileIsDownloadedAgain() {
        Files.createDirectories(target.parent)
        Files.write(target, payload.copyOf(1000))
        downloader.ensure(spec())
        assertVerified()
    }

    @Test
    fun hashMismatchOnEveryAttemptFailsWithoutLeavingFiles() {
        val wrong = payload.copyOf().also { it[0] = (it[0] + 1).toByte() }
        transport.put(url, wrong)
        val error = assertThrows<DownloadException> { downloader.ensure(spec()) }
        assertTrue(error.message!!.contains(Sha1.of(payload)), error.message)
        assertTrue(error.message!!.contains(Sha1.of(wrong)), error.message)
        assertFalse(Files.exists(target))
        assertFalse(Files.exists(part))
        assertEquals(DownloadPolicy().attempts, transport.calls.size)
    }

    @Test
    fun bodyLargerThanTheExpectedSizeIsAborted() {
        transport.put(url, payload + ByteArray(10))
        val error = assertThrows<DownloadException> { downloader.ensure(spec()) }
        assertTrue(error.message!!.contains("larger"), error.message)
        assertFalse(Files.exists(target))
        assertFalse(Files.exists(part))
        assertEquals(1, transport.calls.size)
    }

    @Test
    fun fileWithoutKnownSizeIsCappedAtMaxBytes() {
        val error = assertThrows<DownloadException> {
            downloader.ensure(DownloadSpec(url, target, null, null, maxBytes = 1000, lockFile = lockOf(target)))
        }
        assertTrue(error.message!!.contains("larger"), error.message)
        assertFalse(Files.exists(target))
    }

    @Test
    fun partFileIsResumedWithARangeRequest() {
        Files.createDirectories(target.parent)
        Files.write(part, payload.copyOf(5000))
        downloader.ensure(spec())
        assertVerified()
        assertEquals(listOf(FakeTransport.Call(url, 5000)), transport.calls)
    }

    @Test
    fun interruptedTransferResumesFromThePartOnTheNextAttempt() {
        var first = true
        transport.handler = { uri, rangeFrom ->
            if (first) {
                first = false
                TransportResponse(200, uri, null, failingAfter(payload, 70_000))
            } else {
                val rest = payload.copyOfRange(rangeFrom.toInt(), payload.size)
                FakeTransport.response(206, uri, rest, "bytes $rangeFrom-${payload.size - 1}/${payload.size}")
            }
        }
        downloader.ensure(spec())
        assertVerified()
        assertEquals(listOf(FakeTransport.Call(url, 0), FakeTransport.Call(url, 70_000)), transport.calls)
    }

    @Test
    fun serverIgnoringRangeRestartsFromZero() {
        Files.createDirectories(target.parent)
        Files.write(part, ByteArray(5000) { 7 })
        transport.honourRange = false
        downloader.ensure(spec())
        assertVerified()
        assertEquals(listOf(FakeTransport.Call(url, 5000)), transport.calls)
    }

    @Test
    fun unsatisfiableRangeDiscardsThePart() {
        Files.createDirectories(target.parent)
        Files.write(part, ByteArray(10))
        transport.handler = { uri, rangeFrom ->
            if (rangeFrom > 0) FakeTransport.response(416, uri, ByteArray(0)) else FakeTransport.response(200, uri, payload)
        }
        downloader.ensure(spec())
        assertVerified()
        assertEquals(listOf(FakeTransport.Call(url, 10), FakeTransport.Call(url, 0)), transport.calls)
    }

    @Test
    fun completePartIsVerifiedWithoutARequest() {
        Files.createDirectories(target.parent)
        Files.write(part, payload)
        downloader.ensure(spec())
        assertVerified()
        assertEquals(0, transport.calls.size)
    }

    @Test
    fun httpAndForeignHostsAreRejectedBeforeAnyRequest() {
        for (bad in listOf(
            "http://libraries.minecraft.net/x.jar",
            "https://evil.example/x.jar",
            "https://evilmojang.com/x.jar",
            "https://user@libraries.minecraft.net/x.jar",
            "file:///etc/passwd",
        )) {
            assertThrows<DownloadException>(bad) { downloader.ensure(spec(URI(bad))) }
        }
        assertEquals(0, transport.calls.size)
        assertFalse(Files.exists(target))
    }

    @Test
    fun redirectToAForeignHostIsRejected() {
        transport.handler = { _, _ -> FakeTransport.response(200, URI("https://evil.example/x.jar"), payload) }
        assertThrows<DownloadException> { downloader.ensure(spec()) }
        assertFalse(Files.exists(target))
        assertEquals(1, transport.calls.size)
    }

    @Test
    fun clientErrorIsFinalAndServerErrorIsRetried() {
        transport.remove(url)
        val notFound = assertThrows<DownloadException> { downloader.ensure(spec()) }
        assertTrue(notFound.message!!.contains("404"), notFound.message)
        assertEquals(1, transport.calls.size)

        transport.calls.clear()
        transport.handler = { uri, _ -> FakeTransport.response(503, uri, ByteArray(0)) }
        assertThrows<DownloadException> { downloader.ensure(spec()) }
        assertEquals(DownloadPolicy().attempts, transport.calls.size)
    }

    @Test
    fun `a failed long asset download keeps its cause within the cut run error without a local path`() {
        val long = URI("https://libraries.minecraft.net/org/lwjgl/lwjgl-freetype/3.4.3/" + "lwjgl-freetype-3.4.3-natives-linux-arm64".repeat(5) + ".jar")
        val deep = target.resolveSibling("home-of-somebody".repeat(8)).resolve("lib.jar")
        transport.offline = true

        val error = assertThrows<DownloadException> { downloader.ensure(DownloadSpec(long, deep, null, null, 10_000, lockOf(deep))) }

        assertTrue(error.message!!.take(256).contains("transfer failed: java.io.IOException: offline"), error.message)
        assertFalse(error.message!!.contains("home-of-somebody"), error.message)
    }

    @Test
    fun `a target that cannot be created is named without its directories`() {
        val blocked = target.resolveSibling("blocked")
        Files.createDirectories(blocked.parent)
        Files.writeString(blocked, "a file where a directory is needed")
        val under = blocked.resolve("lib.jar")

        val error = assertThrows<DownloadException> { downloader.ensure(DownloadSpec(url, under, null, null, 10_000, lockOf(target))) }

        assertTrue(error.message!!.contains("FileAlreadyExistsException: blocked ("), error.message)
        assertFalse(error.message!!.contains(blocked.parent.toString()), error.message)
    }

    @Test
    fun emptyFileIsRequestedAndInstalled() {
        val empty = transport.put("https://piston-meta.mojang.com/empty.json", ByteArray(0))
        downloader.ensure(DownloadSpec(empty, target, Sha1.of(ByteArray(0)), 0, 0, lockOf(target)))
        assertEquals(0L, Files.size(target))
        assertEquals("da39a3ee5e6b4b0d3255bfef95601890afd80709", Sha1.of(target))
        assertEquals(listOf(FakeTransport.Call(empty, 0)), transport.calls)
        assertFalse(Files.exists(part))
    }

    @Test
    fun retriesWaitWithGrowingBoundedDelays() {
        transport.handler = { uri, _ -> FakeTransport.response(503, uri, ByteArray(0)) }
        val policy = DownloadPolicy(attempts = 6, retryDelay = Duration.ofMillis(100), maxRetryDelay = Duration.ofMillis(500))
        assertThrows<DownloadException> { Downloader(transport, policy, sleeps::add).ensure(spec()) }
        assertEquals(listOf(100L, 200L, 400L, 500L, 500L), sleeps.map { it.toMillis() })
        assertEquals(6, transport.calls.size)
    }

    @Test
    fun successfulFirstAttemptNeverWaits() {
        downloader.ensure(spec())
        assertEquals(emptyList<Duration>(), sleeps)
    }

    @Test
    fun fileWithoutHashIsNeverStitchedFromTwoResponses() {
        val revision2 = ByteArray(payload.size) { 9 }
        var first = true
        transport.handler = { uri, rangeFrom ->
            if (first) {
                first = false
                TransportResponse(200, uri, null, failingAfter(payload, 70_000))
            } else if (rangeFrom > 0) {
                FakeTransport.response(206, uri, revision2.copyOfRange(rangeFrom.toInt(), revision2.size), "bytes $rangeFrom-${revision2.size - 1}/${revision2.size}")
            } else {
                FakeTransport.response(200, uri, revision2)
            }
        }
        downloader.ensure(spec(size = null, sha1 = null))
        assertArrayEquals(revision2, Files.readAllBytes(target))
        assertEquals(listOf(FakeTransport.Call(url, 0), FakeTransport.Call(url, 0)), transport.calls)
    }

    @Test
    fun fileWithoutHashIsAlwaysFetchedAndReplacedAtomically() {
        Files.createDirectories(target.parent)
        Files.write(target, "old".toByteArray())
        Files.write(part, "stale".toByteArray())
        downloader.ensure(spec(size = null, sha1 = null))
        assertVerified()
        assertEquals(listOf(FakeTransport.Call(url, 0)), transport.calls)
    }

    @Test
    fun concurrentEnsuresOfOneTargetTransferOnce() {
        transport.latencyMillis = 200
        val threads = 4
        val barrier = CyclicBarrier(threads)
        val pool = Executors.newFixedThreadPool(threads)
        try {
            val results = (1..threads).map {
                pool.submit<Path> {
                    barrier.await()
                    downloader.ensure(spec())
                }
            }
            results.forEach { assertEquals(target, it.get(30, TimeUnit.SECONDS)) }
        } finally {
            pool.shutdownNow()
        }
        assertVerified()
        assertEquals(1, transport.calls.size)
    }

    @Test
    fun ensureAllStopsAtTheFirstFailure() {
        val other = transport.put("https://libraries.minecraft.net/test/other.jar", "other".toByteArray())
        val missing = URI("https://libraries.minecraft.net/test/missing.jar")
        val specs = listOf(
            spec(),
            DownloadSpec(other, dir.resolve("other.jar"), Sha1.of("other".toByteArray()), 5, 5, lockOf(dir.resolve("other.jar"))),
            DownloadSpec(missing, dir.resolve("missing.jar"), "0".repeat(40), 5, 5, lockOf(dir.resolve("missing.jar"))),
        )
        assertThrows<DownloadException> { downloader.ensureAll(specs) }
        assertFalse(Files.exists(dir.resolve("missing.jar")))
    }

    @Test
    fun ensureAllDownloadsEverySpec() {
        val bodies = (1..20).map { "file-$it".toByteArray() }
        val specs = bodies.mapIndexed { i, body ->
            val uri = transport.put("https://libraries.minecraft.net/test/f$i.jar", body)
            DownloadSpec(uri, dir.resolve("f$i.jar"), Sha1.of(body), body.size.toLong(), body.size.toLong(), lockOf(dir.resolve("f$i.jar")))
        }
        Downloader(transport, DownloadPolicy(parallelism = 3)).ensureAll(specs)
        specs.forEachIndexed { i, s -> assertArrayEquals(bodies[i], Files.readAllBytes(s.target)) }
    }

    private fun failingAfter(bytes: ByteArray, limit: Int): InputStream =
        object : InputStream() {
            private val inner = ByteArrayInputStream(bytes, 0, limit)

            override fun read(): Int = inner.read().also { if (it < 0) throw IOException("connection reset") }

            override fun read(b: ByteArray, off: Int, len: Int): Int =
                inner.read(b, off, len).also { if (it < 0) throw IOException("connection reset") }
        }
}
