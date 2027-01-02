# Command line

`blockwright` is one program with a few commands. This page is the authority on how to install it, what each command
does and which exit code means what; the other pages link here instead of repeating the codes.

## Install

Download the archive for your system, built by CI on that system:

| system | archive |
|---|---|
| Windows x64 | `blockwright-VERSION-windows-x64.zip` |
| Linux x64 | `blockwright-VERSION-linux-x64.tar.gz` |
| Linux ARM64 | `blockwright-VERSION-linux-arm64.tar.gz` |
| macOS ARM64 (Apple silicon) | `blockwright-VERSION-macos-arm64.tar.gz` |

There is no package for Intel Macs. Extract it anywhere and run `bin/blockwright` (`bin\blockwright.bat` on Windows).
It carries its own Java 25 runtime in `runtime/`: **no Java installation is needed**, and the launcher ignores
`JAVA_HOME` and `PATH`. The client's own JVM is the same runtime.
It holds our agent (`agent/blockwright-agent.jar`) and no Minecraft file: the client is downloaded into your cache the
first time a session starts.
Its root holds `LICENSE`, `THIRD-PARTY-NOTICES.txt` and `licenses/`; the Java runtime's own notices are in `runtime/legal/`.

```
blockwright --version
```

Developers can build the bundle with `./gradlew :cli:bundledDistZip` or `:cli:bundledDistTar` (it links the runtime of
the system it is built on), or the plain distribution with `./gradlew :cli:installDist`
(`cli/build/install/blockwright/bin/blockwright`); that script needs Java 25 in `JAVA_HOME` or first on the `PATH`.

Extra JVM options go in `BLOCKWRIGHT_OPTS` (for example `-Xmx2g`).

On both ARM64 packages `webp` screenshots answer `501`; use `png` ([HTTP API](http-api.md#screenshots)).

### macOS

- `logic` is the headless profile: it opens no window and uses no audio device. Running it with nobody logged in is not
  tested.
- `reference` opens a real window and `snapshot` a hidden one; both need a logged-in desktop session. CI does not test
  them on macOS, and the movement parity test does not run there. `snapshot` ignores the physical mouse and keyboard
  ([client launch](client-launch.md#what-snapshot-does)).
- The benchmark reports memory (PSS) as `NOT_RUN`, because only Linux provides it ([benchmark](benchmark.md)).
- The package is not signed or notarised by us. macOS may refuse to start a copy downloaded with a browser; remove the
  quarantine mark from the extracted folder with `xattr -dr com.apple.quarantine <extracted folder>`.

## Commands

| command | does |
|---|---|
| `run FILE... [--server HOST:PORT] [--report-dir DIR] [--agent-jar PATH] [--repeat N] [--until-failure] [--parallel N] [--max-clients N] [--max-memory MIB] [--keep-passed] [--paper VERSION [--plugin JAR]... --accept-eula]` | runs scenarios ([scenarios.md](scenarios.md#running)) and reports the results; `--report-dir` is required when a scenario has `screenshot` steps |
| `serve [--port N] [--agent-jar PATH]` | serves the [HTTP API](http-api.md) of this process until stopped |
| `mcp [--http [--port N]] [--api-url URL] [--agent-jar PATH]` | the [MCP tools](mcp.md) over stdio or loopback HTTP |
| `account login [--client-id ID] \| list \| remove NAME_OR_UUID` | the Microsoft accounts ([accounts.md](accounts.md)) |
| `help`, `--help`, `-h` | prints the usage on stdout |
| `--version`, `version` | prints `blockwright VERSION (client MC_VERSION, Java V at JAVA_HOME)` on stdout |

When a client's session failed, `run` keeps its console log and names it: `blockwright: client log: PATH` on stderr for
a single run, `  client log: PATH` under the run's line on stdout in a batch (`client log (NAME)` with several clients,
`client log could not be kept` when the copy failed). Where the file goes: [scenarios.md](scenarios.md#running).

`serve` listens on `127.0.0.1` only and always wants the bearer token. The token is read from `BLOCKWRIGHT_API_TOKEN`
(at least 32 characters of letters, digits, `_`, `-`); without it one is generated and printed once on stderr, together
with the URL:

```
blockwright: API at http://127.0.0.1:PORT
blockwright: API token for this run: TOKEN
```

A supplied token is never printed. `--port` defaults to 0 (any free port).

## Exit codes

| command | 0 | 1 | 2 | 3 | 4 |
|---|---|---|---|---|---|
| `run` | every run passed | a test failed | invalid file or usage, `--paper` without `--accept-eula`, bad plugin jar; nothing started | error: a run itself broke, or the server of `--paper` did not start | a test is unstable: it passed some runs and not others |
| `serve` | stopped by Ctrl+C or SIGTERM | startup failure (agent jar missing, port in use) | usage error | | |
| `mcp` | stdin closed (stdio), or stopped by Ctrl+C or SIGTERM (`--http`) | startup failure | usage error | | |
| `account` | done | failed | usage error | | |
| `help`, `--version` | always | | | | |
| no command, unknown command | | | usage on stderr | | |

With several runs the worst one decides: any run in `error` is 3, else any failing test (no run passed) is 1, else any
unstable test is 4, else 0.

A startup failure prints one line on stderr and never a token. Everything the command opened (the API, every client)
is closed before it exits.

A process killed without a signal handler (SIGKILL on Linux, `TerminateProcess` on Windows) has the status the
operating system gives it, and nothing is closed by us.

## Stopping

`serve` and `mcp --http` stop on the first Ctrl+C (INT) or SIGTERM: they close the API and its clients, then exit 0. A
second signal while closing is passed on to the JVM's own handler: the JVM exits with the signal status (130 for
Ctrl+C, 143 for SIGTERM) once the close in progress has finished, because its shutdown hook waits for it. `mcp` in stdio
mode ends when stdin closes.

`run` on Ctrl+C or SIGTERM closes its clients and, with `--paper`, the server (also one that is still starting), writes
no verdict and exits with the signal status.

On Windows Ctrl+C in a console reaches the JVM through `blockwright.bat` as INT, and cmd asks `Terminate batch job
(Y/N)?`: the close runs at once, but the exit code reaches the caller only after the question is answered, and
answering `Y` makes cmd report `-1073741510` (0xC000013A, `STATUS_CONTROL_C_EXIT`) instead of 0. Stopping from
another process with `taskkill` without `/F` does not run the close path reliably; prefer Ctrl+C in the console.
