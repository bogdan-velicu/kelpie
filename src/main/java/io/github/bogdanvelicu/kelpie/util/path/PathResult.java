package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Outcome of one search.
 *
 * @param status   {@link Status#FOUND} (ends at the goal), {@link Status#PARTIAL} (a limit was hit; ends at
 *                 the explored node closest to the goal), {@link Status#FAILED} or {@link Status#CANCELLED}
 * @param nodes    the path from the start node (index 0) to the end; empty unless FOUND/PARTIAL
 * @param explored nodes expanded
 * @param millis   wall time of snapshot + search
 * @param reason   human-readable failure/limit reason, or {@code ""}
 * @param ticks    how long the path should take ({@link TravelClock}), 0 = not worked out
 * @param run      the part of it on foot, as it is without this player's own allowance
 * @param hops     Instant Transmission hops in it
 */
public record PathResult(Status status, List<PathNode> nodes, int explored, long millis, String reason, double ticks,
                         double run, int hops) {
    public enum Status { FOUND, PARTIAL, FAILED, CANCELLED }

    public PathResult(Status status, List<PathNode> nodes, int explored, long millis, String reason) {
        this(status, nodes, explored, millis, reason, 0, 0, 0);
    }

    public boolean usable() {
        return (status == Status.FOUND || status == Status.PARTIAL) && nodes.size() >= 2;
    }

    public PathNode last() {
        return nodes.isEmpty() ? null : nodes.get(nodes.size() - 1);
    }

    /** Node centres, e.g. for {@code Render3D.polyline}. */
    public List<Vec3> points() {
        List<Vec3> out = new ArrayList<>(nodes.size());
        for (PathNode n : nodes) {
            out.add(n.center());
        }
        return out;
    }

    static PathResult failed(String reason, int explored, long millis) {
        return new PathResult(Status.FAILED, List.of(), explored, millis, reason);
    }
}
