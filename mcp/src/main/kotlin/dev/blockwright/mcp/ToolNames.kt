package dev.blockwright.mcp

/** MCP tool names follow the API's operation ids in snake case, so a new operation needs no table entry. */
object ToolNames {
    private val WORD_BREAK = Regex("(?<=[a-z0-9])(?=[A-Z])")

    fun fromOperationId(operationId: String): String = operationId.replace(WORD_BREAK, "_").lowercase()
}
