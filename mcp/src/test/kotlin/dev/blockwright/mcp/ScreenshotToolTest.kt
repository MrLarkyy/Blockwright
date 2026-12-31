package dev.blockwright.mcp

import com.sun.net.httpserver.HttpServer
import io.modelcontextprotocol.kotlin.sdk.types.ImageContent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.Base64

class ScreenshotToolTest {
    private val operation = RealOpenApi.operation("take_screenshot")

    @Test
    fun theToolTakesTheSessionASizeAFormatAndTheViewOptions() {
        assertEquals("GET", operation.method)
        assertEquals(setOf("sessionId"), operation.pathParams)
        assertEquals(setOf("width", "height", "format", "hud", "tabList", "screen", "guiScale", "tooltipSlot", "camera"), operation.queryParams)
        assertEquals(listOf("sessionId"), operation.inputSchema.required)
        val input = ToolInput.parse(operation, buildJsonObject {
            put("sessionId", "s1")
            put("width", 640)
            put("format", "webp")
            put("hud", true)
            put("screen", false)
            put("guiScale", 2)
        })
        assertEquals("/v0/sessions/s1/screenshot?width=640&format=webp&hud=true&screen=false&guiScale=2", input.target)
    }

    @Test
    fun bytesThatAreNotUtf8ReachTheModelUnchanged() {
        val image = ByteArray(256) { it.toByte() } + byteArrayOf(0x89.toByte(), 0xFF.toByte(), 0xC0.toByte(), 0x00)
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            exchange.responseHeaders.add("Content-Type", "image/webp")
            exchange.sendResponseHeaders(200, image.size.toLong())
            exchange.responseBody.use { it.write(image) }
        }
        server.start()
        try {
            ApiClient(URI("http://127.0.0.1:${server.address.port}"), "t".repeat(40)).use { client ->
                val response = runBlocking { client.call(operation, ToolInput.parse(operation, buildJsonObject { put("sessionId", "s1") })) }
                val content = ToolResults.of(response).content.single() as ImageContent
                assertEquals("image/webp", content.mimeType)
                assertArrayEquals(image, Base64.getDecoder().decode(content.data))
            }
        } finally {
            server.stop(0)
        }
    }
}
