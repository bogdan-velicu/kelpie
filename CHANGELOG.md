# Changelog

All notable changes to Kelpie. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions
follow [Semantic Versioning](https://semver.org/) with the 0.x rules in [CONTRIBUTING.md](CONTRIBUTING.md#versions).

## [Unreleased]

## [0.2.1] - 2027-01-02

One fix, for Minecraft 26.4. Nothing changes on 26.2.

### Fixed

- Minecraft 26.4: the Kelpie menu takes your clicks as it should. In 0.1.0 and 0.2.0 a left click did what a right click does, and
  a right click did nothing useful.

## [0.2.0] - 2026-12-24

The first slayer macro, a new way to travel, and fixes from playing. All playing has been on Minecraft 26.2.

### Added

- Voidgloom Macro: plays Voidgloom Seraph quests in the Void Sepulture, from the Endermen to the boss and on to the next
  quest. Played at tier IV; [what it goes by](docs/VOIDGLOOM.md).
- Macros fight with bows as well: Mob Farm and the commission macro shoot from a distance, aim ahead of a moving mob, step
  back when it gets close, and say so when the arrows run out or the bow does nothing to Endermen.

### Changed

- The Weapon Slot settings are gone. Macros fight with the weapon you hold when you start them, else the one you last fought
  with if it is on your hotbar, and say which. Hold your weapon once: an old slot is not carried over.
- One travel planner instead of the four Travel Modes. It works out what is fastest in seconds at your own speed: running,
  teleporting with an Aspect of the End or Void, or running to an edge, flying across and running on. One switch, Allow
  Teleporting, replaces Travel Mode for every macro; it is off if you had Walk everywhere, otherwise on. The Mining Macro's
  routes therefore teleport too, unless you switch it off.
- Mob Farm's mobs are a list: tick or untick each one, remove it with the ×, add more with the field and its + button.
- Macros leave a mob alone that another player is hunting with a Huntaxe.
- The camera stands still while your inventory or a menu is open, like walking and clicking, and turns on once you close it.
- Fewer settings. Turn Time, Mana Reserve and the experiments' Click Delay have one value for every macro that uses them; the
  highest of your old ones is kept. Block reach is read from the game, and a Blue Cheese drill on the hotbar is always used for
  the pickaxe ability. Gone, with a fixed value: Give Up After, Pickobulus Min Ore, Titanium Radius, the commission macro's
  Movement and Debug Board.
- Mob Farm keeps walking a round of the places where mobs turn up instead of waiting for one to come back: they appear as
  you come near. It works the round out from the ground around where you start it, tries the ground next to where it finds
  mobs, leaves out what stays empty, and shows the round in the world.
- Mob Farm goes for the mob with the shortest way on foot instead of the nearest through walls and floors, changes to one
  that is clearly nearer, and walks one floor at a time. It counts only the mobs you killed, not those of others.
- Walking keeps to the middle of corridors and tunnels and rounds corners with some room, instead of running along the walls.
- Mob Farm rather goes for a mob ahead than turns round for one behind, and only for mobs a player could know of.
- Routes climb and jump only where that is really quicker, so a fast player walks round a pillar instead of over it.

### Fixed

- The commission macros and the Mining Macro hit back at a mob that attacks them, such as a Star Sentry, instead of mining on
  while they take hits. The commission macros then go back to where they were mining; the Mining Macro fights from where it stands.
- The Mining Macro's Place Deployable knows every mining lantern, not only the Glacite Lantern and the Will-o'-wisp.
- Teleporting climbs straight up out of a pit instead of to and fro, and a route no longer doubles back over itself where
  another is about as fast. A teleport that lands on a roof goes on from there instead of back.
- A teleport that has to start from the middle of a block is no longer given up beside it, four times over.
- The commission macro no longer takes up a goblin again and again that ran too far off.
- Titanium commissions walk round to titanium close by whose open sides face away, instead of mining mithril beside it.
- A macro that changes its goal right after a teleport click waits for the teleport, instead of running back to where it was.
- A walk that cut a corner no longer turns back to it when a block edge is in the way.
- Macros no longer stop just out of reach of a mob or an NPC and stand there without hitting or clicking it.
- The camera moves smoothly while a macro turns it: it is drawn on every frame instead of jumping twenty times a second.
- Macros look about level while walking and at a mob's eye level when fighting, instead of at the ground and its feet.
- Walking down slabs and stairs is one straight run, without zigzag or braking at every half block.
- A flight that fell below its plan no longer teleports back and forth between two spots until the mana is gone.

## [0.1.0] - 2026-12-22

First public release, alpha, for Minecraft 26.2 and 26.4. The [README](README.md#whats-in-it) says which parts have been
played on Hypixel and which have only been tested in simulation.

### Added

- Commissions: a macro for the Dwarven Mines that mines, hunts the commission's mob, claims with the Royal Pigeon or at the
  nearest Emissary, and joins Raffles.
- Mining Macro: mines a chosen ore in place, on foot or along a saved route, with pickaxe ability support. Between
  the spots of a route it walks, or teleports with an Aspect of the End or Void, and it can mine the whole vein at each spot.
- Chest Solver: opens the treasure chests you uncover while mining in the Crystal Hollows by looking at each spot of the lock.
- Nucleus Route: `/kelpie nucleus` takes you to the Crystal Nucleus from anywhere in the Crystal Hollows, through the caves
  and, where that is shorter, by digging through hard stone. It teleports with an Aspect of the End or Void where it can.
- Pass Renewal: buys a new Crystal Hollows pass when yours runs out (off unless switched on).
- Mob Farm: kills the mobs you name around where you start it, such as Automatons in the Lost Precursor City, and learns
  where they spawn and how long they take to come back. Nothing about where they are is fixed, so it works in any lobby.
- Faction Quests: shows your Crimson Isle daily faction quests, what each needs, and where the miniboss, Dojo and Kuudra
  ones are done.
- Profit Tracker: what the items you gain are worth and the coins per hour, priced from the bazaar and the lowest BIN.
- Travel: a pathfinder that uses Jump Boost, teleporting with an Aspect of the End or Void, and a
  navigation graph and zone map of the Dwarven Mines. It plays drops and jumps through at your current speed first, so
  it lands on the block below an edge instead of overshooting it. It walks up whole blocks with the Autostep Talisman,
  walks around tripwires, and does without teleports and Jump Boost in the Jungle Temple, where Hypixel turns them off.
- Saved routes, made and edited with `/kelpie routes`; every change is saved at once.
- Experimentation Table: solvers for Chronomatron, Ultrasequencer and Superpairs, and Auto Experiments to run the table.
- Free Cam and Free Look.
- NPC Finder: `/kelpie findnpc <name>` marks an NPC and walks you there, however far away on the island it is. It comes with
  the positions of over 500 NPCs, which can be out of date, and remembers the ones you come near, also on your own island.
- Debug HUDs for the log, the pathfinder and aiming.
- ClickGUI with three layouts, editable themes, search, and key binds with Ctrl, Shift and Alt.
- Bug reports with `/kelpie bug` or a key, saved on your computer, which can be replayed in the walking simulator.
  Reports are also saved automatically when a walk fails or a commission stalls.
- `/kelpie record`: writes down where mobs appear and die, your path, the items you gain and the tab list's widgets (never
  player names), for working out new features from real play. [How to use it](docs/RECORDING.md).
- Outcome records of walks and commissions, summed up by `/kelpie stats`.

[Unreleased]: https://github.com/bogdan-velicu/kelpie/compare/v0.2.1...HEAD
[0.2.1]: https://github.com/bogdan-velicu/kelpie/compare/v0.2.0...v0.2.1
[0.2.0]: https://github.com/bogdan-velicu/kelpie/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/bogdan-velicu/kelpie/releases/tag/v0.1.0
