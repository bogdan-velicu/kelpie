package io.github.bogdanvelicu.kelpie.util.rotation;

/**
 * A live aim request held by {@link RotationManager}. Obtain one from
 * {@link RotationManager#request}; keep the handle to query progress or {@link #cancel()} it. Setters
 * return {@code this} for chaining and may be called at any time.
 */
public final class RotationRequest {
    /** How the remaining angle is closed each tick. Both are deterministic (no randomness). */
    public enum Easing {
        /** Constant angular speed: {@code min(remaining, speed)} degrees per tick. */
        LINEAR,
        /**
         * Turns like a hand on a mouse ({@link Turn}): speed and direction change by at most
         * {@link RotationRequest#acceleration} per tick, never above {@code speed}, and the turn slows down along a
         * braking curve that ends on the target. It goes on from however the camera was turning before.
         */
        SMOOTH,
        /**
         * Closes a fixed share (45%) of the remaining angle per tick, capped at {@code speed}: reacts at once and
         * settles without overshoot. For closed-loop steering (e.g. parkour) where reaction time beats looks.
         */
        TRACK
    }

    final Object owner;
    final RotationTarget target;
    final int priority;
    final long sequence;
    float speed;
    Easing easing = Easing.SMOOTH;
    float acceleration = -1f;
    int ticksLeft = -1;
    float cancelOnTargetTolerance = -1f;
    boolean cancelled;
    Rotation lastResolved;
    float remaining = Float.MAX_VALUE;

    RotationRequest(Object owner, RotationTarget target, int priority, float speed, long sequence) {
        this.owner = owner;
        this.target = target;
        this.priority = priority;
        this.speed = Math.max(0.1f, speed);
        this.sequence = sequence;
    }

    /** Maximum turn per tick, in degrees. */
    public RotationRequest speed(float degreesPerTick) {
        this.speed = Math.max(0.1f, degreesPerTick);
        return this;
    }

    public RotationRequest easing(Easing easing) {
        this.easing = easing;
        return this;
    }

    /**
     * Largest increase in turn speed per tick in {@link Easing#SMOOTH}, in degrees per tick per tick.
     * Defaults to {@link #DEFAULT_ACCELERATION} of {@code speed}: full speed after about three ticks.
     */
    public RotationRequest acceleration(float degreesPerTick2) {
        this.acceleration = Math.max(0.1f, degreesPerTick2);
        return this;
    }

    /** Default {@link #acceleration} as a fraction of {@code speed}. */
    public static final float DEFAULT_ACCELERATION = 0.35f;

    float acceleration() {
        return acceleration > 0 ? acceleration : Math.max(0.5f, speed * DEFAULT_ACCELERATION);
    }

    /** End the request automatically after {@code ticks} ticks. */
    public RotationRequest expireAfter(int ticks) {
        this.ticksLeft = Math.max(1, ticks);
        return this;
    }

    /** End the request automatically once within {@code toleranceDegrees} of the target. */
    public RotationRequest cancelOnTarget(float toleranceDegrees) {
        this.cancelOnTargetTolerance = toleranceDegrees;
        return this;
    }

    public void cancel() {
        cancelled = true;
    }

    /** False once cancelled, expired, finished, or its target vanished. */
    public boolean isActive() {
        return !cancelled;
    }

    /** True when the player's rotation is within {@code toleranceDegrees} of this request's target. */
    public boolean isOnTarget(float toleranceDegrees) {
        Rotation now = Rotation.player();
        Rotation want = lastResolved;
        if (now == null) {
            return false;
        }
        if (want == null) {
            var mc = net.minecraft.client.Minecraft.getInstance();
            want = mc.player == null ? null : target.resolve(mc.player);
        }
        return want != null && now.distanceTo(want) <= toleranceDegrees;
    }

    /** True when this request is the one currently steering the player. */
    public boolean isControlling() {
        return RotationManager.current() == this;
    }

    /** The target as last resolved (null before the first tick or after it vanished). */
    public Rotation target() {
        return lastResolved;
    }

    public Object owner() {
        return owner;
    }

    public int priority() {
        return priority;
    }

    public String describe() {
        return target.describe();
    }
}
