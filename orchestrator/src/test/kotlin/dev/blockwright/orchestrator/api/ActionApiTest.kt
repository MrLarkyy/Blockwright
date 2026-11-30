package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.session.ApiEventType
import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.Attack
import dev.blockwright.protocol.message.Chat
import dev.blockwright.protocol.message.Command
import dev.blockwright.protocol.message.CommandResult
import dev.blockwright.protocol.message.CommandStatus
import dev.blockwright.protocol.message.ControlMessage
import dev.blockwright.protocol.message.Done
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.FeedbackLine
import dev.blockwright.protocol.message.LookAt
import dev.blockwright.protocol.message.MoveTo
import dev.blockwright.protocol.message.Suggest
import dev.blockwright.protocol.message.SuggestionEntry
import dev.blockwright.protocol.message.Suggestions
import dev.blockwright.protocol.message.Use
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds

class ActionApiTest {
    private var fixture = ApiFixture()

    @AfterEach
    fun stop() = fixture.close()

    private fun done(request: AgentRequest): ControlMessage = when (request) {
        is Command -> CommandResult(request.id, CommandStatus.OK)
        is Suggest -> Suggestions(request.id, 0, 0, emptyList())
        else -> Done(request.id)
    }

    @Test
    fun eachActionSendsItsFrameAndDoneIs200() {
        fixture.run {
            val running = fixture.harness.ready()
            val path = "/v0/sessions/${running.session.id}/actions"
            val cases = listOf<Triple<String, String?, Class<out AgentRequest>>>(
                Triple("move-to", """{"x":1,"y":64,"z":-2.5,"tolerance":1,"timeoutTicks":40}""", MoveTo::class.java),
                Triple("look-at", """{"x":1,"y":2,"z":3}""", LookAt::class.java),
                Triple("use", null, Use::class.java),
                Triple("attack", null, Attack::class.java),
                Triple("chat", """{"message":"hello"}""", Chat::class.java),
                Triple("command", """{"command":"time set day"}""", Command::class.java),
            )
            for ((name, body, type) in cases) {
                val seen = fixture.answer(running.agent, ::done)
                val response = client.call(HttpMethod.Post, "$path/$name", body)
                assertEquals(HttpStatusCode.OK, response.status, name)
                assertEquals("done", response.bodyAsText().json()["result"].toString().trim('"'), name)
                assertEquals(type, seen.get(WAIT, TimeUnit.SECONDS)::class.java, name)
            }
        }
    }

    @Test
    fun runCommandAnswersTheVerdictAndTheFeedbackAndKeepsResultDone() {
        fixture.run {
            val running = fixture.harness.ready()
            val feedback = listOf(FeedbackLine("Set the time to 1000", "commands.time.set"))
            val seen = fixture.answer(running.agent) { CommandResult(it.id, CommandStatus.OK, feedback) }
            val response = client.call(HttpMethod.Post, "/v0/sessions/${running.session.id}/actions/command", """{"command":"time set day","feedbackTicks":5}""")
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(
                """{"result":"done","status":"ok","feedback":[{"text":"Set the time to 1000","key":"commands.time.set"}]}""",
                response.bodyAsText(),
            )
            assertEquals(5, (seen.get(WAIT, TimeUnit.SECONDS) as Command).feedbackTicks)
        }
    }

    @Test
    fun suggestCommandAnswersTheCompletions() {
        fixture.run {
            val running = fixture.harness.ready()
            val seen = fixture.answer(running.agent) {
                Suggestions(it.id, 9, 0, listOf(SuggestionEntry("creative"), SuggestionEntry("survival", "Survival mode")), truncated = true)
            }
            val response = client.call(HttpMethod.Post, "/v0/sessions/${running.session.id}/actions/suggest", """{"text":"gamemode "}""")
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(
                """{"start":9,"length":0,"suggestions":[{"text":"creative"},{"text":"survival","tooltip":"Survival mode"}],"truncated":true}""",
                response.bodyAsText(),
            )
            assertEquals("gamemode ", (seen.get(WAIT, TimeUnit.SECONDS) as Suggest).text)
        }
    }

    @Test
    fun noAnswerFromTheAgentIs504AgentTimeout() {
        fixture.run {
            val running = fixture.harness.ready()
            fixture.answer(running.agent) { ErrorMessage(ErrorCode.NO_ANSWER, "no suggestions within 100 ticks", it.id) }
            val response = client.call(HttpMethod.Post, "/v0/sessions/${running.session.id}/actions/suggest", """{"text":"gamemode "}""")
            assertEquals(HttpStatusCode.GatewayTimeout, response.status)
            assertTrue("\"agent_timeout\"" in response.bodyAsText())
            assertTrue("no suggestions within 100 ticks" in response.bodyAsText())
        }
    }

    @Test
    fun theFramesCarryTheBodyValues() {
        fixture.run {
            val running = fixture.harness.ready()
            val seen = fixture.answer(running.agent, ::done)
            client.call(HttpMethod.Post, "/v0/sessions/${running.session.id}/actions/move-to", """{"x":1,"y":64,"z":-2.5,"tolerance":1,"timeoutTicks":40}""")
            val move = seen.get(WAIT, TimeUnit.SECONDS) as MoveTo
            assertEquals(MoveTo(move.id, 1.0, 64.0, -2.5, 1.0, 40), move)
        }
    }

    @Test
    fun agentErrorCodesMapToTheirStatuses() {
        fixture.run {
            val running = fixture.harness.ready()
            val expected = mapOf(
                ErrorCode.NOT_IN_WORLD to (HttpStatusCode.Conflict to "not_in_world"),
                ErrorCode.BUSY to (HttpStatusCode.TooManyRequests to "busy"),
                ErrorCode.MOVE_FAILED to (HttpStatusCode.UnprocessableEntity to "move_failed"),
                ErrorCode.INTERNAL_ERROR to (HttpStatusCode.BadGateway to "agent_error"),
                ErrorCode.INVALID_MESSAGE to (HttpStatusCode.BadGateway to "agent_error"),
                ErrorCode.TOO_LARGE to (HttpStatusCode.BadGateway to "agent_error"),
            )
            for ((code, status) in expected) {
                fixture.answer(running.agent) { ErrorMessage(code, "boom", it.id) }
                val response = client.call(HttpMethod.Post, "/v0/sessions/${running.session.id}/actions/use")
                assertEquals(status.first, response.status, code.name)
                assertTrue("\"${status.second}\"" in response.bodyAsText(), code.name)
            }
        }
    }

    @Test
    fun noReplyIs504() {
        fixture.close()
        fixture = ApiFixture(requestTimeout = 150.milliseconds)
        fixture.run {
            val running = fixture.harness.ready()
            val response = client.call(HttpMethod.Post, "/v0/sessions/${running.session.id}/actions/use")
            assertEquals(HttpStatusCode.GatewayTimeout, response.status)
            assertTrue("\"agent_timeout\"" in response.bodyAsText())
        }
    }

    @Test
    fun aStartingSessionIs409AndAnEndedOneIs410() {
        fixture.run {
            val starting = fixture.harness.create("bot_starting")
            val notReady = client.call(HttpMethod.Post, "/v0/sessions/${starting.id}/actions/use")
            assertEquals(HttpStatusCode.Conflict, notReady.status)
            assertTrue("\"session_not_ready\"" in notReady.bodyAsText())

            val running = fixture.harness.ready()
            client.call(HttpMethod.Delete, "/v0/sessions/${running.session.id}")
            fixture.harness.next(ApiEventType.SESSION_ENDED)
            val ended = client.call(HttpMethod.Post, "/v0/sessions/${running.session.id}/actions/use")
            assertEquals(HttpStatusCode.Gone, ended.status)
            assertTrue("\"session_ended\"" in ended.bodyAsText())
        }
    }

    @Test
    fun valuesTheProtocolRefusesAre400() {
        fixture.run {
            val running = fixture.harness.ready()
            val path = "/v0/sessions/${running.session.id}/actions"
            val attempts = listOf(
                "move-to" to """{"x":1,"y":2,"z":3,"tolerance":17}""",
                "move-to" to """{"x":1,"y":2}""",
                "look-at" to """{"x":1e99,"y":2,"z":3}""",
                "chat" to """{"message":""}""",
                "chat" to """{"message":"/op me"}""",
                "command" to """{"command":"a\u0007b"}""",
                "command" to """{"command":"time set day","feedbackTicks":201}""",
                "command" to """{"command":"time set day","feedbackTicks":-1}""",
                "suggest" to """{"text":"/gamemode"}""",
                "suggest" to """{"text":"ab"}""",
                "suggest" to """{"text":"${"x".repeat(257)}"}""",
            )
            for ((name, body) in attempts) {
                val response = client.call(HttpMethod.Post, "$path/$name", body)
                assertEquals(HttpStatusCode.BadRequest, response.status, "$name $body")
            }
        }
    }

    @Test
    fun anUnknownSessionIs404() {
        fixture.run {
            assertEquals(HttpStatusCode.NotFound, client.call(HttpMethod.Post, "/v0/sessions/nope/actions/use").status)
        }
    }

    private companion object {
        const val WAIT = 10L
    }
}
