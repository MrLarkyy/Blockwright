# Control protocol

The channel between the orchestrator and the Blockwright agent inside a client. The orchestrator asks the agent to act
or to report state; the agent reports events. The messages live in the `protocol` module (`ProtocolCodec`); the
golden strings in `ProtocolCodecTest` are the examples below.

## Transport and auth

A WebSocket. The orchestrator listens on `127.0.0.1` (port chosen by the OS), the agent connects to
`ws://127.0.0.1:<port>/agent`. The launcher passes the URL as `-Dblockwright.control.url` and a single-use token in the
environment variable `BLOCKWRIGHT_CONTROL_TOKEN` (never on the command line). The agent sends
`Authorization: Bearer <token>`; a missing or wrong token gets `401` before the upgrade, a token that was already used
`409`. The token is 128 random bits (32 hex characters), created per launch. A token whose launch was cancelled, timed
out, refused or already welcomed is forgotten at once and gets `401`; a connection admitted just before the launch was
cancelled is closed with 1000 (`launch cancelled`). The HTTP API on top of this channel is described in `http-api.md`.

One message is one text frame of JSON, at most 64 KiB. Binary frames close the channel with 1003, a larger frame with
1009. The JSON is strict: the `type` field names the message, unknown or missing fields are rejected.

## Handshake

1. The agent sends `hello` (within 10 s of the upgrade).
2. The orchestrator answers `welcome`, or `error` with `version_mismatch` and closes with 4001 when the versions
   differ (text: `agent speaks protocol X, orchestrator Y`).
3. Any other first message gets `error` with `handshake_required` and close 4000.

```json
{"type":"hello","version":6,"agentVersion":"0.1.0","minecraftVersion":"26.3","profile":"logic"}
{"type":"welcome","version":6}
```

## Requests (orchestrator to agent)

Each carries a number `id`; the reply carries the same `id`.

```json
{"type":"move_to","id":1,"x":1.5,"y":64.0,"z":-2.0,"tolerance":0.5,"timeoutTicks":200}
{"type":"look_at","id":2,"x":0.0,"y":70.0,"z":5.0}
{"type":"use","id":3}
{"type":"attack","id":4}
{"type":"chat","id":5,"message":"bw-hello"}
{"type":"command","id":6,"command":"list","feedbackTicks":20}
{"type":"suggest","id":30,"text":"gamemode "}
{"type":"get_player_state","id":7}
{"type":"get_loaded_chunks","id":8}
{"type":"get_visible_entities","id":9,"radius":64}
{"type":"get_current_screen","id":10}
{"type":"screenshot","id":40,"width":854,"height":480,"view":{"hud":false,"tabList":false,"screen":true}}
{"type":"screenshot","id":41,"width":640,"height":480,"view":{"hud":true,"tabList":true,"screen":true,"guiScale":2,"tooltipSlot":13}}
{"type":"screenshot","id":45,"width":854,"height":480,"view":{"hud":false,"tabList":false,"screen":true},"camera":{"mode":"free","x":1.5,"y":64.0,"z":-2.0,"relative":true,"yaw":90.0,"pitch":-30.0,"roll":15.0}}
```

| request | effect | reply |
|---|---|---|
| `move_to` | walks in a straight line: holds forward (and jump when blocked) and turns the yaw towards the point; arrival is within `tolerance` blocks (0.1-16.0, default 0.5) measured horizontally only, `y` is not checked; `timeoutTicks` 1-12000, default 200 | `done` on arrival; `move_failed` after `timeoutTicks`, after 40 ticks in which the distance did not shrink, or when the player leaves the world |
| `look_at` | turns the player's view to the point | `done` |
| `use` / `attack` | one use / attack press, as the key would | `done` |
| `chat` | sends a chat message: 1-256 characters, no control characters, no leading `/` | `done` |
| `command` | runs a command without the leading `/`, same limits, sent as the chat screen sends it (signed when the session has keys); `feedbackTicks` 0-200, default 20: how long to collect the server's system messages (see below); 0 answers `sent` at once | `command_result`; `busy` while another command's window is open; `not_in_world` when the player leaves during the window |
| `suggest` | completions of `text` (0-256 characters, no control characters, no leading `/`) from the client's command tree, also those the server completes (`ask_server`); one at a time; given up after 100 ticks | `suggestions`; `busy` while another `suggest` waits; `no_answer` after 100 ticks without an answer |
| `get_player_state` | | `player_state` |
| `get_loaded_chunks` | the chunks the client holds within its render distance (at most 24) of the player's chunk; empty once a dead player is removed (about one second after death), because the client drops its chunks then | `loaded_chunks` |
| `get_visible_entities` | entities other than the player within `radius` blocks (1-128, default 64), nearest first, at most 256; names are cut at 64 characters | `visible_entities` |
| `get_current_screen` | the open screen's class name and title (cut at 256 characters); answered also outside a world | `current_screen` |
| `screenshot` | renders one frame offscreen at `width` x `height` (16-3840 and 16-2160, default 854 x 480) showing what `view` asks for, from `camera` when given, only in the `snapshot` profile (see below) | `screenshot_taken`; `unsupported` in any other profile (checked before the world); `busy` while another capture runs; `not_in_world` when the player is not in a level or leaves during the capture; `no_tooltip` when the slot of `view.tooltipSlot` has no tooltip to draw; `camera_unavailable` when a free camera cannot be drawn from where it is |

Coordinates must be finite and within ±30,000,000. A request that breaks a limit gets `invalid_message` with its `id`.

## Replies (agent to orchestrator)

```json
{"type":"done","id":11}
{"type":"command_result","id":31,"status":"ok","feedback":[{"text":"Set own game mode to Creative Mode","key":"commands.gamemode.success.self"}]}
{"type":"suggestions","id":33,"start":9,"length":0,"suggestions":[{"text":"creative","tooltip":"Creative mode"},{"text":"spectator"}],"truncated":false}
{"type":"player_state","id":12,"name":"bot","uuid":"u-1","x":1.0,"y":2.0,"z":3.0,"yaw":90.0,"pitch":-5.0,"vx":0.0,"vy":-0.5,"vz":0.0,"onGround":true,"health":20.0,"food":18,"gameMode":"survival","dimension":"minecraft:overworld"}
{"type":"loaded_chunks","id":13,"chunks":[{"x":0,"z":-1}]}
{"type":"visible_entities","id":14,"entities":[{"id":5,"type":"minecraft:cow","uuid":"u-2","name":"Cow","x":1.0,"y":2.0,"z":3.0}]}
{"type":"current_screen","id":15,"screen":"TitleScreen","title":"Title"}
{"type":"current_screen","id":16}
{"type":"screenshot_taken","id":41,"width":640,"height":360,"bytes":1234,"frames":3,"framesTotal":17,"complete":true}
{"type":"error","code":"not_in_world","message":"no world","id":7}
{"type":"error","code":"unsupported","message":"screenshots need the snapshot profile","id":42}
{"type":"error","code":"version_mismatch","message":"x"}
```

`current_screen` has no `screen` while no screen is open. `error` has an `id` when it answers a request.

`command_result.status` is one of `sent`, `ok`, `failed`, `invalid_syntax`, `no_permission`, `no_feedback`; `feedback`
holds the system messages (not overlay) received during the window, in order, at most 32 of at most 256 characters each,
`key` being the first translation key of the message. The window closes 5 ticks after the last message once one came, or
after `feedbackTicks` ticks. The verdict reads the text, as the server sends no "command finished": a parse-error key with
the command's root in the client's command tree is `invalid_syntax`; an unknown-command answer for a root missing from that
tree (the server hides commands the player may not use, so this also fits a mistyped root) or Bukkit's permission text is
`no_permission`; a red first line is `failed`; any other feedback is `ok`; none is `no_feedback`. Every message received
during the window counts, whoever caused it. `suggestions` has at most 128 entries of at most 128 characters (`truncated`
when there were more); `start` and `length` mark the span of `text` an entry replaces.

## Screenshots

`view` says what is drawn over the world; it and each of its fields may be left out.

| field | default | meaning |
|---|---|---|
| `hud` | `false` | the in-game HUD: hotbar, title, action bar, boss bars, sidebar |
| `tabList` | `false` | the player list, as while its key is held; needs `hud` |
| `screen` | `true` | the open screen, such as a container menu, drawn as if no mouse were over it |
| `guiScale` | the client's own | at least 1; above 1 the image must still be 320 x 240 scaled pixels or more (`width / guiScale`, `height / guiScale`, rounded down) |
| `tooltipSlot` | none | the slot index in the open container screen whose tooltip is drawn, 0 or more; needs `screen`. `no_tooltip` when no container screen is open, the slot is missing, inactive or empty, or the cursor carries an item |

`camera` says where the picture is taken from; without it the client's own view is drawn, unchanged. The player does not
move or turn and nothing is sent to the server. The client's view is restored after the capture, also when it fails.

| field | default | meaning |
|---|---|---|
| `mode` | required | `first_person`, `third_person_back`, `third_person_front` (the client's own cameras) or `free` |
| `x`, `y`, `z` | none | required for `free`, refused otherwise: world coordinates within ±30,000,000, or with `relative` an offset of at most 256 per axis |
| `relative` | `false` | `free` only: `x` is right, `y` up and `z` forward from the player's eye, in the player's yaw |
| `yaw`, `pitch` | the player's | `free` only: degrees as in the game, ±360 and ±90 |
| `roll` | 0 | `free` only: ±180, positive tilts the camera clockwise as seen from behind it |
| `fov` | the client's own | any mode: the vertical field of view in degrees, 10-150 |

A `free` camera draws the player's body with its held items and no first-person hand; a camera inside the player's
bounding box draws no body. `camera_unavailable` when the chunk at the camera is not loaded on the client or the camera is
inside a block that blocks the view; the message names the reason and the position. A capture with a camera waits for two
rendered frames from it before it counts the world as meshed.

An image does not fit a text frame, so `screenshot_taken` only announces it: the PNG of request `id` is the file
`blockwright-screenshots/<id>.png` in the client's game directory, `bytes` long. The agent writes it to a temporary name
and moves it into place atomically, then replies; a capture dropped by a disconnect or by leaving the world deletes its
temporary file. The orchestrator never trusts a path from the agent: it derives the file from its own request `id` and the
client's run directory, reads it without following links, at most 32 MiB, checks that its size is `bytes` and deletes it
afterwards, whatever the outcome.

A capture runs on the client thread, one at a time. The first one in a client reloads the render assets and the loading overlay has to be gone before the
world counts as meshed. The whole capture is bounded by 100 s from the request (below the API's 120 s, so the answer, an image or an
error, always arrives first; the reload and the meshing stop at 80 s). Nothing is drawn during the reload. It then renders frames until the world is ready for 20 frames in a row, at most 300 frames or 80 s.
Ready means: the game's occlusion graph is settled, nothing is queued for meshing, and no visible section of the
received chunks is waiting to be meshed or uploaded, dirty, or still fading in (a section whose neighbour chunks the
client has not received and that has no mesh yet does not count). The frame for the image is rendered at the requested
size, and, because the resize rebuilds what is visible, the world has to be ready again for 2 frames in a row on the
same frame and time bound; a `free` camera is placed again on each of those waiting frames, so a `relative` one follows
a moving player. `complete` is `false` when either wait gave up. Limit: a section already meshed that is still being
recompiled after a block change counts as drawn, so a change made in the last frames before the shot can show the old
mesh with `complete` `true`. The frame is then read back and encoded on a separate thread (a
readback that takes more than 600 frames fails with `internal_error`). `frames` counts the frames rendered since the request
arrived, `framesTotal` all frames the client rendered since it started: between captures a snapshot client renders and
presents nothing, so `framesTotal` of one capture equals `framesTotal - frames` of the next. A reply is `internal_error` when the
image could not be read back or written.

## Events (agent to orchestrator)

No `id`; the agent sends them on its own.

```json
{"type":"joined","player":"bot"}
{"type":"disconnected","reason":"kicked"}
{"type":"disconnected","reason":"Failed to log in","key":"disconnect.loginFailedInfo"}
{"type":"screen_changed","screen":"InventoryScreen"}
{"type":"screen_changed"}
{"type":"stopping","reason":"control-closed"}
{"type":"system_message","text":"Set own game mode to Creative Mode","key":"commands.gamemode.success.self"}
{"type":"resource_pack_offered","id":"3f2b8c1e-5d44-4c1a-9a0e-7b1d2c3e4f50","url":"http://127.0.0.1:8080/pack.zip","hash":"da39a3ee5e6b4b0d3255bfef95601890afd80709","required":true,"prompt":"Please accept"}
{"type":"resource_pack_status","id":"3f2b8c1e-5d44-4c1a-9a0e-7b1d2c3e4f50","status":"failed_download","reason":"hash_mismatch"}
{"type":"resource_pack_removed","id":"3f2b8c1e-5d44-4c1a-9a0e-7b1d2c3e4f50"}
{"type":"resource_pack_removed"}
{"type":"level_loading","trigger":"login","dimension":"minecraft:overworld","dead":false}
{"type":"level_loading","trigger":"respawn","dimension":"minecraft:overworld","previousDimension":"minecraft:the_nether","dead":true}
```

`level_loading` says the client starts waiting for a new level: `trigger` is `login` (the login packet, the first or a
repeated one after a transfer) or `respawn`; `dimension` is the level entered, `previousDimension` (respawn only) the level
of the player the packet replaces, `dead` whether that player was dead. Both ids are 1-128 characters. The agent only
observes the two packets, once each, on the client thread; it classifies nothing (the orchestrator derives the cause).

`joined` is the first tick in a level with a player; `disconnected` the disconnected screen, after the join or before it (a refusal such as an online-mode server or a kick during login), with the first translation key in the reason as `key` when it has one; `screen_changed`
omits `screen` when the screen was closed; `stopping` says why the client is about to stop (the reasons of
`docs/client-launch.md`); `system_message` is every system message (not overlay, not player chat) the client received, text and
key cut at 256 characters, at most 8 per client tick (the rest are dropped; command feedback still gets them all).

Resource packs: `resource_pack_offered` is a server push (`id` a canonical lowercase UUID, `url` at most 256 characters and
without userinfo, `hash` at most 64, `required`, `prompt?` at most 256); the agent answers the server itself, by the policy
the launcher set with `-Dblockwright.resourcePackPolicy` (`accept`, `decline`, `fail_download`, `timeout`), and reports each
answer as `resource_pack_status` (`status` one of `accepted`, `downloaded`, `successfully_loaded`, `declined`,
`failed_download`, `invalid_url`, `discarded`, `failed_reload`; `reason?`, at most 64 characters of `[a-z0-9_]`, only on a
failure: `policy`, `too_large`, `timeout`, `hash_mismatch`, `redirect_refused`, `http_<code>`, `io_error`, `too_many_packs`). `resource_pack_removed` is the server
dropping one pack (`id`) or all (no `id`); it sends no status. A URL that is not http(s) or is malformed gets only
`invalid_url`, under every policy. Under `accept` the download runs on its own thread and only the answer goes through the client
thread; the body is read for its SHA-1 and never written or applied. At most 16 packs are pending per client; a push beyond
that is answered `accepted` then `failed_download` (`too_many_packs`). A result arriving after a disconnect, a removal or a
replacement of the same `id` is dropped without a status.

## Error codes

| code | meaning |
|---|---|
| `unknown_message` | the `type` is not one this version knows (carries the `id` when the frame has one) |
| `malformed` | not valid JSON for that type: missing, extra or mistyped field |
| `invalid_message` | valid JSON that breaks a limit above, or a message the agent does not accept (a reply or an event sent to it) |
| `not_in_world` | the request needs a level and a player and there is none (only `get_current_screen` works without) |
| `unsupported` | the request needs a profile that is not running (`screenshot` outside `snapshot`) |
| `no_tooltip` | the `screenshot` asked for the tooltip of a slot that has none to draw |
| `camera_unavailable` | the `screenshot` asked for a camera in a chunk the client has not loaded or inside a block |
| `busy` | 64 requests are already waiting, `screenshot` while another capture runs, `move_to` while a movement trace or another walk runs, `command` while another command's window is open, `suggest` while another waits |
| `move_failed` | the walk timed out, made no progress or lost the player |
| `no_answer` | a `suggest` got no answer within 100 ticks, or the completion failed |
| `internal_error` | the agent failed while serving the request; the message names only the exception class |
| `version_mismatch` | handshake: the protocol versions differ |
| `handshake_required` | handshake: the first message was not `hello` |
| `too_large` | a frame over 64 KiB was received, or the agent's reply would exceed 64 KiB (the error then carries the request's `id`) |

Errors do not close the channel, except in the handshake and for an oversized or binary frame (below).

## Close codes

| code | sent by | meaning |
|---|---|---|
| 1000 | both | normal: the orchestrator's `link.close()`, the agent's shutdown hook (`client stopping`, waits at most 1 s for the frame) or the agent refusing the handshake (`refused`) |
| 1003 | both | a binary frame was received |
| 1009 | both | a frame over 64 KiB was received |
| 4000 | orchestrator | the first message was not `hello` |
| 4001 | orchestrator | version mismatch |

The orchestrator reports a link as closed cleanly for 1000 and 1001 and as aborted for any other code or a lost
connection. The agent stops its client (`control-closed`) when an open channel is closed or lost, whatever the code.

## Threading

On the agent a request is queued (at most 64; beyond that `busy` is sent at once) and runs on the client thread at the
end of a client tick, in arrival order, so a reply to a request that finishes at once is sent in that order. `move_to`
is answered when the walk ends, `command` when its feedback window closes and `suggest` when its completions arrive (the future is only looked at on the client thread, in the tick), meanwhile other requests are served. Sends are serialised on both sides, so frames never
interleave. Actions go through the input layer (the key mappings, the player's view, chat and commands through the player's connection as the chat screen does),
never by writing the player's position, so the server sees what a person's client would send. A reply over 64 KiB is replaced by `too_large`; texts a server controls (entity
names, screen titles, kick reasons) are cut before they are sent. Events sent before the welcome are not sent at all.

## Versioning

`ProtocolVersion.CURRENT` is `6` (`screenshot` gained `view` and `camera`, and the `no_tooltip` and `camera_unavailable` error codes were added; at `5` `screenshot`, `screenshot_taken` and the `unsupported` error code were added; at `4` `level_loading` was added; at `3` the three `resource_pack_*` events were added; at `2`: `disconnected` gained `key` and is sent before the join too; `command` answers `command_result`, `suggest`, `system_message` and `no_answer` were added). Any change to a message, a field, an error code or a close code bumps it. Versions
are not compatible with each other: the handshake refuses a different one.
