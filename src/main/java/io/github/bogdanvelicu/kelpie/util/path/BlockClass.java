package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.LavaFluid;
import net.minecraft.world.level.material.WaterFluid;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Movement classification of a block state, as bit flags, cached per state. Safe to call from the
 * pathfinder thread: it only reads the state's own (cached) collision shape against an empty world.
 *
 * <ul>
 *   <li>{@link #PASSABLE} — a player's body can occupy it (no or negligible collision).</li>
 *   <li>{@link #STANDABLE} — its collision top is a floor (0.2 &lt; top &le; 1 block); slabs, stairs,
 *       full blocks. Fences and walls (top &gt; 1) are neither passable nor standable.</li>
 *   <li>{@link #WATER} / {@link #LAVA} — contains that fluid.</li>
 *   <li>{@link #DANGER} — hurts or traps on contact (fire, magma, cactus, berry bush, campfire,
 *       wither rose, dripstone, cobweb, powder snow, tripwire) or takes the player elsewhere (portals).</li>
 * </ul>
 */
public final class BlockClass {
    public static final int PASSABLE = 1;
    public static final int STANDABLE = 2;
    public static final int WATER = 4;
    public static final int LAVA = 8;
    public static final int DANGER = 16;

    private static final Map<BlockState, Integer> CACHE = new ConcurrentHashMap<>();

    private static final Set<Block> DANGER_BLOCKS = Set.of(
            Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.MAGMA_BLOCK, Blocks.CACTUS, Blocks.SWEET_BERRY_BUSH,
            Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE, Blocks.WITHER_ROSE, Blocks.POINTED_DRIPSTONE,
            Blocks.COBWEB, Blocks.POWDER_SNOW,
            // Hypixel hangs traps on tripwires (the Lost Precursor City's Tripwire and Arrow Traps).
            Blocks.TRIPWIRE,
            Blocks.NETHER_PORTAL, Blocks.END_PORTAL);

    private BlockClass() {
    }

    /** Flags for {@code state}; {@code null} (unknown / unloaded) gets 0 — neither passable nor a floor. */
    public static int of(BlockState state) {
        if (state == null) {
            return 0;
        }
        Integer cached = CACHE.get(state);
        if (cached != null) {
            return cached;
        }
        int flags = compute(state);
        CACHE.put(state, flags);
        return flags;
    }

    public static boolean has(int flags, int flag) {
        return (flags & flag) != 0;
    }

    private static final Map<BlockState, double[]> HEIGHTS = new ConcurrentHashMap<>();

    /**
     * Collision top of {@code state} (0 when passable, 1 for an unknown shape), and the top of the part a player
     * walking in the direction ({@code dx}, {@code dz}) meets first: a stair entered from its low side is 0.5 there,
     * so it is walked up like a slab.
     */
    public static double top(BlockState state, int dx, int dz) {
        if (state == null) {
            return 1.0;
        }
        double[] h = HEIGHTS.computeIfAbsent(state, BlockClass::heights);
        if (dx > 0) {
            return h[1];
        } else if (dx < 0) {
            return h[2];
        } else if (dz > 0) {
            return h[3];
        } else if (dz < 0) {
            return h[4];
        }
        return h[0];
    }

    public static double top(BlockState state) {
        return top(state, 0, 0);
    }

    private static double[] heights(BlockState state) {
        VoxelShape shape;
        try {
            shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (Throwable t) {
            return new double[] {1, 1, 1, 1, 1};
        }
        if (shape.isEmpty()) {
            return new double[5];
        }
        double[] h = new double[5];
        h[0] = shape.max(Direction.Axis.Y);
        for (var box : shape.toAabbs()) {
            if (box.minX < 0.35) {
                h[1] = Math.max(h[1], box.maxY);
            }
            if (box.maxX > 0.65) {
                h[2] = Math.max(h[2], box.maxY);
            }
            if (box.minZ < 0.35) {
                h[3] = Math.max(h[3], box.maxY);
            }
            if (box.maxZ > 0.65) {
                h[4] = Math.max(h[4], box.maxY);
            }
        }
        return h;
    }

    private static int compute(BlockState state) {
        int flags = 0;
        FluidState fluid = state.getFluidState();
        if (!fluid.isEmpty()) {
            if (fluid.getType() instanceof WaterFluid) {
                flags |= WATER;
            } else if (fluid.getType() instanceof LavaFluid) {
                flags |= LAVA;
            }
        }
        Block block = state.getBlock();
        if (DANGER_BLOCKS.contains(block)) {
            flags |= DANGER;
        }
        if (block == Blocks.POWDER_SNOW) {
            return flags; // context-dependent collision: never walk into or onto it
        }
        VoxelShape shape;
        try {
            shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (Throwable t) {
            return flags | STANDABLE; // unknown shape: treat as a solid floor, not passable
        }
        if (shape.isEmpty()) {
            return flags | PASSABLE;
        }
        double top = shape.max(Direction.Axis.Y);
        if (top <= 0.2) {
            return flags | PASSABLE; // carpet, thin snow, pressure plates
        }
        if (top <= 1.0 + 1.0e-6) {
            return flags | STANDABLE;
        }
        return flags; // fences, walls: a wall
    }
}
