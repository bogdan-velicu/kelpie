package io.github.bogdanvelicu.kelpie.modules.combat;

import java.util.HashMap;
import java.util.Map;

/**
 * Which mobs the player can know of, as someone looking at the screen would: those that were in view, a moment after
 * they came into it, and those right beside them. The client knows of every mob the instant it appears, also behind
 * the player; turning round for one then is something no player does. Knows nothing of Minecraft.
 */
final class MobSight {
    /** Half the width of the view (degrees): what is further to the side is not on the screen. */
    static final double HALF_VIEW = 50;
    /** This near (blocks) a mob is noticed without being looked at: it is heard, or bumps into the player. */
    static final double BESIDE = 4;
    /** Time (ms) from coming into view to being noticed. */
    static final long NOTICE_MS = 250;
    /** How long (ms) a mob out of view is remembered. */
    static final long REMEMBER_MS = 12_000;

    private static final class Seen {
        long first;
        long last;
    }

    private final Map<Integer, Seen> seen = new HashMap<>();

    /** Whether something {@code distance} blocks away and {@code off} degrees from where the player looks catches the eye. */
    static boolean inView(double distance, double off, boolean clear) {
        return distance <= BESIDE || off <= HALF_VIEW && clear;
    }

    /** Mob {@code id} is in view now. */
    void see(int id, long now) {
        Seen s = seen.get(id);
        if (s == null || now - s.last > REMEMBER_MS) {
            s = new Seen();
            s.first = now;
            seen.put(id, s);
        }
        s.last = now;
    }

    /** Mob {@code id} was there to be seen before the farm started. */
    void know(int id, long now) {
        see(id, now);
        seen.get(id).first = now - NOTICE_MS;
    }

    boolean knows(int id, long now) {
        Seen s = seen.get(id);
        return s != null && now - s.first >= NOTICE_MS && now - s.last <= REMEMBER_MS;
    }

    void forgetOld(long now) {
        seen.values().removeIf(s -> now - s.last > REMEMBER_MS);
    }

    void clear() {
        seen.clear();
    }
}
