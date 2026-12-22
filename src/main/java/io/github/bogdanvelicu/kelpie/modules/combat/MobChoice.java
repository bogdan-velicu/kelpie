package io.github.bogdanvelicu.kelpie.modules.combat;

/** Which mob a farm goes for, by the way there on foot. Knows nothing of Minecraft. */
final class MobChoice {
    /** A mob this far (blocks walked) from the player is worth leaving the round for; further ones the round comes to. */
    static final double DETOUR = 24;
    /** Another mob has to be this much nearer (blocks walked) to be gone for instead: less would swing back and forth. */
    static final double NEARER = 6;
    /** The mob being gone for may get this far (blocks walked) before it is left: it moves. */
    static final double LOST = 36;

    private MobChoice() {
    }

    /**
     * The index of the mob to go for, or -1 for none.
     *
     * @param ways    blocks walked to each mob, infinite when there is no way
     * @param current the one being gone for now, or -1
     */
    static int pick(double[] ways, int current) {
        int best = -1;
        for (int i = 0; i < ways.length; i++) {
            if (ways[i] <= DETOUR && (best < 0 || ways[i] < ways[best])) {
                best = i;
            }
        }
        if (current >= 0 && ways[current] <= LOST && (best < 0 || ways[best] > ways[current] - NEARER)) {
            return current;
        }
        return best;
    }
}
