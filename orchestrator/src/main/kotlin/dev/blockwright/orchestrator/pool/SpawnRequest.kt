package dev.blockwright.orchestrator.pool

import dev.blockwright.launcher.launch.LaunchProfile
import dev.blockwright.protocol.ResourcePackPolicy

/**
 * What one pooled client does: join [host]:[port] as [username] with [profile]; offline unless [account] names the
 * stored Microsoft account (profile UUID) to sign in with; [resourcePackPolicy] answers every resource pack the server offers.
 */
data class SpawnRequest(
    val host: String,
    val port: Int,
    val username: String,
    val profile: LaunchProfile,
    val account: String? = null,
    val resourcePackPolicy: ResourcePackPolicy = ResourcePackPolicy.ACCEPT,
)
