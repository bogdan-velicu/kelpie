package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * One step of a path: the feet block position and the movement that reaches it from the previous node. A
 * {@link Move#FLIGHT} also carries the look of its first click ({@code yaw}, {@code pitch}) and the number of Instant
 * Transmission {@code hops} taken from the previous node, after which the player falls onto this one; {@code via} has them
 * one by one.
 */
public record PathNode(int x, int y, int z, Move move, float yaw, float pitch, int hops, List<Hop> via) {
    /** One hop of a flight: the look it is clicked with, and the feet block it ends in, in the air mostly. */
    public record Hop(int x, int y, int z, float yaw, float pitch) {
    }


    public PathNode(int x, int y, int z, Move move) {
        this(x, y, z, move, 0f, 0f, 0, List.of());
    }

    /**
     * How a node is entered. The executor uses this to decide when to jump. {@link #STEP} is a rise of at most a
     * half block (onto a slab or stair) that the player walks up without jumping.
     */
    public enum Move {
        START, WALK, DIAGONAL, STEP, ASCEND, DESCEND, GAP_JUMP, SWIM_UP, SWIM_DOWN, FLIGHT,
        /** An Etherwarp from the node before straight onto this one's floor. */
        WARP,
        /** One hop of a flight, ending in the air: only inside a search, a path has the whole {@link #FLIGHT}. */
        HOP;

        public boolean needsJump() {
            return this == ASCEND || this == GAP_JUMP;
        }
    }

    /** Whether the player is teleported here ({@link Move#FLIGHT}, {@link Move#WARP}): it cannot be walked to. */
    public boolean teleport() {
        return move == Move.FLIGHT || move == Move.WARP;
    }

    public BlockPos pos() {
        return new BlockPos(x, y, z);
    }

    /** Bottom-centre of the feet block (where the player's position should be). */
    public Vec3 center() {
        return new Vec3(x + 0.5, y, z + 0.5);
    }
}
