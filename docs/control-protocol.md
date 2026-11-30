# Control protocol

The channel between the orchestrator and the Blockwright agent inside a client. The orchestrator asks the agent to act
or to report state; the agent reports events. The messages live in the `protocol` module (`ProtocolCodec`); the
golden strings in `ProtocolCodecTest` are the examples below.

## Transport and auth

A WebSocket. The orchestrator listens on `127.0.0.1` (port chosen by the OS), the agent connects to
`ws://127.0.0.1:<port>/agent`. The launcher passes the URL as `-Dblockwright.control.url` and a single-use token in the
environment variable `BLOCKWRIGHT_CONTROL_TOKEN` (never on the command line). The agent sends
`Authorization: Bearer <token>`; a missing or wrong token gets `401` before the upgrade, a token that was already used
`409`. The token is 128 random bits (32 hex characters), created per launch.

One message is one text frame of JSON, at most 64 KiB. Binary frames close the channel with 1003, a larger frame with
1009. The JSON is strict: the `type` field names the message, unknown or missing fields are rejected.

## Handshake

1. The agent sends `hello` (within 10 s of the upgrade).
2. The orchestrator answers `welcome`, or `error` with `version_mismatch` and closes with 4001 when the versions
   differ (text: `agent speaks protocol X, orchestrator Y`).
3. Any other first message gets `error` with `handshake_required` and close 4000.

```json
{"type":"hello","version":0,"agentVersion":"0.1.0","minecraftVersion":"26.3","profile":"logic"}
{"type":"welcome","version":0}
```

## Requests (orchestrator to agent)

Each carries a number `id`; the reply carries the same `id`.

```json
{"type":"move_to","id":1,"x":1.5,"y":64.0,"z":-2.0,"tolerance":0.5,"timeoutTicks":200}
{"type":"look_at","id":2,"x":0.0,"y":70.0,"z":5.0}
{"type":"use","id":3}
{"type":"attack","id":4}
{"type":"chat","id":5,"message":"bw-hello"}
{"type":"command","id":6,"command":"me waves"}
{"type":"get_player_state","id":7}
{"type":"get_loaded_chunks","id":8}
{"type":"get_visible_entities","id":9,"radius":64}
{"type":"get_current_screen","id":10}
```

| request | effect | reply |
|---|---|---|
| `move_to` | walks to the point: holds forward (and jump), turns the yaw towards it; `tolerance` blocks (0.1-16.0, default 0.5), `timeoutTicks` (1-12000, default 200) | `done` on arrival, `move_failed` on timeout or after 40 ticks without progress |
| `look_at` | turns the player's view to the point | `done` |
| `use` / `attack` | one use / attack press, as the key would | `done` |
| `chat` | sends a chat message: 1-256 characters, no control characters, no leading `/` | `done` |
| `command` | runs a command without the leading `/`, same limits | `done` |
| `get_player_state` | | `player_state` |
| `get_loaded_chunks` | chunks around the player, radius at most 24, as the client holds them | `loaded_chunks` |
| `get_visible_entities` | entities within `radius` (1-128, default 64), at most 256, nearest first | `visible_entities` |
| `get_current_screen` | | `current_screen` |

Coordinates must be finite and within ±30,000,000. A request that breaks a limit gets `invalid_message`.

## Replies (agent to orchestrator)

```json
{"type":"done","id":11}
{"type":"player_state","id":12,"name":"bot","uuid":"u-1","x":1.0,"y":2.0,"z":3.0,"yaw":90.0,"pitch":-5.0,"vx":0.0,"vy":-0.5,"vz":0.0,"onGround":true,"health":20.0,"food":18,"gameMode":"survival","dimension":"minecraft:overworld"}
{"type":"loaded_chunks","id":13,"chunks":[{"x":0,"z":-1}]}
{"type":"visible_entities","id":14,"entities":[{"id":5,"type":"minecraft:cow","uuid":"u-2","name":"Cow","x":1.0,"y":2.0,"z":3.0}]}
{"type":"current_screen","id":15,"screen":"TitleScreen","title":"Title"}
{"type":"current_screen","id":16}
{"type":"error","code":"not_in_world","message":"no world","id":7}
{"type":"error","code":"version_mismatch","message":"x"}
```

`current_screen` has no `screen` while no screen is open. `error` has an `id` when it answers a request.

## Events (agent to orchestrator)

No `id`; the agent sends them on its own.

```json
{"type":"joined","player":"bot"}
{"type":"disconnected","reason":"kicked"}
{"type":"screen_changed","screen":"InventoryScreen"}
{"type":"screen_changed"}
{"type":"stopping","reason":"control-closed"}
```

`joined` is the first tick in a level with a player; `disconnected` the disconnected screen after it; `screen_changed`
omits `screen` when the screen was closed; `stopping` says why the client is about to stop (the reasons of
`docs/client-launch.md`).

## Error codes

| code | meaning |
|---|---|
| `unknown_message` | the `type` is not a request this version knows (echoes the `id` when it has one) |
| `malformed` | not valid JSON for that type (missing, extra or mistyped field) |
| `invalid_message` | valid JSON that breaks a limit above |
| `not_in_world` | the request needs a level and a player and there is none yet (or any more) |
| `busy` | 64 requests are already queued, or `move_to` while a movement trace or another walk runs |
| `move_failed` | the walk timed out or made no progress |
| `version_mismatch` | handshake: the protocol versions differ |
| `handshake_required` | the first message was not `hello` |
| `too_large` | a frame over 64 KiB |

An error never closes the channel unless it belongs to the handshake.

## Close codes

| code | meaning |
|---|---|
| 1000 | normal: the orchestrator closed the link, or the agent's JVM shutdown hook (sent within 1 s) |
| 1003 | a binary frame |
| 1009 | a frame over 64 KiB |
| 4000 | handshake required: the first message was not `hello` |
| 4001 | version mismatch |

The orchestrator tells a clean close (1000, 1001) from an aborted one (anything else, or no close frame).

## Threading

Requests are queued on the agent (at most 64, beyond that `busy`) and run only at the end of a client tick, on the
client thread, in the order they arrived. Replies for requests that finish at once go out in that order; `move_to`
answers when it ends and other requests may be answered meanwhile. Sends are serialised on both sides. Actions use the
input layer (the key mappings and the player's view), never the player or the network directly, so the server sees what a
person would send. The agent opens no socket for the orchestrator to reach: only the one connection it makes.

## Versioning

`ProtocolVersion.CURRENT` is `0`. Any change to a message, a field, an error code or a close code bumps it. Versions
are not compatible with each other: the handshake refuses a different one.
