# Module authoring guide

How to write a feature as a module. A module must compile on both Minecraft versions and pass its
tests; in-game behaviour is then checked by playing it.

---

## 1. What a module is

A module extends [`Module`](../src/main/java/io/github/bogdanvelicu/kelpie/module/Module.java): a named,
categorized, toggleable feature that owns a list of settings and gets lifecycle callbacks.

```java
public class MyFeature extends Module {
    public MyFeature() {
        super("My Feature", Category.QOL, "One-line description of what it does.");
    }
}
```

- **Name** — the display name. Used for config keys and the keybind label, so keep it stable.
- **Category** — one of [`Category`](../src/main/java/io/github/bogdanvelicu/kelpie/module/Category.java)
  (MINING, SKILLS, QOL, VISUALS, MISC). Pick the closest, or add one.
- **Description** — a short sentence; shown in the ClickGUI.

## 2. Settings

Declare settings as `final` fields with the `Module` helpers, so they register (and show in the GUI)
in declaration order:

```java
private final BooleanSetting showNames  = bool("Show Names", "...", true);
private final NumberSetting range       = number("Range", "...", 8, 1, 64, 1);   // default, min, max, step
private final ModeSetting action        = mode("Action", "...", new String[]{"Notify", "Swap"}, 0);
private final StringSetting title       = text("Title", "...", "Hello", 32);               // default, max length
private final StringListSetting players = strings("Players", "...");
```

Available types (all in [`setting/`](../src/main/java/io/github/bogdanvelicu/kelpie/setting)):

| Type | Value | Key accessors |
|---|---|---|
| `BooleanSetting` | on/off | `isEnabled()` |
| `NumberSetting` | bounded double | `getDouble()`, `getInt()` |
| `ModeSetting` | one of N labels | `getSelected()` (label), `is("Label")` |
| `StringSetting` | one line of text | `get()` |
| `StringListSetting` | list of strings | `contains(s)`, `lowercased()` |

Read a setting's live value in your logic (e.g. `if (range.getInt() > ...)`). Settings persist and
restore automatically — you do nothing. Hide settings that only apply in one
mode with `visibleWhen(...)`.

## 3. Lifecycle

| Hook | When | Use for |
|---|---|---|
| `onEnable()` | module switched on | reset state, seed timers |
| `onDisable()` | module switched off | clear state (keys, rotations and walks are released for you) |
| `onTick()` | every client tick **while enabled** | the main per-tick logic |
| `onChat(text, raw, overlay)` | every incoming chat / action-bar line **while enabled** | chat triggers |

`onTick()` and `onChat()` are only called while the module is enabled; don't re-check `isEnabled()`.
In `onChat`, `text` is the §-stripped line (never null) and `overlay` marks action-bar text. Exceptions
thrown from either are caught and logged per-module, but don't rely on that — guard `null`s
(`mc.player`, `mc.level`) yourself.

### Macros

A state-machine macro extends `MacroModule<MyMacro.State>` (passing its idle state to `super`). It gets
`state` / `stateTicks` / `startMs` / `lastMessage` plus the `state()` and `lastMessage()` getters, and:

- `hasControl()` is true while it is on, so that nothing else walks the player. A macro on another base class overrides it.
- `set(State)` / `set(State, status)` switch state and reset `stateTicks`; `status(msg)` updates the HUD line;
- `say(msg)` puts a line in chat, the HUD and the debug log; `stop(msg)` does that and disables the macro;
- `onStart()` / `onStop()` replace `onEnable` / `onDisable`: the run state is reset before `onStart`, and the
  state returns to idle after `onStop`.

A macro that fights takes its weapon from `WeaponChoice` and fights with `Engage.fight`; see
[Fighting](ACTUATION.md#fighting).

Increment `stateTicks` yourself in `onTick`, after your early-return guards.

## 4. Drawing on the HUD

Return a [`HudComponent`](../src/main/java/io/github/bogdanvelicu/kelpie/util/hud/HudComponent.java) from
`hudComponent()`. It's drawn every frame **while the module is enabled** and `visible()` is true —
no self-gating needed. Draw through [`HudCanvas`](../src/main/java/io/github/bogdanvelicu/kelpie/util/hud/HudCanvas.java):

```java
@Override
public HudComponent hudComponent() {
    return new HudComponent() {
        @Override public boolean visible() { return /* extra gate, e.g. on the right island */; }
        @Override public void render(HudCanvas c) {
            c.rect(4, 4, 120, 14, 0x90000000);           // x, y, w, h, ARGB
            c.text("Score: " + score, 8, 7, 0xFFFFFFFF);  // text, x, y, ARGB
        }
    };
}
```

`HudCanvas`: `width()`, `height()`, `text`/`textNoShadow`/`centeredText`, `rect`, `textWidth`,
`lineHeight`. Colors are **ARGB** (`0xFFRRGGBB`); a zero alpha byte is auto-promoted to opaque.
**Never** touch `GuiGraphics`/`GuiGraphicsExtractor`/`HudElementRegistry` directly — the adapter
owns the version differences.

## 5. Utilities (the Minecraft adapter layer)

Reach for these in [`util/`](../src/main/java/io/github/bogdanvelicu/kelpie/util) before touching Mojang classes
(the package of each is given; [`ARCHITECTURE.md`](ARCHITECTURE.md) lists all of them):

- **`client/ChatUtil`** — `send(msg)`, `sendPrefixed(msg)` (client-side chat). `§` color codes work.
- **`event/LocationListener`**, **`event/WorldListener`** — told once when the island or spot on it changes, or the
  world does. Use them instead of comparing the area or `mc.level` every tick.
- **`event/ChatListener`** — the incoming-chat feed behind `Module#onChat`. Use it directly only to
  observe chat while the module is disabled (`onText(text -> …)` or `register((text, raw, overlay) -> …)`),
  or `addFilter(...)` to hide game messages. Prefer it over any mixin on the chat packet.
- **`client/Clock`** — `now()`: the time in ms. Use it instead of `System.currentTimeMillis()` for anything the
  module measures, so timeouts keep their length when the gametests run faster than real time.
- **`client/Scheduler`** — defer work on the client thread instead of spawning threads or sleeping:
  `after(ticks, runnable)` (one-shot), `every(ticks, runnable)` (repeat), `repeatWhile(ticks, task)`
  (repeat until the task returns false). One tick ≈ 50 ms.
- **`game/EntityUtil`** — loaded entities: `all()`, `players()`, `inRange(blocks)`, `where(predicate)`,
  `nearest(predicate)`, `armorStands()` (named Skyblock holograms/mob nametags), `name(e)` /
  `displayName(e)` (§-stripped), `distance(e)`, `bodyUnder(tag)` (the mob under a nametag).
  Null-safe (empty when no world).
- **`game/WorldUtil`** — blocks/position: `blockName(pos)` (path, e.g. `diamond_ore`), `blockId(pos)`
  (namespaced), `blockAt(pos)` (`BlockState`), `isAir(pos)`, `playerPos()`, `playerVec()`,
  `playerEye()`.
- **`game/ItemUtil`** — item inspection: `name(stack)`, `lore(stack)` (both §-stripped),
  `skyblockId(stack)` (reads `ExtraAttributes.id`, e.g. `HYPERION`), `isSkyblockItem(stack)`,
  `heldItem()`, `inventory()`.
- **`render/Render3D`** — world-space rendering (ESP). Call from `onTick()`; the framework captures
  each tick's shapes and re-submits them every frame (no flicker). `box(aabb, argb, throughWalls)`,
  `filledBox(aabb, strokeArgb, fillArgb, throughWalls)`, `entityBox(entity, argb, throughWalls)`,
  `line(a, b, argb)`, `tracerTo(vec, argb)`, `tracerToEntity(entity, argb)`, `text(str, vec, argb)`,
  `nametag(entity, label, argb)`. Colours are ARGB ints. Built on Mojang's gizmo system (no
  mixin/shaders). **Worked example: `modules/mining/ChestSolver`.**
- **`container/ContainerUtil`** — open-container reading + slot-click automation (chest macros, GUI
  solvers). `isOpen()`, `title()` / `titleContains(s)`, `size()` / `containerSize()` (GUI grid =
  total − 36 player slots), `item(index)`, `carried()`, `find(pred)` / `findByName` / `findBySkyblockId`
  / `findByLore` (GUI grid only; `findAll` includes player slots), and clicks: `leftClick`, `rightClick`,
  `shiftClick`, `middleClick`, `swapToHotbar(slot, hotbar)`, `dropOne` / `dropStack`, plus raw
  `click(slot, button, ContainerInput)`. GUIs react over several ticks — click, then re-read on a later
  tick via the `Scheduler`; don't burst clicks in one tick.
- **`hypixel/PlayerListUtil`** — `infos()` (tab-list `PlayerInfo`s), `igns()` (names in the tab list).
- **`hypixel/HypixelUtil`** — `onHypixel()`, `strip(s)` (remove `§` codes), `sidebarLines()` (scoreboard
  lines), `inArea(island)`, `inZone(spots...)`, `purse()`, `boosterCookieActive()`.

**Actuation:** key holds/clicks/hotbar/queued GUI clicks (`util/input`), the rotation
manager and raycasts (`util/rotation`), the A* pathfinder and path walker (`util/path`), cached block
and entity scanners (`util/world`) and container waiting (`ContainerWatcher`) are documented in
[`ACTUATION.md`](ACTUATION.md), including the owner/release contract and threading rules.

The adapter layer covers chat I/O, scheduling, entity/world/item
reads, HUD overlays, world-space/ESP rendering (`Render3D`), and open-container reading + slot-click
automation (`ContainerUtil`). If a feature genuinely needs a Minecraft capability no adapter exposes,
**verify the exact signature with javap** (section 8) and prefer a small addition to the relevant `util/`
helper over reaching into Minecraft from a module.

If you need Minecraft state no utility exposes yet, prefer adding a small method to `util/` over
scattering raw `Minecraft.getInstance()` calls through the module — that keeps modules portable and
is where any version difference gets isolated. Verify exact Mojang method names against the
`javap` output for the loom jars (section 8); **do not guess API.**

## 6. Registering the module

Two edits, both tiny:

1. Create `modules/<area>/MyFeature.java`. The area is the game content the feature belongs to
   (`mining`, `solvers`, `qol`, …), not its GUI category; see [`ARCHITECTURE.md`](ARCHITECTURE.md).
2. Add one line to [`ModuleRegistry`](../src/main/java/io/github/bogdanvelicu/kelpie/module/ModuleRegistry.java),
   alphabetically:
   ```java
   register(new MyFeature());
   ```

That's it. Config persistence, a toggle key (unbound until the player sets one in the
ClickGUI), and per-tick dispatch are wired automatically.

## 7. Behaviour rules

- Keep a module minimal and correct rather than adding speculative behaviour.
- Name magic numbers, and say in a short comment what a non-obvious value means.
- Mark heuristics and approximations in the Javadoc so they can be tightened later.

## 8. Build and verify

`./gradlew chiseledBuild` must be green, and so must the gametest suites your module touches. The commands, flags and what
each suite covers are in [`TESTING.md`](../TESTING.md). Where a check goes:

- **Unit test (`src/test`)** whenever it can live there: logic that needs no ticks, rendering or server, such as geometry,
  path search on made-up worlds (`BlockSnapshot.of`), parsers and decision rules. `testing/Mc.boot()` sets up Minecraft's
  registries. Walking can be checked here as well: `MoveSim` moves a player on any world, and the walking decisions are in
  `WalkSteer`, which needs no game. `Landing` uses `MoveSim` while walking, to pick the keys for drops and jumps.
- **Gametest (`src/gametest`)** for what has to play for real: movement, input, packets, screens. Waits on things that take
  real time, such as chunks arriving, go between `TestSpeed.normal()` and `TestSpeed.fast()`, or are measured in real time.

Look up real Mojang signatures instead of guessing. After a build, Loom keeps the Minecraft jars in the Gradle cache:

```bash
javap -cp ~/.gradle/caches/fabric-loom/26.4/minecraft-merged.jar net.minecraft.client.Minecraft | grep -i <symbol>
```

## 9. Multi-version (26.2 + 26.4)

Modules are version-agnostic: everything goes through `util/`. If a Mojang API genuinely differs
across versions (it's rare — most of `util/` is shared), isolate it inside the adapter, not the
module. Known pattern: when an interface's method arity differs across versions, implement a class
that declares **both** overloads (see `util/hud/HudManager`), so one source compiles on both.

---

## Module template

```java
package io.github.bogdanvelicu.kelpie.modules.qol;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;

/**
 * <What the feature does, in a sentence or two. Note any approximations here.>
 */
public class FeatureName extends Module {
    private final BooleanSetting example = bool("Example", "What it does.", true);

    public FeatureName() {
        super("Feature Name", Category.QOL, "Short description.");
    }

    @Override
    public void onTick() {
        // per-tick logic; mc.player / mc.level may be null — guard them
    }
}
```

Then add `register(new FeatureName());` to `ModuleRegistry`, and run `./gradlew chiseledBuild`.
