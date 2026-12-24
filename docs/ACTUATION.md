# Actuation framework (input, rotation, path, world, container, ESP)

The shared layer that macros, solvers, ESP and helpers act through. Read
[`AUTHORING.md`](AUTHORING.md) first; this guide only adds the actuation APIs. Package layout
and dependency rules are in [`ARCHITECTURE.md`](ARCHITECTURE.md).

| Need | Package | Entry points |
|---|---|---|
| press keys, click, swap hotbar, click GUI slots | `util/input` | `InputManager`, `InputSequence`, `InputKey` |
| look at things | `util/rotation` | `RotationManager`, `RotationTarget`, `Rotation`, `Raycast` |
| walk somewhere | `util/path` | `PathExecutor`, `FarWalk`, `Pathfinder`, `Goal`, `PathSettings` |
| find blocks / mobs | `util/world` | `BlockScanner`, `EntityScanner` |
| read / wait for GUIs | `util/container` | `ContainerUtil`, `ContainerWatcher` |
| draw ESP | `util/render` | `Render3D` |

## Hard rules

- No staff or nick detection, no reactions to server checks (teleport or rotation), no packet spoofing:
  the framework presses the player's own keys and turns the player's own view.
- Delays in this framework are fixed. Module aim is eased the same way every time, except for the camera on a
  walk, which varies from walk to walk (`HumanLook`, seeded; `humanize(false)` makes it face the path exactly), and the
  Voidgloom Macro's (`HumanAim`, with reaction times in `Reactions`).
- Never call raw window input (GLFW on 26.2, SDL on 26.4). Go through `InputManager`.
- Keybinds default to unbound (`InputConstants.UNKNOWN.getValue()`).

## Ownership and the release contract

Every actuation request takes an **owner** — pass `this` (your module). The framework guarantees:

| Event | Effect |
|---|---|
| your module is disabled (`setEnabled(false)`, keybind toggle) | **immediately**: all your key holds and pending clicks are dropped (keys go back to their physical state), your `InputSequence`s are cancelled, your rotation request ends, your `PathExecutor` walks are cancelled, your `BlockScanner` scans are closed |
| world change / disconnect | everything from every owner is released, all scanner caches dropped |
| a screen macros pause behind opens (inventory, a container, pause; not the chat or the mod's own screens, see `ScreenPolicy`) | all key holds are released, new `hold`s are refused (return `false`) and the camera stands still until it closes, then turns go on; clicks into the container and `InputSequence` container steps still work |
| a hold's tick count runs out | that hold ends |

So `onDisable()` does **not** need to release anything the framework handed out. Release earlier
yourself when your state machine moves on (`InputManager.releaseAll(this)`,
`RotationManager.cancelAll(this)`, `walker.cancel()`).

## Threading and tick order

Everything is **client thread only**, except the A* search itself, which runs on one background
thread on a block snapshot. Per client tick:

1. **Start of tick** (`util/input/Actuation.startTick`, before vanilla reads input): world-change check →
   `PathExecutor` walks step → `InputManager.preTick` (runs `InputSequence` steps, expires and asserts
   holds, hands queued clicks to vanilla).
2. Vanilla tick: `handleKeybinds` consumes the clicks, the player moves with the held keys.
3. **End of tick**: `Scheduler` → **modules' `onTick()`** → `RotationManager.tick` (applies this tick's
   turn) → `BlockScanner.tick` (scan budget) → `Render3D` snapshot.

Consequences: a `hold`/`leftClick` you issue in `onTick()` takes effect at the start of the **next**
tick (one-tick latency, always the same). A rotation you request in `onTick()` is applied the same
tick. Never call any of this from another thread, a `CompletableFuture` callback that runs off-thread,
or a render callback.

---

## 1. `util/input` — keys, clicks, hotbar, GUI clicks

```java
// Hold W for 20 ticks, then let go automatically.
InputManager.hold(this, InputKey.FORWARD, 20);
// Hold sneak until told otherwise.
InputManager.hold(this, InputKey.SNEAK);
InputManager.release(this, InputKey.SNEAK);
// Per-tick "should this be down" style.
InputManager.set(this, InputKey.ATTACK, shouldMine);   // holding ATTACK mines the looked-at block
// One jump.
InputManager.tap(this, InputKey.JUMP);
// One vanilla left/right click on whatever is under the crosshair (aim first, see §2).
InputManager.leftClick(this);
InputManager.rightClick(this);
// Hotbar.
InputManager.selectHotbar(2);
```

`InputKey`: `FORWARD BACK LEFT RIGHT JUMP SNEAK SPRINT ATTACK USE`. Holds write the vanilla
`KeyMapping`'s pressed state directly (works with toggle-sprint/sneak, and whatever the player bound).
Clicks go through vanilla's own click counter, so attack cooldown, swing, block/entity choice and use
delay behave exactly like a real click. Several owners may hold the same key; it is up while any
holds it.

### Queued GUI work: `InputSequence`

For anything that clicks container slots, use a sequence — it paces actions (default one action per
tick, `actionGap(n)` to change; fixed, never random), fails instead of clicking into the wrong GUI,
and is cancelled with its owner.

```java
InputSequence.of(this)
        .waitForContainer(t -> t.contains("Forge"), 40)   // locks the click target to this GUI
        .clickSlotWhere(s -> ItemUtil.name(s).contains("Claim"), 0, ContainerInput.PICKUP)
        .waitTicks(4)
        .shiftClickSlot(13)                                 // QUICK_MOVE
        .swapSlot(20, 0)                                    // SWAP with hotbar 0
        .closeContainer()
        .onDone(() -> state = State.IDLE)
        .onFail(reason -> ChatUtil.sendPrefixed("Forge: " + reason))
        .start();
```

Steps: `run`, `waitTicks`, `waitUntil(cond, timeout)`, `waitForContainer(title, timeout)`,
`hold`, `release`, `leftClick`, `rightClick`, `selectHotbar`, `clickSlot(slot, button, ContainerInput)`,
`leftClickSlot`, `rightClickSlot`, `shiftClickSlot`, `middleClickSlot`, `swapSlot`,
`clickSlotWhere(pred, button, input)`, `leftClickSlotWhere`, `shiftClickSlotWhere`, `closeContainer`.
`ContainerInput` (this MC era's replacement for `ClickType`): `PICKUP QUICK_MOVE SWAP CLONE THROW
QUICK_CRAFT PICKUP_ALL`. The click goes through `MultiPlayerGameMode.handleContainerInput(containerId,
slot, button, input, player)` — that is the real name on both 26.2 and 26.4
(`handleInventoryMouseClick` no longer exists). A slot click fails the sequence ("container changed")
when the open container's id differs from the one locked by the first click or the last
`waitForContainer`.

## 2. `util/rotation` — looking at things

```java
// Ease toward a mob's centre at up to 12°/tick; one request per owner, re-requesting is fine.
RotationRequest aim = RotationManager.lookAt(this, mob, RotationManager.PRIORITY_AIM, 12f);
if (aim.isOnTarget(2f) && Raycast.isLookingAt(mob)) {
    InputManager.leftClick(this);
}
// A block, fixed angles, yaw only, a moving point:
RotationManager.request(this, RotationTarget.block(pos), RotationManager.PRIORITY_NORMAL, 8f);
RotationManager.lookAt(this, 90f, 10f, RotationManager.PRIORITY_NORMAL, 8f);
RotationManager.request(this, RotationTarget.yaw(180f), RotationManager.PRIORITY_NORMAL, 6f);
RotationManager.request(this, RotationTarget.tracking(() -> beacon == null ? null : beacon.center()), 50, 10f);
// Options on the handle:
aim.easing(RotationRequest.Easing.LINEAR)   // constant speed (default SMOOTH: accelerate, then brake onto it;
                                            // TRACK: 45% of the error per tick, for steering loops)
   .acceleration(8f)                         // SMOOTH: max speed-up per tick (default 35% of speed)
   .expireAfter(40)                          // end after 40 ticks
   .cancelOnTarget(1f);                      // end once within 1°
RotationManager.cancelAll(this);
```

- The highest priority wins; newest wins a tie. `PRIORITY_PATH (10) < PRIORITY_NORMAL (50) <
  PRIORITY_AIM (100)`; a path walk never overrides a module's aim.
- The turn is applied once per tick and vanilla interpolates the frames, so it is smooth at any FPS and
  the per-tick angles depend only on the request (deterministic; no jitter, no GCD games).
- **Free Look:** only the player's heading is written, never the camera. With Free Look on, the player keeps
  looking around while the macro's aim eases underneath. Nothing to do on your side.
- A request ends when cancelled, expired, its target is gone (entity removed / supplier returns null),
  its owner is disabled, or the world changes.
- `Rotation`: `between(a, b)`, `toward(vec)`, `toward(entity)`, `player()`, `direction()`,
  `distanceTo(other)`, `wrap(deg)`.
- `Raycast`: `block(rotation, reach)`, `entity(rotation, reach, filter)`, `wouldHit(rotation,
  entity|pos, reach)`, `isLookingAt(entity|pos)` (vanilla crosshair target), `canSee(point)`,
  `blockReach()`, `entityReach()`.
- The **Rotation Debug HUD** module shows the manager's target, owner, priority, step and queue, and
  the Free Look camera on its own row.

## 3. `util/path` — walking somewhere

```java
private PathExecutor walker;

// start (client thread): searches in the background, then walks
walker = PathExecutor.walkTo(this, Goal.near(npcPos, 2))
        .sprint(true)               // default on
        .faceMovement(true)         // default on; false = strafe without turning
        .rotationSpeed(14f)
        .arriveTolerance(0.5)
        .onArrive(() -> state = State.TALK)
        .onFail(reason -> fail("Couldn't walk there: " + reason));

// in onTick: either use the callbacks or poll
if (walker != null && walker.isDone() && !walker.hasArrived()) { ... walker.failure() ... }
```

Goals (feet positions): `Goal.block(pos)`, `Goal.near(pos, radius)` (Chebyshev radius, ±1 Y),
`Goal.xz(x, z, yHint)`; or implement `Goal` (must be immutable — it runs on the search thread).

Movement model: walk, diagonal (never cuts corners), one-block step-ups (jump), drops up to
`maxFall` (3), one-block gap jumps, swimming. With Jump Boost on the player, higher ledges and deeper drops are allowed
(`useJumpBoost(false)` turns that off). A rise up to the player's step height is walked up without a jump: slabs, and
whole blocks with an Autostep Talisman. Costs: water `+3`, danger blocks (fire, magma, cactus,
berry bush, campfire, wither rose, dripstone, cobweb, powder snow) `+10`, lava forbidden unless
`allowLava`. Limits: `maxNodes` (150k), `timeoutMs` (2000), region `maxRange` (400) plus margins.
Not modelled: ladders/vines, doors, parkour beyond one-block gaps, placing blocks. Blocks are
broken only with a `DigRule` (below).
Costs are time, counted in blocks run at the player's own speed (`runSpeed`, filled in by the walker): a jump, climb or
drop costs the ticks it takes (`TravelClock`), so the faster the player, the longer a way round is worth it.

**Teleporting:** with `teleport(true)` the walker also teleports with an Aspect of the End or Void on the hotbar, keeping
`manaReserve` mana. Macros get their settings from `Travel.settings()`, which follows the shared Allow Teleporting switch.
`TravelPlanner` plans the way on foot, then searches for a mix of running and flying (`PathNode.Move.FLIGHT`: hops through the
air, `via`), and takes the mix only when it saves clearly more than the clock's error. There is nothing to ask for: gaps
are flown over when that is faster or the only way. `FlightPilot` picks each click from where the player really is.
How long a hop and a run take is learned from the player's own walks (`TravelPace`, medians within bounds, until the game is
closed), mana from `ManaModel`. A click for a speed bonus is made only after one was measured (`SpeedBonus`). In the
Dwarven Mines searches can use the shipped navigation graph (`NavPlanner`; `useNavGraph`).

```java
PathSettings s = new PathSettings().maxFall(2).allowGapJumps(false).waterPenalty(8).timeoutMs(500);
PathExecutor.walkTo(this, Goal.block(target), s);
// Search only (e.g. "is it reachable?"): async on the client thread, poll the future on later ticks.
CompletableFuture<PathResult> f = Pathfinder.findAsync(Pathfinder.playerStart(), Goal.block(target), s);
// ...next ticks: if (f.isDone()) { PathResult r = f.join(); if (r.usable()) ... r.nodes() ... }
```

**Far away:** a chunk that is not loaded is a wall to the search, so a plain walk to a place out of sight fails or stops at
the edge of the loaded area. `FarWalk.start(this, pos, radius, onArrive, onFail)` walks there in legs: along the island's
navigation graph where there is one, else to the edge of what it has seen that promises the shortest way on
(`Goal.explore`), and searches on while walking as chunks arrive. It keeps the chunks it has seen (`TerrainMemory`), so it does
not run into the same dead end twice. When nothing new is left to explore, or leg after leg fails without getting nearer, it
walks as near as it can and fails. Call its `tick()` every tick: it also copies the chunks, a few each tick, and only
those the server has sent and not taken back (`SentChunks`; after a teleport the game can show old ones). `idleMs()` tells how
long it has not got any further.
A walk may also dig: `PathSettings.dig(new DigRule(DigRule.HARD_STONE, MiningCommon::toolSlot))`, or the `FarWalk.start` that takes a
`DigRule`. The search then goes through those blocks at a cost, and the walker clears what is in the way of its next steps.


A module that only helps the player along asks `Actuation.othersInControl(this)` before it starts to move them and every tick
after, and leaves them alone when it is true. A macro says so with `Module.hasControl()`: `MacroModule` does, others override it.

Threading: `findAsync` copies the needed chunk sections on the calling (client) thread and searches on
the `Kelpie-Pathfinder` thread. Do not touch Minecraft from a `thenAccept` on that future; poll
`isDone()` on the tick instead (the executor does). `Pathfinder.find` is the synchronous variant.

Executor behaviour: re-paths when no progress for `stuckTicks` (40), when more than 2.5 blocks off the
path, at the end of a partial path, and after a failed search (fixed 10-tick back-off); fails after
`maxRepaths` (6). While a screen macros pause behind is open it pauses (holds are refused) without counting as stuck.
While walking it publishes to the **Pathfinder Debug HUD** (state, goal, length, explored nodes,
timings; hidden when nothing walks) and draws the remaining path + goal box with `Render3D`
(`renderPath(false)` to turn off).

## 4. `util/world` — finding blocks and mobs

```java
private BlockScanner.Scan ores;

protected void onEnable() {
    ores = BlockScanner.register(this, Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE);
    // or: BlockScanner.register(this, state -> state.is(...))
}
public void onTick() {
    for (BlockPos p : ores.within(32)) { ... }          // nearest first, cached, cheap
    ores.nearest(32).ifPresent(...);
    boolean full = ores.isComplete();                    // false for a few ticks after start / fast moves
}
// closed automatically on disable; ores.close() to stop earlier
```

How it works: per scan, matches are cached per 16³ chunk section; each tick up to 48 uncached sections
are scanned nearest-first within the largest radius you asked for recently; sections whose palette
cannot contain a match are skipped without reading blocks. Client block changes (server updates and
local break/place predictions, hooked in `LevelChunk.setBlockState`) patch the caches exactly, chunk
load/unload invalidates the column, world change clears everything. Results can be incomplete right
after registering (check `isComplete()`), never stale. `BlockScanner.findNow(pred, radius)` is an
uncached one-off scan for small radii.

```java
Optional<Entity> boss = EntityScanner.query()
        .within(30)
        .type(LivingEntity.class)
        .withNametag("Goblin")   // matches the armor-stand nametag floating over the mob
        .alive()
        .nearest();
List<Entity> pigs = EntityScanner.query().type(Pig.class).nameContains("pig").list();
List<ArmorStand> tags = EntityScanner.nametags("Emissary");
Optional<Entity> mob = EntityScanner.mobFor(tag);       // the mob under a nametag
Optional<ArmorStand> tag = EntityScanner.nametagOf(mob); // the nametag over a mob
```

Text matches are case-insensitive substrings of the §-stripped name. A nametag belongs to a mob when it
is within 1 block horizontally and 0–4 blocks above its feet (constants on `EntityScanner`).

## 5. `util/container` — reading and waiting for GUIs

```java
if (ContainerUtil.titleMatches(t -> t.startsWith("Experimentation Table"))) {
    for (ContainerUtil.SlotView v : ContainerUtil.gridSlots()) {
        if (!v.isEmpty() && v.loreContains("Click to claim")) { ... v.index() ... }
    }
}
int slot = ContainerUtil.findSlot(v -> "ENCHANTED_DIAMOND".equals(v.skyblockId()));
String name = ContainerUtil.name(13);
List<String> lore = ContainerUtil.lore(13);
ContainerUtil.close();

ContainerWatcher.awaitOpen(t -> t.contains("Bazaar"), 60).thenAccept(id -> {
    // runs on the client thread; id == -1 on timeout
});
ContainerWatcher.awaitClose(40);
```

`SlotView(index, stack, name, lore, skyblockId, playerInventory)`. `awaitOpen` completes only once the
server has filled the grid (at least one item) — pass `requireItems = false` for menus that may be
empty. The older helpers (`find`, `findByName`, `findBySkyblockId`, `findByLore`, `leftClick`,
`shiftClick`, …) still exist; prefer `InputSequence` for anything that clicks more than once.

## 6. `util/render/Render3D` — ESP primitives

All take ARGB colours; `throughWalls = true` draws without the depth test (classic ESP),
`false` lets terrain hide the shape. Call them from `onTick()`; the framework re-submits each tick's
shapes every frame. Works identically on 26.2 and 26.4 (Mojang gizmos).

| Primitive | Call |
|---|---|
| outline box | `box(aabb, argb, throughWalls)` |
| filled box | `filledBox(aabb, strokeArgb, fillArgb, throughWalls)` |
| block box | `blockBox(pos, strokeArgb, fillArgb /* alpha 0 = outline */, throughWalls)` |
| entity box (interpolated every frame) | `entityBox(e, argb, throughWalls)`, `entityBox(e, stroke, fill, throughWalls)` |
| line | `line(a, b, argb, throughWalls)`, `line(a, b, argb, width, throughWalls)` |
| path / polyline | `polyline(points, argb, throughWalls)` |
| tracer from the crosshair (camera-anchored every frame, always through walls) | `tracer(vec, argb)`, `tracerToEntity(e, argb)` |
| text label | `text(str, vec, argb, scale, throughWalls)` |
| nametag over a mob | `nametag(e, label, argb, throughWalls)` |

Shapes are hidden while the HUD is hidden (F1), like the rest of the overlay.

---

## 7. `modules/common` — shared macro building blocks

Built on the APIs above and shared by macros in several areas. Prefer them over re-implementing the
same loop in a module.

| Class | Use it to |
|---|---|
| `MacroHud` | draw the standard macro status panel (`MacroHud.of(showHud, title, rows)`) |
| `BlockMiner` | break target blocks one at a time with aim and timeouts |
| `RouteWalker` / `MiningRoutes` | walk a saved waypoint route; load, edit (`/kelpie routes …`) and draw routes |
| `MiningCommon` | tool slots, pickaxe-ability and death chat messages, Glacite cold |
| `Engage` | walk to where an entity can really be hit or clicked, aim and click; with a bow, shoot it from a distance |
| `Attack` | only aim and click or shoot, from wherever the player stands |
| `WeaponChoice` / `Weapon` | which weapon to fight with, and how it is used (melee, bow, mage) read from its lore |
| `MiningHeat` | remember what was mined lately, to spread mining and draw the heatmap |

### Fighting

```java
private final WeaponChoice weapons = new WeaponChoice(this::say);

// when the macro starts, before anything else changes the held item:
if (weapons.pick() == null) { stop(WeaponChoice.NONE); return; }

// every tick with a target:
Weapon weapon = weapons.hold();                       // selects its slot; says once which weapon it is
if (engage == null || engage.target() != target) {
    if (engage != null) { engage.cancel(); }
    engage = Engage.fight(this, target, weapon, 20f, 4);   // degrees a tick; ticks between melee hits
}
switch (engage.tick(player)) {
    case UNREACHABLE -> skip(target);
    case CANT_HURT, NO_ARROWS -> stop(engage.problem());
    default -> { }                                    // engage.clicked(), engage.landed()
}
```

`pick()` takes what is held if it is a weapon, else the weapon last fought with. Do not rank weapons by damage, and do not
add a setting for the slot. Mining tools, rods and teleport items are never picked; a mob that needs a mining tool is
fought with `new Engage(..., Kind.ATTACK, ...)`, which clicks with whatever is held.

`Engage` decides where to stand. A fight that decides that itself uses the `Attack` alone: it owns the camera and the
clicks, never the movement keys or the hotbar.

```java
Attack attack = Attack.with(this, weapon, boss, 25f, 1);
switch (attack.tick(player)) { case NO_LINE, STUCK -> moveElsewhere(); ... }
attack.reaches(level, eye, boss.getBoundingBox());    // could it be hit from there?
attack.spots(level, box, Set.of(), from);             // where to hit it from
attack.stop();                                        // give the camera and keys back
```

Walk alongside it with `faceMovement(false)`. A new way of fighting is another `Attack` and a case in `Attack.with`; `MAGE`
is recognised (`Weapon.ability()`: mana, cooldown) but still left-clicks.

---

## Known limitations

- Pathfinding is terrain-only: no ladders/vines/doors, no placing of blocks (and breaking only with a
  `DigRule`), no parkour beyond one-block gaps. The search is A* over loaded chunks, so its goals must be within loaded terrain and `maxRange`,
  except where the navigation graph covers the way.
- Movement keys are re-asserted each tick but vanilla sprint can still drop on collisions or hunger;
  the executor re-presses it while walking straight.
- `BlockScanner` matchers see block states only (no block-entity data such as chest contents).
- Clicks use vanilla's click path, so they are subject to vanilla rules (attack cooldown, `missTime`
  after a missed swing, no clicks while a screen is open).
