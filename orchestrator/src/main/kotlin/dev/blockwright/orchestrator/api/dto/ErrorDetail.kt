package dev.blockwright.orchestrator.api.dto

import kotlinx.serialization.Serializable

@Serializable
data class ErrorDetail(val code: String, val message: String)
