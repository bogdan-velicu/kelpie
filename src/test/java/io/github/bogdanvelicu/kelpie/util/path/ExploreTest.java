package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Walking to a place whose blocks have not arrived yet, on made-up worlds where only the chunks around the walker are loaded. */
class ExploreTest {
    static BlockState AIR;
    static BlockState STONE;
    /** Chunks loaded around the walker. */
    static final int VIEW = 3;

    @BeforeAll
    static void boot() {
        Mc.boot();
        AIR = Blocks.AIR.defaultBlockState();
        STONE = Blocks.STONE.defaultBlockState();
    }

    /** True where a wall stands on the floor. */
    interface Wall {
        boolean at(int x, int z);
    }

    record Trip(boolean arrived, double walked, int plans, BlockPos end) {
    }

    /** Walks as {@link FarWalk} does: plan, walk until the chunk past the leg's end is there, plan again. */
    static Trip walk(Wall wall, BlockPos start, BlockPos to) {
        TerrainMemory memory = new TerrainMemory();
        Goal goal = Goal.explore(Goal.near(to, 2), memory);
        BlockPos at = start;
        double walked = 0;
        for (int plans = 1; plans < 200; plans++) {
            look(memory, at);
            BlockSnapshot snap = BlockSnapshot.of((x, y, z) -> !memory.knows(x >> 4, z >> 4) ? null
                    : y <= 99 || (y <= 104 && wall.at(x, z)) ? STONE : AIR, -400, 90, -400, 400, 120, 400);
            PathResult r = Pathfinder.search(snap, at, goal, FarWalk.settings(memory), () -> false, System.nanoTime());
            if (r.status() != PathResult.Status.FOUND) {
                return new Trip(false, walked, plans, at);
            }
            List<PathNode> path = r.nodes();
            BlockPos end = path.getLast().pos();
            for (int i = 1; i < path.size(); i++) {
                BlockPos n = path.get(i).pos();
                walked += Math.sqrt(n.distSqr(at));
                at = n;
                if (memory.open(end.getX(), end.getZ()) && loaded(at, end)) {
                    break;
                }
            }
            if (Goal.near(to, 2).isEnd(at.getX(), at.getY(), at.getZ())) {
                return new Trip(true, walked, plans, at);
            }
        }
        return new Trip(false, walked, 200, at);
    }

    static void look(TerrainMemory m, BlockPos at) {
        for (int cx = -VIEW; cx <= VIEW; cx++) {
            for (int cz = -VIEW; cz <= VIEW; cz++) {
                m.learn((at.getX() >> 4) + cx, (at.getZ() >> 4) + cz);
            }
        }
    }

    /** Whether every chunk next to {@code end} is in view from {@code at}. */
    static boolean loaded(BlockPos at, BlockPos end) {
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            if (Math.abs((end.getX() + d[0] >> 4) - (at.getX() >> 4)) > VIEW || Math.abs((end.getZ() + d[1] >> 4) - (at.getZ() >> 4)) > VIEW) {
                return false;
            }
        }
        return true;
    }

    @Test
    void anUnloadedGoalAloneIsNoPath() {
        TerrainMemory memory = new TerrainMemory();
        look(memory, new BlockPos(8, 100, 8));
        BlockSnapshot snap = BlockSnapshot.of((x, y, z) -> !memory.knows(x >> 4, z >> 4) ? null : y <= 99 ? STONE : AIR,
                -400, 90, -400, 400, 120, 400);
        Goal far = Goal.near(new BlockPos(200, 100, 8), 2);
        BlockPos at = new BlockPos(8, 100, 8);
        assertTrue(Pathfinder.search(snap, at, far, new PathSettings(), () -> false, System.nanoTime()).status() != PathResult.Status.FOUND);
        PathResult r = Pathfinder.search(snap, at, Goal.explore(far, memory), new PathSettings(), () -> false, System.nanoTime());
        assertEquals(PathResult.Status.FOUND, r.status());
        assertEquals(((VIEW + 1) << 4) - 1, r.nodes().getLast().x(), "walks to the edge of what is loaded, towards it");
    }

    @Test
    void walksAcrossOpenGroundStraight() {
        Trip t = walk((x, z) -> false, new BlockPos(8, 100, 8), new BlockPos(300, 100, 40));
        assertTrue(t.arrived(), t.toString());
        assertTrue(t.walked() < 330, "a detour on open ground: " + t);
    }

    @Test
    void walksOutOfADeadEndOnce() {
        // A pocket 100 blocks deep, open towards the start; the way round it is at z = 90.
        Wall pocket = (x, z) -> x >= 60 && x <= 160 && (z == -60 || z == 60) || x == 160 && Math.abs(z) <= 60;
        Trip t = walk(pocket, new BlockPos(8, 100, 8), new BlockPos(260, 100, 0));
        assertTrue(t.arrived(), t.toString());
        assertTrue(t.walked() < 700, "back and forth: " + t);
    }

    @Test
    void anIslandWithNoWayThereEndsHonestly() {
        // A ring wall around the start: everything inside gets explored, then it is over.
        Trip t = walk((x, z) -> Math.max(Math.abs(x), Math.abs(z)) == 120, new BlockPos(8, 100, 8), new BlockPos(300, 100, 0));
        assertTrue(!t.arrived(), t.toString());
        assertTrue(t.plans() < 200 && t.walked() < 1500, "kept wandering: " + t);
    }

    @Test
    void aChunkThatNeverComesIsGivenUp() {
        TerrainMemory m = new TerrainMemory();
        m.learn(0, 0);
        assertTrue(m.open(15, 8));
        assertTrue(!m.open(8, 8));
        m.giveUpAround(15, 8);
        assertTrue(!m.open(15, 8));
    }

    @Test
    void theNavigationGraphKnowsTheWayBeforeTheBlocksDo() {
        NavGraph g = NavPlanner.forArea("Dwarven Mines");
        List<BlockPos> route = NavPlanner.route(g, new BlockPos(-49, 200, -121), new BlockPos(0, 149, -68));
        assertNotNull(route);
        assertTrue(route.size() > 5, route.toString());
        assertTrue(route.getLast().closerThan(new BlockPos(0, 149, -68), 20), route.getLast().toString());
        assertNull(NavPlanner.route(g, new BlockPos(-49, 200, -121), new BlockPos(5000, 149, -68)));
    }

    @Test
    void aWalkThatKeepsFailingWithoutGettingNearerEnds() {
        FarWalk.Setbacks s = new FarWalk.Setbacks();
        int n = 0;
        // Thrown back and forth between two places 20 blocks apart.
        while (!s.tooMany(n % 2 == 0 ? 100 : 80)) {
            assertTrue(++n < 20, "goes on for ever");
        }
        assertTrue(n >= 3, "one bad step is no reason to give up");

        FarWalk.Setbacks far = new FarWalk.Setbacks();
        for (int left = 1000; left > 0; left -= 20) {
            assertTrue(!far.tooMany(left), "it is getting there");
        }

        // As near as it can get: that leads on from 60 blocks away to 30, then nowhere.
        far.mark(60);
        assertTrue(far.nearerThanMarked(30), "there may be a way from here");
        far.mark(30);
        assertTrue(!far.nearerThanMarked(28), "that was all");
    }

    /** Chunks are copied while the search thread works on blocks taken before that. */
    @Test
    void aChunkThatArrivesDuringASearchLeavesItsEdgeThere() {
        TerrainMemory m = new TerrainMemory();
        m.learn(0, 0);
        Goal goal = Goal.explore(Goal.near(new BlockPos(200, 100, 8), 2), m);
        Goal far = goal.forSearch();
        assertTrue(far.isEnd(15, 100, 8));
        m.learn(1, 0);
        assertTrue(!m.open(15, 8), "it has arrived");
        assertTrue(far.isEnd(15, 100, 8), "but this search cannot go on there");
        Goal next = goal.forSearch();
        assertTrue(!next.isEnd(15, 100, 8) && next.isEnd(31, 100, 8));
        assertTrue(far.isEnd(15, 100, 8), "also when another one starts meanwhile");
    }

    @Test
    void aGraphLegEndsWhereTheCopiedChunksDo() {
        TerrainMemory m = new TerrainMemory();
        TerrainMemory.Chunks loaded = new TerrainMemory.Chunks() {
            @Override
            public boolean loaded(int cx, int cz) {
                return cx <= 2;
            }

            @Override
            public int arrival(int cx, int cz) {
                return 1;
            }

            @Override
            public PalettedContainer<BlockState>[] sections(int cx, int cz) {
                throw new AssertionError();
            }
        };
        List<BlockPos> route = List.of(new BlockPos(8, 100, 8), new BlockPos(24, 100, 8), new BlockPos(40, 100, 8), new BlockPos(56, 100, 8));
        m.learn(0, 0);
        m.learn(1, 0);
        assertEquals(1, FarWalk.reach(route, 0, loaded, m), "the third one's chunk is there, but no search can use it yet");
        m.learn(2, 0);
        m.learn(3, 0);
        assertEquals(2, FarWalk.reach(route, 0, loaded, m), "the last one's is not loaded");
    }

    @Test
    void chunksAreCopiedOverSeveralTicksNearestFirst() {
        TerrainMemory m = new TerrainMemory();
        @SuppressWarnings("unchecked")
        PalettedContainer<BlockState>[] chunk = (PalettedContainer<BlockState>[]) new PalettedContainer<?>[24];
        java.util.Arrays.fill(chunk, new PalettedContainer<>(STONE, Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)));
        int[] again = {1};
        TerrainMemory.Chunks all = new TerrainMemory.Chunks() {
            @Override
            public boolean loaded(int cx, int cz) {
                return Math.max(Math.abs(cx), Math.abs(cz)) <= 32;
            }

            @Override
            public int arrival(int cx, int cz) {
                return cx == 3 && cz == 3 ? again[0] : 1;
            }

            @Override
            public PalettedContainer<BlockState>[] sections(int cx, int cz) {
                return chunk;
            }
        };
        int ticks = 0;
        long most = 0;
        boolean done = false;
        while (!done) {
            long before = m.copied;
            done = m.gather(all, 0, 0, 33, -512, 511, -512, 511);
            most = Math.max(most, m.copied - before);
            assertTrue(++ticks < 500);
            if (ticks == 1) {
                assertTrue(m.knows(0, 0) && !m.knows(32, 32));
            }
        }
        assertTrue(most <= TerrainMemory.SECTIONS_PER_TICK + 24, most + " sections in one tick");
        assertTrue(m.knows(31, -31) && !m.knows(32, 0), "all that is loaded in the box, and nothing outside");
        assertEquals(64 * 64 * 24L, m.copied);
        m.gather(all, 0, 0, 33, -512, 511, -512, 511);
        assertEquals(64 * 64 * 24L, m.copied, "what is fresh is not copied again");
        again[0]++;
        m.lookNow();
        m.gather(all, 0, 0, 33, -512, 511, -512, 511);
        assertEquals(64 * 64 * 24L + 24, m.copied, "a chunk the server has sent again is");
    }
}
