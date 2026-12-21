package io.github.bogdanvelicu.kelpie.util.feedback;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Trouble a walk can notice while it runs, each reported once per walk: walking backwards ({@value #BACK_TICKS} ticks
 * with S held), going round in a loop (a path node entered {@value #LOOP_ENTRIES} times) and re-planning over and
 * over (more than {@value #MAX_REPLANS} re-plans within a minute). A loop is counted by the node's position, not its
 * number in the path: the climb loops seen so far re-planned each time and headed for the same ledge again.
 */
public final class WalkChecks {
    static final int BACK_TICKS = 20;
    static final int LOOP_ENTRIES = 3;
    static final int MAX_REPLANS = 6;
    static final long REPLAN_WINDOW_MS = 60_000;

    public static final String BACKWARDS = "walk_backwards";
    public static final String NODE_LOOP = "node_loop";
    public static final String REPLAN_STORM = "replan_storm";

    private final Set<String> tripped = new HashSet<>();
    private final Map<Long, Integer> entries = new HashMap<>();
    private final ArrayDeque<Long> replans = new ArrayDeque<>();
    private int backRun;
    private long lastNode = Long.MIN_VALUE;

    /** One walking tick toward the node at {@code node} ({@code BlockPos.asLong}); a check that trips now, else null. */
    public String tick(boolean backHeld, long node) {
        backRun = backHeld ? backRun + 1 : 0;
        if (backRun >= BACK_TICKS && trip(BACKWARDS)) {
            return BACKWARDS;
        }
        if (node != lastNode) {
            lastNode = node;
            if (entries.merge(node, 1, Integer::sum) >= LOOP_ENTRIES && trip(NODE_LOOP)) {
                return NODE_LOOP;
            }
        }
        return null;
    }

    /** A new path was planned: heading for its first node is a new entry even if it is the same one. */
    public void newPath() {
        lastNode = Long.MIN_VALUE;
    }

    /** A re-plan at {@code nowMs}; {@link #REPLAN_STORM} when it is one too many for the minute. */
    public String replan(long nowMs) {
        replans.addLast(nowMs);
        while (!replans.isEmpty() && nowMs - replans.peekFirst() > REPLAN_WINDOW_MS) {
            replans.removeFirst();
        }
        return replans.size() > MAX_REPLANS && trip(REPLAN_STORM) ? REPLAN_STORM : null;
    }

    private boolean trip(String check) {
        return tripped.add(check);
    }
}
