# MCP server

`blockwright mcp` lets an MCP client (Claude Code, an IDE, any agent) drive real clients through tools. It is a thin
adapter over the [HTTP API](http-api.md): the API stays the source of truth and every tool call is exactly one API request.

## Install and run

```
./gradlew :cli:installDist
cli/build/install/blockwright/bin/blockwright mcp
```

The launcher script needs Java 25 in `JAVA_HOME` or first on the `PATH`; an older JDK fails with
`UnsupportedClassVersionError`. It holds our agent (`agent/blockwright-agent.jar`)
and no Minecraft file: the client is downloaded into your cache the first time a session starts, so `mcp` itself starts
offline and needs no EULA.

Register it with Claude Code (stdio):

```
claude mcp add blockwright -- /path/to/blockwright/bin/blockwright mcp
```

## Commands

```
blockwright mcp [--http [--port N]] [--api-url URL] [--agent-jar PATH]
```

| Option | Meaning |
|---|---|
| (none) | stdio transport; an API is started in this process, on a loopback port with a generated token |
| `--http` | streamable HTTP on `127.0.0.1` (`/mcp`) instead of stdio; `--port N` picks the port (default: a free one) |
| `--api-url URL` | use an API that already runs instead of starting one; `https`, or `http` on a loopback host |
| `--agent-jar PATH` | the agent jar to launch clients with (default `agent/blockwright-agent.jar` of the distribution) |

Exit codes: `0` only when stdin closes in stdio mode (`--http` has no normal end and runs until stopped), `1` startup
failure (one line on stderr, never a token), `2` usage error (unknown option, bad value, `--api-url` without its
token). A stop by signal ends with the JVM's signal status (143 for SIGTERM, 130 for Ctrl+C) after everything is closed.

In stdio mode stdout carries JSON-RPC and nothing else; logs and messages go to stderr. Closing stdin (or SIGTERM)
stops the MCP server, then the API and every client it started.

## Tokens

Secrets are read from the environment only, never from the command line:

- `BLOCKWRIGHT_API_TOKEN`: the bearer token of the API behind `--api-url` (required with it).
- `BLOCKWRIGHT_MCP_TOKEN`: the bearer token of the `--http` transport (at least 32 characters of `A-Z a-z 0-9 _ -`).
  Without it a token is generated and printed once, with the URL, to stderr.

The HTTP transport binds loopback only, answers `401` without the token, and refuses a `Host` or `Origin` that is not a
loopback name with `403`. The request body limit of 64 KiB is checked against `Content-Length`; a chunked body carries
no length to check ahead and keeps the SDK's own 4 MiB cap.

## Tools

The tools are built when the server starts from the API's own `/v0/openapi.json`: every operation except
`getOpenApi` and the `streamEvents` WebSocket becomes a tool named after its operation id in snake case (`createSession`
becomes `create_session`, `listEvents` becomes `list_events`), with the path, query and body parameters as its
arguments. A new API operation therefore appears as a tool without a change here. An unknown argument is refused
(`invalid_arguments`) before any request is made. `create_session` takes `identity` (`{type, name | pool | account}`,
`http-api.md`) next to `username`; a Microsoft account must have been signed in with `blockwright account login` first. It also takes
`resourcePackPolicy` (`accept` by default, `decline`, `fail_download`, `timeout`; `http-api.md`), and `list_events` returns the
`resource_pack_*` events.

A 2xx answer becomes text content (a `image/*` answer becomes image content). Any other status is an error result
carrying the API's error body unchanged (`session_ended`, `busy`, `agent_timeout`, ...); an unreachable API is
`api_unreachable`. `run_command` takes `command` and an optional `feedbackTicks` (0-200) and answers `status` plus the `feedback` lines;
`suggest_command` takes `text` and answers the client's completions. `take_screenshot` takes `sessionId` and optional `width`, `height` and `format` (`png` or `webp`) and answers an image; only a session created with `profile: snapshot` can take one (`http-api.md`), any other is an `unsupported_profile` error result. Events are polled with `list_events` (the last 256
per session are kept); its `system_message` events carry the server's system messages.
