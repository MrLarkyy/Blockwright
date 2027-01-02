# Task stack

`docker/compose.task.yml` is a throwaway development environment: an offline Paper test server and a headless
Blockwright client. Several stacks can run side by side, each as its own compose project with its own localhost ports,
volumes and images. It is a development tool, not a published image. Its client is the `task` target of
`docker/client/Dockerfile`; the `release` target of the same file is the image of [docker.md](docker.md).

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

The server runs only if you accept the [Minecraft EULA](https://aka.ms/MinecraftEULA), by setting
`BW_TASK_ACCEPT_EULA=true`. The server container checks for itself: unless the variable is exactly `true` it exits before
it downloads or writes anything.

## Commands

Run them from the repository root, after `./gradlew :cli:installDist` and with `BW_TASK_API_TOKEN` (at least 32
characters of `A-Za-z0-9_-`), `BW_TASK_API_PORT` and `BW_TASK_SERVER_PORT` set. `blockwright-task` is the project name;
give each stack its own name and ports.

```
# the API alone
docker compose -p blockwright-task --project-directory . -f docker/compose.task.yml up -d --build --wait api
# the server as well (your acceptance of the EULA)
BW_TASK_ACCEPT_EULA=true docker compose -p blockwright-task --project-directory . -f docker/compose.task.yml up -d --build --wait
# remove containers, volumes, networks and images
docker compose -p blockwright-task --project-directory . -f docker/compose.task.yml down --volumes --rmi local --remove-orphans
```

An image that a later `--build` replaced stays behind untagged. Remove those with
`docker image prune --filter label=com.docker.compose.project=blockwright-task`.

## Scenarios

With a healthy `paper`, a scenario runs in a one-shot `cli` container, with the file mounted read-only:

```
docker compose -p blockwright-task --project-directory . -f docker/compose.task.yml run --rm \
  -v "$PWD/docker/scenarios/join.yaml:/scenario.yaml:ro" cli run /scenario.yaml --server paper:25565
```

In Git Bash on Windows, set `MSYS_NO_PATHCONV=1` for this command, or `/scenario.yaml` is rewritten to a Windows path.

The exit code is that of `blockwright run` ([cli.md](cli.md#exit-codes)).

`console` and `op` steps do not work against the stack's server: they need a server that the run itself manages
([`run --paper`](scenarios.md#a-server-for-the-run)). `screenshot` steps and the
`snapshot` and `reference` profiles do not work either: the client image has no X server. Give the scenario's client an
offline name of its own; the API's clients use `bot1`, `bot2`, ...

## Mojang files

Nothing from Mojang is in the repository or in an image. The server jar, the client and their libraries are downloaded
when a container runs, into the stack's volumes (`server-cache`, `client-cache`), which `down` removes. The world is in
the `world` volume.

`docker/check-images.sh <project>` (needs `unzip`) reads every layer of the project's images, untagged ones included;
`docker/check-images.sh --image REF...` reads the named images. It opens each jar and the jars nested in it, and fails
on a class under `net/minecraft` or `com/mojang`, on a jar named `paper*.jar`, `server.jar` or `minecraft*.jar` or
holding `org/bukkit` or `io/papermc/paperclip` at its root, on `assets/minecraft` in a jar, on asset objects, asset
indexes or the version manifest, on any file under `/cache`, on an `eula.txt` and on a jar it cannot read. It does not
look inside other archive types.
