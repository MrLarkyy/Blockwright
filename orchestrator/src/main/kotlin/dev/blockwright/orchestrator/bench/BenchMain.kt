package dev.blockwright.orchestrator.bench

import java.io.PrintStream
import java.time.Instant
import kotlin.system.exitProcess

/** Exit codes: 0 pass, 1 budget breach or a required profile without target, 2 configuration or usage error. */
object BenchMain {
    const val EXIT_PASS = 0
    const val EXIT_BREACH = 1
    const val EXIT_CONFIG = 2

    @JvmStatic
    fun main(args: Array<String>) {
        exitProcess(run(args.toList(), System.out, System.err))
    }

    fun run(
        args: List<String>,
        out: PrintStream,
        err: PrintStream,
        runner: BenchRunner = BenchRunner(),
        targets: (String) -> BenchTarget? = { BenchTargets.forProfile(it) },
        reasons: (String) -> String? = { BenchTargets.unavailableReason(it) },
    ): Int {
        val startedAt = Instant.now()
        val options: BenchOptions
        val budgets: BudgetsFile
        try {
            options = BenchOptions.parse(args)
            budgets = BudgetsLoader.load(options.budgets)
            options.profile?.let { if (it !in budgets.profiles) throw BenchConfigException("profile '$it' is not in the budgets file") }
        } catch (e: BenchConfigException) {
            err.println("config error: ${e.message}")
            return EXIT_CONFIG
        }
        val names = options.profile?.let { listOf(it) } ?: budgets.profiles.keys.sorted()
        val results = names.map { name -> measure(runner, targets, name, budgets.profiles.getValue(name), reasons, out) }
        val gate = BudgetGate(options.strict)
        val verdicts = results.flatMap(gate::evaluate)
        val report = ReportBuilder.build(results, verdicts, options.strict, startedAt)
        val file = ReportWriter.write(report, verdicts, options.reportDir)
        verdicts.forEach { (if (it.status == VerdictStatus.FAIL) err else out).println(it.message()) }
        out.println("report: $file")
        return if (report.passed) EXIT_PASS else EXIT_BREACH
    }

    private fun measure(
        runner: BenchRunner,
        targets: (String) -> BenchTarget?,
        name: String,
        config: ProfileBudget,
        reasons: (String) -> String?,
        out: PrintStream,
    ): ProfileResult {
        val target = targets(name) ?: run {
            reasons(name)?.let { out.println("profile $name not run: $it") }
            return ProfileResult(name, config, false, emptyMap())
        }
        return target.use { runner.run(name, config, it) }
    }
}
