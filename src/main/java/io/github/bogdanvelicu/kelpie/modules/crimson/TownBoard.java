package io.github.bogdanvelicu.kelpie.modules.crimson;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallSkullBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A faction's Town Board: five quest icons side by side, each under a player head on the wall, each opening its own menu
 * on a right click. The icons are found by the row of heads, so nothing about where they hang is fixed. Seen at the
 * Barbarian board; the Mage one is taken to be built the same way.
 */
final class TownBoard {
    /** Quests, and so icons, on a board. */
    static final int ICONS = 5;
    /** Half the size of the box to click at (blocks). */
    private static final double HALF = 0.2;

    private TownBoard() {
    }

    /**
     * The icons' click boxes in order along the wall, looked for within {@code r} blocks of {@code near}; empty when
     * there is no row of exactly five heads.
     */
    static List<AABB> icons(BlockGetter level, BlockPos near, int r) {
        List<AABB> best = List.of();
        double bestD = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(near.offset(-r, -r, -r), near.offset(r, r, r))) {
            Direction facing = facing(level, p);
            if (facing == null) {
                continue;
            }
            Direction along = facing.getClockWise();
            if (facing(level, p.relative(along.getOpposite())) == facing) {
                continue; // not the first of its row
            }
            List<AABB> row = new ArrayList<>();
            for (BlockPos q = p.immutable(); facing(level, q) == facing; q = q.relative(along)) {
                row.add(icon(q, facing));
            }
            double d = p.distSqr(near);
            if (row.size() == ICONS && d < bestD) {
                best = row;
                bestD = d;
            }
        }
        return best;
    }

    private static Direction facing(BlockGetter level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return s.is(Blocks.PLAYER_WALL_HEAD) ? s.getValue(WallSkullBlock.FACING) : null;
    }

    /** The block under the head, close to the wall. */
    private static AABB icon(BlockPos head, Direction facing) {
        Vec3 c = Vec3.atCenterOf(head.below()).add(facing.getStepX() * -0.45, 0, facing.getStepZ() * -0.45);
        return new AABB(c.x - HALF, c.y - HALF, c.z - HALF, c.x + HALF, c.y + HALF, c.z + HALF);
    }

    /** Whether a menu item offers a finished quest's reward. Handing in items or anything else is not a claim. */
    static boolean claimable(String name, List<String> lore) {
        if (claims(name)) {
            return true;
        }
        return lore.stream().anyMatch(TownBoard::claims);
    }

    private static boolean claims(String line) {
        String l = line.toLowerCase(Locale.ROOT);
        return l.contains("click to claim") || l.contains("click to collect");
    }
}
