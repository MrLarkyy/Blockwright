package dev.blockwright.agent

import dev.blockwright.protocol.AgentProperties

/** Which identity the launcher gave this client, from the `blockwright.identity` system property. */
enum class AgentIdentity(val property: String?) {
    OFFLINE("offline"),
    MICROSOFT("microsoft"),
    UNSET(null),
    ;

    companion object {
        /** An unknown value fails: a typo must not silently leave the skin lookups or the token swap in the wrong state. */
        fun parse(value: String?): AgentIdentity {
            if (value.isNullOrBlank()) return UNSET
            return entries.firstOrNull { it.property == value.trim() }
                ?: throw IllegalArgumentException("unknown ${AgentProperties.IDENTITY} '$value', expected offline or microsoft")
        }

        fun current(): AgentIdentity = parse(System.getProperty(AgentProperties.IDENTITY))
    }
}
