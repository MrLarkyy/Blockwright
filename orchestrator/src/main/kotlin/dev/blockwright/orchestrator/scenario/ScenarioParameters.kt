package dev.blockwright.orchestrator.scenario

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Puts one row of a file's `parameters` in place of the `${param.KEY}` in its string values. */
object ScenarioParameters {
    const val KEY = "parameters"
    const val PREFIX = "param."

    private val token = Regex("""\$\{param\.([^}]*)(\}?)""")

    /** The names of the format itself; a row must not change what a file is or how it is reported. */
    private val untouched = setOf("scenario", "name", KEY)

    /**
     * [document] with [row] filled in; [row] is null for a file without `parameters`, where any `${param.` is a problem.
     * One pass: a value that holds a placeholder stays as written. Map keys are not replaced.
     */
    fun expand(document: JsonObject, row: JsonObject?): JsonObject {
        val expansion = Expansion(row)
        val expanded = document.mapValues { (key, value) ->
            if (key in untouched) value else expansion.element(value, "/${escape(key)}")
        }
        if (expansion.problems.isNotEmpty()) throw ScenarioInvalidException(expansion.problems)
        return JsonObject(expanded)
    }

    private fun escape(key: String) = key.replace("~", "~0").replace("/", "~1")

    private class Expansion(private val row: JsonObject?) {
        val problems = mutableListOf<ScenarioProblem>()

        // A YAML alias can repeat one long string thousands of times, so the replaced text is bounded as a whole.
        private var grown = 0

        fun element(value: JsonElement, path: String): JsonElement = when {
            value is JsonObject -> JsonObject(value.mapValues { (key, child) -> element(child, "$path/${escape(key)}") })
            value is JsonArray -> JsonArray(value.mapIndexed { index, child -> element(child, "$path/$index") })
            value is JsonPrimitive && value.isString -> text(value, path)
            else -> value
        }

        private fun text(value: JsonPrimitive, path: String): JsonElement {
            val text = value.content
            val matches = token.findAll(text).toList()
            if (matches.isEmpty()) return value
            val before = problems.size
            matches.forEach { match -> problem(match)?.let { problems += ScenarioProblem(path, it) } }
            if (problems.size > before) return value
            matches.singleOrNull()?.takeIf { it.value == text }?.let { return row!!.getValue(it.groupValues[1]) }
            val replaced = token.replace(text) { (row!!.getValue(it.groupValues[1]) as JsonPrimitive).content }
            grown += replaced.length
            if (grown > ScenarioLoader.MAX_BYTES) {
                throw ScenarioInvalidException(path, "the filled-in text is larger than ${ScenarioLoader.MAX_BYTES / 1024} KiB")
            }
            return JsonPrimitive(replaced)
        }

        private fun problem(match: MatchResult): String? {
            val name = match.groupValues[1]
            return when {
                match.groupValues[2].isEmpty() -> "unterminated placeholder"
                row == null -> "\${$PREFIX$name} needs `$KEY` in the file"
                name !in row -> "unknown parameter $name, expected one of ${row.keys.joinToString()}"
                else -> null
            }
        }
    }
}
