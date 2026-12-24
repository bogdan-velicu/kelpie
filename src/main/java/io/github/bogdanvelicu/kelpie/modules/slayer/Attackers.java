package io.github.bogdanvelicu.kelpie.modules.slayer;

import io.github.bogdanvelicu.kelpie.util.record.MobTag;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntPredicate;

/**
 * Which mob to kill before going on with the boss: the player's own minibosses, the Endermen they have hit, and those that
 * are after them. The client is told that an Enderman is after somebody, not whom: one counts that is angry, keeps beside
 * the player and looks at them, or that they have hit. Other players'
 * bosses and minibosses are never among them. No game state.
 */
final class Attackers {
    /** Beside the player (blocks, level), and for how many of the last {@link #WINDOW} ticks that makes it an attacker. */
    static final double BESIDE = 4;
    static final int OFTEN = 12;
    static final int WINDOW = 60;
    /** One is gone for from this near (blocks), and let go of from the next. */
    private static final double START = 8;
    private static final double KEEP = 12;
    private static final double UPRIGHT = 4;
    /** Not dead after this long (ticks), it is left alone for as long as the next: the boss does not wait for ever. */
    static final int LIMIT = 200;
    private static final int REST = 200;
    /** In reach (blocks) for this long (ticks) without losing health: it can't be hit where it is. */
    private static final double REACH = 3.5;
    static final int NO_USE = 60;

    private static final class Mob {
        /** One bit a tick, the last one lowest: beside the player and looking at them, or not. */
        long beside;
        boolean angry;
        long health = Long.MAX_VALUE;
        int noUse;
        boolean miniboss;
        boolean own;
        long seen;
        long restUntil;
    }

    private final String self;
    private final IntPredicate mine;
    private final IntPredicate struck;
    private final Consumer<String> log;
    private final Map<Integer, Mob> mobs = new HashMap<>();
    private int current = -1;
    private long since;

    /**
     * @param self   the player's name, only ever compared with
     * @param mine   whether a miniboss (entity id) without a line saying whose it is belongs to the player
     * @param struck whether the player has hit a mob (entity id)
     */
    Attackers(String self, IntPredicate mine, IntPredicate struck, Consumer<String> log) {
        this.self = self;
        this.mine = mine;
        this.struck = struck;
        this.log = log;
    }

    /**
     * The mob (entity id) to kill now, or -1; once a tick.
     *
     * @param boss  the player's boss (entity id), or -1
     * @param leave mobs (entity ids) not to touch
     */
    int update(long tick, List<Thing> things, Vec3 feet, int boss, IntPredicate leave) {
        List<Thing> tags = things.stream().filter(t -> SlayerText.isBoss(t.name()) || SlayerText.isMiniboss(t.name())
                || SlayerText.isMob(t.name())).toList();
        int best = -1;
        double bestFar = Double.MAX_VALUE;
        boolean keep = false;
        for (Thing t : things) {
            if (!t.is("enderman") || t.id() == boss || leave.test(t.id())) {
                continue;
            }
            double far = t.beside(feet);
            Mob m = know(t, tags, things);
            if (m == null || Math.abs(t.at().y - feet.y) > UPRIGHT) {
                continue;
            }
            m.seen = tick;
            m.beside = m.beside << 1 | (far <= BESIDE && t.faces(feet) ? 1 : 0);
            m.angry = t.angry();
            m.noUse = t.id() == current && far <= REACH ? m.noUse + 1 : 0;
            if (tick < m.restUntil || !attacks(t.id(), m)) {
                continue;
            }
            if (t.id() == current && far <= KEEP) {
                keep = true;
            }
            if (far < bestFar && far <= (m.miniboss ? KEEP : START)) {
                best = t.id();
                bestFar = far;
            }
        }
        mobs.values().removeIf(m -> tick - m.seen > WINDOW && tick >= m.restUntil);
        boolean noUse = keep && mobs.get(current).noUse > NO_USE;
        if (noUse || keep && tick - since > LIMIT) {
            log.accept(noUse ? "an attacker loses no health for " + NO_USE / 20 + " s: back to the boss"
                    : "an attacker is not dead after " + LIMIT / 20 + " s: back to the boss");
            mobs.get(current).noUse = 0;
            mobs.get(current).restUntil = tick + REST;
            current = -1;
            return -1;
        }
        if (!keep && best != current) {
            current = best;
            since = tick;
            if (best >= 0) {
                Mob m = mobs.get(best);
                log.accept(String.format(java.util.Locale.ROOT, "goes for %s, %.0f blocks off", m.miniboss ? "the own miniboss"
                        : struck.test(best) ? "an angry Enderman hit before" : "an angry Enderman that keeps beside the player", bestFar));
            }
        }
        return current;
    }

    private boolean attacks(int id, Mob m) {
        return m.miniboss ? m.own || mine.test(id)
                : m.angry && (struck.test(id) || Long.bitCount(m.beside & (1L << WINDOW) - 1) >= OFTEN);
    }

    /** What is known of a mob; what was once read stays known, as after a teleport its tag comes later than itself. */
    private Mob know(Thing mob, List<Thing> tags, List<Thing> things) {
        Thing tag = tags.stream().filter(t -> FightReader.belongs(t, mob)).min(FightReader.nearest(mob)).orElse(null);
        if (tag == null) {
            return mobs.get(mob.id());
        }
        if (SlayerText.isBoss(tag.name()) || SlayerText.dead(tag.name())) {
            mobs.remove(mob.id());
            return null;
        }
        Mob m = mobs.computeIfAbsent(mob.id(), i -> new Mob());
        MobTag says = MobTag.parse(tag.name());
        if (says != null && says.health() < m.health) {
            m.health = says.health();
            m.noUse = 0;
        }
        m.miniboss = SlayerText.isMiniboss(tag.name());
        if (m.miniboss) {
            things.stream().filter(l -> SlayerText.owner(l.name()) != null && FightReader.belongs(l, tag))
                    .min(Comparator.comparingDouble(l -> l.beside(tag.at())))
                    .ifPresent(l -> m.own = SlayerText.owner(l.name()).equalsIgnoreCase(self));
        }
        return m;
    }
}
