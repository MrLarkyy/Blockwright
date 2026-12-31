package dev.blockwright.orchestrator.scenario

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

class TaskStackServerConfigTest {
    @Test
    fun `the task stack server does not throttle clients that join from one address at once`() {
        val entrypoint = generateSequence(Path.of("").toAbsolutePath()) { it.parent }
            .map { it.resolve("docker/server/entrypoint.sh") }
            .first { Files.isRegularFile(it) }
            .readText()
        val bukkit = entrypoint.substringAfter("cat > bukkit.yml <<'BUKKIT'\n").substringBefore("\nBUKKIT")

        val settings = (Load(LoadSettings.builder().build()).loadFromString(bukkit) as Map<*, *>)["settings"] as Map<*, *>

        assertEquals(-1, settings["connection-throttle"])
    }
}
