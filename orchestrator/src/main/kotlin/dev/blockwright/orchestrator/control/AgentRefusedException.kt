package dev.blockwright.orchestrator.control

/** The agent connected but its handshake was refused (wrong first message or protocol version), or the endpoint closed first. */
class AgentRefusedException(message: String) : RuntimeException(message)
