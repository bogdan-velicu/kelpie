package io.github.bogdanvelicu.kelpie.util.rotation;

/**
 * How the camera turns: like a hand on a mouse, with a speed <i>and</i> a direction that both change gradually. Pure
 * arithmetic, tested offline; {@link RotationManager} keeps the state.
 */
final class Turn {
    /** The largest change of the turn in one tick at speed, as a share of that speed (it also stops in a few ticks). */
    static final float LET_GO = 0.5f;

    /** The camera after a tick, how fast it turned in it (degrees per tick, per axis) and how far it still has to go. */
    record State(float yaw, float pitch, float yawSpeed, float pitchSpeed, float remaining) {
        float speed() {
            return (float) Math.hypot(yawSpeed, pitchSpeed);
        }
    }

    private Turn() {
    }

    /**
     * One tick of {@link RotationRequest.Easing#SMOOTH}: the turn so far ({@code yawSpeed}, {@code pitchSpeed}) bends
     * toward {@code want}, changing by at most {@code acceleration} (or {@link #LET_GO} of its speed when faster), never
     * above {@code maxSpeed}, and slows down along a curve that ends on the target.
     */
    static State smooth(float yaw, float pitch, float yawSpeed, float pitchSpeed, Rotation want, float maxSpeed,
                        float acceleration) {
        float dy = Rotation.wrap(want.yaw() - yaw);
        float dp = want.pitch() - pitch;
        float dist = (float) Math.hypot(dy, dp);
        // Fastest speed from which the turn can still slow to a stop within dist, losing b every tick. The last tick takes
        // up what is left, for which the speed drops by up to 1.125 b: that must be within the acceleration.
        double b = acceleration / 1.125;
        float brake = (float) (Math.sqrt(2.0 * b * dist + b * b / 4.0) - b / 2.0);
        // The last bit in one go: the braking curve alone would creep up to the target.
        float speed = dist <= acceleration / 2 ? dist : Math.min(dist, Math.min(maxSpeed, brake));
        float k = dist < 1e-4f ? 0f : speed / dist;
        float ay = dy * k - yawSpeed;
        float ap = dp * k - pitchSpeed;
        float change = (float) Math.hypot(ay, ap);
        float limit = Math.max(acceleration, LET_GO * (float) Math.hypot(yawSpeed, pitchSpeed));
        float share = change > limit ? limit / change : 1f;
        return moved(yaw, pitch, yawSpeed + ay * share, pitchSpeed + ap * share, want);
    }

    /** {@code step} degrees straight toward {@code want} (at most all the way). */
    static State straight(float yaw, float pitch, Rotation want, float step) {
        float dy = Rotation.wrap(want.yaw() - yaw);
        float dp = want.pitch() - pitch;
        float dist = (float) Math.hypot(dy, dp);
        float k = dist < 1e-4f ? 0f : Math.min(1f, step / dist);
        return moved(yaw, pitch, dy * k, dp * k, want);
    }

    private static State moved(float yaw, float pitch, float yawSpeed, float pitchSpeed, Rotation want) {
        float y = yaw + yawSpeed;
        float p = Rotation.clampPitch(pitch + pitchSpeed);
        return new State(y, p, yawSpeed, p - pitch, (float) Math.hypot(Rotation.wrap(want.yaw() - y), want.pitch() - p));
    }

    /**
     * The angle to draw {@code t} (0 to 1) of the way through a tick that turns {@code from} to {@code to}, having turned
     * at {@code before} degrees per tick until then: a curve whose speed runs on from tick to tick, and that never
     * leaves the range between the two.
     */
    static float between(float from, float to, float before, float t) {
        float step = to - from;
        float in = before * step <= 0 ? 0 : Math.signum(step) * Math.min(Math.abs(before), 3 * Math.abs(step));
        float t2 = t * t;
        float t3 = t2 * t;
        return from + (t3 - 2 * t2 + t) * in + (3 * t2 - 2 * t3) * step + (t3 - t2) * step;
    }
}
