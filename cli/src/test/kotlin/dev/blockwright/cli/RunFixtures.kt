package dev.blockwright.cli

import dev.blockwright.orchestrator.api.ApiConfig
import dev.blockwright.orchestrator.api.ApiServer
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.FakeClientSpawner
import java.nio.file.Files
import java.nio.file.Path

/** What the tests of `run` share. */
internal object RunFixtures {
    /** An API whose clients never join. */
    fun fakeApi(): ApiServer {
        val endpoint = AgentEndpoint()
        return ApiServer(ApiConfig(), FakeClientSpawner(endpoint), endpoint)
    }

    fun file(dir: Path, text: String): Path = Files.writeString(dir.resolve("s.yaml"), text)
}
