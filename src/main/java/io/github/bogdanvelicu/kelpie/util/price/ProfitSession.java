package io.github.bogdanvelicu.kelpie.util.price;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.function.Function;

/**
 * The items gained since a start and what they are worth. Time counts while items keep coming: a pause longer than
 * {@value #IDLE_CAP_MS} ms counts as that long, so standing around doesn't lower the rate. Knows nothing of Minecraft.
 */
public final class ProfitSession {
    static final long IDLE_CAP_MS = 60_000;
    /** Keys of items known by name only (from the sack message), until a name resolves to an id. */
    static final String NAME = "name:";

    /** One item: its id (or name), how many, and their worth (NaN with no price). */
    public record Line(String item, long count, double worth) { }

    /** Everything priced: the lines by worth, the total, coins per hour (NaN before a minute), and items with no price. */
    public record Summary(List<Line> lines, double total, double perHour, long activeMs, int unpriced) { }

    private final Map<String, Long> counts = new LinkedHashMap<>();
    private long active;
    private long last = -1;

    /** {@code count} more of {@code item} at {@code now} (ms); {@code byName}: the item is a display name. */
    public void gain(String item, long count, boolean byName, long now) {
        if (count == 0 || item.startsWith("minecraft:")) {
            return;
        }
        if (last >= 0) {
            active += Math.min(Math.max(0, now - last), IDLE_CAP_MS);
        }
        last = now;
        counts.merge(byName ? NAME + item : item, count, Long::sum);
    }

    public long activeMs(long now) {
        return last < 0 ? 0 : active + Math.min(Math.max(0, now - last), IDLE_CAP_MS);
    }

    public boolean isEmpty() {
        return counts.isEmpty();
    }

    /**
     * Prices everything: {@code idOf} turns a sack name into an id (null when not known yet), {@code price} gives one
     * item's worth.
     */
    public Summary summary(long now, Function<String, String> idOf, Function<String, OptionalDouble> price) {
        Map<String, Long> byItem = new LinkedHashMap<>();
        counts.forEach((key, n) -> {
            String item = key;
            if (key.startsWith(NAME)) {
                String id = idOf.apply(key.substring(NAME.length()));
                item = id != null ? id : key;
            }
            byItem.merge(item, n, Long::sum);
        });
        List<Line> lines = new ArrayList<>();
        double total = 0;
        int unpriced = 0;
        for (Map.Entry<String, Long> e : byItem.entrySet()) {
            if (e.getValue() == 0) {
                continue;
            }
            OptionalDouble p = e.getKey().startsWith(NAME) ? OptionalDouble.empty() : price.apply(e.getKey());
            double worth = p.isPresent() ? p.getAsDouble() * e.getValue() : Double.NaN;
            if (p.isPresent()) {
                total += worth;
            } else {
                unpriced++;
            }
            lines.add(new Line(e.getKey(), e.getValue(), worth));
        }
        lines.sort(Comparator.comparingDouble((Line l) -> Double.isNaN(l.worth()) ? Double.NEGATIVE_INFINITY : l.worth())
                .reversed());
        long ms = activeMs(now);
        double perHour = ms < 60_000 ? Double.NaN : total / (ms / 3_600_000.0);
        return new Summary(lines, total, perHour, ms, unpriced);
    }

    /** Coins as 950, 12.3k, 4.56M or 1.2B. */
    public static String coins(double v) {
        double a = Math.abs(v);
        if (a >= 1e9) {
            return String.format(java.util.Locale.ROOT, "%.2fB", v / 1e9);
        }
        if (a >= 1e6) {
            return String.format(java.util.Locale.ROOT, "%.2fM", v / 1e6);
        }
        if (a >= 1e3) {
            return String.format(java.util.Locale.ROOT, "%.1fk", v / 1e3);
        }
        return String.format(java.util.Locale.ROOT, "%.0f", v);
    }
}
