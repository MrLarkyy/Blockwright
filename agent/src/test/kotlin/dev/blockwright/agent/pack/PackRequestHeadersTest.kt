package dev.blockwright.agent.pack

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

class PackRequestHeadersTest {
    @Test
    fun `the headers are the ones vanilla sends`() {
        val uuid = UUID.fromString("123e4567-e89b-12d3-a456-426614174000")
        val headers = PackRequestHeaders.of("bw_pack", uuid, "26.3", "26.3-id", "84.0")
        assertEquals(
            mapOf(
                "X-Minecraft-Username" to "bw_pack",
                "X-Minecraft-UUID" to "123e4567e89b12d3a456426614174000",
                "X-Minecraft-Version" to "26.3",
                "X-Minecraft-Version-ID" to "26.3-id",
                "X-Minecraft-Pack-Format" to "84.0",
                "User-Agent" to "Minecraft Java/26.3",
            ),
            headers,
        )
        assertTrue(headers.keys.none { it.contains("token", ignoreCase = true) || it.equals("Authorization", ignoreCase = true) })
    }
}
