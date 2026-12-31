package dev.blockwright.serverrunner

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipException
import java.util.zip.ZipFile

/**
 * Copies the plugin jars under test into `plugins/`, after checking every one of them: each must carry one of the
 * `descriptors` of the `platform` that will load it.
 */
object PluginInstaller {
    val PAPER_DESCRIPTORS = setOf("plugin.yml", "paper-plugin.yml")
    val VELOCITY_DESCRIPTORS = setOf("velocity-plugin.json")

    /** Checks every plugin without copying anything; [install] runs the same checks. */
    fun check(plugins: List<Path>, descriptors: Set<String> = PAPER_DESCRIPTORS, platform: String = FillProject.PAPER.displayName) {
        plugins.forEach { requirePlugin(it, descriptors, platform) }
        val duplicates = plugins.groupBy { it.fileName.toString().lowercase() }.filterValues { it.size > 1 }.keys
        if (duplicates.isNotEmpty()) throw ServerRunnerException("plugin file names must be unique: ${duplicates.sorted()}")
    }

    fun install(
        plugins: List<Path>,
        runDir: Path,
        descriptors: Set<String> = PAPER_DESCRIPTORS,
        platform: String = FillProject.PAPER.displayName,
    ): List<Path> {
        check(plugins, descriptors, platform)
        val pluginsDir = Files.createDirectories(runDir.resolve("plugins"))
        return plugins.map { Files.copy(it, pluginsDir.resolve(it.fileName.toString())) }
    }

    private fun requirePlugin(plugin: Path, descriptors: Set<String>, platform: String) {
        if (!Files.isRegularFile(plugin)) throw ServerRunnerException("plugin $plugin is not a file")
        if (!plugin.fileName.toString().endsWith(".jar", ignoreCase = true)) throw ServerRunnerException("plugin $plugin is not a .jar")
        val hasDescriptor = try {
            ZipFile(plugin.toFile()).use { zip -> descriptors.any { zip.getEntry(it) != null } }
        } catch (e: ZipException) {
            throw ServerRunnerException("plugin $plugin is not a jar archive", e)
        } catch (e: IOException) {
            throw ServerRunnerException("plugin $plugin cannot be read", e)
        }
        if (!hasDescriptor) {
            throw ServerRunnerException("plugin $plugin is not a $platform plugin: it has no ${descriptors.joinToString(" or ")}")
        }
    }
}
