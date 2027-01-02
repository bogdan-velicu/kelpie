package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.RegionWorld;
import io.github.bogdanvelicu.kelpie.util.hypixel.SkyblockIsland;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IslandMapTest {
    @BeforeAll
    static void boot() {
        WalkSimTest.boot();
    }

    private static IslandMap map(String... rows) throws Exception {
        return IslandMap.read(new ByteArrayInputStream(("# head\n" + String.join("\n", rows) + "\n").getBytes(StandardCharsets.UTF_8)));
    }

    private static BlockPos at(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    @Test
    void takesTheShortestWayAndGoesAroundWhatCantBeReached() throws Exception {
        // 0 - 1 - 3 straight on; 0 - 2 - 3 a little longer.
        IslandMap m = map("0 70 0 1 2", "40 70 0 0 3", "40 70 20 0 3", "80 70 0 1 2");
        assertEquals(List.of(at(0, 70, 0), at(40, 70, 0), at(80, 70, 0)), m.route(at(0, 70, 1), at(82, 70, 0), 3, Set.of()));
        assertEquals(List.of(at(0, 70, 0), at(40, 70, 20), at(80, 70, 0)), m.route(at(0, 70, 1), at(82, 70, 0), 3, Set.of(new IslandMap.Link(at(0, 70, 0), at(40, 70, 0)))));
        assertNull(m.route(at(0, 70, 1), at(500, 70, 0), 3, Set.of()), "nothing on the map is near that");
    }

    @Test
    void aDeepDropOnlyWhenThereIsNoOtherWay() throws Exception {
        IslandMap m = map("0 90 0 1 2", "3 70 0", "40 80 0 0 1");
        assertEquals(3, m.route(at(0, 90, 0), at(3, 70, 0), 3, Set.of()).size(), "round by the stairs");
        assertEquals(2, m.route(at(0, 90, 0), at(3, 70, 0), 30, Set.of()).size(), "a drop that does no harm");
        assertEquals(2, map("0 90 0 1", "3 70 0").route(at(0, 90, 0), at(3, 70, 0), 3, Set.of()).size());
    }

    @Test
    void aLegEndsALittleWayAhead() {
        List<BlockPos> way = List.of(at(0, 70, 0), at(20, 70, 0), at(40, 70, 0), at(60, 70, 0), at(140, 70, 0));
        assertEquals(2, IslandMap.end(way, 0, 48, i -> true));
        assertEquals(1, IslandMap.end(way, 0, 48, i -> i < 2), "the third is not loaded");
        assertEquals(1, IslandMap.end(way, 0, 0, i -> true), "point by point");
        assertEquals(4, IslandMap.end(way, 3, 48, i -> true), "the next point, however far");
        assertEquals(4, IslandMap.end(way, 4, 48, i -> true));
        assertEquals(2, IslandMap.progress(way, 0, new Vec3(38, 70, 3), 48));
        assertEquals(3, IslandMap.progress(way, 3, new Vec3(0, 70, 0), 48), "never back");
    }

    @Test
    void leadsAroundWhatCantBeWalkedAndLeavesTheUnseenOpen() throws Exception {
        // A floor at y 99. The short way has a point in mid-air (a long jump on the real map); nothing is known past x 63.
        BlockSnapshot.Lookup l = (x, y, z) -> y <= 99 ? WalkSimTest.STONE : WalkSimTest.AIR;
        BlockSnapshot snap = BlockSnapshot.of(l, -40, 90, -40, 63, 120, 60);
        IslandMap m = map("0 100 0 1 2", "20 110 0 3", "20 100 30 3", "40 100 0 4", "80 100 0");
        PathSettings s = new PathSettings();
        IslandMap.Plan p = m.plan(snap, List.of(), at(0, 100, 1), at(82, 100, 0), s, Set.of(), () -> false);
        assertEquals(List.of(at(0, 100, 0), at(20, 100, 30), at(40, 100, 0), at(80, 100, 0)), p.way(), p.toString());
        assertEquals(2, p.checked(), "the last point has not been seen yet");
        IslandMap.Plan on = m.plan(snap, p.way().subList(0, 3), at(0, 100, 1), at(82, 100, 0), s, p.blocked(), () -> false);
        assertEquals(p.way(), on.way(), "what was checked stays");
    }

    @Test
    void everyShippedMapCanBeRead() {
        int maps = 0;
        for (SkyblockIsland i : SkyblockIsland.values()) {
            IslandMap m = IslandMap.of(i);
            if (m != null) {
                maps++;
                assertTrue(m.size() > 200, i + " has only " + m.size() + " points");
            }
        }
        assertEquals(17, maps);
        assertNull(IslandMap.of(SkyblockIsland.CRYSTAL_HOLLOWS), "laid out differently in every lobby");
        assertNull(IslandMap.of(null));
    }

    /** From the Dwarven Village to every Emissary on foot, leg by leg as {@link FarWalk} does, in the real Mines. */
    @Test
    void walksToEveryEmissaryInTheMines() throws Exception {
        Path cache = RegionWorld.minesCache();
        Assumptions.assumeTrue(cache != null && Files.isDirectory(cache), "no saved Mines on this computer");
        RegionWorld w = new RegionWorld(cache);
        IslandMap m = IslandMap.of(SkyblockIsland.DWARVEN_MINES);
        BlockPos start = WalkSimTest.standable(w, -31, 201, -122);
        int[][] emissaries = {{58, 198, -8}, {42, 134, 22}, {-132, 174, -50}, {-72, 153, -10}, {171, 150, 31}, {89, 198, -92}};
        int there = 0;
        BlockSnapshot all = w.snapshot(-230, 60, -230, 230, 255, 230);
        for (int[] e : emissaries) {
            BlockPos to = at(e[0], e[1], e[2]);
            PathSettings fall = new PathSettings().applyJumpBoost(WalkSimTest.HYPIXEL.jumpBoost() - 1);
            long t0 = System.nanoTime();
            IslandMap.Plan plan = m.plan(all, List.of(), start, to, fall, Set.of(), () -> false);
            long planning = (System.nanoTime() - t0) / 1_000_000;
            List<BlockPos> way = plan.way();
            assertNotNull(way, "no way to " + to);
            assertEquals(way.size() - 1, plan.checked());
            BlockPos pos = start;
            int passed = 0;
            int ticks = 0;
            int legs = 0;
            long searching = 0;
            double walked = 0;
            String end = "";
            while (end.isEmpty()) {
                passed = IslandMap.progress(way, passed, Vec3.atBottomCenterOf(pos), FarWalk.MAP_LEG);
                int next = IslandMap.end(way, passed, FarWalk.MAP_LEG, i -> true);
                boolean last = next == way.size() - 1;
                Goal goal = last ? Goal.near(to, 2) : IslandMap.about(way.get(next));
                BlockPos h = last ? to : way.get(next);
                BlockSnapshot snap = w.snapshot(Math.min(pos.getX(), h.getX()) - 40, Math.min(pos.getY(), h.getY()) - 40, Math.min(pos.getZ(), h.getZ()) - 40,
                        Math.max(pos.getX(), h.getX()) + 40, Math.max(pos.getY(), h.getY()) + 40, Math.max(pos.getZ(), h.getZ()) + 40);
                PathResult r = Pathfinder.search(snap, pos, goal, FarWalk.settings(null).applyJumpBoost(WalkSimTest.HYPIXEL.jumpBoost() - 1), () -> false, System.nanoTime());
                searching += r.millis();
                legs++;
                if (r.status() != PathResult.Status.FOUND) {
                    end = "no way from " + pos.toShortString() + " to " + goal + ": " + r;
                    break;
                }
                for (int i = 1; i < r.nodes().size(); i++) {
                    walked += r.nodes().get(i).center().distanceTo(r.nodes().get(i - 1).center());
                }
                if (r.nodes().size() > 1) {
                    SimWalk.Result s = SimWalk.walk(w, r.nodes(), WalkSimTest.HYPIXEL, 800);
                    ticks += s.ticks();
                    if (!s.arrived()) {
                        end = "leg " + legs + " from " + pos.toShortString() + ": " + s;
                        break;
                    }
                }
                pos = r.nodes().getLast().pos();
                if (last) {
                    end = "there";
                }
            }
            there += end.equals("there") ? 1 : 0;
            System.out.printf(Locale.ROOT, "[map] to %s: %s; %d points, %d legs, %.0f blocks, %.1f s, searched %d ms; %d links blocked, planned in %d ms%n", to.toShortString(), end,
                    way.size(), legs, walked, ticks / 20.0, searching, plan.blocked().size(), planning);
        }
        assertEquals(emissaries.length, there);
    }
}
