package io.github.bogdanvelicu.kelpie.modules.slayer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bogdanvelicu.kelpie.modules.crimson.dojo.Steps;
import io.github.bogdanvelicu.kelpie.testing.Mc;
import io.github.bogdanvelicu.kelpie.util.path.MoveSim;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class WayTest {
    @BeforeAll
    static void boot() {
        Mc.boot();
    }

    /** A flat floor with its top at y 41 and what is put on it. */
    private static class World implements BlockGetter {
        final Set<BlockPos> stone = new HashSet<>();

        World wall(int x, int z, int high) {
            for (int y = 41; y < 41 + high; y++) {
                stone.add(new BlockPos(x, y, z));
            }
            return this;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return pos.getY() < 41 || stone.contains(pos) ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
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

    /**
     * Where a recorded fight was lost: on a ledge in the corner of two walls, with the boss round one of them. The only place
     * at the bow's distance was behind both, so no step brought the player nearer, and the wall hid the boss: it stood there
     * for 14 s. The walls are worked out from where the player was stopped.
     */
    private static World corner() {
        World w = new World().wall(-572, -323, 1).wall(-572, -324, 1);
        for (int z = -326; z <= -321; z++) {
            w.wall(-573, z, 5);
        }
        return w.wall(-572, -322, 5);
    }

    private static final Vec3 STUCK = new Vec3(-571.7, 42, -322.3);
    private static final Vec3 BOSS = new Vec3(-570.2, 41, -321.4);
    private static final Vec3 HOME = new Vec3(-571.35, 41, -312.17);

    private static Brain.Plan decide(World w, MoveSim me, int orbit) {
        Fight.Me player = new Fight.Me(me.position(), new Vec3(me.vx, me.vy, me.vz), me.position().add(0, 1.62, 0), new Vec3(0, 0, 1), 1, 0.7, 6,
                10, me.onGround, 10, orbit);
        Fight.Ground ground = new Fight.Ground() {
            @Override
            public boolean stand(Vec3 at) {
                return BossFight.stand(w, at);
            }

            @Override
            public boolean sees(Vec3 from, Vec3 boss) {
                return BossFight.sees(w, from, boss);
            }
        };
        return Brain.decide(new Fight(100, Fight.Phase.SHIELD, 100, 4, 1, 64, 1, BOSS, List.of(), List.of(), null, player, Fight.Kit.NONE,
                HOME, 0, ground, to -> null));
    }

    /** Ticks until the player stands ten blocks or so from the boss and sees it, or -1. */
    private static int fight(World w, float step, boolean roundWalls) {
        MoveSim.Stats stats = new MoveSim.Stats(0.352, 6, step);
        MoveSim me = new MoveSim(w, stats, STUCK.x, STUCK.y, STUCK.z);
        me.onGround = true;
        int orbit = 1;
        for (int t = 0; t < 100; t++) {
            Brain.Plan plan = decide(w, me, orbit);
            orbit = plan.orbit();
            double off = Math.hypot(me.x - BOSS.x, me.z - BOSS.z);
            if (off > 7 && BossFight.sees(w, me.position(), BOSS)) {
                return t;
            }
            Way way = roundWalls && me.onGround ? Way.next(w, me.position(), plan.goal(), step >= 1) : new Way(plan.goal(), false);
            Steps.Move m = Steps.toward(w, stats, new Steps.Body(me.position(), new Vec3(me.vx, me.vy, me.vz), 60, me.onGround, me.sprinting),
                    way.to(), 0.3);
            me.tick((way.jump() ? m.jumping() : m).keys(), 60);
        }
        return -1;
    }

    @Test
    void getsOutOfTheCornerARecordedFightWasLostIn() {
        assertEquals(-1, fight(corner(), 1.2f, false), "straight at it, it stays there: as recorded");
        int ticks = fight(corner(), 1.2f, true);
        assertTrue(ticks >= 0 && ticks < 50, ticks + " ticks");
        ticks = fight(corner(), 0.6f, true);
        assertTrue(ticks >= 0 && ticks < 50, "without the Autostep Talisman: " + ticks + " ticks");
    }

    @Test
    void goesStraightWhereNothingIsInTheWay() {
        World w = new World().wall(3, 0, 1);
        Vec3 from = new Vec3(0.5, 41, 0.5);
        assertEquals(new Way(new Vec3(0.5, 41, 8.5), false), Way.next(w, from, new Vec3(0.5, 41, 8.5), false));
        assertEquals(new Way(new Vec3(6.5, 41, 0.5), false), Way.next(w, from, new Vec3(6.5, 41, 0.5), true), "stepped up");
        assertEquals(new Way(new Vec3(3.5, 41, 0.5), false), Way.next(w, from, new Vec3(3.5, 41, 0.5), false), "to a beacon, which is a block");
        assertFalse(Way.next(w, from, new Vec3(6.5, 41, 0.5), false).to().equals(new Vec3(6.5, 41, 0.5)), "round it without the talisman");
    }

    @Test
    void outOfAPitItJumps() {
        World w = new World();
        for (int x = -12; x <= 12; x++) {
            for (int z = -12; z <= 12; z++) {
                if (x != 0 || z != 0) {
                    w.wall(x, z, 1);
                }
            }
        }
        assertTrue(Way.next(w, new Vec3(0.5, 41, 0.5), new Vec3(5.5, 42, 0.5), false).jump());
        assertFalse(Way.next(w, new Vec3(0.5, 41, 0.5), new Vec3(5.5, 42, 0.5), true).jump());
    }

    @Test
    void aHoleIsGoneRound() {
        World w = new World() {
            @Override
            public BlockState getBlockState(BlockPos pos) {
                return pos.getX() >= 2 && pos.getX() <= 3 && Math.abs(pos.getZ()) <= 2 ? Blocks.AIR.defaultBlockState() : super.getBlockState(pos);
            }
        };
        Vec3 to = Way.next(w, new Vec3(0.5, 41, 0.5), new Vec3(6.5, 41, 0.5), true).to();
        assertTrue(Math.abs(to.z) > 2, "round it: " + to);
    }
}
