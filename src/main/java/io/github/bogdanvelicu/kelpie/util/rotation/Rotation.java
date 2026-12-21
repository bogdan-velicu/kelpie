package io.github.bogdanvelicu.kelpie.util.rotation;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * An immutable yaw/pitch pair in Minecraft's convention (degrees; yaw 0 = +Z/south, 90 = -X/west;
 * pitch -90 = straight up, +90 = straight down), plus the angle maths every aim/walk helper needs.
 */
public record Rotation(float yaw, float pitch) {
    /** The rotation that looks from {@code from} at {@code to}. */
    public static Rotation between(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
        return new Rotation(wrap(yaw), clampPitch(pitch));
    }

    /** The rotation that looks from the local player's eyes at {@code target}, or {@code null}. */
    public static Rotation toward(Vec3 target) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || target == null) {
            return null;
        }
        return between(mc.player.getEyePosition(), target);
    }

    /** The rotation that looks at {@code e}'s bounding-box centre, or {@code null}. */
    public static Rotation toward(Entity e) {
        return e == null ? null : toward(e.getBoundingBox().getCenter());
    }

    /** The local player's current (un-interpolated) rotation, or {@code null} with no player. */
    public static Rotation player() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? null : new Rotation(mc.player.getYRot(), mc.player.getXRot());
    }

    /** Unit look vector of this rotation. */
    public Vec3 direction() {
        // Same formula as vanilla Entity.calculateViewVector.
        double p = Math.toRadians(pitch);
        double y = Math.toRadians(-yaw);
        double cosP = Math.cos(p);
        return new Vec3(Math.sin(y) * cosP, -Math.sin(p), Math.cos(y) * cosP);
    }

    /** Signed shortest yaw difference {@code other - this}, in (-180, 180]. */
    public float yawDelta(Rotation other) {
        return wrap(other.yaw - yaw);
    }

    /** Angular distance (degrees) to {@code other}, treating yaw/pitch as a flat 2-D space. */
    public float distanceTo(Rotation other) {
        float dy = yawDelta(other);
        float dp = other.pitch - pitch;
        return (float) Math.sqrt(dy * dy + dp * dp);
    }

    /** Normalise an angle to [-180, 180). */
    public static float wrap(float degrees) {
        float d = degrees % 360f;
        if (d >= 180f) {
            d -= 360f;
        }
        if (d < -180f) {
            d += 360f;
        }
        return d;
    }

    public static float clampPitch(float pitch) {
        return Math.clamp(pitch, -90f, 90f);
    }
}
