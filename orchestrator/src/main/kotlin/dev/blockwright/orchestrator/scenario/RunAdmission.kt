package dev.blockwright.orchestrator.scenario

/**
 * What the running runs of a batch hold: clients, the memory reserved for them and the fixed names they join with.
 * The reservation per client is an estimate from its profile, not a measurement. Not thread safe: the scheduler owns it.
 * [target] overrides the server of every scenario.
 */
class RunAdmission(private val maxClients: Int, private val maxMemoryMiB: Long, private val target: ScenarioTarget? = null) {
    enum class Decision { ADMITTED, BLOCKED_BY_IDENTITY, BLOCKED_BY_CAPACITY }

    private var clients = 0
    private var memoryMiB = 0L
    private val names = HashSet<String>()

    /** A run that needs more memory than the limit is admitted only while nothing else runs. */
    fun tryAdmit(case: ScenarioCase): Decision {
        val wanted = namesOf(case.scenario)
        if (wanted.any { it in names }) return Decision.BLOCKED_BY_IDENTITY
        val count = clientsOf(case.scenario).size
        val memory = estimateMiB(case.scenario)
        if (clients + count > maxClients || (clients > 0 && memoryMiB + memory > maxMemoryMiB)) return Decision.BLOCKED_BY_CAPACITY
        clients += count
        memoryMiB += memory
        names += wanted
        return Decision.ADMITTED
    }

    /** Gives back what [tryAdmit] took for [case]; only after its clients have stopped. */
    fun release(case: ScenarioCase) {
        clients -= clientsOf(case.scenario).size
        memoryMiB -= estimateMiB(case.scenario)
        names -= namesOf(case.scenario)
    }

    /** Names are kept apart per server and ignoring case, as the sessions do; a pool hands out a free one itself. */
    private fun namesOf(scenario: Scenario): Set<String> {
        val server = target ?: scenario.server
        return clientsOf(scenario).mapNotNull { it.identity.name ?: it.identity.account }
            .mapTo(HashSet()) { "${server?.host?.lowercase()}:${server?.port}/${it.lowercase()}" }
    }

    companion object {
        // The pssMiB ceilings of perf/budgets.json.
        private const val LOGIC_MIB = 1024L
        private const val RENDERING_MIB = 1536L

        fun clientsOf(scenario: Scenario): Collection<ScenarioClient> =
            if (scenario.clients.isEmpty()) listOf(scenario.client) else scenario.clients.values

        /** The memory reserved for one run of [scenario]. */
        fun estimateMiB(scenario: Scenario): Long = clientsOf(scenario).sumOf { if (it.profile == "logic") LOGIC_MIB else RENDERING_MIB }
    }
}
