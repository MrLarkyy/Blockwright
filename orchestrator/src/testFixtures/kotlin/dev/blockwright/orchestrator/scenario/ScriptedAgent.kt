package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.control.TestAgentClient
import dev.blockwright.orchestrator.pool.FakeClient
import dev.blockwright.orchestrator.pool.FakeClientSpawner
import dev.blockwright.protocol.message.AgentReply
import dev.blockwright.protocol.message.AgentRequest
import dev.blockwright.protocol.message.Joined

/** Plays the agent of the next client a [FakeClientSpawner] starts: joins as [username] and answers every request with [answer]. */
class ScriptedAgent private constructor(val client: FakeClient, val agent: TestAgentClient) {
    companion object {
        fun join(spawner: FakeClientSpawner, username: String, answer: (AgentRequest, TestAgentClient) -> AgentReply?): ScriptedAgent {
            val client = spawner.next()
            val agent = client.connect()
            agent.send(Joined(username))
            Thread {
                runCatching {
                    while (true) (agent.next() as? AgentRequest)?.let { request -> answer(request, agent)?.let(agent::send) }
                }
            }.apply { isDaemon = true }.start()
            return ScriptedAgent(client, agent)
        }
    }
}
