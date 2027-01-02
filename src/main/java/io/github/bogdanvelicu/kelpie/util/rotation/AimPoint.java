package io.github.bogdanvelicu.kelpie.util.rotation;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.List;
import java.util.Optional;

/**
 * Where on a mob to aim: at about the player's own eye level, like a player would, and there the point nearest the
 * crosshair. While the crosshair is already on that part of the mob (a little inside its outline) the point is where it
 * already is, so the camera only moves when the mob slips out from under it, and then only as far as its nearest edge.
 * Falls back to the visible point nearest the crosshair, at eye level and then anywhere on the mob, when that one is
 * behind a block or out of reach, then to the middle.
 */
public final class AimPoint {
    /** How far inside the hit box the aim stays (blocks; at most 30% of a side), so a step of the mob is not a miss. */
    static final double INSET = 0.15;
    /** How far up or down (degrees) the camera may point at a mob that stands at eye level. */
    static final double LEVEL_PITCH = 8;
    /** Height (blocks) of the part aimed at when the whole mob is below or above eye level. */
    private static final double LEVEL_MIN = 0.5;
    private static final double[] FRACTIONS = {0.15, 0.3, 0.5, 0.7, 0.85};

    private AimPoint() {
    }

    /** The point of {@code e} to aim at from {@code p}'s eyes and crosshair, within {@code reach}. */
    public static Vec3 on(LocalPlayer p, Entity e, double reach) {
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getViewVector(1f);
        AABB box = e.getBoundingBox();
        AABB level = eyeLevel(eye, box);
        Vec3 q = nearCrosshair(eye, look, level);
        List<AABB> dying = dying(p, e, reach);
        if (q.distanceTo(eye) <= reach && free(eye, q, dying) && clear(p.level(), eye, q)) {
            return q;
        }
        Vec3 v = visibleNear(p.level(), eye, look, level, reach, dying);
        if (v == null) {
            v = visibleNear(p.level(), eye, look, box, reach, dying);
        }
        if (v == null && !dying.isEmpty()) {
            v = visibleNear(p.level(), eye, look, box, reach, List.of());
        }
        return v != null ? v : box.getCenter();
    }

    /** The boxes of mobs near that are dying: they take the click meant for one behind them. */
    private static List<AABB> dying(LocalPlayer p, Entity e, double reach) {
        return p.level().getEntities(p, p.getBoundingBox().inflate(Math.min(reach, 6)),
                o -> o != e && o instanceof LivingEntity l && l.isDeadOrDying() && o.isPickable()).stream().map(Entity::getBoundingBox).toList();
    }

    /** Whether none of {@code boxes} is between {@code eye} and {@code point}. */
    static boolean free(Vec3 eye, Vec3 point, List<AABB> boxes) {
        return boxes.stream().noneMatch(b -> b.contains(eye) || b.clip(eye, point).isPresent());
    }

    /**
     * The part of {@code box} at the height of {@code eye}: what the camera sees within {@value #LEVEL_PITCH} degrees of
     * level, or the top (or bottom) of a mob that is all below (or above) that.
     */
    static AABB eyeLevel(Vec3 eye, AABB box) {
        double dx = Math.max(Math.max(box.minX - eye.x, 0), eye.x - box.maxX);
        double dz = Math.max(Math.max(box.minZ - eye.z, 0), eye.z - box.maxZ);
        double half = Math.max(LEVEL_MIN / 2, Math.hypot(dx, dz) * Math.tan(Math.toRadians(LEVEL_PITCH)));
        double tall = Math.min(LEVEL_MIN, box.getYsize());
        double lo = Math.clamp(eye.y - half, box.minY, box.maxY - tall);
        double hi = Math.clamp(eye.y + half, lo + tall, box.maxY);
        return new AABB(box.minX, lo, box.minZ, box.maxX, hi, box.maxZ);
    }

    /**
     * The point of {@code box} (shrunk by {@value #INSET}) nearest the ray from {@code eye} along {@code look}: where
     * the ray enters it when it hits, else the box point closest to the ray. Pure geometry.
     */
    public static Vec3 nearCrosshair(Vec3 eye, Vec3 look, AABB box) {
        AABB in = box.deflate(Math.min(INSET, box.getXsize() * 0.3), Math.min(INSET, box.getYsize() * 0.3),
                Math.min(INSET, box.getZsize() * 0.3));
        Vec3 dir = look.normalize();
        if (in.contains(eye)) {
            return eye.add(dir.scale(0.1));
        }
        Optional<Vec3> hit = in.clip(eye, eye.add(dir.scale(256)));
        if (hit.isPresent()) {
            return hit.get();
        }
        Vec3 q = in.getCenter();
        for (int i = 0; i < 4; i++) {
            double t = Math.max(0.1, q.subtract(eye).dot(dir));
            Vec3 onRay = eye.add(dir.scale(t));
            q = new Vec3(Math.clamp(onRay.x, in.minX, in.maxX), Math.clamp(onRay.y, in.minY, in.maxY),
                    Math.clamp(onRay.z, in.minZ, in.maxZ));
        }
        return q;
    }

    /** Of points spread over {@code box}, the one in reach and in sight nearest the crosshair's direction; or null. */
    static Vec3 visibleNear(BlockGetter level, Vec3 eye, Vec3 look, AABB box, double reach, List<AABB> dying) {
        Vec3 dir = look.normalize();
        Vec3 best = null;
        double bestCos = -2;
        for (double fy : FRACTIONS) {
            for (double fx : FRACTIONS) {
                for (double fz : FRACTIONS) {
                    Vec3 pt = new Vec3(box.minX + box.getXsize() * fx, box.minY + box.getYsize() * fy,
                            box.minZ + box.getZsize() * fz);
                    Vec3 to = pt.subtract(eye);
                    double len = to.length();
                    if (len > reach || len < 1e-6) {
                        continue;
                    }
                    double cos = to.dot(dir) / len;
                    if (cos > bestCos && free(eye, pt, dying) && clear(level, eye, pt)) {
                        best = pt;
                        bestCos = cos;
                    }
                }
            }
        }
        return best;
    }

    private static boolean clear(BlockGetter level, Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE,
                CollisionContext.empty())).getType() == HitResult.Type.MISS;
    }
}
