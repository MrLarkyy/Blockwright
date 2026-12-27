package dev.blockwright.serverrunner

import java.net.URI

/** A PaperMC project on Fill: [id] names its cache directory, [displayName] its messages. */
enum class FillProject(val id: String, val displayName: String, val baseUri: URI) {
    PAPER("paper", "Paper", URI("https://fill.papermc.io/v3/projects/paper/")),
    VELOCITY("velocity", "Velocity", URI("https://fill.papermc.io/v3/projects/velocity/")),
}
