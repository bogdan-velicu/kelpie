package io.github.bogdanvelicu.kelpie.modules.slayer;

import io.github.bogdanvelicu.kelpie.modules.common.Engage;
import io.github.bogdanvelicu.kelpie.modules.crimson.dojo.Steps;
import io.github.bogdanvelicu.kelpie.modules.common.Hunted;
import io.github.bogdanvelicu.kelpie.modules.common.SharedSettings;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.client.NetworkStats;
import io.github.bogdanvelicu.kelpie.util.client.PingMeter;
import io.github.bogdanvelicu.kelpie.util.feedback.Attempt;
import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.path.MoveSim;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.path.TeleportItem;
import io.github.bogdanvelicu.kelpie.util.path.Transmission;
import io.github.bogdanvelicu.kelpie.util.rotation.HumanAim;
import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationRequest;
import io.github.bogdanvelicu.kelpie.util.world.BlockScanner;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.List;
import java.util.Set;

/**
 * One fight with the player's own boss: what the {@link FightReader} sees goes to the {@link Brain}, and what that decides
 * is done with the keys, the camera and the {@link Hands}.
 */
final class BossFight {
    private static final double SEE = 45;
    private static final float AIM_SPEED = 25;
    private static final int MAX_ROOM = 10;
    /** Ticks after which the way round the boss may change again, once it was blocked. */
    private static final int TURN_GAP = 20;
    private static final double RAISED = 0.35;
    /** This far (blocks) over the boss's feet it can be shot at. */
    private static final double[] SHOT_AT = {0.35, 1, 1.7};
    /** While sneaking, a goal nearer than this (blocks) is near enough, and only one further than that is run to. */
    private static final double SNEAK_STILL = 1.3;
    private static final double SNEAK_LEAVE = 2.5;
    /** The boss is given this long (ticks) to be found before anything else is gone for. */
    private static final int SPAWNING = 60;
    /** A goal with less tolerance (blocks) than this has to be met exactly: the gap between two beams. */
    private static final double EXACT = 0.3;
    /** As near (blocks) as it comes to a corner it goes round. */
    private static final double ROUND = 0.3;
    /** Ticks sneaking goes on once begun, and until it may begin again, unless something urgent comes. */
    private static final int SNEAK_KEEP = 10;
    /** A beam takes about this much of the most Vitality there can be. */
    private static final int BEAM_LEAST = 8;
    private static final int BEAM_MOST = 20;
    /** Kept between the crosshair and somebody else's boss (blocks). */
    private static final double ROOM = 0.6;
    /** In a hit phase it looks this far up the boss (share of its height). */
    private static final double FEET = 0.12;

    private static final InputKey[] KEYS = {InputKey.FORWARD, InputKey.BACK, InputKey.LEFT, InputKey.RIGHT, InputKey.JUMP,
            InputKey.SNEAK, InputKey.SPRINT};

    private final Object owner;
    private final FightReader reader;
    private final Hands hands;
    private final Attacker attacker;
    private final Attackers attackers;
    /** The mob (entity id) to kill before going on with the boss, or -1. */
    private int foe = -1;
    private final Attempt attempt;
    private final BlockScanner.Scan beacons;
    private Vec3 home;

    private long tick;
    /** The mobs (entity ids) of other bosses and minibosses in sight. */
    private List<Integer> others = List.of();
    private double floor;
    private int orbit = 1;
    private int sinceTurn;
    private final Reactions reactions = new Reactions(new java.util.Random());
    private final HumanAim aim = new HumanAim(new java.util.Random());
    private Rotation lookTo;
    private Vec3 lookAt;
    private boolean loosely;
    private boolean aiming;
    private Brain.Plan plan;
    private Fight fight;
    private String dangers = "";
    private boolean warned;
    private boolean sneaking;
    private int sneakTicks = SNEAK_KEEP;
    /** Where to stand while it sits. */
    private Vec3 spot;
    private boolean satBefore;
    private int most = -1;
    private int touched;
    private int removed;
    private boolean wasRound;

    BossFight(Object owner, String self, int tier, Set<Integer> oldBosses, Hands hands, Attacker attacker, Attempt attempt,
              EndermanFarm farm, List<Vec3> kills, Vec3 home) {
        this.owner = owner;
        this.hands = hands;
        this.attacker = attacker;
        this.attempt = attempt;
        this.reader = new FightReader(self, tier, oldBosses, kills, BossFight::log);
        this.attackers = new Attackers(self, farm::owns, farm::struck, BossFight::log);
        this.floor = home.y;
        this.home = home;
        this.beacons = BlockScanner.register(owner, net.minecraft.world.level.block.Blocks.BEACON).want(SEE);
        log("fight begins; " + attacker.describe() + "; " + kills.size() + " places it may come at");
    }

    /** The middle of the floor to fight on. */
    void home(Vec3 at) {
        home = at;
    }

    FightReader reader() {
        return reader;
    }

    String status() {
        return plan == null ? "" : plan.why();
    }

    /** What was open when it was last looked at, for the report of a death. */
    String dangers() {
        return dangers;
    }

    void tick(LocalPlayer p, long now) {
        see(p);
        TeleportItem teleport = SharedSettings.ALLOW_TELEPORTING.isEnabled() ? TeleportItem.find() : null;
        int keep = teleport != null && teleport.hasInstant() ? teleport.instantMana() : 0;
        Brain.Weapon weapon = Brain.weapon(reader.phase(), reader.hits());
        MoveSim.Stats stats = PathExecutor.stats(p);
        int lag = Math.clamp((PingMeter.roundTripMs() + 49) / 50, 1, 10);
        Fight.Me me = new Fight.Me(p.position(), p.getDeltaMovement(), p.getEyePosition(), Rotation.player().direction(),
                p.getHealth() / Math.max(1, p.getMaxHealth()), stats.speed() * 2.15, stats.jumpBoost(), room(p), p.onGround(),
                attacker.range(weapon), orbit);
        fight = reader.fight(tick, me, hands.kit(p.position(), now, keep), home, lag, ground(p.level()),
                to -> hop(p, teleport, to, lag));
        Entity mob = foe < 0 ? null : p.level().getEntity(foe);
        fight = mob == null ? fight : fight.against(mob.position());
        fight = fight.at(spot());
        dangers = fight.dangers();
        beamTouches();
        fight = reactions.noticed(fight);
        plan = Brain.decide(fight);
        orbit = plan.orbit();
        turnRound(p);
        move(p, stats);
        boolean armed = hands.tick(p.position(), attacker.slot(plan.weapon()), plan.use(), p.isShiftKeyDown() ? null : plan.hop(), teleport, now); // sneaking it would be an etherwarp
        Entity own = boss(p.level());
        // A click meets what is nearest: with the boss in front of the mob, or right on the player, it is the boss that gets hit.
        Entity target = plan.foe() && !inFront(p, own, mob) ? mob : own;
        // The attack aims for itself while it can hit.
        if (armed && plan.attack() && target != null && clear(p, target) && attacker.attack(p, target, plan.weapon())) {
            aiming = false;
        } else {
            attacker.stop();
            look(p);
        }
        if (me.health() < Brain.LOW && !fight.kit().burst() && !fight.kit().wand() && !warned) {
            warned = true;
            attempt.count("no_heal");
            log("very low health and nothing to heal with; " + dangers);
        } else if (me.health() > Brain.MEND) {
            warned = false;
        }
    }

    /** Chosen when the boss sits down, and again after a beacon that was far from it. */
    private Vec3 spot() {
        boolean sits = fight.beams() != null;
        Vec3 before = spot;
        spot = Brain.keep(fight, spot);
        if (sits && (!satBefore || spot != null && !spot.equals(before))) {
            log(spot == null ? "no open place to stand while the beams turn" : String.format(java.util.Locale.ROOT,
                    "stands %.1f blocks from the boss while the beams turn, floor %.0f%% there", fight.beams().distance(spot), 100 * Brain.room(fight, spot)));
        }
        satBefore = sits;
        return spot;
    }

    /** Each beam that touches the player takes some of the most Vitality there can be: that tells the hits apart from others. */
    private void beamTouches() {
        int now = io.github.bogdanvelicu.kelpie.util.hypixel.ManaTracker.maxVitality();
        if (now < 0) {
            return;
        }
        if (most > 0 && fight.beams() != null && most - now >= BEAM_LEAST && most - now <= BEAM_MOST) {
            touched++;
            attempt.count("beam_touches");
            log(String.format(java.util.Locale.ROOT, "touched by a beam within the last second (%d so far); %s; %.1f over the floor; %.1f server ticks a second", touched, dangers,
                    fight.me().pos().y - fight.beams().floor(), NetworkStats.serverTps()));
        }
        most = now;
    }

    /** Only follows what happens, while a menu is open. */
    void see(LocalPlayer p) {
        tick++;
        if (p.onGround()) {
            floor = p.getY();
        }
        List<Thing> things = Things.near(p.position(), SEE);
        others = things.stream().filter(t -> SlayerText.isBoss(t.name()) || SlayerText.isMiniboss(t.name()))
                .flatMap(tag -> things.stream().filter(t -> t.is("enderman") && FightReader.belongs(t, tag))).map(Thing::id).distinct()
                .toList();
        reader.pace(NetworkStats.serverPace());
        reader.update(tick, things, beacons.within(SEE), p.position(), p.getEyePosition(),
                Rotation.player().direction(), floor);
        int own = reader.body();
        int after = attackers.update(tick, things, p.position(), own, id -> Hunted.is(p.level().getEntity(id)));
        foe = own < 0 && tick < SPAWNING ? -1 : after; // the boss is on its way: nothing else is begun
        others = others.stream().filter(id -> id != own && id != foe).toList();
        if (reader.glyphsRemoved() > removed) {
            attempt.count("beacons", reader.glyphsRemoved() - removed);
            removed = reader.glyphsRemoved();
            log("a beacon is gone; " + dangers);
        }
    }

    /** Whether no other boss is about where the crosshair points: a click goes out a tick later, and they walk about. */
    private boolean clear(LocalPlayer p, Entity target) {
        Vec3 eye = p.getEyePosition();
        double far = eye.distanceTo(target.position()) + 2;
        Vec3 now = eye.add(Rotation.player().direction().scale(far));
        Vec3 at = point(p, target);
        Vec3 next = eye.add(at.subtract(eye).normalize().scale(far)); // the camera goes on turning
        return others.stream().map(p.level()::getEntity).filter(java.util.Objects::nonNull).map(e -> e.getBoundingBox().inflate(ROOM))
                .noneMatch(b -> b.contains(eye) || b.clip(eye, now).isPresent() || b.clip(eye, next).isPresent());
    }

    private static boolean inFront(LocalPlayer p, Entity boss, Entity mob) {
        if (boss == null || mob == null) {
            return false;
        }
        Vec3 eye = p.getEyePosition();
        AABB box = boss.getBoundingBox();
        return box.contains(eye) || box.clip(eye, mob.getBoundingBox().getCenter()).filter(at -> at.distanceTo(eye) < mob.getBoundingBox().getCenter().distanceTo(eye)).isPresent();
    }

    private Entity boss(Level level) {
        return reader.body() < 0 ? null : level.getEntity(reader.body());
    }

    // --- moving

    /** Blocked on the way round the boss, it goes round the other way. */
    private void turnRound(LocalPlayer p) {
        sinceTurn++;
        if (p.horizontalCollision && sinceTurn > TURN_GAP) {
            orbit = -orbit;
            sinceTurn = 0;
        }
    }

    private void move(LocalPlayer p, MoveSim.Stats stats) {
        Steps.Body body = new Steps.Body(p.position(), p.getDeltaMovement(), p.getYRot(), p.onGround(), p.isSprinting());
        // Round what is in the way; in the air there is nothing to go round, and between beams the way there is chosen already.
        boolean walks = plan.hop() == null && !plan.jump() && p.onGround() && (fight.beams() == null || !fight.beams().on(tick));
        Way way = walks ? Way.next(p.level(), p.position(), plan.goal(), stats.stepHeight() >= 1) : new Way(plan.goal(), false);
        boolean round = !way.to().equals(plan.goal());
        if (round && !wasRound) {
            log(String.format(java.util.Locale.ROOT, "goes round something on the way to a place %.1f blocks off", p.position().distanceTo(plan.goal())));
        }
        wasRound = walks ? round : wasRound;
        Steps.Move m = plan.hop() != null ? Steps.Move.NONE
                : Steps.toward(p.level(), stats, body, way.to(), round ? Math.min(plan.tolerance(), ROUND) : plan.tolerance());
        // A step up on the way is jumped, but not under beams a jump does not clear.
        boolean jump = plan.jump() || way.jump() || p.horizontalCollision && p.onGround() && m.octant() >= 0 && fight.beams() == null;
        // Over the beams it matters where the flight comes down.
        m = plan.jump() && p.onGround() && fight.beams() != null ? Steps.leap(p.level(), stats, body, plan.goal()) : jump ? m.jumping() : m;
        boolean held = sneaks(p, jump);
        double off = Math.hypot(plan.goal().x - p.getX(), plan.goal().z - p.getZ());
        boolean beacon = fight.glyphs().stream().anyMatch(g -> g.where() == Glyphs.Where.PLACED);
        if (held && off < SNEAK_STILL) {
            m = Steps.Move.NONE; // a step to and fro at each move of the boss would be all it does
        } else if (m.sneak() && !held && plan.tolerance() >= EXACT) {
            // It would tap Shift for a last short step. To a beacon it walks on, elsewhere it comes to rest within a block anyway.
            m = beacon ? new Steps.Move(m.octant(), false, m.jump(), false) : m.jump() ? Steps.Move.NONE.jumping() : Steps.Move.NONE;
        }
        boolean sneak = held || m.sneak();
        boolean[] down = {m.forward(), m.back(), m.left(), m.right(), m.jump(), sneak, m.sprint()};
        for (int i = 0; i < KEYS.length; i++) {
            InputManager.set(owner, KEYS[i], down[i]);
        }
    }

    /** Whether to keep sneaking: not on and off with every step. */
    private boolean sneaks(LocalPlayer p, boolean jump) {
        sneakTicks++;
        boolean may = !jump && Brain.sneaks(fight, plan);
        double off = Math.hypot(plan.goal().x - p.getX(), plan.goal().z - p.getZ());
        boolean wants = may && off < (sneaking ? SNEAK_LEAVE : SNEAK_STILL) && (sneaking || p.onGround());
        if (wants != sneaking && (sneakTicks >= SNEAK_KEEP || sneaking && (jump || Brain.hurries(fight, plan)))) {
            sneaking = wants;
            sneakTicks = 0;
        }
        return sneaking;
    }

    private static Fight.Ground ground(Level level) {
        return new Fight.Ground() {
            @Override
            public boolean stand(Vec3 feet) {
                return BossFight.stand(level, feet);
            }

            @Override
            public boolean sees(Vec3 feet, Vec3 boss) {
                return BossFight.sees(level, feet, boss);
            }
        };
    }

    /** Whether no block is between the bow of someone at {@code feet} and the lower half of the boss. */
    static boolean sees(BlockGetter level, Vec3 feet, Vec3 boss) {
        for (double up : SHOT_AT) {
            if (level.clip(new ClipContext(feet.add(0, 1.5, 0), boss.add(0, up, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                    CollisionContext.empty())).getType() == HitResult.Type.MISS) {
                return true;
            }
        }
        return false;
    }

    static boolean stand(BlockGetter level, Vec3 at) {
        BlockPos b = BlockPos.containing(at.x, at.y + 0.1, at.z);
        return Engage.standable(level, b) || Engage.standable(level, b.below()) || Engage.standable(level, b.above());
    }

    /** Free blocks above the head, up to {@link #MAX_ROOM}. */
    private static double room(LocalPlayer p) {
        AABB box = p.getBoundingBox();
        for (int up = 1; up <= MAX_ROOM; up++) {
            if (!p.level().noCollision(p, box.expandTowards(0, up, 0))) {
                return up - 1;
            }
        }
        return MAX_ROOM;
    }

    /** A teleport straight at the beacon: it ends in front of it, or as far on the way there as the item goes. */
    private static Fight.Hop hop(LocalPlayer p, TeleportItem item, Vec3 to, int lag) {
        if (item == null || !item.hasInstant() || !io.github.bogdanvelicu.kelpie.util.hypixel.ManaTracker.canAfford(item.instantMana(), 0)) {
            return null;
        }
        Vec3 from = p.position().add(0, Transmission.ORIGIN, 0);
        Rotation r = Rotation.between(from, to.add(0, RAISED, 0));
        int[] l = Transmission.hop(Transmission.Free.of(p.level()), p.getX(), p.getY(), p.getZ(), Transmission.dir(r.yaw(), r.pitch()),
                item.instantRange());
        Vec3 end = new Vec3(l[0] + 0.5, l[1], l[2] + 0.5);
        if (!stand(p.level(), end)) {
            return null;
        }
        return new Fight.Hop(r.yaw(), r.pitch(), end, Brain.swing(Rotation.player().distanceTo(r)) + 3 + lag);
    }

    // --- looking

    private void look(LocalPlayer p) {
        if (plan.hop() != null) {
            lookTo = new Rotation(plan.hop().yaw(), plan.hop().pitch());
            turn(false);
            return;
        }
        Vec3 at = plan.gaze() != null ? plan.gaze().at() : plan.eyes() != null ? plan.eyes().add(0, RAISED, 0) : plan.foe() && mob(p) != null ? point(p, mob(p)) : plan.watch() ? bossPoint(p) : null;
        if (at == null) {
            RotationManager.cancelAll(owner);
            aiming = false;
            return;
        }
        // From where the eyes will be when it counts.
        lookAt = at.subtract(p.getDeltaMovement().multiply(1, p.onGround() ? 0 : 1, 1));
        lookTo = null;
        turn(plan.gaze() == null && plan.eyes() == null && !plan.foe() && (fight.beams() != null || !p.onGround()));
    }

    /** @param loose nothing depends on where it looks: the boss stays about in view */
    private void turn(boolean loose) {
        loosely = loose;
        if (aiming && RotationManager.current() != null) {
            return;
        }
        aim.start();
        RotationRequest[] r = new RotationRequest[1];
        r[0] = RotationManager.request(owner, p -> {
            Rotation want = lookTo != null ? lookTo : Rotation.between(p.getEyePosition(), lookAt);
            Rotation to = loosely ? aim.loosely(Rotation.player(), want) : aim.next(Rotation.player(), want);
            r[0].speed(aim.speed());
            return to;
        }, RotationManager.PRIORITY_AIM, AIM_SPEED);
        aiming = true;
    }

    private Entity mob(LocalPlayer p) {
        return foe < 0 ? null : p.level().getEntity(foe);
    }

    private Vec3 bossPoint(LocalPlayer p) {
        Entity e = boss(p.level());
        if (e == null) {
            return fight.boss() == null ? null : fight.boss().add(0, 1.6, 0);
        }
        return point(p, e);
    }

    /** The part of {@code e} at eye height, so that the camera stays about level; its feet where they are shot at. */
    private Vec3 point(LocalPlayer p, Entity e) {
        AABB box = e.getBoundingBox();
        double high = box.maxY - box.minY;
        double y = !plan.foe() && plan.weapon() == Brain.Weapon.HITS ? box.minY + high * FEET : Math.clamp(p.getEyeY(), box.minY + high * 0.3, box.minY + high * 0.85);
        return new Vec3((box.minX + box.maxX) / 2, y, (box.minZ + box.maxZ) / 2);
    }

    /** Lets go of keys and camera. */
    void rest() {
        attacker.stop();
        InputManager.releaseAll(owner);
        RotationManager.cancelAll(owner);
        aiming = false;
        sneaking = false;
        sneakTicks = SNEAK_KEEP;
    }

    void end() {
        rest();
        hands.reset();
        beacons.close();
    }

    /** The tags (entity ids) of every boss in sight. */
    static List<Integer> bosses(LocalPlayer p) {
        return Things.near(p.position(), SEE).stream().filter(t -> SlayerText.isBoss(t.name())).map(Thing::id).toList();
    }

    private static void log(String line) {
        DebugLog.log("voidgloom", line);
    }
}
