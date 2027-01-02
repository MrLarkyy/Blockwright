# Client launch

`launcher` starts the real Minecraft client, downloaded at runtime into the user's cache, with the Fabric loader and
the Blockwright agent (`agent`, a Fabric mod). Nothing from Mojang is part of Blockwright: the client, its libraries
and the Fabric loader runtime are fetched by the launcher and verified against their hashes.

```kotlin
val cache = CacheLayout(CacheLayout.defaultRoot())
JdkHttpTransport(DownloadPolicy()).use { transport ->
    val version = VersionResolver(cache, transport).resolve(ResolveRequest("26.3"))
    val client = ClientLauncher(cache, Downloader(transport)).launch(
        ClientLaunchConfig(
            version = version,
            agentJar = Path.of("agent/build/libs/agent-0.1.0-SNAPSHOT.jar"),
            profile = LaunchProfile.LOGIC,
            serverHost = "127.0.0.1",
            serverPort = server.port,          // an offline-mode server, e.g. from server-runner
            username = "bw1",
            artifactDir = Path.of("build/blockwright-artifacts/bw1"),
        ),
    )
    client.awaitJoined(180.seconds)            // fails fast with the client's reason when the server refuses
    val result = client.stop()                 // graceful: exit 0, the server logs "bw1 left the game"
}
```

The cache is shared by processes: concurrent resolves lock each entry with an OS file lock and transfer it once. A process waiting for a lock polls it (a blocking wait can fail on Linux with a false "Resource deadlock avoided"). The lock files live in `<cache>/locks/` (named by a hash of the entry's path), never beside a library, asset or jar.

### Refresh policy

A cached version JSON is reused without network while it is younger than the `RefreshPolicy` given to `VersionResolver` (`RefreshPolicy.DEFAULT`: 24 hours). Its age is the modification time of the `<id>.json.sha1` record, i.e. the last check against the version manifest. Once due, the resolve fetches the manifest once (a single attempt, never the cached manifest); when it lists another SHA-1 for the version, the new JSON replaces the cached one. `RefreshPolicy.NEVER` trusts the cache forever, `RefreshPolicy.ALWAYS` checks on every resolve, `RefreshPolicy.after(duration)` picks the period. The refresh is best effort: offline, or when the manifest or the new JSON cannot be fetched, the cached JSON is used (no error), and the next check waits for the policy again. The files a JSON names are still verified by SHA-1 on every resolve.

## Profiles

| profile | display | GPU | sound | render assets | use |
|---|---|---|---|---|---|
| `LOGIC` | none | no-op device | off | not loaded | correctness tests, bench `logic` |
| `REFERENCE` | real window | OpenGL | on | loaded | the parity baseline only |
| `SNAPSHOT` | hidden window (offscreen frame on request) | OpenGL | off | loaded at the first screenshot | screenshots over the API and in scenarios, bench `snapshot` |

All profiles run the same agent, `options.txt`, JVM heap and quick-play join; only the cuts differ.

### What `snapshot` does

`SNAPSHOT` needs a display, like `REFERENCE`: on Linux `DISPLAY` must name an X server with GLX (a virtual one such as
`xvfb-run -a -s "-screen 0 1280x720x24"` works; set `LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=llvmpipe` for Mesa's software
renderer), and without one the bench has no `snapshot` target. It keeps `logic`'s cuts of sound, particles, Realms
and the render-only reload listeners, but not the GPU cuts: the real OpenGL backend runs on a real window that is
hidden, so on Windows and Linux nothing shows on the desktop or taskbar and the client takes no focus (not verified on
macOS). A failed start of a `logic` or `snapshot` client opens no window either: the client exits and its session ends. While no
screenshot is being taken the frame is not rendered and no swapchain texture is acquired or presented, so an idle client costs about what a `logic` client
does. In `logic` and `snapshot` the physical mouse, keyboard and file drops are ignored and the cursor is never grabbed
or moved; input comes from the API. The first screenshot reloads the resource packs once with the render listeners registered (the client
then renders like `reference` from there on), waits until every visible section is drawn and renders one frame at the
requested size, with the HUD hidden unless the request's view asks for it (HUD, tab list, open screen, GUI scale and a
slot tooltip are set for that frame and put back after it). The control protocol side is in [control-protocol.md](control-protocol.md#screenshots), the HTTP side in
[http-api.md](http-api.md#screenshots). The agent property `blockwright.profile` is `snapshot`.

### What `logic` cuts

All cuts are in the agent, each a thin mixin that calls Kotlin, and are active only with `-Dblockwright.profile=logic`:

- **Window and display**: Minecraft 26.3 uses SDL3. Right before `SDL_Init` the agent selects SDL's `dummy` video and
  audio drivers, so a window exists without a display server, GL driver or audio device (Windows, Linux and macOS).
  The dummy driver creates no Cocoa application, so the agent also skips Minecraft's macOS window menu edit.
- **GPU**: Minecraft's backend list (`PreferredGraphicsApi.getBackendsToTry`) is replaced by the agent's
  `NoopGpuBackend`: a hidden dummy window and a `GpuDevice` that keeps sizes and formats but compiles no shader and
  draws nothing. The swapchain is never acquired, so nothing is presented.
- **Frame**: the frame loop keeps window updates, mouse handling (physical input is cut; API input is handled as in
  vanilla), picking and the frame limiter (60 per second), but
  `GameRenderer.extract` and `GameRenderer.render` do not run. A finished loading overlay is removed by the agent (in
  vanilla that happens during render-state extraction).
- **Resources**: reload listeners that only feed rendering or audio are not registered: everything in
  `net.minecraft.client.renderer`, `.sounds`, `.resources.model`, `.resources.palette`, `.gui.font`, `.particle` and the
  colour-map listeners. Languages, registries and other game data load as usual. Every lookup of `textures/`,
  `models/`, `blockstates/`, `items/`, `atlases/`, `sounds/` or `sounds.json` is counted (`assetReads`).
- **Sound**: the sound engine never loads its library.
- **Particles**: particles are not created (their sprites come from the atlases above).
- **Loading screen**: the level counts as loaded once the chunks under the player arrived (vanilla waits for the
  player's section to be compiled for rendering, which never happens).

Never cut: ticks, physics and movement prediction, the handling of API input, networking and anything else the server
sees (only physical input is cut). The parity test below checks it.

### JVM flags and options

All profiles: `-Xms256m -Xmx1G -XX:+UseSerialGC -XX:+UseCompactObjectHeaders -XX:-UsePerfData -Xss1m`;
`LOGIC` and `SNAPSHOT` add `-Djava.awt.headless=true`. The version's own JVM
arguments follow (natives, `-cp`), then Fabric's `KnotClient` main class, the version's game arguments with the
`is_quick_play_multiplayer` feature only (never demo mode or a custom resolution) and `--graphicsBackend opengl` (Vulkan
is never probed). Everything goes through an `@argfile` in the run directory: the classpath alone exceeds the Windows
command line limit.

`options.txt`: `renderDistance:2`, `simulationDistance:5`, `maxFps:60`, `enableVsync:false`,
`inactivityFpsLimit:minimized`, `pauseOnLostFocus:false`, `onboardAccessibility:false`, `skipMultiplayerWarning:true`,
`joinedFirstServer:true`, `tutorialStep:none`, `narrator:0`, `autoJump:false`, `realmsNotifications:false`,
`telemetryOptInExtra:false`, `soundCategory_master:0.0`.

Offline identity: the UUID is the one an offline server computes (`OfflinePlayer:<name>`), names are 3-16 letters,
digits or underscores. The access token is the non-secret `0`, and `minecraft.api.discovery.host` points at an
unreachable loopback URL, so the client never contacts Mojang services with it. The logic profile uses no external
asset objects: the run's assets directory is empty (Minecraft logs that the asset index is missing; the window icon
is not set).

Microsoft identity: with `ClientLaunchConfig.online` (an `OnlineAccess` from `Accounts.access`, see
`docs/accounts.md`) the client uses the account's name and UUID and `--userType msa`. `--accessToken` stays `0` in the
command and in `client.args`; the real token is only in the child environment. `minecraft.api.discovery.host` is then
not overridden (a loopback `servicesUrl` on the `OnlineAccess` is a test seam). Such a client cannot be combined with
`keepRunDir`, because the run directory would hold the account's options and logs.

### Agent properties

| name | set by | meaning |
|---|---|---|
| `blockwright.profile` | launcher | `logic`, `reference` or `snapshot` |
| `blockwright.parentPid` | launcher | the owning JVM, watched by the agent |
| `blockwright.statusToken` | launcher | prefix secret of the status lines |
| `blockwright.trace.out`, `blockwright.trace.script` | launcher | the movement trace (only with `trace`) |
| `blockwright.control.url` | launcher | `ws://127.0.0.1:<port>/agent` of the orchestrator's control endpoint (only with `ClientLaunchConfig.control`) |
| `BLOCKWRIGHT_CONTROL_TOKEN` (environment) | launcher | single-use bearer token for that endpoint; never on the command line |
| `blockwright.identity` | launcher | `offline` or `microsoft` |
| `blockwright.resourcePackPolicy` | launcher | `accept`, `decline`, `fail_download` or `timeout`: how the agent answers a server's resource pack (`http-api.md`); unset leaves the game's own handling |
| `BLOCKWRIGHT_ACCESS_TOKEN` (environment) | launcher | the Minecraft access token of a Microsoft account (only with `ClientLaunchConfig.online`); never in the arguments or `client.args` |

Without `control` the agent opens no connection. The protocol is in `docs/control-protocol.md`.

## Fabric runtime

The launcher build pins the Fabric loader and the libraries of its `fabric-loader-<version>.json` (sponge-mixin, ASM)
from Gradle's resolved `fabricRuntime` configuration into `fabric-runtime.json`: coordinates, SHA-1, size and
repository (`maven.fabricmc.net` for `net.fabricmc`, Maven Central otherwise). At launch each jar is downloaded into the
cache's `libraries/` with the usual limits and kept only when SHA-1 and size match; `DownloadPolicy` allows exactly
those two hosts besides Mojang's. `ClientLauncher.prepare()` does that download ahead of time (the bench calls it
before anything is timed); a launch after it only verifies the cached jars. Versions live in `gradle/libs.versions.toml` (`minecraft`, `fabric-loader`,
`sponge-mixin`, `asm`).

## Linux ARM64 natives

Version JSONs list LWJGL natives for x86_64 Linux only. On Linux ARM64 the launcher uses the stock LWJGL
`natives-linux-arm64` jars from Maven Central instead, pinned by the launcher build (`linux-arm64-natives.json`: path,
URL, SHA-1, size; `lwjgl` in `gradle/libs.versions.toml`) and cached and verified like the other libraries. They are
never part of a package. A version with another LWJGL version or module fails to resolve there, naming the library.

## Checks before launch

Before any download, file or process: the username, the agent jar (its `fabric.mod.json`, at most 64 KiB, must be the
Blockwright agent and depend on exactly the resolved version, e.g. `26.3`) and the JVM (read from its `release` file,
at least the version JSON's `javaVersion.majorVersion`). Versions with only legacy `minecraftArguments`, or with legacy
natives, are refused.

## Native libraries

The version's native libraries are unpacked at start into `natives/` of the client's own run directory, never into the
shared cache, so clients cannot overwrite each other's files; they are removed with the run directory. The temp folder
must therefore allow executing files (not mounted `noexec`).

## Status lines

The agent prints `BLOCKWRIGHT_AGENT <token> state=<state> key=value ...` on the client's stdout. The token is a
random 128-bit value the launcher creates for each launch and passes as `-Dblockwright.statusToken`; the launcher
accepts only console lines that start with the prefix followed by that token. Server text that reaches the console
(chat, a kick reason, also one with an embedded newline that starts a console line of its own) cannot know the token,
so it cannot complete `joined`, `traced` or any other state. Values never contain whitespace (replaced by `_`), so a
server's disconnect reason cannot forge a field either.

| state | when | fields |
|---|---|---|
| `starting` | Fabric pre-launch | `profile` |
| `joined` | first tick in a level with a player and no screen | `profile player video gpu sound assetReads soundLoadsBlocked skinLookupsBlocked` |
| `failed` | disconnected screen before the join, or Minecraft cannot create its window or GPU backend | `reason`, `key` (first translation key of the reason, when it has one) |
| `disconnected` | disconnected screen after the join | `reason`, `key` |
| `tracing` / `traced` | movement trace started / written | `script ticks` / `ticks file` |
| `alert` | Minecraft wanted to show a blocking error box | `reason` (the box's text) |
| `control` | the agent could not set up or complete its control connection: the url or token is missing or not a loopback `ws` url, or the orchestrator refused the handshake (followed by `stopping` with `control-refused`) | `error` (the text) |
| `stopping` | a stop was requested | `reason` (`stdin-closed`, `parent-exited`, `control-closed`, `control-unreachable`, `control-refused`), `skinLookupsBlocked` (the final count) |

`-Dblockwright.identity=offline|microsoft` tells the agent which identity the client runs with. With `offline` the
agent answers every skin lookup (`SkinManager.get`) with the default skin instead of asking the session service and
counts them in `skinLookupsBlocked` (a `joined` line may still show 0: the count is final in the `stopping` line, and a `logic` client never renders, so it never looks a skin up); only texture I/O is cut. With `microsoft` the launcher keeps `--accessToken 0` in the
arguments and the token reaches the client only in `BLOCKWRIGHT_ACCESS_TOKEN`, which a mixin on `Main.main` swaps into
the arguments in memory. In the `logic` profile the agent also answers the Realms feature-flag request (`RealmsClient.fetchFeatureFlags`) with an empty set, so the token never leaves for Realms.

A logic client reports `video=dummy gpu=Blockwright_headless sound=off assetReads=0`.

In both profiles Minecraft's blocking error boxes are not shown: nobody can click them in a client the launcher started,
so a box would hang it until the join timeout (seen under Xvfb, where no GLX visual matches). The box's text
becomes an `alert` line, and a window or GPU backend that cannot be created a `failed` line: `awaitJoined` fails at
once with Minecraft's reason, as it does when the client process exits.

Minecraft's OpenGL backend asks for an sRGB-capable framebuffer, which Mesa's software GLX (Xvfb, Xorg with the dummy
driver) never offers (`Couldn't find matching GLX visual`). Only after that window failed, in both launcher profiles,
the agent creates it once more without the sRGB request and reports it once as an `alert`; colours may differ, the
game does not. Where Minecraft's own window works nothing changes.

## Stopping and parent death

`ClientProcess.stop()` closes the client's stdin. The agent turns EOF into `Minecraft.stop()` on the client thread, so
the client disconnects and exits 0; after `stopTimeout` (30 s) the launcher kills the process tree. An interrupted
`stop()` skips the wait, still kills and cleans up and keeps the interrupt flag; `stop()` is idempotent. Without
`stop()`, a JVM shutdown hook kills the tree and removes the run directory. `ClientProcess.onExit()` completes with the
exit code (or `null` when it is unknown) once the process is gone, however it ended; the client pool watches it to end
the session of a crashed client.

When the owning JVM dies without hooks (Task Manager, `kill -9`, Gradle cancelling a bench on Windows), the client
stops itself: its stdin reaches EOF and a watchdog on `-Dblockwright.parentPid` fires (its own thread polls the parent
every 500 ms; never the JDK's process reaper thread, whose small stack overflows on Fabric class loading). Both go
through one `ShutdownCoordinator`; if the client does not exit within 10 s it halts with code 70.

A client launched with a control endpoint also stops when the channel fails, with the same graceful path:
`control-closed` (an open channel was closed or lost), `control-unreachable` (the connection could not be made) and
`control-refused` (the orchestrator refused the handshake, for instance a protocol version mismatch). On JVM shutdown
the agent sends close 1000 over the channel, waiting at most 1 s.

Its `blockwright-client-*` run directory in the temp folder is left behind at first. Each run directory records the
owning JVM and the client process (pid and start time) in `blockwright-owners`; the next `ClientLauncher.launch` in any
JVM removes every such directory whose owner and client are both gone. A directory without that record, a symbolic
link or another user's directory is never touched, and a still-locked one is tried again at the following launch. A directory kept with
`keepRunDir` is marked `kept` in that file and is never swept.

## Artefacts

`artifactDir/console.log` holds everything the client printed, `artifactDir/latest.log` Minecraft's own log. Each
console line is cut at 8192 characters (the rest is skipped, never buffered, and the line ends with
`[<n> more chars cut]`), and only the last 50 lines are kept in memory for error messages, so server text cannot grow
the launcher's heap. The run
directory (`options.txt`, the argfile, the game directory) is removed after the stop unless `keepRunDir` is set; on
Windows a directory still locked is kept and reported as `runDirKept`.

`ClientProcess.keepLog(target)` copies `console.log` with the launch's own tokens (status, control, access) replaced by
`***`; of a log over 10 MiB only the full lines of the last 10 MiB are copied, after one notice line. Take the copy after
the client has stopped, when the log is complete. `blockwright run` does so for failed clients
([scenarios.md](scenarios.md#running)).

## Movement trace and parity

`ClientLaunchConfig.trace = TraceRequest(path)` makes the agent play its built-in `walk-jump-strafe` script (110 ticks
of walking, jumping, strafing and sprinting through the real key mappings) from the first tick after the join with the
player on the ground, and write one line per tick: position relative to the start, velocity, ground contact and the
input the player saw. `MovementParityIntegrationTest` runs `REFERENCE` and then `LOGIC` on one flat server where every
player spawns on the same block, and requires identical velocity, ground contact and input and positions within 1e-9.

## Integration tests

```
./gradlew :launcher:integrationTest -Pblockwright.acceptEula=true
```

They start a real Paper server (the EULA is accepted only by this flag, for that run's temporary server), download the
client and the Fabric runtime into the cache next to the default one (`blockwright-it`, or
`-Dblockwright.it.cacheDir=<dir>`) and build the agent jar first. `HeadlessClientIntegrationTest` (join without
display, 30 s in the world, graceful stop, a refused join failing fast), `ClientParentDeathIntegrationTest` (the client
exits within 20 s after its parent is killed) and `MovementParityIntegrationTest` (needs a display for the reference:
skipped without one, unless `-Pblockwright.requireParity=true` makes that a failure; it compares `reference` with `logic` and with `snapshot`). The control channel is covered
by `AgentControlIntegrationTest` in the orchestrator (`./gradlew :orchestrator:integrationTest -Pblockwright.acceptEula=true`):
it drives a logic client through every request, closes the link and expects a graceful stop, stops the client and
expects its `stopping` event and a clean close (1000), checks that a dead player is answered without chunks, and expects a refused protocol version to stop the client. Without the EULA flag every one
of them is reported as skipped. In CI the `client-integration` job runs them on Windows x64, Linux x64, Linux ARM64 and
macOS ARM64, only on a manual `workflow_dispatch` with `accept_eula`; on Linux the reference runs on a virtual Xorg
display (dummy driver, every GLX configuration as a visual, `.github/xorg-dummy.conf`) with Mesa's llvmpipe software
renderer, using the sRGB fallback below. On all four platforms the job also runs the orchestrator's
`TwoClientScenarioIntegrationTest`, `UnstableScenarioIntegrationTest` and `ExampleScenariosIntegrationTest` without a
display. On Linux it then runs the orchestrator's
`SnapshotScreenshot*IntegrationTest` classes, `SnapshotFirstShotIntegrationTest`, `ScenarioScreenshotIntegrationTest`
and the `snapshot` bench on a private Xvfb (`xvfb-run`, falling back to the Xorg display when its GLX is unusable) and
uploads the screenshots. macOS runs no parity, snapshot or bench step.
