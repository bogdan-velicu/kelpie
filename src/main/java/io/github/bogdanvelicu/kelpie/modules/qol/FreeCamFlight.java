package io.github.bogdanvelicu.kelpie.modules.qol;

import net.minecraft.world.phys.Vec3;

/** Where the flying Free Cam is and where it looks. It moves once per tick and is drawn on the way there. */
final class FreeCamFlight {
    static final double TICKS_PER_SECOND = 20;
    /** Degrees per mouse unit, as in vanilla's {@code Entity.turn}. */
    private static final float DEGREES_PER_UNIT = 0.15f;
    private static final float MAX_PITCH = 90f;

    private Vec3 position;
    private Vec3 previous;
    private float yaw;
    private float pitch;

    FreeCamFlight(Vec3 position, float yaw, float pitch) {
        this.position = position;
        this.previous = position;
        this.yaw = yaw;
        this.pitch = pitch;
    }

    void turn(double dx, double dy) {
        yaw += (float) dx * DEGREES_PER_UNIT;
        pitch = Math.clamp(pitch + (float) dy * DEGREES_PER_UNIT, -MAX_PITCH, MAX_PITCH);
    }

    /**
     * Flies for one tick. The directions are 1, 0 or -1; forward and left are along the ground, whatever the pitch.
     *
     * @param horizontalSpeed in blocks per second, also when going forward and sideways at once
     * @param verticalSpeed   in blocks per second
     */
    void tick(int forward, int left, int up, double horizontalSpeed, double verticalSpeed) {
        previous = position;
        // Yaw 0 looks along +z and turns towards -x, so forward is (-sin, cos) and left of that (cos, sin).
        double sin = Math.sin(Math.toRadians(yaw));
        double cos = Math.cos(Math.toRadians(yaw));
        double step = horizontalSpeed / TICKS_PER_SECOND;
        if (forward != 0 && left != 0) {
            step /= Math.sqrt(2); // both keys together go no faster than one
        }
        position = position.add((left * cos - forward * sin) * step, up * verticalSpeed / TICKS_PER_SECOND,
                (forward * cos + left * sin) * step);
    }

    /** The position {@code partialTicks} of the way from the last tick to this one. */
    Vec3 position(float partialTicks) {
        return previous.lerp(position, partialTicks);
    }

    float yaw() {
        return yaw;
    }

    float pitch() {
        return pitch;
    }
}
