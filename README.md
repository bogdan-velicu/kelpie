<img src="docs/media/kelpie-framed-576.png" alt="Kelpie logo: a pixel art water horse with fins in front of a full moon" width="144">

# Kelpie

Kelpie is an open-source Fabric mod that automates Hypixel SkyBlock tasks, built around a tested pathfinder, a shared
input and aiming layer, and bug reports that can be replayed.

**This is alpha software (0.x).** Expect bugs, and stay at the keyboard while a macro runs.

[Install](#install) · [Warning](#warning) · [Roadmap](ROADMAP.md) · [Changelog](CHANGELOG.md) ·
[Report a bug](https://github.com/bogdan-velicu/kelpie/issues/new/choose)

## Clips

**Dwarven Commissions Macro**

| Mining | Travelling | Fighting |
|:---:|:---:|:---:|
| <img src="docs/media/clips/mining.webp" alt="The macro mining one block of mithril and titanium after another" width="260"> | <img src="docs/media/clips/travel.webp" alt="The macro crossing the Dwarven Mines with Aspect of the Void teleports" width="260"> | <img src="docs/media/clips/combat.webp" alt="The macro killing Glacite Walkers one after another" width="260"> |

**Voidgloom Macro and Mob Farm**

| Voidgloom: the last laser phase and the kill | Mob Farm: Zealot Bruisers |
|:---:|:---:|
| <img src="docs/media/clips/voidgloom.webp" alt="The macro reaching a beacon, jumping over the lasers of a tier IV Voidgloom Seraph and killing it" width="260"> | <img src="docs/media/clips/mob-farm.webp" alt="The macro walking from one Zealot Bruiser to the next and killing them" width="260"> |

**Auto Experiments**

| Chronomatron | Ultrasequencer | Superpairs |
|:---:|:---:|:---:|
| <img src="docs/media/clips/chronomatron.webp" alt="Chronomatron rounds 11 and 12 being repeated" width="260"> | <img src="docs/media/clips/ultrasequencer.webp" alt="Two Ultrasequencer rounds with seven and eight numbers" width="260"> | <img src="docs/media/clips/superpairs.webp" alt="A game of Superpairs from the first tile to the end" width="260"> |

The commission, Voidgloom, Mob Farm and Ultrasequencer clips run at normal speed; the Voidgloom one leaves out a few seconds
before the kill. In Chronomatron the part where the game shows the pattern is sped up, and all of Superpairs is. The
green highlight, and the labels and outlines in the Voidgloom clip, come from other mods.

## What's in it

"Checked" says how far each part has been tried:

- **Played**: development builds of it have run on Hypixel. Parts were reworked since and have only been tested
  in simulation.
- **Simulation**: automated tests only, in a singleplayer world that imitates Hypixel. Not yet played on Hypixel.
- **Unit tests**: only its rules are tested, such as reading a chat or tab line. Not yet tried in a world.

### Mining

| Module | What it does | Checked |
|---|---|---|
| Commissions Macro | Starts the Dwarven macro and holds the settings that do not depend on the area: travel, pickaxe ability, Raffle. | Simulation |
| Dwarven Commissions Macro | Does the Dwarven Mines commissions one after another: mines mithril and titanium, hunts mobs, and claims with the Royal Pigeon or at an Emissary. | Played |
| Mining Macro | Mines the ore you pick: around you, further away on foot, or along a route you saved. | Played |
| Chest Solver | Opens the treasure chests you uncover in the Crystal Hollows: looks at each spot of the lock, and walks around the chest when the lock is on the other side. Works while you mine by hand. | Played |
| Nucleus Route | Takes you to the Crystal Nucleus from anywhere in the Crystal Hollows (`/kelpie nucleus`), through the caves and by digging through hard stone, teleporting with an Aspect of the End or Void where it can. | Played (teleports: simulation) |
| Pass Renewal | Off unless you switch it on. Buys a new 6 hour Crystal Hollows pass for 10,000 coins when yours is about to run out, as clicking the line in chat does: it sends that command for you, once, and only with the coins in your purse. | Unit tests |

The macros walk with the pathfinder, which uses your speed, Jump Boost and Autostep Talisman. The commission macros can
also teleport with an Aspect of the End or Aspect of the Void on your hotbar, and so do the Mining Macro's routes and Nucleus
Route: they run where running is faster and fly where that saves time, across gaps too. Allow Teleporting, one switch for all of
them, is on by default.

To mine along a route, for example a round of gold or diamond spots:

1. `/kelpie routes new <name>`, then stand at each spot in turn and type `/kelpie routes add`. Every change saves itself.
2. In Mining Macro, pick the ore, switch on Route Mode and enter the name under Route Name. With Movement on as well, it
   walks through the whole vein at each spot; without it, it mines what it can reach from the spot.
3. Stand near the route and start the macro. `/kelpie routes` on its own lists the other commands.

### Combat

| Module | What it does | Checked |
|---|---|---|
| Mob Farm | Kills the mobs you name around where you start it, such as Automatons in the Lost Precursor City, and keeps walking a round of the places where they appear. The round is learned as it goes, so it works in any Crystal Hollows lobby. | Played |
| Voidgloom Macro | Plays Voidgloom Seraph quests in the Void Sepulture: kills Endermen until your boss spawns, breaks its hit phases with a shortbow, goes to every beacon, looks at the heads, jumps the lasers, and goes on with the next quest. It finds your weapons, healing items and power orb on the hotbar. Without a quest it calls Maddox and starts one (can be switched off). It stops when a quest fails. [What it goes by](docs/VOIDGLOOM.md). | Played (tier IV) |

Macros that fight use the weapon you hold when you start them, else the one you last fought with. Bows work too.

### Experimentation Table

| Module | What it does | Checked |
|---|---|---|
| Auto Experiments | Runs the whole table: picks the games and stakes, plays them with the three solvers below and claims the rewards. | Played |
| Auto Chronomatron | Watches the colour sequence and repeats it. | Played |
| Auto Ultrasequencer | Remembers the numbers and clicks them in order. | Played |
| Auto Superpairs | Remembers the tiles it has seen and matches the pairs. | Played |

### Camera and helpers

| Module | What it does | Checked |
|---|---|---|
| Faction Quests | Shows your Crimson Isle daily faction quests from the tab list, what each one needs, and marks where the miniboss, Dojo and Kuudra quests are done. | Unit tests |
| Free Cam | Flies the camera around while your player stays put or a macro keeps running. | Played |
| Free Look | Looks around your player in third person without turning them; scroll to zoom. | Played |
| NPC Finder | Marks an NPC and walks you there: `/kelpie findnpc <name>`. Knows over 500 NPCs from a list, whose places can be out of date, and learns every one you come near, also on your own island; for one on another island it offers the warp. Long walks go by the ways people take, from [SkyHanni](https://github.com/SkyHanniStudios/SkyHanni-REPO)'s island maps, and teleport where that saves time. | Played |
| Profit Tracker | Shows what the items you gain are worth and the coins per hour, for a macro run or play by hand. Prices come from the bazaar, with the lowest BIN for items it doesn't sell (see below). | Simulation |
| Debug Log HUD | Shows what the macros decide, and errors. | Played |
| Pathfinder Debug HUD | Shows the goal, length and search time of the current walk. | Played |
| Rotation Debug HUD | Shows where you look and where a macro is turning you. | Simulation |

Around the modules there is a menu with three layouts and [themes you can edit](docs/CLICKGUI_THEMES.md), key binds with
Ctrl, Shift and Alt, saved routes (`/kelpie routes`), and bug reports.

## What the mod fetches from the internet

Only the Profit Tracker, while it is on: bazaar prices and item names from Hypixel's public API
(`api.hypixel.net`, every 5 minutes), and the lowest Buy It Now of items the bazaar doesn't sell from Coflnet
(`sky.coflnet.com`, one item at a time; its Lowest BIN setting turns that off). The requests carry no player data.

## How it's tested

- **Unit tests** cover the logic: path search, parsers, decision rules.
- **A walking simulator** walks planned paths with Minecraft's own collision shapes, among them random routes across the
  Dwarven Mines. At least 90% of those have to arrive; the last recorded run was 41 of 44. They need a map of the Dwarven
  Mines that is not in the repository, so they are skipped in CI and on a fresh clone.
- **Replays**: a bug report holds the blocks around you and the path being walked, so a walking bug can be played again in
  the simulator and kept as a test.
- **Game tests** start a real client and play the macros in a singleplayer world with stand-ins for Hypixel's menus, chat
  and scoreboard.

All playing on Hypixel has happened on Minecraft 26.2. On 26.4 the mod passes the unit tests and the game tests.
[TESTING.md](TESTING.md) has the commands.

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/installer/) for Minecraft **26.2** or **26.4**. Kelpie is built with
   Loader 0.20.1 and needs Java 25.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) for that Minecraft version in the `mods` folder.
3. Download the jar for that version, `kelpie-<version>+mc<minecraft version>.jar`, from the
   [releases](https://github.com/bogdan-velicu/kelpie/releases) and put it in `mods` too.
4. In the game, open Options → Controls → Key Binds, find **Kelpie** and bind **Open ClickGUI**. No key is bound at first.
   Bind **Save Bug Report** as well.
5. First run: press that key to open the menu. Left-click a module to turn it on or off (in the sidebar layout, use its
   switch), and middle-click it to bind a key. A bound key toggles the module, so pressing it again stops a macro. The
   Commissions macros read Hypixel's Commissions tab widget: if the tab list shows no commissions they stop and tell you
   to turn it on with `/widget`.

Settings, themes, routes, logs and bug reports are in the `Kelpie` folder of the game directory. Kelpie does not upload
them anywhere.

## Warning

**Automation breaks Hypixel's rules. Using Kelpie can get your account banned. You use it at your own risk.**

Kelpie is not affiliated with Hypixel or Mojang.

## Roadmap

Next is the Crystal Hollows. [ROADMAP.md](ROADMAP.md) has the rest and what 1.0.0 needs.

## Contributing

Bug reports and pull requests are welcome: start with [CONTRIBUTING.md](CONTRIBUTING.md). How the code is laid out is in
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md). Security problems go through [SECURITY.md](SECURITY.md), not a public issue.

## License

GPL-3.0-only, see [LICENSE](LICENSE). Work of others that Kelpie builds on is credited in [THIRD_PARTY.md](THIRD_PARTY.md).
