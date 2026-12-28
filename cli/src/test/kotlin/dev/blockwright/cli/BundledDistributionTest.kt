package dev.blockwright.cli

import dev.blockwright.launcher.launch.LaunchProfile
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.streams.asSequence

/** The bundled distribution as a user without Java gets it; run by `:cli:bundledTest` against `build/install/blockwright-bundled`. */
@Tag("bundled")
class BundledDistributionTest {
    private val install = Path.of(checkNotNull(System.getProperty("blockwright.install")) { "run through :cli:bundledTest" })
    private val windows = OS.current() == OS.WINDOWS
    private val java = install.resolve(if (windows) "runtime/bin/java.exe" else "runtime/bin/java")

    private class Result(val exit: Int, val out: String, val err: String)

    private fun exec(command: List<String>, env: Map<String, String> = emptyMap(), cleanPath: Boolean = false): Result {
        val builder = ProcessBuilder(command)
        if (cleanPath) {
            builder.environment().keys.removeIf { it.equals("JAVA_HOME", true) || it.equals("JDK_HOME", true) || it.equals("PATH", true) }
            builder.environment()["JAVA_HOME"] = install.resolve("does-not-exist").toString()
        }
        builder.environment().putAll(env)
        val process = builder.redirectInput(ProcessBuilder.Redirect.PIPE).start()
        process.outputStream.close()
        val out = process.inputStream.readAllBytes()
        val err = process.errorStream.readAllBytes()
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "$command did not finish")
        return Result(process.exitValue(), String(out), String(err))
    }

    private fun script(vararg args: String): List<String> =
        if (windows) listOf("cmd", "/c", install.resolve("bin/blockwright.bat").toString(), *args)
        else listOf(install.resolve("bin/blockwright").toString(), *args)

    private fun runtimeModules(): Set<String> =
        exec(listOf(java.toString(), "--list-modules")).out.lines().filter { it.isNotBlank() }.map { it.substringBefore('@') }.toSet()

    @Test
    fun theLayoutHasScriptsRuntimeAgentAndLauncherJar() {
        listOf("bin/blockwright", "bin/blockwright.bat", "agent/blockwright-agent.jar", "lib/blockwright-launcher.jar", "runtime/release")
            .forEach { assertTrue(Files.isRegularFile(install.resolve(it)), "missing $it") }
        assertTrue(Files.isRegularFile(java), "missing $java")
        assertTrue(Files.readString(install.resolve("runtime/release")).contains("JAVA_VERSION=\"25"))
    }

    @Test
    fun theRuntimeKeepsItsLicenceTexts() {
        assertTrue(Files.isRegularFile(install.resolve("runtime/legal/java.base/LICENSE")))
    }

    @Test
    @EnabledOnOs(OS.LINUX, OS.MAC)
    fun theScriptsAndTheRuntimeLauncherAreExecutable() {
        listOf("bin/blockwright", "runtime/bin/java", "runtime/lib/jspawnhelper")
            .forEach { assertTrue(Files.isExecutable(install.resolve(it)), "not executable: $it") }
    }

    @Test
    fun theTarKeepsTheExecutableBitsOnTheLaunchersAndNowhereElse() {
        val modes = TarModes.read(Path.of(checkNotNull(System.getProperty("blockwright.bundleTar"))))
        fun mode(suffix: String) = modes.entries.single { it.key.endsWith("/$suffix") }.value and 0b111_111_111

        val launchers = listOf("bin/blockwright", "runtime/bin/${java.fileName}") + if (windows) emptyList() else listOf("runtime/lib/jspawnhelper")
        launchers.forEach { assertEquals(0b111_101_101, mode(it), "mode of $it") }
        assertEquals(0b110_100_100, mode("lib/blockwright-launcher.jar"))
        assertEquals(0b110_100_100, mode("agent/blockwright-agent.jar"))
        assertEquals(0b110_100_100, mode("runtime/release"))
    }

    @Test
    fun theRuntimeHoldsTheConfiguredModulesAndEveryModuleTheJarsNeed() {
        val modules = runtimeModules()
        val configured = checkNotNull(System.getProperty("blockwright.runtimeModules")).split(',')
        assertEquals(emptyList<String>(), configured.filter { it !in modules }, "configured modules missing from the runtime")

        val jars = Files.list(install.resolve("lib")).use { files -> files.asSequence().filter { it.toString().endsWith(".jar") && !it.fileName.toString().startsWith("blockwright-launcher") }.map { it.toString() }.toList() }
        val jdeps = Path.of(System.getProperty("java.home"), "bin", if (windows) "jdeps.exe" else "jdeps").toString()
        val needed = exec(listOf(jdeps, "--multi-release", "25", "--ignore-missing-deps", "--print-module-deps") + jars).out.trim().split(',').filter { it.isNotBlank() }
        assertEquals(emptyList<String>(), needed.filter { it !in modules }, "modules jdeps reports that the runtime lacks")
    }

    @Test
    fun theScriptsIgnoreJavaHomeAndPathAndReportTheBundledRuntime() {
        val result = exec(script("--version"), cleanPath = true)

        assertEquals(0, result.exit, result.err)
        val reported = Regex("""at (.+)\)""").find(result.out.lines().first())?.groupValues?.get(1)
        assertEquals(install.resolve("runtime").toRealPath(), Path.of(checkNotNull(reported)).toRealPath(), result.out)
    }

    @Test
    fun exitCodesReachTheCaller() {
        assertEquals(2, exec(script("run", "missing.yaml"), cleanPath = true).exit)
        assertEquals(2, exec(script("bogus"), cleanPath = true).exit)
        assertEquals(2, exec(script(), cleanPath = true).exit)
        assertEquals(1, exec(script("serve", "--agent-jar", install.resolve("absent.jar").toString()), cleanPath = true).exit)
    }

    @Test
    fun theRuntimeStartsWithItsSharedArchiveAndTheClientFlags() {
        val flags = LaunchProfile.LOGIC.jvmFlags
        val result = exec(listOf(java.toString()) + flags + listOf("-Xshare:on", "-version"))

        assertEquals(0, result.exit, result.err)
    }

    @Test
    @EnabledOnOs(OS.LINUX, OS.MAC)
    fun serveStopsWithZeroOnSigterm() {
        val process = ProcessBuilder(script("serve")).redirectErrorStream(true).start()
        try {
            val reader = process.inputStream.bufferedReader()
            val seen = StringBuilder()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
            while (!seen.contains("API token for this run")) {
                check(System.nanoTime() < deadline) { "serve printed no token line: $seen" }
                seen.appendLine(checkNotNull(reader.readLine()) { "serve ended early: $seen" })
            }
            process.destroy()
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "serve did not stop on SIGTERM")
            assertEquals(0, process.exitValue(), seen.toString())
        } finally {
            process.descendants().forEach { it.destroyForcibly() }
            process.destroyForcibly()
        }
    }
}
