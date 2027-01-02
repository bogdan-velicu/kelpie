package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import io.github.bogdanvelicu.kelpie.testing.RegionWorld;
import io.github.bogdanvelicu.kelpie.testing.ReportReplay;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bug reports replayed in the simulator: the blocks, stats and path a report saved ({@link ReportSnapshot}) walked by
 * {@link SimWalk}. Fixtures in {@code src/test/resources/replays} say whether the walk {@code arrives} or {@code fails};
 * a report is kept as a failing fixture until its fix makes it arrive, then flipped and kept as a regression case.
 *
 * <p>{@code -Preplay=<report>} replays one report (and with {@code -PreplayName=<name>} cuts it into a fixture).
 */
class ReportReplayTest {
    static final int MAX_TICKS = 20 * 60;

    @Test
    void blocksRoundTrip() throws IOException {
        Mc.boot();
        BlockState slab = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING,
                net.minecraft.core.Direction.EAST);
        ReportSnapshot.StateAt fn = (x, y, z) -> y == 64 ? Blocks.STONE.defaultBlockState()
                : y == 65 && x == z ? slab : y == 65 && x == 3 ? stairs : y == 66 && z == 2 ? Blocks.LADDER.defaultBlockState()
                : Blocks.AIR.defaultBlockState();
        int[] box = {0, 63, 0, 9, 68, 9};
        ReportReplay r = roundTrip(fn, box);
        for (int y = box[1]; y <= box[4]; y++) {
            for (int z = box[2]; z <= box[5]; z++) {
                for (int x = box[0]; x <= box[3]; x++) {
                    assertEquals(fn.at(x, y, z), r.world().state(x, y, z), x + " " + y + " " + z);
                }
            }
        }
    }

    @Test
    void minesBlocksRoundTrip() throws IOException {
        Mc.boot();
        Path cache = RegionWorld.minesCache();
        Assumptions.assumeTrue(cache != null, "no Mines cache here");
        RegionWorld w = new RegionWorld(cache);
        int[] box = {40, 190, -40, 70, 210, -10}; // the Lava Springs veins: slabs, stairs, carpet, glass, wool
        ReportReplay r = roundTrip(w::state, box);
        int differ = 0;
        for (int y = box[1]; y <= box[4]; y++) {
            for (int z = box[2]; z <= box[5]; z++) {
                for (int x = box[0]; x <= box[3]; x++) {
                    BlockState a = w.state(x, y, z);
                    if (!(a.isAir() ? r.world().state(x, y, z).isAir() : a.equals(r.world().state(x, y, z)))) {
                        differ++;
                    }
                }
            }
        }
        assertEquals(0, differ, "blocks that did not survive the round trip");
    }

    private static ReportReplay roundTrip(ReportSnapshot.StateAt fn, int[] box) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("player: 1.50 65.00 1.50 yaw 0.0 pitch 0.0");
        lines.add("== replay: stats ==");
        lines.add("stats: movement speed 0.12000, jump boost 0");
        lines.add("== replay: path ==");
        lines.add("== replay: blocks ==");
        lines.addAll(ReportSnapshot.blocks(null, box, fn));
        Path f = Files.createTempFile("replay", ".txt");
        try {
            Files.write(f, lines, StandardCharsets.UTF_8);
            return ReportReplay.read(f);
        } finally {
            Files.deleteIfExists(f);
        }
    }

    /** Every kept fixture walks the way it says: {@code arrives} or {@code fails}. */
    @Test
    void fixtures() throws Exception {
        Path dir = Path.of("src/test/resources/replays");
        if (!Files.isDirectory(dir)) {
            dir = Path.of("../../src/test/resources/replays"); // run from versions/<v>
        }
        Assumptions.assumeTrue(Files.isDirectory(dir), "no replay fixtures");
        List<String> wrong = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".txt")).sorted().toList()) {
                ReportReplay r = ReportReplay.read(f);
                SimWalk.Result res = replay(r);
                boolean arrives = "arrives".equals(r.expect());
                System.out.println("[replay] " + r.name() + " (expect " + r.expect() + "): " + res);
                if (res.arrived() != arrives) {
                    wrong.add(r.name() + " expected " + r.expect() + ", " + res);
                }
            }
        }
        assertTrue(wrong.isEmpty(), "replays that changed: " + wrong
                + " (a fixed bug: flip its fixture to 'expect: arrives')");
    }

    /**
     * Steps round a corner, then a tall climb: aimed past the middle of the last step, into the wall it climbs, the
     * player slid along the corner for ten seconds. From anywhere along that corner it goes up without that.
     */
    @Test
    void aStepBeforeATallClimbIsNotPushedPast() throws Exception {
        Path dir = Path.of("src/test/resources/replays");
        ReportReplay r = ReportReplay.read((Files.isDirectory(dir) ? dir : Path.of("../../src/test/resources/replays"))
                .resolve("tall-climb-after-corner-step.txt"));
        List<String> slow = new ArrayList<>();
        for (double x = 596.5; x < 597.35; x += 0.1) {
            for (float yaw = -140; yaw <= -90; yaw += 10) {
                SimWalk.Result res = SimWalk.walk(r.world(), r.remainingPath(), r.stats(), MAX_TICKS,
                        new net.minecraft.world.phys.Vec3(x, 109, 626.3), yaw);
                if (!res.arrived() || res.ticks() > 55) {
                    slow.add(String.format(java.util.Locale.ROOT, "%.1f/%.0f: %s", x, yaw, res));
                }
            }
        }
        System.out.println("[replay] corner step: " + slow.size() + " of 54 slow");
        assertTrue(slow.isEmpty(), slow.toString());
    }

    /**
     * Up steps and slabs at half a block a tick: each step was aimed at by itself and the aim eased so slowly that the player
     * ran past it, so it braked, stepped back and zigzagged all the way up.
     */
    @Test
    void stepsAndSlabsAreClimbedInOneRun() throws Exception {
        Path dir = Path.of("src/test/resources/replays");
        ReportReplay r = ReportReplay.read((Files.isDirectory(dir) ? dir : Path.of("../../src/test/resources/replays"))
                .resolve("steps-and-slabs.txt"));
        List<String> back = new ArrayList<>();
        for (double z = 595.3; z < 596.4; z += 0.1) {
            for (float yaw = -90; yaw <= -30; yaw += 10) {
                SimWalk.Result res = SimWalk.walk(r.world(), r.remainingPath(), r.stats(), MAX_TICKS,
                        new net.minecraft.world.phys.Vec3(749.6, 111, z), yaw);
                int turned = 0;
                for (int i = 2; i < res.track().size(); i++) {
                    var a = res.track().get(i - 1).subtract(res.track().get(i - 2)).multiply(1, 0, 1);
                    var b = res.track().get(i).subtract(res.track().get(i - 1)).multiply(1, 0, 1);
                    turned += a.dot(b) < 0 ? 1 : 0;
                }
                if (!res.arrived() || res.ticks() > 40 || turned > 0) {
                    back.add(String.format(java.util.Locale.ROOT, "%.1f/%.0f: %s, back %d times", z, yaw, res, turned));
                }
            }
        }
        System.out.println("[replay] steps and slabs: " + back.size() + " of 77 slow or going back");
        assertTrue(back.size() <= 15, back.toString()); // 70 before; what is left touches the block beside the first step
    }

    /**
     * Round a corner at a block a tick one comes out well beside the line on, by a wall. The point aimed at was on it right
     * beside the player: they swung round toward it and back again. Where they were each tick, as the report has it.
     */
    @Test
    void besideTheLineAfterACornerItIsJoinedFurtherOn() throws Exception {
        Path dir = Path.of("src/test/resources/replays");
        ReportReplay r = ReportReplay.read((Files.isDirectory(dir) ? dir : Path.of("../../src/test/resources/replays"))
                .resolve("late-round-a-corner.txt"));
        List<PathNode> path = r.remainingPath();
        int line = 1;
        while (path.get(line).x() != 597 || path.get(line).z() != 664) {
            line++;
        }
        double[][] at = {{582.69, 650.45, -71.1}, {583.75, 650.76, -63.1}, {584.79, 651.15, -53.9}, {585.12, 651.68, -35.2},
                {585.60, 652.38, -25.9}, {586.08, 653.22, -23.7}, {586.54, 654.14, -28.0}, {587.03, 655.09, -38.1}};
        WalkSteer steer = new WalkSteer().stats(r.stats());
        StringBuilder said = new StringBuilder();
        double most = 0;
        for (int i = 1; i < at.length; i++) {
            var pos = new net.minecraft.world.phys.Vec3(at[i][0], 84, at[i][1]);
            var v = new net.minecraft.world.phys.Vec3((at[i][0] - at[i - 1][0]) * 0.546, -0.08, (at[i][1] - at[i - 1][1]) * 0.546);
            WalkSteer.Step s = steer.steer(new WalkSteer.Body(pos, v, (float) at[i][2], true, false, false), r.world(), path, line, true);
            most = Math.max(most, Math.abs(s.headingYaw() + 49));
            said.append(String.format(java.util.Locale.ROOT, " %.0f (%s)", s.headingYaw(), steer.lastBranch));
        }
        System.out.println("[replay] late round a corner:" + said);
        assertTrue(most <= 20, "the way on is at -49:" + said);
    }

    /** {@code -Preplay=<report>}: replays one report, and with {@code -PreplayName} cuts it into a fixture. */
    @Test
    void oneReport() throws Exception {
        String file = System.getProperty("kelpie.replay");
        Assumptions.assumeTrue(file != null, "no -Preplay given");
        Path report = Path.of(file);
        ReportReplay r = ReportReplay.read(report);
        SimWalk.TRACE = Boolean.getBoolean("kelpie.walkDetail");
        SimWalk.Result res = replay(r);
        SimWalk.TRACE = false;
        System.out.println("[replay] " + r.name() + ": " + r.remainingPath().size() + " nodes from " + r.player()
                + ", stats " + r.stats() + " -> " + res);
        String name = System.getProperty("kelpie.replayName");
        if (name != null) {
            Path out = Path.of(System.getProperty("kelpie.replayOut")).resolve(name + ".txt");
            Files.createDirectories(out.getParent());
            List<String> kept = new ArrayList<>();
            kept.add("replay cut from a bug report");
            kept.add("expect: " + (res.arrived() ? "arrives" : "fails"));
            boolean inReplay = false;
            for (String line : Files.readAllLines(report, StandardCharsets.UTF_8)) {
                if (line.startsWith("player: ")) {
                    kept.add(line);
                }
                if (line.startsWith("== ")) {
                    inReplay = line.startsWith("== replay: ");
                }
                if (inReplay) {
                    kept.add(line);
                }
            }
            Files.write(out, kept, StandardCharsets.UTF_8);
            System.out.println("[replay] kept as " + out);
        }
    }

    static SimWalk.Result replay(ReportReplay r) {
        List<PathNode> path = r.remainingPath();
        Assumptions.assumeTrue(path.size() >= 2, r.name() + " has no path to replay");
        return SimWalk.walk(r.world(), path, r.stats(), MAX_TICKS, r.player(), r.yaw());
    }
}
