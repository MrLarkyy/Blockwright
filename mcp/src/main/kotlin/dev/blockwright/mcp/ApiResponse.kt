package dev.blockwright.mcp

/** What the API answered: status, content type and the body bytes, unchanged. */
class ApiResponse(val status: Int, val contentType: String?, val body: ByteArray) {
    val isSuccess: Boolean get() = status in SUCCESS

    fun text(): String = String(body, Charsets.UTF_8)

    private companion object {
        val SUCCESS = 200..299
    }
}
