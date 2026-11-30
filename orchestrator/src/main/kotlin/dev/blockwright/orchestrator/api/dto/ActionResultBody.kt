package dev.blockwright.orchestrator.api.dto

import kotlinx.serialization.Serializable

/** The answer of an action the client carried out: `{"result":"done"}`. */
@Serializable
data class ActionResultBody(val result: String) {
    companion object {
        val DONE = ActionResultBody("done")
    }
}
