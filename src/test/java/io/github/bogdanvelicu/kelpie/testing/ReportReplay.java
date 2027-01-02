package io.github.bogdanvelicu.kelpie.testing;

import io.github.bogdanvelicu.kelpie.util.path.MoveSim;
import io.github.bogdanvelicu.kelpie.util.path.PathNode;
import io.github.bogdanvelicu.kelpie.util.path.PathSettings;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A bug report's replay sections read back (see {@code ReportSnapshot}): where the player stood, their movement
 * stats, the path being walked and the blocks around it, as a {@link BlockGetter} for {@link MoveSim}. Outside the
 * saved box the world is air.
 */
public record ReportReplay(String name, Vec3 player, float yaw, MoveSim.Stats stats, List<PathNode> path, World world,
                           String expect) {
    private static final Pattern PLAYER = Pattern.compile("^player: (-?[0-9.]+) (-?[0-9.]+) (-?[0-9.]+)(?: yaw (-?[0-9.]+))?");
    private static final Pattern STATS = Pattern.compile("^stats: movement speed ([0-9.]+), jump boost (\\d+)(?:, step height ([0-9.]+))?");

    /** Reads a bug report, or a replay fixture cut from one. */
    public static ReportReplay read(Path file) throws IOException {
        Mc.boot();
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        Vec3 player = null;
        float yaw = 0;
        MoveSim.Stats stats = MoveSim.Stats.VANILLA;
        List<PathNode> path = new ArrayList<>();
        String expect = "";
        String section = "";
        int[] box = null;
        Map<Integer, BlockState> palette = new HashMap<>();
        List<String> rows = new ArrayList<>();
        for (String line : lines) {
            if (line.startsWith("== ")) {
                section = line;
                continue;
            }
            Matcher m;
            if (player == null && (m = PLAYER.matcher(line)).find()) {
                player = new Vec3(Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2)),
                        Double.parseDouble(m.group(3)));
                if (m.group(4) != null) {
                    yaw = Float.parseFloat(m.group(4));
                }
            } else if (line.startsWith("expect: ")) {
                expect = line.substring(8).trim();
            } else if (section.equals("== replay: stats ==") && (m = STATS.matcher(line)).find()) {
                stats = new MoveSim.Stats(Double.parseDouble(m.group(1)), Integer.parseInt(m.group(2)),
                        m.group(3) == null ? PathSettings.STEP_HEIGHT : Float.parseFloat(m.group(3)));
            } else if (section.equals("== replay: path ==") && !line.isBlank() && !line.startsWith("goal ")) {
                String[] f = line.trim().split(" ");
                path.add(new PathNode(Integer.parseInt(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2]),
                        PathNode.Move.valueOf(f[3])));
            } else if (section.equals("== replay: blocks ==")) {
                if (line.startsWith("box ")) {
                    String[] f = line.split(" ");
                    box = new int[6];
                    for (int i = 0; i < 6; i++) {
                        box[i] = Integer.parseInt(f[i + 1]);
                    }
                } else if (line.startsWith("p ")) {
                    int sp = line.indexOf(' ', 2);
                    palette.put(Integer.parseInt(line.substring(2, sp)), parse(line.substring(sp + 1)));
                } else if (line.startsWith("r ")) {
                    rows.add(line);
                }
            }
        }
        if (player == null || box == null) {
            throw new IOException(file + " has no replay sections (a report from before they were written?)");
        }
        World world = new World(box);
        for (String row : rows) {
            String[] f = row.split(" ");
            int y = Integer.parseInt(f[1]), z = Integer.parseInt(f[2]), x = box[0];
            for (int i = 3; i < f.length; i++) {
                int star = f[i].indexOf('*');
                BlockState s = palette.get(Integer.parseInt(f[i].substring(0, star)));
                for (int n = Integer.parseInt(f[i].substring(star + 1)); n > 0; n--) {
                    world.set(x++, y, z, s);
                }
            }
        }
        String name = file.getFileName().toString().replaceFirst("\\.txt$", "");
        return new ReportReplay(name, player, yaw, stats, List.copyOf(path), world, expect);
    }

    static BlockState parse(String state) {
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, state, false).blockState();
        } catch (Exception e) {
            throw new IllegalArgumentException("unknown block state " + state, e);
        }
    }

    /**
     * The path from where the player stood: their block, then the nodes after the one nearest them. Empty when the
     * report has no path.
     */
    public List<PathNode> remainingPath() {
        if (path.isEmpty()) {
            return path;
        }
        int best = 0;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < path.size(); i++) {
            PathNode n = path.get(i);
            double d = player.distanceToSqr(n.x() + 0.5, n.y(), n.z() + 0.5);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        List<PathNode> out = new ArrayList<>();
        // The nearest node is where the player is headed unless they already stand in it (stuck short of a climb,
        // the player is beside the node they were trying to reach, and skipping it would skip the bug).
        PathNode near = path.get(best);
        boolean in = near.x() == (int) Math.floor(player.x) && near.z() == (int) Math.floor(player.z)
                && Math.abs(player.y - near.y()) < 1.0;
        // On a slab the walker's own node is the block above the feet, not the slab's.
        int y = in ? near.y() : (int) Math.floor(player.y + 0.5);
        out.add(new PathNode((int) Math.floor(player.x), y, (int) Math.floor(player.z), PathNode.Move.WALK));
        int from = in ? best + 1 : best;
        out.addAll(path.subList(Math.min(from, path.size() - 1), path.size()));
        return out;
    }

    /** The saved blocks; air outside the box. */
    public static final class World implements BlockGetter {
        private final int[] box;
        private final BlockState[] states;
        private final BlockState air = Blocks.AIR.defaultBlockState();

        World(int[] box) {
            this.box = box;
            this.states = new BlockState[(box[3] - box[0] + 1) * (box[4] - box[1] + 1) * (box[5] - box[2] + 1)];
        }

        private int index(int x, int y, int z) {
            if (x < box[0] || x > box[3] || y < box[1] || y > box[4] || z < box[2] || z > box[5]) {
                return -1;
            }
            return ((y - box[1]) * (box[5] - box[2] + 1) + (z - box[2])) * (box[3] - box[0] + 1) + (x - box[0]);
        }

        void set(int x, int y, int z, BlockState s) {
            int i = index(x, y, z);
            if (i >= 0) {
                states[i] = s;
            }
        }

        public BlockState state(int x, int y, int z) {
            int i = index(x, y, z);
            BlockState s = i < 0 ? null : states[i];
            return s == null ? air : s;
        }

        public int[] box() {
            return box.clone();
        }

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
}
