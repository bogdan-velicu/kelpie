package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.RegionWorld;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The Instant Transmission landing model against every recorded click the server answered with a teleport: does the
 * model, from where the server thought the player was, land in the block the server put them in? Prints the match
 * rate for each guess at the click's start point, the fitted range, and how the misses are off, so the model can be
 * corrected from evidence. Needs the Prism Mines cache and runs, like {@link MoveSimReplayTest}.
 */
class TransmissionReplayTest {
    private static RegionWorld world;
    private static List<Path> runs;

    @BeforeAll
    static void load() throws IOException {
        Path cache = RegionWorld.minesCache();
        String dir = System.getProperty("kelpie.runs", System.getenv("APPDATA") == null ? ""
                : System.getenv("APPDATA") + "/PrismLauncher/instances/26.2 Fabric/minecraft/Kelpie/runs");
        Path runDir = Path.of(dir);
        Assumptions.assumeTrue(cache != null && Files.isDirectory(runDir), "no Mines cache or recorded runs here");
        world = new RegionWorld(cache);
        try (Stream<Path> s = Files.list(runDir)) {
            runs = s.filter(p -> p.toString().endsWith(".txt")).sorted().toList();
        }
    }

    private static final Pattern FRAME = Pattern.compile(
            "^t(\\d+) (-?[\\d.]+) (-?[\\d.]+) (-?[\\d.]+) yaw (-?[\\d.]+) pitch (-?[\\d.]+) (ground|air)");
    private static final Pattern SET = Pattern.compile("server set (-?[\\d.]+) (-?[\\d.]+) (-?[\\d.]+)");

    /** A click the server answered: the frames' view of it, and the landing. */
    record Click(String run, int tick, double[] pos, double[] prevPos, double[] lastLanding, int sinceLanding,
                 float yaw, float pitch, double[] landed, Click before) { }

    static List<Click> clicks() throws IOException {
        List<Click> out = new ArrayList<>();
        for (Path run : runs) {
            List<String> lines = Files.readAllLines(run);
            ArrayDeque<Object[]> pending = new ArrayDeque<>();
            Click last = null;
            double[] prev = null;
            double[] landing = null;
            int landingTick = -1000;
            for (String line : lines) {
                Matcher m = FRAME.matcher(line);
                if (!m.find()) {
                    continue;
                }
                int t = Integer.parseInt(m.group(1));
                double[] pos = {Double.parseDouble(m.group(2)), Double.parseDouble(m.group(3)),
                        Double.parseDouble(m.group(4))};
                float yaw = Float.parseFloat(m.group(5));
                float pitch = Float.parseFloat(m.group(6));
                while (!pending.isEmpty() && t - (int) pending.peekFirst()[0] > 8) {
                    pending.removeFirst();
                }
                Matcher s = SET.matcher(line);
                if (s.find()) {
                    double[] to = {Double.parseDouble(s.group(1)), Double.parseDouble(s.group(2)),
                            Double.parseDouble(s.group(3))};
                    Object[] c = pending.pollFirst();
                    if (c != null) {
                        last = new Click(run.getFileName().toString(), (int) c[0], (double[]) c[1], (double[]) c[2],
                                (double[]) c[3], (int) c[0] - (int) c[4], (float) c[5], (float) c[6], to, last);
                        out.add(last);
                    }
                    landing = to;
                    landingTick = t;
                }
                if (line.contains("USE pressed")) {
                    // The click went out on this tick, with the look the frame shows. The frame's position is after
                    // this tick's movement (and after any teleport arriving this tick): the previous frame's is
                    // what the server had.
                    pending.addLast(new Object[] {t, pos, prev, landing, landingTick, yaw, pitch});
                }
                prev = pos;
            }
        }
        return out;
    }

    private static int[] predict(double[] from, float yaw, float pitch, double range) {
        Transmission.Free g = (x, y, z) -> (BlockClass.of(world.state(x, y, z)) & BlockClass.PASSABLE) != 0;
        return Transmission.hop(g, from[0], from[1], from[2], Transmission.dir(yaw, pitch), range);
    }

    private static boolean same(int[] l, double[] landed) {
        return l[0] == (int) Math.floor(landed[0]) && l[1] == (int) Math.floor(landed[1] + 1e-6)
                && l[2] == (int) Math.floor(landed[2]);
    }

    @Test
    void landingsMatchTheServer() throws IOException {
        List<Click> clicks = clicks();
        Assumptions.assumeTrue(clicks.size() >= 20, "too few recorded teleports");
        int centred = 0;
        for (Click c : clicks) {
            double fx = c.landed[0] - Math.floor(c.landed[0]);
            double fz = c.landed[2] - Math.floor(c.landed[2]);
            if (Math.abs(fx - 0.5) < 1e-3 && Math.abs(fz - 0.5) < 1e-3) {
                centred++;
            }
        }
        System.out.printf(Locale.ROOT, "%d answered clicks in %d runs; landings centred in their block: %d (%.0f%%)%n",
                clicks.size(), runs.size(), centred, 100.0 * centred / clicks.size());
        String[] names = {"previous frame", "click frame", "last landing if recent, else previous frame",
                "previous click's landing if that click was recent, else previous frame"};
        double bestRate = 0;
        for (int h = 0; h < names.length; h++) {
            for (int range = 8; range <= 12; range++) {
                int hit = 0;
                for (Click c : clicks) {
                    double[] from = from(c, h);
                    if (from != null && same(predict(from, c.yaw, c.pitch, range), c.landed)) {
                        hit++;
                    }
                }
                double rate = (double) hit / clicks.size();
                bestRate = Math.max(bestRate, rate);
                System.out.printf(Locale.ROOT, "  start at %s, range %d: %d/%d exact (%.0f%%)%n", names[h], range, hit,
                        clicks.size(), 100 * rate);
            }
        }
        // The misses of the last hypothesis at range 12, to see how they are off.
        int shown = 0;
        int[] distHist = new int[6];
        for (Click c : clicks) {
            double[] from = from(c, 3);
            int[] l = predict(from, c.yaw, c.pitch, 8);
            if (same(l, c.landed)) {
                continue;
            }
            double d = Math.sqrt(sq(l[0] + 0.5 - c.landed[0]) + sq(l[1] - c.landed[1]) + sq(l[2] + 0.5 - c.landed[2]));
            distHist[Math.min(5, (int) d)]++;
            if (shown++ < 25) {
                System.out.printf(Locale.ROOT, "  miss %s t%d from %.2f %.2f %.2f (landed %d ago) yaw %.1f pitch %.1f:"
                                + " model %d %d %d%s, server %.2f %.2f %.2f%n", c.run.substring(4, 19), c.tick,
                        from[0], from[1], from[2], c.sinceLanding, c.yaw, c.pitch, l[0], l[1], l[2],
                        l[3] == 1 ? " (blocked)" : "", c.landed[0], c.landed[1], c.landed[2]);
            }
        }
        System.out.printf(Locale.ROOT, "  misses by distance (blocks): <1 %d, 1-2 %d, 2-3 %d, 3-4 %d, 4-5 %d, 5+ %d%n",
                distHist[0], distHist[1], distHist[2], distHist[3], distHist[4], distHist[5]);
        // Planning flights on this model needs it to predict nearly every landing.
        org.junit.jupiter.api.Assertions.assertTrue(bestRate >= 0.9,
                String.format(Locale.ROOT, "landing model exact on only %.0f%% of recorded clicks", 100 * bestRate));
    }

    private static double[] from(Click c, int hypothesis) {
        return switch (hypothesis) {
            case 0 -> c.prevPos != null ? c.prevPos : c.pos;
            case 1 -> c.pos;
            case 3 -> c.before != null && c.tick - c.before.tick <= CHAIN_TICKS ? c.before.landed
                    : c.prevPos != null ? c.prevPos : c.pos;
            default -> c.lastLanding != null && c.sinceLanding <= 6 ? c.lastLanding : c.prevPos != null ? c.prevPos : c.pos;
        };
    }

    /** A click this soon after the one before reaches the server after that one moved the player there. */
    static final int CHAIN_TICKS = Integer.getInteger("kelpie.chainTicks", 6);

    private static double sq(double d) {
        return d * d;
    }
}
