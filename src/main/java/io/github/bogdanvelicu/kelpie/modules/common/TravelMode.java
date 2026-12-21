package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.path.PathSettings;

/**
 * How a macro gets from one spot to the next: the options of a "Travel Mode" setting, and the movement rules
 * ({@link PathSettings}) each stands for. Without a teleport item on the hotbar, or without the mana, every mode walks.
 */
public final class TravelMode {
    public static final String WALK = "Walk", DIRECT = "AOTV: Direct", GROUND = "AOTV: Ground Route",
            AERIAL = "AOTV: Aerial (planned flights)";

    private TravelMode() {
    }

    /** Whether {@code mode} may teleport at all. */
    public static boolean teleports(String mode) {
        return !WALK.equals(mode);
    }

    /** The movement rules for {@code mode}; a teleport leaves at least {@code manaReserve} mana. */
    public static PathSettings settings(String mode, int manaReserve) {
        return new PathSettings().teleport(teleports(mode)).airTravel(AERIAL.equals(mode)).direct(DIRECT.equals(mode))
                .manaReserve(manaReserve);
    }
}
