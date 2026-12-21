package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What a bug report needs to be replayed without the game: the player's movement stats, the path last planned, and
 * the blocks around the player and that path. Tests read these sections back (ReportReplay) and walk the path in
 * {@link MoveSim}, so a report becomes a reproducible case instead of a tick log to read.
 *
 * <p>Sections, after the human-readable ones:
 * <pre>
 * == replay: stats ==      stats: movement speed 0.12345, jump boost 4, step height 0.60
 * == replay: path ==       goal ..., then one "x y z MOVE" line per node
 * == replay: blocks ==     box x0 y0 z0 x1 y1 z1; "p i state" palette lines; "r y z i*n i*n ..." rows along x
 * </pre>
 * Rows that are all air are left out; palette entry 0 is air.
 */
public final class ReportSnapshot {
    /** Blocks kept beside the path and the player, sideways and down / up. */
    static final int SIDE = 4, DOWN = 4, UP = 5;
    /** Path nodes farther than this from the player are left out of the box (blocks). */
    static final int PATH_REACH = 32;
    /** Largest box saved, per axis (x, y, z): about 160k blocks, a few hundred kB at worst, usually far less. */
    static final int MAX_X = 72, MAX_Y = 40, MAX_Z = 72;

    private static List<PathNode> lastPath = List.of();
    private static String lastGoal = "";
    private static long lastPathAt;

    private ReportSnapshot() {
    }

    /** Called with every path the executor accepts, so a report has the plan that was being walked. */
    static void recordPath(List<PathNode> path, Goal goal) {
        lastPath = List.copyOf(path);
        lastGoal = String.valueOf(goal);
        lastPathAt = System.currentTimeMillis();
    }

    /** The movement stats line (also used by waypoint runs): speed without the sprint modifier, jump boost level, step height. */
    public static String stats(LocalPlayer p) {
        MoveSim.Stats stats = PathExecutor.stats(p);
        return String.format(Locale.ROOT, "stats: movement speed %.5f, jump boost %d, step height %.2f", stats.speed(),
                stats.jumpBoost(), stats.stepHeight());
    }

    /** The replay sections for a report written now. */
    public static List<String> sections(LocalPlayer p) {
        List<String> out = new ArrayList<>();
        out.add("== replay: stats ==");
        out.add(stats(p));
        out.add("");
        List<PathNode> path = lastPath;
        out.add("== replay: path ==");
        if (!path.isEmpty()) {
            out.add(String.format(Locale.ROOT, "goal %s, planned %d s before the report", lastGoal,
                    (System.currentTimeMillis() - lastPathAt) / 1000));
            for (PathNode n : path) {
                out.add(n.x() + " " + n.y() + " " + n.z() + " " + n.move());
            }
        }
        out.add("");
        out.add("== replay: blocks ==");
        BlockPos at = p.blockPosition();
        int[] box = {at.getX(), at.getY(), at.getZ(), at.getX(), at.getY(), at.getZ()};
        for (PathNode n : path) {
            if (Math.abs(n.x() - at.getX()) <= PATH_REACH && Math.abs(n.y() - at.getY()) <= PATH_REACH
                    && Math.abs(n.z() - at.getZ()) <= PATH_REACH) {
                box[0] = Math.min(box[0], n.x());
                box[1] = Math.min(box[1], n.y());
                box[2] = Math.min(box[2], n.z());
                box[3] = Math.max(box[3], n.x());
                box[4] = Math.max(box[4], n.y());
                box[5] = Math.max(box[5], n.z());
            }
        }
        out.addAll(blocks(p.level(), clamp(box, at), null));
        return out;
    }

    /** {@code box} grown by the margins, then cut to the largest size around {@code at}. */
    static int[] clamp(int[] box, BlockPos at) {
        int[] b = {box[0] - SIDE, box[1] - DOWN, box[2] - SIDE, box[3] + SIDE, box[4] + UP, box[5] + SIDE};
        int[] max = {MAX_X, MAX_Y, MAX_Z};
        int[] center = {at.getX(), at.getY(), at.getZ()};
        for (int a = 0; a < 3; a++) {
            if (b[a + 3] - b[a] + 1 > max[a]) {
                int lo = Math.max(b[a], center[a] - max[a] / 2);
                lo = Math.min(lo, b[a + 3] - max[a] + 1);
                b[a] = lo;
                b[a + 3] = lo + max[a] - 1;
            }
        }
        return b;
    }

    /**
     * The blocks section for {@code box} (x0 y0 z0 x1 y1 z1, inclusive) of {@code world}; {@code state} reads a block
     * instead of the world when given (tests).
     */
    public static List<String> blocks(BlockGetter world, int[] box, StateAt state) {
        StateAt read = state != null ? state : (x, y, z) -> world.getBlockState(new BlockPos(x, y, z));
        List<String> out = new ArrayList<>();
        out.add(String.format(Locale.ROOT, "box %d %d %d %d %d %d", box[0], box[1], box[2], box[3], box[4], box[5]));
        Map<BlockState, Integer> palette = new HashMap<>();
        List<String> paletteLines = new ArrayList<>();
        List<String> rows = new ArrayList<>();
        BlockState air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        palette.put(air, 0);
        paletteLines.add("p 0 " + BlockStateParser.serialize(air));
        for (int y = box[1]; y <= box[4]; y++) {
            for (int z = box[2]; z <= box[5]; z++) {
                StringBuilder row = new StringBuilder();
                boolean any = false;
                int run = 0, runIdx = -1;
                for (int x = box[0]; x <= box[3]; x++) {
                    BlockState s = read.at(x, y, z);
                    if (s.isAir()) {
                        s = air;
                    }
                    Integer idx = palette.get(s);
                    if (idx == null) {
                        idx = palette.size();
                        palette.put(s, idx);
                        paletteLines.add("p " + idx + " " + BlockStateParser.serialize(s));
                    }
                    any |= idx != 0;
                    if (idx == runIdx) {
                        run++;
                    } else {
                        if (run > 0) {
                            row.append(' ').append(runIdx).append('*').append(run);
                        }
                        runIdx = idx;
                        run = 1;
                    }
                }
                if (any) {
                    row.append(' ').append(runIdx).append('*').append(run);
                    rows.add("r " + y + " " + z + row);
                }
            }
        }
        out.addAll(paletteLines);
        out.addAll(rows);
        return out;
    }

    /** A block read by coordinates. */
    @FunctionalInterface
    public interface StateAt {
        BlockState at(int x, int y, int z);
    }
}
