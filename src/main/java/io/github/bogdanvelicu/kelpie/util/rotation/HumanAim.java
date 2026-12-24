package io.github.bogdanvelicu.kelpie.util.rotation;

import java.util.Random;

/**
 * Where a hand on a mouse aims on the way to something: to a new place it flicks over in a slight bow, mostly a little too
 * far and at times not far enough, and then corrects; what is there already it follows with a little unrest. No two swings are the
 * same. {@link RotationManager} asks it each tick as part of a target, and {@link RotationRequest.Easing#SMOOTH} does the
 * turning at {@link #speed}. The rest of the mod aims without it, exactly and always the same way.
 */
public final class HumanAim {
    /** Something new further off (degrees) than this is a swing; nearer it is only followed. */
    private static final float START = 8;
    /** What is followed already takes another swing only when it gets away by this much (degrees). */
    private static final float LOST = 25;
    /** How far a swing misses: this share of the way, at most so many degrees, and how often it is too far. */
    private static final float LEAST = 0.04f;
    private static final float MOST = 0.11f;
    private static final float FURTHEST = 4.5f;
    private static final float TOO_FAR = 0.75f;
    /** Near enough (degrees) to where it misses to correct. */
    private static final float ENDS = 1.2f;
    /** A swing after something that keeps moving ends after this long (ticks). */
    private static final int LONGEST = 12;
    /** Degrees a tick at most: in a swing by how far it is, and otherwise. */
    private static final float SLOWEST = 16;
    private static final float FASTEST = 34;
    private static final float FOLLOWS = 22;
    private static final float DRIFTS = 3;
    /** Looking loosely, it does nothing about being off by less than this (degrees), and keeps the pitch in here. */
    private static final float LOOSE_YAW = 22;
    private static final float LOOSE_PITCH = 12;
    private static final float UP = -10;
    private static final float DOWN = 20;

    private final Random random;
    private boolean swings;
    /** What it looked at a tick ago, or null: a jump from there is something new. */
    private Rotation before;
    private int ticks;
    /** How far past the target the swing goes, how much it bends, and how far beside it a loose look comes to rest. */
    private float missYaw;
    private float missPitch;
    private float bow;
    private float restYaw;
    private float restPitch;
    private float unrestYaw;
    private float unrestPitch;
    private float speed = FOLLOWS;

    public HumanAim(Random random) {
        this.random = random;
    }

    /** The camera was elsewhere meanwhile. */
    public void start() {
        swings = false;
        before = null;
        restYaw = 0;
        restPitch = 0;
    }

    /** Degrees a tick at most, after {@link #next} or {@link #loosely}. */
    public float speed() {
        return speed;
    }

    /** Where to turn to this tick to look at {@code want}. */
    public Rotation next(Rotation now, Rotation want) {
        float dy = Rotation.wrap(want.yaw() - now.yaw());
        float dp = want.pitch() - now.pitch();
        boolean other = before == null || before.distanceTo(want) > START;
        before = want;
        if (swinging(dy, dp, Math.hypot(dy, dp) > (other ? START : LOST))) {
            return swing(now, dy, dp);
        }
        speed = FOLLOWS;
        return at(now, dy + unrestYaw, dp + unrestPitch);
    }

    /** The same where it only has to stay about in view: it drifts after it, and looks over anew once it is well off. */
    public Rotation loosely(Rotation now, Rotation want) {
        float dy = Rotation.wrap(want.yaw() - now.yaw()) + restYaw;
        float dp = Math.clamp(want.pitch(), UP, DOWN) - now.pitch() + restPitch;
        before = null;
        boolean off = Math.abs(dy) > LOOSE_YAW || Math.abs(dp) > LOOSE_PITCH;
        if (off && !swings) {
            restYaw = spread(5, 10);
            restPitch = spread(2, 4);
        }
        if (swinging(dy, dp, off)) {
            return swing(now, dy, dp);
        }
        speed = DRIFTS;
        return at(now, dy * 0.25f + unrestYaw, dp * 0.25f + unrestPitch);
    }

    private boolean swinging(float dy, float dp, boolean off) {
        unrestYaw = unrestYaw * 0.85f + spread(0.13f, 0.4f);
        unrestPitch = unrestPitch * 0.85f + spread(0.08f, 0.25f);
        if (swings) {
            swings = ++ticks < LONGEST && Math.hypot(dy + missYaw, dp + missPitch) > ENDS;
        } else if (off) {
            float dist = (float) Math.hypot(dy, dp);
            float miss = Math.min(FURTHEST, dist * (LEAST + (MOST - LEAST) * random.nextFloat())) * (random.nextFloat() < TOO_FAR ? 1 : -0.6f);
            float side = miss * spread(0.3f, 0.6f);
            missYaw = dy / dist * miss - dp / dist * side;
            missPitch = dp / dist * miss + dy / dist * side;
            bow = spread(0.12f, 0.3f);
            speed = Math.clamp(dist * 0.4f, SLOWEST, FASTEST) * (0.9f + 0.3f * random.nextFloat());
            ticks = 0;
            swings = true;
        }
        return swings;
    }

    private Rotation swing(Rotation now, float dy, float dp) {
        float y = dy + missYaw;
        float p = dp + missPitch;
        return at(now, y - p * bow, p + y * bow);
    }

    private float spread(float by, float most) {
        return Math.clamp((float) random.nextGaussian() * by, -most, most);
    }

    private static Rotation at(Rotation now, float yaw, float pitch) {
        return new Rotation(now.yaw() + yaw, Rotation.clampPitch(now.pitch() + pitch));
    }
}
