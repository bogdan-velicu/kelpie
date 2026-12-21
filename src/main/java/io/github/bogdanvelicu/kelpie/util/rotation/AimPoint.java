package io.github.bogdanvelicu.kelpie.util.rotation;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.Optional;

/**
 * Where on a mob to aim: the point nearest the crosshair, like a player would, instead of its middle. While the
 * crosshair is already on the mob (a little inside its outline) the point is where it already is, so the camera only
 * moves when the mob slips out from under it, and then only as far as its nearest edge. Falls back to the visible
 * point nearest the crosshair when that one is behind a block or out of reach, then to the middle.
 */
public final class AimPoint {
    /** How far inside the hit box the aim stays (blocks; at most 30% of a side), so a step of the mob is not a miss. */
    static final double INSET = 0.15;
    private static final double[] FRACTIONS = {0.15, 0.3, 0.5, 0.7, 0.85};

    private AimPoint() {
    }

    /** The point of {@code e} to aim at from {@code p}'s eyes and crosshair, within {@code reach}. */
    public static Vec3 on(LocalPlayer p, Entity e, double reach) {
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getViewVector(1f);
        AABB box = e.getBoundingBox();
        Vec3 q = nearCrosshair(eye, look, box);
        if (q.distanceTo(eye) <= reach && clear(p.level(), eye, q)) {
            return q;
        }
        Vec3 v = visibleNear(p.level(), eye, look, box, reach);
        return v != null ? v : box.getCenter();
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
    static Vec3 visibleNear(BlockGetter level, Vec3 eye, Vec3 look, AABB box, double reach) {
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
                    if (cos > bestCos && clear(level, eye, pt)) {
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
