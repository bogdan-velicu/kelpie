# Dev bridge

A development-only HTTP API on localhost that lets another program on the same machine read the
running game (sidebar, entities, menus, chat, particles, sounds) and, lightly, drive the mod: toggle a
module, change a setting, show a local chat line. It is there to see the real situations a module has
to react to while writing it.

It lives in its own source set, `src/devbridge`. A normal build does not contain it.

## Turn it on

```powershell
./gradlew :26.4:runClient -Pdevbridge                          # dev client, bridge on
./gradlew :26.4:runClient -Pdevbridge "-Pdevbridge.port=25599"  # on a fixed port (default: any free one)
./gradlew :26.2:build -Pdevbridge                              # a jar with the bridge in it (-devbridge.jar)
```

In a launcher install, use the `-devbridge` jar and add `-Dkelpie.devbridge=true` to the JVM arguments
(optionally `-Dkelpie.devbridge.port=25599`). Without that argument nothing starts, and outside a dev
environment the bridge logs a warning when it does. The Java runtime needs the `jdk.httpserver`
module; without it the game runs on and an error is logged.

On start the log says `[devbridge] listening on 127.0.0.1:<port>`, and the mod writes
`<game dir>/kelpie-devbridge.json` with `port`, `token`, `pid` and `gameDir`. A clean exit deletes the
file; after a killed game a stale one stays, so check that its `pid` is still running.

## Protocol

JSON over HTTP on `127.0.0.1`. Every request carries the token from the connection file, as
`X-Kelpie-Token: <token>` or `Authorization: Bearer <token>`; without it the answer is 401.

| Request | What it does |
|---|---|
| `GET /health` | mod and Minecraft version, port, latest event number |
| `GET /snapshot?radius&chat&lore&inventory` | player, location, sidebar, tab list, entities in the radius with their nametags, open container, recent chat, enabled modules |
| `GET /blocks?radius&air` | the blocks in a cube around the player |
| `GET /look` | what the crosshair is on |
| `GET /chunks` | the loaded chunks |
| `GET /path?x&y&z&radius&maxRange&timeoutMs&weight&maxNodes` | runs a path search, without walking it |
| `GET /modules?name&all&settings` | modules, their state and settings |
| `GET /events?since&types&ids&within&watchSeconds&limit&timeout` | waits for and returns events: `chat`, `actionbar`, `title`, `subtitle`, `container_open`, `container_close`, `particle`, `sound` |
| `GET /screenshot?downscale&base64` | saves a screenshot in the game's `screenshots` folder |
| `POST /capture` `{name, seconds?, snapshotEvery?, radius?, types?, ids?, within?, cap?}` | records snapshots and events for some seconds to `<game dir>/captures/` |
| `POST /module/toggle` `{name, enabled?}` | turns a module on or off |
| `POST /module/setting` `{module, setting, value}` | changes a setting |
| `POST /chat/local` `{text, inject?, overlay?}` | shows a line in chat, or with `inject` handles it as if the server had sent it, to test chat triggers |

Particles and sounds are capped at 48 per tick together; an event after a capped tick says how many
were `dropped`. Ids named in `ids` (`minecraft:dust`, `dust`, or a prefix such as `entity.player.*`)
are exempt while they are watched, and `within` limits them to a distance from the player.

## Safety

- It listens on `127.0.0.1` only, and the token is random for every start.
- Nothing it does sends chat, commands or packets to the server by itself. Turning on a macro does make
  the macro play, on whatever server the player is on.
- Snapshots, captures and screenshots can hold player names and chat. Look before sharing them.

## Tests

`./gradlew :26.4:runClientGameTest -Pdevbridge -Psuites=devbridge` starts the bridge in a singleplayer
world and checks it over real HTTP.
