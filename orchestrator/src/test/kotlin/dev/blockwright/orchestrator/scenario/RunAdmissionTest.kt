package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.scenario.RunAdmission.Decision
import java.nio.file.Path
import kotlin.io.path.readText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RunAdmissionTest {
    private fun case(
        identity: ScenarioIdentity = ScenarioIdentity("offline", pool = "bot"),
        profile: String = "logic",
        host: String = "127.0.0.1",
    ) = ScenarioCase(Scenario(0, "t", ScenarioTarget(host, 25565), ScenarioClient(identity, profile), steps = listOf(ChatStep("x"))))

    private fun named(name: String, host: String = "127.0.0.1") = case(ScenarioIdentity("offline", name = name), host = host)

    @Test
    fun `a run beyond the memory limit waits until another one is released`() {
        val admission = RunAdmission(maxClients = 4, maxMemoryMiB = 2048)

        assertEquals(Decision.ADMITTED, admission.tryAdmit(case()))
        assertEquals(Decision.ADMITTED, admission.tryAdmit(case()))
        assertEquals(Decision.BLOCKED_BY_CAPACITY, admission.tryAdmit(case()))
        admission.release(case())
        assertEquals(Decision.ADMITTED, admission.tryAdmit(case()))
    }

    @Test
    fun `a run beyond the client limit is refused`() {
        val admission = RunAdmission(maxClients = 1, maxMemoryMiB = 100_000)
        admission.tryAdmit(case())

        assertEquals(Decision.BLOCKED_BY_CAPACITY, admission.tryAdmit(case()))
    }

    @Test
    fun `a run larger than the memory limit is admitted only while nothing else runs`() {
        val admission = RunAdmission(maxClients = 4, maxMemoryMiB = 512)

        assertEquals(Decision.ADMITTED, admission.tryAdmit(case()))
        assertEquals(Decision.BLOCKED_BY_CAPACITY, admission.tryAdmit(case()))
    }

    @Test
    fun `a fixed name is held once per server ignoring case`() {
        val admission = RunAdmission(maxClients = 4, maxMemoryMiB = 100_000)
        admission.tryAdmit(named("Steve"))

        assertEquals(Decision.BLOCKED_BY_IDENTITY, admission.tryAdmit(named("steve")))
        assertEquals(Decision.ADMITTED, admission.tryAdmit(named("steve", host = "other.example")))
        admission.release(named("Steve"))
        assertEquals(Decision.ADMITTED, admission.tryAdmit(named("steve")))
    }

    @Test
    fun `a server override makes the same name on two scenario servers collide`() {
        val admission = RunAdmission(maxClients = 4, maxMemoryMiB = 100_000, target = ScenarioTarget("127.0.0.1", 25565))
        admission.tryAdmit(named("steve", host = "a.example"))

        assertEquals(Decision.BLOCKED_BY_IDENTITY, admission.tryAdmit(named("steve", host = "b.example")))
    }

    @Test
    fun `the memory reserved per profile is the ceiling of the performance budgets`() {
        val profiles = Json.parseToJsonElement(Path.of("../perf/budgets.json").readText()).jsonObject.getValue("profiles").jsonObject
        fun ceiling(profile: String) = profiles.getValue(profile).jsonObject.getValue("budgets").jsonObject.getValue("pssMiB").jsonPrimitive.long

        assertEquals(ceiling("logic"), RunAdmission.estimateMiB(case(profile = "logic").scenario))
        assertEquals(ceiling("snapshot"), RunAdmission.estimateMiB(case(profile = "snapshot").scenario))
        assertEquals(1536, RunAdmission.estimateMiB(case(profile = "reference").scenario))
    }
}
