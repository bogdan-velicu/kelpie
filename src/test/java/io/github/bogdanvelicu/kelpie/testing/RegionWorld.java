package io.github.bogdanvelicu.kelpie.testing;

import io.github.bogdanvelicu.kelpie.util.path.BlockSnapshot;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * A world read straight from region files (Anvil {@code .mca}, e.g. a Bobby cache), for fast tests: chunks are decoded
 * on first use and kept. Unknown chunks read as air. It is a {@link BlockGetter}, so Minecraft's own collision shapes
 * work on it, and gives a {@link BlockSnapshot} for the path code.
 */
public final class RegionWorld implements BlockGetter {
    private final Path dir;
    private final Long2ObjectOpenHashMap<BlockState[][]> chunks = new Long2ObjectOpenHashMap<>();
    private final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap minSection = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();

    private final BlockState air;

    public RegionWorld(Path dir) {
        Mc.boot();
        this.dir = dir;
        this.air = Blocks.AIR.defaultBlockState();
    }

    /** The Mines cache of the Prism instance (the one the Mines gametest uses), or null when there is none. */
    public static Path minesCache() {
        String appData = System.getenv("APPDATA");
        Path p = appData == null ? null
                : Path.of(appData, "PrismLauncher/instances/26.2 Fabric/minecraft/.bobby/hypixel.net/0/minecraft/overworld/2");
        String override = System.getProperty("kelpie.minesCache");
        if (override != null) {
            p = Path.of(override);
        }
        return p != null && Files.isRegularFile(p.resolve("r.0.0.mca")) ? p : null;
    }

    public BlockState state(int x, int y, int z) {
        int cx = x >> 4;
        int cz = z >> 4;
        long key = (((long) cx) << 32) ^ (cz & 0xffffffffL);
        BlockState[][] sections = chunks.get(key);
        if (sections == null) {
            sections = load(cx, cz, key);
            chunks.put(key, sections);
        }
        int s = (y >> 4) - minSection.getOrDefault(key, 0);
        if (s < 0 || s >= sections.length || sections[s] == null) {
            return air;
        }
        return sections[s][((y & 15) << 8) | ((z & 15) << 4) | (x & 15)];
    }

    /** The world as a snapshot for the path code, over the box (inclusive). */
    public BlockSnapshot snapshot(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return BlockSnapshot.of(this::state, minX, minY, minZ, maxX, maxY, maxZ);
    }

    private BlockState[][] load(int cx, int cz, long key) {
        Path file = dir.resolve("r." + (cx >> 5) + "." + (cz >> 5) + ".mca");
        if (!Files.isRegularFile(file)) {
            return new BlockState[0][];
        }
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            int index = ((cx & 31) + (cz & 31) * 32) * 4;
            raf.seek(index);
            int loc = raf.readInt();
            int sector = loc >>> 8;
            if (sector == 0) {
                return new BlockState[0][];
            }
            raf.seek(sector * 4096L);
            int length = raf.readInt();
            int compression = raf.readByte();
            byte[] data = new byte[length - 1];
            raf.readFully(data);
            InputStream in = new ByteArrayInputStream(data);
            in = switch (compression) {
                case 1 -> new GZIPInputStream(in);
                case 2 -> new InflaterInputStream(in);
                case 3 -> in;
                default -> throw new IOException("chunk compression " + compression + " not supported");
            };
            CompoundTag chunk = NbtIo.read(new DataInputStream(in), NbtAccounter.unlimitedHeap());
            return sections(chunk, key);
        } catch (IOException e) {
            throw new IllegalStateException("cannot read chunk " + cx + ", " + cz + " from " + file, e);
        }
    }

    private BlockState[][] sections(CompoundTag chunk, long key) {
        ListTag list = chunk.getListOrEmpty("sections");
        int lo = Integer.MAX_VALUE;
        int hi = Integer.MIN_VALUE;
        for (int i = 0; i < list.size(); i++) {
            int y = list.getCompoundOrEmpty(i).getByteOr("Y", (byte) 0);
            lo = Math.min(lo, y);
            hi = Math.max(hi, y);
        }
        if (lo > hi) {
            return new BlockState[0][];
        }
        minSection.put(key, lo);
        BlockState[][] out = new BlockState[hi - lo + 1][];
        for (int i = 0; i < list.size(); i++) {
            CompoundTag sec = list.getCompoundOrEmpty(i);
            CompoundTag states = sec.getCompoundOrEmpty("block_states");
            ListTag palette = states.getListOrEmpty("palette");
            if (palette.size() == 0) {
                continue;
            }
            BlockState[] pal = new BlockState[palette.size()];
            for (int p = 0; p < pal.length; p++) {
                pal[p] = blockState(palette.getCompoundOrEmpty(p));
            }
            BlockState[] blocks = new BlockState[4096];
            long[] data = states.getLongArray("data").orElse(null);
            if (pal.length == 1 || data == null) {
                java.util.Arrays.fill(blocks, pal[0]);
            } else {
                int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(pal.length - 1));
                int perLong = 64 / bits;
                long mask = (1L << bits) - 1;
                for (int b = 0; b < 4096; b++) {
                    long word = data[b / perLong];
                    blocks[b] = pal[(int) ((word >>> ((b % perLong) * bits)) & mask)];
                }
            }
            out[sec.getByteOr("Y", (byte) 0) - lo] = blocks;
        }
        return out;
    }

    /**
     * A palette entry, in the format of the game that wrote the cache: 26.2 writes {@code Name}/{@code Properties},
     * 26.4 {@code id}/{@code properties} (a 26.4 game upgrades old chunks on load; this reads either as they are).
     */
    private static BlockState blockState(CompoundTag tag) {
        String name = tag.getStringOr("Name", tag.getStringOr("id", "minecraft:air"));
        BlockState state = BuiltInRegistries.BLOCK.getValue(Identifier.parse(name)).defaultBlockState();
        CompoundTag props = tag.getCompound("Properties").orElseGet(() -> tag.getCompoundOrEmpty("properties"));
        for (String key : props.keySet()) {
            Property<?> property = state.getBlock().getStateDefinition().getProperty(key);
            if (property != null) {
                state = with(state, property, props.getStringOr(key, ""));
            }
        }
        return state;
    }

    private static <T extends Comparable<T>> BlockState with(BlockState state, Property<T> property, String value) {
        return property.getValue(value).map(v -> state.setValue(property, v)).orElse(state);
    }

    // --- BlockGetter: enough for collision shapes -------------------------------------------------

    @Override
    public BlockEntity getBlockEntity(BlockPos pos) {
        return null;
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        return state(pos.getX(), pos.getY(), pos.getZ());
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
