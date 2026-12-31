package dev.blockwright.mcp

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class ToolInputTest {
    private fun parse(tool: String, arguments: JsonObject?) = ToolInput.parse(RealOpenApi.operation(tool), arguments)

    @Test
    fun pathParametersAreUrlEncoded() {
        val input = parse("get_session", buildJsonObject { put("sessionId", "a/b c?d") })
        assertEquals("/v0/sessions/a%2Fb%20c%3Fd", input.path)
        assertNull(input.body)
    }

    @Test
    fun queryArgumentsGoToTheQueryAndNullsAreLeftOut() {
        val input = parse("list_events", buildJsonObject {
            put("sessionId", "s1")
            put("after", 5)
        })
        assertEquals("/v0/sessions/s1/events?after=5", input.target)
        assertEquals("/v0/sessions/s1/events", parse("list_events", buildJsonObject {
            put("sessionId", "s1")
            put("after", JsonNull)
        }).target)
    }

    @Test
    fun commandToolsPostTheirBodyToTheActionPaths() {
        val run = parse("run_command", buildJsonObject {
            put("sessionId", "s1")
            put("command", "gamemode creative")
            put("feedbackTicks", 40)
        })
        assertEquals("/v0/sessions/s1/actions/command", run.path)
        assertEquals("""{"command":"gamemode creative","feedbackTicks":40}""", run.body.toString())
        val suggest = parse("suggest_command", buildJsonObject {
            put("sessionId", "s1")
            put("text", "gamemode ")
        })
        assertEquals("/v0/sessions/s1/actions/suggest", suggest.path)
        assertEquals("""{"text":"gamemode "}""", suggest.body.toString())
    }

    @Test
    fun bodyArgumentsFormTheJsonBodyAndNothingElse() {
        val input = parse("move_to", buildJsonObject {
            put("sessionId", "s1")
            put("x", 1)
            put("y", 64.5)
            put("z", -2)
        })
        assertEquals("/v0/sessions/s1/actions/move-to", input.target)
        assertEquals(buildJsonObject {
            put("x", 1)
            put("y", 64.5)
            put("z", -2)
        }, Json.parseToJsonElement(input.body!!).jsonObject)
    }

    @Test
    fun nestedBodyValuesPassThrough() {
        val server = buildJsonObject {
            put("host", "127.0.0.1")
            put("port", 25565)
        }
        val input = parse("create_session", buildJsonObject { put("server", server) })
        assertEquals(server, Json.parseToJsonElement(input.body!!).jsonObject.getValue("server"))
    }

    @Test
    fun theIdentityObjectPassesThroughToTheBody() {
        val identity = buildJsonObject {
            put("type", "offline")
            put("pool", "bot")
        }
        val input = parse("create_session", buildJsonObject {
            put("server", buildJsonObject {
                put("host", "127.0.0.1")
                put("port", 25565)
            })
            put("identity", identity)
        })
        assertEquals(identity, Json.parseToJsonElement(input.body!!).jsonObject.getValue("identity"))
    }

    @Test
    fun anOperationWithoutABodyHasNone() {
        assertNull(parse("use", buildJsonObject { put("sessionId", "s1") }).body)
    }

    @Test
    fun anUnknownArgumentIsRefused() {
        val failure = assertThrows<InvalidArgumentsException> {
            parse("get_session", buildJsonObject {
                put("sessionId", "s1")
                put("sesionId", "typo")
            })
        }
        assertEquals("unknown arguments: sesionId", failure.message)
    }

    @Test
    fun aMissingOrUnsafePathParameterIsRefused() {
        assertThrows<InvalidArgumentsException> { parse("get_session", null) }
        assertThrows<InvalidArgumentsException> { parse("get_session", buildJsonObject { put("sessionId", "..") }) }
        assertThrows<InvalidArgumentsException> { parse("get_session", buildJsonObject { put("sessionId", "") }) }
        assertThrows<InvalidArgumentsException> { parse("get_session", buildJsonObject { put("sessionId", JsonObject(emptyMap())) }) }
    }

    @Test
    fun theCameraObjectBecomesOneQueryPairPerField() {
        val input = parse("take_screenshot", buildJsonObject {
            put("sessionId", "s1")
            put("camera", buildJsonObject {
                put("mode", "free")
                put("x", 1.5)
                put("y", -2)
                put("roll", JsonNull)
                put("relative", true)
            })
        })
        assertEquals(
            "/v0/sessions/s1/screenshot?camera%5Bmode%5D=free&camera%5Bx%5D=1.5&camera%5By%5D=-2&camera%5Brelative%5D=true",
            input.target,
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            """"free"""",
            """{}""",
            """{"mode":"free","zoom":2}""",
            """{"mode":"free","x":{"n":1}}""",
            """{"mode":"free","x":[1]}""",
        ],
    )
    fun aMalformedCameraIsRefused(camera: String) {
        assertThrows<InvalidArgumentsException> {
            parse("take_screenshot", buildJsonObject {
                put("sessionId", "s1")
                put("camera", Json.parseToJsonElement(camera))
            })
        }
    }

    @Test
    fun aStructuredQueryValueIsRefused() {
        assertThrows<InvalidArgumentsException> {
            parse("list_events", buildJsonObject {
                put("sessionId", "s1")
                put("after", JsonObject(mapOf("n" to JsonPrimitive(1))))
            })
        }
    }
}
