package io.github.bogdanvelicu.kelpie.modules.fishing;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Watches one cast: whether the bobber came to rest in a liquid, and when a fish bites. Call {@link #update} every tick
 * the bobber is out. Hypixel shows a countdown on an armor stand by the bobber that turns into "!!!" at the bite. For a
 * cast where no countdown was seen, a sudden dip of the resting bobber counts, in water only: vanilla does not know
 * lava, so there the client lets the bobber sink between the server's corrections, which looks like a dip all the time.
 */
final class BiteWatch {
    enum Liquid { NONE, WATER, LAVA }

    /** What a tag by the bobber says. */
    enum Reading { COUNTDOWN, BITE, OTHER }

    /** An armor stand with a name; {@code text} without colours. */
    record Tag(int id, double x, double y, double z, String text) {
    }

    /** A tag this far (blocks) sideways, below and above the bobber can be its countdown. */
    static final double TAG_SIDE = 1.5, TAG_BELOW = 1.5, TAG_ABOVE = 3;
    /** In water the bobber rests once it moved no more than this (blocks) up and down over {@link #WATER_TICKS}. */
    static final double REST_RANGE = 0.15;
    static final int WATER_TICKS = 10;
    /** In lava its height never rests on the client, so being in lava this long has to do. */
    static final int LAVA_TICKS = 20;
    /** A bite pulls the bobber at least 0.24 blocks down in the first tick; waves move it a few hundredths. */
    static final double DIP = 0.2;

    private static final Pattern COUNTDOWN = Pattern.compile("\\d{1,2}([.,]\\d{1,2})?\\s?s?");
    private static final Pattern BITE = Pattern.compile("!{3,}");

    private final Set<Integer> stale = new HashSet<>();
    private final Deque<Double> heights = new ArrayDeque<>();
    private int lavaTicks;
    private boolean settled;
    private boolean sawTimer;
    private String why = "";

    /** A new cast; {@code now} are the tags in the world, of which one may still show the last cast's "!!!". */
    BiteWatch(Collection<Tag> now) {
        for (Tag t : now) {
            if (read(t.text) == Reading.BITE) {
                stale.add(t.id);
            }
        }
    }

    static Reading read(String text) {
        String t = text.strip();
        return BITE.matcher(t).matches() ? Reading.BITE
                : COUNTDOWN.matcher(t).matches() ? Reading.COUNTDOWN : Reading.OTHER;
    }

    /**
     * One tick with the bobber at x, y, z; {@code others} are other players' bobbers ({x, y, z} each). Whether a fish
     * is on the hook now; it stays true for as long as the tag shows it.
     */
    boolean update(double x, double y, double z, Liquid liquid, List<Tag> tags, List<double[]> others) {
        Tag tag = tagOf(x, y, z, tags, others);
        Reading reading = tag == null ? Reading.OTHER : read(tag.text);
        if (reading != Reading.OTHER) {
            sawTimer = true;
            settled = true; // the server only counts down for a bobber that is fishing
        }
        boolean dip = dipped(y, liquid);
        if (reading == Reading.BITE) {
            why = String.format(java.util.Locale.ROOT, "tag '%s' at %+.2f %+.2f %+.2f from the bobber", tag.text.strip(),
                    tag.x - x, tag.y - y, tag.z - z);
            return true;
        }
        return dip && !sawTimer;
    }

    private boolean dipped(double y, Liquid liquid) {
        lavaTicks = liquid == Liquid.LAVA ? lavaTicks + 1 : 0;
        settled |= lavaTicks >= LAVA_TICKS;
        if (liquid != Liquid.WATER) {
            heights.clear();
            return false;
        }
        boolean dip = false;
        if (heights.size() == WATER_TICKS) {
            double min = heights.stream().mapToDouble(h -> h).min().orElse(y);
            double max = heights.stream().mapToDouble(h -> h).max().orElse(y);
            double mean = heights.stream().mapToDouble(h -> h).average().orElse(y);
            if (max - min <= REST_RANGE) {
                settled = true;
                dip = mean - y >= DIP;
                if (dip) {
                    why = String.format(java.util.Locale.ROOT, "dipped %.2f blocks, no countdown seen", mean - y);
                }
            }
            heights.removeFirst();
        }
        heights.addLast(y);
        return dip;
    }

    /** The countdown or "!!!" nearest the bobber that is not nearer to somebody else's, or null. */
    private Tag tagOf(double x, double y, double z, List<Tag> tags, List<double[]> others) {
        Tag best = null;
        double bestD = Double.MAX_VALUE;
        for (Tag t : tags) {
            Reading r = read(t.text);
            if (r != Reading.BITE) {
                stale.remove(t.id);
            }
            if (r == Reading.OTHER || stale.contains(t.id) || Math.hypot(t.x - x, t.z - z) > TAG_SIDE
                    || t.y < y - TAG_BELOW || t.y > y + TAG_ABOVE) {
                continue;
            }
            // Sideways only: how high the tag floats is the same for everybody.
            double d = Math.hypot(t.x - x, t.z - z);
            if (d < bestD && others.stream().noneMatch(o -> Math.hypot(t.x - o[0], t.z - o[2]) < d)) {
                best = t;
                bestD = d;
            }
        }
        return best;
    }

    /** Whether the bobber came to rest in a liquid at some time in this cast. */
    boolean settled() {
        return settled;
    }

    /** Whether a countdown or "!!!" was seen in this cast. */
    boolean sawTimer() {
        return sawTimer;
    }

    /** What told of the last bite, for the log. */
    String why() {
        return why;
    }
}
