# Architecture

How the source tree is organised, what may depend on what, and where new code goes.
For writing a module step by step see [`AUTHORING.md`](AUTHORING.md); for the actuation framework
(input, rotation, pathing, scanners) see [`ACTUATION.md`](ACTUATION.md).

## Package layout

All code lives under `src/main/java/io/github/bogdanvelicu/kelpie/`.

```
Kelpie.java                client entrypoint: registers modules, drives the per-tick services
module/                    framework: Module and MacroModule base classes, Category, ModuleManager, ModuleRegistry,
                           ModuleGroups (which modules fold under another in the GUI)
setting/                   framework: Setting and its Boolean / Number / Mode / String / StringList kinds
config/                    persistence: ConfigManager (module + GUI state), KeybindManager, GuiSettings
gui/                       ClickGUI screen, widgets, text field, theme editor
  style/                   the ClickGUI layouts (Panels, Sidebar, Spotlight) and their registry
  theme/                   colours: Theme, ThemeColor, presets, ThemeManager
mixin/                     Mixin classes; each one only forwards an event into util/
util/                      Minecraft adapter layer: everything a module needs from the game
  client/                  client services: ChatUtil, DebugLog, Scheduler, Clock, ServerTickUtil, NetworkStats;
                           ActionRecorder (bug reports), WaypointRun (recorded runs), AutoJoin (test launches)
  event/                   read-only game event feeds: ChatListener, TitleListener, ParticleListener, SoundListener, ServerTeleports,
                           LocationListener (island and spot), WorldListener (world changes)
  game/                    world/entity/item readers: EntityUtil, ItemUtil, WorldUtil
  hypixel/                 Hypixel/Skyblock state: HypixelUtil (sidebar, area, purse), PlayerListUtil (tab list),
                           ManaTracker and ManaModel, MiningEvents, ZoneMap, SkyblockIsland; where NPCs stand:
                           NpcDirectory (search, shipped list), NpcMemory (seen while playing), NpcWatch (the scan)
  container/               open-container access and waiting
  hud/                     HUD adapter: HudCanvas, HudComponent, HudManager
  render/                  world rendering (Render3D), camera hooks
  input/                   key holds/clicks/hotbar/queued GUI clicks, use-item events, Actuation (tick hub),
                           ScreenPolicy (which open screens pause macros)
  rotation/                rotation manager, rotation requests, aim points, raycasts
  path/                    A* pathfinder, path executor, walks beyond the loaded area (FarWalk), teleport travel (TravelPlanner, FlightPilot), navigation graph (NavGraph),
                           walking simulator (MoveSim), replay sections of bug reports (ReportSnapshot)
  price/                   item prices from the bazaar and the lowest BIN (ItemPrices), a run's worth (ProfitSession)
  world/                   cached block and entity scanners, block breaking progress
  feedback/                outcome records (Attempts), automatic bug reports (Incidents)
modules/                   the features, grouped by game area
  common/                  building blocks shared by modules in several areas (see below)
  mining/                  Mining Macro, Chest Solver, Nucleus Route, and what the mining macros share: ores
                           (MiningBlocks), pickaxe ability, cold reset
    commissions/           Dwarven commission macro, Raffle, Emissaries
  combat/                  Mob Farm: which mobs, and the round it walks (FarmRoute)
  slayer/                  Voidgloom Macro: the Enderman farm, reading the fight, what to do next (Brain), the lasers
  crimson/                 Faction Quests; dojo/Steps, the keys that take a player to a spot in a fight
  solvers/                 Experimentation Table solvers
  hud/                     debug panels
  qol/                     Free Cam, Free Look, NPC Finder
```

The development bridge ([`DEV_BRIDGE.md`](DEV_BRIDGE.md)) is a separate source set, `src/devbridge`, left out of a
normal build.

The package a module lives in is about where its code belongs, not where it shows in the GUI. The
GUI tab comes from the module's `Category`, which need
not match the package.

### `modules/common`

Shared, non-module building blocks used by modules in more than one area:

| Class | Purpose |
|---|---|
| `MacroHud` | the status panel every macro draws |
| `MiningCommon` | tool slots, ability messages, cold, death detection (used by most macros, not only mining) |
| `BlockMiner` | break one block at a time with aim and timeout |
| `ChestPicker` | pick the locks of Crystal Hollows treasure chests |
| `Footing` | the block a player stands on |
| `Travel` | the walk settings macros share: teleporting allowed or not, and the mana to keep |
| `RouteFiles` | read and write saved routes |
| `RouteWalker` | walk a saved waypoint route |
| `MiningRoutes` | saved routes on disk, the route builder commands and route rendering |
| `Engage` | walk to where an entity can really be hit or clicked, aim and click; with a bow, shoot it from a distance |
| `Attack` | only aim and click or shoot, from wherever the player stands |
| `WeaponChoice` / `Weapon` | which weapon to fight with, and how it is used (melee, bow, mage) read from its lore |
| `MiningHeat` | remember what was mined lately, to spread mining and draw the heatmap |

A helper used by one area only stays in that area's package (for example `mining/MiningBlocks`).

## Dependency rules

```
modules  ──▶  util, module, setting, config
util     ──▶  module, setting, config (never gui; modules only in WaypointRun)
module   ──▶  setting, config, util (ModuleRegistry and ModuleGroups also name the modules)
gui      ──▶  module, setting, config, util
config   ──▶  module, setting, util (KeybindManager also opens the gui, ConfigManager loads its themes)
mixin    ──▶  util, config
devbridge ─▶  util, module, setting (development only; nothing depends on it)
```

- `util` does not import from `modules`. The one exception is `util/client/WaypointRun`, which takes the Emissary
  positions from `DwarvenEmissaries`; do not add more. If a util service needs to publish state that a module
  displays, the util owns the state and the module reads it.
- Modules in one area may use modules or helpers from another area only through their public API.
  Prefer moving a helper into `modules/common` once a second area needs it.
- `module/ModuleRegistry` is the one place that lists every module.

### Where NPCs stand

`NpcWatch` looks around once a second and remembers NPCs by island in `Kelpie/npcs.json`, whether or not a module needs them.
`NpcTags` tells them from players, mobs and other holograms: a name that is that of a player in sight or in the tab list is left
out, but a hologram with the name of somebody who is not in the lobby looks like an NPC's. `NpcPlace` decides what may be kept:

- The player's own island, when the sidebar is there and does not say "GUEST": saved, for each SkyBlock profile if the tab list
  shows the profile, else one for all.
- The own Garden, whose visitors come and go, and the Crystal Hollows: until the player leaves the lobby.
- Other players' islands and Gardens, dungeons, Kuudra and mineshafts: not at all.

After a change of world only an "Area:" line that arrived since then counts (`HypixelUtil.areaSinceChange`; `area` goes on giving
the last one). An NPC seen far from where one of its name is remembered is kept beside it, as two can share a name; the old entry
goes once the player stands at its spot and nobody is there. Spots of the shipped list seen empty are remembered too, and left out
when another place on that island is known for the name. `NpcDirectory` puts together who is in sight, who is remembered and
the shipped list, in that order, and `NpcSearch` decides what to do for a name.

The shipped list, `assets/kelpie/npcs.txt`, comes from the NotEnoughUpdates item repository. To update it, clone
<https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO> and run `python scripts/npcs.py <clone>`; never edit it by hand.

### The ways on an island

`assets/kelpie/maps/<island id>.map` holds the ways people walk on 17 islands, from the SkyHanni project's repository of
constants. `IslandMap` finds the way on it and `FarWalk` follows it; `Pathfinder` does the steps in between. The links are not
taken on trust: as soon as the blocks ahead are there each is tried, and ladders, long jumps and deep drops, which the walker
can't do, are led around. To update the maps, clone <https://github.com/SkyHanniStudios/SkyHanni-REPO> and run
`python scripts/maps.py <clone>`; never edit them by hand.

## Where new code goes

- A new feature: `modules/<area>/<Name>.java`, registered in `ModuleRegistry`. Pick the area by the
  game content it automates, not by its category.
- A helper for one area: next to the modules that use it, package-private.
- A helper for several areas: `modules/common`, public.
- Minecraft access that no util exposes yet: a small method in the matching `util/` subpackage, not
  direct Mojang calls in the module.
- A mixin: `mixin/`, listed in `kelpie.mixins.json`; keep it to forwarding the event into a
  util listener.

## Naming

- Modules are named after the feature: `...Macro` automates a task, `Auto...` plays a menu game, `...Hud` draws a
  panel, `...Route` takes the player somewhere or holds a saved route.
- Shared helpers are nouns describing what they do (`BlockMiner`, `RouteWalker`), not `...Util`
  unless they are a stateless static utility in `util/`.
- Java packages are lowercase single words.
- The module's display name and setting names are the config keys (`enabled::<module>` and
  `set::<module>::<setting>` in `kelpie.properties`). Renaming one loses the player's saved
  value, so it needs a migration in `ConfigManager`; class and package names can change freely.

## Code layout inside a module

In this order: constants, settings, state, constructor, lifecycle (`onEnable` / `onDisable`),
`onTick`, `onChat`, rendering (`hudComponent`, world render), event handlers, helpers, nested types.

## Comments

- A class Javadoc states what the feature does in a few lines. Comments describe this code only.
- Keep the reason for anything left out on purpose, and for every Stonecutter version split (`//? if >=26.4 {`).
- Delete comments that describe a state the code is no longer in, and narration of how it was written.
- Magic numbers get a named constant or a one-line comment saying what they mean.

## Tests

Unit tests are in `src/test`, in the package of the class they test. Client gametests are in
`src/gametest/java/io/github/bogdanvelicu/kelpie/gametest/`, one entrypoint per suite, listed in
`src/gametest/resources/fabric.mod.json`. How to run both: [`TESTING.md`](../TESTING.md).

## Multi-version

One source tree builds for Minecraft 26.2 and 26.4 with Stonecutter. Version differences live in
`util/` (or a mixin) behind `//? if >=26.4 {` … `//?} else {` `/*…*/` `//?}` blocks; modules
contain no version conditionals unless an API they use directly changed.
