package dev.blockwright.orchestrator.session

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

class ImageEncoderTest {
    @Test
    fun `png passes through unchanged`() {
        val png = Images.png()
        assertSame(png, ImageEncoder.encode(png, ImageFormat.PNG, 32, 24))
    }

    @Test
    fun `webp is a riff webp container`() {
        val webp = ImageEncoder.encode(Images.png(), ImageFormat.WEBP, 32, 24)
        assertEquals("RIFF", String(webp, 0, 4, Charsets.US_ASCII))
        assertEquals("WEBP", String(webp, 8, 4, Charsets.US_ASCII))
    }

    /** A defect that lets AWT start with a display: on Linux without libXtst the transcode dies in its X toolkit. */
    @Test
    fun `a webp transcode leaves awt headless`(@TempDir dir: Path) {
        val png = Files.write(dir.resolve("in.png"), Images.png())
        val java = Path.of(System.getProperty("java.home"), "bin", "java").toString()
        val builder = ProcessBuilder(java, HeadlessTranscodeMain::class.java.name, png.toString())
            .redirectOutput(dir.resolve("out.txt").toFile())
            .redirectError(ProcessBuilder.Redirect.DISCARD)
        builder.environment()["CLASSPATH"] = System.getProperty("java.class.path")
        val child = builder.start()
        try {
            assertTrue(child.waitFor(60, TimeUnit.SECONDS), "the child JVM did not finish")
        } finally {
            child.destroyForcibly()
        }
        assertEquals("true", Files.readString(dir.resolve("out.txt")).trim())
    }

    @Test
    fun `bytes that are not an image are an agent failure`() {
        assertThrows(SessionException.AgentFailed::class.java) { ImageEncoder.encode(byteArrayOf(1, 2, 3), ImageFormat.WEBP, 32, 24) }
    }

    @Test
    fun `a picture of another size than requested is refused before decoding`() {
        assertThrows(SessionException.AgentFailed::class.java) { ImageEncoder.encode(Images.png(32, 24), ImageFormat.WEBP, 64, 24) }
    }

    @Test
    fun `a header announcing more than 3840x2160 is refused without decoding it`() {
        val header = Images.png().copyOf(24)
        header[16] = 0x7F
        val failure = assertThrows(SessionException.AgentFailed::class.java) { ImageEncoder.encode(header, ImageFormat.WEBP, 32, 24) }
        assertEquals("the screenshot is larger than 3840x2160", failure.message)
    }

    @Test
    fun `the format names are png and webp and nothing else`() {
        assertEquals(ImageFormat.PNG, ImageFormat.parse(null))
        assertEquals(ImageFormat.WEBP, ImageFormat.parse("webp"))
        assertThrows(IllegalArgumentException::class.java) { ImageFormat.parse("gif") }
        assertArrayEquals(arrayOf("image/png", "image/webp"), ImageFormat.entries.map { it.contentType }.toTypedArray())
    }
}

/** Our own synthetic pictures; nothing from the game. */
object Images {
    fun png(width: Int = 32, height: Int = 24): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until width) for (y in 0 until height) image.setRGB(x, y, if ((x / 4 + y / 4) % 2 == 0) 0xC03020 else 0x2060A0)
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }
}
