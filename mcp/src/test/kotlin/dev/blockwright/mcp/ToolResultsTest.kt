package dev.blockwright.mcp

import io.modelcontextprotocol.kotlin.sdk.types.ImageContent
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.Base64

class ToolResultsTest {
    private fun response(status: Int, body: String, type: String? = "application/json") = ApiResponse(status, type, body.toByteArray())

    @Test
    fun aSuccessIsItsBodyAsText() {
        val result = ToolResults.of(response(200, """{"result":"done"}"""))
        assertEquals(false, result.isError)
        assertEquals("""{"result":"done"}""", (result.content.single() as TextContent).text)
    }

    @Test
    fun everyErrorStatusIsAnErrorCarryingTheApisBodyUnchanged() {
        for (status in listOf(400, 404, 409, 410, 422, 429, 502, 504)) {
            val body = """{"error":{"code":"x_$status","message":"m"}}"""
            val result = ToolResults.of(response(status, body))
            assertEquals(true, result.isError, "$status")
            assertEquals(body, (result.content.single() as TextContent).text, "$status")
        }
    }

    @Test
    fun anImageIsImageContent() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47)
        val result = ToolResults.of(ApiResponse(200, "image/png", png))
        val image = result.content.single() as ImageContent
        assertEquals("image/png", image.mimeType)
        assertArrayEquals(png, Base64.getDecoder().decode(image.data))
    }

    @Test
    fun anErrorWithAnImageTypeIsStillText() {
        val result = ToolResults.of(ApiResponse(500, "image/png", "broken".toByteArray()))
        assertEquals(true, result.isError)
        assertEquals("broken", (result.content.single() as TextContent).text)
    }

    @Test
    fun anUnreachableApiIsAStructuredError() {
        val result = ToolResults.unreachable(IOException("refused"))
        assertEquals(true, result.isError)
        val text = (result.content.single() as TextContent).text
        assertTrue("\"code\":\"api_unreachable\"" in text, text)
        assertTrue("refused" in text, text)
    }

    @Test
    fun invalidArgumentsUseTheApisErrorShape() {
        val text = (ToolResults.invalidArguments("unknown arguments: x").content.single() as TextContent).text
        assertEquals("""{"error":{"code":"invalid_arguments","message":"unknown arguments: x"}}""", text)
    }
}
