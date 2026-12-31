package dev.blockwright.orchestrator.scenario

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class BatchOptionsTest {
    @Test
    fun `values outside their ranges are refused`() {
        assertThrows(IllegalArgumentException::class.java) { BatchOptions(1024, repeat = 0) }
        assertThrows(IllegalArgumentException::class.java) { BatchOptions(1024, repeat = 1001) }
        assertThrows(IllegalArgumentException::class.java) { BatchOptions(1024, parallel = 17) }
        assertThrows(IllegalArgumentException::class.java) { BatchOptions(1024, maxClients = 0) }
        assertThrows(IllegalArgumentException::class.java) { BatchOptions(1024, maxClients = 17) }
        assertThrows(IllegalArgumentException::class.java) { BatchOptions(0) }
    }
}
