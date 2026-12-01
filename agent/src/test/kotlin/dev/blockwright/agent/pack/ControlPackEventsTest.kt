package dev.blockwright.agent.pack

import dev.blockwright.protocol.message.PackStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.UUID

class ControlPackEventsTest {
    private val urls = mutableListOf<String>()
    private val reports = object : PackReports {
        override fun packOffered(id: UUID, url: String, hash: String, required: Boolean, prompt: String?) {
            urls += url
        }

        override fun packStatus(id: UUID, status: PackStatus, reason: String?) = Unit

        override fun packRemoved(id: UUID?) = Unit
    }
    private val events = ControlPackEvents { reports }

    private fun reported(url: String): String {
        events.offered(PackOffer(UUID.randomUUID(), url, "", required = true, prompt = null))
        return urls.last()
    }

    @Test
    fun `user and password are removed from the reported url`() {
        assertEquals("https://pack.test/p.zip", reported("https://user:secret@pack.test/p.zip"))
        assertEquals("https://pack.test:8443/p.zip", reported("https://user@pack.test:8443/p.zip"))
    }

    @Test
    fun `an at sign inside the password is removed with the rest of the user info`() {
        assertEquals("https://pack.test/p.zip", reported("https://user:p@ss@pack.test/p.zip"))
    }

    @Test
    fun `the scheme case is kept and still stripped`() {
        assertEquals("HTTPS://pack.test/p.zip", reported("HTTPS://user:secret@pack.test/p.zip"))
    }

    @Test
    fun `an at sign in the path or query is not user info`() {
        assertEquals("https://pack.test/a@b/p.zip", reported("https://pack.test/a@b/p.zip"))
        assertEquals("https://pack.test/p.zip?mail=a@b", reported("https://pack.test/p.zip?mail=a@b"))
        assertEquals("https://pack.test/p.zip#x@y", reported("https://pack.test/p.zip#x@y"))
    }

    @Test
    fun `user info is removed while a query token stays`() {
        assertEquals("https://pack.test/p.zip?token=t@1", reported("https://u:p@pack.test/p.zip?token=t@1"))
    }

    @Test
    fun `without a control link the events are dropped`() {
        ControlPackEvents { null }.offered(PackOffer(UUID.randomUUID(), "https://u:p@pack.test/p.zip", "", required = true, prompt = null))
        assertEquals(emptyList<String>(), urls)
    }
}
