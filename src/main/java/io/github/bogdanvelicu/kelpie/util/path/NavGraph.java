package io.github.bogdanvelicu.kelpie.util.path;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * A navigation graph of one island, built ahead of time from a copy of its blocks ({@link NavGraphBuilder}) and
 * searched at runtime by {@link NavPlanner}.
 *
 * <p>Nodes are standing spots (feet blocks) a few blocks apart. Edges are either a short <b>walk</b> between nearby
 * nodes, or a <b>teleport</b>: a chain of Instant Transmission clicks at a fixed yaw and pitch, checked with
 * {@link Transmission} (including small aim and position errors) to land at {@code land}, from where a short walk
 * reaches the target node. Costs are in blocks walked; what a teleport really takes is worked out at search time.
 */
public final class NavGraph {
    public static final byte WALK = 0;
    public static final byte TELEPORT = 1;
    static final int MAGIC = 0x4E415632; // "NAV2"
    /** Yaws are stored as multiples of this (the builder's directions are). */
    static final float YAW_UNIT = 15f;
    /**
     * What the builder counts for each hop and for landing (vanilla-speed blocks); the fall and the walk from the landing
     * to the node come on top. {@link NavPlanner} puts this player's own times in their place.
     */
    static final double HOP_COST = 0.9;
    static final double LAND_COST = 0.5;

    final String name;
    /** Instant Transmission range the teleport edges were checked with. */
    final double range;
    final int[] nx;
    final int[] ny;
    final int[] nz;
    /** Edges of node i are {@code first[i] .. first[i+1]-1}. */
    final int[] first;
    final int[] to;
    final float[] cost;
    final byte[] type;
    final float[] yaw;
    final float[] pitch;
    final byte[] hops;
    /** Teleport landing (feet block after the fall), packed with {@code BlockPos.asLong}; walk edges: unused. */
    final long[] land;
    private final Long2IntOpenHashMap byPos = new Long2IntOpenHashMap();
    private final Long2ObjectOpenHashMap<IntArrayList> buckets = new Long2ObjectOpenHashMap<>();

    NavGraph(String name, double range, int[] nx, int[] ny, int[] nz, int[] first, int[] to, float[] cost, byte[] type,
             float[] yaw, float[] pitch, byte[] hops, long[] land) {
        this.name = name;
        this.range = range;
        this.nx = nx;
        this.ny = ny;
        this.nz = nz;
        this.first = first;
        this.to = to;
        this.cost = cost;
        this.type = type;
        this.yaw = yaw;
        this.pitch = pitch;
        this.hops = hops;
        this.land = land;
        byPos.defaultReturnValue(-1);
        for (int i = 0; i < nx.length; i++) {
            byPos.put(net.minecraft.core.BlockPos.asLong(nx[i], ny[i], nz[i]), i);
            buckets.computeIfAbsent(bucket(nx[i] >> 3, nz[i] >> 3), k -> new IntArrayList()).add(i);
        }
    }

    public String name() {
        return name;
    }

    public int nodeCount() {
        return nx.length;
    }

    public int edgeCount() {
        return to.length;
    }

    public int teleportEdgeCount() {
        int n = 0;
        for (byte t : type) {
            n += t == TELEPORT ? 1 : 0;
        }
        return n;
    }

    /** First difference from {@code o} (nodes and every edge field), or null when identical. Tests. */
    public String diff(NavGraph o) {
        if (nx.length != o.nx.length || to.length != o.to.length) {
            return "sizes";
        }
        for (int i = 0; i < nx.length; i++) {
            if (nx[i] != o.nx[i] || ny[i] != o.ny[i] || nz[i] != o.nz[i] || first[i] != o.first[i]) {
                return "node " + i;
            }
        }
        for (int e = 0; e < to.length; e++) {
            if (to[e] != o.to[e] || type[e] != o.type[e] || Math.abs(cost[e] - o.cost[e]) > 0.05
                    || (type[e] == TELEPORT && (yaw[e] != o.yaw[e] || pitch[e] != o.pitch[e] || hops[e] != o.hops[e]
                    || land[e] != o.land[e]))) {
                return "edge " + e + ": to " + to[e] + "/" + o.to[e] + " yaw " + yaw[e] + "/" + o.yaw[e] + " pitch "
                        + pitch[e] + "/" + o.pitch[e] + " land " + net.minecraft.core.BlockPos.of(land[e]) + "/"
                        + net.minecraft.core.BlockPos.of(o.land[e]);
            }
        }
        return null;
    }

    /** The node at exactly this feet block, or -1. */
    int at(int x, int y, int z) {
        return byPos.get(net.minecraft.core.BlockPos.asLong(x, y, z));
    }

    /** Nodes within {@code r} blocks horizontally and {@code dy} vertically of (x, y, z). */
    IntArrayList near(int x, int y, int z, int r, int dy) {
        IntArrayList out = new IntArrayList();
        for (int bx = (x - r) >> 3; bx <= (x + r) >> 3; bx++) {
            for (int bz = (z - r) >> 3; bz <= (z + r) >> 3; bz++) {
                IntArrayList b = buckets.get(bucket(bx, bz));
                if (b == null) {
                    continue;
                }
                for (int i = 0; i < b.size(); i++) {
                    int n = b.getInt(i);
                    if (Math.abs(nx[n] - x) <= r && Math.abs(nz[n] - z) <= r && Math.abs(ny[n] - y) <= dy) {
                        out.add(n);
                    }
                }
            }
        }
        return out;
    }

    /** True when (x, z) lies within the graph's node extent (plus a margin). */
    boolean covers(int x, int z) {
        return !near(x, 0, z, 12, Integer.MAX_VALUE / 2).isEmpty();
    }

    private static long bucket(int bx, int bz) {
        return ((long) bx << 32) ^ (bz & 0xffffffffL);
    }

    // --- file -----------------------------------------------------------------------------------

    public void write(OutputStream os) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(os))) {
            out.writeInt(MAGIC);
            out.writeUTF(name);
            out.writeDouble(range);
            out.writeInt(nx.length);
            for (int i = 0; i < nx.length; i++) {
                out.writeInt(nx[i]);
                out.writeShort(ny[i]);
                out.writeInt(nz[i]);
            }
            out.writeInt(to.length);
            for (int i = 0; i < nx.length; i++) {
                out.writeInt(first[i + 1] - first[i]);
            }
            // Compact: target as a zigzag varint delta from the source, cost in 1/32 units, a teleport's landing
            // relative to its target node.
            for (int i = 0; i < nx.length; i++) {
                for (int e = first[i]; e < first[i + 1]; e++) {
                    writeVar(out, zigzag(to[e] - i));
                    out.writeChar(Math.min(65535, Math.round(cost[e] * 32)));
                    out.writeByte(type[e]);
                    if (type[e] == TELEPORT) {
                        out.writeByte(Math.round(yaw[e] / YAW_UNIT));
                        out.writeByte(Math.round(pitch[e]));
                        out.writeByte(hops[e]);
                        net.minecraft.core.BlockPos l = net.minecraft.core.BlockPos.of(land[e]);
                        out.writeByte(l.getX() - nx[to[e]]);
                        out.writeByte(l.getY() - ny[to[e]]);
                        out.writeByte(l.getZ() - nz[to[e]]);
                    }
                }
            }
        }
    }

    private static int zigzag(int v) {
        return (v << 1) ^ (v >> 31);
    }

    private static int unzigzag(int v) {
        return (v >>> 1) ^ -(v & 1);
    }

    private static void writeVar(DataOutputStream out, int v) throws IOException {
        while ((v & ~0x7F) != 0) {
            out.writeByte((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.writeByte(v);
    }

    private static int readVar(DataInputStream in) throws IOException {
        int v = 0;
        for (int shift = 0; ; shift += 7) {
            int b = in.readUnsignedByte();
            v |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return v;
            }
        }
    }

    public static NavGraph read(InputStream is) throws IOException {
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(is))) {
            if (in.readInt() != MAGIC) {
                throw new IOException("not a navigation graph");
            }
            String name = in.readUTF();
            double range = in.readDouble();
            int n = in.readInt();
            int[] nx = new int[n];
            int[] ny = new int[n];
            int[] nz = new int[n];
            for (int i = 0; i < n; i++) {
                nx[i] = in.readInt();
                ny[i] = in.readShort();
                nz[i] = in.readInt();
            }
            int m = in.readInt();
            int[] first = new int[n + 1];
            for (int i = 0; i < n; i++) {
                first[i + 1] = first[i] + in.readInt();
            }
            int[] to = new int[m];
            float[] cost = new float[m];
            byte[] type = new byte[m];
            float[] yaw = new float[m];
            float[] pitch = new float[m];
            byte[] hops = new byte[m];
            long[] land = new long[m];
            for (int i = 0; i < n; i++) {
                for (int e = first[i]; e < first[i + 1]; e++) {
                    to[e] = i + unzigzag(readVar(in));
                    cost[e] = in.readChar() / 32f;
                    type[e] = in.readByte();
                    if (type[e] == TELEPORT) {
                        yaw[e] = in.readByte() * YAW_UNIT;
                        pitch[e] = in.readByte();
                        hops[e] = in.readByte();
                        int t = to[e];
                        land[e] = net.minecraft.core.BlockPos.asLong(nx[t] + in.readByte(), ny[t] + in.readByte(), nz[t] + in.readByte());
                    }
                }
            }
            return new NavGraph(name, range, nx, ny, nz, first, to, cost, type, yaw, pitch, hops, land);
        }
    }
}
