package dev.blockwright.launcher.manifest

import dev.blockwright.launcher.download.DownloadException
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Files
import java.nio.file.Path

class ManifestJsonTest {
    @TempDir lateinit var dir: Path

    /** [hex] is the file's content: `{` for broken JSON, a lone 0xFF for bytes that are not UTF-8. */
    @ParameterizedTest
    @CsvSource("7b, malformed JSON in 26.3.json", "ff, JSON in 26.3.json is not UTF-8")
    fun `an unreadable version JSON is named without its directories`(hex: String, expected: String) {
        val file = Files.write(dir.resolve("26.3.json"), hex.hexToByteArray())

        val error = assertThrows<DownloadException> { ManifestJson.decode(VersionDetails.serializer(), file) }

        assertTrue(error.message!!.startsWith(expected), error.message)
        assertFalse(dir.toString() in error.message!!, error.message)
    }
}
