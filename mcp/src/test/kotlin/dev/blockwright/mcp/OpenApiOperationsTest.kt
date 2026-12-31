package dev.blockwright.mcp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class OpenApiOperationsTest {
    private val skipped = setOf("getOpenApi", "streamEvents")

    private fun operationIds(): Set<String> = RealOpenApi.document.getValue("paths").jsonObject.values
        .flatMap { it.jsonObject.values }
        .map { it.jsonObject.getValue("operationId").jsonPrimitive.content }
        .toSet()

    @Test
    fun everyOperationButTheDocumentAndTheStreamIsATool() {
        val expected = (operationIds() - skipped).map(ToolNames::fromOperationId).toSet()
        assertEquals(expected, RealOpenApi.operations.map { it.toolName }.toSet())
        assertEquals(
            setOf(
                "list_clients", "create_session", "list_sessions", "get_session", "end_session", "move_to", "look_at", "use", "attack",
                "send_chat", "run_command", "suggest_command", "get_player_state", "get_loaded_chunks", "get_visible_entities", "get_current_screen", "take_screenshot", "list_events",
            ),
            expected,
        )
    }

    @Test
    fun createSessionInlinesTheServerReference() {
        val schema = RealOpenApi.operation("create_session").inputSchema
        val server = schema.properties!!.getValue("server").jsonObject
        assertEquals(setOf("host", "port"), server.getValue("properties").jsonObject.keys)
        assertFalse("\$ref" in server)
        assertEquals(listOf("server"), schema.required)
        assertEquals(setOf("server", "username", "identity", "profile", "resourcePackPolicy"), schema.properties!!.keys)
        val policy = schema.properties!!.getValue("resourcePackPolicy").jsonObject
        assertEquals(listOf("accept", "decline", "fail_download", "timeout"), policy.getValue("enum").jsonArray.map { it.jsonPrimitive.content })
    }

    @Test
    fun createSessionTakesTheIdentityAsAFlatObjectWithoutExtraFields() {
        val identity = RealOpenApi.operation("create_session").inputSchema.properties!!.getValue("identity").jsonObject
        assertEquals(setOf("type", "name", "pool", "account"), identity.getValue("properties").jsonObject.keys)
        assertEquals(listOf("offline", "microsoft"), identity.getValue("properties").jsonObject.getValue("type").jsonObject.getValue("enum").jsonArray.map { it.jsonPrimitive.content })
        assertEquals("false", identity.getValue("additionalProperties").jsonPrimitive.content)
        assertFalse("\$ref" in identity)
    }

    @Test
    fun pathQueryAndBodyArgumentsAreSortedOut() {
        val move = RealOpenApi.operation("move_to")
        assertEquals(setOf("sessionId"), move.pathParams)
        assertEquals(setOf("x", "y", "z", "tolerance", "timeoutTicks"), move.bodyParams)
        assertEquals("POST", move.method)
        assertTrue(RealOpenApi.operation("get_visible_entities").queryParams == setOf("radius"))
        assertFalse(RealOpenApi.operation("use").hasBody)
        assertEquals(setOf("sessionId", "x", "y", "z"), move.inputSchema.required!!.toSet())
    }

    @Test
    fun theScreenshotCameraIsAnObjectArgumentWithItsFields() {
        val screenshot = RealOpenApi.operation("take_screenshot")
        assertEquals(mapOf("camera" to setOf("mode", "x", "y", "z", "relative", "yaw", "pitch", "roll", "fov")), screenshot.deepObjectParams)
        assertEquals("object", screenshot.inputSchema.properties!!.getValue("camera").jsonObject.getValue("type").jsonPrimitive.content)
    }

    @Test
    fun theCommandToolsTakeTheirArgumentsFromTheApi() {
        val run = RealOpenApi.operation("run_command")
        assertEquals(setOf("sessionId"), run.pathParams)
        assertEquals(setOf("command", "feedbackTicks"), run.bodyParams)
        assertEquals(setOf("sessionId", "command"), run.inputSchema.required!!.toSet())
        val suggest = RealOpenApi.operation("suggest_command")
        assertEquals("POST", suggest.method)
        assertEquals(setOf("text"), suggest.bodyParams)
        assertTrue("text" in suggest.inputSchema.required!!)
    }

    @Test
    fun theToolDescriptionIsTheApisSummary() {
        assertEquals("The pooled clients", RealOpenApi.operation("list_clients").description)
    }

    @Test
    fun anArgumentNamedLikeAPathParameterFailsTheParse() {
        val document = Json.parseToJsonElement(
            """
            {"paths":{"/v0/things/{name}":{"post":{"operationId":"makeThing",
              "parameters":[{"name":"name","in":"path","required":true,"schema":{"type":"string"}}],
              "requestBody":{"content":{"application/json":{"schema":{"type":"object","properties":{"name":{"type":"string"}}}}}},
              "responses":{"200":{"description":"ok"}}}}}}
            """.trimIndent(),
        ).jsonObject
        val failure = assertThrows<IllegalArgumentException> { OpenApiOperations.parse(document) }
        assertTrue("'name'" in failure.message!!)
    }

    @Test
    fun aCircularReferenceFailsTheParse() {
        val document = Json.parseToJsonElement(
            """
            {"paths":{"/v0/a":{"post":{"operationId":"a",
              "requestBody":{"content":{"application/json":{"schema":{"${'$'}ref":"#/components/schemas/A"}}}},
              "responses":{"200":{"description":"ok"}}}}},
             "components":{"schemas":{"A":{"type":"object","properties":{"self":{"${'$'}ref":"#/components/schemas/A"}}}}}}
            """.trimIndent(),
        ).jsonObject
        assertThrows<IllegalArgumentException> { OpenApiOperations.parse(document) }
    }

    @Test
    fun toolNamesAreSnakeCase() {
        assertEquals("get_current_screen", ToolNames.fromOperationId("getCurrentScreen"))
        assertEquals("use", ToolNames.fromOperationId("use"))
    }

    @Test
    fun theSchemaIsAnObjectWithoutRefs() {
        for (operation in RealOpenApi.operations) {
            val text = Json.encodeToString(io.modelcontextprotocol.kotlin.sdk.types.ToolSchema.serializer(), operation.inputSchema)
            assertFalse("\$ref" in text, operation.toolName)
            assertEquals("object", Json.parseToJsonElement(text).jsonObject.getValue("type").jsonPrimitive.content)
        }
    }
}
