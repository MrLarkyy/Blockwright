# Blockwright

**Playwright for Minecraft: real clients, headless, scriptable.**

Blockwright runs the real Minecraft Java client without a window and lets any system drive it: walk, look, click,
open menus, accept resource packs, take screenshots and record clips — through scenarios, an HTTP/WebSocket API
or MCP. Test your server, plugins, resource packs and networks the way a player sees them.

Status: early development.

The Minecraft client is downloaded from Mojang at runtime into your local cache; Blockwright never ships it.
Blockwright is not an official Minecraft product and is not affiliated with Mojang or Microsoft.

## License

Blockwright is licensed under the [Apache License 2.0](LICENSE). Every package carries the notices of the third-party
software and the Java runtime it bundles. Nothing from Mojang is included.

## Build

Gradle runs on JDK 17 or newer; the JDK 25 toolchain is found locally or downloaded automatically. Modules: `protocol`, `launcher`, `agent`,
`orchestrator`, `mcp`, `cli`, `server-runner`.

```
./gradlew build
```

## MCP quick start

Download the archive for your system, extract it and register it; it needs no Java installation
([docs/cli.md](docs/cli.md)):

```
claude mcp add blockwright -- /path/to/blockwright/bin/blockwright mcp
```

From a source checkout use `./gradlew :cli:installDist` and `cli/build/install/blockwright/bin/blockwright` (needs
Java 25). Details, options and tokens: [docs/mcp.md](docs/mcp.md).

## Scenarios

```
blockwright run scenario.yaml --report-dir out
blockwright run scenario.yaml --paper 26.3 --plugin my-plugin.jar --accept-eula
```

The second form starts a throwaway Paper server with your plugin for the run; `--accept-eula` is your acceptance of the
[Minecraft EULA](https://aka.ms/MinecraftEULA).

A scenario is a YAML file that joins a server, runs steps and writes `result.json` and `junit.xml`; it fails on a
loading screen a healthy run does not have. Format and detector: [docs/scenarios.md](docs/scenarios.md); every command and exit code: [docs/cli.md](docs/cli.md).
`--repeat N` runs a test several times and calls it stable, unstable or failing, so a failure is never retried away.
Commented examples: [examples/README.md](examples/README.md).

Performance budgets and the benchmark harness: [docs/benchmark.md](docs/benchmark.md).

Downloaded client files go to `%LOCALAPPDATA%\blockwright\cache` (Windows), `~/Library/Caches/blockwright` (macOS)
or `$XDG_CACHE_HOME/blockwright`, else `~/.cache/blockwright` (Linux); never into the repository.
`./gradlew build` makes no network request; `./gradlew :launcher:integrationTest` (opt-in) downloads a real version from Mojang.

Paper test servers: see [docs/server-runner.md](docs/server-runner.md); their real-server test runs with
`./gradlew :server-runner:integrationTest -Pblockwright.acceptEula=true` (you accept the Minecraft EULA for that run).

A Docker image that downloads the client at runtime: [docs/docker.md](docs/docker.md).

A Docker stack with a test server and a headless client: [docs/task-stack.md](docs/task-stack.md).
