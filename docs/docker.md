# Docker image

`docker/client/Dockerfile` builds an image with the `blockwright` command, its bundled Java runtime and software
rendering (Xvfb and Mesa llvmpipe, no GPU). The image holds nothing from Mojang: the client is downloaded when a
container runs, into the `/cache` volume. There is no server inside, and the image accepts no EULA and passes no EULA
flag: [`run --paper`](scenarios.md#a-server-for-the-run) needs `--accept-eula` from you, as everywhere.

## Build

Download the Linux archive for your architecture (`linux-x64` for amd64, `linux-arm64` for ARM64) into a folder that
holds only that archive, then, from the repository root:

```
docker build --build-context dist=<folder> -t blockwright docker/client
```

In Git Bash on Windows, set `MSYS_NO_PATHCONV=1` for the `docker` commands below, or container paths are rewritten.

## Run a scenario

```
docker run --rm --stop-timeout 60 -v blockwright-cache:/cache -v "$PWD/scenario.yaml:/scenario.yaml:ro" \
  blockwright run /scenario.yaml --server my-server:25565
```

The server must be reachable from the container. The exit code is that of `blockwright run`
([cli.md](cli.md#exit-codes)); an unusable `/cache` or display is an error too.
The first run downloads the client; later runs with the same volume use it.

The [client log](scenarios.md#running) of a failed run goes into the container's temp folder, which `--rm` deletes. To
keep it, mount a directory writable by uid 10001 and pass it as `--report-dir` (`-v "$PWD/reports:/reports"`,
`--report-dir /reports`).

## Serve the HTTP API

The API ([http-api.md](http-api.md)) listens on the container's loopback only, unless you expose it:

```
docker run -d --name blockwright --stop-timeout 60 -v blockwright-cache:/cache \
  -e BLOCKWRIGHT_API_TOKEN -e BLOCKWRIGHT_API_EXPOSE=true -p 127.0.0.1:8080:8080 blockwright serve
```

`-e BLOCKWRIGHT_API_TOKEN` passes the variable of your shell by name, so the value is not in the command line;
`--env-file` works too. Without a token one is generated and printed in the container log. Every request needs
`Authorization: Bearer <token>`. The API speaks plain HTTP: publishing on `0.0.0.0` sends the token in clear text over
the network, so publish on `127.0.0.1` or put a TLS proxy in front.

The container is healthy while the display is up and the API asks for the token.

A `snapshot` session takes screenshots (`GET /v0/sessions/{id}/screenshot`). WebP is `501 unsupported_format` on ARM64;
PNG works everywhere.

## MCP over stdio

```
docker run -i --rm --stop-timeout 60 -v blockwright-cache:/cache blockwright mcp
```

Register that command in your MCP client ([mcp.md](mcp.md)).

## Reference

| volume | holds |
|---|---|
| `/cache` | the downloaded client, libraries and assets |

| container port | what |
|---|---|
| 8080 | the HTTP API, only with `BLOCKWRIGHT_API_EXPOSE=true`; `serve` takes no `--port` |

| environment variable | meaning |
|---|---|
| `BLOCKWRIGHT_API_TOKEN` | the API token, at least 32 characters of `A-Za-z0-9_-`; generated if unset |
| `BLOCKWRIGHT_API_EXPOSE` | `true` publishes the API on port 8080; unset, empty or `false` keeps it inside; anything else fails |
| `BLOCKWRIGHT_OPTS` | extra JVM options of the `blockwright` process |

- The container runs as uid 10001. A bind mount used as `/cache` must be writable by it.
- Stopping can take up to 30 s while clients leave; Docker kills after 10 s by default, hence `--stop-timeout 60`.
- Allow about 3 GB of memory for one client.
- Microsoft accounts are not supported in the image: it has no Secret Service to store the sign-in
  ([accounts.md](accounts.md)).

`docker/check-images.sh --image blockwright` checks that no layer holds a Mojang file ([task-stack.md](task-stack.md)).
