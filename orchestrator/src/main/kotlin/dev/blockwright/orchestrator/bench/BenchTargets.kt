package dev.blockwright.orchestrator.bench

import dev.blockwright.launcher.cache.CacheLayout
import dev.blockwright.launcher.launch.JavaRuntime
import dev.blockwright.launcher.launch.LaunchProfile
import java.nio.file.Files
import java.nio.file.Path

/** Profile name to bench target. A real client profile is one more entry here plus a budgets entry. */
object BenchTargets {
    const val STUB = "stub"
    const val LOGIC = "logic"
    const val SNAPSHOT = "snapshot"
    const val ACCEPT_EULA = "blockwright.acceptEula"
    const val AGENT_JAR = "blockwright.agentJar"
    const val CACHE_DIR = "blockwright.it.cacheDir"
    const val ARTEFACT_DIR = "blockwright.bench.artefactDir"
    const val CLIENT_JAVA_HOME = "blockwright.it.javaHome"

    fun forProfile(
        profile: String,
        properties: (String) -> String? = System::getProperty,
        environment: (String) -> String? = System::getenv,
        osName: String = System.getProperty("os.name"),
    ): BenchTarget? {
        if (unavailableReason(profile, properties, environment, osName) != null) return null
        return when (profile) {
            STUB -> stub()
            LOGIC -> realClient(LOGIC, LaunchProfile.LOGIC, properties)
            SNAPSHOT -> realClient(SNAPSHOT, LaunchProfile.SNAPSHOT, properties)
            else -> null
        }
    }

    /** Why [forProfile] has no target for [profile], or null when it has one. A snapshot client renders, so on Linux it needs a display. */
    fun unavailableReason(
        profile: String,
        properties: (String) -> String? = System::getProperty,
        environment: (String) -> String? = System::getenv,
        osName: String = System.getProperty("os.name"),
    ): String? = when (profile) {
        STUB -> null
        LOGIC, SNAPSHOT -> when {
            properties(ACCEPT_EULA) != "true" -> "the Minecraft EULA is not accepted for this run (-Pblockwright.acceptEula=true)"
            agentJar(properties) == null -> "the agent jar is missing"
            profile == SNAPSHOT && osName.startsWith("Linux", ignoreCase = true) && environment("DISPLAY").isNullOrBlank() ->
                "the snapshot client needs a display and DISPLAY is not set (run under xvfb-run)"
            else -> null
        }
        else -> "no bench target for profile '$profile'"
    }

    /**
     * A real client needs a Paper server, which runs only after the user accepted the Minecraft EULA for this run
     * (`-Pblockwright.acceptEula=true`), and the agent jar the build passes in. Without either the profile is not run.
     */
    private fun realClient(name: String, profile: LaunchProfile, properties: (String) -> String?): BenchTarget? {
        val agent = agentJar(properties) ?: return null
        val cache = properties(CACHE_DIR)?.takeIf { it.isNotBlank() }?.let(Path::of) ?: CacheLayout.defaultRoot()
        val artefacts = properties(ARTEFACT_DIR)?.takeIf { it.isNotBlank() }?.let(Path::of)
        val java = properties(CLIENT_JAVA_HOME)?.takeIf { it.isNotBlank() }?.let { JavaRuntime.executableIn(Path.of(it)) }
        return ClientBenchTarget(name, profile, agent, cache, artefacts, java)
    }

    private fun agentJar(properties: (String) -> String?): Path? =
        properties(AGENT_JAR)?.takeIf { it.isNotBlank() }?.let(Path::of)?.takeIf(Files::isRegularFile)

    private fun stub(): BenchTarget {
        val java = Path.of(System.getProperty("java.home"), "bin", if (isWindows()) "java.exe" else "java")
        return ProcessBenchTarget(
            STUB,
            java,
            System.getProperty("java.class.path"),
            "dev.blockwright.orchestrator.bench.StubClient",
            listOf("--alloc-mib", "32"),
        )
    }

    private fun isWindows() = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
}
