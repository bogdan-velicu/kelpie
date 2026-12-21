package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import io.github.bogdanvelicu.kelpie.testing.RegionWorld;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link MoveSim} against real play: the waypoint runs recorded in the Mines (position, camera and keys every tick)
 * replayed on the same blocks, read from the Bobby cache. Each tick the simulator starts from where the player really
 * was and is given the keys and camera they used; where it puts them is compared with where they really were next.
 * Runs without the movement speed recorded get it fitted (the one stat Hypixel sets that the run does not hold).
 *
 * <p>Needs the Prism instance's Mines cache and runs (skipped elsewhere); {@code -Dkelpie.runs=<folder>} for others.
 */
class MoveSimReplayTest {
    /** Server teleports and other moves the player did not make: far off what any walking could do. */
    private static final double FOREIGN = 1.0;

    private static RegionWorld world;
    private static List<Path> runs;

    @BeforeAll
    static void load() throws IOException {
        Mc.boot();
        Path cache = RegionWorld.minesCache();
        String dir = System.getProperty("kelpie.runs", System.getenv("APPDATA") == null ? ""
                : System.getenv("APPDATA") + "/PrismLauncher/instances/26.2 Fabric/minecraft/Kelpie/runs");
        Path runDir = Path.of(dir);
        Assumptions.assumeTrue(cache != null && Files.isDirectory(runDir), "no Mines cache or recorded runs here");
        world = new RegionWorld(cache);
        try (Stream<Path> s = Files.list(runDir)) {
            runs = s.filter(p -> p.toString().endsWith(".txt")).sorted().toList();
        }
        Assumptions.assumeFalse(runs.isEmpty(), "no recorded runs");
    }

    /** One recorded tick; {@code server} is the velocity a server teleport left during it, when recorded. */
    record Frame(int tick, double x, double y, double z, float yaw, boolean ground, MoveSim.Keys keys, double[] server) { }

    /** The movement stats a run recorded, or null for runs from before they were. */
    static MoveSim.Stats recordedStats(Path run) throws IOException {
        for (String line : Files.readAllLines(run)) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("^stats: movement speed ([0-9.]+), jump boost (\\d+)(?:, step height ([0-9.]+))?").matcher(line);
            if (m.find()) {
                return new MoveSim.Stats(Double.parseDouble(m.group(1)), Integer.parseInt(m.group(2)),
                        m.group(3) == null ? PathSettings.STEP_HEIGHT : Float.parseFloat(m.group(3)));
            }
        }
        return null;
    }

    static List<Frame> frames(Path run) throws IOException {
        List<Frame> out = new ArrayList<>();
        boolean in = false;
        List<String> lines = Files.readAllLines(run);
        boolean sprintRecorded = lines.stream().anyMatch(l -> l.contains(" sprinting"));
        for (String line : lines) {
            if (line.startsWith("== ticks")) {
                in = true;
                continue;
            }
            if (!in || !line.startsWith("t")) {
                continue;
            }
            String[] parts = line.split(" \\| ");
            String[] f = parts[0].trim().split(" +");
            String keys = parts.length > 1 ? " " + parts[1].trim() + " " : " ";
            double[] server = null;
            for (String part : parts) {
                if (part.startsWith("server set")) {
                    String[] v = part.trim().split(" +");
                    server = new double[] {Double.parseDouble(v[6]), Double.parseDouble(v[7]), Double.parseDouble(v[8])};
                }
            }
            // Older runs did not record sprinting: the player held it (toggled) whenever going forward.
            boolean sprint = !sprintRecorded || parts[0].contains(" sprinting");
            out.add(new Frame(Integer.parseInt(f[0].substring(1)), Double.parseDouble(f[1]), Double.parseDouble(f[2]),
                    Double.parseDouble(f[3]), Float.parseFloat(f[5]), f[8].equals("ground"),
                    new MoveSim.Keys(keys.contains(" W "), keys.contains(" S "), keys.contains(" A "),
                            keys.contains(" D "), keys.contains(" JUMP "), keys.contains(" SNEAK "), sprint),
                    server));
        }
        return out;
    }

    /**
     * One run's one-step errors with these stats: [ticks scored, within 0.03, within 0.1, worst, mean, ticks right
     * after a teleport, of those within 0.1]. The tick after a teleport is counted apart unless the run recorded the
     * velocity the teleport left (older runs did not, and Hypixel does not always stop the player).
     */
    static double[] score(List<Frame> frames, MoveSim.Stats stats, List<String> worst) {
        MoveSim sim = null;
        boolean fresh = false;
        int afterTeleport = 0;
        int afterNear = 0;
        int scored = 0;
        int close = 0;
        int near = 0;
        double max = 0;
        double sum = 0;
        for (int i = 1; i < frames.size(); i++) {
            Frame prev = frames.get(i - 1);
            Frame now = frames.get(i);
            if (sim == null) {
                sim = new MoveSim(world, stats, prev.x, prev.y, prev.z);
                sim.onGround = prev.ground;
                if (prev.server != null) {
                    sim.velocity(prev.server[0], prev.server[1], prev.server[2]);
                    fresh = false;
                }
                if (sim.onGround) {
                    sim.settle(0.006);
                }
            }
            sim.tick(now.keys, now.yaw);
            double err = Math.sqrt(sq(sim.x - now.x) + sq(sim.y - now.y) + sq(sim.z - now.z));
            if (err > FOREIGN || now.server != null) {
                sim = null; // a teleport or the server setting the position: start again from here
                fresh = true;
                continue;
            }
            if (fresh) {
                fresh = false;
                afterTeleport++;
                afterNear += err <= 0.1 ? 1 : 0;
                sim.anchor(now.x, now.y, now.z, prev.x, prev.y, prev.z);
                sim.onGround = now.ground;
                if (now.ground) {
                    sim.settle(0.006);
                }
                continue;
            }
            scored++;
            close += err <= 0.03 ? 1 : 0;
            near += err <= 0.1 ? 1 : 0;
            sum += err;
            if (err > max) {
                max = err;
            }
            if (worst != null && err > 0.1) {
                worst.add(String.format(Locale.ROOT, "t%d %s sim %.3f %.3f %.3f real %.2f %.2f %.2f (%.3f)",
                        now.tick, now.keys, sim.x, sim.y, sim.z, now.x, now.y, now.z, err));
            }
            sim.anchor(now.x, now.y, now.z, prev.x, prev.y, prev.z);
            sim.onGround = now.ground;
            if (now.ground) {
                sim.settle(0.006);
            }
        }
        return new double[] {scored, close, near, max, scored == 0 ? 0 : sum / scored, afterTeleport, afterNear};
    }

    private static double sq(double d) {
        return d * d;
    }

    /** The movement speed, then the jump boost, that explain the run best (speed from vanilla up to Hypixel's cap). */
    static MoveSim.Stats fit(List<Frame> frames) {
        double bestSpeed = 0.1;
        double bestErr = Double.MAX_VALUE;
        for (double speed = 0.1; speed <= 0.62; speed += 0.01) {
            double err = score(frames, new MoveSim.Stats(speed, 0), null)[4];
            if (err < bestErr) {
                bestErr = err;
                bestSpeed = speed;
            }
        }
        int bestJump = 0;
        for (int jump = 1; jump <= 8; jump++) {
            double err = score(frames, new MoveSim.Stats(bestSpeed, jump), null)[4];
            if (err < bestErr) {
                bestErr = err;
                bestJump = jump;
            }
        }
        return new MoveSim.Stats(bestSpeed, bestJump);
    }

    @Test
    void movesLikeTheRecordedPlayer() throws IOException {
        long start = System.nanoTime();
        int total = 0;
        int close = 0;
        int near = 0;
        for (Path run : runs) {
            List<Frame> frames = frames(run);
            MoveSim.Stats recorded = recordedStats(run);
            MoveSim.Stats stats = recorded != null ? recorded : fit(frames);
            List<String> worst = new ArrayList<>();
            double[] r = score(frames, stats, worst);
            total += (int) r[0];
            close += (int) r[1];
            near += (int) r[2];
            System.out.printf(Locale.ROOT, "%-50s speed %.2f%s jump %d | %4d ticks, %5.1f%% within 3 cm, %5.1f%% within 10 cm, mean %.3f, worst %.2f | after teleports %d/%d%n",
                    run.getFileName(), stats.speed(), recorded != null ? "" : " (fitted)", stats.jumpBoost(), (int) r[0],
                    100 * r[1] / r[0], 100 * r[2] / r[0], r[4], r[3], (int) r[6], (int) r[5]);
            worst.stream().limit(6).forEach(w -> System.out.println("    " + w));
        }
        System.out.printf(Locale.ROOT, "all runs: %d ticks, %.1f%% within 3 cm, %.1f%% within 10 cm (%d ms)%n",
                total, 100.0 * close / total, 100.0 * near / total, (System.nanoTime() - start) / 1_000_000);
        assertTrue(near >= total * 0.95, "the simulator should put the player within 10 cm of the real move almost every tick");
    }
}
