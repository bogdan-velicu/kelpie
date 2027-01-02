package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.util.hypixel.ManaModel;

import java.util.ArrayList;
import java.util.List;

/**
 * One way an item moves the player in a single click: Instant Transmission now, Etherwarp when the item has it, others
 * later. The air planner and the click policy only see this interface (where a click from here, looking there, puts
 * the player, what it needs held, and what it costs), so a new item is a new implementation, not a new branch through
 * the planner. Pure, apart from {@link #cost()} reading the measured mana model.
 */
public interface TravelAbility {
    String name();

    /** The {@link ManaModel} click kind whose measured cost this ability pays. */
    int manaKind();

    /** Whether the click needs sneak held. */
    boolean sneak();

    /** Reach, blocks. */
    double range();

    /**
     * The feet block a click from feet position (x, y, z) looking along yaw/pitch lands in, or null when the server
     * refuses it (the player stays put and, for Instant Transmission, still pays).
     */
    int[] land(Transmission.Free g, double x, double y, double z, float yaw, float pitch);

    /** Mana one click takes: measured from this player's own clicks once seen, else the lore's figure. */
    default double cost() {
        return ManaModel.cost(manaKind());
    }

    /** The abilities of a teleport item, best reach first. */
    static List<TravelAbility> of(TeleportItem item) {
        List<TravelAbility> out = new ArrayList<>();
        if (item == null) {
            return out;
        }
        if (item.hasEtherwarp()) {
            out.add(new Etherwarp(item.etherRange()));
        }
        if (item.hasInstant()) {
            out.add(new InstantTransmission(item.instantRange()));
        }
        return out;
    }

    /** Right click: straight ahead from the eyes, feet one block below, stopping before the first block in the way. */
    record InstantTransmission(double range) implements TravelAbility {
        @Override
        public String name() {
            return "Instant Transmission";
        }

        @Override
        public int manaKind() {
            return ManaModel.INSTANT;
        }

        @Override
        public boolean sneak() {
            return false;
        }

        @Override
        public int[] land(Transmission.Free g, double x, double y, double z, float yaw, float pitch) {
            int[] l = Transmission.hop(g, x, y, z, Transmission.dir(yaw, pitch), range);
            boolean moved = l[0] != (int) Math.floor(x) || l[1] != (int) Math.floor(y + Transmission.ORIGIN)
                    || l[2] != (int) Math.floor(z);
            return moved ? new int[] {l[0], l[1], l[2]} : null;
        }
    }

    /**
     * Sneak + right click: onto the top of the block looked at, within reach, from the sneaking eye. Refused when the
     * look reaches no block, or the two blocks above the target are not free.
     */
    record Etherwarp(double range, double eye) implements TravelAbility {
        Etherwarp(double range) {
            this(range, WarpEye.height());
        }

        @Override
        public String name() {
            return "Etherwarp";
        }

        @Override
        public int manaKind() {
            return ManaModel.ETHER;
        }

        @Override
        public boolean sneak() {
            return true;
        }

        @Override
        public int[] land(Transmission.Free g, double x, double y, double z, float yaw, float pitch) {
            double[] d = Transmission.dir(yaw, pitch);
            double ey = y + eye;
            for (double t = Transmission.STEP; t <= range + 1e-9; t += Transmission.STEP) {
                int bx = (int) Math.floor(x + d[0] * t);
                int by = (int) Math.floor(ey + d[1] * t);
                int bz = (int) Math.floor(z + d[2] * t);
                if (!g.free(bx, by, bz)) {
                    return g.free(bx, by + 1, bz) && g.free(bx, by + 2, bz) ? new int[] {bx, by + 1, bz} : null;
                }
            }
            return null;
        }
    }
}
