# Server runner

`server-runner` starts throwaway [Paper](https://papermc.io) test servers, alone or behind a
[Velocity proxy](#velocity-networks), for the plugins under test. It is a Kotlin
library (`dev.blockwright.serverrunner`); the CLI exposes a single server as
[`blockwright run --paper`](scenarios.md#a-server-for-the-run).

```kotlin
val server = PaperServerRunner().start(
    ServerRunConfig(
        version = "26.3",
        build = 262,                       // null: the newest STABLE build
        plugins = listOf(Path.of("build/libs/my-plugin.jar")),
        cacheRoot = userCache,             // e.g. the Blockwright cache directory
        artifactDir = Path.of("build/blockwright-artifacts/run-1"),
        acceptEula = userAcceptedTheEula,  // the user's explicit choice, never a default
    ),
)
server.onLine { println(it) }
val said = server.console("say hello")    // ConsoleResult: output, status OK/FAILED/INVALID, result
val result = server.stop()                 // logs stay in artifactDir
```

## The Minecraft EULA

A Paper server runs only after its operator accepts the [Minecraft EULA](https://aka.ms/MinecraftEULA). Blockwright
never accepts it for you: `ServerRunConfig.acceptEula` is `false` by default, and without `true` the runner throws
`EulaNotAcceptedException` before it requests anything from the network, writes a file or starts a process. With
`true` it writes `eula.txt` into that run's throwaway directory only; no system property, no shared directory.

## What a start does

1. Resolves the build from the PaperMC Fill v3 API (`fill.papermc.io`): the pinned build, or the newest `STABLE` one.
2. Downloads the jar from `fill-data.papermc.io` into `<cacheRoot>/paper/<version>/<build>/` and keeps it only when its
   size and sha256 match the Fill metadata. A pinned build that is already cached starts without any request.
3. Runs Paperclip once per cached build in patch-only mode into `<build>/bundler/`. Paperclip downloads the Mojang
   server jar from Mojang at that point, into the user's cache; Blockwright never ships it.
4. Creates a temporary run directory with `server.properties`, the plugins in `plugins/` and `eula.txt`.
5. Starts `java -jar <paper.jar> --nogui` and waits for Paper's `Done (...)! For help, type "help"` line.

Server-provided URLs are untrusted: only `https` on the two Fill hosts is followed (redirects included, at most 3),
metadata is capped at 4 MiB and 30 s, the jar at its declared size (hard maximum 256 MiB) and 10 min.

## Test server defaults

`online-mode=false`, `server-ip=127.0.0.1`, `server-port=<free loopback port>`, `enable-rcon=true` with
`rcon.port=<free loopback port>`, a random 128-bit `rcon.password` and `broadcast-rcon-to-ops=false`,
`management-server-host=127.0.0.1`, `enable-query=false`, `enforce-secure-profile=false`, `white-list=false` (Paper
would otherwise refuse every client). Other keys can be set with
`propertyOverrides`; `online-mode`, `server-ip`, `server-port`, `enable-rcon`, `rcon.port`, `rcon.password`,
`broadcast-rcon-to-ops` and `management-server-host` belong to the runner and are rejected (use `port` to pin the
port). RCON listens on loopback only; the password lives in the run directory's `server.properties` and in memory, and
is never logged, printed, put in a result or in a `toString`.

Every test server, alone or a network backend, has its bStats metrics off (`plugins/bStats/config.yml` in its run
directory).

## Console, op, deop and setup

`console(command)` runs one command over RCON and returns a `ConsoleResult(command, output, status, result, truncated)`.
The command is a single line of at most 1334 bytes in UTF-8 without control characters (otherwise
`IllegalArgumentException`; Paper reads one RCON packet of at most 1460 bytes, and the status wrapper takes the rest). The first call connects lazily and retries for up to 10 s while Paper opens the port; a
call reads for at most 10 s, the output keeps at most 64 KiB (`truncated`), calls are serialised. The end of a multi-packet reply is found by a marker request that goes out only after the first reply packet, because Paper reads one packet per read and drops the connection on a mismatch. After `stop()` a call
fails with `ServerRunnerException`, as does one in flight.

The status comes from vanilla itself: the command runs as `execute store success ... store result ... run <command>`
into the command storage `blockwright:console`, read back afterwards. `OK` means the command succeeded (`result` is its
numeric result), `FAILED` that it ran and reported failure (for example `tp NoSuchPlayer 0 64 0`), `INVALID` that it did
not parse or the server does not know it (`result` is `null`). The storage entry `blockwright:console` is a side effect
on the throwaway world. A command that a plugin implements through Bukkit may not run under `execute`; it then answers
`INVALID`.

- `op(name)` / `deop(name)`: `op` / `deop` for a name of 3-16 letters, digits or underscores.
- `setup(ServerSetup)`: `gamerule`, `time set`, `weather`, `gamemode` and `tp` commands built from validated parts
  (time `day`/`night`/`noon`/`midnight`/ticks, a `Weather`, game rule names and values, `GameMode` per player,
  `TeleportTarget` coordinates within 30 000 000), run in that order. It returns the results and stops at the first
  one that is not `OK` with `ServerSetupException` (`failed`, `completed`).

The steps a scenario can use are listed in [scenario-steps.md](scenario-steps.md).

## Stopping and artefacts

`stop()` sends `stop` to the console, waits `stopTimeout` (30 s), then kills the server and every descendant process.
An interrupted `stop()` skips the graceful wait, still kills and cleans up, and keeps the thread's interrupt flag.
Afterwards `artifactDir` holds `console.log` (everything the server printed) and `latest.log` (Paper's own log); the
run directory is removed unless `keepRunDir` is set (on Windows a directory still locked after the kill is kept and
reported as `runDirKept`).

If the owner never calls `stop()`, a JVM shutdown hook kills the server and its descendants without the graceful
wait, keeps `latest.log` and removes the run directory. A hard kill of the owning JVM (`kill -9`, Task Manager, a
crashed JVM) runs no hook: the server process and its `blockwright-paper-*` or `blockwright-velocity-*` run directory
in the temp folder are then left behind until the next Paper server start (a network start includes its backends). Each
run directory records the owning JVM and the server process (pid and start time) in `blockwright-owners`; a start that
passed the EULA gate first sweeps those whose owner is gone, kills a server that still runs with the recorded start
time and removes the directory. Every removal of a run directory retries for about 10 s while a dying server still
holds files; a sweep has that much for all directories together, and one still locked is left to the next start. Never
touched: a symbolic link, another user's directory, one without a readable
record, one kept with `keepRunDir` (marked `kept`), and one whose server start time is unknown. A hard kill in the
instant between the launch and its record leaves a server the sweep does not know.

A start that fails (early exit, e.g. a port taken in the meantime, or no ready line within `readyTimeout`, by default
5 minutes for Paper and 3 for Velocity) throws
`ServerStartException` with the last console lines (and the exit code of an early exit) and leaves no process behind.
Velocity does not exit when its port is taken, so its `Can't bind to` line fails the start at once.

Limits: Java is checked against the build's minimum only for the runner's own runtime; a custom `javaExecutable` is
not probed.

## Velocity networks

`VelocityNetworkRunner` starts a [Velocity](https://papermc.io/software/velocity) proxy with several Paper backends, for
server switches and proxy plugins. Other proxies are not supported.

```kotlin
val network = VelocityNetworkRunner().start(
    NetworkRunConfig(
        proxy = ProxyRunConfig(
            version = "4.4.1",
            build = 1,                     // null: the newest STABLE build
            plugins = listOf(Path.of("build/libs/my-proxy-plugin.jar")),
            cacheRoot = userCache,
            artifactDir = runArtifacts.resolve("proxy"),
        ),
        backends = listOf(
            NetworkBackend("lobby", ServerRunConfig(version = "26.3", cacheRoot = userCache,
                artifactDir = runArtifacts.resolve("lobby"), acceptEula = userAcceptedTheEula)),
            NetworkBackend("arena", ServerRunConfig(version = "26.3", cacheRoot = userCache,
                artifactDir = runArtifacts.resolve("arena"), acceptEula = userAcceptedTheEula)),
        ),
    ),
)
network.port                               // clients join 127.0.0.1:<port>
network.backend("arena").console("list")   // a ServerProcess, as above
val result = network.stop()                // the proxy first, then the backends
```

- Players join the first backend of the list; `/server <name>` switches. A name is `[a-z0-9][a-z0-9_-]{0,31}`, not
  `try`, and each member needs its own `artifactDir` (and its own `port` if pinned).
- The EULA flag is checked on **every** backend before anything is requested, written or started. Velocity itself has no
  EULA.
- A proxy plugin is a jar with `velocity-plugin.json`; other jars are refused before the start. The proxy jar is cached
  in `<cacheRoot>/velocity/<version>/<build>/` under the same download rules as Paper. It is fetched and its Java
  requirement checked before the first backend starts.
- Proxy and backends listen on loopback only, in offline mode, with modern player forwarding. The proxy's metrics are
  off.
- The forwarding secret is generated for each start and written only into files of the run directories
  (`forwarding.secret`, the backends' `config/paper-global.yml`); it is never logged, printed or put in an environment.
  `VELOCITY_FORWARDING_SECRET` and `PAPER_VELOCITY_SECRET` of the caller are removed from every started process. A
  member with `keepRunDir` keeps its run directory, and with it the secret, on disk until you delete it.
- A failed or interrupted start stops the members already started and removes their run directories. A member's
  `onLine` listener must not call the network's `stop()`. Without `stop()`, each member's own JVM shutdown hook ends it;
  what a hard kill of the owning JVM leaves (servers and their `blockwright-velocity-*` or `blockwright-paper-*`
  directories) is removed by the sweep of the next start ([Stopping and artefacts](#stopping-and-artefacts)).

## Integration test

The unit tests use a fake server and fixture JSON and never touch Paper or the network. The real end-to-end tests (one
Paper server, and a Velocity network; a real client switching backends is in `:orchestrator:integrationTest`) are
tagged `integration`. They are excluded from `./gradlew build` and run only when you accept the EULA for that run:

```
./gradlew :server-runner:integrationTest -Pblockwright.acceptEula=true
```

Without the property they are reported as skipped (the console and setup case runs against real Paper there). It needs network access to `fill.papermc.io`,
`fill-data.papermc.io` and Mojang; `-Dblockwright.it.cacheDir=<dir>` moves its cache (default
`server-runner/build/blockwright-cache`). In CI the `server-integration` job runs it only on a manual
`workflow_dispatch` with the `accept_eula` box ticked.
