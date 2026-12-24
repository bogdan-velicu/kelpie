package io.github.bogdanvelicu.kelpie.modules.combat;

import io.github.bogdanvelicu.kelpie.modules.common.Hunted;
import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Which of the mobs around a farming macro goes for: only those the player can know of ({@link MobSight}) and nobody else
 * hunts ({@link Hunted}), and of those rather one on the way than one to turn round for ({@link MobChoice}).
 */
public final class MobWatch {
    private final MobSight sight = new MobSight();
    /** Whether the mobs around at the start were taken in: the player had a look round before. */
    private boolean lookedRound;

    /** Takes in what is on the screen; once a tick. */
    public void look(LocalPlayer p, List<Entity> around, long now) {
        sight.forgetOld(now);
        for (Entity e : around) {
            if (!lookedRound) {
                sight.know(e.getId(), now);
            } else if (MobSight.inView(p.distanceTo(e), off(p, e, p.getYRot()), p.hasLineOfSight(e))) {
                sight.see(e.getId(), now);
            }
        }
        lookedRound = true;
    }

    /** The mobs in {@code around} that may be gone for; {@code target}, the one being gone for now, counts as known. */
    public List<Entity> open(List<Entity> around, Entity target, long now) {
        List<Vec3> hunters = Hunted.hunters();
        return around.stream().filter(e -> !Hunted.leave(e, hunters) && (e == target || sight.knows(e.getId(), now))).toList();
    }

    /** Degrees each of {@code mobs} is off the way the player goes. */
    public static double[] turns(LocalPlayer p, List<Entity> mobs) {
        float heading = heading(p);
        return mobs.stream().mapToDouble(e -> off(p, e, heading)).toArray();
    }

    /** Degrees between {@code yaw} and the direction from the player to {@code e}. */
    private static double off(LocalPlayer p, Entity e, float yaw) {
        return Math.abs(Rotation.wrap(Rotation.between(p.position(), e.position()).yaw() - yaw));
    }

    /** Where the player is going: the way they run, else where they look. */
    public static float heading(LocalPlayer p) {
        Vec3 v = p.getDeltaMovement();
        return Math.hypot(v.x, v.z) < 0.08 ? p.getYRot() : (float) Math.toDegrees(Math.atan2(-v.x, v.z));
    }
}
