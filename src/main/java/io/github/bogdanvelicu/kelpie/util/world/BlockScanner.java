package io.github.bogdanvelicu.kelpie.util.world;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Incremental, chunk-section-cached block search ("where are the diamond ores / berberis / chests within
 * 48 blocks?"). A module {@link #register registers} a scan once (e.g. in {@code onEnable}), then reads
 * {@link Scan#within(double)} every tick for free; {@link Scan#close()} it in {@code onDisable}.
 *
 * <pre>{@code
 * private BlockScanner.Scan ores;
 * protected void onEnable() { ores = BlockScanner.register(this, Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE); }
 * // closed automatically when the module is disabled (or call ores.close())
 * public void onTick() {
 *     for (BlockPos p : ores.within(32)) Render3D.blockBox(p, 0xFF55FFFF, 0, true);
 * }
 * }</pre>
 *
 * <h2>How it stays cheap and correct</h2>
 * Each scan caches matches per 16³ chunk section. Every client tick the scanner fills up to
 * {@link #SECTIONS_PER_TICK} uncached sections, nearest-first around the player, within the largest
 * radius that scan was asked for recently; sections whose palette cannot contain a match
 * ({@code maybeHas}) are skipped without reading blocks. Block updates (packets and local predictions,
 * hooked at {@code LevelChunk.setBlockState}) patch the cache exactly; chunk loads/unloads invalidate the
 * column; a world change drops everything. So results may be incomplete for a few ticks after a scan
 * starts or the player moves fast ({@link Scan#isComplete} tells), but are never stale.
 *
 * <p>Client thread only. The matcher must be a pure function of the {@link BlockState}.
 */
public final class BlockScanner {
    /** Section scan budget per tick, shared by all scans. */
    public static final int SECTIONS_PER_TICK = 48;
    /** Ticks a requested radius stays "wanted" after the last read. */
    private static final int RADIUS_MEMORY_TICKS = 100;

    private static final List<Scan> SCANS = new ArrayList<>();

    private BlockScanner() {
    }

    /**
     * Start a scan for states matching {@code matcher}, owned by {@code owner} (normally the module). The
     * scan is closed automatically when the owner module is disabled.
     */
    public static Scan register(Object owner, Predicate<BlockState> matcher) {
        Scan s = new Scan(owner, matcher);
        SCANS.add(s);
        return s;
    }

    /** Start a scan for any state of the given blocks. */
    public static Scan register(Object owner, Block... blocks) {
        Set<Block> set = Set.of(blocks);
        return register(owner, st -> set.contains(st.getBlock()));
    }

    /** Close every scan of {@code owner}. */
    public static void closeAll(Object owner) {
        for (Scan s : new ArrayList<>(SCANS)) {
            if (s.owner == owner) {
                s.close();
            }
        }
    }

    /**
     * One-off synchronous search (no caching) of every block within {@code radius} of the player. Fine for
     * small radii (&le; 16) or rare calls; prefer {@link #register} for anything polled.
     */
    public static List<BlockPos> findNow(Predicate<BlockState> matcher, int radius) {
        Minecraft mc = Minecraft.getInstance();
        List<BlockPos> out = new ArrayList<>();
        if (mc.player == null || mc.level == null) {
            return out;
        }
        BlockPos c = mc.player.blockPosition();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        double r2 = (double) radius * radius;
        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    if (x * x + y * y + z * z > r2) {
                        continue;
                    }
                    m.set(c.getX() + x, c.getY() + y, c.getZ() + z);
                    if (matcher.test(mc.level.getBlockState(m))) {
                        out.add(m.immutable());
                    }
                }
            }
        }
        return out;
    }

    /** A registered, incrementally maintained block search. */
    public static final class Scan {
        private final Object owner;
        private final Predicate<BlockState> matcher;
        /** section key -> matching block positions (as longs); presence = section scanned. */
        private final Long2ObjectOpenHashMap<LongOpenHashSet> sections = new Long2ObjectOpenHashMap<>();
        private double wantedRadius;
        private int radiusAge;
        /** Scanned around this point instead of the player while set ({@link #focus}). */
        private BlockPos focus;
        private boolean closed;
        private boolean complete;

        private Scan(Object owner, Predicate<BlockState> matcher) {
            this.owner = owner;
            this.matcher = matcher;
        }

        /** Matches within {@code radius} blocks of the player's eyes, nearest first. */
        public List<BlockPos> within(double radius) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null) {
                return List.of();
            }
            return within(mc.player.getEyePosition(), radius);
        }

        /** Matches within {@code radius} blocks of {@code center}, nearest first. */
        public List<BlockPos> within(Vec3 center, double radius) {
            want(radius);
            List<BlockPos> out = new ArrayList<>();
            double r2 = radius * radius;
            for (Long2ObjectMap.Entry<LongOpenHashSet> e : sections.long2ObjectEntrySet()) {
                LongIterator it = e.getValue().iterator();
                while (it.hasNext()) {
                    long packed = it.nextLong();
                    double dx = BlockPos.getX(packed) + 0.5 - center.x;
                    double dy = BlockPos.getY(packed) + 0.5 - center.y;
                    double dz = BlockPos.getZ(packed) + 0.5 - center.z;
                    if (dx * dx + dy * dy + dz * dz <= r2) {
                        out.add(BlockPos.of(packed));
                    }
                }
            }
            out.sort(Comparator.comparingDouble(p -> p.distToCenterSqr(center)));
            return out;
        }

        /** The nearest match within {@code radius}, if any. */
        public Optional<BlockPos> nearest(double radius) {
            List<BlockPos> all = within(radius);
            return all.isEmpty() ? Optional.empty() : Optional.of(all.get(0));
        }

        /** Keep scanning out to {@code radius} even before the first {@link #within} call. */
        public Scan want(double radius) {
            // Grow immediately; shrink only after the larger radius went unused for a while.
            if (radius >= wantedRadius || radiusAge > RADIUS_MEMORY_TICKS) {
                wantedRadius = radius;
                radiusAge = 0;
            }
            return this;
        }

        /**
         * Scan around {@code center} instead of the player (null: back to the player), e.g. a destination still far
         * away. {@link #within(Vec3, double)} then reads around it; only loaded chunks are scanned.
         */
        public Scan focus(BlockPos center) {
            focus = center == null ? null : center.immutable();
            return this;
        }

        /** True once every loaded section within the wanted radius has been scanned. */
        public boolean isComplete() {
            return complete;
        }

        /** Number of matches currently cached (any distance). */
        public int cachedCount() {
            int n = 0;
            for (LongOpenHashSet s : sections.values()) {
                n += s.size();
            }
            return n;
        }

        /** Stop scanning and free the cache. */
        public void close() {
            closed = true;
            sections.clear();
            SCANS.remove(this);
        }

        public boolean isClosed() {
            return closed;
        }

        void invalidateColumn(int cx, int cz) {
            sections.long2ObjectEntrySet().removeIf(e ->
                    SectionPos.x(e.getLongKey()) == cx && SectionPos.z(e.getLongKey()) == cz);
            complete = false;
        }

        void blockChanged(BlockPos pos, BlockState now) {
            long key = SectionPos.asLong(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
            LongOpenHashSet set = sections.get(key);
            if (set == null) {
                return; // not scanned yet; the scan will see the new state when it gets there
            }
            if (matcher.test(now)) {
                set.add(pos.asLong());
            } else {
                set.remove(pos.asLong());
            }
        }

        /** Scan up to {@code budget} uncached sections nearest the player; returns sections used. */
        int step(ClientLevel level, BlockPos center, int budget) {
            radiusAge++;
            if (wantedRadius <= 0) {
                complete = true;
                return 0;
            }
            int sr = (int) Math.ceil(wantedRadius / 16.0) + 1;
            int ccx = center.getX() >> 4;
            int ccy = center.getY() >> 4;
            int ccz = center.getZ() >> 4;
            int minSy = level.getMinSectionY();
            int maxSy = level.getMaxSectionY();
            List<long[]> todo = new ArrayList<>();
            for (int dx = -sr; dx <= sr; dx++) {
                for (int dz = -sr; dz <= sr; dz++) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(ccx + dx, ccz + dz);
                    if (chunk == null) {
                        continue;
                    }
                    for (int dy = -sr; dy <= sr; dy++) {
                        int sy = ccy + dy;
                        if (sy < minSy || sy > maxSy) {
                            continue;
                        }
                        long key = SectionPos.asLong(ccx + dx, sy, ccz + dz);
                        if (!sections.containsKey(key)) {
                            todo.add(new long[] {key, (long) dx * dx + (long) dy * dy + (long) dz * dz});
                        }
                    }
                }
            }
            todo.sort(Comparator.comparingLong(a -> a[1]));
            int used = 0;
            for (long[] t : todo) {
                if (used >= budget) {
                    break;
                }
                scanSection(level, t[0]);
                used++;
            }
            complete = used >= todo.size();
            // Forget far-away sections so the cache stays bounded.
            if ((radiusAge & 63) == 0) {
                int keep = sr + 2;
                sections.long2ObjectEntrySet().removeIf(e ->
                        Math.abs(SectionPos.x(e.getLongKey()) - ccx) > keep
                                || Math.abs(SectionPos.z(e.getLongKey()) - ccz) > keep
                                || Math.abs(SectionPos.y(e.getLongKey()) - ccy) > keep);
            }
            return used;
        }

        private void scanSection(ClientLevel level, long key) {
            int sx = SectionPos.x(key);
            int sy = SectionPos.y(key);
            int sz = SectionPos.z(key);
            LongOpenHashSet found = new LongOpenHashSet();
            LevelChunk chunk = level.getChunkSource().getChunkNow(sx, sz);
            int idx = sy - level.getMinSectionY();
            if (chunk != null && idx >= 0 && idx < chunk.getSections().length) {
                LevelChunkSection section = chunk.getSections()[idx];
                if (section != null && !section.hasOnlyAir() && section.maybeHas(matcher)) {
                    PalettedContainer<BlockState> states = section.getStates();
                    int bx = sx << 4;
                    int by = sy << 4;
                    int bz = sz << 4;
                    for (int y = 0; y < 16; y++) {
                        for (int z = 0; z < 16; z++) {
                            for (int x = 0; x < 16; x++) {
                                if (matcher.test(states.get(x, y, z))) {
                                    found.add(BlockPos.asLong(bx + x, by + y, bz + z));
                                }
                            }
                        }
                    }
                }
            }
            sections.put(key, found);
        }
    }

    // --- framework lifecycle (not for modules) ---------------------------------------------------

    /** Per-tick driver, called from {@code Actuation}. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (SCANS.isEmpty() || mc.player == null || mc.level == null) {
            return;
        }
        int budget = SECTIONS_PER_TICK;
        BlockPos center = mc.player.blockPosition();
        // Share the budget fairly: each scan gets at least a slice, leftovers roll forward.
        int perScan = Math.max(4, budget / SCANS.size());
        for (Scan s : new ArrayList<>(SCANS)) {
            if (budget <= 0) {
                break;
            }
            budget -= s.step(mc.level, s.focus != null ? s.focus : center, Math.min(perScan, budget));
        }
    }

    /** From {@code LevelChunkMixin}: a client block changed. */
    public static void onBlockChanged(BlockPos pos, BlockState old, BlockState now) {
        for (Scan s : SCANS) {
            s.blockChanged(pos, now);
        }
    }

    /** A chunk column was (re)loaded or unloaded. */
    public static void onChunkChanged(int cx, int cz) {
        for (Scan s : SCANS) {
            s.invalidateColumn(cx, cz);
        }
    }

    /** Drop every cache (world change). Scans stay registered and refill. */
    public static void reset() {
        for (Scan s : SCANS) {
            s.sections.clear();
            s.complete = false;
        }
    }

    /** Number of registered scans (tests / debug). */
    public static int activeScans() {
        return SCANS.size();
    }
}
