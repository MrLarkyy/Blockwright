package dev.blockwright.orchestrator.session

import java.awt.GraphicsEnvironment
import java.nio.file.Files
import java.nio.file.Path

/** Transcodes the PNG of `args[0]` to WEBP and prints whether AWT runs headless, in a JVM of its own where nothing touched AWT before. */
object HeadlessTranscodeMain {
    @JvmStatic
    fun main(args: Array<String>) {
        ImageEncoder.encode(Files.readAllBytes(Path.of(args[0])), ImageFormat.WEBP, 32, 24)
        println(GraphicsEnvironment.isHeadless())
    }
}
