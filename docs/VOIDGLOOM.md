# Voidgloom Macro: what it goes by

The macro was built from wikis and recordings of kills, and has since been played on Hypixel at tier IV, with Jump Boost, a
katana, a shortbow, a wand, an instant heal and a power orb: 10 of 10 bosses in the last recorded run. Lower tiers have only
been simulated. This is what it takes for granted, so that a report can settle it. It writes what it sees to the debug log under `voidgloom`.

## Texts

Colours are stripped, and only the fixed part is matched.

| Where | Text | Seen on Hypixel |
|---|---|---|
| Chat | `SLAYER QUEST STARTED!`, `Slay 22,000 Combat XP worth of Endermen` | yes |
| Chat | `MINIBOSS! A Voidling Radical spawned!` | yes |
| Chat | `SLAYER BOSS! The Voidgloom Seraph IV spawned!` | yes |
| Chat | `SLAYER QUEST COMPLETE!`, `SLAYER QUEST FAILED!` | yes |
| Chat | `Your Slayer Quest has been cancelled!` | no |
| Chat | `Not enough soulflow!`, `This ability is on cooldown for 1s.` | yes |
| Chat | `Your Overflux Power Orb despawned.` | yes |
| Chat | `Your previous Overflux Power Orb was removed!` | no |
| Sidebar | `Slayer Quest`, `Voidgloom Seraph II`, `(2,416/6.6k) Combat` | yes |
| Sidebar | `27/32 Kills` | yes |
| Sidebar | `Slay the boss!` while the boss is there | yes |
| Over the boss | `[Lv655] Voidgloom Seraph IV 210M/210M❤` | yes |
| Over the boss | `Voidgloom Seraph IV 100 Hits` in a hit phase | yes |
| Over the boss | `<name>'s SLAYER BOSS` | yes, over every recorded boss; compared with your own name, never written anywhere |
| Over the boss | `Spawned by: <name>` | no; understood as well |

## Assumed

- **Whose boss it is**: the line with the name is a stand within 1.5 blocks sideways and 5 up or down of the name tag. Every entity has an id, but that says nothing about whose boss it is.
  Without the line, yours is the one that appears within 3 blocks of where your last mob died, in the 3 s after the chat line: in
  every recording it came less than a block from there, up to 0.8 s after the line. When none does, it is the only boss that
  was within 12 blocks when it was first seen; with several the macro hits none. A line that comes later puts it right.
- **Starting a quest**: without a quest, at the start or 4 s after a boss, it sends `/call slayer` (up to three times, 12 s apart), which takes a phone in
  the inventory with Maddox as a contact. In a recorded call he answered after 3 s. It then clicks `☠ Voidgloom Seraph` in the menu
  `Slayer`, `Voidgloom Seraph IV` in `Voidgloom Seraph` and `Confirm` in `Confirm`, each only when its last line says that it can be
  clicked. The titles and items are from a texture mod's list of the menus, not from a recording, and what the menu shows when
  the experience of the last boss is still to be claimed is a guess. A menu it does not get on with is written to the debug log. Not after a failed quest.
- **When it comes**: tier IV asks for 22,000 Combat XP, and the sidebar divides that by what the mob killed last gives: `17/31`, `2/4` and
  `29/31` followed each other. That makes 687 for a Fanatic, 1,158 for an Extremist and 5,500 for a Radical. The share shown is up to one
  such kill too low, so it is for you to read; farming never stops for it.
- **Where it fights**: after the last kill it walks to the place with the most floor within 8 blocks around it, not more than
  28 blocks away, and rather not near other players or their bosses. The boss follows by teleporting. When the boss
  comes sooner, the fight goes on toward the place if that is within 16 blocks. With floor on less than 70% of the places 2 and 4
  blocks around it, it goes back to the middle.
- **Sneaking** is taken to raise melee damage. The macro sneaks while it stands and hits a miniboss, an Enderman that has
  lived through a first hit (from the start, if most of its kind lately did), or the boss without its shield; not in hit phases, nor with a beacon to go to.
  It keeps the key down for at least half a second, and takes no step for less than 1.3 blocks meanwhile.
- **Phases** by health, from the wiki: hit phases at 2/3 and 1/3, at tier IV lasers at 5/6, 1/2 and 1/6. Soulcry waits when the
  lasers are about to begin.
- **Minibosses** may have the line too; none was seen. Without it, yours is the one that appears where you have just killed a
  mob, or within 3 s of the chat line and 15 blocks. When it teleports, its name tag comes later than itself.
- **Attackers**: the game says that an Enderman is angry (its mouth is open), not at whom. Killed before the macro goes on with
  the boss, but not before beacons, lasers and heads, are: your own minibosses, angry Endermen you have hit, and angry ones that
  were within 4 blocks and looking at you for a fifth of the last 3 s. Hypixel does show the anger (seen in fights). For the first
  3 s, while the boss is still being looked for, none is gone for.
  One that loses no health for 3 s in reach, or is not dead after 10 s, is left alone for 10 s. With the boss between you and it
  the boss is hit.
- **Just before the boss**: the game tells of it: from the
  kill on, for 1.3 s, `entity.wither.shoot` is heard there again and again, higher each time (before all eight bosses it was logged
  for, after none of 14 other kills). Heard within 4 blocks of a last kill with a quarter of the quest or less to go, the macro goes to the open place
  and begins no other Enderman, until half a second after it falls silent. The debug log goes on listing the sounds and particles with and without a boss after them.
- **Walls**: outside the beams it goes round what is in the way, up to 18 blocks around, without turning the camera. In a hit phase
  it stands only where no block is between the bow and the boss, if there is such a place at the right distance.
- **Hit phase**: it stands about 10 blocks off and shoots at the feet, and backs off once the boss is nearer than 7.5. Going
  round it close by, the camera was 10 to 25 degrees behind. The aim goes ahead of the boss by its speed of the last
  ticks without sudden changes, and by less of it the more the boss has been turning. Soulcry is taken to count for arrows as well.
- **Beacon**: a beacon block in the enderman's hands, then something with a beacon on its head (or a falling block) that
  starts within 4 blocks of the boss, then a beacon block. It goes off 5 s after landing. One that appears without any of
  this belongs to another boss.
- **Heads**: armor stands without a name that wear a player head and appear within 12 blocks below 36% health.
  They are markers, whose eyes are at their feet for the game; the head is drawn well above. It looks 1.1
  blocks over the feet: looks 1.0 to 1.4 over them made heads go in a recording. If one stays after a whole
  look at its middle, it tries a little higher and then lower; looks broken off do not count. With no beacon or lasers to see to, it stands still for it.
- **Getting to a beacon**: on foot, or with a teleport where that is there sooner. With beams between, the walk counts with the
  waits, bends and jumps it takes, so the teleport wins far more often: compared with a straight walk it was used for 1 of 20 recorded beacons, and
  one 10 blocks off with 4.7 s left was lost. With a teleport at hand and the boss not to be hurt the camera follows the beacon from its
  flight on, so that the click needs no more turning. With a slow connection it waits for the answer to a click before the next.
- **Reactions**: a head is acted on 0.3 to 0.6 s after it appears, a thrown beacon after 0.2 to 0.45 s, and the camera flicks over in a slight bow,
  three times in four a little too far, and corrects. While the lasers turn it only keeps the boss about in view and does not look down at it in a jump.
- **Lasers**: the boss sits on something, or a guardian is at its place (seen on Hypixel: guardians right under the boss's name tag). The beams start 2 s later from the four cardinal
  directions and turn 2.05 degrees a tick clockwise for 6 s: fitted to nine recorded laser phases, where 2.2 was clearly wrong.
  They begin when a stack of guardians (24 at tier IV) appears at the boss; guardians elsewhere are another boss's. When those at
  the boss show their directions, these count instead. On a server that is behind they turn as far as ever, about 240 degrees, but
  took up to 10.5 s for it: they are over when they have turned that far, not after a time.
  Until they are seen to turn, the tick rate of the server (from its time updates) says how much later and slower they come.
- **A shield during the lasers**: with others helping, the boss can reach its next hit phase within a second of sitting down. The
  beams come and turn all the same, and until they end no hit counts (89 hits stood for 7 s in a recorded fight). The macro
  stays with the lasers and does the hit phase after them.
- **A touch** by a beam takes 13 of the most Vitality there can be, for 90 s; that is how the macro counts them. The wiki has 12, and
  800 true damage.
- **Moving in the lasers**: it stands 5 to 8 blocks off where there is floor around, jumps 30 degrees toward the beam that comes, and
  walks back behind it. A sprinting jump is pushed where the camera looks, which is at the boss: in recorded phases that took the player to
  4 blocks from it and only half as far round, and the beam came as they landed. The keys for the leap are chosen by where it comes down.
- **Beams** are taken to be 3 blocks high, and up to 4.2 where the jump allows for it: their guardians are stacked that high, and
  the recordings do not tell which it is. A jump that clears them needs Jump Boost IV or more, and with exactly IV there is hardly a tick
  to spare: with a slow connection a beam may be touched for a moment on the way to a beacon. Without such a jump it walks
  along between two beams, and may have to cross one to reach a beacon in time.
- **Healing**: the wand below 70% health (88% with Vitality about full), again as soon as it has run out. The wand does not add up with itself, so while it is already
  working there is only the instant heal: below 30%, or below 50% with 75 Vitality or more, which leaves enough for the next wands. In a recorded
  run it gave about 600 health for half a second without hitting.
- **Vitality** is what healing takes: 25 for a wand or a Zombie Sword, 50 for a power orb, as their lore says. The action bar ends with
  it (`125/125`), and 5% of the most there can be comes back each second. Nothing is used that it does not pay for, and the orb
  leaves enough for one heal. `You do not have enough Vitality!` means that the item did nothing.
- **Power orbs** are armor stands that wear a player head as well; unlike the boss's heads theirs has a SkyBlock id.
- **Shortbow**: shoots on a right click too (used up close, where a left click would be a punch). Its pace comes from the
  Attack Speed in the tab list; without that it clicks as if there were 100, and the server drops what is too much.
- **The boss teleports itself**, not the player. If something in the fight moves or turns the player, that is not known here.

## What a recording should show

`/kelpie record` writes boss fights down closely ([Recording real play](RECORDING.md)): the tag in a hit phase, what appears
around the boss, what it rides, the camera and the items held. One recording of a few fights by hand, plus the debug log of a
macro run, settles most of the list above.
