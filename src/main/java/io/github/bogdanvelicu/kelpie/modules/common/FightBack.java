package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.record.MobTag;
import io.github.bogdanvelicu.kelpie.util.world.EntityScanner;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The mob that attacks the player while a macro is busy with something else, so that it hits back as a player would
 * instead of taking hits while it mines. When the player loses health, it is the mob the game names as the cause, or else
 * the nearest one beside the player that looks at them. Health lost with no such mob near (a fall, the cold) is nobody's.
 */
public final class FightBack {
    /** A mob this near (blocks, level) and looking at the player may be the one that hit them. */
    static final double BESIDE = 4;
    /** One the game names may be further off, but is not chased from further than this (blocks). */
    static final double NAMED = 8;
    /** It is let go of from this far (blocks). */
    static final double KEEP = 10;
    static final double UPRIGHT = 3;
    /** Not dead after this long (ticks), it is left alone for the next: back to work. */
    static final int LIMIT = 15 * 20;
    static final int REST = 30 * 20;

    /** A mob with a health tag, and whether the game named it as what hurt the player. */
    record Near(int id, Vec3 at, Vec3 look, boolean named) {
    }

    private final Consumer<String> log;
    private final Map<Integer, Integer> restUntil = new HashMap<>();
    private int ticks;
    private int hurtBefore;
    private int current = -1;
    private int since;

    public FightBack() {
        this(s -> DebugLog.log("fight-back", s));
    }

    FightBack(Consumer<String> log) {
        this.log = log;
    }

    /** The mob to hit back at, or null; once a tick, also while the macro has no time for it. */
    public Entity tick(LocalPlayer p) {
        // The client starts this countdown when the player's health drops.
        boolean hurt = p.hurtTime > hurtBefore;
        hurtBefore = p.hurtTime;
        if (!hurt && current < 0) {
            ticks++;
            return null;
        }
        Entity cause = p.getLastDamageSource() == null ? null : p.getLastDamageSource().getEntity();
        List<Vec3> hunters = Hunted.hunters();
        List<Near> near = new ArrayList<>();
        for (Entity e : EntityUtil.inRange(KEEP + 2)) {
            if (e != p && EntityUtil.isMob(e) && tag(e) != null && !Hunted.leave(e, hunters)) {
                near.add(new Near(e.getId(), e.position(), e.getViewVector(1), e == cause));
            }
        }
        int id = update(hurt, p.position(), near);
        return id < 0 ? null : p.level().getEntity(id);
    }

    /** What the mob's name tag says, or null when it shows no health: a pet, an NPC. */
    public static MobTag tag(Entity e) {
        return EntityScanner.nametagOf(e).map(a -> MobTag.parse(HypixelUtil.strip(a.getDisplayName().getString()))).orElse(null);
    }

    /** The mob (entity id) to hit back at, or -1; {@code hurt}: the player lost health this tick. */
    int update(boolean hurt, Vec3 feet, List<Near> near) {
        ticks++;
        if (current >= 0) {
            Near now = near.stream().filter(n -> n.id == current).findFirst().orElse(null);
            if (now == null || level(now, feet) > KEEP) {
                current = -1;
            } else if (ticks - since > LIMIT) {
                log.accept("not dead after " + LIMIT / 20 + " s: back to work");
                leave();
            } else {
                return current;
            }
        }
        if (!hurt) {
            return -1;
        }
        Near best = null;
        for (Near n : near) {
            if (ticks < restUntil.getOrDefault(n.id, 0) || Math.abs(n.at.y - feet.y) > UPRIGHT
                    || (n.named ? level(n, feet) > NAMED : level(n, feet) > BESIDE || !faces(n, feet))) {
                continue;
            }
            if (best == null || n.named && !best.named || n.named == best.named && level(n, feet) < level(best, feet)) {
                best = n;
            }
        }
        if (best != null) {
            current = best.id;
            since = ticks;
            log.accept(String.format(java.util.Locale.ROOT, "hit by a mob %.1f blocks off%s", level(best, feet), best.named ? ", named by the game" : ""));
        }
        return current;
    }

    /** Leaves the current mob alone for a while: it can't be reached or hurt. */
    public void leave() {
        if (current >= 0) {
            restUntil.put(current, ticks + REST);
            current = -1;
        }
    }

    /** Forgets everything: the macro starts or stops. */
    public void reset() {
        current = -1;
        hurtBefore = 0;
        restUntil.clear();
    }

    private static double level(Near n, Vec3 feet) {
        return Math.hypot(n.at.x - feet.x, n.at.z - feet.z);
    }

    /** Within 60 degrees; one that stands in the player always does. */
    private static boolean faces(Near n, Vec3 feet) {
        double far = level(n, feet);
        double look = Math.hypot(n.look.x, n.look.z);
        return far < 0.8 || look < 1e-3
                || ((feet.x - n.at.x) * n.look.x + (feet.z - n.at.z) * n.look.z) / far / look > 0.5;
    }
}
