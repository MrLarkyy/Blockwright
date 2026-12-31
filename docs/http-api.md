# HTTP API v0

The orchestrator's HTTP and WebSocket API, the source of truth for the MCP server and the CLI. A session is one game
client from the pool that joins a server; actions and state queries are carried to the client over the control channel
(`control-protocol.md`). The machine-readable contract is `GET /v0/openapi.json` (OpenAPI 3.1, hand-written in
`orchestrator/src/main/resources/openapi/blockwright-v0.json`); a test keeps its (method, path) set and operation ids
equal to the routes and runs it through swagger-parser.

## Binding and token

`ApiServer` listens on `127.0.0.1`, port chosen by the OS unless `ApiConfig.port` says otherwise (`ApiServer.port`).
A host that is not loopback is refused unless `ApiConfig.allowNonLoopback` is set. `blockwright serve`
([cli.md](cli.md)) has no host option: it always listens on loopback.

Every request, the OpenAPI document, the WebSocket upgrade and unknown paths included, needs
`Authorization: Bearer <token>`. Anything else gets `401` with `WWW-Authenticate: Bearer` and the error body. The token
is 128 random bits (32 hex characters) unless the caller passes its own (at least 32 characters of `A-Za-z0-9_-`); it is
compared in constant time and never logged. A token in the query string is not accepted. There is no CORS support: a
web page cannot drive the API, and a browser cannot send the header on a WebSocket upgrade either; use a non-browser
client.

Request bodies are JSON, at most 64 KiB (`413 payload_too_large`, checked on the declared length and while reading).
Unknown fields are refused.

## Operations

| operationId | request | success |
|---|---|---|
| `getOpenApi` | `GET /v0/openapi.json` | 200 |
| `listClients` | `GET /v0/clients` | 200 `[{id, health, session?, pid?}]` |
| `createSession` | `POST /v0/sessions` `{server:{host,port}, username?, identity?, profile?, resourcePackPolicy?}` | 201 session, state `starting` |
| `listSessions` | `GET /v0/sessions` | 200, oldest first |
| `getSession` | `GET /v0/sessions/{sessionId}` | 200 |
| `endSession` | `DELETE /v0/sessions/{sessionId}` | 202, session ended as `released` |
| `moveTo` | `POST .../actions/move-to` `{x,y,z,tolerance?,timeoutTicks?}` | 200 `{"result":"done"}` |
| `lookAt` | `POST .../actions/look-at` `{x,y,z}` | 200 |
| `use`, `attack` | `POST .../actions/use`, `.../actions/attack` | 200 |
| `sendChat` | `POST .../actions/chat` `{message}` | 200 |
| `runCommand` | `POST .../actions/command` `{command, feedbackTicks?}` (0-200, default 20) | 200 `{result:"done", status, feedback:[{text,key?}]}` |
| `suggestCommand` | `POST .../actions/suggest` `{text}` (0-256 characters, no leading `/`) | 200 `{start, length, suggestions:[{text,tooltip?}], truncated}` |
| `getPlayerState` | `GET .../state/player` | 200 position, motion, health, mode, dimension |
| `getLoadedChunks` | `GET .../state/chunks` | 200 `{chunks:[{x,z}]}`, the chunks the client holds; empty about one second after death, when the client drops them |
| `getVisibleEntities` | `GET .../state/entities?radius=` (1-128, default 64) | 200 `{entities:[...]}` |
| `getCurrentScreen` | `GET .../state/screen` | 200 `{screen?, title?}`, empty object when no screen is open |
| `takeScreenshot` | `GET .../screenshot?width=&height=&format=&hud=&tabList=&screen=&guiScale=&tooltipSlot=&camera[...]=` (16-3840 x 16-2160, default 854 x 480; `png` default, or `webp`; the rest under Screenshots) | 200 the image (`image/png` or `image/webp`) |
| `listEvents` | `GET .../events?after=` (0 or more, default 0) | 200 `{events:[...]}`, the retained events after `seq` |
| `streamEvents` | `GET /v0/events?session=` (WebSocket) | 101 |

`...` is `/v0/sessions/{sessionId}`. A session has `id`, `server`, `username`, `uuid`, `identity`, `profile`, `resourcePackPolicy`, `state`, `createdAt`, `client`
and, once ended, `endReason` and `endDetail`. `username` defaults to a generated `bw_...` name (offline mode, 3-16
characters of `A-Za-z0-9_`); `profile` is `logic` (default), `reference` or `snapshot` (`client-launch.md`). Values the protocol
refuses (a tolerance outside 0.1-16, a chat line starting with `/`, ...) are `400`.

## Screenshots

`takeScreenshot` answers the bytes of the image, not JSON. Only a session of the `snapshot` profile can take one; any other
is `409 unsupported_profile` at once, without a request to the client. The client renders one frame offscreen at the
size (an out-of-range or non-numeric size, or a format other than `png` and `webp`, is `400`).

What is drawn over the world is chosen by query parameters; without them the HUD is hidden and an open screen is drawn.

| parameter | default | meaning |
|---|---|---|
| `hud` | `false` | the in-game HUD: hotbar, title, action bar, boss bars, sidebar |
| `tabList` | `false` | the player list; needs `hud` |
| `screen` | `true` | the open screen, such as a container menu, drawn as if no mouse were over it |
| `guiScale` | the client's own | at least 1; above 1 the image must still be 320 x 240 scaled pixels or more (`width / guiScale`, `height / guiScale`, rounded down) |
| `tooltipSlot` | none | the slot index in the open container screen whose tooltip is drawn, 0 or more; needs `screen`. `409 no_tooltip` when no container screen is open, the slot is missing, inactive or empty, or the cursor carries an item |

`camera` says where the picture is taken from, as one `camera[<field>]` query parameter per field
(`?camera[mode]=free&camera[x]=10&camera[y]=80&camera[z]=-4&camera[pitch]=30`). Without it the client's own view is drawn.
The player does not move or turn and nothing is sent to the server.

| field | default | meaning |
|---|---|---|
| `mode` | required | `first_person`, `third_person_back`, `third_person_front` (the client's own cameras) or `free` |
| `x`, `y`, `z` | none | required for `free`, refused otherwise: world coordinates within ±30,000,000, or with `relative` an offset of at most 256 per axis |
| `relative` | `false` | `free` only: `x` is right, `y` up and `z` forward from the player's eye, in the player's yaw |
| `yaw`, `pitch` | the player's | `free` only: degrees as in the game, ±360 and ±90 |
| `roll` | 0 | `free` only: ±180, positive tilts the camera clockwise as seen from behind it |
| `fov` | the client's own | any mode: the vertical field of view in degrees, 10-150 |

A `free` camera draws the player's body with its held items. In a chunk the client has not loaded or inside a block that
blocks the view it is `409 camera_unavailable`; the message names the reason and the position.

A flag other than `true` or `false`, a `camera` parameter that is unknown or not a number where one is needed, or a
combination that breaks a rule above, is `400`. The
first call of a session reloads the render assets and can take a minute; the call waits up to 120 s (`504 agent_timeout` after). One capture runs at a time per client
(`429 busy`); a player that is not in a world is `409 not_in_world`. `png` is what the client wrote; `webp` is transcoded
by the orchestrator and is `501 unsupported_format` where the codec has no native library.

Headers of the `200`: `Cache-Control: no-store`, `Blockwright-Frames` (frames rendered for this image),
`Blockwright-Frames-Total` (all frames the client rendered) and `Blockwright-Complete` (`true`: every visible section of
the received chunks was drawn and faded in; `false`: the world was still not ready at the give-up point, 300 frames or
80 s; `true` speaks only of the chunks the client had received, not of ones the server has not sent yet. Limit: a section already meshed that is still being recompiled after a block
change counts as drawn, so a change made in the last frames before the shot can show the old mesh with `true`). How the image travels from the client: `control-protocol.md`. The MCP tool
`take_screenshot` returns it as image content.

## Identity

`identity` says who joins; it replaces `username` (giving both is `400`). It is one of:

| body | meaning |
|---|---|
| `{"type":"offline","name":"bot_1"}` | an offline-mode player of that name (3-16 of `A-Za-z0-9_`), same as `username` |
| `{"type":"offline","pool":"bot"}` | the next free name `bot1`, `bot2`, ... (`pool` is 1-12 of `A-Za-z0-9_`; the counter counts up per prefix and is not reused while the API runs) |
| `{"type":"microsoft","account":"Notch"}` | a stored Microsoft account (`accounts.md`), by name or UUID |

Exactly one of `name`, `pool`, `account` goes with its `type`; anything else is `400`, as is an unknown account. The
session shows `identity` `{type, pool?, account?}` and the player `uuid` (the offline UUID for offline names).
A name already used by a live session on the same server is `409 identity_in_use`; it is free again when that session
ends. The access token of an account never appears in the API, the events, a process argument or a log.

A server that authenticates players refuses an offline identity before the join: the session ends at once as
`online_mode_required` (`endDetail` is the disconnect reason, for example the client's own `disconnect.loginFailedInfo`
text when it cannot authenticate), and the `disconnected` event, which carries the reason's first translation `key`,
precedes `session_ended`. Compatibility: a plain `username` already used by a live session on the same server, accepted
before, is now `409 identity_in_use`; a pre-join refusal now ends the session at once with the new `endReason`s and an
earlier `disconnected` event. A Microsoft identity that is refused, or whose stored sign-in cannot be
used, ends as `account_rejected`.

## Commands and suggestions

`runCommand` sends the command like the chat screen does and answers once the server's feedback has settled (5 ticks
without a new system message after the first) or `feedbackTicks` ticks have passed; `feedbackTicks` 0 answers `sent`
at once. `result` stays `done`; `status` is the verdict: `ok`, `failed`, `invalid_syntax`, `no_permission`,
`no_feedback` or `sent`. `feedback` holds the system messages received during the window (at most 32 lines of 256
characters, `key` is the first translation key). `no_permission` is the answer for a root command the client's
permission-filtered tree does not know, or a permission text from the server; a mistyped root can look the same.
A second command while one waits is `429 busy`. `suggestCommand` asks the client's command tree and the server for
completions of `text`; `start` and `length` mark the span they replace, at most 128 entries are returned
(`truncated` otherwise). The operations as scenario steps: [scenario-steps.md](scenario-steps.md).

## Errors

Every non-2xx answer is `{"error":{"code","message"}}`:

| status | code | when |
|---|---|---|
| 400 | `invalid_request` | bad path, query or body, an events request that is not a WebSocket upgrade, unknown field, invalid host, port, username or profile |
| 401 | `unauthorized` | missing or wrong token |
| 404 | `not_found` | unknown session or path |
| 405 | `method_not_allowed` | the path exists but not for this method |
| 409 | `identity_in_use` | a live session on the same server already holds that name or account, or a pool is used up |
| 409 | `session_not_ready` | the session has not joined yet |
| 409 | `not_in_world` | the client's player is not in a world |
| 409 | `unsupported_profile` | the session's client profile cannot take screenshots (only `snapshot` can) |
| 409 | `no_tooltip` | the slot of a screenshot's `tooltipSlot` has no tooltip to draw |
| 409 | `camera_unavailable` | a screenshot's free camera is in a chunk the client has not loaded or inside a block |
| 410 | `session_ended` | the session has ended |
| 413 | `payload_too_large` | body over 64 KiB |
| 422 | `move_failed` | the walk could not be completed |
| 429 | `busy` | the client is busy with another action |
| 500 | `internal_error` | a bug; the message names only the exception class |
| 501 | `unsupported_format` | the screenshot format cannot be produced on this platform (`webp` without its native codec) |
| 502 | `agent_error` | the agent answered with any other error (`internal_error`, `malformed`, `too_large`, ...) |
| 503 | `pool_full` | `maxClients` clients already run |
| 503 | `unavailable` | the server is shutting down |
| 504 | `agent_timeout` | no answer in time: 10 s, or `timeoutTicks * 50 ms + 10 s` for `moveTo`, `feedbackTicks * 50 ms + 10 s` for `runCommand`, 100 ticks + 10 s for `suggestCommand`; also the agent's `no_answer` (no suggestions within 100 ticks) |

Texts that come from the game server or the agent are cut at 256 characters.

## Sessions

`starting -> ready -> ended` (or `starting -> ended`). A session turns `ready` when its client's control channel is
up and the `joined` event arrived, not from the client's status lines. It ends once, with exactly one `session_ended`
event, for the first of these reasons:

| `endReason` | cause |
|---|---|
| `released` | `endSession`, or the API shutting down |
| `client_crashed` | the process exited or the control channel was lost without a release or a `stopping` event |
| `client_stopped` | the client announced `stopping` and closed the channel cleanly, or closed it on its own |
| `client_unresponsive` | `probeFailures` health probes in a row got no answer |
| `start_failed` | the launch failed, the client did not join within `startTimeout`, or it disconnected before joining (`endDetail` holds the reason) |
| `online_mode_required` | an offline identity was refused before joining because the server authenticates players |
| `account_rejected` | a Microsoft identity was refused by the server, or its account could not be used |

After the end the client is stopped (process tree killed, run directory removed) and its pool slot is free. Ended
sessions stay listed; the last 100 are kept.

## Resource packs

A server may push a resource pack at any time, also before the join. The client answers it by the session's
`resourcePackPolicy` (`createSession`, shown by `getSession`; default `accept`, an unknown value is `400 invalid_request`):

| policy | answers | result |
|---|---|---|
| `accept` | `accepted`, `downloaded`, `successfully_loaded` | the download is read for its SHA-1 only, then the pack counts as loaded |
| `decline` | `declined` | a server that requires the pack kicks the client; the session ends as `start_failed` before `ready` (Paper kicks on `declined` only, with the disconnect key `multiplayer.requiredTexturePrompt.disconnect`) |
| `fail_download` | `accepted`, `failed_download` (`detail: policy`) | nothing is fetched |
| `timeout` | `accepted`, then nothing | the server keeps waiting; the session stays `starting` until released, or until the start deadline (180 s by default) ends it as `start_failed` |

A URL that is not http(s) or is malformed gets only `invalid_url`, under every policy. Downloads are bounded: 250 MiB, 10 s to
connect, 60 s overall, 15 s without a byte, redirects only to http(s) and never from https to http; the failure `detail` is
`too_large`, `timeout`, `hash_mismatch` (a 40-hex hash the body does not match; any other hash is not checked, as in the
game), `redirect_refused`, `http_<code>` or `io_error`. At most 16 packs are pending per client; a 17th gets `accepted`, then `failed_download` with `too_many_packs`. A failed download does not get the client kicked (Paper kicks on `declined` only): the session still joins. The pack is never written to
disk and never applied, in either profile. The request carries the headers vanilla sends (`X-Minecraft-Username`, `-UUID`, `-Version`, `-Version-ID`, `-Pack-Format`, `User-Agent`), never a token. The events carry `pack` (the server's UUID), the status and the failure `detail`;
`resource_pack_removed` reports the server dropping a pack and sends no status.

Compatibility: a pack is now answered, with `accept` by default; before, the client sat on the prompt and a server that
required the pack never let it join.

## Client pool

`PoolConfig`: `maxClients` (4), `startTimeout` (180 s), `probeInterval` (15 s), `probeTimeout` (10 s),
`probeFailures` (2). The pool reserves a slot before the blocking start, so concurrent creates never run more than
`maxClients` clients. Health is `starting`, `healthy`, `unhealthy` (a probe went unanswered) or `stopping`. The probe
asks for the current screen; any answer, an agent error included, counts as healthy. Every control-channel token is
dropped from the endpoint as soon as its launch is welcomed, refused, timed out or cancelled.

`ApiServer.close()` stops the HTTP side (grace 100 ms, timeout 1 s), ends and stops every pooled client, then closes the
control endpoint.

## Events

`GET /v0/events` upgrades to a WebSocket (the `Authorization` header goes on the upgrade request); `?session=<id>`
limits the stream to one session. Every event is one JSON text frame; frames sent by the client are ignored.

```json
{"seq": 12, "type": "session_ended", "session": "<id>", "reason": "client_crashed", "detail": "..."}
```

`seq` grows by one per event, server-wide. `type` is one of `session_started`, `session_ready`, `session_ended`
(`reason`, `detail?`) and the agent's events with the session added: `joined` (`player`), `disconnected` (`detail`, `key?`: the first translation key of the disconnect reason; before the join it precedes `session_ended`),
`screen_changed` (`screen?`), `stopping` (`detail`), `system_message` (`message`, `key?`: a non-chat, non-overlay
server message the client received, at most 8 per tick), `resource_pack_offered` (`pack`, `url`, `hash`, `required`, `prompt?`),
`resource_pack_status` (`pack`, `status`, `detail?`), `resource_pack_removed` (`pack?`, absent: all) and `loading_screen` (`cause`, `dimension`, `previousDimension?`). Only the fields of the type are present.

`loading_screen` is published when the client starts waiting for a new level, from the login or respawn packet itself (a screen
that lasts less than a tick is not missed). `cause` is `join` (the first login of the session), `reconnect` (any later login:
a server transfer, a proxy switch), `dimension_change` (a respawn packet for another dimension than the player's),
`death_respawn` (a respawn in the same dimension while the player is dead) or `respawn` (any other respawn in the same
dimension; vanilla shows the loading screen for every respawn packet). `dimension` is the level entered, `previousDimension`
the level left, present on respawns only.

Each subscriber has a queue of 256 events. One that falls further behind is closed with code 1013 (try again later);
the others are not affected. The stream does not replay: a client reads `getSession` for the current state after it
connects.

`GET /v0/sessions/{sessionId}/events?after=<seq>` answers `{"events":[...]}` with the events of that session whose `seq`
is above `after`, oldest first, for clients that poll (the MCP adapter's `list_events`). The last 256 events of a
session are retained, and are dropped when the session leaves the list of kept ended sessions. An older `after` than
the retained window returns what is left, so a poller that falls more than 256 events behind misses the gap. An unknown
session is `404`, a negative or non-numeric `after` `400`.
