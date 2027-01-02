package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;

/**
 * What a walk may dig through ({@link PathSettings#dig}): which blocks, at what cost, with which tool. Blocks that
 * turned out not to break are remembered, so the next search goes around them. Read by the search thread.
 */
public final class DigRule {
    /** The Crystal Hollows' hard stone and the ores in it; gemstones and the walls of structures are left alone. */
    public static final Set<Block> HARD_STONE = Set.of(Blocks.STONE, Blocks.COAL_ORE, Blocks.IRON_ORE, Blocks.GOLD_ORE,
            Blocks.LAPIS_ORE, Blocks.REDSTONE_ORE, Blocks.EMERALD_ORE, Blocks.DIAMOND_ORE);
    /**
     * Cost of one block in blocks walked: about 3 ticks each in a recorded powder session (941 blocks in 3000 ticks,
     * walking included), and more with a weaker drill.
     */
    static final double COST = 1.5;

    private final Set<Block> blocks;
    private final IntSupplier tool;
    private final Set<Long> refused = ConcurrentHashMap.newKeySet();
    /** This many blocks in a row that did not break: it is the tool, or nothing may be broken here. */
    static final int MAX_FAILURES = 3;
    /** A block has to stay away this long (ms): one that the server does not let go is back by then. */
    static final long STAYS_GONE_MS = 1_000;
    /** The blocks just dug away and when; client thread. */
    private final Map<BlockPos, Long> fresh = new HashMap<>();
    private int broken;
    private int failures;
    /** The block being dug, for {@link #refuseHere}; set by the walker. */
    volatile BlockPos digging;
    private BlockPos exceptMin;
    private BlockPos exceptMax;

    /** @param tool the hotbar slot to dig with, or -1 for whatever is held */
    public DigRule(Set<Block> blocks, IntSupplier tool) {
        this.blocks = blocks;
        this.tool = tool;
    }

    /** Nothing is dug in this box (block coordinates, inclusive): it is protected. */
    public DigRule except(BlockPos min, BlockPos max) {
        exceptMin = min;
        exceptMax = max;
        return this;
    }

    private boolean excepted(int x, int y, int z) {
        return exceptMin != null && x >= exceptMin.getX() && x <= exceptMax.getX() && y >= exceptMin.getY()
                && y <= exceptMax.getY() && z >= exceptMin.getZ() && z <= exceptMax.getZ();
    }

    int toolSlot() {
        return tool.getAsInt();
    }

    /** Whether the block may be dug at all, wherever it is. */
    boolean kind(BlockState state) {
        return state != null && blocks.contains(state.getBlock());
    }

    /** Whether the block at (x, y, z) may be dug: no fluid would run in, and nothing falls after it. */
    boolean allows(BlockSnapshot snap, int x, int y, int z) {
        return allows(snap::get, x, y, z);
    }

    /** As the search sees it, for a place in the world as it is now. */
    public boolean allows(BlockGetter level, BlockPos pos) {
        return allows((x, y, z) -> level.getBlockState(new BlockPos(x, y, z)), pos.getX(), pos.getY(), pos.getZ());
    }

    private interface States {
        BlockState at(int x, int y, int z);
    }

    private boolean allows(States snap, int x, int y, int z) {
        if (!kind(snap.at(x, y, z)) || refused.contains(BlockPos.asLong(x, y, z)) || excepted(x, y, z)) {
            return false;
        }
        BlockState above = snap.at(x, y + 1, z);
        return above != null && !(above.getBlock() instanceof FallingBlock) && dry(above) && dry(snap.at(x + 1, y, z))
                && dry(snap.at(x - 1, y, z)) && dry(snap.at(x, y, z + 1)) && dry(snap.at(x, y, z - 1));
    }

    private static boolean dry(BlockState state) {
        return (BlockClass.of(state) & (BlockClass.WATER | BlockClass.LAVA)) == 0;
    }

    /** These blocks do not break: the block and everything within {@code radius} blocks of it. */
    public void refuse(BlockPos pos, int radius) {
        for (BlockPos p : BlockPos.betweenClosed(pos.offset(-radius, -radius, -radius), pos.offset(radius, radius, radius))) {
            refused.add(p.asLong());
        }
    }

    /** The server says that blocks here are protected: nothing near the block being dug is tried again. */
    public void refuseHere(int radius) {
        BlockPos at = digging;
        digging = null;
        if (at != null) {
            refuse(at, radius);
        }
    }

    /** Whether the block is known not to break, or is protected. */
    boolean refused(BlockPos pos) {
        return refused.contains(pos.asLong()) || excepted(pos.getX(), pos.getY(), pos.getZ());
    }

    /** The walker dug a block away; {@link #check} tells whether it stays away. */
    void broke(BlockPos pos, long now) {
        fresh.put(pos.immutable(), now);
    }

    /** Counts the blocks that stayed away as dug, and refuses those that came back. */
    void check(BlockGetter level, long now) {
        fresh.entrySet().removeIf(e -> {
            if (kind(level.getBlockState(e.getKey()))) {
                failed(e.getKey());
                return true;
            }
            if (now - e.getValue() < STAYS_GONE_MS) {
                return false;
            }
            broken++;
            failures = 0;
            return true;
        });
    }

    /** The walker dug at a block in vain: the next search goes around it. */
    void failed(BlockPos pos) {
        failures++;
        refuse(pos, 0);
    }

    /** Blocks dug away so far. */
    int broken() {
        return broken;
    }

    /** Whether digging gets nowhere, wherever it is tried. */
    boolean useless() {
        return failures >= MAX_FAILURES;
    }
}
