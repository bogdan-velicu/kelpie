package io.github.bogdanvelicu.kelpie.util.path;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;

/**
 * An immutable, thread-safe copy of the block states in a box of the client world, so the A* search can
 * run off the client thread without touching live chunks. Captured on the client thread by copying each
 * chunk section's {@link PalettedContainer} (cheap: palette + packed longs) for the chunk columns and the
 * section rows the search may visit. All-air sections are not copied.
 *
 * <p>{@link #get} returns {@code null} for positions outside the box or in unloaded chunks (treated as
 * impassable), above and below the captured rows too, and air above the world.
 */
public final class BlockSnapshot {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    private final Long2ObjectOpenHashMap<PalettedContainer<BlockState>[]> columns = new Long2ObjectOpenHashMap<>();
    private final int minX;
    private final int maxX;
    private final int minZ;
    private final int maxZ;
    private final int minSection;
    private final int maxSection;
    private final int worldMinSection;
    private final int worldMaxSection;
    private int sectionsCopied;
    /** A made-up world instead of copied chunks (fast tests); null for a real capture. */
    private Lookup lookup;

    /** Block states by position, for a snapshot of a made-up world. */
    @FunctionalInterface
    public interface Lookup {
        BlockState at(int x, int y, int z);
    }

    private BlockSnapshot(int minX, int maxX, int minZ, int maxZ, int minSection, int maxSection, int worldMinSection, int worldMaxSection) {
        this.minX = minX;
        this.maxX = maxX;
        this.minZ = minZ;
        this.maxZ = maxZ;
        this.minSection = minSection;
        this.maxSection = maxSection;
        this.worldMinSection = worldMinSection;
        this.worldMaxSection = worldMaxSection;
    }

    /**
     * Copy the box {@code [minX..maxX] x [minY..maxY] x [minZ..maxZ]} (block coordinates, inclusive).
     * Client thread only.
     */
    /** Whether a chunk of its box is loaded now that was not when it was taken. */
    boolean lacksLoaded(ClientLevel level) {
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                if (!columns.containsKey(key(cx, cz)) && level.getChunkSource().getChunkNow(cx, cz) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Takes the chunks it lacks from an {@code older} snapshot of the same box. */
    void fillFrom(BlockSnapshot older) {
        older.columns.forEach(columns::putIfAbsent);
    }

    public static BlockSnapshot capture(ClientLevel level, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return capture(level, minX, minY, minZ, maxX, maxY, maxZ, null);
    }

    /**
     * Same; with {@code memory}, the chunks are those it has seen, loaded or not, and the rows
     * reach over the world's whole height (the memory holds whole chunks).
     */
    public static BlockSnapshot capture(ClientLevel level, int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                                        TerrainMemory memory) {
        int worldMinSection = level.getMinSectionY();
        int worldMaxSection = level.getMaxSectionY();
        if (memory != null) {
            BlockSnapshot snap = new BlockSnapshot(minX, maxX, minZ, maxZ, worldMinSection, worldMaxSection, worldMinSection, worldMaxSection);
            for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
                for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                    PalettedContainer<BlockState>[] sections = memory.sections(cx, cz);
                    if (sections != null) {
                        snap.columns.put(key(cx, cz), sections);
                    }
                }
            }
            return snap;
        }
        int minS = Math.max(worldMinSection, minY >> 4);
        int maxS = Math.min(worldMaxSection, maxY >> 4);
        BlockSnapshot snap = new BlockSnapshot(minX, maxX, minZ, maxZ, minS, maxS, worldMinSection, worldMaxSection);
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                LevelChunkSection[] sections = chunk.getSections();
                @SuppressWarnings("unchecked") // generic array creation; filled with BlockState containers only
                PalettedContainer<BlockState>[] copy = (PalettedContainer<BlockState>[]) new PalettedContainer<?>[maxS - minS + 1];
                for (int s = minS; s <= maxS; s++) {
                    int idx = s - worldMinSection;
                    if (idx < 0 || idx >= sections.length) {
                        continue;
                    }
                    LevelChunkSection section = sections[idx];
                    if (section == null || section.hasOnlyAir()) {
                        continue;
                    }
                    copy[s - minS] = section.getStates().copy();
                    snap.sectionsCopied++;
                }
                snap.columns.put(key(cx, cz), copy);
            }
        }
        return snap;
    }

    /**
     * A snapshot of a made-up world over the box (block coordinates, inclusive), for fast tests: {@code lookup} gives
     * each state; below {@code minY} and above {@code maxY} is unknown, as for a capture.
     */
    public static BlockSnapshot of(Lookup lookup, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        BlockSnapshot snap = new BlockSnapshot(minX, maxX, minZ, maxZ, minY >> 4, maxY >> 4, minY >> 4, Integer.MAX_VALUE);
        snap.lookup = lookup;
        return snap;
    }

    /** The state at a position, {@code null} if outside the snapshot or in an unloaded chunk. */
    public BlockState get(int x, int y, int z) {
        if (x < minX || x > maxX || z < minZ || z > maxZ) {
            return null;
        }
        if (lookup != null) {
            int s = y >> 4;
            return s < minSection || s > maxSection ? null : lookup.at(x, y, z);
        }
        int s = y >> 4;
        if (s < minSection) {
            return null; // below the captured rows (or the world): unknown, treated as impassable
        }
        PalettedContainer<BlockState>[] column = columns.get(key(x >> 4, z >> 4));
        if (column == null) {
            return null;
        }
        if (s > maxSection) {
            // Air there let climbs be planned through the top of the copy, into the rock that goes on above it.
            return s > worldMaxSection ? AIR : null;
        }
        PalettedContainer<BlockState> section = column[s - minSection];
        return section == null ? AIR : section.get(x & 15, y & 15, z & 15);
    }

    /** True when {@code y} lies in the captured section rows (below them is unknown). */
    public boolean coversY(int y) {
        return (y >> 4) >= minSection;
    }

    public int sectionsCopied() {
        return sectionsCopied;
    }

    static long key(int cx, int cz) {
        return ((long) cx & 0xFFFFFFFFL) | (((long) cz & 0xFFFFFFFFL) << 32);
    }
}
