package dev.blockwright.orchestrator.api

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ApiTokenTest {
    @Test
    fun generatedTokensAre32HexAndDiffer() {
        val a = ApiToken.generate().reveal()
        assertTrue(Regex("[0-9a-f]{32}").matches(a))
        assertNotEquals(a, ApiToken.generate().reveal())
    }

    @Test
    fun shortOrOddTokensAreRejected() {
        assertThrows<IllegalArgumentException> { ApiToken.of("a".repeat(31)) }
        assertThrows<IllegalArgumentException> { ApiToken.of("a".repeat(31) + " ") }
        assertThrows<IllegalArgumentException> { ApiToken.of("a".repeat(31) + "é") }
    }

    @Test
    fun matchesOnlyTheSameValue() {
        val value = "A_b-".repeat(8)
        val token = ApiToken.of(value)
        assertTrue(token.matches(value))
        assertFalse(token.matches(value.dropLast(1)))
        assertFalse(token.matches(value + "x"))
        assertFalse(token.matches(""))
    }

    @Test
    fun toStringHidesTheValue() {
        val value = "s".repeat(40)
        assertEquals("ApiToken(***)", ApiToken.of(value).toString())
        assertFalse(ApiConfig(token = ApiToken.of(value)).toString().contains(value))
    }
}
