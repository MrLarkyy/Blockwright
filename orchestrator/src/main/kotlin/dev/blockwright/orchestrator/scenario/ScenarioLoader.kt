package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.SessionService
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
    private val DEVICE_NAME = Regex("con|prn|aux|nul|com[0-9]|lpt[0-9]", RegexOption.IGNORE_CASE)

    fun load(path: Path, options: ScenarioLoadOptions = ScenarioLoadOptions()): Scenario = load(read(path), options)

    /** The one run a file without `parameters` describes; a file with them is refused. */
    fun load(bytes: ByteArray, options: ScenarioLoadOptions = ScenarioLoadOptions()): Scenario {
        val document = document(bytes)
        if (ScenarioParameters.KEY in document) {
            throw ScenarioInvalidException("/${ScenarioParameters.KEY}", "a file with parameters describes several runs, use loadCases")
        }
        return build(ScenarioParameters.expand(document, null), options)
    }

    fun loadCases(path: Path, options: ScenarioLoadOptions = ScenarioLoadOptions()): List<ScenarioCase> = loadCases(read(path), options)

    /** One case per row of `parameters`, or the single case of a file without them. All rows are checked, or none is returned. */
    fun loadCases(bytes: ByteArray, options: ScenarioLoadOptions = ScenarioLoadOptions()): List<ScenarioCase> {
        val document = document(bytes)
        val parameters = document[ScenarioParameters.KEY]
            ?: return listOf(ScenarioCase(build(ScenarioParameters.expand(document, null), options)))
        return rows(parameters).mapIndexed { index, row ->
            val number = index + 1
            val scenario = try {
                build(JsonObject(ScenarioParameters.expand(document, row) - ScenarioParameters.KEY), options)
            } catch (e: ScenarioInvalidException) {
                throw ScenarioInvalidException(e.problems.map { it.copy(message = "row $number: ${it.message}") })
            }
            ScenarioCase(scenario, number, row.mapValues { it.value.jsonPrimitive })
        }
    }

    private fun rows(parameters: JsonElement): List<JsonObject> {
        // Checked apart from the rest of the file, which only fits the schema once a row is filled in.
        val problems = ScenarioSchema.validate(JsonObject(mapOf(ScenarioParameters.KEY to parameters)))
            .filter { it.path.startsWith("/${ScenarioParameters.KEY}") }
        if (problems.isNotEmpty()) throw ScenarioInvalidException(problems)
        val rows = parameters.jsonArray.map { it.jsonObject }
        val keys = rows.first().keys
        rows.forEachIndexed { index, row ->
            if (row.keys != keys) {
                throw ScenarioInvalidException(
                    "/${ScenarioParameters.KEY}/$index",
                    "row ${index + 1}: needs the same keys as row 1 (${keys.joinToString()}), found ${row.keys.joinToString()}",
                )
            }
        }
        return rows
    }

    private fun read(path: Path): ByteArray = try {
        if (!Files.isRegularFile(path)) throw ScenarioInvalidException("/", "${path.fileName} is not a file")
        if (Files.size(path) > MAX_BYTES) throw tooLarge()
        Files.readAllBytes(path)
    } catch (e: java.io.IOException) {
        throw ScenarioInvalidException("/", "cannot read ${path.fileName}: ${e.message}")
    }

    private fun document(bytes: ByteArray): JsonObject {
        if (bytes.size > MAX_BYTES) throw tooLarge()
        val document = YamlJson.convert(parse(decode(bytes)))
        if (document !is JsonObject) throw ScenarioInvalidException("/", "a scenario is a map, found ${kind(document)}")
        return document
    }

    private fun build(document: JsonObject, options: ScenarioLoadOptions): Scenario {
        val problems = ScenarioSchema.validate(document)
        if (problems.isNotEmpty()) throw ScenarioInvalidException(problems)
        val scenario = try {
            json.decodeFromJsonElement(Scenario.serializer(), withStepTypes(document)).copy(stepClients = stepClients(document))
        } catch (e: SerializationException) {
            throw ScenarioInvalidException("/", "does not match the model: ${e.message}")
        }
        // The model cannot tell a written `client` from the default, so this one is checked on the document.
        val bothForms = if ("client" in document && "clients" in document) {
            listOf(ScenarioProblem("/clients", "use either client or clients, not both"))
        } else {
            emptyList()
        }
        val semantic = bothForms + semanticProblems(scenario, options)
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
        val typed = document.getValue("steps").jsonArray.map { step ->
            val (kind, body) = step.jsonObject.entries.single { it.key != "client" }
            JsonObject(body.jsonObject + ("type" to JsonPrimitive(kind)))
        }
        return JsonObject(document + ("steps" to JsonArray(typed)))
    }

    private fun stepClients(document: JsonObject): Map<Int, String> =
        document.getValue("steps").jsonArray.mapIndexedNotNull { index, step ->
            step.jsonObject["client"]?.let { index to it.jsonPrimitive.content }
        }.toMap()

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
            clientProblem(scenario, index, step)?.let { problems += it }
            step.texts.forEach { (field, text) ->
                Placeholders.problems(text, scenario.clients.keys).forEach { problems += ScenarioProblem("$base/${field.replace('.', '/')}", it) }
            }
            if (step is ConsoleStep && step.command.toByteArray(Charsets.UTF_8).size > MAX_CONSOLE_BYTES) {
                problems += ScenarioProblem("$base/command", "longer than $MAX_CONSOLE_BYTES bytes in UTF-8")
            }
            if (step is ScreenshotStep) {
                val profile = scenario.clientOf(index)?.profile
                if (profile != null && profile != SessionService.SNAPSHOT_PROFILE) {
                    problems += ScenarioProblem(base, "needs a client with the ${SessionService.SNAPSHOT_PROFILE} profile, found $profile")
                }
                imageNameProblem(step.name, imageNames)?.let { problems += ScenarioProblem("$base/name", it) }
            }
        }
        return problems + identityProblems(scenario.clients)
    }

    private fun clientProblem(scenario: Scenario, index: Int, step: ScenarioStep): ScenarioProblem? {
        val client = scenario.stepClients[index]
        val declared = scenario.clients.keys
        return when {
            declared.isEmpty() && client != null -> ScenarioProblem("/steps/$index/client", "the scenario declares no clients")
            declared.isEmpty() && step is SyncStep -> ScenarioProblem("/steps/$index/sync", "needs named clients")
            declared.isEmpty() -> null
            step is SyncStep -> client?.let { ScenarioProblem("/steps/$index/client", "sync is for every client, it names none") }
            client == null -> ScenarioProblem("/steps/$index", "names no client, expected one of ${declared.joinToString()}")
            client !in declared -> ScenarioProblem("/steps/$index/client", "no client $client, expected one of ${declared.joinToString()}")
            else -> null
        }
    }

    /** Two clients with one identity would log each other out. Pool names are told apart by the pool. */
    private fun identityProblems(clients: Map<String, ScenarioClient>): List<ScenarioProblem> {
        val taken = HashMap<String, String>()
        return clients.mapNotNull { (name, client) ->
            val identity = client.identity
            val fixed = identity.name?.let { "name:$it" } ?: identity.account?.let { "account:$it" } ?: return@mapNotNull null
            taken.putIfAbsent(fixed.lowercase(), name)?.let { other ->
                ScenarioProblem("/clients/$name/identity", "the same identity as client $other")
            }
        }
    }

    /** The name becomes a file name. [taken] holds the earlier names in lower case: some file systems ignore case. */
    private fun imageNameProblem(name: String, taken: MutableSet<String>): String? = when {
        DEVICE_NAME.matches(name) -> "$name is a device name on Windows"
        !taken.add(name.lowercase()) -> "an earlier screenshot is already named $name (case is ignored)"
        else -> null
    }

    private fun kind(element: JsonElement) = element.javaClass.simpleName.removePrefix("Json").lowercase()
}
