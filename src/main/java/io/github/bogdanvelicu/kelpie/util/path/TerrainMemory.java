package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.world.SentChunks;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The chunks one long walk has seen ({@link FarWalk}). The client drops chunks behind the player; a search that forgot
 * them too would walk into the same dead end again. Set as {@link PathSettings#memory}, it lets every snapshot of the
 * walk use what was seen before, and tells which places border on chunks nobody has seen yet ({@link #open}).
 *
 * <p>Filled on the client thread a little every tick ({@link #gather}), read by the search threads.
 */
public final class TerrainMemory {
    /** A copied chunk is copied again after this long (ms). */
    static final long FRESH_MS = 15_000;
    /** The most sections copied in one tick, give or take one chunk. */
    static final int SECTIONS_PER_TICK = 1024;
    /** Ticks between two looks for chunks to copy. */
    private static final int SCAN_TICKS = 4;
    /** The time of a copy that must be made again before the next search. */
    private static final long STALE = Long.MIN_VALUE;

    /** A chunk's sections from the bottom of the world up; all-air ones are null. */
    private record Column(PalettedContainer<BlockState>[] sections, long at, int arrival) {
    }

    private final Map<Long, Column> seen = new ConcurrentHashMap<>();
    /** Chunks that did not come although the player stood next to them. */
    private final Set<Long> givenUp = ConcurrentHashMap.newKeySet();
    /** Chunks to copy; the first {@link #unseenQueued} are not seen yet or out of date. Client thread. */
    private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
    private int unseenQueued;
    private int untilScan;
    /** Sections copied so far (tests). */
    long copied;

    /** Whether the block column (x, z) is at the edge of what has been seen. */
    interface Edge {
        boolean open(int x, int z);
    }

    /** The loaded chunks, as the game has them. */
    interface Chunks {
        boolean loaded(int cx, int cz);

        /** Another number each time the server sends the chunk. */
        int arrival(int cx, int cz);

        /** The live sections of a loaded chunk from the bottom of the world up; all-air ones are null. */
        PalettedContainer<BlockState>[] sections(int cx, int cz);
    }

    static Chunks of(ClientLevel level) {
        return new Chunks() {
            @Override
            public boolean loaded(int cx, int cz) {
                return SentChunks.isLoaded(level, cx, cz);
            }

            @Override
            public int arrival(int cx, int cz) {
                return SentChunks.arrival(cx, cz);
            }

            @Override
            @SuppressWarnings("unchecked") // generic array creation; filled with BlockState containers only
            public PalettedContainer<BlockState>[] sections(int cx, int cz) {
                LevelChunkSection[] from = level.getChunkSource().getChunkNow(cx, cz).getSections();
                PalettedContainer<BlockState>[] out = (PalettedContainer<BlockState>[]) new PalettedContainer<?>[from.length];
                for (int i = 0; i < from.length; i++) {
                    out[i] = from[i] == null || from[i].hasOnlyAir() ? null : from[i].getStates();
                }
                return out;
            }
        };
    }

    /**
     * Copies some of the loaded chunks within {@code radius} chunks of (pcx, pcz) that lie in the box (block coordinates,
     * inclusive): those not seen yet first, then those copied a while ago, each from the nearest on. At most about
     * {@value #SECTIONS_PER_TICK} sections, so that a tick with a high render distance does not stutter: call it every
     * tick. True once every such chunk has been seen. Client thread.
     */
    boolean gather(Chunks chunks, int pcx, int pcz, int radius, int minX, int maxX, int minZ, int maxZ) {
        if (queue.isEmpty() && --untilScan < 0) {
            untilScan = SCAN_TICKS;
            scan(chunks, pcx, pcz, radius, minX >> 4, maxX >> 4, minZ >> 4, maxZ >> 4);
        }
        for (int left = SECTIONS_PER_TICK; left > 0 && !queue.isEmpty(); left--) {
            long key = queue.dequeueLong();
            unseenQueued--;
            int cx = (int) key;
            int cz = (int) (key >> 32);
            if (!chunks.loaded(cx, cz)) {
                continue;
            }
            PalettedContainer<BlockState>[] copy = chunks.sections(cx, cz).clone();
            for (int i = 0; i < copy.length; i++) {
                if (copy[i] != null) {
                    copy[i] = copy[i].copy();
                    copied++;
                    left--;
                }
            }
            seen.put(key, new Column(copy, Clock.now(), chunks.arrival(cx, cz)));
        }
        return unseenQueued <= 0;
    }

    /** Fills the queue, ring by ring around the player. */
    private void scan(Chunks chunks, int pcx, int pcz, int radius, int minCx, int maxCx, int minCz, int maxCz) {
        long now = Clock.now();
        LongArrayList old = new LongArrayList();
        for (int r = 0; r <= radius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz += Math.abs(dx) == r || r == 0 ? 1 : 2 * r) {
                    int cx = pcx + dx;
                    int cz = pcz + dz;
                    if (cx < minCx || cx > maxCx || cz < minCz || cz > maxCz) {
                        continue;
                    }
                    long key = BlockSnapshot.key(cx, cz);
                    Column known = seen.get(key);
                    if (!chunks.loaded(cx, cz)) {
                        continue;
                    }
                    boolean outdated = known == null || known.at() == STALE || known.arrival() != chunks.arrival(cx, cz);
                    if (!outdated && now - known.at() < FRESH_MS) {
                        continue;
                    }
                    if (outdated) {
                        queue.enqueue(key);
                    } else {
                        old.add(key);
                    }
                }
            }
        }
        unseenQueued = queue.size();
        old.forEach(queue::enqueue);
    }

    /** The next {@link #gather} looks for new chunks at once. */
    void lookNow() {
        untilScan = 0;
    }

    /** Sections of a chunk as last seen, null if never. */
    PalettedContainer<BlockState>[] sections(int cx, int cz) {
        Column known = seen.get(BlockSnapshot.key(cx, cz));
        return known == null ? null : known.sections();
    }

    /** Everything is copied again before the next search (the walk got stuck: something may have changed). */
    void refresh() {
        seen.replaceAll((k, c) -> new Column(c.sections(), STALE, c.arrival()));
        queue.clear();
        lookNow();
    }

    /** Marks a chunk as seen without its blocks (made-up worlds). */
    @SuppressWarnings("unchecked")
    void learn(int cx, int cz) {
        seen.put(BlockSnapshot.key(cx, cz), new Column((PalettedContainer<BlockState>[]) new PalettedContainer<?>[0], 0, 0));
    }

    boolean knows(int cx, int cz) {
        return seen.containsKey(BlockSnapshot.key(cx, cz));
    }

    /** Whether the block column (x, z) borders on a chunk that has not been seen and may still come. */
    boolean open(int x, int z) {
        return unseen(x + 1, z) || unseen(x - 1, z) || unseen(x, z + 1) || unseen(x, z - 1);
    }

    /** {@link #open} as it is now, for a search that takes its blocks now: later chunks are no part of it. Client thread. */
    Edge edge() {
        LongOpenHashSet had = new LongOpenHashSet(seen.keySet());
        had.addAll(givenUp);
        return (x, z) -> !had.contains(BlockSnapshot.key(x + 1 >> 4, z >> 4)) || !had.contains(BlockSnapshot.key(x - 1 >> 4, z >> 4))
                || !had.contains(BlockSnapshot.key(x >> 4, z + 1 >> 4)) || !had.contains(BlockSnapshot.key(x >> 4, z - 1 >> 4));
    }

    private boolean unseen(int x, int z) {
        long key = BlockSnapshot.key(x >> 4, z >> 4);
        return !seen.containsKey(key) && !givenUp.contains(key);
    }

    /** The unseen chunks next to (x, z) never came: nothing to walk to there. */
    void giveUpAround(int x, int z) {
        int[][] next = {{x + 1, z}, {x - 1, z}, {x, z + 1}, {x, z - 1}};
        for (int[] n : next) {
            if (unseen(n[0], n[1])) {
                givenUp.add(BlockSnapshot.key(n[0] >> 4, n[1] >> 4));
            }
        }
    }
}
