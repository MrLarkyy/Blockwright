package dev.blockwright.agent

import dev.blockwright.protocol.AgentProperties

/**
 * What the agent cuts in this client, from the `blockwright.profile` system property the launcher sets.
 * [LOGIC] runs without display, GPU, audio and render assets; [REFERENCE] is the same agent with every cut off (the
 * parity baseline); [SNAPSHOT] makes the same logic cuts but keeps the real GPU and a hidden window, loads the render
 * assets on the first screenshot and renders only while one is taken; [NONE] (no property) leaves the client untouched.
 */
enum class AgentProfile(val property: String?) {
    LOGIC("logic"),
    REFERENCE("reference"),
    SNAPSHOT("snapshot"),
    NONE(null),
    ;

    /** Sound, particles, skins, Realms and the loading wait on compiled sections: nothing the game logic reads. */
    val cutsNonRender: Boolean get() = this == LOGIC || this == SNAPSHOT

    /** The video driver and the GPU backend are replaced; a snapshot client keeps both to render on demand. */
    val cutsGpu: Boolean get() = this == LOGIC

    companion object {
        const val PROPERTY = AgentProperties.PROFILE

        /** An unknown value fails: a typo must not silently run an unmodified client in a measured profile. */
        fun parse(value: String?): AgentProfile {
            if (value.isNullOrBlank()) return NONE
            return entries.firstOrNull { it.property == value.trim() }
                ?: throw IllegalArgumentException("unknown $PROPERTY '$value', expected logic, reference or snapshot")
        }

        fun current(): AgentProfile = parse(System.getProperty(PROPERTY))
    }
}
