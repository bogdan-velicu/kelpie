package io.github.bogdanvelicu.kelpie.modules.slayer;

/** When an ability can be used again: its cooldown, its charges, and what the chat says about it. */
final class Recharge {
    /** Added to every wait (ms), so that the server agrees that it is over. */
    private static final long SPARE = 50;

    private long next;
    private int used;
    private long recharging;

    void use(Loadout.Ability a, long now) {
        next = now + a.cooldown() + (a.cooldown() > 0 ? SPARE : 0);
        if (a.charges() > 0) {
            refill(a, now);
            if (used == 0) {
                recharging = now;
            }
            used++;
        }
    }

    /** The server said it was too soon. */
    void refused(Loadout.Ability a, long now, long wait) {
        next = Math.max(next, now + wait);
        if (a.charges() > 0) { // counted wrong: none is left
            used = a.charges();
            recharging = now + wait - a.recharge();
        }
    }

    boolean ready(Loadout.Ability a, long now) {
        refill(a, now);
        return now >= next && (a.charges() == 0 || used < a.charges());
    }

    /** One charge comes back at a time. */
    private void refill(Loadout.Ability a, long now) {
        while (used > 0 && a.recharge() > 0 && now - recharging >= a.recharge() + SPARE) {
            used--;
            recharging += a.recharge();
        }
    }
}
