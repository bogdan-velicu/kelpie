package io.github.bogdanvelicu.kelpie.modules.combat;

/**
 * Which mob a farm goes for: by the way there on foot, and rather one ahead than one the player has to turn round for.
 * Knows nothing of Minecraft.
 */
public final class MobChoice {
    /** A mob this far (blocks walked) from the player is worth leaving the round for; further ones the round comes to. */
    public static final double DETOUR = 24;
    /** Another mob has to be this much nearer (blocks walked) to be gone for instead: less would swing back and forth. */
    static final double NEARER = 6;
    /** The mob being gone for may get this far (blocks walked) before it is left: it moves. */
    public static final double LOST = 36;

    /** Turning up to this far (degrees) is going on the same way. */
    static final double AHEAD = 45;
    /** Turning right round counts as this many blocks more to walk. */
    static final double TURN_ROUND = 14;

    private MobChoice() {
    }

    /** The index of the mob to go for when none asks for a turn; see {@link #pick(double[], double[], int)}. */
    static int pick(double[] ways, int current) {
        return pick(ways, new double[ways.length], current);
    }

    /**
     * The index of the mob to go for, or -1 for none.
     *
     * @param ways    blocks walked to each mob, infinite when there is no way
     * @param turns   degrees (0 to 180) between where the player is heading and each mob
     * @param current the one being gone for now, or -1
     */
    public static int pick(double[] ways, double[] turns, int current) {
        int best = -1;
        for (int i = 0; i < ways.length; i++) {
            if (ways[i] <= DETOUR && (best < 0 || cost(ways[i], turns[i]) < cost(ways[best], turns[best]))) {
                best = i;
            }
        }
        if (current >= 0 && ways[current] <= LOST
                && (best < 0 || cost(ways[best], turns[best]) > cost(ways[current], turns[current]) - NEARER)) {
            return current;
        }
        return best;
    }

    static double cost(double way, double turn) {
        return way + TURN_ROUND * Math.max(0, turn - AHEAD) / (180 - AHEAD);
    }
}
