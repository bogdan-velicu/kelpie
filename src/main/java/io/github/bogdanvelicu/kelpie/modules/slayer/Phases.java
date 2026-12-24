package io.github.bogdanvelicu.kelpie.modules.slayer;

/** At what health the boss changes what it does: the same shares at every tier, the lasers at tier IV only. */
final class Phases {
    enum Kind { SHIELD, LASER }

    /** @param at the share of health it begins at */
    record Next(Kind kind, double at) {
    }

    private static final Next[] ALL = {new Next(Kind.LASER, 5 / 6.0), new Next(Kind.SHIELD, 2 / 3.0), new Next(Kind.LASER, 3 / 6.0),
            new Next(Kind.SHIELD, 1 / 3.0), new Next(Kind.LASER, 1 / 6.0)};

    private Phases() {
    }

    /** What comes next below this share of health, or null when nothing does any more. */
    static Next next(int tier, double health) {
        for (Next n : ALL) {
            if (n.at < health && (tier == 4 || n.kind == Kind.SHIELD)) {
                return n;
            }
        }
        return null;
    }

    /** Whether the lasers, when nothing hurts it, begin within this share of health. */
    static boolean lasersWithin(int tier, double health, double share) {
        Next n = next(tier, health);
        return n != null && n.kind == Kind.LASER && health - n.at < share;
    }
}
