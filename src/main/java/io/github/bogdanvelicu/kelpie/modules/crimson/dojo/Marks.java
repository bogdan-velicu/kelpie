package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** When to shoot which target of Mastery. A target counts down; the later it is hit, the more it gives. */
final class Marks {
    private static final Pattern COUNTDOWN = Pattern.compile("^(\\d{1,2})[:.](\\d{1,3})$");
    /** Aim to hit with this much (ms) left on the countdown: room for a late packet or two. */
    static final int SPARE_MS = 250;
    /** From letting go of one arrow to the next fully drawn and aimed (ms). */
    static final int REDRAW_MS = 1_250;

    /** A target: how long until it is gone as shown now (ms), and how long a shot let go now takes to hit it (ms). */
    record Mark(int id, double leftMs, double shotMs) {
        /** What is left when a shot let go now hits. */
        double spare() {
            return leftMs - shotMs;
        }
    }

    private Marks() {
    }

    /** Milliseconds in a countdown "1:250", or -1. */
    static int parse(String name) {
        Matcher m = COUNTDOWN.matcher(DojoBoard.clean(name));
        if (!m.find()) {
            return -1;
        }
        int ms = Integer.parseInt(m.group(2));
        for (int i = m.group(2).length(); i < 3; i++) {
            ms *= 10;
        }
        return Integer.parseInt(m.group(1)) * 1000 + ms;
    }

    /** The target to aim at: the one gone soonest of those a shot still reaches, {@code readyMs} from now; or null. */
    static Mark pick(List<Mark> marks, double readyMs) {
        return marks.stream().filter(m -> m.spare() > readyMs).min(Comparator.comparingDouble(Mark::spare)).orElse(null);
    }

    /**
     * Whether to let go at {@code m} now: as late as is safe, but early enough that the next arrow is ready when the
     * next target is due.
     */
    static boolean due(Mark m, List<Mark> marks) {
        double wait = m.spare() - SPARE_MS;
        for (Mark o : marks) {
            if (o.id != m.id && o.spare() >= m.spare()) {
                wait = Math.min(wait, o.spare() - SPARE_MS / 2.0 - REDRAW_MS);
            }
        }
        return wait <= 25; // half a tick
    }
}
