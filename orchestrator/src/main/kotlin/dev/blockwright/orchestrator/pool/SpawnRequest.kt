package dev.blockwright.orchestrator.pool

import dev.blockwright.launcher.launch.LaunchProfile

/** What one pooled client does: join [host]:[port] as the offline player [username] with [profile]. */
data class SpawnRequest(val host: String, val port: Int, val username: String, val profile: LaunchProfile)
