package dev.blockwright.orchestrator.api

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ApiConfigTest {
    @Test
    fun defaultsBindLoopbackOnAnyFreePort() {
        val config = ApiConfig()
        assertEquals("127.0.0.1", config.host)
        assertEquals(0, config.port)
        assertEquals(65536, config.maxBodyBytes)
    }

    @Test
    fun aNonLoopbackHostNeedsTheOptIn() {
        assertThrows<IllegalArgumentException> { ApiConfig(host = "0.0.0.0") }
        assertThrows<IllegalArgumentException> { ApiConfig(host = "192.168.1.5") }
        assertEquals("0.0.0.0", ApiConfig(host = "0.0.0.0", allowNonLoopback = true).host)
        assertEquals("localhost", ApiConfig(host = "localhost").host)
    }

    @Test
    fun badPortAndBodyLimitAreRefused() {
        assertThrows<IllegalArgumentException> { ApiConfig(port = 70000) }
        assertThrows<IllegalArgumentException> { ApiConfig(maxBodyBytes = 0) }
    }
}
