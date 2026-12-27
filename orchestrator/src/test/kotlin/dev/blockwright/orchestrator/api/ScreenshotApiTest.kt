package dev.blockwright.orchestrator.api

import dev.blockwright.orchestrator.session.Images
import dev.blockwright.protocol.message.CameraMode
import dev.blockwright.protocol.message.CameraView
import dev.blockwright.protocol.message.ErrorCode
import dev.blockwright.protocol.message.ErrorMessage
import dev.blockwright.protocol.message.Screenshot
import dev.blockwright.protocol.message.ScreenshotTaken
import dev.blockwright.protocol.message.ScreenshotView
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds

class ScreenshotApiTest {
    @TempDir lateinit var root: Path
    private var fixture: ApiFixture? = null

    @AfterEach
    fun stop() {
        fixture?.close()
    }

    private fun fixture(timeoutMillis: Long = 120_000): ApiFixture =
        ApiFixture(screenshotRoot = root, screenshotTimeout = timeoutMillis.milliseconds).also { fixture = it }

    private fun path(id: String, query: String = "") = "/v0/sessions/$id/screenshot$query"

    /** The agent writes the PNG where the real one would and answers with its size. */
    private fun taken(directory: Path, png: ByteArray, frames: Long = 2, framesTotal: Long = 9, complete: Boolean = true): (dev.blockwright.protocol.message.AgentRequest) -> dev.blockwright.protocol.message.ControlMessage = { request ->
        request as Screenshot
        Files.createDirectories(directory)
        Files.write(directory.resolve("${request.id}.png"), png)
        ScreenshotTaken(request.id, request.width, request.height, png.size.toLong(), frames, framesTotal, complete)
    }

    private suspend fun HttpResponse.error() = bodyAsText().json()["error"]!!.jsonObject["code"]!!.jsonPrimitive.content

    @Test
    fun `a snapshot session answers the png with its headers and removes the file`() {
        val f = fixture()
        f.run {
            val running = f.harness.ready("snapshot")
            val dir = running.client.screenshotDir!!
            val png = Images.png()
            val seen = f.answer(running.agent, taken(dir, png, frames = 3, framesTotal = 12, complete = false))
            val response = client.call(HttpMethod.Get, path(running.session.id, "?width=640&height=360"))
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("image/png", response.headers["Content-Type"])
            assertEquals("no-store", response.headers["Cache-Control"])
            assertEquals("3", response.headers["Blockwright-Frames"])
            assertEquals("12", response.headers["Blockwright-Frames-Total"])
            assertEquals("false", response.headers["Blockwright-Complete"])
            assertArrayEquals(png, response.readRawBytes())
            val request = seen.get(WAIT, TimeUnit.SECONDS) as Screenshot
            assertEquals(640, request.width)
            assertEquals(360, request.height)
            assertFalse(Files.exists(dir.resolve("${request.id}.png")))
        }
    }

    @Test
    fun `without a size the defaults are asked for`() {
        val f = fixture()
        f.run {
            val running = f.harness.ready("snapshot")
            val seen = f.answer(running.agent, taken(running.client.screenshotDir!!, Images.png()))
            assertEquals(HttpStatusCode.OK, client.call(HttpMethod.Get, path(running.session.id)).status)
            val request = seen.get(WAIT, TimeUnit.SECONDS) as Screenshot
            assertEquals(Screenshot.DEFAULT_WIDTH, request.width)
            assertEquals(Screenshot.DEFAULT_HEIGHT, request.height)
            assertEquals(ScreenshotView(hud = false, tabList = false, screen = true, guiScale = null, tooltipSlot = null), request.view)
        }
    }

    @Test
    fun `the view parameters reach the client as asked`() {
        val f = fixture()
        f.run {
            val running = f.harness.ready("snapshot")
            val seen = f.answer(running.agent, taken(running.client.screenshotDir!!, Images.png()))
            val query = "?hud=true&tabList=true&guiScale=2&tooltipSlot=13"
            assertEquals(HttpStatusCode.OK, client.call(HttpMethod.Get, path(running.session.id, query)).status)
            val request = seen.get(WAIT, TimeUnit.SECONDS) as Screenshot
            assertEquals(ScreenshotView(hud = true, tabList = true, screen = true, guiScale = 2, tooltipSlot = 13), request.view)
        }
    }

    @Test
    fun `a slot without a tooltip is 409 no_tooltip`() {
        val f = fixture()
        f.run {
            val running = f.harness.ready("snapshot")
            f.answer(running.agent) { ErrorMessage(ErrorCode.NO_TOOLTIP, "slot 3 shows no item", it.id) }
            val response = client.call(HttpMethod.Get, path(running.session.id, "?tooltipSlot=3"))
            assertEquals(HttpStatusCode.Conflict, response.status)
            assertEquals("no_tooltip", response.error())
        }
    }

    @Test
    fun `every camera field reaches the client as asked`() {
        val f = fixture()
        f.run {
            val running = f.harness.ready("snapshot")
            val seen = f.answer(running.agent, taken(running.client.screenshotDir!!, Images.png()))
            val query = "?camera[mode]=free&camera[x]=1.5&camera[y]=64&camera[z]=-2&camera[relative]=true" +
                "&camera[yaw]=90&camera[pitch]=-30&camera[roll]=15&camera[fov]=40"
            assertEquals(HttpStatusCode.OK, client.call(HttpMethod.Get, path(running.session.id, query)).status)
            val request = seen.get(WAIT, TimeUnit.SECONDS) as Screenshot
            assertEquals(CameraView(CameraMode.FREE, 1.5, 64.0, -2.0, true, 90f, -30f, 15f, 40f), request.camera)
        }
    }

    @Test
    fun `a camera the client cannot draw from is 409 camera_unavailable`() {
        val f = fixture()
        f.run {
            val running = f.harness.ready("snapshot")
            f.answer(running.agent) { ErrorMessage(ErrorCode.CAMERA_UNAVAILABLE, "chunk not loaded", it.id) }
            val response = client.call(HttpMethod.Get, path(running.session.id, "?camera[mode]=free&camera[x]=9000&camera[y]=64&camera[z]=0"))
            assertEquals(HttpStatusCode.Conflict, response.status)
            assertEquals("camera_unavailable", response.error())
        }
    }

    @Test
    fun `a malformed camera is 400 and nothing is asked of the client`() {
        val f = fixture()
        f.run {
            val running = f.harness.ready("snapshot")
            val asked = f.answer(running.agent, taken(running.client.screenshotDir!!, Images.png()))
            val queries = listOf(
                "?camera=free", "?camera[fov]=40", "?camera[mode]=orbit", "?camera[mode]=first_person&camera[zoom]=2",
                "?camera[mode]=free&camera[x]=1&camera[y]=2", "?camera[mode]=free&camera[x]=abc&camera[y]=2&camera[z]=3",
                "?camera[mode]=free&camera[x]=NaN&camera[y]=2&camera[z]=3", "?camera[mode]=first_person&camera[relative]=yes",
                "?camera[mode]=first_person&camera[fov]=500",
            )
            for (query in queries) {
                assertEquals(HttpStatusCode.BadRequest, client.call(HttpMethod.Get, path(running.session.id, query)).status, query)
            }
            assertFalse(asked.isDone)
        }
    }

    @Test
    fun `webp is transcoded from the agent's png`() {
        val f = fixture()
        f.run {
            val running = f.harness.ready("snapshot")
            f.answer(running.agent, taken(running.client.screenshotDir!!, Images.png(32, 24)))
            val response = client.call(HttpMethod.Get, path(running.session.id, "?format=webp&width=32&height=24"))
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("image/webp", response.headers["Content-Type"])
            assertEquals("WEBP", String(response.readRawBytes(), 8, 4, Charsets.US_ASCII))
        }
    }

    @Test
    fun `a session of another profile is 409 unsupported_profile`() {
        val f = fixture()
        f.run {
            val running = f.harness.ready()
            val response = client.call(HttpMethod.Get, path(running.session.id))
            assertEquals(HttpStatusCode.Conflict, response.status)
            assertEquals("unsupported_profile", response.error())
        }
    }

    @Test
    fun `an agent that answers unsupported is 409 unsupported_profile`() {
        val f = fixture()
        f.run {
            val running = f.harness.ready("snapshot")
            f.answer(running.agent) { ErrorMessage(ErrorCode.UNSUPPORTED, "no", it.id) }
            val response = client.call(HttpMethod.Get, path(running.session.id))
            assertEquals(HttpStatusCode.Conflict, response.status)
            assertEquals("unsupported_profile", response.error())
        }
    }

    @Test
    fun `a busy client is 429`() {
        val f = fixture()
        f.run {
            val running = f.harness.ready("snapshot")
            f.answer(running.agent) { ErrorMessage(ErrorCode.BUSY, "busy", it.id) }
            assertEquals(HttpStatusCode.TooManyRequests, client.call(HttpMethod.Get, path(running.session.id)).status)
        }
    }

    @Test
    fun `bad sizes, formats and view options are 400 and nothing is asked of the client`() {
        val f = fixture()
        f.run {
            val running = f.harness.ready("snapshot")
            val asked = f.answer(running.agent, taken(running.client.screenshotDir!!, Images.png()))
            val queries = listOf(
                "?width=8", "?height=99999", "?width=abc", "?format=gif", "?width=-1",
                "?hud=yes", "?guiScale=big", "?guiScale=0", "?tooltipSlot=-1", "?tabList=true",
                "?screen=false&tooltipSlot=0", "?width=320&height=240&guiScale=2",
            )
            for (query in queries) {
                assertEquals(HttpStatusCode.BadRequest, client.call(HttpMethod.Get, path(running.session.id, query)).status, query)
            }
            assertFalse(asked.isDone)
        }
    }

    @Test
    fun `an unknown session is 404`() {
        val f = fixture()
        f.run { assertEquals(HttpStatusCode.NotFound, client.call(HttpMethod.Get, path("nope")).status) }
    }

    @Test
    fun `no answer in time is 504`() {
        val f = fixture(timeoutMillis = 300)
        f.run {
            val running = f.harness.ready("snapshot")
            val response = client.call(HttpMethod.Get, path(running.session.id))
            assertEquals(HttpStatusCode.GatewayTimeout, response.status)
            assertEquals("agent_timeout", response.error())
        }
    }

    @Test
    fun `a file of another size than announced is 502 and is removed`() {
        val f = fixture()
        f.run {
            val running = f.harness.ready("snapshot")
            val dir = running.client.screenshotDir!!
            f.answer(running.agent) { request ->
                request as Screenshot
                Files.createDirectories(dir)
                Files.write(dir.resolve("${request.id}.png"), Images.png())
                ScreenshotTaken(request.id, 32, 24, 5, 1, 1, true)
            }
            val response = client.call(HttpMethod.Get, path(running.session.id))
            assertEquals(HttpStatusCode.BadGateway, response.status)
            assertEquals("agent_error", response.error())
            assertTrue(Files.list(dir).use { it.count() } == 0L)
        }
    }

    @Test
    fun `a reply without a file is 502`() {
        val f = fixture()
        f.run {
            val running = f.harness.ready("snapshot")
            f.answer(running.agent) { ScreenshotTaken(it.id, 32, 24, 5, 1, 1, true) }
            assertEquals(HttpStatusCode.BadGateway, client.call(HttpMethod.Get, path(running.session.id)).status)
        }
    }

    private companion object {
        const val WAIT = 10L
    }
}
