package io.github.bogdanvelicu.kelpie.modules.slayer;

import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.Function;

/**
 * The fight with the own boss as it is at one tick; all the {@link Brain} decides from.
 *
 * @param phaseTicks how long the phase has lasted
 * @param tier       1 to 4, 0 while unknown
 * @param health     share of the boss's health left, as last shown (1 to begin with)
 * @param hits       hits left on the shield, or -1
 * @param boss       its feet, or null when it is out of sight
 * @param beams      while it sits, else null
 * @param shields    hit phases it has had, with the one going on
 * @param home       the middle of the floor chosen for the fight
 * @param lag        ticks until a move counts at the server and what it answers is seen
 * @param ground     where a player can stand
 * @param hop        a teleport click that ends right next to a place, or null when there is none
 * @param foe        the feet of a mob to kill before going on with the boss ({@link Attackers}), or null
 * @param spot       where to stand while it sits, chosen once ({@link Brain#spot}), or null
 */
record Fight(long tick, Phase phase, int phaseTicks, int tier, double health, int hits, int shields, Vec3 boss, List<Glyphs.Glyph> glyphs,
             List<Head> heads, Beams beams, Me me, Kit kit, Vec3 home, int lag, Ground ground, Function<Vec3, Hop> hop, Vec3 foe, Vec3 spot) {
    Fight(long tick, Phase phase, int phaseTicks, int tier, double health, int hits, int shields, Vec3 boss, List<Glyphs.Glyph> glyphs,
          List<Head> heads, Beams beams, Me me, Kit kit, Vec3 home, int lag, Ground ground, Function<Vec3, Hop> hop) {
        this(tick, phase, phaseTicks, tier, health, hits, shields, boss, glyphs, heads, beams, me, kit, home, lag, ground, hop, null, null);
    }

    Fight against(Vec3 mob) {
        return new Fight(tick, phase, phaseTicks, tier, health, hits, shields, boss, glyphs, heads, beams, me, kit, home, lag, ground, hop,
                mob, spot);
    }

    Fight at(Vec3 spot) {
        return new Fight(tick, phase, phaseTicks, tier, health, hits, shields, boss, glyphs, heads, beams, me, kit, home, lag, ground, hop, foe, spot);
    }

    Fight with(List<Glyphs.Glyph> glyphs, List<Head> heads) {
        return new Fight(tick, phase, phaseTicks, tier, health, hits, shields, boss, glyphs, heads, beams, me, kit, home, lag, ground, hop, foe, spot);
    }

    enum Phase { /** Not seen yet. */ NONE, SHIELD, DAMAGE, LASER }

    /** A Nukekubi head: where to look, for how long (ticks) that has been done already. */
    record Head(int id, Vec3 at, int looked) {
    }

    /**
     * The player.
     *
     * @param velocity blocks a tick
     * @param health share of health left
     * @param speed  blocks a tick on the ground, in the slowest direction
     * @param boost  levels of Jump Boost
     * @param room   free blocks above the head
     * @param range  how far (blocks) from the boss the weapon in use wants to stand
     * @param orbit  1 or -1: which way round the boss
     */
    record Me(Vec3 pos, Vec3 velocity, Vec3 eye, Vec3 look, double health, double speed, int boost, double room, boolean onGround,
              double range, int orbit) {
    }

    /**
     * What could be used this very tick: there, off its cooldown, paid for, and (the wand, the orb) not still working.
     *
     * @param wand    heals over some seconds
     * @param burst   heals at once
     * @param orb     a power orb, none of the player's own being near
     * @param soulcry the katana's ability
     * @param full    Vitality is about full: what comes back of it is lost until some is used
     * @param spare   there is Vitality for the instant heal and the next wands after it
     */
    record Kit(boolean wand, boolean burst, boolean orb, boolean soulcry, boolean full, boolean spare) {
        Kit(boolean wand, boolean burst, boolean orb, boolean soulcry, boolean full) {
            this(wand, burst, orb, soulcry, full, false);
        }

        Kit(boolean wand, boolean burst, boolean orb, boolean soulcry) {
            this(wand, burst, orb, soulcry, false);
        }

        static final Kit NONE = new Kit(false, false, false, false);
    }

    /** A teleport click: where to look for it, where it ends, and the ticks until there. */
    record Hop(float yaw, float pitch, Vec3 end, int ticks) {
    }

    /** Whether a player can stand with the feet at a place, or half a block above or below. */
    @FunctionalInterface
    interface Ground {
        boolean stand(Vec3 feet);

        /** Whether an arrow from someone standing at {@code feet} gets to the boss at {@code boss} past the blocks. */
        default boolean sees(Vec3 feet, Vec3 boss) {
            return true;
        }
    }

    /** What could kill the player at this moment, for the log and the report of a death. */
    String dangers() {
        StringBuilder out = new StringBuilder(phase.name().toLowerCase(java.util.Locale.ROOT));
        if (phase == Phase.SHIELD) {
            out.append(" for ").append(phaseTicks / 20).append(" s, ").append(hits).append(" hits left");
        } else if (hits >= 0) {
            out.append(" with a shield, ").append(hits).append(" hits left");
        }
        for (Glyphs.Glyph g : glyphs) {
            out.append(String.format(java.util.Locale.ROOT, "; beacon %s, %.1f s left, %.0f blocks off",
                    g.where().name().toLowerCase(java.util.Locale.ROOT), g.left() / 20.0, g.at().distanceTo(me.pos)));
        }
        if (!heads.isEmpty()) {
            out.append("; ").append(heads.size()).append(heads.size() == 1 ? " head" : " heads");
        }
        if (beams != null && beams.on(tick)) {
            out.append(beams.touches(me.pos, tick) ? "; in a beam"
                    : String.format(java.util.Locale.ROOT, "; beam %.0f degrees off", Math.abs(beams.off(me.pos, tick))));
        }
        if (boss != null) {
            out.append(String.format(java.util.Locale.ROOT, "; boss %.0f blocks off", boss.distanceTo(me.pos)));
        }
        if (foe != null) {
            out.append(String.format(java.util.Locale.ROOT, "; attacker %.0f blocks off", foe.distanceTo(me.pos)));
        }
        return out.toString();
    }
}
