package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Which zombie to go for, and whether a click now hits it and no other. */
final class Foes {
    /** The helmets the zombies of Discipline wear, and the sword each wants. */
    private static final Map<String, String> SWORDS = Map.of(
            "leather_helmet", "wooden_sword",
            "iron_helmet", "iron_sword",
            "golden_helmet", "golden_sword",
            "diamond_helmet", "diamond_sword");
    /** The helmet of the zombies that cost points in Force. */
    static final String PENALTY_HELMET = "leather_helmet";
    /** Others are taken to be this much bigger (blocks): they move between the look and the click. */
    static final double WIDER = 0.15;

    private static final double[] SPREAD = {0.2, 0.5, 0.8};

    /** A zombie that may be hit: distance (blocks), how far the camera must turn (degrees), whether a wrong one is in the way. */
    record Foe(int id, double distance, double turn, boolean blocked) {
    }

    private Foes() {
    }

    /** The sword (item id) for a zombie wearing {@code helmet} (item id), or null when it is none of the known ones. */
    static String swordFor(String helmet) {
        return SWORDS.get(helmet);
    }

    /** The hotbar slot (0 to 8) holding {@code item}, or -1. {@code hotbar} are item ids. */
    static int slotOf(List<String> hotbar, String item) {
        return hotbar.indexOf(item);
    }

    /** The best of {@code foes}, or null: in reach first, then little turning; the {@code current} one is kept when close. */
    static Foe pick(List<Foe> foes, int current, double reach) {
        Foe best = null;
        double bestCost = Double.MAX_VALUE;
        for (Foe f : foes) {
            double cost = 2 * Math.max(0, f.distance - reach) + f.turn / 45 + (f.blocked ? 3 : 0) - (f.id == current ? 0.7 : 0);
            if (cost < bestCost) {
                bestCost = cost;
                best = f;
            }
        }
        return best;
    }

    /** Whether looking along {@code look} meets {@code target} within {@code reach} and none of {@code others} before it. */
    static boolean onlyHits(Vec3 eye, Vec3 look, double reach, AABB target, List<AABB> others) {
        Vec3 end = eye.add(look.normalize().scale(reach));
        double at;
        if (target.contains(eye)) {
            at = 0;
        } else {
            Optional<Vec3> hit = target.clip(eye, end);
            if (hit.isEmpty()) {
                return false;
            }
            at = hit.get().distanceTo(eye);
        }
        for (AABB o : others) {
            AABB wide = o.inflate(WIDER);
            Optional<Vec3> hit = wide.clip(eye, end);
            if (wide.contains(eye) || hit.isPresent() && hit.get().distanceTo(eye) < at) {
                return false;
            }
        }
        return true;
    }

    /**
     * The point of {@code target} nearest where the crosshair is along {@code look}, of those that can be hit without
     * hitting one of {@code others}; null when there is none.
     */
    static Vec3 cleanPoint(Vec3 eye, Vec3 look, double reach, AABB target, List<AABB> others) {
        Vec3 best = null;
        double bestCos = -2;
        for (double fx : SPREAD) {
            for (double fy : SPREAD) {
                for (double fz : SPREAD) {
                    Vec3 p = new Vec3(target.minX + target.getXsize() * fx, target.minY + target.getYsize() * fy,
                            target.minZ + target.getZsize() * fz);
                    Vec3 to = p.subtract(eye).normalize();
                    double cos = to.dot(look);
                    if (cos > bestCos && onlyHits(eye, to, reach, target, others)) {
                        best = p;
                        bestCos = cos;
                    }
                }
            }
        }
        return best;
    }

    /**
     * Where to stand to hit the zombie at {@code foe}: between it and the middle, so that a hit sends it outward, at
     * most {@code leash} blocks from the middle.
     */
    static Vec3 standFor(Vec3 middle, Vec3 foe, double gap, double leash) {
        Vec3 out = new Vec3(foe.x - middle.x, 0, foe.z - middle.z);
        double far = out.length();
        if (far <= gap) {
            return middle;
        }
        return middle.add(out.scale(Math.min(far - gap, leash) / far));
    }
}
