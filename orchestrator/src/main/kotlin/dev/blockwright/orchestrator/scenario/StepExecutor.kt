package dev.blockwright.orchestrator.scenario

import dev.blockwright.orchestrator.session.AgentOutcome
import dev.blockwright.orchestrator.session.SessionAction
import dev.blockwright.orchestrator.session.SessionException
import dev.blockwright.orchestrator.session.SessionQuery
import dev.blockwright.orchestrator.session.SessionService
import dev.blockwright.protocol.message.AgentReply
import dev.blockwright.protocol.message.CommandResult
import dev.blockwright.protocol.message.CurrentScreen
import dev.blockwright.protocol.message.PlayerState
import dev.blockwright.protocol.message.Suggestions
import dev.blockwright.serverrunner.ConsoleResult
import dev.blockwright.serverrunner.ServerRunnerException
import kotlin.math.sqrt
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Carries out the steps of one run against its session, in order, one at a time. A `wait_for` also sees the events
 * that arrived since the step before it began (and after the last event an earlier `wait_for` took), so an event that
 * the previous step caused is not missed when it lands before this step starts.
 */
internal class StepExecutor(
    private val service: SessionService,
    private val sessionId: String,
    private val player: String,
    private val target: ScenarioTarget,
    private val server: ScenarioServer?,
    private val log: EventLog,
) {
    private var previousStart = 0
    private var lastMatch = -1

    suspend fun execute(step: ScenarioStep): StepOutcome {
        val from = maxOf(previousStart, lastMatch + 1)
        previousStart = log.size
        log.discardBefore(from)
        return try {
            run(step, from)
        } catch (e: SessionException) {
            StepOutcome.Broken(e.message.orEmpty())
        } catch (e: ServerRunnerException) {
            StepOutcome.Broken("server: ${e.message}")
        } catch (e: IllegalArgumentException) {
            StepOutcome.Broken("refused: ${e.message}")
        }
    }

    private suspend fun run(step: ScenarioStep, from: Int): StepOutcome = when (step) {
        is CommandStep -> act(SessionAction.Command(text(step.command), step.feedbackTicks)) { checkCommand(step, it) }
        is ChatStep -> act(SessionAction.Chat(text(step.message))) { StepOutcome.Passed }
        is SuggestStep -> act(SessionAction.Suggest(text(step.text))) { checkSuggestions(step, it) }
        is MoveToStep -> act(SessionAction.MoveTo(step.x, step.y, step.z, step.tolerance, step.timeoutTicks)) { StepOutcome.Passed }
        is LookAtStep -> act(SessionAction.LookAt(step.x, step.y, step.z)) { StepOutcome.Passed }
        is ConsoleStep -> console(step)
        is OpStep -> op(step)
        is WaitStep -> wait(step)
        is WaitForStep -> waitFor(step, from)
        is ExpectPlayerStep -> query(SessionQuery.PlayerState) { checkPlayer(step, it) }
        is ExpectScreenStep -> query(SessionQuery.CurrentScreen) { checkScreen(step, it) }
    }

    private fun text(value: String) = Placeholders.substitute(value, target.host, target.port, player)

    private suspend fun act(action: SessionAction, check: (AgentReply) -> StepOutcome) = verdict(service.act(sessionId, action), check)

    private suspend fun query(query: SessionQuery, check: (AgentReply) -> StepOutcome) = verdict(service.query(sessionId, query), check)

    private fun verdict(outcome: AgentOutcome, check: (AgentReply) -> StepOutcome): StepOutcome = when (outcome) {
        is AgentOutcome.Replied -> check(outcome.reply)
        is AgentOutcome.Failed -> StepOutcome.Failed("the client answered ${outcome.code}: ${outcome.message}")
        AgentOutcome.TimedOut -> StepOutcome.Failed("the client did not answer in time")
    }

    private fun checkCommand(step: CommandStep, reply: AgentReply): StepOutcome {
        val expected = step.expect ?: return StepOutcome.Passed
        val actual = (reply as? CommandResult)?.status
        return if (actual == expected) StepOutcome.Passed else StepOutcome.Failed("expected command status $expected, got $actual")
    }

    private fun checkSuggestions(step: SuggestStep, reply: AgentReply): StepOutcome {
        val wanted = step.expect?.contains?.let(::text) ?: return StepOutcome.Passed
        val offered = (reply as? Suggestions)?.suggestions?.map { it.text }.orEmpty()
        return if (wanted in offered) StepOutcome.Passed else StepOutcome.Failed("'$wanted' is not among ${offered.size} suggestions")
    }

    private fun checkPlayer(step: ExpectPlayerStep, reply: AgentReply): StepOutcome {
        val state = reply as? PlayerState ?: return StepOutcome.Failed("no player state")
        step.gameMode?.let { if (state.gameMode != it) return StepOutcome.Failed("expected game mode $it, got ${state.gameMode}") }
        step.dimension?.let { wanted ->
            if (state.dimension != text(wanted)) return StepOutcome.Failed("expected dimension ${text(wanted)}, got ${state.dimension}")
        }
        step.near?.let { near ->
            val distance = sqrt((state.x - near.x).let { it * it } + (state.y - near.y).let { it * it } + (state.z - near.z).let { it * it })
            if (distance > near.within) return StepOutcome.Failed("player is %.1f blocks away, expected within %.1f".format(java.util.Locale.ROOT, distance, near.within))
        }
        return StepOutcome.Passed
    }

    private fun checkScreen(step: ExpectScreenStep, reply: AgentReply): StepOutcome {
        val actual = (reply as? CurrentScreen)?.screen
        if (step.none == true) return if (actual == null) StepOutcome.Passed else StepOutcome.Failed("expected no screen, got $actual")
        val wanted = step.screen.orEmpty()
        return if (actual != null && (actual == wanted || actual == wanted.substringAfterLast('.'))) StepOutcome.Passed
        else StepOutcome.Failed("expected screen $wanted, got ${actual ?: "none"}")
    }

    private suspend fun console(step: ConsoleStep): StepOutcome {
        val managed = server ?: return StepOutcome.Broken("no managed server")
        val command = text(step.command)
        return judge(step.expect, withContext(Dispatchers.IO) { managed.console(command) })
    }

    private suspend fun op(step: OpStep): StepOutcome {
        val managed = server ?: return StepOutcome.Broken("no managed server")
        val name = step.name?.let(::text) ?: player
        return judge(null, withContext(Dispatchers.IO) { managed.op(name) })
    }

    private fun judge(expect: String?, result: ConsoleResult): StepOutcome =
        if (expect == null || result.status.name == expect) StepOutcome.Passed
        else StepOutcome.Failed("expected console status $expect, got ${result.status}")

    private suspend fun wait(step: WaitStep): StepOutcome {
        delay(step.ticks?.let { it * TICK_MS } ?: ((step.seconds ?: 0) * 1000L))
        return StepOutcome.Passed
    }

    private suspend fun waitFor(step: WaitForStep, from: Int): StepOutcome {
        val where = step.where.mapValues { (_, value) -> text(value) }
        val found = withTimeoutOrNull(step.timeoutSeconds.seconds) { log.await(from) { EventFields.matches(it, step.event, where) } }
            ?: return StepOutcome.Failed("no ${step.event} event within ${step.timeoutSeconds} s")
        lastMatch = found.index
        return StepOutcome.Passed
    }

    private companion object {
        const val TICK_MS = 50L
    }
}
