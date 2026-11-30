package dev.blockwright.cli

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile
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
}
