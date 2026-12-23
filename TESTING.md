# Testing

Commands are for a POSIX shell or PowerShell; in `cmd` use `gradlew` instead of `./gradlew`. You need a Java 25 JDK. Replace
`:26.2:` with `:26.4:` for the other Minecraft version; only `play` exists for 26.2 alone.

| What | Command | When |
|---|---|---|
| Build gate | `./gradlew chiseledBuild` | before every pull request |
| Unit tests | `./gradlew :26.2:test` | while you work |
| One replay | `./gradlew :26.2:test --tests "*ReportReplayTest" "-Preplay=<file>"` | for a walking bug |
| Game tests | `./gradlew :26.2:runClientGameTest -Psuites=mining -Pspeed=8` | for the area you touched |

The build gate builds the mod for every supported version and runs the unit tests on each. The CI runs this command on
every pull request and on `main`. The jars are in `versions/<minecraft version>/build/libs/`.

## Unit tests

`src/test`, plain JUnit with Minecraft's classes and registries but no game window. Logic that needs no ticks, rendering or
server is tested here.

Movement is tested here too. `MoveSim` moves a player with Minecraft's collision shapes, and `WalkSimTest` walks planned
paths with it.

- **Random walks:** `WalkSimTest` also walks random routes in the Dwarven Mines, the same ones each time, and fails if fewer
  than 90% arrive. The last recorded result is 41 of 44. `-PwalkDetail` prints the path and track of each failed walk, and
  `"-PwalkTrace=x, y, z"` every tick of the walk that starts there.
- **What gets skipped:** the random walks and a few other tests need a map of the Dwarven Mines, which the repository does
  not contain. They read it from a [Bobby](https://modrinth.com/mod/bobby) cache in the Prism Launcher instance `26.2 Fabric`
  (`RegionWorld.minesCache` has the exact path), and some also need runs recorded there with `/kelpie waypoint`. Elsewhere,
  or on Linux and macOS, name the folders: `"-PminesCache=<folder with the r.*.mca files>"` and `"-Pruns=<game folder>/Kelpie/runs"`,
  both as full paths. Without them the tests are skipped, not failed, so a green run does not mean they ran.

  The CI has no such map or runs, so there the random walks and the other tests that read them are skipped; so are the
  replay tests that need a bug report or a recorded run. Run the walking tests on your own machine before a change to
  walking.

Gradle does not repeat a test run when nothing changed; add `--rerun` to see the output again.

## Replays

A [bug report](#bug-reports) holds the blocks around the player, their movement stats and the path being walked. To walk it
again in the simulator:

```
./gradlew :26.2:test --tests "*ReportReplayTest" "-Preplay=C:/full/path/to/bug-20260101-120000.txt"
```

Give the full path: the tests do not run in the repository's root folder. A report made while nothing was walking has no
path, and the test is skipped.

To keep it as a test, add `-PreplayName=<name>`. That writes `src/test/resources/replays/<name>.txt` with only the player's
position and the replay sections, without chat or player names, and an `expect:` line with what the walk did: `arrives` or
`fails`. Keep a bug as `fails` until the fix makes it arrive, then change the line to `expect: arrives`.

## Game tests

`src/gametest` starts a real client in a singleplayer world, so it needs a display and takes minutes. A suite prints `PASS` at
its end; screenshots are saved in the run folder.

| Suite | Covers |
|---|---|
| `framework` | input, aiming, walking, scanners, Free Cam, Free Look, NPC Finder |
| `clickgui` | the menu, themes, settings, key binds |
| `solvers` | the Experimentation Table |
| `combat` | Mob Farm with a sword, a bow and a shortbow, which weapon it takes, and its round |
| `slayer` | Voidgloom Macro: farming, a staged tier IV boss, the next quest and a failed one |
| `mining` | Mining Macro, commissions, Raffle, Chest Solver, Nucleus Route |
| `recorder` | [recordings](docs/RECORDING.md) of real play |
| `mines` | routes and travel in the real Dwarven Mines; runs only when named, and needs the Bobby cache |
| `devbridge` | the [dev bridge](docs/DEV_BRIDGE.md); exists only with `-Pdevbridge` |

| Flag | Effect |
|---|---|
| `-Psuites=mining,solvers` | run only these; without it, every suite but `mines` runs |
| `-Pspeed=8` | run up to 8 times faster than real time |
| `-Pquick` | leave out the long walks of `mines` |
| `-PminesCache=<folder>` | the folder with the map's `r.*.mca` files, for `mines` and the walking unit tests |
| `-PrebuildGraph` | make `mines` build the navigation graph again even if nothing changed |

`mines` can rewrite `src/main/resources/assets/kelpie/nav/dwarven_mines.nav`. Unless you mean to change that file, put it back
afterwards:

```
git restore src/main/resources/assets/kelpie/nav/dwarven_mines.nav
```

## In the game

`./gradlew :26.4:runClient` starts a development client.

`./gradlew :26.2:play` is for Windows with Prism Launcher: it installs the mod into the instance `26.2 Fabric`
(`"-Pprism.instance=<name>"` for another), starts it, **joins Hypixel and goes on into SkyBlock**. `-Pprism.server=` (empty)
starts it without joining. It refuses while Minecraft is running.

### Bug reports

When something goes wrong, press **Save Bug Report** (bind it under Controls, Kelpie) or type `/kelpie bug <what went wrong>`
soon after: a report holds the last minute of movement and the latest events. `/bug` does the same. Reports are saved in the
game directory:

- `Kelpie/bugs/`: the ones you saved
- `Kelpie/bugs/auto/`: saved by Kelpie when it notices trouble, such as a failed walk or a commission without progress

Nothing is sent anywhere. **A report contains chat, so it can name you and other players.** Before you post one, open it in a
text editor and remove names and private messages. Leave the `== replay` sections as they are.

### Outcome records

Kelpie notes how each walk, hunt, Raffle and commission ended in `Kelpie/attempts/`, without chat or player names, and keeps 14 days.
`/kelpie stats [days]` sums them up in chat, and outside the game this does:

```
python scripts/attempt_stats.py <game directory>/Kelpie/attempts 7 --failures
```

Without `--failures` it prints the summary; with it, the records that did not end well.

### Other commands

- `/kelpie record start <name>`: records mobs, your path and the items you gain, to build new features from
  ([guide](docs/RECORDING.md)).
- `/kelpie zone`: the zone Kelpie thinks you and the block you look at are in.
- `/kelpie waypoint [place]`, `list`, `stop`: record how you travel to a place in the Dwarven Mines, into `Kelpie/runs/`, to
  compare the simulator and the route planner with real play.

## Dev bridge

`-Pdevbridge` adds a local HTTP interface for reading and driving the running game while developing. Release jars do not have
it. See [docs/DEV_BRIDGE.md](docs/DEV_BRIDGE.md).
