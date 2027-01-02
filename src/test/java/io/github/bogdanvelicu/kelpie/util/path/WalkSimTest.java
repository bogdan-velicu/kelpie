package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import io.github.bogdanvelicu.kelpie.testing.RegionWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The executor's walking ({@link WalkSteer}) played out by the movement simulator: does a planned path actually get
 * walked, and how fast. Made-up worlds for the basics, then many random on-foot routes in the real Mines.
 */
class WalkSimTest {
    static BlockState AIR;
    static BlockState STONE;
    /** The player's stats on Hypixel: speed at the cap, Jump Boost VI. */
    static final MoveSim.Stats HYPIXEL = new MoveSim.Stats(0.4, 6);

    @BeforeAll
    static void boot() {
        Mc.boot();
        AIR = Blocks.AIR.defaultBlockState();
        STONE = Blocks.STONE.defaultBlockState();
    }

    static PathResult find(BlockSnapshot snap, BlockPos from, BlockPos to) {
        return Pathfinder.search(snap, from, Goal.block(to), new PathSettings(), () -> false, System.nanoTime());
    }

    /** A made-up world as both a snapshot (for the path search) and a block getter (for the simulator). */
    static SnapWorld world(BlockSnapshot.Lookup extra) {
        BlockSnapshot.Lookup l = (x, y, z) -> y <= 99 ? STONE : extra.at(x, y, z) != null ? extra.at(x, y, z) : AIR;
        return new SnapWorld(l, BlockSnapshot.of(l, -30, 90, -30, 30, 120, 30));
    }

    record SnapWorld(BlockSnapshot.Lookup lookup, BlockSnapshot snap) implements net.minecraft.world.level.BlockGetter {
        @Override
        public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            BlockState s = lookup.at(pos.getX(), pos.getY(), pos.getZ());
            return s == null ? AIR : s;
        }

        @Override
        public net.minecraft.world.level.material.FluidState getFluidState(BlockPos pos) {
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

    static SimWalk.Result walk(SnapWorld w, BlockPos from, BlockPos to, MoveSim.Stats stats) {
        PathResult r = find(w.snap(), from, to);
        assertEquals(PathResult.Status.FOUND, r.status(), "no path " + from + " -> " + to);
        SimWalk.Result res = SimWalk.walk(w, r.nodes(), stats, 400);
        System.out.println(from + " -> " + to + ": " + res);
        return res;
    }

    @Test
    void walksAStraightLine() {
        SimWalk.Result r = walk(world((x, y, z) -> null), new BlockPos(0, 100, 0), new BlockPos(20, 100, 0), HYPIXEL);
        assertTrue(r.arrived(), r.toString());
        assertTrue(r.ticks() < 40, "20 blocks at Hypixel speed should take well under 2 s: " + r);
    }

    @Test
    void walksAroundAWall() {
        SimWalk.Result r = walk(world((x, y, z) -> x == 5 && z >= -4 && z <= 4 && y <= 103 ? STONE : null),
                new BlockPos(0, 100, 0), new BlockPos(10, 100, 0), HYPIXEL);
        assertTrue(r.arrived(), r.toString());
    }

    /**
     * A slope climbed at an angle. Half-block steps are planned along one axis only, so the route
     * zigzags (step west, walk north, step west...); the walker must still head up it in one straight line, not turn
     * at every block. Floor rises half a block per block along x and z: slabs and full blocks.
     */
    @Test
    void climbsADiagonalSlopeStraight() {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        SnapWorld w = world((x, y, z) -> {
            if (x < 0 || z < 0 || x > 24 || z > 24) {
                return null;
            }
            int s = Math.min(x, z) + Math.min(x, z) + Math.abs(x - z); // rises with both x and z
            int half = Math.min(x, z); // half blocks above y 100
            int full = half / 2;
            if (y < 100 + full) {
                return STONE;
            }
            return y == 100 + full && half % 2 == 1 ? slab : null;
        });
        SimWalk.Result r = walk(w, new BlockPos(0, 100, 0), new BlockPos(16, 108, 16), HYPIXEL);
        assertTrue(r.arrived(), r.toString());
        double turning = 0;
        List<Vec3> t = r.track();
        for (int i = 4; i < t.size(); i += 2) {
            Vec3 a = t.get(i - 2).subtract(t.get(i - 4));
            Vec3 b = t.get(i).subtract(t.get(i - 2));
            if (t.get(i).distanceTo(new Vec3(16.5, 108, 16.5)) < 1.5) {
                break; // arriving: braking onto the end node, not the climb
            }
            float ya = (float) Math.toDegrees(Math.atan2(-a.x, a.z));
            float yb = (float) Math.toDegrees(Math.atan2(-b.x, b.z));
            turning += Math.abs(io.github.bogdanvelicu.kelpie.util.rotation.Rotation.wrap(yb - ya));
        }
        System.out.printf(java.util.Locale.ROOT, "[slope] %d ticks, %.0f degrees of turning%n", r.ticks(), turning);
        assertTrue(turning < 30, turning + " degrees of turning on a straight slope");
    }

    /**
     * A slab step at the end of a two-high corridor. Stepping up raises the head half a block
     * while it is still under the corridor's ceiling, so the player jumps in place under it. Only the lane without
     * the low ceiling (z 2) can be stepped up.
     */
    @Test
    void stepsUpOnlyWhereThereIsHeadroom() {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        SnapWorld w = world((x, y, z) -> {
            if (z < 0 || z > 2) {
                return y <= 105 ? STONE : null; // side walls
            }
            if (x >= 5) {
                return y == 100 ? slab : y >= 103 ? STONE : null;
            }
            return y >= (z == 2 ? 103 : 102) ? STONE : null; // the low ceiling over lanes 0 and 1
        });
        SimWalk.Result r = walk(w, new BlockPos(0, 100, 0), new BlockPos(10, 101, 0), HYPIXEL);
        assertTrue(r.arrived(), r.toString());
    }

    @Test
    void climbsSteps() {
        for (MoveSim.Stats stats : List.of(MoveSim.Stats.VANILLA, HYPIXEL)) {
            SimWalk.Result r = walk(world((x, y, z) -> x >= 5 && y <= 99 + (x - 3) / 2 ? STONE : null),
                    new BlockPos(0, 100, 0), new BlockPos(12, 104, 0), stats);
            assertTrue(r.arrived(), stats + ": " + r);
        }
    }

    /**
     * Tall climbs from every kind of low floor and with every Jump Boost: each one planned is made. From a slab the
     * walker lined up forever and never jumped (Mob Farm, two minutes under a ledge), and a ledge just within reach
     * of a whole block is half a block too high.
     */
    @Test
    void tallClimbsFromLowFloorsAreMade() {
        BlockState snow = Blocks.SNOW.defaultBlockState();
        List<BlockState> floors = List.of(STONE, Blocks.SMOOTH_STONE_SLAB.defaultBlockState(),
                Blocks.OAK_STAIRS.defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, net.minecraft.core.Direction.WEST),
                snow.setValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS, 4));
        List<String> wrong = new java.util.ArrayList<>();
        int made = 0;
        for (int boost = 2; boost <= 6; boost++) {
            MoveSim.Stats stats = new MoveSim.Stats(0.39676, boost, 1.2f);
            for (BlockState floor : floors) {
                for (int h = 2; h <= 6; h++) {
                    int top = 100 + h;
                    SnapWorld w = world((x, y, z) -> x >= 5 ? y <= top ? STONE : null : y == 100 ? floor : null);
                    PathResult r = Pathfinder.search(w.snap(), new BlockPos(2, 101, 0), Goal.block(new BlockPos(7, 101 + h, 0)),
                            new PathSettings().allowWater(false).applyJumpBoost(boost - 1).stepHeight(1.2f), () -> false, System.nanoTime());
                    if (r.status() != PathResult.Status.FOUND) {
                        continue;
                    }
                    SimWalk.Result res = SimWalk.walk(w, r.nodes(), stats, 400);
                    made++;
                    if (!res.arrived()) {
                        wrong.add("boost " + boost + ", " + h + " up from " + floor + ": " + res);
                    }
                }
            }
        }
        System.out.println("[tall climbs] " + made + " planned");
        assertTrue(made >= 40, "only " + made + " climbs planned");
        assertTrue(wrong.isEmpty(), String.join("\n", wrong));
    }

    /**
     * The Upper Mines vein stand spot: a ledge at y 177 over an overhang (174-176) with a
     * one-block hole below it, launched by a 5-block Jump Boost VI climb from the open column beside. The walker
     * drifted into the hole before rising and jumped into the overhang for 11 s.
     */
    @Test
    void climbsOntoTheUpperMinesStandSpot() {
        Path cache = RegionWorld.minesCache();
        Assumptions.assumeTrue(cache != null, "no Mines cache here");
        RegionWorld w = new RegionWorld(cache);
        BlockPos a = new BlockPos(-133, 174, -44);
        BlockPos b = new BlockPos(-140, 177, -41);
        BlockSnapshot snap = w.snapshot(-160, 160, -60, -120, 190, -20);
        PathResult r = Pathfinder.search(snap, a, Goal.block(b),
                new PathSettings().allowWater(false).applyJumpBoost(HYPIXEL.jumpBoost() - 1), () -> false, System.nanoTime());
        assertEquals(PathResult.Status.FOUND, r.status());
        StringBuilder path = new StringBuilder();
        r.nodes().forEach(n -> path.append(" ").append(n.move()).append(" ").append(n.x()).append(",").append(n.y()).append(",").append(n.z()));
        SimWalk.Result res = SimWalk.walk(w, r.nodes(), HYPIXEL, 20 * 15);
        StringBuilder track = new StringBuilder();
        for (int i = 0; i < res.track().size(); i += 2) {
            var v = res.track().get(i);
            track.append(String.format(Locale.ROOT, " %.1f,%.1f,%.1f", v.x, v.y, v.z));
        }
        assertTrue(res.arrived(), res + "\npath:" + path + "\ntrack:" + track);
    }

    /**
     * Random on-foot routes in the real Mines (from the Bobby cache): every one the path search finds should be
     * walked to the end. Prints the failures with where the player got stuck.
     */
    @Test
    void walksRandomRoutesInTheMines() {
        walksRandomRoutes(HYPIXEL);
    }

    /** The same with an Autostep Talisman: whole blocks are walked up. */
    @Test
    void walksRandomRoutesInTheMinesWithAutostep() {
        walksRandomRoutes(AutostepTest.AUTOSTEP);
    }

    private static void walksRandomRoutes(MoveSim.Stats stats) {
        Path cache = RegionWorld.minesCache();
        Assumptions.assumeTrue(cache != null, "no Mines cache here");
        RegionWorld w = new RegionWorld(cache);
        Random rnd = new Random(7);
        int tried = 0;
        int arrived = 0;
        long ticks = 0;
        List<String> failures = new ArrayList<>();
        long start = System.nanoTime();
        for (int attempt = 0; attempt < 4000 && tried < 60; attempt++) {
            BlockPos a = standable(w, -200 + rnd.nextInt(400), 140 + rnd.nextInt(70), -150 + rnd.nextInt(450));
            if (a == null) {
                continue;
            }
            BlockPos b = standable(w, a.getX() - 20 + rnd.nextInt(41), a.getY() - 6 + rnd.nextInt(13), a.getZ() - 20 + rnd.nextInt(41));
            if (b == null || b.distManhattan(a) < 8) {
                continue;
            }
            BlockSnapshot snap = w.snapshot(Math.min(a.getX(), b.getX()) - 24, Math.min(a.getY(), b.getY()) - 12,
                    Math.min(a.getZ(), b.getZ()) - 24, Math.max(a.getX(), b.getX()) + 24, Math.max(a.getY(), b.getY()) + 12,
                    Math.max(a.getZ(), b.getZ()) + 24);
            PathResult r = Pathfinder.search(snap, a, Goal.block(b), new PathSettings().allowWater(false).applyJumpBoost(stats.jumpBoost() - 1)
                    .stepHeight(stats.stepHeight()), () -> false, System.nanoTime());
            if (r.status() != PathResult.Status.FOUND || r.nodes().size() < 6) {
                continue;
            }
            tried++;
            String trace = System.getProperty("kelpie.walkTrace");
            SimWalk.TRACE = trace != null && a.toShortString().equals(trace);
            SimWalk.Result res = SimWalk.walk(w, r.nodes(), stats, 20 * 30);
            SimWalk.TRACE = false;
            if (res.arrived()) {
                arrived++;
                ticks += res.ticks();
            } else {
                StringBuilder sb = new StringBuilder(a.toShortString() + " -> " + b.toShortString() + ": " + res);
                if (Boolean.getBoolean("kelpie.walkDetail")) {
                    sb.append("\n    path:");
                    r.nodes().forEach(n -> sb.append(" ").append(n.move()).append(" ").append(n.x()).append(",").append(n.y()).append(",").append(n.z()));
                    sb.append("\n    track:");
                    for (int i = 0; i < res.track().size(); i += 3) {
                        var v = res.track().get(i);
                        sb.append(String.format(Locale.ROOT, " %.1f,%.1f,%.1f", v.x, v.y, v.z));
                    }
                }
                failures.add(sb.toString());
            }
        }
        System.out.printf(Locale.ROOT, "Mines on foot, " + stats + ": %d/%d routes walked to the end, %.1f s average (%d ms)%n", arrived,
                tried, arrived == 0 ? 0 : ticks / 20.0 / arrived, (System.nanoTime() - start) / 1_000_000);
        failures.forEach(f -> System.out.println("  " + f));
        assertTrue(tried >= 30, "too few routes found to judge: " + tried);
        // Last recorded: 41 of 44. The misses are Jump Boost VI arcs and drops the planner adds; raise this as
        // the planner and walker get them right.
        assertTrue(arrived >= tried * 0.9, arrived + "/" + tried + " walked; failures above (-PwalkDetail for tracks)");
    }

    /** The first spot at or below y (down 12) a player can stand at x, z in the Mines, or null. */
    static BlockPos standable(RegionWorld w, int x, int y, int z) {
        for (int yy = y; yy > y - 12; yy--) {
            BlockState below = w.state(x, yy - 1, z);
            if (!below.isAir() && below.isCollisionShapeFullBlock(w, new BlockPos(x, yy - 1, z))
                    && w.state(x, yy, z).isAir() && w.state(x, yy + 1, z).isAir()) {
                return new BlockPos(x, yy, z);
            }
        }
        return null;
    }
}
