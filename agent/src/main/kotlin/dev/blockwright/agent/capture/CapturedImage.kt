package dev.blockwright.agent.capture

import java.nio.file.Path

/** A frame copied out of the GPU; owned by whoever received it, who closes it. May be written from another thread. */
interface CapturedImage : AutoCloseable {
    val width: Int
    val height: Int

    fun writePng(target: Path)
}
