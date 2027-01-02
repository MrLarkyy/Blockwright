# Scenario steps

The catalogue of steps a scenario is made of. Each step is one operation of the HTTP API (`http-api.md`) or of the
server-runner library (`server-runner.md`); [scenarios.md](scenarios.md) binds them to YAML. The scenario
integration tests (`CommandScenarioIntegrationTest`, `PaperServerIntegrationTest`, `LoadingScreenScenarioIntegrationTest`,
`ScenarioScreenshotIntegrationTest`, `TwoClientScenarioIntegrationTest`) run exactly these operations against real Paper and a real client.

In a scenario file a step is a map with one key, the step kind (`command`, `chat`, `suggest`, `move_to`, `look_at`,
`console`, `op`, `wait`, `wait_for`, `expect_player`, `expect_screen`, `screenshot`, `sync`). In a file with `clients`
(see [scenarios.md](scenarios.md#several-clients)) a step also has a `client` key. The first table is the operations; the
second the steps of the file and their arguments.

| step | operation | arguments | result |
|---|---|---|---|
| `command` | API `runCommand` | `command` (no leading `/`), `feedbackTicks` 0-200 (default 20) | `status` `ok`, `failed`, `invalid_syntax`, `no_permission`, `no_feedback` or `sent`, plus `feedback` lines |
| `chat` | API `sendChat` | `message` (no leading `/`) | 200 once sent |
| `suggest` | API `suggestCommand` | `text` (0-256 characters, no leading `/`) | `start`, `length`, `suggestions`, `truncated` |
| `op` | runner `ServerProcess.op` | `name` (3-16 of `A-Za-z0-9_`) | `ConsoleResult` |
| `deop` | runner `ServerProcess.deop` | `name` | `ConsoleResult` |
| `console` | runner `ServerProcess.console` | `command`, one line, at most 1334 bytes in UTF-8 | `ConsoleResult`: `output`, `status` `OK`/`FAILED`/`INVALID`, `result` |
| `setup` | runner `ServerProcess.setup` | `ServerSetup`: `time`, `weather`, `gameRules`, `gameModes`, `teleports` | one `ConsoleResult` per command; stops at the first non-`OK` |
| `screenshot` | API `takeScreenshot` | `width` 16-3840, `height` 16-2160 (default 854x480), `snapshot` sessions only | the image |

| file step | arguments | what it does |
|---|---|---|
| `command` | `command`, `feedbackTicks` (0-200), `expect` (a status above) | runs the command as the player; with `expect`, any other status fails the step. A server that has just started or is busy can answer later than the default 20 ticks (`no_feedback`): raise `feedbackTicks`, which costs nothing when a reply comes, as the window closes shortly after it |
| `chat` | `message` | sends a chat line |
| `suggest` | `text`, `expect: {contains: TEXT}` | asks for suggestions; with `expect`, none containing the text fails the step |
| `move_to` | `x`, `y`, `z`, `tolerance` (0.1-16), `timeoutTicks` (1-12000) | walks to the point; fails if the client reports it did not arrive within `tolerance` before the timeout |
| `look_at` | `x`, `y`, `z` | turns the head to the point |
| `console` | `command`, `expect` (`OK`, `FAILED`, `INVALID`) | runs a server console command; needs `run --paper` or the library |
| `op` | `name` (default: the player) | makes the player an operator; needs `run --paper` or the library |
| `wait` | `ticks` (1-12000) or `seconds` (1-600) | pauses the script, 20 ticks to the second |
| `wait_for` | `event`, `where` (field: value, all must match), `timeoutSeconds` (1-600) | waits for an API event (`http-api.md`) seen since the previous step began; none in time fails the step |
| `expect_player` | `gameMode`, `dimension`, `near: {x, y, z, within}` | compares the player state with the values given |
| `expect_screen` | `screen` (full or simple class name) or `none: true` | compares the open screen |
| `screenshot` | `name` (1-64 of `A-Za-z0-9_-`, starting with a letter or digit; unique in the file ignoring case; no Windows device name), `width` (16-3840), `height` (16-2160) | writes what the client renders, without the HUD but with an open screen, to `images/<name>.png` in the report directory (default 854x480); `complete: true` in the result covers only the chunks received, not sections being recompiled ([Screenshots](http-api.md#screenshots)); needs `client.profile: snapshot`; a client that sends no image fails the step |
| `sync` | none (`sync: {}`) | every client waits here until all have arrived; names no `client`, only with `clients` |

`setup` expands to these console commands, in this order:

| part | command | values |
|---|---|---|
| game rule | `gamerule <name> <value>` | name `[a-z0-9_:]{1,64}`, value `[A-Za-z0-9_-]{1,16}` |
| time | `time set <time>` | `day`, `night`, `noon`, `midnight` or up to 8 digits |
| weather | `weather <clear\|rain\|thunder>` | the `Weather` enum |
| game mode | `gamemode <survival\|creative\|adventure\|spectator> <player>` | the `GameMode` enum, a valid player name |
| teleport | `tp <player> <x> <y> <z>` | finite numbers within 30 000 000, three decimals |

## Joining

A client joins with `createSession` (`identity` in `http-api.md`). `{"type":"offline","pool":"bot"}` gives the names
`bot1`, `bot2`, ... in order, so a scenario gets the same player names on every run against a fresh API. A server in
online mode answers an offline identity with the session end `online_mode_required`.

## Reading a result

`command` answers what the client heard from the server during the feedback window, not a server-side exit code: a
non-op player's `gamemode creative` is `no_permission` because the command is missing from the client's
permission-filtered tree (or the server answers with a permission text); a mistyped root command can look the same.
`console` is the authoritative verdict: it runs as the server console, so it needs no operator rights and its status
comes from the server itself. Use `op` before a `command` step that needs permission, and `setup` before the first
client step so the world is in a known state.

## Example

1. `setup`: `time day`, `weather clear`, `gamerule respawn_radius 0`.
2. client joins; `command` `gamemode creative` answers `no_permission` within about 11 s.
3. `op` the player; `command` `gamemode creative` answers `ok`; `getPlayerState` reports `gameMode: creative`.
4. `suggest` `gamemode ` lists `creative`.
5. `chat` a line; the server console shows it; `streamEvents` delivers `system_message` events.
