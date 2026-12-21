package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;

/**
 * Where Hypixel's Instant Transmission (Aspect of the End / Void right click) puts the player, worked out from
 * recorded live teleports: the server walks the look direction from the eyes in small steps, block by block, up to
 * the item's range, and puts the feet one block below the eye's block, stopping before the first block the feet or
 * the head would be in (slabs count, and so does a wall only grazed at a corner). The player lands on the centre of
 * that block, feet at its bottom (all of 191 recorded landings). A click made within a few ticks of the one
 * before starts from that one's landing, even before the client has heard of it: the server moved the player there
 * first. Checked by {@code TransmissionReplayTest}: 181 of 191 recorded clicks land in the exact block.
 */
public final class Transmission {
    /**
     * Height of the traced line above the feet: the eye (1.62) less the block the feet go one below. Fitted on
     * recorded clicks, with a sharp optimum (0.50 gave 159/191 exact, 0.62 gives 181).
     */
    public static final double ORIGIN = 0.62;
    /** Step along the look direction; small enough to catch corner crossings. */
    static final double STEP = 0.05;

    /** Whether a block lets the body through. */
    @FunctionalInterface
    public interface Free {
        boolean free(int x, int y, int z);

        /** Passable blocks ({@link BlockClass#PASSABLE}) of a world. */
        static Free of(BlockGetter level) {
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            return (x, y, z) -> (BlockClass.of(level.getBlockState(m.set(x, y, z))) & BlockClass.PASSABLE) != 0;
        }
    }

    private Transmission() {
    }

    /** Unit look vector for yaw/pitch in degrees (Minecraft convention: pitch &lt; 0 looks up). */
    public static double[] dir(float yaw, float pitch) {
        double yr = Math.toRadians(yaw);
        double pr = Math.toRadians(pitch);
        return new double[] {-Math.sin(yr) * Math.cos(pr), -Math.sin(pr), Math.cos(yr) * Math.cos(pr)};
    }

    /**
     * The feet block one click lands in, from feet position (x, y, z), or the start block when the very first block
     * ahead is taken: {x, y, z, blocked} where blocked is 1 when a block cut the hop short.
     */
    public static int[] hop(Free g, double x, double y, double z, double[] d, double range) {
        double oy = y + ORIGIN;
        int cx = (int) Math.floor(x);
        int cy = (int) Math.floor(oy);
        int cz = (int) Math.floor(z);
        for (double t = STEP; t <= range + 1e-9; t += STEP) {
            int bx = (int) Math.floor(x + d[0] * t);
            int by = (int) Math.floor(oy + d[1] * t);
            int bz = (int) Math.floor(z + d[2] * t);
            if (bx == cx && by == cy && bz == cz) {
                continue;
            }
            if (!g.free(bx, by, bz) || !g.free(bx, by + 1, bz)) {
                return new int[] {cx, cy, cz, 1};
            }
            cx = bx;
            cy = by;
            cz = bz;
        }
        return new int[] {cx, cy, cz, 0};
    }

    /** Room kept around a click's line (blocks): Hypixel refuses or cuts short lines that pass close to blocks. */
    public static final double MARGIN = 0.35;

    /**
     * Whether the body has {@code margin} of room all along a click's line from feet position (x, y, z) for
     * {@code dist} blocks: the feet and head points, and points {@code margin} to either side and above the head, all
     * in passable blocks (not below the feet: lines skimming over floors and bottom slabs go through). Checked against
     * 201 recorded player teleports, it allows 94% of them. A thin line can graze a stair or a corner that Hypixel counts as in the
     * way (and a click it refuses does not move the player at all), so clicks are only aimed through open air.
     */
    public static boolean roomy(Free g, double x, double y, double z, double[] d, double dist, double margin) {
        double h = Math.hypot(d[0], d[2]);
        double px = h < 1e-6 ? 1 : d[2] / h;
        double pz = h < 1e-6 ? 0 : -d[0] / h;
        double[][] offs = {{0, 0, 0}, {px * margin, 0, pz * margin}, {-px * margin, 0, -pz * margin},
                {0, 1 + margin, 0}, {0, 1, 0}, {px * margin, 1, pz * margin}, {-px * margin, 1, -pz * margin}};
        double oy = y + ORIGIN;
        for (double t = 0.2; t <= dist + 1e-9; t += 0.2) {
            double cx = x + d[0] * t;
            double cy = oy + d[1] * t;
            double cz = z + d[2] * t;
            for (double[] o : offs) {
                if (!g.free((int) Math.floor(cx + o[0]), (int) Math.floor(cy + o[1]), (int) Math.floor(cz + o[2]))) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Feet blocks after each of {@code hops} chained clicks from feet position (x, y, z); shorter when a click does not
     * move the player at all, or when its line passes too close to blocks ({@link #roomy}): such a click is not
     * planned, since Hypixel may refuse it.
     */
    public static int[][] chain(Free g, double x, double y, double z, float yaw, float pitch, double range, int hops) {
        double[] d = dir(yaw, pitch);
        int[][] out = new int[hops][];
        int n = 0;
        for (int k = 0; k < hops; k++) {
            int[] l = hop(g, x, y, z, d, range);
            if (l[0] == (int) Math.floor(x) && l[1] == (int) Math.floor(y + ORIGIN) && l[2] == (int) Math.floor(z)) {
                break;
            }
            if (!roomy(g, x, y, z, d, travel(x, y, z, l) - 0.5, MARGIN)) {
                break;
            }
            out[n++] = l;
            x = l[0] + 0.5;
            y = l[1];
            z = l[2] + 0.5;
        }
        return java.util.Arrays.copyOf(out, n);
    }

    /** How far a click from feet position (x, y, z) carries to landing block {@code l} (blocks). */
    public static double travel(double x, double y, double z, int[] l) {
        double dx = l[0] + 0.5 - x;
        double dy = l[1] - y;
        double dz = l[2] + 0.5 - z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Squared horizontal distance between two block positions. */
    static double distSqXZ(int[] a, int[] b) {
        double dx = a[0] - b[0];
        double dz = a[2] - b[2];
        return dx * dx + dz * dz;
    }
}
