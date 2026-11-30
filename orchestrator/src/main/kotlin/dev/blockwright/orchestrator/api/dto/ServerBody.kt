package dev.blockwright.orchestrator.api.dto

import kotlinx.serialization.Serializable

@Serializable
data class ServerBody(val host: String, val port: Int)
