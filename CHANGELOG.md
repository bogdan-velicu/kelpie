# Changelog

All notable changes to Kelpie. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions
follow [Semantic Versioning](https://semver.org/) with the 0.x rules in [CONTRIBUTING.md](CONTRIBUTING.md#versions).

## [Unreleased]

### Added

- Nucleus Route: a Travel Mode, set to teleport with an Aspect of the End or Void where it can.
- `/kelpie record`: writes down where mobs appear and die, your path and the items you gain, for working out new features
  from real play. [How to use it](docs/RECORDING.md).

### Fixed

- Boxes and lines in the world no longer flicker when another mod draws the HUD less often (such as Gnetum), and stay
  when the HUD is hidden.
- Work repeated every few ticks ran one tick late each time: every tick was every second tick.
- No teleports, pickaxe ability or Jump Boost climbs in the Jungle Temple, where Hypixel turns them off.
- Pass Renewal: buys a new Crystal Hollows pass when yours runs out (off unless switched on).
- Profit Tracker: what the items you gain are worth and the coins per hour, priced from the bazaar and the lowest BIN.
- Faction Quests: shows your Crimson Isle daily faction quests, what each needs, and where the miniboss, Dojo and Kuudra
  ones are done.
- Recordings and bug reports keep the tab list's widgets, such as quests and commissions, with every player name left out.
- The pathfinder uses the Autostep Talisman: whole blocks are walked up without a jump.
- Bumping into a slab or another low step no longer makes the player jump.
- Mob Farm: kills the mobs you name around where you start it, such as Automatons in the Lost Precursor City, and learns
  where they spawn and how long they take to come back. Nothing about where they are is fixed, so it works in any lobby.
- The pathfinder walks around tripwires, which set off the traps in the Lost Precursor City.

## [0.1.0] - Unreleased

First public release, alpha, for Minecraft 26.2 and 26.4. The [README](README.md#whats-in-it) says which parts have been
played on Hypixel and which have only been tested in simulation.

### Added

- Commissions: a macro for the Dwarven Mines that mines, hunts the commission's mob, claims with the Royal Pigeon or at the
  nearest Emissary, and joins Raffles.
- Mining Macro: mines a chosen ore in place, on foot or along a saved route, with pickaxe ability support. Between
  the spots of a route it walks, or teleports with an Aspect of the End or Void, and it can mine the whole vein at each spot.
- Chest Solver: opens the treasure chests you uncover while mining in the Crystal Hollows by looking at each spot of the lock.
- Nucleus Route: `/kelpie nucleus` takes you to the Crystal Nucleus from anywhere in the Crystal Hollows, through the caves
  and, where that is shorter, by digging through hard stone.
- Travel: a pathfinder that uses Jump Boost, teleporting with an Aspect of the End or Void, and a
  navigation graph and zone map of the Dwarven Mines. It plays drops and jumps through at your current speed first, so
  it lands on the block below an edge instead of overshooting it.
- Saved routes, made and edited with `/kelpie routes`; every change is saved at once.
- Experimentation Table: solvers for Chronomatron, Ultrasequencer and Superpairs, and Auto Experiments to run the table.
- Free Cam and Free Look.
- NPC Finder: `/kelpie findnpc <name>` marks an NPC and walks you there, however far away on the island it is. It comes with
  the positions of over 500 NPCs, which can be out of date, and remembers the ones you come near, also on your own island.
- Debug HUDs for the log, the pathfinder and aiming.
- ClickGUI with three layouts, editable themes, search, and key binds with Ctrl, Shift and Alt.
- Bug reports with `/kelpie bug` or a key, saved on your computer, which can be replayed in the walking simulator.
  Reports are also saved automatically when a walk fails or a commission stalls.
- Outcome records of walks and commissions, summed up by `/kelpie stats`.

[Unreleased]: https://github.com/bogdan-velicu/kelpie/compare/v0.1.0...HEAD
[0.1.0]: https://github.com/bogdan-velicu/kelpie/releases/tag/v0.1.0
