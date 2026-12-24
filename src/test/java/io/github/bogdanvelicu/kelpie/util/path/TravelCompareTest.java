package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import io.github.bogdanvelicu.kelpie.testing.RegionWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link TravelPlanner} against the travel modes it replaced, side by side on one clock ({@link TravelTrial}). */
class TravelCompareTest {
    static final MoveSim.Stats FAST = new MoveSim.Stats(0.4, 0);
    static final MoveSim.Stats OWNER = new MoveSim.Stats(0.4, 6, 1.2f);
    static final MoveSim.Stats VANILLA = MoveSim.Stats.VANILLA;
    /** Slower than the best old mode by more than this (ticks, share) is meaningfully slower. */
    static final double SLACK = 10;
    static final double SHARE = 0.08;

    static BlockState air;
    static BlockState stone;

    @BeforeAll
    static void boot() {
        Mc.boot();
        air = Blocks.AIR.defaultBlockState();
        stone = Blocks.STONE.defaultBlockState();
    }

    /** Stone where {@code solid} says so. */
    interface Solid {
        boolean at(int x, int y, int z);
    }

    record MadeUp(Solid solid) implements BlockGetter {
        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public BlockState getBlockState(BlockPos p) {
            return solid.at(p.getX(), p.getY(), p.getZ()) ? stone : air;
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

    record Terrain(String name, Solid solid, BlockPos from, BlockPos to) {
    }

    /** Stone up to y 99, feet at 100, unless said otherwise. */
    static List<Terrain> terrains() {
        List<Terrain> out = new ArrayList<>();
        out.add(new Terrain("open plain, 90", (x, y, z) -> y < 100, new BlockPos(0, 100, 0), new BlockPos(90, 100, 7)));
        out.add(new Terrain("open plain, 25", (x, y, z) -> y < 100, new BlockPos(0, 100, 0), new BlockPos(25, 100, 3)));
        // 4 wide, 5 high, turning every 14 blocks
        out.add(new Terrain("corridor with corners", (x, y, z) -> {
            if (y < 100 || y > 104) {
                return true;
            }
            int leg = Math.floorDiv(x, 14);
            boolean along = Math.floorMod(leg, 2) == 0 ? z >= 0 && z < 4 : z >= 12 && z < 16;
            boolean across = Math.floorMod(x, 14) >= 10 && z >= 0 && z < 16;
            return !along && !across;
        }, new BlockPos(1, 100, 1), new BlockPos(78, 100, 13)));
        // 14 wide, 30 deep; a bridge 50 blocks off
        out.add(new Terrain("ravine, long way round", (x, y, z) -> x >= 30 && x < 44 && !(z >= 50 && z < 54) ? y < 70 : y < 100,
                new BlockPos(0, 100, 0), new BlockPos(70, 100, 0)));
        // terraces 4 blocks high, a stair far to the side
        out.add(new Terrain("climb of terraces", (x, y, z) -> {
            int level = 100 + 4 * Math.clamp(Math.floorDiv(x, 12), 0, 5);
            int stair = z >= 24 && z < 28 ? 100 + Math.clamp(x / 3, 0, 20) : level;
            return y < stair;
        }, new BlockPos(-4, 100, 0), new BlockPos(66, 120, 0)));
        // 9 across, 7 apart, at changing heights
        out.add(new Terrain("islands with gaps", (x, y, z) -> {
            int i = Math.floorDiv(x + 4, 16);
            int top = 100 + (Math.floorMod(i, 3) - 1) * 2;
            return i >= 0 && i <= 5 && Math.floorMod(x + 4, 16) < 9 && Math.abs(z) <= 4 && y < top && y >= top - 3;
        }, new BlockPos(0, 98, 0), new BlockPos(80, 102, 0)));
        // columns 2 blocks thick and 3 to 5 high all over the flat ground, as in The End
        out.add(new Terrain("pillars on flat ground", PILLARS, new BlockPos(0, 100, 0), new BlockPos(66, 100, 3)));
        return out;
    }

    static final Solid PILLARS = (x, y, z) -> {
        int i = Math.floorDiv(x, 6);
        int k = Math.floorDiv(z + (i & 1) * 3, 6);
        boolean pillar = Math.floorMod(x, 6) >= 3 && Math.floorMod(x, 6) < 5 && Math.floorMod(z + (i & 1) * 3, 6) < 2;
        return y < (pillar ? 103 + Math.floorMod(i * 7 + k * 5, 3) : 100);
    };

    /** With Jump Boost VI every pillar can be jumped onto; a route over flat ground stays on it, one to a pillar's top does not. */
    @Test
    void pillarsAreClimbedOnlyToGetOntoThem() {
        BlockSnapshot snap = BlockSnapshot.of((x, y, z) -> PILLARS.at(x, y, z) ? stone : air, -40, 60, -60, 110, 160, 80);
        for (double speed : new double[] {0.1, 0.2, 0.35, 0.4}) {
            MoveSim.Stats stats = new MoveSim.Stats(speed, 6, 1.2f);
            for (int goalZ = -20; goalZ <= 20; goalZ += 4) {
                TravelTrial t = new TravelTrial(new MadeUp(PILLARS), snap, new BlockPos(0, 100, 0), new BlockPos(66, 100, goalZ), stats, 8);
                PathResult r = Pathfinder.search(snap, t.from, t.goal(), t.now(), () -> false, System.nanoTime());
                assertTrue(r.status() == PathResult.Status.FOUND, "no way to z " + goalZ + ": " + r.reason());
                for (PathNode n : r.nodes()) {
                    assertTrue(n.y() == 100, "speed " + speed + " to z " + goalZ + ": climbs a pillar at " + n);
                }
            }
            BlockPos top = null;
            for (int y = 103; y <= 105; y++) {
                top = PILLARS.at(39, y - 1, 0) && !PILLARS.at(39, y, 0) ? new BlockPos(39, y, 0) : top;
            }
            PathResult up = Pathfinder.search(snap, new BlockPos(0, 100, 0), Goal.block(top),
                    new TravelTrial(new MadeUp(PILLARS), snap, top, top, stats, 8).now(), () -> false, System.nanoTime());
            assertTrue(up.status() == PathResult.Status.FOUND, "a goal on a pillar is still climbed to: " + up.reason());
        }
    }

    private static final String HEAD = String.format("%-34s %-14s %-14s %-14s %-14s | %-14s %s", "trip", "walk", "direct",
            "ground route", "aerial", "planner", "search ms (planner; slowest old)");

    /** Prints a trip's row; what is wrong with the planner's leg, or null. */
    static String row(String name, TravelTrial t, PathSettings s, NavGraph graph) {
        TravelTrial.Leg[] old = {t.walk(), t.direct(), t.ground(), t.aerial()};
        TravelTrial.Leg now = t.planner(s, graph);
        double best = Double.MAX_VALUE;
        long slowest = 0;
        for (TravelTrial.Leg l : old) {
            best = l.there() ? Math.min(best, l.ticks()) : best;
            slowest = Math.max(slowest, l.searchMs());
        }
        System.out.printf(Locale.ROOT, "[travel] %-34s %-14s %-14s %-14s %-14s | %-14s %d; %d%n", name, old[0], old[1], old[2], old[3],
                now, now.searchMs(), slowest);
        for (TravelTrial.Leg l : new TravelTrial.Leg[] {old[0], old[1], old[2], old[3], now}) {
            if (!l.note().isEmpty()) {
                System.out.println("[travel]     *" + l.note());
            }
        }
        return !now.there() ? name + ": the planner does not get there (" + now.note() + ")"
                : now.note().contains("flight missed") ? name + ": " + now.note()
                : now.ticks() > best + Math.max(SLACK, SHARE * best)
                ? String.format(Locale.ROOT, "%s: %.0f ticks, the best old mode %.0f", name, now.ticks(), best) : null;
    }

    @Test
    void neverSlowerOnMadeUpTerrain() {
        List<String> slower = new ArrayList<>();
        for (MoveSim.Stats stats : List.of(OWNER, FAST, VANILLA)) {
            System.out.println("[travel] speed " + stats.speed() + "\n[travel] " + HEAD);
            for (Terrain w : terrains()) {
                MadeUp world = new MadeUp(w.solid());
                BlockSnapshot snap = BlockSnapshot.of((x, y, z) -> w.solid().at(x, y, z) ? stone : air,
                        Math.min(w.from().getX(), w.to().getX()) - 40, 60, -60, Math.max(w.from().getX(), w.to().getX()) + 40, 160, 80);
                TravelTrial t = new TravelTrial(world, snap, w.from(), w.to(), stats, 8);
                String wrong = row(w.name(), t, t.now(), null);
                if (wrong != null) {
                    slower.add(stats.speed() + " " + wrong);
                }
            }
        }
        assertTrue(slower.isEmpty(), String.join("\n", slower));
    }

    /** The trips the old modes were recorded on, and more like them, on this computer's copy of the Dwarven Mines. */
    @Test
    void neverSlowerInTheDwarvenMines() throws Exception {
        Path cache = RegionWorld.minesCache();
        Assumptions.assumeTrue(cache != null, "no Dwarven Mines on this computer");
        RegionWorld world = new RegionWorld(cache);
        NavGraph graph;
        try (InputStream in = TravelCompareTest.class.getResourceAsStream("/assets/kelpie/nav/dwarven_mines.nav")) {
            graph = NavGraph.read(in);
        }
        int[][] trips = {{-27, 200, -122, 111, 160, 22}, {111, 160, 22, -27, 200, -122}, {-119, 150, -32, 50, 200, -11},
                {30, 128, 40, -121, 170, -61}, {43, 135, 22, -120, 142, 114}};
        String[] names = {"village to royal mines", "royal mines to village", "rampart's to lava springs",
                "cliffside to upper mines", "far to goblin burrows"};
        List<String> slower = new ArrayList<>();
        for (MoveSim.Stats stats : List.of(OWNER, VANILLA)) {
            System.out.println("[travel] speed " + stats.speed() + "\n[travel] " + HEAD);
            for (int i = 0; i < trips.length; i++) {
                BlockPos a = spot(world, trips[i][0], trips[i][1], trips[i][2]);
                BlockPos b = spot(world, trips[i][3], trips[i][4], trips[i][5]);
                BlockSnapshot snap = world.snapshot(Math.min(a.getX(), b.getX()) - 60, Math.min(a.getY(), b.getY()) - 64,
                        Math.min(a.getZ(), b.getZ()) - 60, Math.max(a.getX(), b.getX()) + 60, Math.max(a.getY(), b.getY()) + 64,
                        Math.max(a.getZ(), b.getZ()) + 60);
                TravelTrial t = new TravelTrial(world, snap, a, b, stats, 8);
                String wrong = row(names[i], t, t.now(), graph);
                if (wrong != null) {
                    slower.add(stats.speed() + " " + wrong);
                }
            }
        }
        assertTrue(slower.isEmpty(), String.join("\n", slower));
    }

    /** The standable spot nearest to (x, y, z). */
    static BlockPos spot(RegionWorld w, int x, int y, int z) {
        for (int r = 0; r < 12; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    for (int dy = -r; dy <= r; dy++) {
                        BlockPos p = Math.max(Math.abs(dx), Math.max(Math.abs(dz), Math.abs(dy))) == r
                                ? WalkSimTest.standable(w, x + dx, y + dy, z + dz) : null;
                        if (p != null) {
                            return p;
                        }
                    }
                }
            }
        }
        throw new IllegalStateException("nowhere to stand near " + x + " " + y + " " + z);
    }
}
