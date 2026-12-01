package dev.blockwright.orchestrator.scenario

import dev.blockwright.serverrunner.ConsoleResult
import dev.blockwright.serverrunner.ServerProcess

/** A [ScenarioServer] over a running [ServerProcess]; whoever started the process stops it. */
class ProcessScenarioServer(private val process: ServerProcess) : ScenarioServer {
    override fun console(command: String): ConsoleResult = process.console(command)

    override fun op(name: String): ConsoleResult = process.op(name)
}
