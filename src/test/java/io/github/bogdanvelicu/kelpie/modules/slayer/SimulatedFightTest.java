package io.github.bogdanvelicu.kelpie.modules.slayer;

import io.github.bogdanvelicu.kelpie.modules.crimson.dojo.Steps;
import io.github.bogdanvelicu.kelpie.testing.Mc;
import io.github.bogdanvelicu.kelpie.util.path.MoveSim;
import io.github.bogdanvelicu.kelpie.util.rotation.CameraSim;
import io.github.bogdanvelicu.kelpie.util.rotation.HumanAim;
import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A whole tier IV fight as the wiki describes it, seen some ticks late, with the player played in the movement simulator. */
class SimulatedFightTest {
    @BeforeAll
    static void boot() {
        Mc.boot();
    }

    /** A flat floor with its top at y 64. */
    private static final class Floor implements BlockGetter {
        @Override
        public BlockState getBlockState(BlockPos pos) {
            return pos.getY() < 64 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight() {
            return 384;
        }

        @Override
        public int getMinY() {
            return -64;
        }
    }

    private record Sight(List<Thing> things, List<BlockPos> blocks) {
    }

    /** What happened. */
    private static final class Outcome {
        int ticks;
        int beacons;
        int exploded;
        int beamTouches;
        /** How far (blocks) from the boss each jump over the beams came down, and the least height over a beam that passed under one. */
        final List<Double> landings = new ArrayList<>();
        double lowest = 99;
        int headsMade;
        int headsGone;
        int longestHead;
        int uses;
        int hops;
        /** Ticks from landing until gone, for each beacon. */
        final List<Integer> times = new ArrayList<>();
        int foeDied = -1;
        int hitTicks;
        int close;
        boolean orbInFirstHitPhase;
        String last = "";
        final Deque<String> trace = new ArrayDeque<>();
    }

    /** With FIGHTS set in the environment (1 = a line for each, 2 = with what came before a mistake) many more are played. */
    private static final boolean MANY = System.getenv("FIGHTS") != null;
    private static final int SEEDS = MANY ? 8 : 2;
    private static final int[] LAGS = MANY ? new int[]{0, 2, 5} : new int[]{0, 5};

    private static final double[] LASERS = {5 / 6.0, 0.5, 1 / 6.0};
    private static final double[] SHIELDS = {1, 2 / 3.0, 1 / 3.0};

    private static Outcome play(double speed, int boost, int lag, boolean guardians, long seed) {
        return play(speed, boost, lag, guardians, seed, false);
    }

    private static Outcome play(double speed, int boost, int lag, boolean guardians, long seed, boolean attacked) {
        return play(speed, boost, lag, guardians, seed, attacked, true);
    }

    private static Outcome play(double speed, int boost, int lag, boolean guardians, long seed, boolean attacked, boolean delayed) {
        return play(speed, boost, lag, guardians, seed, attacked, delayed, null);
    }

    /** @param other how the beams really are where that is not what is expected: degrees a tick, ticks later than expected, ticks longer */
    private static Outcome play(double speed, int boost, int lag, boolean guardians, long seed, boolean attacked, boolean delayed, double[] other) {
        return play(speed, boost, lag, guardians, seed, attacked, delayed, other, false);
    }

    /** @param helped other players bring it to its next shield right after it has sat down the second time: it gets up, the beams go on */
    private static Outcome play(double speed, int boost, int lag, boolean guardians, long seed, boolean attacked, boolean delayed, double[] other, boolean helped) {
        return play(speed, boost, lag, guardians, seed, attacked, delayed, other, helped, false);
    }

    /** @param teleports an item for it is on the hotbar: 12 blocks, straight at the beacon */
    private static Outcome play(double speed, int boost, int lag, boolean guardians, long seed, boolean attacked, boolean delayed, double[] other, boolean helped, boolean teleports) {
        Random random = new Random(seed);
        BlockGetter world = new Floor();
        MoveSim.Stats stats = new MoveSim.Stats(speed, boost);
        MoveSim me = new MoveSim(world, stats, 4.5, 64, 0.5);
        float yaw = 90;
        float pitch = 0;
        CameraSim camera = new CameraSim(yaw, pitch);
        HumanAim aim = new HumanAim(new Random(seed + 2));
        FightReader reader = new FightReader("Tester", 4, Set.of(), l -> { });
        Deque<Sight> seen = new ArrayDeque<>();
        Reactions reactions = new Reactions(new Random(seed + 1));
        Outcome out = new Outcome();
        Vec3 home = new Vec3(0.5, 64, 0.5);
        int orbit = 1;

        Vec3 boss = home;
        double health = 1;
        int shield = 100;
        int shieldsDone = 1;
        int lasersDone = 0;
        long sat = -1;
        long held = -1;
        long nextBeacon = 0;
        long nextHead = 0;
        Vec3 thrown = null;
        Vec3 thrownTo = null;
        int flight = 0;
        Map<BlockPos, Long> placed = new HashMap<>();
        Map<Integer, Vec3> heads = new HashMap<>();
        Map<Integer, int[]> headTicks = new HashMap<>(); // looked at in a row, alive
        int ids = 100;
        long orbUntil = -1;
        // An Enderman that comes after the player, slower than they are.
        Vec3 foe = new Vec3(-4.5, 64, 3.5);
        int foeHealth = attacked ? 40 : 0;
        Vec3 spot = null;
        long hopAt = -1; // when the click counts, and where it goes
        Vec3 hopTo = null;
        long hopNext = 0;
        boolean flew = false;
        Attackers attackers = new Attackers("Tester", id -> false, id -> false, l -> { });

        for (long t = 0; t < 4 * 60 * 20 && health > 0; t++) {
            out.ticks = (int) t;
            // --- the server
            boolean sits = sat >= 0;
            int longer = other == null || other.length < 3 ? 0 : (int) other[2];
            if (sits && t - sat >= Beams.LASTS + longer) {
                sits = false;
                sat = -1;
            }
            if (!sits && shield == 0) {
                if (lasersDone < 3 && health <= LASERS[lasersDone]) {
                    lasersDone++;
                    sat = t;
                    sits = true;
                } else if (shieldsDone < 3 && health <= SHIELDS[shieldsDone]) {
                    shieldsDone++;
                    shield = 100;
                }
            }
            if (helped && sits && lasersDone == 2 && t - sat == 14 && shield == 0) {
                health = Math.min(health, SHIELDS[2] - 0.001);
                shieldsDone = 3;
                shield = 100;
            }
            if (!sits && t % 70 == 69) { // behind the player
                double a = Math.toRadians(yaw + 180 + random.nextInt(90) - 45);
                boss = new Vec3(me.x - Math.sin(a) * 2, 64, me.z + Math.cos(a) * 2);
            }
            if (health <= 2 / 3.0 && shield == 0 && held < 0 && thrown == null && t >= nextBeacon) {
                held = t;
                nextBeacon = t + 160;
            }
            if (held >= 0 && t - held == 40) {
                held = -1;
                double a = random.nextDouble() * 2 * Math.PI;
                double r = 3 + random.nextDouble() * 9;
                thrown = boss.add(0, 2, 0);
                thrownTo = new Vec3(Math.floor(boss.x + Math.cos(a) * r) + 0.5, 64, Math.floor(boss.z + Math.sin(a) * r) + 0.5);
                flight = 20;
            }
            if (thrown != null) {
                if (flight == 0) {
                    placed.put(BlockPos.containing(thrownTo), t);
                    out.beacons++;
                    thrown = null;
                } else {
                    double f = 1 - (flight - 1) / 20.0;
                    thrown = new Vec3(boss.x + (thrownTo.x - boss.x) * f, 66 - 2 * f * f + 2 * f * (1 - f),
                            boss.z + (thrownTo.z - boss.z) * f);
                    flight--;
                }
            }
            if (health <= 1 / 3.0 && t >= nextHead) {
                nextHead = t + 150;
                double a = random.nextDouble() * 2 * Math.PI;
                heads.put(ids, new Vec3(me.x + Math.cos(a) * 4, 65 + random.nextDouble() * 2, me.z + Math.sin(a) * 4));
                headTicks.put(ids++, new int[2]);
                out.headsMade++;
            }
            List<Thing> things = new ArrayList<>();
            String says = shield > 0 ? shield + " Hits" : String.format(java.util.Locale.ROOT, "%.1fM❤", health * 210);
            things.add(new Thing(1, "enderman", "", boss, boss.add(0, 2.5, 0), held >= 0 ? "beacon" : "", sits && shield == 0, null));
            things.add(new Thing(2, "armor_stand", "☠ Voidgloom Seraph IV " + says, boss.add(0, 3, 0), boss, "", false, null));
            things.add(new Thing(4, "armor_stand", "Spawned by: Tester", boss.add(0, 2.6, 0), boss, "", false, null));
            Beams beams = !sits ? null : other == null ? Beams.expected(boss, 64, sat)
                    : new Beams(boss, 64, 0, other[0], sat + Beams.DELAY + (long) other[1], sat + Beams.DELAY + (long) other[1], sat + Beams.LASTS + longer);
            if (sits && other != null && !guardians && beams.on(t)) { // at the boss, but what they aim at is not known here
                for (int i = 0; i < 4; i++) {
                    things.add(new Thing(20 + i, "guardian", "", boss, boss, "", false, null));
                }
            }
            if (sits && guardians && beams.on(t)) {
                for (int i = 0; i < 4; i++) { // drawn where they were three ticks ago
                    things.add(new Thing(20 + i, "guardian", "", boss, boss, "", false, beams.point(beams.yawAt(t - 3) + 90 * i, 18)));
                }
            }
            if (thrown != null) {
                things.add(new Thing(5, "armor_stand", "", thrown, thrown, "beacon", false, null));
            }
            heads.forEach((id, at) -> things.add(new Thing(id, "armor_stand", "", at, at, "player_head", false, null)));
            if (foeHealth > 0) {
                Vec3 way = me.position().subtract(foe);
                foe = foe.add(Math.hypot(way.x, way.z) < 1.5 ? Vec3.ZERO : new Vec3(way.x, 0, way.z).normalize().scale(0.25));
                things.add(new Thing(60, "enderman", "", foe, foe.add(0, 2.5, 0), "", false, null, true, new Vec3(way.x, 0, way.z).normalize()));
                things.add(new Thing(61, "armor_stand", "[Lv200] Voidling Extremist " + 200 * foeHealth + "k/8M❤", foe.add(0, 3, 0), foe, "", false, null));
            }
            seen.addLast(new Sight(things, List.copyOf(placed.keySet())));
            Sight sight = seen.size() > lag ? seen.removeFirst() : seen.getFirst();

            // --- the player
            Vec3 feet = me.position();
            Vec3 eye = feet.add(0, 1.62, 0);
            Vec3 look = direction(yaw, pitch);
            reader.pace(longer == 0 ? 1 : other[0] / Beams.RATE);
            reader.update(t, sight.things, sight.blocks, feet, eye, look, 64);
            Vec3 feet0 = feet;
            Vec3 look0 = look;
            boolean shoots = reader.phase() == Fight.Phase.SHIELD;
            Fight.Me state = new Fight.Me(feet, new Vec3(me.vx, me.vy, me.vz), eye, look, 0.8, stats.speed() * 2.1, boost, 50, me.onGround, shoots ? 10 : 2.6, orbit);
            Fight f = reader.fight(t, state, new Fight.Kit(false, false, t > orbUntil, false), home, lag, p -> Math.abs(p.y - 64) <= 1,
                    teleports ? to -> hop(feet0, look0, to, lag) : p -> null);
            int after = attackers.update(t, sight.things, feet, reader.body(), id -> false);
            Vec3 foeSeen = sight.things.stream().filter(s -> s.id() == after).map(Thing::at).findFirst().orElse(null);
            f = f.against(foeSeen);
            spot = Brain.keep(f, spot);
            f = f.at(spot);
            f = delayed ? reactions.noticed(f) : f;
            Brain.Plan plan = Brain.decide(f);
            orbit = plan.orbit();
            if (plan.use() == Brain.Use.ORB) {
                out.orbInFirstHitPhase |= shieldsDone == 1 && shield > 0;
                orbUntil = t + 600;
                out.uses++;
            }
            Vec3 target = plan.gaze() != null ? plan.gaze().at() : plan.eyes() != null ? plan.eyes() : plan.foe() ? foeSeen.add(0, 1.6, 0) : f.boss() == null ? null : f.boss().add(0, 1.6, 0);
            if (plan.hop() != null) {
                camera.turn(aim, new Rotation(plan.hop().yaw(), plan.hop().pitch()), false);
                if (t >= hopNext && camera.off(plan.hop().yaw(), plan.hop().pitch()) < 2) {
                    hopNext = t + Math.max(6, plan.hop().ticks());
                    hopAt = t + 2 + lag;
                    hopTo = plan.hop().end();
                    out.hops++;
                }
            } else if (target != null) {
                Vec3 d = target.subtract(eye.add(me.vx, me.onGround ? 0 : me.vy, me.vz)); // where the eyes will be
                float wantYaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
                float wantPitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
                if (plan.attack()) {
                    camera.turn(wantYaw, wantPitch, 25);
                } else {
                    camera.turn(aim, new Rotation(wantYaw, wantPitch), plan.gaze() == null && plan.eyes() == null && !plan.foe() && (f.beams() != null || !me.onGround));
                }
            }
            yaw = camera.yaw();
            pitch = camera.pitch();
            Steps.Move move = Steps.toward(world, stats, new Steps.Body(feet, new Vec3(me.vx, me.vy, me.vz), yaw, me.onGround,
                    me.sprinting), plan.goal(), plan.tolerance());
            if (plan.jump() && me.onGround && f.beams() != null) {
                move = Steps.leap(world, stats, new Steps.Body(feet, new Vec3(me.vx, me.vy, me.vz), yaw, true, me.sprinting), plan.goal());
            }
            me.tick((plan.hop() != null ? Steps.Move.NONE : plan.jump() ? move.jumping() : move).keys(), yaw);
            if (t == hopAt) {
                me.x = hopTo.x;
                me.y = hopTo.y;
                me.z = hopTo.z;
                me.vx = me.vy = me.vz = 0;
            }
            feet = me.position();
            if (out.last.isEmpty()) { // the ticks before the first thing that goes wrong
                out.trace.addLast(String.format("%n  %d: %.1f %.1f %.1f, boss %.1f %.1f, beams %s, to %.1f %.1f%s, %s", t, feet.x, feet.y,
                        feet.z, boss.x, boss.z, f.beams() == null ? "none" : String.format("%.0f (%.1f off)", f.beams().yawAt(t),
                                f.beams().gapTo(feet, t)), plan.goal().x, plan.goal().z, plan.jump() ? " jump" : "", plan.why()));
                if (out.trace.size() > 30) {
                    out.trace.removeFirst();
                }
            }

            // --- what comes of it
            if (plan.foe() && plan.attack() && feet.distanceTo(foe) < 3.5 && --foeHealth == 0) {
                out.foeDied = (int) t;
            }
            if (shoots && !plan.foe() && foeHealth <= 0) {
                out.hitTicks++;
                out.close += feet.distanceTo(boss) < 6 ? 1 : 0;
            }
            if (!plan.foe() && plan.attack() && feet.distanceTo(boss) < (shoots ? 20 : 4) && !sits) {
                if (shield > 0) {
                    shield = Math.max(0, shield - (t % 2 == 0 ? 1 : 0));
                } else {
                    health -= 1 / 900.0;
                }
            }
            if (beams != null && beams.on(t) && boost >= 4) {
                if (me.onGround && flew) {
                    out.landings.add(beams.distance(feet));
                }
                if (!me.onGround && beams.gapTo(feet, t) < Beams.TOUCH) {
                    out.lowest = Math.min(out.lowest, feet.y - 64 - Beams.HEIGHT);
                }
            }
            flew = !me.onGround;
            if (beams != null && beams.touches(feet, t)) {
                out.beamTouches++;
                out.last = String.format("beam at tick %d, %d after it sat, %.1f off, y %.1f, %s", t, t - sat, beams.distance(feet),
                        feet.y, plan.why());
            }
            for (BlockPos b : List.copyOf(placed.keySet())) {
                Vec3 at = Vec3.atBottomCenterOf(b);
                if (Math.hypot(at.x - feet.x, at.z - feet.z) < 1.3 && feet.y - 64 < 1.1) {
                    out.times.add((int) (t - placed.remove(b)));
                } else if (t - placed.get(b) >= Glyphs.FUSE) {
                    placed.remove(b);
                    out.exploded++;
                    out.last = String.format("beacon at tick %d, %.1f off, %s", t, at.distanceTo(feet), plan.why());
                }
            }
            look = direction(yaw, pitch);
            for (Integer id : List.copyOf(heads.keySet())) {
                Vec3 to = heads.get(id).subtract(feet.add(0, 1.62, 0));
                double along = to.dot(look);
                int[] n = headTicks.get(id);
                n[0] = along > 0 && to.subtract(look.scale(along)).length() < 0.4 ? n[0] + 1 : 0;
                n[1]++;
                out.longestHead = Math.max(out.longestHead, n[1]);
                if (n[0] >= Brain.GAZE) {
                    heads.remove(id);
                    out.headsGone++;
                }
            }
        }
        return out;
    }

    /** As {@link BossFight} finds it: right in front of the beacon, or as far on the way there as it goes. */
    private static Fight.Hop hop(Vec3 feet, Vec3 look, Vec3 to, int lag) {
        Vec3 way = to.add(0, 0.35, 0).subtract(feet.add(0, 1.62, 0));
        double flat = Math.hypot(way.x, way.z);
        float yaw = (float) Math.toDegrees(Math.atan2(-way.x, way.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(way.y, flat));
        double far = Math.clamp(flat - 1, 0, 11.5);
        Vec3 end = new Vec3(Math.floor(feet.x + way.x / flat * far) + 0.5, 64, Math.floor(feet.z + way.z / flat * far) + 0.5);
        return new Fight.Hop(yaw, pitch, end, Brain.swing(Math.toDegrees(Math.acos(Math.clamp(look.dot(direction(yaw, pitch)), -1, 1)))) + 3 + lag);
    }

    private static Vec3 direction(float yaw, float pitch) {
        return Vec3.directionFromRotation(pitch, yaw);
    }

    private static void survives(String how, Outcome o, int touches) {
        if (MANY) {
            System.out.println(how + ": ticks " + o.ticks + ", beacons " + o.beacons + " exploded " + o.exploded + ", beam ticks "
                    + o.beamTouches + ", heads " + o.headsGone + "/" + o.headsMade + " longest " + o.longestHead + ", attacker " + o.foeDied + ", close " + o.close + "/" + o.hitTicks + ", teleports " + o.hops + ", beacon times " + o.times
                    + String.format(java.util.Locale.ROOT, ", lands %s, lowest %.1f ", o.landings.stream().map(r -> String.format(java.util.Locale.ROOT, "%.1f", r)).toList(), o.lowest) + o.last
                    + (o.last.isEmpty() || System.getenv("FIGHTS").equals("1") ? "" : o.trace));
            return;
        }
        assertEquals(0, o.exploded, how + ": beacons went off; " + o.last + o.trace);
        assertTrue(o.beamTouches <= touches, how + ": in a beam for " + o.beamTouches + " ticks; " + o.last + o.trace);
        assertTrue(o.ticks < 4 * 60 * 20 - 1, how + ": not done in four minutes");
        assertTrue(o.beacons >= 3, how + ": only " + o.beacons + " beacons");
        assertTrue(o.headsMade >= 2 && o.headsGone >= o.headsMade - 1, how + ": " + o.headsGone + " of " + o.headsMade + " heads");
        assertTrue(o.longestHead < 80, how + ": a head lived for " + o.longestHead + " ticks");
        assertTrue(o.close < 0.3 * o.hitTicks, how + ": near the boss for " + o.close + " of " + o.hitTicks + " ticks of hit phases");
        assertTrue(o.uses > 0 && !o.orbInFirstHitPhase, how + ": the orb");
    }

    /**
     * Hardly ever in a beam. In 480 fights one in eleven was touched for two ticks, nearly always on the way to a beacon that would
     * have gone off otherwise: a single fight says little, all of them together do.
     */
    @Test
    void withJumpBoost() {
        int fights = 0;
        int touches = 0;
        for (int lag : LAGS) {
            for (int boost : new int[]{4, 6}) {
                for (long seed = 0; seed < SEEDS; seed++) {
                    Outcome o = play(0.35, boost, lag, true, seed);
                    survives("lag " + lag + ", boost " + boost + ", seed " + seed, o, 3);
                    fights++;
                    touches += o.beamTouches;
                }
            }
        }
        assertTrue(touches <= fights / 2, touches + " ticks in beams in " + fights + " fights");
    }

    /**
     * A beacon that lands behind a beam cannot be reached on foot without going through it in time, and it kills where the
     * beam only hurts: a crossing takes two or three ticks.
     */
    @Test
    void onFoot() {
        for (int lag : LAGS) {
            for (long seed = 0; seed < SEEDS; seed++) {
                survives("on foot, lag " + lag + ", seed " + seed, play(0.35, 0, lag, true, seed, false, false), 3);
            }
        }
    }

    /** One fight says little about the beams: noticing beacons and heads later must not cost more in them on average. */
    @Test
    void onFootWithReactions() {
        int fights = 0;
        int touches = 0;
        for (int lag : LAGS) {
            for (long seed = 0; seed < 6; seed++) {
                Outcome o = play(0.35, 0, lag, true, seed);
                assertEquals(0, o.exploded, "lag " + lag + ", seed " + seed + ": beacons went off; " + o.last);
                assertTrue(o.longestHead < 80, "lag " + lag + ", seed " + seed + ": a head lived for " + o.longestHead + " ticks");
                fights++;
                touches += o.beamTouches;
            }
        }
        assertTrue(touches <= 3 * fights, touches + " ticks in beams in " + fights + " fights");
    }

    /** An Enderman that comes after the player dies first, and the rest of the fight goes as well as without it. */
    @Test
    void withAnAttacker() {
        for (int lag : LAGS) {
            for (long seed = 0; seed < SEEDS; seed++) {
                String how = "attacked, lag " + lag + ", seed " + seed;
                Outcome o = play(0.35, 6, lag, true, seed, true);
                survives(how, o, 0);
                assertTrue(o.foeDied >= 0 && o.foeDied < 300, how + ": the attacker died at tick " + o.foeDied);
            }
        }
    }

    /**
     * Beams that turn a little faster or slower than recorded ones and begin earlier or later, seen only by their guardians.
     * A beacon in the last second behind a beam may cost one crossing, as {@link #onFoot}.
     */
    @Test
    void beamsNotQuiteAsExpected() {
        for (double[] other : new double[][]{{2.0, -4}, {2.1, 4}}) {
            for (long seed = 0; seed < SEEDS; seed++) {
                survives("beams at " + other[0] + ", " + other[1] + " later, seed " + seed, play(0.35, 6, 2, false, seed, false, true, other), 4);
            }
        }
    }

    /** A server that is behind turns them as far as ever, only slower: in recorded fights they were there for up to 10.5 s. */
    @Test
    void onASlowServer() {
        for (double[] other : new double[][]{{1.55, 10, 45}, {1.15, 14, 105}}) {
            for (int lag : LAGS) {
                for (long seed = 0; seed < SEEDS; seed++) {
                    survives("beams at " + other[0] + " for " + other[2] + " ticks longer, lag " + lag + ", seed " + seed,
                            play(0.35, 6, lag, true, seed, false, true, other), 3);
                }
            }
        }
    }

    /** Other players bring it to its last hit phase while it sits. A beacon behind a beam may cost one crossing, as {@link #onFoot}. */
    @Test
    void withAShieldThatComesWhileItSits() {
        for (int lag : LAGS) {
            for (long seed = 0; seed < SEEDS; seed++) {
                survives("helped, lag " + lag + ", seed " + seed, play(0.35, 6, lag, true, seed, false, true, null, true), 3);
            }
        }
    }

    /** With a teleport no beacon is late, and the way there does not lead through beams, on foot or not. */
    @Test
    void withATeleport() {
        int hops = 0;
        List<Integer> times = new ArrayList<>();
        for (int boost : new int[]{0, 6}) {
            for (int lag : LAGS) {
                for (long seed = 0; seed < SEEDS; seed++) {
                    Outcome o = play(0.35, boost, lag, true, seed, false, true, null, false, true);
                    survives("teleports, boost " + boost + ", lag " + lag + ", seed " + seed, o, 2);
                    hops += o.hops;
                    times.addAll(o.times);
                }
            }
        }
        times.sort(null);
        assertTrue(hops > 0, "never teleported");
        assertTrue(times.getLast() < 70, "a beacon stood for " + times.getLast() + " ticks: " + times);
    }

    @Test
    void withoutSeeingTheBeams() {
        for (long seed = 0; seed < SEEDS; seed++) {
            survives("beams unseen, seed " + seed, play(0.35, 6, 2, false, seed), 0);
        }
    }
}
