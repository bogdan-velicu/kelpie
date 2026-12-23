package io.github.bogdanvelicu.kelpie.modules.slayer;

import io.github.bogdanvelicu.kelpie.modules.combat.FarmRoute;
import io.github.bogdanvelicu.kelpie.modules.combat.MobChoice;
import io.github.bogdanvelicu.kelpie.modules.combat.MobWatch;
import io.github.bogdanvelicu.kelpie.modules.common.Engage;
import io.github.bogdanvelicu.kelpie.modules.common.Hunted;
import io.github.bogdanvelicu.kelpie.modules.common.Weapon;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.path.Pathfinder;
import io.github.bogdanvelicu.kelpie.util.path.RoamPoints;
import io.github.bogdanvelicu.kelpie.util.path.WalkArea;
import io.github.bogdanvelicu.kelpie.util.world.EntityScanner;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Kills the Endermen of the Void Sepulture around the place the macro was started, the way Mob Farm does: the nearest on
 * foot, else along a round of the places where they turn up. The player's own minibosses come before anything else;
 * everybody's bosses and other players' minibosses are left alone.
 */
final class EndermanFarm {
    static final double RADIUS = 40;
    private static final long SKIP_MS = 30_000;
    private static final long HIT_MS = 3_000;
    private static final int MEASURE_TICKS = 5;
    private static final float AIM_SPEED = 20;
    private static final int CLICK_GAP = 3;
    /** A miniboss that appears this near (blocks) within this long (ms) of the chat line is the player's own. */
    private static final double MINE = 15;
    private static final long MINE_MS = 3_000;
    /** It takes the place of a mob just killed: this near (blocks) to one the player killed this lately (ms), the chat line is not waited for. */
    private static final double KILLED_NEAR = 3;
    private static final long KILLED_MS = 1_500;
    /** The boss comes up to a second after the chat line, and that may be late itself (ms). */
    private static final long BOSS_MS = 5_000;
    /** A mob gone for stays that this long (ticks) without a tag over it or a way to it: after a teleport both come late. */
    private static final int KEEP = 10;
    /** After this long (ticks) of somebody else's line over it, a miniboss is theirs after all. */
    private static final int OTHERS = 20;
    /** The player's own miniboss is tried again this soon (ms) when there was no way to it: it teleports. */
    private static final long SKIP_OWN_MS = 5_000;

    private final Object owner;
    private final String self;
    private final BlockPos home;
    private final WalkArea area;
    private FarmRoute route;
    private List<BlockPos> places = List.of();
    private CompletableFuture<RoamPoints> finding;
    private WalkArea.Reach reach;
    private CompletableFuture<WalkArea.Reach> measuring;
    private int ticks;
    private int measuredAt = -MEASURE_TICKS;

    private Engage engage;
    private Entity target;
    private PathExecutor walker;
    private int walkingTo = -1;
    private final Map<Integer, Long> skipped = new HashMap<>();
    private final MobWatch watch = new MobWatch();
    private final Map<Entity, Long> hit = new HashMap<>();
    /** Minibosses in sight, by entity: whether they are the player's own. */
    private final Map<Integer, Boolean> minibosses = new HashMap<>();
    /** How long (ticks) the nearest "Spawned by" line has named somebody else. */
    private final Map<Integer, Integer> others = new HashMap<>();
    private long minibossAt = Long.MIN_VALUE / 2;
    /** A mob of the player's that died: the boss, or a miniboss, takes its place. */
    private record Death(Vec3 at, long ms) {
    }

    private final Deque<Death> deaths = new ArrayDeque<>();
    /** Those mobs (entity ids), which lie there for a moment. */
    private final Set<Integer> dead = new HashSet<>();
    private final SpawnWatch spawn;
    private final Toughness toughness = new Toughness();
    /** When each mob was hit first, and those (entity ids) that lived through it. */
    private final Map<Entity, Long> hitFirst = new HashMap<>();
    private final Set<Integer> lived = new HashSet<>();
    /** When the target last had its tag and a way to it, and how long (blocks) that was. */
    private int tagged;
    private int reachable;
    private double lastWay;
    /** Whether a mob was gone for since the round was last walked. */
    private boolean fought;
    private int kills;
    private boolean sneaking;
    private String status = "";

    EndermanFarm(Object owner, String self, BlockPos start, SpawnWatch spawn) {
        this.spawn = spawn;
        this.owner = owner;
        this.self = self;
        BlockPos feet = Pathfinder.playerStart();
        this.home = start;
        this.area = WalkArea.around(feet == null ? start : feet, RADIUS);
        this.finding = area == null ? null : area.roamPoints();
    }

    /** Chat says that one of the player's own has spawned. */
    void miniboss(long now) {
        minibossAt = now;
    }

    /** Whether the miniboss {@code id} (an entity) is known to be the player's own. */
    boolean owns(int id) {
        return minibosses.getOrDefault(id, false);
    }

    /** Whether the player has hit the mob {@code id} (an entity). */
    boolean struck(int id) {
        return hit.keySet().stream().anyMatch(e -> e.getId() == id);
    }

    /** Where the boss may come that chat has just told of: where the player's mobs died, or are about to be seen dead. */
    List<Vec3> spawnPlaces(long now) {
        List<Vec3> out = new ArrayList<>(deaths.stream().filter(d -> now - d.ms <= BOSS_MS).map(Death::at).toList());
        hit.forEach((e, ms) -> {
            if (now - ms <= HIT_MS) {
                out.add(e.position());
            }
        });
        return out;
    }

    /** The best place around to fight the boss at. */
    Vec3 arena(LocalPlayer p) {
        BlockPos feet = Pathfinder.playerStart();
        List<Vec3> players = EntityUtil.players().stream().filter(o -> o != p && !EntityUtil.isNpcPlayer(o)).map(Entity::position).toList();
        List<Vec3> bosses = Things.near(p.position(), RADIUS).stream().filter(t -> SlayerText.isBoss(t.name())).map(Thing::at)
                .map(a -> new Vec3(a.x, a.y - 3, a.z)).toList(); // its tag hangs over it
        Vec3 at = Arena.choose(p.level(), feet == null ? p.blockPosition() : feet, places,
                to -> reach == null ? Double.POSITIVE_INFINITY : reach.to(to.x, to.y, to.z), players, bosses);
        log(String.format(java.util.Locale.ROOT, "place for the fight: %.0f blocks off, floor %.0f%% here, %.0f%% there; %d players and %d bosses about",
                at.distanceTo(p.position()), 100 * Arena.open(p.level(), feet == null ? p.blockPosition() : feet),
                100 * Arena.open(p.level(), BlockPos.containing(at)), players.size(), bosses.size()));
        return at;
    }

    int kills() {
        return kills;
    }

    String status() {
        return status;
    }

    BlockPos home() {
        return home;
    }

    /** One tick; {@code armed} is whether the weapon is in hand. Returns why it can't go on, or null. */
    String tick(LocalPlayer p, boolean armed) {
        ticks++;
        long now = Clock.now();
        if (route == null && finding != null && finding.isDone()) {
            RoamPoints found = finding.join();
            places = found.points();
            finding = null;
            route = new FarmRoute(found.points().stream()
                    .map(b -> new double[]{b.getX() + 0.5, b.getY(), b.getZ() + 0.5}).toList(), found.cost());
            log(found.points().size() + " points to walk to around " + home.toShortString());
        }
        countKills(now);
        measure(p);
        List<Entity> own = new ArrayList<>();
        List<Entity> mobs = new ArrayList<>();
        look(p, now, own, mobs);
        if (route != null) {
            mobs.forEach(e -> route.mobAt(e.getX(), e.getY(), e.getZ()));
            route.playerAt(p.getX(), p.getY(), p.getZ(), now);
        }
        skipped.values().removeIf(until -> until < now);
        watch.look(p, mobs, now);
        choose(p, own, watch.open(mobs, target, now));
        if (target != null) {
            fought = true;
            return fight(p, now, armed);
        }
        if (fought && route != null) { // on the way the player goes, not back to where the round was left
            fought = false;
            route.resume(p.getX(), p.getZ(), MobWatch.heading(p), now);
        }
        roam(now);
        return null;
    }

    private void look(LocalPlayer p, long now, List<Entity> own, List<Entity> mobs) {
        List<Thing> lines = null;
        for (Entity e : EntityScanner.query().around(Vec3.atCenterOf(home)).within(RADIUS).where(EntityUtil::isMob).alive().list()) {
            Entity tag = tagOf(e);
            String name = tag == null ? "" : EntityUtil.displayName(tag);
            // After a teleport its tag comes later, and until then it may stand under another mob's.
            if (tag == null || owns(e.getId()) && !SlayerText.isMiniboss(name)) {
                if (owns(e.getId())) {
                    own.add(e);
                } else if (e == target && ticks - tagged <= KEEP) {
                    mobs.add(e);
                }
                continue;
            }
            if (e == target) {
                tagged = ticks;
            }
            if (SlayerText.dead(name)) {
                died(e, name, now);
                continue;
            }
            if (SlayerText.isBoss(name)) {
                continue;
            }
            if (SlayerText.isMiniboss(name)) {
                lines = lines == null ? Things.near(Vec3.atCenterOf(home), RADIUS + 5) : lines;
                if (mine(p, e, tag, lines, now)) {
                    own.add(e);
                }
            } else if (SlayerText.isMob(name)) {
                mobs.add(e);
            }
        }
    }

    /**
     * The line over {@code e} that says what it is: the one most nearly right over it. Others stand near it, too, such as
     * the "Spawned by" line of a boss that walks through it, which hangs lower and so is nearer to the mob.
     */
    private static Entity tagOf(Entity e) {
        Entity best = null;
        double beside = Double.MAX_VALUE;
        for (Entity a : EntityUtil.armorStands()) {
            double d = Math.hypot(a.getX() - e.getX(), a.getZ() - e.getZ());
            if (d < beside && EntityScanner.tagSitsOn(a.position(), e) && !kind(EntityUtil.displayName(a)).equals("other")) {
                best = a;
                beside = d;
            }
        }
        return best;
    }

    private boolean mine(LocalPlayer p, Entity e, Entity tag, List<Thing> lines, long now) {
        Thing t = Things.of(tag);
        String by = lines.stream().filter(l -> SlayerText.owner(l.name()) != null && FightReader.belongs(l, t))
                .min(FightReader.nearest(t)).map(l -> SlayerText.owner(l.name())).orElse(null);
        if (by != null) {
            // It may just be passing somebody else's boss: only a line that stays makes a known one another's.
            boolean own = by.equalsIgnoreCase(self);
            int ticksOthers = own ? 0 : others.merge(e.getId(), 1, Integer::sum);
            if (own || !owns(e.getId()) || ticksOthers >= OTHERS) {
                minibosses.put(e.getId(), own);
            }
            if (own) {
                others.remove(e.getId());
            }
            return owns(e.getId());
        }
        others.remove(e.getId());
        Boolean known = minibosses.get(e.getId());
        if (known == null && deaths.stream().anyMatch(d -> now - d.ms < KILLED_MS && e.position().distanceTo(d.at) < KILLED_NEAR)) {
            minibosses.put(e.getId(), true);
            log("a miniboss without a \"Spawned by\" line: it came where the player had just killed, so it is their own");
            return true;
        }
        if (known == null || !known && now - minibossAt < MINE_MS && e.tickCount < MINE_MS / 50) {
            Boolean before = known;
            known = now - minibossAt < MINE_MS && e.distanceTo(p) < MINE;
            minibosses.put(e.getId(), known);
            if (known.equals(before)) {
                return known;
            }
            log("a miniboss without a \"Spawned by\" line: " + (known ? "it came with the chat line, so it is the player's own" : "left alone"));
        }
        return known;
    }

    /** Its tag shows no health: nothing more is to be done to it, though it takes a moment to fall over. */
    private void died(Entity e, String tag, long now) {
        // The player's own miniboss counts for them whoever killed it.
        if ((hit.containsKey(e) && now - hit.get(e) <= HIT_MS || owns(e.getId())) && dead.add(e.getId())) {
            deaths.addLast(new Death(e.position(), now));
            if (deaths.size() > 8) {
                deaths.removeFirst();
            }
            spawn.killed(tag, now);
            if (hitFirst.containsKey(e) && !lived.contains(e.getId())) {
                toughness.died(kindOf(tag));
            }
        }
        if (e == target) {
            dropTarget();
        }
    }

    private void measure(LocalPlayer p) {
        if (measuring != null && measuring.isDone()) {
            reach = measuring.join();
            measuring = null;
        }
        if (area != null && measuring == null && ticks - measuredAt >= MEASURE_TICKS && (p.onGround() || reach == null)) {
            BlockPos feet = Pathfinder.playerStart();
            if (feet != null) {
                measuredAt = ticks;
                measuring = area.reach(feet, MobChoice.LOST + 4);
            }
        }
    }

    /** One of the player's own minibosses is always known of: the game says so with a sound and in chat. */
    private void choose(LocalPlayer p, List<Entity> own, List<Entity> mobs) {
        if (target != null && (target.isRemoved() || target instanceof LivingEntity l && l.isDeadOrDying())) {
            dropTarget();
        }
        if (target != null && Hunted.is(target)) {
            hit.remove(target); // its end is not this farm's doing
            dropTarget();
        }
        boolean first = !own.isEmpty() && !own.contains(target);
        if (target != null && Finish.goesOn(hit.containsKey(target), owns(target.getId()), first, engage != null && engage.moving(),
                p.distanceTo(target), Math.sqrt(target.distanceToSqr(Vec3.atCenterOf(home))))) {
            return;
        }
        Entity begun = own.stream().filter(e -> hit.containsKey(e) && !skipped.containsKey(e.getId())).findFirst().orElse(null);
        if (begun != null && begun != target) {
            dropTarget();
            target = begun;
            return;
        }
        if (reach == null || !first && target != null && engage != null && !engage.moving()) {
            return;
        }
        // While there is no way to an own miniboss, the others are better than walking off.
        List<Entity> open = own.stream().filter(e -> !skipped.containsKey(e.getId()) && way(e) <= (e == target ? MobChoice.LOST : MobChoice.DETOUR)).toList();
        List<Entity> choice = (open.isEmpty() ? mobs : open).stream().filter(e -> !skipped.containsKey(e.getId())).toList();
        double[] ways = choice.stream().mapToDouble(this::way).toArray();
        int was = choice.indexOf(target);
        if (was >= 0 && ways[was] < Double.POSITIVE_INFINITY) {
            reachable = ticks;
            lastWay = ways[was];
        } else if (was >= 0 && ticks - reachable <= KEEP) {
            ways[was] = lastWay;
        }
        int next = MobChoice.pick(ways, MobWatch.turns(p, choice), was);
        if (next == was && was >= 0) {
            return;
        }
        if (next >= 0 || was < 0) {
            if (target != null) {
                log("leaves #" + target.getId() + " unhurt: " + (was < 0 ? "no longer among those to choose from" : "way " + Math.round(ways[was]))
                        + (next < 0 ? "" : "; for #" + choice.get(next).getId() + ", way " + Math.round(ways[next])));
            }
            dropTarget();
        }
        if (next >= 0) {
            target = choice.get(next);
            tagged = reachable = ticks;
            lastWay = ways[next];
        }
    }

    private double way(Entity e) {
        return reach.to(e.getX(), e.getY(), e.getZ());
    }

    private String fight(LocalPlayer p, long now, boolean armed) {
        cancelWalk();
        status = own() ? "Fighting a miniboss." : "Killing Endermen.";
        if (!armed) {
            return null;
        }
        if (engage == null || engage.target() != target) {
            int slot = p.getInventory().getSelectedSlot();
            engage = Engage.fight(owner, target, Weapon.of(slot, p.getInventory().getItem(slot)), AIM_SPEED, CLICK_GAP);
        }
        Engage.Status s = engage.tick(p);
        if (engage.clicked() || engage.landed()) {
            hit.put(target, now);
            hitFirst.putIfAbsent(target, now);
        }
        // Sneaking hits harder, and slower feet are no matter to one that stands.
        boolean sneak = s == Engage.Status.AIMING && !engage.moving() && p.onGround() && tough(now);
        if (sneak != sneaking) {
            sneaking = sneak;
            InputManager.set(owner, InputKey.SNEAK, sneak);
        }
        if (s == Engage.Status.UNREACHABLE) {
            log("no way to #" + target.getId() + (owns(target.getId()) ? ", the own miniboss" : ""));
            skipped.put(target.getId(), now + (owns(target.getId()) ? SKIP_OWN_MS : SKIP_MS));
            dropTarget();
        }
        return s == Engage.Status.CANT_HURT || s == Engage.Status.NO_ARROWS ? engage.problem() : null;
    }

    /** Whether the target takes more than one hit. */
    private boolean tough(long now) {
        Entity tag = tagOf(target);
        String name = tag == null ? "" : EntityUtil.displayName(tag);
        long since = hitFirst.containsKey(target) ? now - hitFirst.get(target) : -1;
        if (since >= Toughness.ONE_HIT_MS && !kindOf(name).isEmpty() && !SlayerText.dead(name) && lived.add(target.getId())) {
            toughness.lived(kindOf(name));
        }
        return own() || toughness.sneaks(kindOf(name), since);
    }

    private static String kindOf(String tag) {
        return SlayerText.MOBS.stream().filter(tag::contains).findFirst().orElse("");
    }

    private boolean own() {
        return owns(target.getId());
    }

    private void countKills(long now) {
        hit.entrySet().removeIf(h -> {
            Entity e = h.getKey();
            if (e.isRemoved() || e instanceof LivingEntity l && l.isDeadOrDying()) {
                kills += now - h.getValue() <= HIT_MS ? 1 : 0;
                if (e instanceof LivingEntity l && l.isDeadOrDying()) {
                    Entity tag = tagOf(e);
                    died(e, tag == null ? "" : EntityUtil.displayName(tag), now);
                }
                hitFirst.remove(e);
                lived.remove(e.getId());
                return true;
            }
            return false;
        });
    }

    private void roam(long now) {
        int next = route == null ? -1 : route.next(now);
        if (next < 0) {
            cancelWalk();
            status = route == null ? "Looking around." : "No Endermen around here.";
            return;
        }
        if (walker != null && walkingTo == next && walker.state() == PathExecutor.State.FAILED) {
            route.failed(next, now);
            cancelWalk();
            return;
        }
        if (walker == null || walker.isDone() || walkingTo != next) {
            double[] at = route.at(next);
            walkingTo = next;
            walker = PathExecutor.walkTo(owner, Goal.near(BlockPos.containing(at[0], at[1], at[2]), 3));
            status = "Looking for Endermen.";
        }
    }

    /** Lets go of the mob and the walk: the boss is there, a menu is open, or it is over. */
    void pause() {
        dropTarget();
        cancelWalk();
        InputManager.releaseAll(owner);
    }

    /** What a tag is, for the log: "Spawned by" lines hold names. */
    private static String kind(String tag) {
        return SlayerText.isMiniboss(tag) ? "miniboss" : SlayerText.isMob(tag) ? "mob" : SlayerText.isBoss(tag) ? "boss" : "other";
    }

    private void dropTarget() {
        if (target != null && hit.containsKey(target) && !target.isRemoved() && target instanceof LivingEntity l && !l.isDeadOrDying()) {
            Entity tag = tagOf(target);
            log("leaves #" + target.getId() + " after hitting it: tag " + (tag == null ? "none" : kind(EntityUtil.displayName(tag))) + ", way " + (reach == null ? -1 : Math.round(way(target))));
        }
        target = null;
        if (sneaking) {
            sneaking = false;
            InputManager.release(owner, InputKey.SNEAK);
        }
        if (engage != null) {
            engage.cancel();
            engage = null;
        }
    }

    private void cancelWalk() {
        if (walker != null) {
            walker.cancel();
            walker = null;
            walkingTo = -1;
        }
    }

    private static void log(String line) {
        DebugLog.log("voidgloom", line);
    }
}
