package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;

import java.util.Random;

/**
 * Where a walking player looks: a lazy, slightly noisy camera that is <i>not</i> locked to the walking line.
 *
 * <p>The camera keeps its current aim while the wanted direction stays inside a dead zone (randomised per
 * re-target), then re-targets in one quick move (a saccade, with a small random overshoot or undershoot) and
 * settles toward the way. On top of that a low-amplitude smooth wobble keeps it from ever being perfectly still. The
 * keys are chosen separately (all eight directions relative to the camera), so the dead zone is small and a big turn
 * is quick: the camera stays close to the way the player walks (a camera trailing a turn by more than ~110 degrees
 * has it walk backwards, S held), and it never turns in place before walking.
 *
 * <p>All randomness comes from a seeded {@link Random}, so a walk with a given seed is reproducible.
 */
final class HumanLook {
    private final Random rng;
    private final float phase1;
    private final float phase2;
    private final float phase3;
    private boolean has;
    private float yaw;
    private float pitch;
    private float deadZone;
    private float speed = 20f;
    private int t;

    HumanLook(long seed) {
        rng = new Random(seed);
        phase1 = rng.nextFloat() * 6.283f;
        phase2 = rng.nextFloat() * 6.283f;
        phase3 = rng.nextFloat() * 6.283f;
        deadZone = nextDeadZone(false);
    }

    /**
     * The aim for this tick given the direction the player wants to look ({@code wantYaw}/{@code wantPitch}).
     * {@code tight} (lining up a jump, swimming) shrinks the dead zone and the noise so the aim is accurate.
     *
     * @return {yaw, pitch}
     */
    float[] update(float wantYaw, float wantPitch, boolean tight) {
        t++;
        float err = Math.abs(Rotation.wrap(wantYaw - yaw));
        float zone = tight ? 4f : deadZone;
        if (!has || err > zone || Math.abs(wantPitch - pitch) > (tight ? 6f : 22f)) {
            // Saccade: re-target with a small miss proportional to the turn (humans over/undershoot big turns).
            float miss = tight ? 0f : (float) (rng.nextGaussian() * Math.min(6.0, 0.08 * err));
            yaw = wantYaw + miss;
            pitch = wantPitch + (tight ? 0f : (float) (rng.nextGaussian() * 2.0));
            deadZone = nextDeadZone(tight);
            // One speed for the whole saccade, scaled to the turn (a flick for a big one): a speed drawn afresh every
            // tick made the camera surge and stall within a single turn.
            speed = Math.clamp(err * 0.45f, 12f, 45f) * (0.85f + rng.nextFloat() * 0.3f);
            has = true;
        } else {
            // Settle: drift slowly toward the wanted direction between saccades.
            yaw += Rotation.wrap(wantYaw - yaw) * 0.12f;
            pitch += (wantPitch - pitch) * 0.06f;
        }
        float k = tight ? 0.2f : 1f;
        float wobbleYaw = k * (float) (1.4 * Math.sin(t * 0.061 + phase1) + 0.6 * Math.sin(t * 0.173 + phase2));
        float wobblePitch = k * (float) (0.9 * Math.sin(t * 0.083 + phase3) + 0.4 * Math.sin(t * 0.211 + phase1));
        return new float[] {yaw + wobbleYaw, Rotation.clampPitch(pitch + wobblePitch)};
    }

    /** Re-target with the next update. */
    void reset() {
        has = false;
    }

    /**
     * The speed for aiming a teleport click, in degrees per tick: 16-26 like a saccade, varying slowly over time
     * (it is asked every tick; a fresh random draw each time made the turn surge and stall).
     */
    float aimSpeed() {
        return 21f + 5f * (float) Math.sin(t * 0.05 + phase2);
    }

    /** The turn speed of the current saccade, in degrees per tick. */
    float saccadeSpeed() {
        return speed;
    }

    private float nextDeadZone(boolean tight) {
        // Small enough that the walking direction (W-led, see WalkSteer) stays close to where the camera points.
        return tight ? 4f : 9f + rng.nextFloat() * 7f;
    }
}
