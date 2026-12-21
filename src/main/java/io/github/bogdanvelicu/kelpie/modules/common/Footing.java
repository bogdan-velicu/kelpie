package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.path.BlockClass;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;

/**
 * Where a player at a given block really stands. On the edge of a block the feet are over the cell next to it, with
 * nothing below: no walk can end there. The cell to stand in is then the one on top of the block at that edge.
 */
final class Footing {
    private Footing() {
    }

    /** {@code at} when a player can stand (or swim) there, else the nearest neighbour where one can, else {@code at}. */
    static BlockPos near(BlockGetter level, BlockPos at) {
        return near(level, at, Vec3.atBottomCenterOf(at));
    }

    /** The same for a player whose feet are at {@code feet}, in {@code at}: the neighbour nearest to them. */
    static BlockPos near(BlockGetter level, BlockPos at, Vec3 feet) {
        if (has(level, at)) {
            return at;
        }
        BlockPos best = at;
        double bd = Double.MAX_VALUE;
        for (int dy : new int[] {0, 1, -1}) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos c = at.offset(dx, dy, dz);
                    // A slab or carpet in the cell itself: straight up comes before any step aside.
                    double sx = c.getX() + 0.5 - feet.x;
                    double sz = c.getZ() + 0.5 - feet.z;
                    double d = dx == 0 && dz == 0 && dy == 1 ? 0 : sx * sx + sz * sz + dy * dy;
                    if (d < bd && has(level, c)) {
                        bd = d;
                        best = c;
                    }
                }
            }
        }
        return best;
    }

    static boolean has(BlockGetter level, BlockPos c) {
        return Engage.standable(level, c) || BlockClass.has(BlockClass.of(level.getBlockState(c)), BlockClass.WATER);
    }
}
