# Third-party credits

Kelpie is licensed under the GPL-3.0. Parts of it build on the work of others.

## SkyHanni

- Project: <https://github.com/hannibal002/SkyHanni> (now at <https://github.com/SkyHanniStudios/SkyHanni>)
- Licence: GNU Lesser General Public License, version 2.1, as in its `LICENSE` file, copied unchanged to
  [`licenses/SkyHanni-LGPL-2.1.txt`](licenses/SkyHanni-LGPL-2.1.txt)
- Copyright: the SkyHanni contributors. The repository has no copyright line of its own beyond that licence file, and the
  source files named below come without one.

| File | What comes from SkyHanni |
|---|---|
| `src/main/java/io/github/bogdanvelicu/kelpie/util/hypixel/MiningEvents.java` | the wording of the Mining Event lines (boss bar, scoreboard, chat) its patterns match |
| `src/test/java/io/github/bogdanvelicu/kelpie/util/hypixel/MiningEventsTest.java` | example lines from SkyHanni's own pattern tests |
| `src/main/java/io/github/bogdanvelicu/kelpie/modules/solvers/ExperimentRewards.java` | the check for when an experiment's extra Superpairs clicks are maxed |
| `src/main/java/io/github/bogdanvelicu/kelpie/modules/solvers/AutoChronomatron.java` | the same check, for Chronomatron |
| `src/main/java/io/github/bogdanvelicu/kelpie/modules/solvers/AutoUltrasequencer.java` | the same check: Ultrasequencer reaches the maximum one round early |
| `src/gametest/java/io/github/bogdanvelicu/kelpie/gametest/SolversGameTest.java` | the test of that check |

## NotEnoughUpdates item repository

- Project: <https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO>
- Licence: MIT, Copyright (c) 2020 Moulberry, copied unchanged to
  [`licenses/NotEnoughUpdates-REPO-MIT.txt`](licenses/NotEnoughUpdates-REPO-MIT.txt)

| File | What comes from it |
|---|---|
| `src/main/resources/assets/kelpie/npcs.txt` | the names, islands and positions of NPCs, taken over by [`scripts/npcs.py`](scripts/npcs.py); the file names the commit |
| `src/main/java/io/github/bogdanvelicu/kelpie/util/hypixel/SkyblockIsland.java` | the ids and names of the islands and the names of their warps |

## SkyHanni repository of constants

- Project: <https://github.com/SkyHanniStudios/SkyHanni-REPO>
- Licence: MIT, Copyright (c) 2022 hannibal2, copied unchanged to
  [`licenses/SkyHanni-REPO-MIT.txt`](licenses/SkyHanni-REPO-MIT.txt)

| File | What comes from it |
|---|---|
| `src/main/resources/assets/kelpie/maps/*.map` | the ways people walk on each island (points and links), taken over by [`scripts/maps.py`](scripts/maps.py); the files name the commit |

## Hypixel SkyBlock Wiki

- Project: <https://hypixelskyblock.minecraft.wiki>
- Licence, as its page footer states it: "Content on this site is licensed under CC BY-NC-SA 3.0; additional terms may apply."

Only facts about the game were taken, no text or images:

| File | Facts | Page |
|---|---|---|
| `src/main/java/io/github/bogdanvelicu/kelpie/modules/solvers/ExperimentRewards.java` | the chain or series that gives each extra click | [Experiments](https://hypixelskyblock.minecraft.wiki/w/Experiments) |
| `src/main/java/io/github/bogdanvelicu/kelpie/modules/mining/commissions/DwarvenEmissaries.java` | where the Emissaries stand (four of them also checked in the game) | [Emissaries](https://hypixelskyblock.minecraft.wiki/w/Emissaries) |

## LiquidBounce

- Project: <https://github.com/CCBlueX/LiquidBounce>, GPL-3.0

Inspiration for the design of the ClickGUI only; no code, assets or text. The ideas are listed at the end of
[`docs/CLICKGUI_THEMES.md`](docs/CLICKGUI_THEMES.md).

## Facts checked against other projects

No code was taken for these; they say how Hypixel SkyBlock behaves.

- Ore block strengths and chat lines in the Dwarven Mines and Glacite Tunnels: SkyHanni.
- Which particles and sounds a Crystal Hollows treasure chest gives:
  [Skyblocker](https://github.com/SkyblockerMod/Skyblocker).

## Logo

The horse in the logo was generated with [PixelLab](https://www.pixellab.ai/) for this project. The background and the
frame are drawn by [`scripts/icon.py`](scripts/icon.py).
