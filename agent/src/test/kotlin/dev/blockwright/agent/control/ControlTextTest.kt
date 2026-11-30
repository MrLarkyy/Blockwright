package dev.blockwright.agent.control

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ControlTextTest {
    @Test
    fun `short text is unchanged and long text is cut`(): Unit {
        assertEquals("abc", ControlText.cap("abc"))
        assertEquals(ControlText.MAX_CHARS, ControlText.cap("x".repeat(1000)).length)
        assertEquals("ab", ControlText.cap("abcdef", 2))
    }

    @Test
    fun `a surrogate pair is never split`(): Unit {
        val text = "a" + "😀".repeat(5)
        assertEquals("a😀", ControlText.cap(text, 3))
        assertEquals("a", ControlText.cap(text, 2))
    }
}
