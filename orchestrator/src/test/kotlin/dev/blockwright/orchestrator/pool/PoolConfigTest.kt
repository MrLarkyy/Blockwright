package dev.blockwright.orchestrator.pool

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.time.Duration.Companion.seconds

class PoolConfigTest {
    @Test
    fun defaultsMatchTheDocumentedLimits() {
        val config = PoolConfig()
        assertEquals(4, config.maxClients)
        assertEquals(180.seconds, config.startTimeout)
        assertEquals(2, config.probeFailures)
    }

    @Test
    fun nonsenseLimitsAreRefused() {
        assertThrows<IllegalArgumentException> { PoolConfig(maxClients = 0) }
        assertThrows<IllegalArgumentException> { PoolConfig(probeFailures = 0) }
        assertThrows<IllegalArgumentException> { PoolConfig(probeInterval = 0.seconds) }
    }
}
