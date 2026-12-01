package dev.blockwright.agent.pack

import dev.blockwright.protocol.ResourcePackPolicy
import dev.blockwright.protocol.message.PackStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID
import java.util.concurrent.Executor

class ResourcePackHandlerTest {
    private val sent = mutableListOf<Pair<UUID, PackStatus>>()
    private val log = mutableListOf<String>()
    private val background = ArrayDeque<Runnable>()
    private val clientThread = ArrayDeque<Runnable>()
    private val downloads = mutableListOf<Triple<String, String?, PackCancel>>()
    private var result: PackDownloadResult = PackDownloadResult.Verified(5)
    private val connection = Any()

    private val events = object : PackEventSink {
        override fun offered(offer: PackOffer) {
            log += "offered ${offer.id} ${offer.url}"
        }

        override fun status(id: UUID, status: PackStatus, reason: String?) {
            log += "status $id ${status.name}${reason?.let { " $it" }.orEmpty()}"
        }

        override fun removed(id: UUID?) {
            log += "removed $id"
        }
    }

    private fun handler(policy: ResourcePackPolicy) = ResourcePackHandler(
        policy = policy,
        downloader = { url, sha1, _, cancel ->
            downloads += Triple(url, sha1, cancel)
            result
        },
        sink = { _, id, status -> sent += id to status },
        events = events,
        limits = PackLimits(),
        background = lazyOf(Executor { background += it }),
        onClientThread = { clientThread += it },
    )

    private fun offer(url: String = "http://pack.test/p.zip", hash: String = SHA1, id: UUID = UUID.randomUUID()) =
        PackOffer(id, url, hash, required = true, prompt = null)

    private fun runBackground() {
        while (background.isNotEmpty()) background.removeFirst().run()
    }

    private fun runClient() {
        while (clientThread.isNotEmpty()) clientThread.removeFirst().run()
    }

    private fun statuses() = sent.map { it.second }

    @Test
    fun `accept sends accepted then downloaded and successfully loaded`() {
        val handler = handler(ResourcePackPolicy.ACCEPT)
        handler.offer(connection, offer())
        assertEquals(listOf(PackStatus.ACCEPTED), statuses())
        runBackground()
        runClient()
        assertEquals(listOf(PackStatus.ACCEPTED, PackStatus.DOWNLOADED, PackStatus.SUCCESSFULLY_LOADED), statuses())
    }

    @Test
    fun `accept reports the reason of a failed download`() {
        result = PackDownloadResult.Failed(PackFailure.HASH_MISMATCH)
        val id = UUID.randomUUID()
        handler(ResourcePackPolicy.ACCEPT).offer(connection, offer(id = id))
        runBackground()
        runClient()
        assertEquals(listOf(PackStatus.ACCEPTED, PackStatus.FAILED_DOWNLOAD), statuses())
        assertTrue("status $id FAILED_DOWNLOAD hash_mismatch" in log)
    }

    @Test
    fun `decline sends declined only`() {
        handler(ResourcePackPolicy.DECLINE).offer(connection, offer())
        runBackground()
        assertEquals(listOf(PackStatus.DECLINED), statuses())
        assertTrue(downloads.isEmpty())
    }

    @Test
    fun `fail_download accepts then fails with the policy reason and makes no request`() {
        val id = UUID.randomUUID()
        handler(ResourcePackPolicy.FAIL_DOWNLOAD).offer(connection, offer(id = id))
        runBackground()
        assertEquals(listOf(PackStatus.ACCEPTED, PackStatus.FAILED_DOWNLOAD), statuses())
        assertTrue("status $id FAILED_DOWNLOAD policy" in log)
        assertTrue(downloads.isEmpty())
    }

    @Test
    fun `timeout accepts and then stays silent`() {
        handler(ResourcePackPolicy.TIMEOUT).offer(connection, offer())
        runBackground()
        runClient()
        assertEquals(listOf(PackStatus.ACCEPTED), statuses())
        assertTrue(downloads.isEmpty())
    }

    @Test
    fun `a url that is not http or https gets invalid_url under every policy`() {
        for (policy in ResourcePackPolicy.entries) {
            sent.clear()
            for (url in listOf("ftp://pack.test/p.zip", "not a url", "file:///etc/passwd", "http://")) {
                handler(policy).offer(Any(), offer(url = url))
            }
            runBackground()
            assertEquals(List(4) { PackStatus.INVALID_URL }, statuses(), policy.name)
        }
        assertTrue(downloads.isEmpty())
    }

    @Test
    fun `pop of one pack during its download cancels it and sends no status`() {
        val handler = handler(ResourcePackPolicy.ACCEPT)
        val id = UUID.randomUUID()
        handler.offer(connection, offer(id = id))
        runBackground()
        handler.pop(connection, id)
        runClient()
        assertEquals(listOf(PackStatus.ACCEPTED), statuses())
        assertTrue(downloads.single().third.cancelled)
        assertEquals("removed $id", log.last())
    }

    @Test
    fun `pop of all cancels every pending pack and reports no id`() {
        val handler = handler(ResourcePackPolicy.ACCEPT)
        repeat(3) { handler.offer(connection, offer()) }
        handler.pop(connection, null)
        runBackground()
        runClient()
        assertEquals(List(3) { PackStatus.ACCEPTED }, statuses())
        assertTrue(downloads.isEmpty())
        assertEquals("removed null", log.last())
    }

    @Test
    fun `a push with a known id replaces the old pack without a status for it`() {
        val handler = handler(ResourcePackPolicy.ACCEPT)
        val id = UUID.randomUUID()
        handler.offer(connection, offer(url = "http://a.test/1.zip", id = id))
        runBackground()
        handler.offer(connection, offer(url = "http://a.test/2.zip", id = id))
        assertTrue(downloads.single().third.cancelled)
        runBackground()
        runClient()
        assertEquals(listOf(PackStatus.ACCEPTED, PackStatus.ACCEPTED, PackStatus.DOWNLOADED, PackStatus.SUCCESSFULLY_LOADED), statuses())
        assertEquals("http://a.test/2.zip", downloads.last().first)
    }

    @Test
    fun `the seventeenth pending pack is accepted and failed with too_many_packs`() {
        val handler = handler(ResourcePackPolicy.ACCEPT)
        repeat(17) { handler.offer(connection, offer()) }
        assertEquals(17, statuses().count { it == PackStatus.ACCEPTED })
        assertEquals(1, statuses().count { it == PackStatus.FAILED_DOWNLOAD })
        assertTrue(log.last().endsWith("FAILED_DOWNLOAD too_many_packs"))
        runBackground()
        runClient()
        assertEquals(16, statuses().count { it == PackStatus.SUCCESSFULLY_LOADED })
    }

    @Test
    fun `results after reset or on a new connection are dropped`() {
        val handler = handler(ResourcePackPolicy.ACCEPT)
        handler.offer(connection, offer())
        runBackground()
        handler.reset()
        runClient()
        handler.offer(connection, offer())
        runBackground()
        handler.offer(Any(), offer(url = "ftp://x.test/p"))
        runClient()
        assertEquals(listOf(PackStatus.ACCEPTED, PackStatus.ACCEPTED, PackStatus.INVALID_URL), statuses())
        assertTrue(downloads.all { it.third.cancelled })
    }

    @Test
    fun `a hash that is not 40 hex digits downloads without a check`() {
        val handler = handler(ResourcePackPolicy.ACCEPT)
        handler.offer(connection, offer(hash = ""))
        handler.offer(connection, offer(hash = "abc"))
        handler.offer(connection, offer(hash = SHA1.uppercase()))
        runBackground()
        assertEquals(listOf(null, null, SHA1.uppercase()), downloads.map { it.second })
    }

    @Test
    fun `the download keeps the url as offered`() {
        handler(ResourcePackPolicy.ACCEPT).offer(connection, offer(url = "https://user:secret@pack.test/p.zip"))
        runBackground()
        assertEquals(listOf("https://user:secret@pack.test/p.zip"), downloads.map { it.first })
        assertTrue(log.first().endsWith("https://user:secret@pack.test/p.zip"), "the sink gets the raw offer; stripping is ControlPackEvents' job")
    }

    @Test
    fun `a downloader that throws fails the pack with io_error`() {
        val throwing = ResourcePackHandler(
            ResourcePackPolicy.ACCEPT,
            { _, _, _, _ -> error("boom") },
            { _, id, status -> sent += id to status },
            events,
            PackLimits(),
            lazyOf(Executor { background += it }),
            { clientThread += it },
        )
        throwing.offer(connection, offer())
        runBackground()
        runClient()
        assertTrue(log.last().endsWith("FAILED_DOWNLOAD io_error"))
    }

    private companion object {
        const val SHA1 = "da39a3ee5e6b4b0d3255bfef95601890afd80709"
    }
}
