# Task stack

`docker/compose.task.yml` is a throwaway environment for one task: an offline Paper test server and a headless
Blockwright client. Several stacks can run side by side, each as its own compose project (`blockwright-bw-<n>`) with its
own localhost ports, volumes and images. It is a development tool, not a published image.

## Services

| service | what it is | host port |
|---|---|---|
| `paper` | Paper 26.3 build 262, offline mode, 1 GB heap | `127.0.0.1:$BW_TASK_SERVER_PORT` |
| `api` | `blockwright serve` with its clients ([http-api.md](http-api.md)) | `127.0.0.1:$BW_TASK_API_PORT` |
| `cli` | one-shot `blockwright` command, used to run scenarios; `up` does not start it | none |

The API needs its bearer token on every request; the stack takes it from `BW_TASK_API_TOKEN`. `api` is healthy when an
authenticated `GET /v0/clients` answers 200, `paper` when this start has logged `Done` and port 25565 is open. `api`
does not depend on `paper`.

## The Minecraft EULA

The server runs only if you accept the [Minecraft EULA](https://aka.ms/MinecraftEULA), with `--accept-eula` on
`docker up` or `docker rebuild`. Without the flag only `api` starts, and `rebuild` removes a running `paper`. The server
container also checks for itself: unless `BW_TASK_ACCEPT_EULA` is exactly `true` it exits before it downloads or writes
anything.

## Commands

| command | effect |
|---|---|
| `docker up BW-<n> [--accept-eula]` | builds the CLI distribution and the images, starts the stack |
| `docker rebuild BW-<n> [--accept-eula]` | the same for a stack that already exists |
| `docker scenario BW-<n> <file>` | runs a scenario file against the stack |
| `docker down BW-<n>` | removes the stack's containers, volumes, networks and images |

With plain Docker Compose, from the repository root, after `./gradlew :cli:installDist` and with the three variables
set (the token is at least 32 characters of `A-Za-z0-9_-`):

```
docker compose -p blockwright-bw-1 --project-directory . -f docker/compose.task.yml up -d --build api
BW_TASK_ACCEPT_EULA=true docker compose -p blockwright-bw-1 --project-directory . -f docker/compose.task.yml up -d --build
docker compose -p blockwright-bw-1 --project-directory . -f docker/compose.task.yml down --volumes --rmi local --remove-orphans
```

The first line starts the API alone, the second the server as well (your acceptance of the EULA).

## Scenarios

`docker scenario BW-<n> docker/scenarios/join.yaml` needs a healthy `paper`. The file must lie inside the repository; it
is mounted read-only into a `cli` container and run with `--server paper:25565`. The exit code is that of
`blockwright run` ([scenarios.md](scenarios.md)): 0 passed, 1 failed, 2 invalid file, 3 error.

`console` and `op` steps do not work here: they need a server that the run itself manages. Give the scenario's client an
offline name of its own; the API's clients use `bot1`, `bot2`, ...

## Mojang files

Nothing from Mojang is in the repository or in an image. The server jar, the client and their libraries are downloaded
when a container runs, into the stack's volumes (`server-cache`, `client-cache`), which `down` removes. The world is in
the `world` volume.

`docker/check-images.sh blockwright-bw-<n>` reads every layer of the stack's images and fails on Mojang classes, a
server jar or an `eula.txt`.
