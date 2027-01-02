package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Teleport shortcuts along a walking path. The walk is planned on foot first; this then looks for a node further
 * along it that a teleport reaches directly and that saves real walking:
 * <ul>
 *   <li><b>Etherwarp</b>: the node's floor block is the first solid block on the line from the eye to its top
 *       face, within the item's range, with two free blocks above it (where the server puts you).</li>
 *   <li><b>Instant Transmission</b>: looking level, the player moves exactly the item's range forward. Used
 *       only on a straight, flat, clear stretch of the path, so the landing is a path node on the same level.</li>
 * </ul>
 * Pure over a {@link Blocks} view, so it runs the same on the live world and in tests.
 */
public final class TeleportPlanner {
    /** Walking a teleport replaces must be at least this much longer than the teleport's own cost (blocks). */
    public static final double ETHER_COST = 5.0;
    public static final double INSTANT_COST = 2.0;
    private static final double EYE = 1.62;
    /** Eye height while sneaking: Etherwarp is aimed sneaking. */
    public static final double SNEAK_EYE = 1.27;

    private TeleportPlanner() {
    }

    /** Block flags ({@link BlockClass}) at a position. */
    @FunctionalInterface
    public interface Blocks {
        int flags(int x, int y, int z);

        static Blocks of(ClientLevel level) {
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            return (x, y, z) -> BlockClass.of(level.getBlockState(m.set(x, y, z)));
        }
    }

    public enum Kind { ETHERWARP, INSTANT }

    /**
     * One teleport.
     *
     * @param index  the path node it lands on
     * @param aim    where to look (a point on the floor block's top face, or level ahead for Instant Transmission)
     * @param saving blocks of walking saved, after the teleport's own cost
     */
    public record Hop(Kind kind, int index, Vec3 aim, BlockPos land, double saving) {
    }

    /**
     * The best hop from {@code feet} (the player's position) toward {@code path}, landing on a node at index
     * {@code from} or later, or null. {@code onGround} gates Instant Transmission (an airborne level look still
     * flies, but the landing height is unknown).
     */
    public static Hop pick(Blocks w, Vec3 feet, boolean onGround, List<PathNode> path, int from, TeleportItem item,
                           double minSaving, boolean etherOk, boolean instantOk) {
        if (item == null || path.size() < 2 || from >= path.size()) {
            return null;
        }
        from = Math.max(1, from);
        double[] walk = walkCosts(feet, path, from);
        Hop best = null;
        if (etherOk && item.hasEtherwarp()) {
            best = etherwarp(w, feet.add(0, SNEAK_EYE, 0), path, from, walk, item.etherRange(), minSaving);
        }
        if (instantOk && onGround && item.hasInstant()) {
            Hop h = instant(w, feet, path, from, walk, item.instantRange(), minSaving);
            if (h != null && (best == null || h.saving() > best.saving())) {
                best = h;
            }
        }
        return best;
    }

    /** Greedy preview of the hops a walk would take (no mana limits). */
    public static List<Hop> plan(Blocks w, List<PathNode> path, TeleportItem item, double minSaving) {
        List<Hop> out = new ArrayList<>();
        if (item == null || path.size() < 2) {
            return out;
        }
        int i = 0;
        while (i < path.size() - 1) {
            Vec3 feet = path.get(i).center();
            Hop h = pick(w, feet, true, path, i + 1, item, minSaving, true, true);
            if (h != null) {
                out.add(h);
                i = h.index();
            } else {
                i += 3;
            }
        }
        return out;
    }

    // --- etherwarp -------------------------------------------------------------------------------

    private static Hop etherwarp(Blocks w, Vec3 eye, List<PathNode> path, int from, double[] walk, int range,
                                 double minSaving) {
        for (int j = path.size() - 1; j >= from; j--) {
            double saving = walk[j] - ETHER_COST;
            if (saving < minSaving) {
                break; // walking cost only shrinks toward the player
            }
            PathNode n = path.get(j);
            Vec3 aim = etherAim(w, eye, n.x(), n.y(), n.z(), range);
            if (aim != null) {
                return new Hop(Kind.ETHERWARP, j, aim, n.pos(), saving);
            }
        }
        return null;
    }

    private static final double[][] FACE_POINTS = {{0.5, 0.5}, {0.25, 0.25}, {0.75, 0.25}, {0.25, 0.75}, {0.75, 0.75}};

    /**
     * Where to look to Etherwarp onto the floor under feet node (x, y, z): a point on its top, or on a side that faces the
     * eye, that is the first thing on the eye's line; null when there is none. Any face does: the player is put on
     * top of the block looked at. The node must have a solid floor and two passable blocks above it.
     */
    public static Vec3 etherAim(Blocks w, Vec3 eye, int x, int y, int z, int range) {
        if ((w.flags(x, y - 1, z) & BlockClass.STANDABLE) == 0 || !open(w, x, y, z) || !open(w, x, y + 1, z)) {
            return null;
        }
        if (eye.distanceToSqr(x + 0.5, y - 0.5, z + 0.5) > (range + 1.0) * (range + 1.0)) {
            return null;
        }
        if (eye.y > y + 0.05) { // else the top is not in view
            for (double[] f : FACE_POINTS) {
                Vec3 p = new Vec3(x + f[0], y, z + f[1]);
                if (sees(w, eye, p, x, y - 1, z, range)) {
                    return p;
                }
            }
        }
        double fx = eye.x < x ? x : eye.x > x + 1 ? x + 1 : Double.NaN;
        double fz = eye.z < z ? z : eye.z > z + 1 ? z + 1 : Double.NaN;
        for (double up : SIDE_HEIGHTS) {
            Vec3 a = Double.isNaN(fx) ? null : new Vec3(fx, y - up, z + 0.5);
            if (a != null && sees(w, eye, a, x, y - 1, z, range)) {
                return a;
            }
            Vec3 b = Double.isNaN(fz) ? null : new Vec3(x + 0.5, y - up, fz);
            if (b != null && sees(w, eye, b, x, y - 1, z, range)) {
                return b;
            }
        }
        return null;
    }

    /** Heights below its top at which a block's sides are aimed at. */
    private static final double[] SIDE_HEIGHTS = {0.4, 0.7};

    /** Whether block (x, y, z) is the first solid thing on the line from {@code eye} to {@code p} on its surface. */
    private static boolean sees(Blocks w, Vec3 eye, Vec3 p, int x, int y, int z, int range) {
        if (eye.distanceTo(p) > range - 0.5) {
            return false;
        }
        int[] hit = firstSolid(w, eye, p.add(p.subtract(eye).normalize().scale(0.05)));
        return hit != null && hit[0] == x && hit[1] == y && hit[2] == z;
    }

    // --- instant transmission ----------------------------------------------------------------------

    private static Hop instant(Blocks w, Vec3 feet, List<PathNode> path, int from, double[] walk, int range,
                               double minSaving) {
        int fy = (int) Math.floor(feet.y + 0.01);
        for (int j = path.size() - 1; j >= from; j--) {
            PathNode n = path.get(j);
            double hd = Math.hypot(n.x() + 0.5 - feet.x, n.z() + 0.5 - feet.z);
            if (hd > range + 0.8 || hd < range - 0.8) {
                continue;
            }
            double saving = walk[j] - INSTANT_COST;
            if (saving < minSaving || n.y() != fy) {
                continue;
            }
            double dx = (n.x() + 0.5 - feet.x) / hd;
            double dz = (n.z() + 0.5 - feet.z) / hd;
            Vec3 land = new Vec3(feet.x + dx * range, fy, feet.z + dz * range);
            BlockPos lp = BlockPos.containing(land);
            if (!straight(path, from, j, feet, dx, dz, fy) || !clearLine(w, feet, dx, dz, range, fy)
                    || (w.flags(lp.getX(), fy - 1, lp.getZ()) & BlockClass.STANDABLE) == 0) {
                continue;
            }
            Vec3 aim = new Vec3(feet.x + dx * range, feet.y + EYE, feet.z + dz * range);
            return new Hop(Kind.INSTANT, j, aim, lp, saving);
        }
        return null;
    }

    /** Nodes from..j are on the player's level and within 0.8 blocks of the line. */
    private static boolean straight(List<PathNode> path, int from, int j, Vec3 feet, double dx, double dz, int fy) {
        for (int k = from; k <= j; k++) {
            PathNode n = path.get(k);
            double rx = n.x() + 0.5 - feet.x;
            double rz = n.z() + 0.5 - feet.z;
            if (n.y() != fy || Math.abs(rx * dz - rz * dx) > 0.8) {
                return false;
            }
        }
        return true;
    }

    /** The body fits along the line (feet and head level); the teleport flies over gaps, only the landing needs a floor. */
    private static boolean clearLine(Blocks w, Vec3 feet, double dx, double dz, int range, int fy) {
        for (double t = 0.3; t <= range + 0.31; t += 0.3) {
            int x = (int) Math.floor(feet.x + dx * t);
            int z = (int) Math.floor(feet.z + dz * t);
            if (!open(w, x, fy, z) || !open(w, x, fy + 1, z)) {
                return false;
            }
        }
        return true;
    }

    // --- helpers ---------------------------------------------------------------------------------

    private static boolean open(Blocks w, int x, int y, int z) {
        int f = w.flags(x, y, z);
        return (f & BlockClass.PASSABLE) != 0 && (f & BlockClass.LAVA) == 0;
    }

    /** Walking distance from {@code feet} to each node at index >= from (0 before that). */
    static double[] walkCosts(Vec3 feet, List<PathNode> path, int from) {
        double[] c = new double[path.size()];
        c[from] = feet.distanceTo(path.get(from).center());
        for (int i = from + 1; i < path.size(); i++) {
            c[i] = c[i - 1] + path.get(i - 1).center().distanceTo(path.get(i).center());
        }
        return c;
    }

    /** The first non-passable block cell along the segment a→b (voxel walk), or null. */
    static int[] firstSolid(Blocks w, Vec3 a, Vec3 b) {
        int x = (int) Math.floor(a.x);
        int y = (int) Math.floor(a.y);
        int z = (int) Math.floor(a.z);
        int ex = (int) Math.floor(b.x);
        int ey = (int) Math.floor(b.y);
        int ez = (int) Math.floor(b.z);
        double dx = b.x - a.x;
        double dy = b.y - a.y;
        double dz = b.z - a.z;
        int sx = Integer.signum((int) Math.signum(dx));
        int sy = Integer.signum((int) Math.signum(dy));
        int sz = Integer.signum((int) Math.signum(dz));
        double tdx = sx == 0 ? Double.MAX_VALUE : Math.abs(1 / dx);
        double tdy = sy == 0 ? Double.MAX_VALUE : Math.abs(1 / dy);
        double tdz = sz == 0 ? Double.MAX_VALUE : Math.abs(1 / dz);
        double tx = sx == 0 ? Double.MAX_VALUE : ((sx > 0 ? x + 1 - a.x : a.x - x) * tdx);
        double ty = sy == 0 ? Double.MAX_VALUE : ((sy > 0 ? y + 1 - a.y : a.y - y) * tdy);
        double tz = sz == 0 ? Double.MAX_VALUE : ((sz > 0 ? z + 1 - a.z : a.z - z) * tdz);
        for (int guard = 0; guard < 512; guard++) {
            if ((w.flags(x, y, z) & BlockClass.PASSABLE) == 0) {
                return new int[] {x, y, z};
            }
            if (x == ex && y == ey && z == ez) {
                return null;
            }
            if (tx <= ty && tx <= tz) {
                if (tx > 1) {
                    return null;
                }
                x += sx;
                tx += tdx;
            } else if (ty <= tz) {
                if (ty > 1) {
                    return null;
                }
                y += sy;
                ty += tdy;
            } else {
                if (tz > 1) {
                    return null;
                }
                z += sz;
                tz += tdz;
            }
        }
        return null;
    }
}
