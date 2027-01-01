package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.EventBus
import dev.blockwright.orchestrator.session.Session
import dev.blockwright.orchestrator.session.SessionService
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One run of a scenario on the sessions of its clients: their event pumps, the steps and the verdict. The clients run
 * the steps between two `sync` points side by side. Built by [ScenarioRunner], which also ends the sessions.
 */
internal class ScenarioRun(
    private val scenario: Scenario,
    private val target: ScenarioTarget,
    /** By client name, in declaration order; the name is null for a scenario without `clients`. */
    private val sessions: List<Pair<String?, Session>>,
    private val service: SessionService,
    private val bus: EventBus,
    private val server: ScenarioServer?,
    private val detectors: () -> List<Detector>,
    private val images: ImageStore?,
) {
    private val results = arrayOfNulls<StepResult>(scenario.steps.size)
    private val abort = CompletableDeferred<Ending.Aborted>()

    /** Why the steps the other clients were running are skipped: the first step that did not pass. */
    private val stopped = AtomicReference<String>()

    /** The first step that could not be judged, which makes the run an error. */
    private val broken = AtomicReference<String>()

    suspend fun execute(started: Instant, clock: TimeMark): ScenarioResult {
        val clients = ArrayList<ClientRun>()
        try {
            open(clients)
            val ending = coroutineScope {
                val pumps = clients.map { client ->
                    launch(Dispatchers.Default) {
                        try {
                            client.pump()
                        } catch (e: EventsLostException) {
                            abort(client.name, e.message.orEmpty())
                        }
                    }
                }
                val body = async { run(clients) }
                val ending = withTimeoutOrNull(scenario.timeoutSeconds.seconds) {
                    select<Ending> {
                        body.onAwait { Ending.Completed }
                        abort.onAwait { it }
                    }
                } ?: Ending.TimedOut
                body.cancelAndJoin()
                pumps.forEach { it.cancelAndJoin() }
                clients.forEach { it.drain() }
                // A lost client can end the body before the select sees the abort; with named clients it still wins.
                if (ending == Ending.Completed && scenario.clients.isNotEmpty() && abort.isCompleted) abort.await() else ending
            }
            return result(started, clock, clients, ending)
        } finally {
            clients.forEach { it.close() }
        }
    }

    private fun open(clients: MutableList<ClientRun>) {
        val players = sessions.mapNotNull { (name, session) -> name?.let { it to session.username } }.toMap()
        val serverLock = Mutex()
        val lastSync = scenario.steps.indexOfLast { it is SyncStep }
        for ((name, session) in sessions) {
            clients += ClientRun(name, session, detectors(), bus) { log ->
                StepExecutor(service, session.id, session.username, target, server, log, images, players, serverLock, lastSync)
            }
            session.whenEnded.thenAccept { reason ->
                val cause = session.endDetail?.takeIf(String::isNotBlank)?.let { " ($it)" }.orEmpty()
                abort(name, "the session ended: ${reason.wire}$cause")
            }
        }
    }

    private fun abort(client: String?, reason: String) {
        abort.complete(Ending.Aborted(client, if (client == null) reason else "client $client: $reason"))
    }

    private suspend fun run(clients: List<ClientRun>) {
        // Side by side, so a client that joined is not reported as never ready because an earlier one did not.
        coroutineScope { clients.forEach { launch { it.awaitReady() } } }
        val syncs = scenario.steps.indices.filter { scenario.steps[it] is SyncStep }
        var from = 0
        for (end in syncs + scenario.steps.size) {
            val sync = end.takeIf { it < scenario.steps.size }
            runSegment(clients, from until end, sync)
            if (stopped.get() != null) return
            if (sync != null) pass(clients, sync)
            from = end + 1
        }
    }

    private suspend fun runSegment(clients: List<ClientRun>, segment: IntRange, sync: Int?) = coroutineScope {
        val siblings = coroutineContext
        for (client in clients) {
            launch {
                for (index in segment) {
                    if (scenario.stepClients[index] != client.name) continue
                    currentCoroutineContext().ensureActive()
                    // A step that fails without suspending cancels only the clients launched so far.
                    if (stopped.get() != null) return@launch
                    if (!runStep(client, index)) {
                        siblings.cancelChildren()
                        return@launch
                    }
                }
                sync?.let(client::arriveAt)
            }
        }
    }

    /** True when the step passed. */
    private suspend fun runStep(client: ClientRun, index: Int): Boolean {
        val result = client.execute(index, scenario.steps[index])
        synchronized(results) { results[index] = result }
        if (result.status == ResultStatus.PASSED) return true
        val who = client.name?.let { " (client $it)" }.orEmpty()
        stopped.compareAndSet(null, "stopped: step $index$who ${result.status.name.lowercase()}")
        if (result.status == ResultStatus.ERROR) {
            val prefix = client.name?.let { "client $it: " }.orEmpty()
            broken.compareAndSet(null, "${prefix}step $index (${result.kind}): ${result.message}")
        }
        return false
    }

    private fun pass(clients: List<ClientRun>, index: Int) {
        val arrivals = clients.mapNotNull { it.arrivedAt }
        val waited = arrivals.max() - arrivals.min()
        synchronized(results) { results[index] = StepResult(index, scenario.steps[index].kind, ResultStatus.PASSED, waited.inWholeMilliseconds) }
        clients.forEach { it.passSync() }
    }

    private fun result(started: Instant, clock: TimeMark, clients: List<ClientRun>, ending: Ending): ScenarioResult {
        val error = when (ending) {
            Ending.Completed -> broken.get()
            Ending.TimedOut -> "the scenario did not finish within ${scenario.timeoutSeconds} s"
            is Ending.Aborted -> ending.reason
        }
        for (client in clients) {
            client.inFlight?.let { (index, mark) -> results[index] = interrupted(client, index, mark, ending, error) }
        }
        val steps = scenario.steps.mapIndexed { index, step ->
            results[index] ?: StepResult(index, step.kind, ResultStatus.SKIPPED, 0, client = scenario.stepClients[index])
        }
        val findings = clients.flatMap { it.findings() }.sortedBy { it.seq }
        val status = when {
            error != null -> ResultStatus.ERROR
            steps.any { it.status == ResultStatus.FAILED } || findings.isNotEmpty() -> ResultStatus.FAILED
            else -> ResultStatus.PASSED
        }
        val single = clients.singleOrNull()?.takeIf { scenario.clients.isEmpty() }
        return ScenarioResult(
            scenario.name, status, started.toString(), clock.elapsedNow().inWholeMilliseconds, single?.session?.id, single?.session?.username,
            clients.first().detectorNames, steps, findings, error, images?.list(scenario.stepClients).orEmpty(),
            if (scenario.clients.isEmpty()) null else clients.map { clientResult(it, steps, findings, ending, error) },
        )
    }

    /** The result of the step [client] was running when the run ended. */
    private fun interrupted(client: ClientRun, index: Int, mark: TimeMark, ending: Ending, error: String?): StepResult {
        val (status, message) = when {
            ending == Ending.TimedOut -> ResultStatus.ERROR to error
            ending is Ending.Aborted && ending.client == client.name -> ResultStatus.ERROR to error
            ending is Ending.Aborted -> ResultStatus.SKIPPED to "stopped: client ${ending.client} was lost"
            else -> ResultStatus.SKIPPED to stopped.get()
        }
        return StepResult(index, scenario.steps[index].kind, status, mark.elapsedNow().inWholeMilliseconds, message, client.name)
    }

    private fun clientResult(client: ClientRun, steps: List<StepResult>, findings: List<Finding>, ending: Ending, error: String?): ClientResult {
        val own = steps.filter { it.client == client.name }
        val lost = ending is Ending.Aborted && ending.client == client.name
        val status = when {
            lost || own.any { it.status == ResultStatus.ERROR } || (!client.ready && error != null) -> ResultStatus.ERROR
            own.any { it.status == ResultStatus.FAILED } || findings.any { it.client == client.name } -> ResultStatus.FAILED
            else -> ResultStatus.PASSED
        }
        return ClientResult(client.name.orEmpty(), status, client.session.id, client.session.username, client.detectorNames)
    }

    private sealed interface Ending {
        data object Completed : Ending

        data object TimedOut : Ending

        /** A client was lost; [client] is null in a scenario without `clients`. */
        class Aborted(val client: String?, val reason: String) : Ending
    }
}
