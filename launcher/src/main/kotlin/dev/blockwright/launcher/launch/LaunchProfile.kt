package dev.blockwright.launcher.launch

/**
 * How the client JVM runs. [LOGIC] is the cheapest correctness profile: the agent cuts window, GPU, audio and render
 * assets, so it needs no display; [REFERENCE] runs the same agent, options and input with every cut off and a real
 * window, as the parity baseline; [SNAPSHOT] cuts what [LOGIC] cuts except the GPU, keeps a hidden real window and
 * renders one frame on demand (a screenshot), so it needs a display. All use the same heap so only the cuts differ.
 */
enum class LaunchProfile(val agentProfile: String, val jvmFlags: List<String>, val needsDisplay: Boolean) {
    LOGIC("logic", DRIVEN_FLAGS, needsDisplay = false),
    REFERENCE("reference", SHARED_FLAGS, needsDisplay = true),
    SNAPSHOT("snapshot", DRIVEN_FLAGS, needsDisplay = true),
}

private val SHARED_FLAGS = listOf(
    "-Xms256m",
    "-Xmx1G",
    "-XX:+UseSerialGC",
    "-XX:+UseCompactObjectHeaders",
    "-XX:-UsePerfData",
    "-Xss1m",
)

// Headless AWT keeps Fabric Loader from opening its error window when a client fails to start.
private val DRIVEN_FLAGS = SHARED_FLAGS + "-Djava.awt.headless=true"
