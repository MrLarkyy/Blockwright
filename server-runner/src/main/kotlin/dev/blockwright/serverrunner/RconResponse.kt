package dev.blockwright.serverrunner

/** What one RCON command answered; [truncated] when the output passed the size cap. */
class RconResponse(val output: String, val truncated: Boolean)
