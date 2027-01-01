package dev.blockwright.cli

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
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
        val offenders = jars.flatMap { clientClasses(it).take(3) }
        assertEquals(emptyList<String>(), offenders)
    }

    @Test
    fun clientClassesInAJarNestedInAJarAreReported(@TempDir dir: Path) {
        val inner = jarOf(mapOf("com/mojang/X.class" to byteArrayOf(), "net/minecraft/Y.class" to byteArrayOf(), "dev/Z.class" to byteArrayOf()))
        val outer = Files.write(dir.resolve("outer.jar"), jarOf(mapOf("META-INF/jars/inner.jar" to inner)))

        assertEquals(
            listOf("outer.jar!META-INF/jars/inner.jar!com/mojang/X.class", "outer.jar!META-INF/jars/inner.jar!net/minecraft/Y.class"),
            clientClasses(outer),
        )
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
        val bundled = ownJars.flatMap(::jarNames)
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
    private fun jarNames(jar: Path): List<String> = walk(jar)
        .filter { it.endsWith(".jar") }
        .map { it.substringAfterLast('!').substringAfterLast('/').replace(Regex("""(-\d+\.\d.*)?\.jar$"""), "") }

    private fun clientClasses(jar: Path): List<String> = walk(jar).filter {
        val entry = it.substringAfterLast('!')
        entry.startsWith("net/minecraft/") || entry.startsWith("com/mojang/")
    }

    /** The jar, then every entry of it and of the jars nested in it, as `outer.jar!path/inner.jar!entry`. */
    private fun walk(jar: Path): List<String> =
        Files.newInputStream(jar).use { walk(jar.fileName.toString(), it).toList() }

    private fun walk(path: String, content: InputStream): Sequence<String> {
        val zip = ZipInputStream(content)
        val entries = generateSequence { zip.nextEntry }.flatMap {
            val entry = "$path!${it.name}"
            if (it.name.endsWith(".jar")) walk(entry, zip.readBytes().inputStream()) else sequenceOf(entry)
        }
        return sequenceOf(path) + entries
    }

    private fun jarOf(entries: Map<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
            }
        }
        return bytes.toByteArray()
    }
}
