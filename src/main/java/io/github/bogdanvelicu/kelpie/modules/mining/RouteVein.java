package io.github.bogdanvelicu.kelpie.modules.mining;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/** The vein at a route's waypoint: the ore in reach of it, and all ore connected to that. */
final class RouteVein {
    /** How far from the waypoint a vein is followed. */
    static final double RADIUS = 16;
    /** Blocks this far apart (on each axis) are one vein: mined ore between them leaves gaps for a while. */
    private static final int GAP = 2;

    private RouteVein() {
    }

    /** The blocks of {@code ore} within {@code seed} of {@code eye}, plus everything connected within {@link #RADIUS}. */
    static Set<BlockPos> of(Collection<BlockPos> ore, Vec3 eye, double seed) {
        Set<BlockPos> open = new HashSet<>();
        for (BlockPos b : ore) {
            if (b.closerToCenterThan(eye, RADIUS)) {
                open.add(b);
            }
        }
        Set<BlockPos> vein = new HashSet<>();
        ArrayDeque<BlockPos> next = new ArrayDeque<>();
        for (BlockPos b : open) {
            if (b.closerToCenterThan(eye, seed)) {
                next.add(b);
            }
        }
        vein.addAll(next);
        while (!next.isEmpty()) {
            for (BlockPos n : around(next.poll())) {
                if (open.contains(n) && !vein.contains(n)) {
                    BlockPos b = n.immutable();
                    vein.add(b);
                    next.add(b);
                }
            }
        }
        return vein;
    }

    private static Iterable<BlockPos> around(BlockPos b) {
        return BlockPos.betweenClosed(b.offset(-GAP, -GAP, -GAP), b.offset(GAP, GAP, GAP));
    }
}
