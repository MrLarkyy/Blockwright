package dev.blockwright.orchestrator.scenario

import io.github.optimumcode.json.schema.ErrorCollector
import io.github.optimumcode.json.schema.JsonSchema
import io.github.optimumcode.json.schema.ValidationError
import kotlinx.serialization.json.JsonElement

/** The format-v0 JSON Schema (`scenario-v0.schema.json`), loaded once. */
object ScenarioSchema {
    const val RESOURCE = "/scenario/scenario-v0.schema.json"

    val definition: String by lazy {
        checkNotNull(ScenarioSchema::class.java.getResourceAsStream(RESOURCE)) { "missing resource $RESOURCE" }
            .use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private val schema: JsonSchema by lazy { JsonSchema.fromDefinition(definition) }

    /** Every way [document] breaks the schema; empty when it is valid. */
    fun validate(document: JsonElement): List<ScenarioProblem> {
        val problems = mutableListOf<ScenarioProblem>()
        schema.validate(document, ErrorCollector { error: ValidationError -> problems += problem(error) })
        return problems.distinct()
    }

    private fun problem(error: ValidationError) = ScenarioProblem(error.objectPath.toString().removePrefix("#").ifEmpty { "/" }, error.message)
}
