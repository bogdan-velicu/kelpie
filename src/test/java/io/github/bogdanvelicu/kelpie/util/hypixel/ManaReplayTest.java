package io.github.bogdanvelicu.kelpie.util.hypixel;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link ManaFit} on recorded waypoint runs that logged every mana reading: teleports (the server's answers) and
 * refusals counted in the window open when they arrive, as {@link ManaModel} does. The server sends a click's
 * teleport and later readings in order, so a reading that arrives before the answer does not include the click.
 * Every run should give the same cost (the gear did not change between them).
 */
class ManaReplayTest {
    private static final Pattern TICK = Pattern.compile("^t(\\d+) ");
    private static final Pattern MANA = Pattern.compile("\\| mana (\\d+)/(\\d+) overflow (\\d+)");

    static List<Path> runs() throws IOException {
        String dir = System.getProperty("kelpie.runs", System.getenv("APPDATA") == null ? ""
                : System.getenv("APPDATA") + "/PrismLauncher/instances/26.2 Fabric/minecraft/Kelpie/runs");
        Path runDir = Path.of(dir);
        Assumptions.assumeTrue(Files.isDirectory(runDir), "no recorded runs here");
        List<Path> out = new ArrayList<>();
        try (Stream<Path> s = Files.list(runDir)) {
            for (Path p : s.filter(p -> p.toString().endsWith(".txt")).sorted().toList()) {
                if (Files.readString(p).contains("| mana ")) {
                    out.add(p);
                }
            }
        }
        Assumptions.assumeFalse(out.isEmpty(), "no runs with mana readings");
        return out;
    }

    /** Feeds one run into {@code fit}; returns the teleports seen. */
    static int feed(Path run, ManaFit fit) throws IOException {
        int teleports = 0;
        boolean in = false;
        for (String line : Files.readAllLines(run)) {
            if (line.startsWith("== ticks")) {
                in = true;
                continue;
            }
            Matcher t = TICK.matcher(line);
            if (!in || !t.find()) {
                continue;
            }
            long ms = Long.parseLong(t.group(1)) * 50;
            if (line.contains("| server set ")) {
                fit.click(ManaModel.INSTANT, fit.readings(), ms);
                teleports++;
            }
            if (line.contains("| refused")) {
                fit.click(ManaModel.REFUSED, fit.readings(), ms);
            }
            Matcher m = MANA.matcher(line);
            if (m.find()) {
                fit.reading(ms, Integer.parseInt(m.group(1)) + Integer.parseInt(m.group(3)), Integer.parseInt(m.group(2)));
            }
        }
        return teleports;
    }

    @Test
    void everyRunAgreesOnTheCost() throws IOException {
        ManaFit all = new ManaFit(new double[] {45, 180, 0}, 10);
        List<Double> costs = new ArrayList<>();
        for (Path run : runs()) {
            ManaFit one = new ManaFit(new double[] {45, 180, 0}, 10);
            int n = feed(run, one);
            feed(run, all);
            System.out.printf(Locale.ROOT, "%s: %d teleports, cost %.1f, refused %.1f, regen %.1f/s%n",
                    run.getFileName(), n, one.cost(0), one.cost(2), one.regen());
            if (one.observed(0) >= 8) {
                costs.add(one.cost(0));
            }
        }
        System.out.printf(Locale.ROOT, "all runs: cost %.2f (%d teleports), refused %.2f (%d), regen %.2f/s%n",
                all.cost(0), all.observed(0), all.cost(2), all.observed(2), all.regen());
        for (double c : costs) {
            assertEquals(all.cost(0), c, all.cost(0) * 0.15, "a run's cost far from the others'");
        }
    }
}
