package dev.blockwright.cli

import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import javax.tools.ToolProvider

/**
 * A Bukkit plugin jar built at test time. It adds the objective `bwsample` when enabled, which only the server console
 * can then score. The Bukkit types are compile-time stubs of our own with just the signatures used; they are never
 * packaged, and the server links the plugin against its real ones.
 */
internal object SamplePlugin {
    private val STUBS = mapOf(
        "org/bukkit/command/CommandSender.java" to
            "package org.bukkit.command; public interface CommandSender {}",
        "org/bukkit/command/ConsoleCommandSender.java" to
            "package org.bukkit.command; public interface ConsoleCommandSender extends CommandSender {}",
        "org/bukkit/Bukkit.java" to """
            package org.bukkit;
            public final class Bukkit {
                public static org.bukkit.command.ConsoleCommandSender getConsoleSender() { return null; }
                public static boolean dispatchCommand(org.bukkit.command.CommandSender sender, String command) { return false; }
            }
        """,
        "org/bukkit/plugin/java/JavaPlugin.java" to
            "package org.bukkit.plugin.java; public abstract class JavaPlugin { public void onEnable() {} }",
    )

    private const val MAIN = "bwsample/SamplePlugin"

    private const val SOURCE = """
        package bwsample;
        import org.bukkit.Bukkit;
        public final class SamplePlugin extends org.bukkit.plugin.java.JavaPlugin {
            @Override
            public void onEnable() {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "scoreboard objectives add bwsample dummy");
            }
        }
    """

    private const val DESCRIPTOR = "name: bwsample\nversion: '1'\nmain: bwsample.SamplePlugin\napi-version: '1.21'\n"

    fun build(directory: Path): Path {
        val sources = (STUBS + ("$MAIN.java" to SOURCE)).map { (name, code) ->
            val file = directory.resolve("src").resolve(name)
            Files.createDirectories(file.parent)
            Files.writeString(file, code).toString()
        }
        val classes = Files.createDirectories(directory.resolve("classes"))
        val compiler = checkNotNull(ToolProvider.getSystemJavaCompiler()) { "the test needs a JDK" }
        check(compiler.run(null, null, null, "-d", classes.toString(), *sources.toTypedArray()) == 0) { "the sample plugin did not compile" }

        val jar = directory.resolve("bwsample.jar")
        JarOutputStream(Files.newOutputStream(jar)).use { out ->
            out.putNextEntry(JarEntry("plugin.yml"))
            out.write(DESCRIPTOR.toByteArray())
            out.putNextEntry(JarEntry("$MAIN.class"))
            Files.copy(classes.resolve("$MAIN.class"), out)
        }
        return jar
    }
}
