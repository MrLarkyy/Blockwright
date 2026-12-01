package dev.blockwright.protocol

/** The system properties and environment variables the launcher passes to the agent. */
object AgentProperties {
    const val PROFILE = "blockwright.profile"
    const val PARENT_PID = "blockwright.parentPid"
    const val STATUS_TOKEN = "blockwright.statusToken"
    const val TRACE_OUT = "blockwright.trace.out"
    const val TRACE_SCRIPT = "blockwright.trace.script"
    const val CONTROL_URL = "blockwright.control.url"
    const val CONTROL_TOKEN_ENV = "BLOCKWRIGHT_CONTROL_TOKEN"

    /** `offline` or `microsoft`: which identity the client runs with; `offline` cuts the skin and profile lookups. */
    const val IDENTITY = "blockwright.identity"

    /** `accept`, `decline`, `fail_download` or `timeout`: how the client answers every resource pack the server pushes. */
    const val RESOURCE_PACK_POLICY = "blockwright.resourcePackPolicy"
    const val ACCESS_TOKEN_ENV = "BLOCKWRIGHT_ACCESS_TOKEN"
}
