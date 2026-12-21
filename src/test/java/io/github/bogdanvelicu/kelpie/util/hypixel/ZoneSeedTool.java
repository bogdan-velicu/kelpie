package io.github.bogdanvelicu.kelpie.util.hypixel;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Writes the shipped Mines zone map from bug reports ({@code -PzoneSeed=<their folder>}): a report logs the action
 * bar's zone ({@code ⏣ Upper Mines}) when it changes and the player's position every tick, so each tick between two
 * showings of the same zone is a position in that zone. Ticks between showings of different zones are skipped (the
 * crossing is somewhere in between). Only reports made in the Dwarven Mines.
 */
class ZoneSeedTool {
    /** The action bar's zone, as the report writes it: the location glyph, a colour code, the name. */
    static final Pattern ZONE = Pattern.compile("\\\\uE067 \\\\u00A7[0-9a-f]([A-Za-z' ]+?) *(?:\\\\u|$)");
    static final Pattern EVENT = Pattern.compile("^\\S+ t(\\d+) \\[actionbar\\] layout: .* -> (.*)$");
    /** Zones of other islands that show up when a report spans a warp ("Village" is the Hub's). */
    static final java.util.Set<String> NOT_MINES = java.util.Set.of("Village");
    static final Pattern TICK = Pattern.compile("^t(\\d+) (-?\\d+\\.\\d+) (-?\\d+\\.\\d+) (-?\\d+\\.\\d+) ");

    @Test
    void seed() throws IOException {
        String dir = System.getProperty("kelpie.zoneSeed");
        Assumptions.assumeTrue(dir != null, "-PzoneSeed=<folder of bug reports> to run");
        ZoneMap map = new ZoneMap("Dwarven Mines");
        int reports = 0;
        int labelled = 0;
        List<Path> files;
        try (Stream<Path> s = Files.list(Path.of(dir))) {
            files = s.filter(p -> p.getFileName().toString().endsWith(".txt")).sorted().toList();
        }
        for (Path f : files) {
            List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
            if (lines.stream().noneMatch(l -> l.startsWith("area: Dwarven Mines"))) {
                continue;
            }
            reports++;
            TreeMap<Integer, String> shown = new TreeMap<>(); // tick -> zone the action bar showed
            Map<Integer, int[]> at = new HashMap<>();
            for (String l : lines) {
                Matcher e = EVENT.matcher(l);
                if (e.matches()) {
                    Matcher z = ZONE.matcher(e.group(2));
                    if (z.find() && !NOT_MINES.contains(z.group(1).strip())) {
                        shown.put(Integer.parseInt(e.group(1)), z.group(1).strip());
                    }
                    continue;
                }
                Matcher t = TICK.matcher(l);
                if (t.find()) {
                    at.put(Integer.parseInt(t.group(1)), new int[] {(int) Math.floor(Double.parseDouble(t.group(2))),
                            (int) Math.floor(Double.parseDouble(t.group(3))), (int) Math.floor(Double.parseDouble(t.group(4)))});
                }
            }
            for (Map.Entry<Integer, int[]> e : at.entrySet()) {
                var before = shown.floorEntry(e.getKey());
                var after = shown.ceilingEntry(e.getKey());
                if (before != null && after != null && before.getValue().equals(after.getValue())) {
                    int[] p = e.getValue();
                    map.put(p[0], p[1], p[2], before.getValue(), 0);
                    labelled++;
                }
            }
        }
        Path out = Path.of(System.getProperty("kelpie.zoneSeedOut"));
        Files.createDirectories(out.getParent());
        try (Writer w = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
            map.write(w, map.cells());
        }
        Map<String, Integer> per = new TreeMap<>();
        map.cells().forEach((k, v) -> per.merge(map.name(v), 1, Integer::sum));
        System.out.printf("[zones] %d reports, %d ticks placed, %d cells -> %s%n  %s%n", reports, labelled, map.size(), out, per);
    }
}
