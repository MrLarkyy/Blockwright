package dev.blockwright.orchestrator.session

import dev.blockwright.protocol.message.Joined
import dev.blockwright.protocol.message.PackStatus
import dev.blockwright.protocol.message.ResourcePackOffered
import dev.blockwright.protocol.message.ResourcePackRemoved
import dev.blockwright.protocol.message.ResourcePackStatus
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SessionResourcePackEventsTest {
    private val harness = SessionHarness()

    @AfterEach
    fun stop() = harness.close()

    @Test
    fun theThreeLinkEventsBecomeBusEventsWithTheirFields() {
        val running = harness.ready()
        harness.drain()
        running.agent.send(ResourcePackOffered(PACK, "https://example.test/p.zip", "abc", false))
        running.agent.send(ResourcePackStatus(PACK, PackStatus.ACCEPTED))
        running.agent.send(ResourcePackStatus(PACK, PackStatus.FAILED_DOWNLOAD, "too_large"))
        running.agent.send(ResourcePackRemoved(PACK))
        harness.next(ApiEventType.RESOURCE_PACK_REMOVED)

        val events = harness.service.events(running.session.id, 0).filter { it.type.name.startsWith("RESOURCE_PACK") }
        assertEquals(
            listOf(ApiEventType.RESOURCE_PACK_OFFERED, ApiEventType.RESOURCE_PACK_STATUS, ApiEventType.RESOURCE_PACK_STATUS, ApiEventType.RESOURCE_PACK_REMOVED),
            events.map { it.type },
        )
        val (offered, accepted, failed, removed) = events
        assertEquals(PACK, offered.pack)
        assertEquals("https://example.test/p.zip", offered.url)
        assertEquals("abc", offered.hash)
        assertEquals(false, offered.required)
        assertEquals("accepted", accepted.status)
        assertNull(accepted.detail)
        assertEquals("failed_download", failed.status)
        assertEquals("too_large", failed.detail)
        assertEquals(PACK, removed.pack)
    }

    @Test
    fun noPackEventIsPublishedAfterTheSessionEnded() {
        val running = harness.ready()
        harness.service.end(running.session.id)
        harness.drain()
        running.agent.send(ResourcePackOffered(PACK, "https://example.test/p.zip", "", false))
        running.agent.send(Joined("bot_1"))
        Thread.sleep(SETTLE_MS)
        assertEquals(emptyList<ApiEventType>(), harness.drain().map { it.type })
    }

    private companion object {
        const val PACK = "5f3c1f0e-8b0a-4d3e-9a57-0c2f7a6d1b42"
        const val SETTLE_MS = 300L
    }
}
