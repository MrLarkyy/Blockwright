package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.SessionService
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import org.snakeyaml.engine.v2.exceptions.YamlEngineException

/**
 * Reads a scenario file: bounded, safe YAML, then the schema, then the model, then the checks that need the run's options.
 * It throws [ScenarioInvalidException] before anything is started.
 */
object ScenarioLoader {
    const val MAX_BYTES = 256 * 1024
    const val MAX_ALIASES = 20
    const val MAX_CONSOLE_BYTES = 1334

    private val json = Json { classDiscriminator = "type" }
    private val IMAGE_NAME = Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")
    private val DEVICE_NAME = Regex("con|prn|aux|nul|com[0-9]|lpt[0-9]", RegexOption.IGNORE_CASE)

    fun load(path: Path, options: ScenarioLoadOptions = ScenarioLoadOptions()): Scenario {
        val bytes = try {
            if (!Files.isRegularFile(path)) throw ScenarioInvalidException("/", "${path.fileName} is not a file")
            if (Files.size(path) > MAX_BYTES) throw tooLarge()
            Files.readAllBytes(path)
        } catch (e: java.io.IOException) {
            throw ScenarioInvalidException("/", "cannot read ${path.fileName}: ${e.message}")
        }
        return load(bytes, options)
    }

    fun load(bytes: ByteArray, options: ScenarioLoadOptions = ScenarioLoadOptions()): Scenario {
        if (bytes.size > MAX_BYTES) throw tooLarge()
        val document = YamlJson.convert(parse(decode(bytes)))
        if (document !is JsonObject) throw ScenarioInvalidException("/", "a scenario is a map, found ${kind(document)}")
        val problems = ScenarioSchema.validate(document)
        if (problems.isNotEmpty()) throw ScenarioInvalidException(problems)
        val scenario = try {
            json.decodeFromJsonElement(Scenario.serializer(), withStepTypes(document))
        } catch (e: SerializationException) {
            throw ScenarioInvalidException("/", "does not match the model: ${e.message}")
        }
        val semantic = semanticProblems(scenario, options)
        if (semantic.isNotEmpty()) throw ScenarioInvalidException(semantic)
        return scenario
    }

    private fun tooLarge() = ScenarioInvalidException("/", "larger than ${MAX_BYTES / 1024} KiB")

    private fun decode(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: CharacterCodingException) {
        throw ScenarioInvalidException("/", "not valid UTF-8")
    }

    private fun parse(text: String): Any? {
        val settings = LoadSettings.builder()
            .setAllowDuplicateKeys(false)
            .setAllowRecursiveKeys(false)
            .setMaxAliasesForCollections(MAX_ALIASES)
            .setCodePointLimit(MAX_BYTES)
            .setLabel("scenario")
            .build()
        return try {
            Load(settings).loadFromString(text)
        } catch (e: YamlEngineException) {
            throw ScenarioInvalidException("/", "YAML: ${e.message?.lines()?.filter { it.isNotBlank() }?.joinToString(" ") { it.trim() }?.take(300) ?: e.javaClass.simpleName}")
        } catch (e: StackOverflowError) {
            throw ScenarioInvalidException("/", "YAML nested too deeply")
        }
    }

    private fun withStepTypes(document: JsonObject): JsonObject {
        val steps = document.getValue("steps") as kotlinx.serialization.json.JsonArray
        val typed = steps.map { step ->
            val (kind, body) = step.jsonObject.entries.single()
            JsonObject(body.jsonObject + ("type" to JsonPrimitive(kind)))
        }
        return JsonObject(document + ("steps" to kotlinx.serialization.json.JsonArray(typed)))
    }

    private fun semanticProblems(scenario: Scenario, options: ScenarioLoadOptions): List<ScenarioProblem> {
        val problems = mutableListOf<ScenarioProblem>()
        if (scenario.server == null && options.server == null) {
            problems += ScenarioProblem("/server", "missing: name the server in the file or pass one to the run")
        }
        val imageNames = HashSet<String>()
        scenario.steps.forEachIndexed { index, step ->
            val base = "/steps/$index/${step.kind}"
            if (step.needsServer && !options.managedServer) {
                problems += ScenarioProblem(base, "needs a managed server; start the run with one")
            }
            step.texts.forEach { (field, text) ->
                Placeholders.problems(text).forEach { problems += ScenarioProblem("$base/${field.replace('.', '/')}", it) }
            }
            if (step is ConsoleStep && step.command.toByteArray(Charsets.UTF_8).size > MAX_CONSOLE_BYTES) {
                problems += ScenarioProblem("$base/command", "longer than $MAX_CONSOLE_BYTES bytes in UTF-8")
            }
            if (step is ScreenshotStep) {
                val profile = scenario.client.profile
                if (profile != SessionService.SNAPSHOT_PROFILE) {
                    problems += ScenarioProblem(base, "needs a client with the ${SessionService.SNAPSHOT_PROFILE} profile, found $profile")
                }
                imageNameProblem(step.name, imageNames)?.let { problems += ScenarioProblem("$base/name", it) }
            }
        }
        return problems
    }

    /** The name becomes a file name. [taken] holds the earlier names in lower case: some file systems ignore case. */
    private fun imageNameProblem(name: String, taken: MutableSet<String>): String? = when {
        // The schema's `$` also matches before a final line break.
        !IMAGE_NAME.matches(name) -> "only letters, digits, '_' and '-' make a file name"
        DEVICE_NAME.matches(name) -> "$name is a device name on Windows"
        !taken.add(name.lowercase()) -> "an earlier screenshot is already named $name (case is ignored)"
        else -> null
    }

    private fun kind(element: JsonElement) = element.javaClass.simpleName.removePrefix("Json").lowercase()
}
