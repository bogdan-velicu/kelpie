package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.projectile.hurtingprojectile.AbstractHurtingProjectile;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Tenacity: keeps to whole floor, away from its edges and from where the fireballs in the air will hit. */
final class TenacityRun implements DojoRun {
    /** An armor stand this fast (blocks a tick) carries a fireball; slower ones are name tags. */
    private static final double FLIES = 0.3;
    /** Fireballs come from further up and away than mobs stand. */
    private static final double SIGHT = 80;

    private final Map<Integer, Motion> flying = new HashMap<>();
    private int told = -1;

    @Override
    public void tick(Arena a) {
        Solid solid = a.solid();
        List<Refuge.Impact> impacts = new ArrayList<>();
        Map<Integer, Motion> now = new HashMap<>();
        for (Entity e : EntityUtil.inRange(SIGHT)) {
            boolean ball = e instanceof AbstractHurtingProjectile;
            if (!ball && !(e instanceof ArmorStand)) {
                continue;
            }
            Motion m = flying.getOrDefault(e.getId(), new Motion());
            m.see(a.ticks, e.getPositionCodec().getBase());
            now.put(e.getId(), m);
            Vec3 v = m.velocity(a.ticks);
            if (ball && v.lengthSqr() < 1.0E-4) {
                v = e.getDeltaMovement(); // just fired: what the server said when it appeared
            }
            if (!ball && v.length() < FLIES) {
                continue;
            }
            Refuge.Impact hit = Refuge.impact(m.at(a.ticks, 0), v, solid, a.floor());
            if (hit != null) {
                impacts.add(hit);
            }
            if (e.getId() > told) {
                told = e.getId();
                a.log(String.format(Locale.ROOT, "%s flies %.2f blocks a tick, hits %s", e.getType().toShortString(), v.length(),
                        hit == null ? "nothing near" : String.format(Locale.ROOT, "%.1f %.1f %.1f in %.0f ticks", hit.at().x, hit.at().y,
                                hit.at().z, hit.ticks())));
            }
        }
        flying.clear();
        flying.putAll(now);
        a.status = impacts.isEmpty() ? "Waiting for a fireball" : "Dodging " + impacts.size();
        a.goTo(Refuge.next(solid, a.player.position(), a.middle, a.floor(), impacts), 0.4);
    }
}
