# Scenarios

A scenario is a YAML file that joins one server with one real client, or [several named ones](#several-clients), runs
steps and reports a result. Format version
0; the JSON Schema is `orchestrator/src/main/resources/scenario/scenario-v0.schema.json`. A file that does not match it
is refused before any client or server starts. Ready-made files to copy are in [examples/](../examples/README.md).

```yaml
scenario: 0
name: loading-screen
server: {host: 127.0.0.1, port: 25565}
client: {identity: {type: offline, pool: bot}, profile: logic, resourcePackPolicy: accept}
timeoutSeconds: 300
detectors: {loadingScreen: true}
steps:
  - command: {command: list}
  - wait_for: {event: system_message, timeoutSeconds: 30}
  - wait: {ticks: 10}
```

A `wait_for` sees the events that arrived since the step before it began, so it catches what that step caused (here the
server's answer to `list`), but not what happened before: wait for `joined` only in the first step.

## Fields

| field | meaning | default |
|---|---|---|
| `scenario` | format version, must be `0` | required |
| `name` | `A-Za-z0-9_.-`, 1-64 characters; names the reports | required |
| `server` | `host`, `port` (1-65535) of the server to join; `blockwright run --server` overrides it | one of the two is required |
| `client.identity` | `{type: offline, name: NAME}`, `{type: offline, pool: PREFIX}` or `{type: microsoft, account: NAME}` (see `accounts.md`) | `offline`, pool `bot` |
| `client.profile` | `logic`, `reference` or `snapshot` (see `client-launch.md`); `screenshot` steps need `snapshot` | `logic` |
| `client.resourcePackPolicy` | `accept`, `decline`, `fail_download` or `timeout` | `accept` |
| `clients` | instead of `client`: 1-4 named clients, each with the fields of `client` (below) | none |
| `timeoutSeconds` | the whole run, 1-3600; hitting it is an `error` | 300 |
| `detectors.loadingScreen` | judge loading screens (below) | `true` |
| `steps` | the steps, run in order | required |
| `parameters` | a table of rows; the file is run once per row ([Parameters](#parameters)) | none |

A step is a map with one key, the step kind (with `clients`, also a `client` key). The kinds, their arguments and what
each does against the API are in [scenario-steps.md](scenario-steps.md).

## Several clients

```yaml
scenario: 0
name: two-clients
server: {host: 127.0.0.1, port: 25565}
clients:
  alice: {profile: reference}
  bob: {profile: snapshot}
steps:
  - {client: alice, chat: {message: "hello ${player.bob}"}}
  - {client: bob, wait: {ticks: 10}}
  - {sync: {}}
  - {client: bob, screenshot: {name: meeting}}
  - {client: alice, expect_player: {gameMode: survival}}
```

- A client name is `A-Za-z0-9_`, 1-16 characters, starting with a letter; at most four. `client` and `clients` cannot
  both be written, and two clients cannot have the same fixed `name` or `account`.
- Every step except `sync` names its client with `client`. `sync: {}` names none and needs `clients`.
- Between two `sync` steps (and before the first, after the last) the clients run their own steps side by side, in the
  order of the file. No client starts a step after a `sync` until all have reached it.
- The first `wait_for` of a client after a `sync` also sees the events since the segment before that `sync` began, so
  it catches what another client caused there, even if this client ran other steps in between.
- A client has its own session, events and detectors. A step that does not pass stops the run: the other clients' running
  steps are `skipped`. A lost client ends the run in `error`, and every session is ended in every outcome.
- A chat line of another player is not an event yet, so assert what one client did through what the other can observe
  (for example its game mode or position).

## Parameters

`parameters` turns one file into one test per row:

```yaml
scenario: 0
name: greetings
server: {host: 127.0.0.1, port: 25565}
timeoutSeconds: 60
parameters:
  - {greeting: hello, ticks: 10}
  - {greeting: goodbye, ticks: 20}
steps:
  - chat: {message: "${param.greeting} from ${player}"}
  - wait: {ticks: "${param.ticks}"}
```

- 1-100 rows of 1-20 keys each; a key is `A-Za-z0-9_`, 1-32 characters, starting with a letter. A value is a string (at
  most 256 characters, no control characters), a number or a boolean. All rows have the same keys.
- `${param.KEY}` may appear in any string value except `scenario` and `name`. A string that is only the placeholder takes
  the value with its type (`"${param.ticks}"` above is a number); inside a longer string the value is written as text.
  A value is put in once: a `${...}` in it stays as written. Map keys are not replaced.
- Every row is checked before anything starts. A problem names its row, as in `row 2: ...`.
- A row is reported as `name[2: key=value, ...]`. Values appear in the output and reports: put no secrets in them.

The command line runs such files; the library loads them with `ScenarioLoader.loadCases`.

## Placeholders

`${player}` (the name the step's client joined with), `${player.NAME}` (the name of client `NAME`), `${server.host}` and
`${server.port}` may appear in the text arguments of steps. `${param.KEY}` is filled in from `parameters` when the file
is loaded. Any other `${...}` is invalid.

## Running

```
blockwright run FILE... [--server HOST:PORT] [--report-dir DIR] [--agent-jar PATH]
                        [--repeat N] [--until-failure] [--parallel N] [--max-clients N] [--max-memory MIB]
                        [--keep-passed] [--paper VERSION [--plugin JAR]... --accept-eula]
```

The command validates every file and row first, then starts the clients in this process, runs the steps and ends the
sessions in every outcome.

One file without `parameters`, run once, is a single run. Everything else (several files, rows, `--repeat` above 1) is a
batch of tests, each file or row being one test:

| option | meaning | default |
|---|---|---|
| `--repeat N` | runs every test N times, 1-1000 | 1 |
| `--until-failure` | stops repeating a test after its first run that did not pass; needs `--repeat` | off |
| `--parallel N` | runs at the same time, 1-16 | 1 |
| `--max-clients N` | clients alive at the same time, 1-16 | 4 |
| `--max-memory MIB` | memory the running clients may reserve | 75 % of the physical memory |
| `--keep-passed` | keeps the reports of passed runs too; needs `--report-dir` | off |
| `--paper VERSION` | starts a throwaway [Paper](server-runner.md) server of that version for this command; excludes `--server` | off |
| `--plugin JAR` | installs this plugin jar on that server; repeatable; needs `--paper` | none |
| `--accept-eula` | your acceptance of the [Minecraft EULA](https://aka.ms/MinecraftEULA), which `--paper` requires; Blockwright never accepts it for you | off |

- A test is `stable` when all its runs passed, `failing` when none did, else `unstable`. A failed run is never retried
  away: it counts.
- A run starts only after the clients it takes the place of have stopped.
- The memory limit is an estimate per client (1024 MiB for `logic`, 1536 MiB for the others), not a measurement. A test
  that needs more than the default runs alone; one that needs more than an explicit `--max-memory`, or more clients than
  `--max-clients`, is refused (exit 2).
- Two files with the same `name` (ignoring case) are refused.
- Runs that join one server under the same fixed `name` or `account` run one after the other. For parallel runs use
  pool identities and `${player}`: a fixed `bot1` can collide with the pool `bot`. One account written as its name in one
  file and as its UUID in another is not recognised as the same: files run in parallel must spell it the same way.
- A Paper or Spigot server reached over anything but `127.0.0.1` (another machine, a container) refuses a second join
  from one address within 4 s, and the run ends with `start_failed`. For parallel runs and for several clients set
  `settings.connection-throttle: -1` in its `bukkit.yml`; the task stack's server does.
- Ctrl+C starts no further run, closes every client (and the server of `--paper`) and writes no report, summary or
  verdict, for a single run as for a batch. It also removes the temporary server-log directory of `--paper`, and
  without `--report-dir` a single run that is stopped keeps no client log.

### A server for the run

```
blockwright run scenario.yaml --paper 26.3 --plugin build/libs/my-plugin.jar --accept-eula
```

The command starts an offline Paper server on loopback (the newest `STABLE` build of that version), waits until it is
ready, runs the scenarios against it in place of their `server` field, stops it and removes its run directory. The first
start downloads it; the exit code 2 means the command was refused (a bad plugin jar, a missing `--accept-eula`) and
nothing was started, 3 that the server did not start. A version other than the client's only warns.

- One server and one world serve all files, rows and repeats: what a run changes, the next one sees.
- `--max-memory` counts the clients only, not the server, whose heap is 1 GiB.
- The server's logs (`console.log`, `latest.log`) go to `<report-dir>/server/`. Without `--report-dir` they go to a new
  temporary directory, removed when every run passed and otherwise kept, with its path printed.
- A run that was hard-killed leaves its server; the next start removes it ([server-runner.md](server-runner.md#stopping-and-artefacts)).
  Its temporary `blockwright-server-logs-*` directory, the logs of a run that did not pass, stays in the temp folder,
  and so does the API's `blockwright-run*` directory with the client console logs: nothing sweeps either. The clients
  stop themselves, and a later client launch removes their `blockwright-client-*` run directories
  ([client-launch.md](client-launch.md)).

The `console` and `op` steps need that server: without `--paper` a file with them is invalid. A command that a plugin
implements through Bukkit may answer `INVALID` to `console` ([server-runner.md](server-runner.md#console-op-deop-and-setup)).

A file with a `screenshot` step needs `--report-dir`, which receives the images; without it the run is refused (exit 2)
before anything starts.

The exit codes are in [cli.md](cli.md#exit-codes). A run is `failed` when a step or an expectation did not hold or a
detector found something, and `error` when the run itself broke (timeout, client crash, lost event stream, no session).
The error of a session that ended carries its cause where one is known: `the session ended: start_failed (<cause>)`.

A run keeps the console log of each client whose session ended on its own (a failed start, such as a refused join, or a
crash) or had not joined when the run ended in `error`, and prints its path. A run that failed before a client process
was started names no log. The file is `client.log`, with `clients` `client-<name>.log`:

- with `--report-dir`: a single run writes it into that directory, a batch into the [run's directory](#batch-result);
- without it: into a new `blockwright-logs-*` directory in the temp folder, which is not removed. A batch puts all its
  logs there, each file name starting with the run's `t<NN>-<name>-r<NNN>-`.

A single run does not remove a log that an earlier failed run left in a reused `--report-dir`. A log holds at most about
the last 10 MiB of the console. Only the launch's own tokens are masked (`***`): chat and other server text stay as the
client printed them.

## Result

A batch writes other files, described [below](#batch-result). Without `--report-dir` no report is written: failures are
printed, and only the [client logs](#running) of failed clients are kept.

With `--report-dir` a single run writes two reports, `result.json` and `junit.xml`, next to any client log. Each `screenshot` step writes
`images/<name>.png` into the same directory when it runs, so images taken before a later failure are kept. Images left by
an earlier run are not removed; `result.json` lists only the ones of this run.

```json
{
  "scenario": "loading-screen",
  "status": "failed",
  "startedAt": "2026-12-01T10:00:00Z",
  "durationMs": 2500,
  "session": "s1",
  "player": "bot1",
  "detectors": ["loading_screen"],
  "steps": [{"index": 0, "kind": "wait", "status": "passed", "durationMs": 1500}],
  "findings": [{"detector": "loading_screen", "cause": "reconnect", "dimension": "minecraft:overworld", "seq": 9, "step": 0}],
  "images": [{"step": 1, "name": "lobby", "file": "images/lobby.png", "width": 854, "height": 480, "complete": true}]
}
```

`images` is always present, and empty without `screenshot` steps. `file` is relative to the report directory and uses
`/`. `complete` is `false` when a visible section of the received chunks was not drawn by the time the client gave up;
`true` does not cover chunks the server has not sent yet or sections still being recompiled
([Screenshots](http-api.md#screenshots)).

With `clients`, `session` and `player` are replaced by `clients`, one entry per client in declaration order:
`{"name": "alice", "status": "passed", "session": "s1", "player": "bot1", "detectors": ["loading_screen"]}`. A client is
`error` when it was lost, had an `error` step or had not joined when the run ended in `error`; `failed` with a `failed` step or a
finding; else `passed`. Steps (except `sync`), findings and images then carry `client`. A `sync` step is `passed` once
all have arrived, with the time between the first and the last arrival as its duration.

`status` is `passed`, `failed`, `error` or `skipped` (a step that was not run or was stopped because of another one).
Absent values are left out. A run is `failed` when a step failed or there is a finding, and `error` when the run could
not finish. The steps stop at the first step that does not pass.

JUnit mapping: one `testsuite` named after the scenario; a `testcase` per step (`<index> <kind>`, with `clients`
`<index> <kind> (<client>)`) that is a `failure`, an `error` or `skipped` as the step is; a `testcase` `detector <name>`
per detector that ran (with `clients` `detector <name> (<client>)`, per client), failing with one line per finding; a `run` testcase with the error when the run is `error` but no step is, so CI never reads it as green. Text
that came from a server or client is escaped, and characters XML 1.0 cannot carry are removed. Times are seconds with a
dot.

### Batch result

With `--report-dir` a batch writes:

- `summary.json`: `outcome` (`stable`, `unstable`, `failing` or `error`), the `options` used and per test its `title`,
  `values`, `verdict`, `runs`, `passed`, `failed`, `errors`, `failureRate` (0-1, share of runs that did not pass) and
  `entries` (`run`, `status`, `durationMs`, `message`, `evidence`).
- `junit.xml`: one `testsuite` per test (every row of `parameters` is its own), a `testcase` `run N` per run, `failure`
  or `error` as the run was, and for repeated runs a `testcase` `verdict` that fails unless the test is `stable`.
- `runs/t<NN>-<name>-r<NNN>/`: `result.json`, `junit.xml`, `images/` and any [client log](#running) of one run, kept for
  a run that did not pass and, with `--keep-passed`, for a passed one.

A repeated batch in the same directory clears a run's directory before using it and removes nothing else there.
`summary.json` names the directories of the latest batch.

## Detector: loading screens

The client announces every login and respawn packet; the session turns it into a `loading_screen` event
(`http-api.md`) with one of five causes. The detector flags the two that a healthy run does not have.

| cause | when | finding |
|---|---|---|
| `join` | the first login of the session | no |
| `dimension_change` | a respawn into another dimension | no |
| `death_respawn` | a respawn after death | no |
| `respawn` | a respawn into the same dimension while alive | yes |
| `reconnect` | a second login in the same session (a transfer or proxy switch) | yes |

A finding does not stop the run, but the run is `failed`. Findings carry `step`, the step that was running. A step can
wait for a cause on purpose: `wait_for: {event: loading_screen, where: {cause: reconnect}}`. Turn the detector off with
`detectors: {loadingScreen: false}`.

## Limits

The file is at most 256 KiB of UTF-8, one YAML document, with no duplicate keys, no recursive keys, at most 20 aliases
and only plain maps, lists and scalars (no tags). Problems are reported with the path of the offending value, such as
`/steps/2/wait_for/timeoutSeconds`.
