package io.github.bogdanvelicu.kelpie.modules.common;

import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Where to aim so that an arrow meets a moving point. An arrow moves by its velocity each tick, then the velocity
 * shrinks to {@value #DRAG} of itself and drops by {@value #GRAVITY} (vanilla's {@code AbstractArrow.tick}, out of
 * water). After n ticks it is therefore {@code v0 * S - GRAVITY / (1 - DRAG) * (n - S)} from where it started, with
 * {@code S = (1 - DRAG^n) / (1 - DRAG)}: solved for the first n at which that is where the target will be. No game state.
 */
public final class ArrowAim {
    static final double DRAG = 0.99;
    static final double GRAVITY = 0.05;
    /** Blocks a tick of a fully drawn vanilla bow, and of a shortbow until its own arrows were seen. */
    public static final double FULL_SPEED = 3;
    /** An arrow starts this far (blocks) under the eyes. */
    static final double BELOW_EYES = 0.1;
    /** Flights longer than this (ticks) are not tried. */
    static final double MAX_TICKS = 60;
    private static final double STEP = 0.25;

    private ArrowAim() {
    }

    /** A shot: the direction to look in (unit vector) and the flight time in ticks. */
    public record Shot(Vec3 direction, double ticks) {
    }

    /**
     * The flattest shot from {@code from} that meets {@code target}, which moves by {@code velocity} a tick and has
     * done so for {@code delay} ticks when the arrow leaves. Null when it is out of range.
     */
    public static Shot solve(Vec3 from, Vec3 target, Vec3 velocity, double delay, double speed) {
        double before = 0;
        for (double t = STEP; t <= MAX_TICKS; t += STEP) {
            if (needed(from, target, velocity, delay, t).length() <= speed) {
                double lo = before, hi = t;
                for (int i = 0; i < 30; i++) {
                    double mid = (lo + hi) / 2;
                    if (mid > 0 && needed(from, target, velocity, delay, mid).length() <= speed) {
                        hi = mid;
                    } else {
                        lo = mid;
                    }
                }
                return new Shot(needed(from, target, velocity, delay, hi).normalize(), hi);
            }
            before = t;
        }
        return null;
    }

    /** The launch velocity with which an arrow meets the target after {@code t} ticks. */
    private static Vec3 needed(Vec3 from, Vec3 target, Vec3 velocity, double delay, double t) {
        double s = travel(t);
        Vec3 d = target.add(velocity.scale(delay + t)).subtract(from);
        return new Vec3(d.x, d.y + drop(t), d.z).scale(1 / s);
    }

    private static double travel(double t) {
        return (1 - Math.pow(DRAG, t)) / (1 - DRAG);
    }

    private static double drop(double t) {
        return GRAVITY / (1 - DRAG) * (t - travel(t));
    }

    /** Where the arrow of {@code shot} is {@code t} ticks after it left {@code from}. */
    public static Vec3 at(Vec3 from, Shot shot, double speed, double t) {
        return from.add(shot.direction().scale(speed * travel(t))).add(0, -drop(t), 0);
    }

    /** Whether no block's collision shape is in the way of {@code shot} up to where it meets the target. */
    public static boolean clear(BlockGetter level, Vec3 from, Shot shot, double speed) {
        Vec3 a = from;
        for (double t = Math.min(1, shot.ticks()); ; t = Math.min(t + 1, shot.ticks())) {
            Vec3 b = at(from, shot, speed, t);
            if (level.clip(new ClipContext(a, b, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                    CollisionContext.empty())).getType() != HitResult.Type.MISS) {
                return false;
            }
            if (t >= shot.ticks()) {
                return true;
            }
            a = b;
        }
    }
}
