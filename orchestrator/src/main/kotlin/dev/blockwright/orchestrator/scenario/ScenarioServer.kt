package dev.blockwright.orchestrator.scenario

import dev.blockwright.serverrunner.ConsoleResult

/** The managed server a scenario's `console` and `op` steps drive. */
interface ScenarioServer {
    fun console(command: String): ConsoleResult

    fun op(name: String): ConsoleResult
}
