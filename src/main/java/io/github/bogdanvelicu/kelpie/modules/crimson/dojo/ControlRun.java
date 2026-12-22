package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import io.github.bogdanvelicu.kelpie.util.rotation.Raycast;
import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/**
 * Control: the crosshair stays on where the server has the wither skeleton when the look arrives there, which is ahead
 * of where the game draws it. The player is walked back to the middle by strafing, and hits zombies only when one is
 * under the crosshair anyway: turning to them would cost more than their knocks.
 */
final class ControlRun implements DojoRun {
    /** A skeleton with this on its head does not count (any more). */
    private static final String NOT_THIS = "redstone_block";
    /** Where on the skeleton to look: its upper body, as a share of its height. */
    private static final double HEIGHT = 0.7;
    private static final float TURN = 40f;
    /**
     * Ticks lost on top of the way there and back: a position waits for the next client tick, the turn it leads to is sent
     * the tick after, and the server looks at it in its own next tick. About two in play, three in lockstep singleplayer.
     */
    private static final double SEND = 2.5;
    private static final int HIT_GAP = 10;
    private static final double NEAR_MIDDLE = 1.0;

    private Motion motion = new Motion();
    private LivingEntity skeleton;
    private int lastHit = -HIT_GAP;

    @Override
    public void tick(Arena a) {
        a.goTo(a.middle, NEAR_MIDDLE);
        hitZombieInFront(a);
        if (skeleton == null || !counts(skeleton)) {
            follow(a, a.mobs(ControlRun::counts));
        }
        a.sees(skeleton != null, "wither skeleton");
        if (skeleton == null) {
            a.status = "Looking for the skeleton";
            return;
        }
        motion.see(a.ticks, skeleton.getPositionCodec().getBase());
        Vec3 feet = motion.at(a.ticks, a.roundTripMs / 50.0 + SEND);
        Vec3 aim = feet.add(0, skeleton.getBbHeight() * HEIGHT, 0);
        a.aim(aim, TURN);
        a.status = "Following the skeleton";
        if (a.ticks % 40 == 0) {
            float off = Rotation.player().distanceTo(Rotation.toward(aim));
            a.log(String.format(Locale.ROOT, "skeleton %.1f blocks away, %.2f blocks a tick, led by %.2f, crosshair %.1f degrees off",
                    skeleton.distanceTo(a.player), motion.velocity(a.ticks).length(), feet.distanceTo(skeleton.position()), off));
        }
    }

    private void follow(Arena a, List<LivingEntity> seen) {
        skeleton = seen.stream().min(java.util.Comparator.comparingDouble(e -> e.distanceToSqr(a.player))).orElse(null);
        motion = new Motion();
        if (skeleton != null) {
            a.log("follows a skeleton at " + skeleton.blockPosition().toShortString() + " wearing '" + Arena.helmet(skeleton)
                    + "', one of " + seen.size());
        }
    }

    private static boolean counts(net.minecraft.world.entity.Entity e) {
        return e instanceof WitherSkeleton s && !s.isRemoved() && s.isAlive() && !NOT_THIS.equals(Arena.helmet(s));
    }

    private void hitZombieInFront(Arena a) {
        if (a.ticks - lastHit >= HIT_GAP && Raycast.current() instanceof EntityHitResult hit && hit.getEntity() instanceof Zombie) {
            a.click();
            lastHit = a.ticks;
        }
    }
}
