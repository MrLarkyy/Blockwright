package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Asks for the completions of [text] (`suggestCommand`); [expect] names one that must be among them. */
@Serializable
@SerialName("suggest")
data class SuggestStep(val text: String, val expect: SuggestExpect? = null) : ScenarioStep {
    override val kind get() = "suggest"
    override val texts get() = listOf("text" to text) + listOfNotNull(expect?.let { "expect.contains" to it.contains })
}
