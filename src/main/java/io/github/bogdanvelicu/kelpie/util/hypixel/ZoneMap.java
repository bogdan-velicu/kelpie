package io.github.bogdanvelicu.kelpie.util.hypixel;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.util.path.BlockSnapshot;
import io.github.bogdanvelicu.kelpie.util.path.BlockClass;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Where an island's zones are (the sidebar's "⏣ Upper Mines"), learned from the sidebar itself. The server decides
 * the zone from region boxes the client never sees; all it gets is the zone at the player's own position. So every
 * place the player stands is written down (in {@value #CELL}-block cells), and a block nobody stood near gets the zone
 * of the nearest known cell <em>along open space</em>: a vein behind a wall is far from the cave on the other side
 * however close it is in a straight line (an Upper Mines commission mined in the Abandoned
 * Quarry under it, 27 blocks from the Upper Mines point).
 *
 * <p>The map ships seeded (a resource, from recorded play) and keeps learning: what the player learns is saved to
 * {@code Kelpie/zones/<island>.zones} and read over the seed.
 */
public final class ZoneMap {
    /** Cell size in blocks. */
    public static final int CELL = 2;
    /** Cells (6-neighbour steps through open space) searched for a known one before the zone counts as unknown. */
    static final int MAX_STEPS = 24;
    /** Cells looked at in one search at most. */
    static final int MAX_VISITED = 6000;
    /**
     * Ticks a position waits before it is written down under the zone shown when it was reached. The sidebar shows a
     * new zone some time after the player walked (or teleported) into it; positions reached shortly before the zone
     * changes are dropped, not written under the old one.
     */
    static final int HOLD_TICKS = 40;
    /** Results are kept until this many ticks after the map last changed. */
    static final int CACHE_TICKS = 20;

    private static final Map<String, ZoneMap> MAPS = new HashMap<>();

    private final String island;
    private final List<String> names = new ArrayList<>();
    private final Map<String, Integer> ids = new HashMap<>();
    private final Long2ByteOpenHashMap cells = new Long2ByteOpenHashMap();
    /** Cells learned in this game (saved to the player's file); the seed is not saved again. */
    private final Long2ByteOpenHashMap learned = new Long2ByteOpenHashMap();
    private final Long2IntOpenHashMap cache = new Long2IntOpenHashMap();
    private boolean dirty;
    private int changedAt = Integer.MIN_VALUE / 2;
    private int cachedAt;

    /** Positions waiting out {@link #HOLD_TICKS}: cell, zone id, tick. */
    private final ArrayDeque<long[]> pending = new ArrayDeque<>();
    private int pendingZone = -1;
    private long lastCell = Long.MIN_VALUE;
    private int lastObserved = Integer.MIN_VALUE / 2;

    ZoneMap(String island) {
        this.island = island;
        cells.defaultReturnValue((byte) -1);
        learned.defaultReturnValue((byte) -1);
        cache.defaultReturnValue(Integer.MIN_VALUE);
    }

    /** What a lookup found: the zone, and how many cells away the nearest known cell was (0: known here). */
    public record Found(String zone, int steps) { }

    // --- the map ----------------------------------------------------------------------------------------------------

    static long key(int cx, int cy, int cz) {
        return BlockPos.asLong(cx, cy, cz);
    }

    static long cellOf(int x, int y, int z) {
        return key(Math.floorDiv(x, CELL), Math.floorDiv(y, CELL), Math.floorDiv(z, CELL));
    }

    int id(String zone) {
        Integer i = ids.get(zone);
        if (i == null) {
            if (names.size() >= 127) {
                return -1;
            }
            i = names.size();
            names.add(zone);
            ids.put(zone, i);
        }
        return i;
    }

    /** Writes {@code zone} at block x, y, z (a known position). */
    void put(int x, int y, int z, String zone, int tick) {
        put(cellOf(x, y, z), id(zone), tick, true);
    }

    private void put(long cell, int id, int tick, boolean learnt) {
        if (id < 0) {
            return;
        }
        byte old = cells.put(cell, (byte) id);
        if (learnt) {
            learned.put(cell, (byte) id);
        }
        if (old != id) {
            changedAt = tick;
            dirty |= learnt;
        }
    }

    /** The name of zone index {@code id}. */
    String name(int id) {
        return names.get(id);
    }

    /** Number of known cells. */
    public int size() {
        return cells.size();
    }

    /** The zone known at block x, y, z itself, or null. */
    public String knownAt(int x, int y, int z) {
        byte b = cells.get(cellOf(x, y, z));
        return b < 0 ? null : names.get(b);
    }

    /**
     * The zone of block x, y, z: the nearest known cell, counting steps through cells with open space (the start cell
     * always counts, so a block in a wall finds the cave it faces). Null when none is within {@link #MAX_STEPS}.
     */
    public synchronized Found zoneAt(BlockSnapshot.Lookup w, int x, int y, int z, int tick) {
        long start = cellOf(x, y, z);
        if (tick - cachedAt > 0 && changedAt >= cachedAt) {
            cache.clear(); // the map changed since the cache was filled
        }
        if (cache.isEmpty()) {
            cachedAt = tick + CACHE_TICKS;
        }
        int c = cache.get(start);
        if (c == Integer.MIN_VALUE) {
            c = search(w, start);
            cache.put(start, c);
        }
        return c < 0 ? null : new Found(names.get(c & 0xff), c >>> 8);
    }

    /** Breadth-first through open cells: {@code steps << 8 | zone} of the nearest known cell, or -1. */
    private int search(BlockSnapshot.Lookup w, long start) {
        byte here = cells.get(start);
        if (here >= 0) {
            return here;
        }
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        LongOpenHashSet seen = new LongOpenHashSet();
        queue.enqueue(start);
        seen.add(start);
        int steps = 0;
        while (!queue.isEmpty() && steps < MAX_STEPS && seen.size() < MAX_VISITED) {
            steps++;
            for (int n = queue.size(); n > 0; n--) {
                long cur = queue.dequeueLong();
                int cx = BlockPos.getX(cur), cy = BlockPos.getY(cur), cz = BlockPos.getZ(cur);
                for (int d = 0; d < 6; d++) {
                    int nx = cx + (d == 0 ? 1 : d == 1 ? -1 : 0);
                    int ny = cy + (d == 2 ? 1 : d == 3 ? -1 : 0);
                    int nz = cz + (d == 4 ? 1 : d == 5 ? -1 : 0);
                    long next = key(nx, ny, nz);
                    if (!seen.add(next)) {
                        continue;
                    }
                    if (!open(w, nx, ny, nz)) {
                        continue;
                    }
                    byte z = cells.get(next);
                    if (z >= 0) {
                        return steps << 8 | z;
                    }
                    queue.enqueue(next);
                }
            }
        }
        return -1;
    }

    /** Whether the cell at nx, ny, nz has open space: some passable block in it (unloaded counts as solid). */
    private static boolean open(BlockSnapshot.Lookup w, int nx, int ny, int nz) {
        for (int dx = 0; dx < CELL; dx++) {
            for (int dy = 0; dy < CELL; dy++) {
                for (int dz = 0; dz < CELL; dz++) {
                    BlockState s = w.at(nx * CELL + dx, ny * CELL + dy, nz * CELL + dz);
                    if (s != null && (BlockClass.of(s) & BlockClass.PASSABLE) != 0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // --- learning ---------------------------------------------------------------------------------------------------

    /**
     * One tick of learning: the player at block x, y, z with {@code zone} on the sidebar (null or blank: nothing is
     * learned). A position is written once {@link #HOLD_TICKS} passed without the zone changing.
     */
    synchronized void observe(int x, int y, int z, String zone, int tick) {
        int id = zone == null || zone.isBlank() ? -1 : id(zone.trim());
        if (tick - lastObserved > 1) {
            pending.clear(); // not watched in between (another island, a loading screen): start afresh
            pendingZone = -1;
        }
        lastObserved = tick;
        if (id != pendingZone) {
            pending.clear(); // reached under the old zone shortly before it changed: maybe already in the new one
            pendingZone = id;
            lastCell = Long.MIN_VALUE;
        }
        if (id >= 0) {
            long cell = cellOf(x, y, z);
            if (cell != lastCell) {
                lastCell = cell;
                pending.addLast(new long[] {cell, id, tick});
            }
        }
        while (!pending.isEmpty() && tick - pending.peekFirst()[2] >= HOLD_TICKS) {
            long[] e = pending.pollFirst();
            put(e[0], (int) e[1], tick, true);
        }
    }

    // --- files ------------------------------------------------------------------------------------------------------

    /**
     * Reads a map: a {@code zones} line of names separated by {@code |}, then one {@code cx cy cz zone-index} line per
     * cell. Lines starting with # are comments.
     */
    void read(Reader in, boolean learnt) throws IOException {
        BufferedReader r = new BufferedReader(in);
        List<Integer> map = new ArrayList<>();
        for (String line; (line = r.readLine()) != null; ) {
            line = line.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("zones ")) {
                map.clear();
                for (String n : line.substring(6).split("\\|")) {
                    map.add(id(n.strip()));
                }
                continue;
            }
            String[] p = line.split(" ");
            if (p.length != 4) {
                continue;
            }
            int z = Integer.parseInt(p[3]);
            if (z >= 0 && z < map.size()) {
                put(key(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])), map.get(z), 0, learnt);
            }
        }
        dirty = false;
    }

    /** Writes the given cells in the {@link #read} format. */
    void write(Writer out, Long2ByteOpenHashMap which) throws IOException {
        out.write("# Kelpie zone map of " + island + ": " + CELL + "-block cells (cx cy cz zone), learned from the sidebar\n");
        out.write("zones " + String.join("|", names) + "\n");
        long[] keys = which.keySet().toLongArray();
        java.util.Arrays.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (long k : keys) {
            sb.setLength(0);
            sb.append(BlockPos.getX(k)).append(' ').append(BlockPos.getY(k)).append(' ').append(BlockPos.getZ(k))
                    .append(' ').append(which.get(k)).append('\n');
            out.write(sb.toString());
        }
    }

    /** All known cells (for writing the shipped seed). */
    Long2ByteOpenHashMap cells() {
        return cells;
    }

    static String slug(String island) {
        return island.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
    }

    private static Path userFile(String island) {
        return Kelpie.DIR.resolve("zones").resolve(slug(island) + ".zones");
    }

    private static ZoneMap load(String island) {
        ZoneMap m = new ZoneMap(island);
        String res = "/assets/kelpie/zones/" + slug(island) + ".zones";
        try (InputStream in = ZoneMap.class.getResourceAsStream(res)) {
            if (in != null) {
                m.read(new InputStreamReader(in, StandardCharsets.UTF_8), false);
            }
        } catch (IOException | RuntimeException e) {
            Kelpie.LOGGER.warn("Zone map seed {} unreadable: {}", res, e.toString());
        }
        Path file = userFile(island);
        if (Files.isRegularFile(file)) {
            try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                m.read(in, true);
            } catch (IOException | RuntimeException e) {
                Kelpie.LOGGER.warn("Zone map {} unreadable: {}", file, e.toString());
            }
        }
        return m;
    }

    private void save() {
        if (!dirty) {
            return;
        }
        Path file = userFile(island);
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            try (Writer out = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                write(out, learned);
            }
            Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            dirty = false;
        } catch (IOException e) {
            Kelpie.LOGGER.warn("Zone map {} not saved: {}", file, e.toString());
        }
    }

    // --- in game ----------------------------------------------------------------------------------------------------

    /** Islands whose zones are learned. */
    static final List<String> ISLANDS = List.of("Dwarven Mines");
    private static int ticks;

    /** The map of {@code island} (loaded on first use). */
    public static synchronized ZoneMap of(String island) {
        return MAPS.computeIfAbsent(island, ZoneMap::load);
    }

    /**
     * The zone of block {@code pos} on {@code island} in the loaded world, or null when unknown (nothing known within
     * {@link #MAX_STEPS} cells of open space, or the chunks are not loaded). Client thread.
     */
    public static Found zoneAt(String island, BlockPos pos) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return null;
        }
        return of(island).zoneAt((x, y, z) -> level.hasChunk(x >> 4, z >> 4)
                ? level.getBlockState(new BlockPos(x, y, z)) : null, pos.getX(), pos.getY(), pos.getZ(), ticks);
    }

    /** Learns every tick on the islands in {@link #ISLANDS}; saves once a minute and on leaving. */
    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            ticks++;
            LocalPlayer p = mc.player;
            if (p == null || mc.level == null) {
                return;
            }
            String area = HypixelUtil.area();
            if (area == null || !ISLANDS.contains(area) || HypixelUtil.simulating()) {
                return;
            }
            BlockPos b = p.blockPosition();
            of(area).observe(b.getX(), b.getY(), b.getZ(), HypixelUtil.subArea(), ticks);
            if (ticks % 1200 == 0) {
                saveAll();
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> saveAll());
        net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) ->
                dispatcher.register(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal(Kelpie.COMMAND)
                        .then(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("zone").executes(c -> {
                            report();
                            return 1;
                        }))));
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> saveAll());
    }

    /** {@code /kelpie zone}: the sidebar's zone, and the map's here and at the block looked at. */
    private static void report() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        String area = HypixelUtil.area();
        if (p == null || area == null || !ISLANDS.contains(area)) {
            say(p, "§7Zones are mapped in: " + String.join(", ", ISLANDS));
            return;
        }
        ZoneMap m = of(area);
        say(p, "§d[Kelpie] §fsidebar: §b" + HypixelUtil.subArea() + "§f, map here: §b" + describe(zoneAt(area,
                p.blockPosition())) + "§7 (" + m.size() + " cells known)");
        if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit
                && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
            BlockPos b = hit.getBlockPos();
            say(p, "§fblock " + b.toShortString() + ": §b" + describe(zoneAt(area, b)));
        }
    }

    private static String describe(Found f) {
        return f == null ? "unknown" : f.zone() + (f.steps() == 0 ? " (stood here)" : " (" + f.steps() * CELL
                + " blocks from a known spot)");
    }

    private static void say(LocalPlayer p, String s) {
        if (p != null) {
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal(s));
        }
    }

    private static synchronized void saveAll() {
        for (ZoneMap m : MAPS.values()) {
            m.pending.clear();
            m.pendingZone = -1;
            m.save();
        }
    }
}
