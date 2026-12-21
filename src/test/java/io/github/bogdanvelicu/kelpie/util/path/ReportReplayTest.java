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
