package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.world.phys.Vec3;

/**
 * A teleport click whose answer has not come yet. The click may outlive the walk that made it: a macro that picks another
 * goal cancels the walk while the server is still moving the player. A way planned then starts where they no longer are, and
 * they run back to it. So the next search waits for the answer, or until none can be expected.
 */
final class TeleportAnswer {
    private Vec3 from;
    private double rise;
    private long at;

    /** A click went out at {@code ms} from feet position {@code from}, moving up at {@code rise} blocks a tick. */
    void clicked(Vec3 from, double rise, long ms) {
        this.from = from;
        this.rise = rise;
        this.at = ms;
    }

    /** The click was taken back before it went out. */
    void dropped() {
        from = null;
    }

    /** Whether the player, now at {@code pos}, may still be moved by it. */
    boolean due(Vec3 pos, long ms) {
        if (from == null) {
            return false;
        }
        int ticks = (int) ((ms - at) / 50);
        if (ticks > PathExecutor.ANSWER_TICKS || ticks < 0 || FlightPilot.teleported(from.x, from.y, from.z, rise, ticks, pos.x, pos.y, pos.z)) {
            from = null;
        }
        return from != null;
    }
}
