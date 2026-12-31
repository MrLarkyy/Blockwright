package dev.blockwright.orchestrator.scenario

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.Arguments.arguments
import org.junit.jupiter.params.provider.MethodSource

/** What the loader takes and refuses for a scenario with named clients. */
class ScenarioClientsLoadTest {
    private fun load(yaml: String) = ScenarioLoader.load(yaml.toByteArray(), ScenarioLoadOptions(managedServer = true))

    @Test
    fun `steps of named clients keep the client they are addressed to`() {
        val scenario = load(
            yaml(
                TWO_CLIENTS,
                "{client: alice, chat: {message: \"hi \${player.bob}\"}}",
                "{sync: {}}",
                "{client: bob, screenshot: {name: seen}}",
                "{client: alice, op: {name: \"\${player.bob}\"}}",
            ),
        )

        assertEquals(mapOf(0 to "alice", 2 to "bob", 3 to "alice"), scenario.stepClients)
        assertEquals(listOf("chat", "sync", "screenshot", "op"), scenario.steps.map { it.kind })
        assertEquals("snapshot", scenario.clientOf(2)?.profile)
    }

    @ParameterizedTest
    @MethodSource("badReferences")
    fun `a wrong client reference is refused at its place`(head: String, step: String, path: String) {
        val refused = assertThrows<ScenarioInvalidException> { load(yaml(head, step)) }.problems.map { it.path }

        assertTrue(refused.any { it == path || it.startsWith("$path/") }, "no problem at $path in $refused")
    }

    @ParameterizedTest
    @MethodSource("trailingLineBreaks")
    fun `a value with a trailing line break is refused`(yaml: String, path: String) {
        val refused = assertThrows<ScenarioInvalidException> { load(yaml) }.problems.map { it.path }

        assertTrue(refused.any { it.startsWith(path) }, "no problem at $path in $refused")
    }

    @Test
    fun `a named player is replaced by that client's player in one pass`() {
        val text = Placeholders.substitute("\${player} to \${player.bob}", "h", 1, "a1", mapOf("bob" to "\${player}"))

        assertEquals("a1 to \${player}", text)
    }

    private companion object {
        const val TWO_CLIENTS = "clients: {alice: {}, bob: {profile: snapshot}}"
        const val WAIT = "wait: {ticks: 1}"
        const val SERVER = "server: {host: h, port: 1}"

        fun yaml(head: String, vararg steps: String) =
            "scenario: 0\nname: t\n$SERVER\n$head\nsteps:\n" + steps.joinToString("") { "  - $it\n" }

        @JvmStatic
        fun badReferences(): List<Arguments> = listOf(
            arguments(TWO_CLIENTS, "{$WAIT}", "/steps/0"),
            arguments(TWO_CLIENTS, "{client: carol, $WAIT}", "/steps/0/client"),
            arguments("", "{client: alice, $WAIT}", "/steps/0/client"),
            arguments("", "{sync: {}}", "/steps/0/sync"),
            arguments(TWO_CLIENTS, "{client: alice, sync: {}}", "/steps/0/client"),
            arguments(TWO_CLIENTS, "{client: alice}", "/steps/0"),
            arguments(TWO_CLIENTS, "{client: alice, $WAIT, chat: {message: hi}}", "/steps/0"),
            arguments("client: {}\n$TWO_CLIENTS", "{client: alice, $WAIT}", "/clients"),
            arguments("clients: {a: {}, b: {}, c: {}, d: {}, e: {}}", "{client: a, $WAIT}", "/clients"),
            arguments("clients: {1a: {}}", "{client: a, $WAIT}", "/clients"),
            arguments(
                "clients: {a: {identity: {type: offline, name: Steve}}, b: {identity: {type: offline, name: steve}}}",
                "{client: a, $WAIT}",
                "/clients/b/identity",
            ),
            arguments(
                "clients: {a: {identity: {type: microsoft, account: Me}}, b: {identity: {type: microsoft, account: me}}}",
                "{client: a, $WAIT}",
                "/clients/b/identity",
            ),
            arguments(TWO_CLIENTS, "{client: alice, screenshot: {name: seen}}", "/steps/0/screenshot"),
            arguments(TWO_CLIENTS, "{client: alice, chat: {message: \"\${player.carol}\"}}", "/steps/0/chat/message"),
        )

        @JvmStatic
        fun trailingLineBreaks(): List<Arguments> = listOf(
            arguments("scenario: 0\nname: \"t\\n\"\n$SERVER\nsteps:\n  - $WAIT\n", "/name"),
            arguments("scenario: 0\nname: t\nserver: {host: \"h\\n\", port: 1}\nsteps:\n  - $WAIT\n", "/server/host"),
            arguments(yaml("clients: {\"alice\\n\": {}}", "{client: alice, $WAIT}"), "/clients"),
            arguments(yaml(TWO_CLIENTS, "{client: \"alice\\n\", $WAIT}"), "/steps/0/client"),
            arguments(yaml("client: {identity: {type: offline, name: \"Steve\\n\"}}", "{$WAIT}"), "/client/identity"),
            arguments(yaml("", "{chat: {message: \"hi\\n\"}}"), "/steps/0/chat/message"),
            arguments(yaml("", "{op: {name: \"Steve\\n\"}}"), "/steps/0/op/name"),
        )
    }
}
