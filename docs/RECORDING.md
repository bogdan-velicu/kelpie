# Recording real play

A new macro needs facts first: where the mobs spawn, how fast they come back, which way round is quick, what an hour of it
brings in. `/kelpie record` writes these down while you play by hand, and a script sums them up. It works with every mob
that has a SkyBlock nametag, in every area.

## Record

| Command | Effect |
|---|---|
| `/kelpie record start <name>` | starts recording, for example `/kelpie record start automatons` |
| `/kelpie record note <text>` | marks this moment, for example "good spot" |
| `/kelpie record` | says how long it has been running |
| `/kelpie record stop` | ends it |

For a recording that can be used:

- Play for at least 20 minutes, the way you normally would. A mob's respawn time is only known for spots you come back to.
- Keep Hypixel's sack messages on (SkyBlock settings), or items that go straight into a sack are missing. They arrive up to
  30 seconds late, so wait that long before you stop.
- Record in more than one lobby if the place differs between them.

Each world gets its own file, because positions in one lobby need not fit the next: warping starts a new one by itself. A
recording ends on its own after 4 hours.

## Sum it up

```
python scripts/recording_stats.py <game directory>/Kelpie/recordings --mob Automaton --bazaar
```

It takes files or folders and prints the mobs that died and the items gained per hour, then every spawn spot with how often a
mob was seen there, in how many recordings, and its median respawn time. `--bazaar` adds what the items are worth; for that it
asks Hypixel's public Bazaar API for prices, and sends nothing about you or the recording.

## The file

`Kelpie/recordings/<name>-<date>-<time>.jsonl` has one JSON object per line. Every line has `t`, the milliseconds since the
file began, and `event`:

| `event` | When | Fields |
|---|---|---|
| `start` | first line | `format` (now 1), `name`, `kelpie`, `minecraft`, `started` |
| `place` | the island or the zone changes | `area`, `zone`; empty while unknown |
| `at` | you move or turn, at most twice a second | `x`, `y`, `z`, `yaw`, `pitch` |
| `mob` | a mob comes into view | `id`, `name`, `level`, `health`, `max`, `type`, `x`, `y`, `z`, `distance` from you |
| `gone` | it is no longer there | `id`, `died`, the last `health`, `x`, `y`, `z`, `distance` |
| `item` | the inventory has more of an item | `item` (its id), `count` |
| `sack` | the sack message lists an item | `item` (its name), `count`, negative when taken out |
| `note` | `/kelpie record note` | `text` |
| `stop` | last line | `why` |

Good to know when you use the numbers:

- Lines are not strictly in order: `gone` has the time the mob was last seen, but is written a second later. Sort by `t` if it
  matters.
- `mob` is where the mob was first seen. If it had already walked, that is a little off its spawn spot.
- `died` does not say who killed it. Other players' kills near you count too, so record in a quiet lobby.
- A mob still alive when the recording ends has no `gone` line, and an `id` can be used again later.
- Moving items in a menu counts as nothing. Dropping an item and picking it up again counts as gained.
- After a crash the last line can be cut off.

`format` goes up when a line changes its meaning or loses a field. New fields and new events do not raise it, so skip the ones
you do not know.

## Privacy

A recording stays on your computer. It holds no chat and leaves out other players and mobs named after them. It does hold where
you were, when, and what you typed as a note, so read it through before you share it.

## In the code

`util/record/`: `RecordingLog` turns what is seen into lines and knows nothing of Minecraft, so a new event is easy to unit
test there. `Recorder` reads the game and writes the file. `MobTag` and `SackMessage` parse Hypixel's texts.
