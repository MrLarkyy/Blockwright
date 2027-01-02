# Example scenarios

Small commented scenarios to copy and change. The format is described in
[docs/scenarios.md](../docs/scenarios.md), the steps in [docs/scenario-steps.md](../docs/scenario-steps.md).

| file | shows |
|---|---|
| [join.yaml](join.yaml) | joining a server and checking the player |
| [command.yaml](command.yaml) | commands, their answers, tab completion and chat |
| [resource-pack-policy.yaml](resource-pack-policy.yaml) | how a client answers the server's resource pack |
| [loading-screens.yaml](loading-screens.yaml) | the loading screen detector |
| [parameters.yaml](parameters.yaml) | one test per row of a table |

## Running

The examples join an offline-mode server at `127.0.0.1:25565` (`--server HOST:PORT` for another one) and need neither
operator rights nor the server console.

```
blockwright run examples/join.yaml
blockwright run examples/*.yaml --report-dir out
```

Without a server of your own, let the run start a throwaway Paper (`--accept-eula` is your acceptance of the
[Minecraft EULA](https://aka.ms/MinecraftEULA)):

```
blockwright run examples/join.yaml --paper 26.3 --accept-eula
```

For `--parallel` against a server that is not on `127.0.0.1`, set `settings.connection-throttle: -1` in its
`bukkit.yml` ([docs/scenarios.md](../docs/scenarios.md#running)).

Windows shells (PowerShell, `cmd`) do not expand `*`: name the files one by one there.

`resource-pack-policy.yaml` needs a server that offers an optional resource pack (`resource-pack=URL` and
`require-resource-pack=false` in `server.properties`); against a server without a pack it fails, and so does a run of
all examples.

Exit codes: [docs/cli.md](../docs/cli.md#exit-codes).
