package io.github.bogdanvelicu.kelpie.modules.slayer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * How far the quest is, and whether the boss is on its way. The sidebar's "19/32 Kills" is always the same Combat XP, divided
 * by what the mob killed last gives: "17/31" and "2/4" can follow each other. So only its share of the whole is used, with
 * what was killed since. That is a unit or so off, too little to stop farming for: only what the game lets the player hear
 * ({@link SpawnSigns}) says that the boss is coming.
 */
final class SpawnWatch {
    /** Combat XP each tier asks for. */
    private static final double[] TOTAL = {2_750, 6_600, 11_000, 22_000};
    /** Combat XP of each mob, as the sidebar's goals say. Others count as an ordinary one. */
    private static final double ORDINARY = 687;
    private static final Map<String, Double> WORTH = new LinkedHashMap<>();

    static {
        WORTH.put("Voidling Radical", 5_500.0);
        WORTH.put("Voidling Extremist", 1_158.0);
        WORTH.put("Voidling Fanatic", ORDINARY);
    }

    /** A sidebar with a goal from this on counts the XP itself. */
    private static final double COUNTS_XP = 1_000;
    /** The sidebar has a kill by now (ms). */
    private static final long COUNTED = 4_000;
    /** The sidebar may go up just before the mob is seen dead (ms). */
    private static final long BEFORE = 700;
    /** After the last sign of the boss it is waited for this long (ms): they are repeated until it is there. */
    static final long WAITS = 500;
    /** With more ordinary kills than this to go, what was heard was for somebody else's: nothing counts for more. */
    private static final int MANY = 12;

    private record Kill(double worth, long at) {
    }

    private final List<Kill> kills = new ArrayList<>();
    private double total;
    private double xp;
    private double rose;
    private long roseAt = Long.MIN_VALUE / 2;
    private long toldAt = Long.MIN_VALUE / 2;

    void reset() {
        toldAt = Long.MIN_VALUE / 2;
        kills.clear();
        total = 0;
        xp = 0;
        roseAt = Long.MIN_VALUE / 2;
    }

    /** What the sidebar shows; each tick. */
    void sidebar(double done, double goal, int tier, long now) {
        kills.removeIf(k -> now - k.at > COUNTED);
        if (goal <= 0) {
            return;
        }
        double all = goal >= COUNTS_XP ? goal : TOTAL[tier < 1 || tier > 4 ? 3 : tier - 1];
        double shown = all * done / goal;
        if (total != all || shown < xp - all / goal) { // the first look, or another quest
            total = all;
            xp = shown;
            return;
        }
        if (shown > xp) { // a little less is the same, rounded down in a larger unit
            double left = shown - xp;
            roseAt = now;
            while (!kills.isEmpty() && left >= kills.getFirst().worth / 2) {
                left -= kills.removeFirst().worth;
            }
            rose = Math.max(0, left);
            xp = shown;
        }
    }

    /** The player killed the mob with this tag, or their miniboss died. */
    void killed(String tag, long now) {
        double worth = WORTH.entrySet().stream().filter(e -> tag.contains(e.getKey())).map(Map.Entry::getValue).findFirst().orElse(ORDINARY);
        if (now - roseAt <= BEFORE && rose >= worth / 2) { // counted already
            rose -= worth;
            return;
        }
        kills.add(new Kill(worth, now));
    }

    /** The game lets a boss be heard that comes where the player's last mob died. True when that is news. */
    boolean told(long now) {
        if (total > 0 && left() > MANY * ORDINARY) {
            return false;
        }
        boolean news = !due(now);
        toldAt = now;
        return news;
    }

    private double left() {
        return total - xp - kills.stream().mapToDouble(Kill::worth).sum();
    }

    /** The boss comes at any moment. */
    boolean due(long now) {
        return now - toldAt <= WAITS;
    }

    /** Ordinary kills until the boss, about, or -1 while that is not known. */
    int killsLeft() {
        return total <= 0 ? -1 : (int) Math.max(0, Math.ceil(left() / ORDINARY - 0.1));
    }
}
