package dev.blockwright.agent.capture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class SectionStateTest {
    @ParameterizedTest(name = "{0}")
    @CsvSource(
        "meshed and opaque,                         false, true,  true,  1.0, false",
        "scheduled and still compiling,             false, false, true,  1.0, true",
        "compiled and awaiting its upload,          false, false, true,  0.0, true",
        "dirty with an old mesh,                    true,  true,  true,  1.0, true",
        "dirty with an old mesh at the chunk edge,  true,  true,  false, 1.0, true",
        "dirty with every neighbour chunk,          true,  false, true,  1.0, true",
        "dirty with a neighbour chunk missing,      true,  false, false, 1.0, false",
        "unmeshed with a neighbour chunk missing,   false, false, false, 1.0, false",
        "still fading in,                           false, true,  true,  0.5, true",
    )
    fun `a section is pending only while something of it is still on its way`(
        case: String,
        dirty: Boolean,
        compiled: Boolean,
        neighboursReceived: Boolean,
        visibility: Float,
        pending: Boolean,
    ) {
        assertEquals(pending, SectionState(dirty, compiled, neighboursReceived, visibility).pending, case)
    }
}
