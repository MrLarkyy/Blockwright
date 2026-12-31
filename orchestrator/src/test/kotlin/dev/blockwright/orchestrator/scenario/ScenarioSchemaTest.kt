package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.ApiEvent
import dev.blockwright.orchestrator.session.ApiEventType
import io.github.optimumcode.json.schema.JsonSchema
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import kotlinx.serialization.descriptors.elementDescriptors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test

class ScenarioSchemaTest {
    private val schema = Json.parseToJsonElement(ScenarioSchema.definition).jsonObject
    private val subclasses = ScenarioStep.serializer().descriptor.getElementDescriptor(1).elementDescriptors.toList()
    private val stepProperties = schema.getValue("\$defs").jsonObject.getValue("step").jsonObject.getValue("properties").jsonObject

    @Test
    fun `the schema resource is a valid draft 2020-12 schema`() {
        assertEquals("https://json-schema.org/draft/2020-12/schema", schema.getValue("\$schema").jsonPrimitive.content)
        JsonSchema.fromDefinition(ScenarioSchema.definition)
        JsonSchema.fromDefinition("""{"${'$'}schema": "https://json-schema.org/draft/2020-12/schema", "type": "object"}""")
    }

    @Test
    fun `every sealed step subclass has a schema branch and the other way round`() {
        val kinds = subclasses.map { it.serialName }
        // `client` addresses a step, it is not a kind of one.
        assertEquals(kinds.sorted(), (stepProperties.keys - "client").sorted())
        val named = schema.getValue("\$defs").jsonObject.getValue("step").jsonObject.getValue("propertyNames").jsonObject.getValue("enum").jsonArray
        assertEquals(kinds.sorted(), named.map { it.jsonPrimitive.content }.minus("client").sorted())
    }

    @Test
    fun `each branch lists exactly the fields of its step class`() {
        subclasses.forEach { descriptor ->
            val kind = descriptor.serialName
            val fields = (0 until descriptor.elementsCount).map { descriptor.getElementName(it) }
            val branch = stepProperties.getValue(kind).jsonObject.getValue("properties").jsonObject.keys
            assertEquals(fields.sorted(), branch.sorted(), "fields of $kind")
        }
    }

    @Test
    fun `required fields of each branch have no default in the class`() {
        subclasses.forEach { descriptor ->
            val required = (0 until descriptor.elementsCount).filter { !descriptor.isElementOptional(it) }.map { descriptor.getElementName(it) }
            val declared = stepProperties.getValue(descriptor.serialName).jsonObject["required"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()
            assertEquals(required.sorted(), declared.sorted(), "required fields of ${descriptor.serialName}")
        }
    }

    @Test
    fun `the wait_for event names are the API event types`() {
        val events = stepProperties.getValue("wait_for").jsonObject.getValue("properties").jsonObject.getValue("event").jsonObject.getValue("enum").jsonArray
        val wire = ApiEventType.entries.map { Json.encodeToJsonElement(ApiEventType.serializer(), it).jsonPrimitive.content }
        assertEquals(wire.sorted(), events.map { it.jsonPrimitive.content }.sorted())
    }

    @Test
    fun `the where keys are the string fields of an API event`() {
        val keys = stepProperties.getValue("wait_for").jsonObject.getValue("properties").jsonObject.getValue("where").jsonObject
            .getValue("propertyNames").jsonObject.getValue("enum").jsonArray.map { it.jsonPrimitive.content }
        val strings = ApiEvent.serializer().descriptor.let { descriptor ->
            (0 until descriptor.elementsCount).filter { index ->
                val element = descriptor.getElementDescriptor(index)
                element.kind == kotlinx.serialization.descriptors.PrimitiveKind.STRING
            }.map { descriptor.getElementName(it) }
        }
        assertTrue(keys.all { it in strings }, "where keys $keys not all string fields $strings")
    }

    @Test
    fun `the command expect values are the command statuses`() {
        val expect = stepProperties.getValue("command").jsonObject.getValue("properties").jsonObject.getValue("expect").jsonObject.getValue("enum").jsonArray
        val wire = dev.blockwright.protocol.message.CommandStatus.entries.map {
            Json.encodeToJsonElement(dev.blockwright.protocol.message.CommandStatus.serializer(), it).jsonPrimitive.content
        }
        assertEquals(wire.sorted(), expect.map { it.jsonPrimitive.content }.sorted())
    }

    @Test
    fun `validate reports a path and a message per violation`() {
        val problems = ScenarioSchema.validate(JsonObject(mapOf("scenario" to JsonPrimitive(1), "steps" to JsonArray(emptyList()))))
        assertTrue(problems.any { it.path == "/scenario" }, "$problems")
        assertTrue(problems.any { it.path == "/steps" }, "$problems")
        assertTrue(problems.all { it.message.isNotBlank() })
    }

    private fun parameterPaths(rows: String) = ScenarioSchema.validate(Json.parseToJsonElement("""{"parameters": $rows}"""))
        .map { it.path }.filter { it.startsWith("/parameters") }

    @Test
    fun `parameters without a row are refused`() {
        assertEquals(listOf("/parameters"), parameterPaths("[]").distinct())
    }

    @Test
    fun `parameters with 101 rows are refused`() {
        assertEquals(listOf("/parameters"), parameterPaths(List(101) { """{"a": 1}""" }.toString()).distinct())
    }

    @Test
    fun `a nested parameter value is refused at the value`() {
        assertTrue("/parameters/0/a" in parameterPaths("""[{"a": {"b": 1}}]"""))
    }

    @Test
    fun `a parameter key that is no identifier is refused`() {
        assertTrue(parameterPaths("""[{"a.b": 1}]""").any { it.startsWith("/parameters/0") })
    }

    @Test
    fun `the valid resources validate`() {
        listOf("valid/loading-screen.yaml", "valid/all-steps.yaml", "valid/two-clients.yaml").forEach { name ->
            ScenarioLoader.load(ScenarioSchemaTest::class.java.getResourceAsStream("/scenario/$name")!!.use { it.readBytes() }, ScenarioLoadOptions(server = ScenarioTarget("h", 1), managedServer = true))
        }
    }
}
