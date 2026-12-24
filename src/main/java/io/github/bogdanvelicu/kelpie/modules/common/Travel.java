package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.path.PathSettings;

/**
 * How macros get from one spot to the next: the fastest way there, running and, with {@link
 * SharedSettings#ALLOW_TELEPORTING} on, teleporting where that saves time, across gaps too. Without a teleport item on the
 * hotbar, without the mana or where abilities don't work it is all on foot.
 */
public final class Travel {
    private Travel() {
    }

    /** The movement rules every macro shares, as the player set them. */
    public static PathSettings settings() {
        return settings(SharedSettings.ALLOW_TELEPORTING.isEnabled(), SharedSettings.MANA_RESERVE.getInt());
    }

    /** The same for a caller with its own say in it; a teleport leaves at least {@code manaReserve} mana. */
    public static PathSettings settings(boolean teleport, int manaReserve) {
        return new PathSettings().teleport(teleport).manaReserve(manaReserve);
    }
}
