package dev.blockwright.orchestrator.api

import dev.blockwright.launcher.download.DownloadPolicy
import dev.blockwright.launcher.download.JdkHttpTransport
import dev.blockwright.launcher.launch.RealClients
import dev.blockwright.orchestrator.control.AgentEndpoint
import dev.blockwright.orchestrator.pool.LauncherClientSpawner
import dev.blockwright.orchestrator.pool.PoolConfig
import dev.blockwright.serverrunner.ServerProcess
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Offline pool identities against a real offline Paper server: `-Pblockwright.it.sessions` (default 100) sessions
 * `{type: offline, pool: bot}` run in waves of `-Pblockwright.it.clients` (default 4, the pool's limit). Each must
 * report the UUID the server itself assigned to that name, and no name or UUID may repeat. Runs only in
 * `integrationTest` with `-Pblockwright.acceptEula=true`.
 */
@Tag("integration")
class OfflineIdentitiesIntegrationTest {
    @Test
    fun poolSessionsGetDistinctNamesAndTheUuidTheServerAssigns() {
        val clients = Integer.getInteger("blockwright.it.clients", DEFAULT_CLIENTS)
        val total = Integer.getInteger("blockwright.it.sessions", DEFAULT_SESSIONS)
        val names = mutableSetOf<String>()
        val uuids = mutableSetOf<String>()
        val started = TimeSource.Monotonic.markNow()
        val artefacts = withStack("offline-identities", clients) { game, api ->
            var remaining = total
            while (remaining > 0) {
                val wave = minOf(clients, remaining)
                remaining -= wave
                val created = List(wave) { api.create("""{"server":{"host":"127.0.0.1","port":${game.port}},"identity":{"type":"offline","pool":"bot"}}""") }
                val ready = created.map { api.awaitReady(it.str("id")!!) }
                val pids = api.pids()
                for (session in ready) {
                    val name = session.str("username")!!
                    val uuid = session.str("uuid")!!
                    assertEquals("offline", session.getValue("identity").jsonObject.str("type"))
                    assertEquals("bot", session.getValue("identity").jsonObject.str("pool"))
                    assertEquals(uuid, api.json("/v0/sessions/${session.str("id")}/state/player").str("uuid"), "player state of $name")
                    assertEquals(uuid, serverUuid(game, name), "server UUID of $name")
                    assertTrue(names.add(name), "name $name repeated")
                    assertTrue(uuids.add(uuid), "uuid $uuid repeated")
                }
                endAll(api, ready.map { it.str("id")!! }, pids)
            }
        }
        assertEquals(total, names.size)
        assertEquals(total, uuids.size)
        val skinLookups = ClientConsoleLogs.skinLookupsBlocked(artefacts.resolve("clients"))
        println("offline identities: $total sessions, $clients at a time, ${started.elapsedNow()}, skin lookups blocked per client: $skinLookups")
        assertEquals(total, skinLookups.size, "every client reports its blocked skin lookups when it stops")
    }

    @Test
    fun anOfflineClientThatRendersAnswersSkinLookupsLocallyAndCountsThem() {
        val artefacts = withStack("offline-skins", 1) { game, api ->
            val id = api.create("""{"server":{"host":"127.0.0.1","port":${game.port}},"identity":{"type":"offline","name":"bw_skins"},"profile":"reference"}""").str("id")!!
            api.awaitReady(id)
            Thread.sleep(SKIN_SETTLE_MILLIS)
            endAll(api, listOf(id), api.pids())
        }
        val counts = ClientConsoleLogs.skinLookupsBlocked(artefacts.resolve("clients"))
        println("offline skins: blocked lookups $counts")
        assertEquals(1, counts.size)
        assertTrue(counts.single() > 0, "a rendering offline client looks its own skin up; none was blocked")
    }

    /** A real offline Paper server and the API over a launcher-backed pool of [clients]; returns the artefact directory of the run. */
    private fun withStack(name: String, clients: Int, block: (ServerProcess, IntegrationApi) -> Unit): Path {
        val agent = RealClients.requireEulaAndAgent()
        val version = RealClients.resolve()
        val artefacts = RealClients.artefacts.resolve(name)
        artefacts.toFile().deleteRecursively()
        RealClients.startServer(name).use { game ->
            val transport = JdkHttpTransport(DownloadPolicy())
            val endpoint = AgentEndpoint()
            val spawner = LauncherClientSpawner(RealClients.launcher(transport), endpoint, version, agent, artefacts.resolve("clients"))
            ApiServer(ApiConfig(), spawner, endpoint, PoolConfig(maxClients = clients), onClose = transport::close).use { server ->
                block(game, IntegrationApi(server))
            }
        }
        return artefacts
    }

    private fun endAll(api: IntegrationApi, ids: List<String>, pids: Map<String, Long>) {
        ids.forEach { assertEquals(202, api.call("DELETE", "/v0/sessions/$it").statusCode()) }
        ids.forEach { assertEquals("ended", api.awaitEnded(it, ENDED_WITHIN).str("state")) }
        ids.forEach { id -> pids[id]?.let { awaitGone(it) } }
        awaitPoolEmpty(api)
    }

    private fun serverUuid(game: ServerProcess, name: String): String {
        val output = game.console("data get entity $name UUID").output
        val ints = checkNotNull(UUID_ARRAY.find(output)) { "no UUID in the server's answer: $output" }.groupValues.drop(1).map { it.toInt() }
        val most = (ints[0].toLong() shl 32) or (ints[1].toLong() and MASK)
        val least = (ints[2].toLong() shl 32) or (ints[3].toLong() and MASK)
        return UUID(most, least).toString()
    }

    private fun awaitPoolEmpty(api: IntegrationApi) {
        val mark = TimeSource.Monotonic.markNow()
        while (api.call("GET", "/v0/clients").body() != "[]") {
            check(mark.elapsedNow() < ENDED_WITHIN) { "the pool still holds clients" }
            Thread.sleep(POLL_MILLIS)
        }
    }

    private fun awaitGone(pid: Long) {
        val mark = TimeSource.Monotonic.markNow()
        while (RealClients.isAlive(pid)) {
            check(mark.elapsedNow() < ENDED_WITHIN) { "client $pid still alive" }
            Thread.sleep(POLL_MILLIS)
        }
    }

    private companion object {
        const val DEFAULT_CLIENTS = 4
        const val DEFAULT_SESSIONS = 100
        const val MASK = 0xFFFFFFFFL
        const val POLL_MILLIS = 250L
        const val SKIN_SETTLE_MILLIS = 5_000L
        val ENDED_WITHIN = 60.seconds
        val UUID_ARRAY = Regex("""\[I;\s*(-?\d+),\s*(-?\d+),\s*(-?\d+),\s*(-?\d+)\s*]""")
    }
}
