package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.control.TestAgentClient
import dev.blockwright.orchestrator.pool.PoolConfig
import dev.blockwright.orchestrator.session.EventBus
import dev.blockwright.orchestrator.session.SessionHarness
import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.ControlMessage
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.server.application.Application
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The API on Ktor's test host over a [SessionHarness]: fake clients, a real control endpoint, no real port. */
class ApiFixture(
    poolConfig: PoolConfig = PoolConfig(),
    requestTimeout: Duration = 10.seconds,
    private val maxBodyBytes: Int = ApiConfig.DEFAULT_MAX_BODY_BYTES,
    eventCapacity: Int = EventBus.DEFAULT_CAPACITY,
    screenshotRoot: Path? = null,
    screenshotTimeout: Duration = 120.seconds,
) : AutoCloseable {
    val harness = SessionHarness(poolConfig, requestTimeout, eventCapacity, screenshotRoot = screenshotRoot, screenshotTimeout = screenshotTimeout)
    val token = TEST_TOKEN
    lateinit var application: Application
        private set

    fun run(block: suspend ApplicationTestBuilder.() -> Unit) {
        runBlocking {
            testApplication {
                application {
                    this@ApiFixture.application = this
                    blockwrightApi(harness.service, harness.bus, token, maxBodyBytes)
                }
                block()
            }
        }
    }

    /** Reads the next request the agent gets and answers it with [reply]; the result is that request. */
    fun answer(agent: TestAgentClient, reply: (AgentRequest) -> ControlMessage): CompletableFuture<AgentRequest> {
        val seen = CompletableFuture<AgentRequest>()
        Thread {
            try {
                val request = agent.next() as AgentRequest
                seen.complete(request)
                agent.send(reply(request))
            } catch (e: Throwable) {
                seen.completeExceptionally(e)
            }
        }.also { it.isDaemon = true }.start()
        return seen
    }

    override fun close() = harness.close()
}

val TEST_TOKEN: ApiToken = ApiToken.of("t".repeat(40))

fun HttpRequestBuilder.bearer(token: ApiToken = TEST_TOKEN) = header(HttpHeaders.Authorization, "Bearer ${token.reveal()}")

/** One authorised request with the test token and an optional JSON body. */
suspend fun HttpClient.call(method: HttpMethod, path: String, body: String? = null): HttpResponse = request(path) {
    this.method = method
    bearer()
    body?.let {
        contentType(ContentType.Application.Json)
        setBody(it)
    }
}

fun String.json(): JsonObject = Json.parseToJsonElement(this).jsonObject

fun String.jsonObjects(): List<JsonObject> = Json.parseToJsonElement(this).jsonArray.map { it.jsonObject }
