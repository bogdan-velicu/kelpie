package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;

import java.util.Random;

/**
 * Where a walking player looks: a lazy camera that is <i>not</i> locked to the walking line.
 *
 * <p>The camera rests while the wanted direction stays inside a small dead zone (randomised per re-target), then follows
 * it in one flowing turn whose speed grows with how far it has to go, until it has caught up: a flick, over in about 5 ticks whether it is 45 degrees or 180. On top of that a
 * low-amplitude smooth wobble keeps it from ever being perfectly still. The keys are
 * chosen separately (all eight directions relative to the camera), so walking never waits for the camera.
 *
 * <p>All randomness comes from a seeded {@link Random}, so a walk with a given seed is reproducible.
 */
final class HumanLook {
    static final float MIN_SPEED = 12f;
    static final float MAX_SPEED = 45f;
    /** The fastest of the turn a walk sets off with (degrees per tick): coming from a standstill, a flick stands out. */
    static final float SET_OFF_SPEED = 29f;
    /** 60 degrees off peaks near 19 degrees per tick, 90 near 28. */
    static final float SPEED_PER_DEGREE = 0.5f;
    /** Share of the way left that the aim takes up per tick while it follows. */
    private static final float FOLLOW = 0.7f;
    /** Caught up (degrees): the camera rests again. */
    private static final float SETTLED = 1f;
    /** The camera is this close (degrees) to its aim: the turn a walk set off with is done. */
    private static final float SETTLED_OFF = 6f;

    private final Random rng;
    private final float phase1;
    private final float phase2;
    private final float phase3;
    private boolean has;
    private float yaw;
    private float pitch;
    private float deadZone;
    private boolean following;
    private boolean settingOff = true;
    private float speed = MIN_SPEED;
    private int t;

    HumanLook(long seed) {
        rng = new Random(seed);
        phase1 = rng.nextFloat() * 6.283f;
        phase2 = rng.nextFloat() * 6.283f;
        phase3 = rng.nextFloat() * 6.283f;
        deadZone = nextDeadZone();
    }

    /**
     * The aim for this tick given the direction the player wants to look ({@code wantYaw}/{@code wantPitch}).
     * {@code tight} (lining up a jump, swimming) shrinks the dead zone and the noise so the aim is accurate.
     *
     * @return {yaw, pitch}
     */
    float[] update(float wantYaw, float wantPitch, boolean tight) {
        t++;
        if (!has) {
            yaw = wantYaw;
            pitch = wantPitch;
            speed = MIN_SPEED;
            has = true;
        }
        float dy = Rotation.wrap(wantYaw - yaw);
        float dp = wantPitch - pitch;
        float err = Math.max(Math.abs(dy), Math.abs(dp));
        if (tight) {
            yaw = wantYaw;
            pitch = wantPitch;
            following = true;
        } else if (following || err > deadZone) {
            // Takes up most of what is left every tick: a path's corners come out round, a straight stretch dead still.
            following = err > SETTLED;
            yaw += dy * FOLLOW;
            pitch += dp * FOLLOW;
            if (!following) {
                deadZone = nextDeadZone();
            }
        }
        float k = tight ? 0.2f : 1f;
        float wobbleYaw = k * (float) (1.4 * Math.sin(t * 0.061 + phase1) + 0.6 * Math.sin(t * 0.173 + phase2));
        float wobblePitch = k * (float) (0.9 * Math.sin(t * 0.083 + phase3) + 0.4 * Math.sin(t * 0.211 + phase1));
        return new float[] {yaw + wobbleYaw, Rotation.clampPitch(pitch + wobblePitch)};
    }

    /** Re-target with the next update. */
    void reset() {
        has = false;
        settingOff = true;
    }

    /**
     * The turn speed (degrees per tick) for an aim {@code off} degrees from the camera: a player's, who turns faster the
     * further there is to go. It slows down only as the turn ends, or it would never get going.
     */
    float turnSpeed(float off) {
        float want = Math.clamp(off * SPEED_PER_DEGREE, MIN_SPEED, settingOff ? SET_OFF_SPEED : MAX_SPEED);
        settingOff &= off > SETTLED_OFF;
        speed = want > speed ? want : speed + (want - speed) * 0.25f;
        return speed;
    }

    /**
     * The speed for aiming a teleport click, in degrees per tick: 16-26 varying slowly over time
     * (it is asked every tick; a fresh random draw each time made the turn surge and stall).
     */
    float aimSpeed() {
        return 21f + 5f * (float) Math.sin(t * 0.05 + phase2);
    }

    private float nextDeadZone() {
        return 3f + rng.nextFloat() * 3f;
    }
}
