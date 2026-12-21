package io.github.bogdanvelicu.kelpie.util.feedback;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/** The outcome records summed up ({@code /kelpie stats}): per kind, how often it worked and why it didn't. */
public final class AttemptStats {
    private AttemptStats() { }

    /** The records of the last {@code days} days (today included). */
    public static List<String> read(Path dir, int days, LocalDate today) {
        List<String> lines = new ArrayList<>();
        for (int d = days - 1; d >= 0; d--) {
            Path f = Attempts.file(dir, today.minusDays(d));
            if (Files.exists(f)) {
                try {
                    lines.addAll(Files.readAllLines(f, StandardCharsets.UTF_8));
                } catch (IOException ignored) {
                    // a file being written or unreadable: skipped
                }
            }
        }
        return lines;
    }

    /** The newest {@code n} automatic report file names in {@code autoDir}. */
    public static List<String> newestReports(Path autoDir, int n) {
        if (!Files.isDirectory(autoDir)) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(autoDir)) {
            return s.map(p -> p.getFileName().toString()).filter(f -> f.endsWith(".txt"))
                    .sorted(Comparator.reverseOrder()).limit(n).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private static final class Kind {
        int total;
        int ok;
        final List<Long> ms = new ArrayList<>();
        final Map<String, Integer> causes = new LinkedHashMap<>();
    }

    /** Lines for chat: per kind, total, share that worked, median time and the top three causes of the rest. */
    public static List<String> summarise(List<String> records) {
        Map<String, Kind> kinds = new TreeMap<>();
        Map<String, Integer> failedAreas = new LinkedHashMap<>();
        for (String line : records) {
            JsonObject o;
            try {
                o = JsonParser.parseString(line).getAsJsonObject();
            } catch (RuntimeException e) {
                continue;
            }
            if (!o.has("kind") || !o.has("outcome")) {
                continue;
            }
            Kind k = kinds.computeIfAbsent(o.get("kind").getAsString(), x -> new Kind());
            k.total++;
            String outcome = o.get("outcome").getAsString();
            if (o.has("ms")) {
                k.ms.add(o.get("ms").getAsLong());
            }
            if (outcome.equals("OK")) {
                k.ok++;
            } else if (!outcome.equals("ABANDONED")) {
                String cause = o.has("cause") ? shortCause(o.get("cause").getAsString()) : outcome.toLowerCase(Locale.ROOT);
                k.causes.merge(cause, 1, Integer::sum);
                if (o.has("area")) {
                    failedAreas.merge(o.get("area").getAsString(), 1, Integer::sum);
                }
            }
        }
        List<String> out = new ArrayList<>();
        if (kinds.isEmpty()) {
            out.add("no records yet");
            return out;
        }
        kinds.forEach((name, k) -> {
            List<Long> sorted = k.ms.stream().sorted().toList();
            long median = sorted.isEmpty() ? 0 : sorted.get(sorted.size() / 2);
            StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "%s %d, %d%% ok, median %.1f s", name, k.total,
                    Math.round(100.0 * k.ok / k.total), median / 1000.0));
            top(k.causes, 3).forEach(e -> sb.append(" | ").append(e.getKey()).append(" ×").append(e.getValue()));
            out.add(sb.toString());
        });
        if (!failedAreas.isEmpty()) {
            StringBuilder sb = new StringBuilder("most failures:");
            top(failedAreas, 3).forEach(e -> sb.append(" ").append(e.getKey()).append(" ×").append(e.getValue()));
            out.add(sb.toString());
        }
        return out;
    }

    /** A cause without its free-text tail ("unreachable: 4 stand spots failed" -> "unreachable"). */
    static String shortCause(String cause) {
        int i = cause.indexOf(':');
        String c = i < 0 ? cause : cause.substring(0, i);
        int paren = c.indexOf(" (");
        return (paren < 0 ? c : c.substring(0, paren)).trim();
    }

    private static List<Map.Entry<String, Integer>> top(Map<String, Integer> m, int n) {
        return m.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(n).toList();
    }
}
