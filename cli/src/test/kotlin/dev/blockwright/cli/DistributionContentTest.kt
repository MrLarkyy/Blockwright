package dev.blockwright.cli

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import kotlin.streams.asSequence

/** Nothing from Mojang ships: the client is downloaded into the user's cache at runtime, never part of the distribution. */
class DistributionContentTest {
    private val install = Path.of(checkNotNull(System.getProperty("blockwright.install")) { "run through :cli:test" })

    private val jars: List<Path> = Files.walk(install).use { files -> files.asSequence().filter { it.toString().endsWith(".jar") }.toList() }

    @Test
    fun theDistributionHasItsLaunchersAndTheAgent() {
        assertTrue(Files.isRegularFile(install.resolve("bin/blockwright")))
        assertTrue(Files.isRegularFile(install.resolve("bin/blockwright.bat")))
        assertTrue(Files.isRegularFile(install.resolve("agent/blockwright-agent.jar")))
    }

    @Test
    fun noJarHoldsClientClasses() {
        assertTrue(jars.isNotEmpty())
        val offenders = jars.flatMap { jar ->
            ZipFile(jar.toFile()).use { zip ->
                zip.stream().map { it.name }.filter { it.startsWith("net/minecraft/") || it.startsWith("com/mojang/") }.limit(3).toList().map { "${jar.fileName}: $it" }
            }
        }
        assertEquals(emptyList<String>(), offenders)
    }

    @Test
    fun everyKtorJarHasOneVersion() {
        val versions = jars.map { it.fileName.toString() }
            .filter { it.startsWith("ktor-") }
            .groupBy { it.removeSuffix(".jar").substringAfterLast('-') }

        assertEquals(1, versions.size, "Ktor jars per version: $versions")
    }

    @Test
    fun everyThirdPartyJarIsNamedInTheNotices() {
        val named = Regex("""(?m)^Jars: (.*(?:\n {6}.*)*)""").findAll(notices())
            .flatMap { it.groupValues[1].split(',') }
            .map { it.trim() }
            .toSet()
        // The bundled Java runtime carries its own notices in runtime/legal/.
        val ownJars = jars.filterNot { it.startsWith(install.resolve("runtime")) }
        val bundled = ownJars.flatMap { jar ->Files.newInputStream(jar).use { jarNames(jar.fileName.toString(), it) } }
        val ours = setOf("blockwright-agent", "blockwright-launcher", "cli", "launcher", "mcp", "orchestrator", "protocol", "server-runner")

        assertEquals(emptyList<String>(), bundled.distinct().filter { it !in ours && it !in named })
    }

    @Test
    fun theLicenceIsTheRepositoryLicence() {
        val repository = Path.of(checkNotNull(System.getProperty("blockwright.license")))

        assertArrayEquals(Files.readAllBytes(repository), Files.readAllBytes(install.resolve("LICENSE")))
    }

    @Test
    fun everyLicenceTextTheNoticesPointToIsShipped() {
        val referenced = Regex("""licenses/[\w.-]+\.txt""").findAll(notices()).map { it.value }.distinct().toList()

        assertTrue(referenced.isNotEmpty())
        assertEquals(emptyList<String>(), referenced.filterNot { Files.isRegularFile(install.resolve(it)) })
    }

    private fun notices(): String = Files.readString(install.resolve("THIRD-PARTY-NOTICES.txt"))

    /** The jar and every jar nested in it, each without its version. */
    private fun jarNames(fileName: String, content: InputStream): List<String> {
        val names = mutableListOf(fileName.replace(Regex("""(-\d+\.\d.*)?\.jar$"""), ""))
        val zip = ZipInputStream(content)
        generateSequence { zip.nextEntry }
            .filter { it.name.endsWith(".jar") }
            .forEach { names += jarNames(it.name.substringAfterLast('/'), zip.readBytes().inputStream()) }
        return names
    }
}
