package dev.blockwright.mcp

import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema

/** One API operation as an MCP tool: where the call goes and which tool arguments feed the path, query and body. */
data class ApiOperation(
    val operationId: String,
    val toolName: String,
    val description: String,
    val method: String,
    val pathTemplate: String,
    val pathParams: Set<String>,
    val queryParams: Set<String>,
    /** The [queryParams] that are objects, sent as `name[key]=value`, with the keys each one takes. */
    val deepObjectParams: Map<String, Set<String>>,
    val bodyParams: Set<String>,
    val hasBody: Boolean,
    val inputSchema: ToolSchema,
) {
    val argumentNames: Set<String> get() = pathParams + queryParams + bodyParams
}
