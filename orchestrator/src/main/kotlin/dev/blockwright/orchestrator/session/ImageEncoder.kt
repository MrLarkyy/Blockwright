package dev.blockwright.orchestrator.session

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.imageio.IIOImage
import javax.imageio.ImageIO

/** Turns the agent's PNG into the format asked for; PNG passes through unchanged. */
object ImageEncoder {
    private const val WEBP_MIME = "image/webp"

    private const val MAX_WIDTH = 3840
    private const val MAX_HEIGHT = 2160
    private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private const val IHDR_END = 24
    private const val HEADLESS = "java.awt.headless"

    init {
        // Before the first AWT or ImageIO call: with DISPLAY set, AWT on Linux loads its X toolkit, which needs libXtst
        if (System.getProperty(HEADLESS) == null) System.setProperty(HEADLESS, "true")
    }

    /** [width] x [height] is the size that was asked for; a transcode refuses a picture of another size before decoding it. */
    fun encode(png: ByteArray, format: ImageFormat, width: Int, height: Int): ByteArray = when (format) {
        ImageFormat.PNG -> png
        ImageFormat.WEBP -> webp(png, width, height)
    }

    private fun webp(png: ByteArray, width: Int, height: Int): ByteArray {
        checkSize(png, width, height)
        val image = decode(png)
        try {
            val writer = ImageIO.getImageWritersByMIMEType(WEBP_MIME).asSequence().firstOrNull()
                ?: throw SessionException.UnsupportedFormat("this build cannot write webp")
            try {
                val out = ByteArrayOutputStream()
                ImageIO.createImageOutputStream(out).use { stream ->
                    writer.output = stream
                    writer.write(null, IIOImage(image, null, null), null)
                }
                return out.toByteArray()
            } finally {
                writer.dispose()
            }
        } catch (_: UnsatisfiedLinkError) {
            throw SessionException.UnsupportedFormat("the webp codec is not available on this platform")
        } catch (_: NoClassDefFoundError) {
            throw SessionException.UnsupportedFormat("the webp codec is not available on this platform")
        }
    }

    private fun checkSize(png: ByteArray, width: Int, height: Int) {
        if (png.size < IHDR_END || !png.copyOf(PNG_SIGNATURE.size).contentEquals(PNG_SIGNATURE)) {
            throw SessionException.AgentFailed("the screenshot is not a valid image")
        }
        val actualWidth = int(png, 16)
        val actualHeight = int(png, 20)
        if (actualWidth > MAX_WIDTH || actualHeight > MAX_HEIGHT) throw SessionException.AgentFailed("the screenshot is larger than ${MAX_WIDTH}x$MAX_HEIGHT")
        if (actualWidth != width || actualHeight != height) throw SessionException.AgentFailed("the screenshot is not the requested size")
    }

    private fun int(bytes: ByteArray, at: Int): Int =
        ((bytes[at].toInt() and 0xFF) shl 24) or ((bytes[at + 1].toInt() and 0xFF) shl 16) or ((bytes[at + 2].toInt() and 0xFF) shl 8) or (bytes[at + 3].toInt() and 0xFF)

    private fun decode(png: ByteArray): BufferedImage = try {
        ImageIO.read(ByteArrayInputStream(png))
    } catch (_: IOException) {
        null
    } ?: throw SessionException.AgentFailed("the screenshot is not a valid image")
}
