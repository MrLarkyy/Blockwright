package dev.blockwright.cli

import java.util.Properties

/** What the build recorded about this distribution. */
object BuildInfo {
    private val properties: Properties by lazy {
        val stream = checkNotNull(BuildInfo::class.java.getResourceAsStream("/blockwright-build.properties")) { "blockwright-build.properties is missing" }
        stream.use { Properties().apply { load(it) } }
    }

    /** The client version the bundled agent is built for. */
    val minecraftVersion: String get() = properties.getProperty("minecraftVersion")

    /** This program's own version. */
    val version: String get() = properties.getProperty("version")
}
