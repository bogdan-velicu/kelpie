package io.github.bogdanvelicu.kelpie.util.hypixel;

/**
 * What Hypixel turns off in some places, so that macros don't count on it there. In the Crystal Hollows' Jungle Temple
 * item abilities (teleports, the pickaxe ability) do nothing, and neither does Jump Boost ("You are entering the jungle
 * temple, your speed is reduced and your jump boost will not work!"). Speed needs no rule: it is read from the game.
 */
public final class AreaRules {
    static final String JUNGLE_TEMPLE = "Jungle Temple";

    private AreaRules() {
    }

    /** Whether item abilities work where the player is. */
    public static boolean abilitiesWork() {
        return !HypixelUtil.inZone(JUNGLE_TEMPLE);
    }

    /** Whether Jump Boost lifts the player where they are. */
    public static boolean jumpBoostWorks() {
        return !HypixelUtil.inZone(JUNGLE_TEMPLE);
    }
}
