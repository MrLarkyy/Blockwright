# Benchmark harness

The harness lives in the `orchestrator` module (`dev.blockwright.orchestrator.bench`). It starts N clients of a
profile, measures them and compares the numbers with the versioned budgets in `perf/budgets.json`.

## Running

```
./gradlew :orchestrator:bench                         # local, report only
./gradlew :orchestrator:bench -Pbench.strict=true     # CI mode
./gradlew :orchestrator:bench -Pbench.profile=stub    # one profile
./gradlew :orchestrator:bench -Pbench.budgets=/path/to/budgets.json   # other budgets file
./gradlew :orchestrator:bench -Pbench.profile=logic -Pblockwright.acceptEula=true   # real headless clients
./gradlew :orchestrator:bench -Pbench.profile=snapshot -Pblockwright.acceptEula=true -Pbench.artefactDir=/tmp/shots   # real rendering client, needs a display
```

The `logic` profile starts real clients (see [client-launch.md](client-launch.md)) against a local Paper server, which
runs only after you accept the [Minecraft EULA](https://aka.ms/MinecraftEULA) for that run with
`-Pblockwright.acceptEula=true`. Without it, or without the agent jar (the task builds `:agent:jar` itself), the
profile has no target and is reported `NOT_RUN`. The client is downloaded into the user cache (`CacheLayout`),
`-Dblockwright.it.cacheDir=<dir>` moves it.

The `snapshot` profile starts a client that renders on request: it needs a display, so on Linux without `DISPLAY` it has no
target and is reported `NOT_RUN` with that reason (run it under `xvfb-run -a -s "-screen 0 1280x720x24"` with
`LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=llvmpipe`). The runner removes its work directory, so the first and the latest
screenshot (`screenshot-first.png`, `screenshot-last.png`, 854x480) are copied to `-Pbench.artefactDir=<dir>` (system property
`blockwright.bench.artefactDir`; default: an `artefacts` folder in the work directory, which is deleted with it). CI runs it
in the `client-integration` job on Linux and uploads the folder.

Output: `orchestrator/build/reports/bench/bench-report.json` (machine readable) and `bench-summary.md`. Both are
overwritten per run and written even when the gate fails. The CI job `bench` runs strict on Linux and uploads the
folder as the `bench-report` artefact.

Exit codes: `0` pass, `1` a budget is exceeded (or a required profile has no target, or a metric failed), `2`
configuration or usage error (unknown metric key, non-positive budget, bad `schemaVersion`, a warm budget without a
warm sample). A breach prints `FAIL profile=P metric=M value=V budget=B unit=U`.
A metric that could not run but is budgeted under `--strict` prints `value=NOT_RUN`. Gradle wraps the exit code: any
non-zero harness exit shows as Gradle exit 1; run `dev.blockwright.orchestrator.bench.BenchMain` directly for the exact
0/1/2 codes.

## Metrics

| Key | Meaning |
|---|---|
| `coldStartMs` | Process start to `READY` of the first client of the run (fresh JVM; the OS page cache is not dropped). For a real client `READY` is the agent's `joined`; the target's own setup (`prepare()`: resolving the client, downloading the Fabric runtime, starting the server) is not timed, so a cold cache adds no download to the first client. |
| `warmStartMs` | Median start of the later launches (clients 2..N plus `warmRuns` relaunches). |
| `pssMiB` | Proportional set size of a client and its descendants, worst client, measured with all clients up. |
| `cpuIdlePercent` / `cpuActivePercent` | CPU time of a client and descendants over the idle / active window, percent of one core, worst client. Active = `startLoad()` is on. |
| `screenshotFirstMs` | The first `screenshot()` round trip alone: it reloads the render assets and meshes the world once. |
| `screenshotP95Ms` | 95th percentile (nearest rank) of the `screenshot()` round trips 2..N (the first is `screenshotFirstMs`). |

PSS is read from `/proc/<pid>/smaps_rollup` (fallback: the sum of `/proc/<pid>/smaps`) and exists on Linux only. On
Windows and macOS it is reported `NOT_RUN` with a reason; there is no RSS substitute. A `NOT_RUN` metric is not
gated, except with `--strict`, where a budgeted `NOT_RUN` metric of a profile that ran fails (a non-required profile without a target stays `NOT_RUN`) (CI runs strict on Linux, so a broken probe
cannot pass silently).

The metrics of one run are measured in this order, with all clients up: screenshots, PSS, idle CPU, active CPU. The screenshots
come first so that PSS and CPU describe a client that has rendered, and the first frame is not skewed by a CPU window.

Some metrics are `NOT_RUN` by configuration rather than failure: both screenshot metrics when the profile sets
`"screenshots": 0`, `screenshotP95Ms` when it sets `1` (it needs at least 2; a P95 budget with fewer than 2 is a
configuration error, `screenshotFirstMs` needs at least 1), and `cpuActivePercent` when the client cannot generate load
(`BenchClient.supportsLoad` false: no real client can yet). A `logic` client takes no screenshot, so its budgets cover
`coldStartMs`, `warmStartMs`, `pssMiB` and `cpuIdlePercent` only; a `snapshot` client also `screenshotFirstMs` and
`screenshotP95Ms`.

## Budgets file

```json
{ "schemaVersion": 1,
  "profiles": { "stub": { "required": true, "clients": 2, "warmRuns": 2, "idleSeconds": 2, "activeSeconds": 2,
                          "screenshots": 10, "startTimeoutSeconds": 60, "budgets": { "pssMiB": 256 } } } }
```

Budgets are absolute ceilings per profile. A required profile without a bench target fails the gate; a non-required
one is reported `NOT_RUN`, also under `--strict`. The `stub` profile gates the harness itself (a stand-in child JVM), not the product; its
ceilings are generous. `logic` is not required (it needs the EULA flag) and has generous first ceilings (cold start
90 s, warm start 60 s, PSS 1024 MiB, idle CPU 100 %) to be tightened from the first CI numbers; `snapshot` is not required either (it needs the EULA flag and a display) and starts with generous ceilings (cold start
90 s, warm start 60 s, PSS 1536 MiB, idle CPU 100 %, first screenshot 90 s, later screenshots 10 s at P95; 1 client, 1 warm
run, 5 s idle window, 10 screenshots), also to be tightened from CI numbers; `live` is listed without budgets until a real target
exists. `screenshots` may be `0` (the metric is skipped), never
negative.

## Adding a profile

1. Implement `BenchTarget` (and `BenchClient`) for the real client; `ProcessBenchTarget` covers anything that speaks
   the line protocol `READY`, `SHOT` -> `SHOT ok`, `LOAD on|off`, `QUIT`. Setup that must not be timed goes into
   `prepare()`, whatever the target owns (a server) is released in `close()`, which `BenchMain` calls after the
   profile, also on failure. A real client must stop itself when the bench JVM dies without hooks (Gradle cancelling
   on Windows): `ChildProcessReaper` runs only on a normal JVM exit. `ClientBenchTarget` (via `ClientLauncher`) gets
   that from the agent's stdin and parent-pid watchdogs and also tracks each client in the reaper.
2. Register it in `BenchTargets.forProfile`.
3. Add its budgets to `perf/budgets.json`.

## Report schema

`BenchReport` (`schemaVersion` 1): `startedAt` (informational), `gitSha` (`GITHUB_SHA` or null), `os`, `arch`, `jdk`,
`cpus`, `strict`, `passed`, and per profile its configuration plus one entry per metric with `status`
(`PASS|FAIL|NOT_RUN`), `samples`, `aggregate`, `budget` and `reason`.
