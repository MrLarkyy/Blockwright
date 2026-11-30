package dev.blockwright.mcp

/** A tool call whose arguments cannot be turned into an API request; no request is made. */
class InvalidArgumentsException(message: String) : Exception(message)
