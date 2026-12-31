package dev.blockwright.orchestrator.scenario

import java.nio.file.Files
import java.nio.file.Path

/** The files of `examples/` at the root of the repository. */
internal object ExampleScenarios {
    fun files(): List<Path> {
        val directory = generateSequence(Path.of("").toAbsolutePath()) { it.parent }
            .map { it.resolve("examples") }
            .first { Files.isDirectory(it) }
        return Files.newDirectoryStream(directory, "*.yaml").use { it.sorted() }
    }
}
