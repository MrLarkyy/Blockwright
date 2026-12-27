package dev.blockwright.protocol.message

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class ScreenshotViewTest {
    @Test
    fun `the tab list without the hud is refused`() {
        assertThrows<IllegalArgumentException> { ScreenshotView(tabList = true) }
    }

    @Test
    fun `a tooltip without the screen is refused`() {
        assertThrows<IllegalArgumentException> { ScreenshotView(screen = false, tooltipSlot = 0) }
    }

    @Test
    fun `a negative tooltip slot is refused`() {
        assertThrows<IllegalArgumentException> { ScreenshotView(tooltipSlot = -1) }
    }

    @Test
    fun `a gui scale below one is refused`() {
        assertThrows<IllegalArgumentException> { ScreenshotView(guiScale = 0) }
    }

    @ParameterizedTest
    @CsvSource("639, 480, 2", "640, 479, 2", "854, 480, 3")
    fun `a gui scale that leaves less than 320x240 scaled pixels is refused`(width: Int, height: Int, scale: Int) {
        assertThrows<IllegalArgumentException> { Screenshot(1, width, height, ScreenshotView(guiScale = scale)) }
    }

    @ParameterizedTest
    @CsvSource("640, 480, 2", "16, 16, 1")
    fun `a gui scale the image has room for is accepted`(width: Int, height: Int, scale: Int) {
        Screenshot(1, width, height, ScreenshotView(guiScale = scale))
    }
}
