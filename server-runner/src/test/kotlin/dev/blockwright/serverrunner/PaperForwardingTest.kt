package dev.blockwright.serverrunner

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Files
import java.nio.file.Path

class PaperForwardingTest {
    @TempDir
    lateinit var runDir: Path

    @ParameterizedTest
    @ValueSource(strings = ["00000000000000000000000000000001", "12e45678901234567890123456789012"])
    fun aSecretThatReadsAsANumberStaysAQuotedString(value: String) {
        val written = PaperForwarding.write(runDir, ForwardingSecret(value))

        assertEquals(runDir.resolve("config").resolve("paper-global.yml"), written)
        assertEquals(
            "proxies:\n  velocity:\n    enabled: true\n    online-mode: false\n    secret: \"$value\"\n",
            Files.readString(written),
        )
    }
}
