package io.github.bogdanvelicu.kelpie.util.rotation;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.function.Supplier;

/**
 * What a {@link RotationRequest} aims at. Resolved every tick against the player's current eye position,
 * so moving targets (entities, a point while the player walks) are tracked. Returning {@code null} means
 * "target gone" and ends the request.
 */
@FunctionalInterface
public interface RotationTarget {
    /** The rotation to ease toward this tick, or {@code null} when the target no longer exists. */
    Rotation resolve(LocalPlayer player);

    /** Short label for the debug HUD. */
    default String describe() {
        return "custom";
    }

    /** Fixed angles. */
    static RotationTarget angles(float yaw, float pitch) {
        Rotation r = new Rotation(Rotation.wrap(yaw), Rotation.clampPitch(pitch));
        return new RotationTarget() {
            @Override
            public Rotation resolve(LocalPlayer p) {
                return r;
            }

            @Override
            public String describe() {
                return "angles";
            }
        };
    }

    /** A fixed yaw; pitch is left wherever it is. */
    static RotationTarget yaw(float yaw) {
        float y = Rotation.wrap(yaw);
        return new RotationTarget() {
            @Override
            public Rotation resolve(LocalPlayer p) {
                return new Rotation(y, p.getXRot());
            }

            @Override
            public String describe() {
                return "yaw";
            }
        };
    }

    /** A world point. */
    static RotationTarget point(Vec3 point) {
        return new RotationTarget() {
            @Override
            public Rotation resolve(LocalPlayer p) {
                return Rotation.between(p.getEyePosition(), point);
            }

            @Override
            public String describe() {
                return String.format(java.util.Locale.ROOT, "point %.1f %.1f %.1f", point.x, point.y, point.z);
            }
        };
    }

    /** The centre of a block. */
    static RotationTarget block(BlockPos pos) {
        return point(Vec3.atCenterOf(pos));
    }

    /** A point recomputed every tick (e.g. a moving waypoint); {@code null} from the supplier ends it. */
    static RotationTarget tracking(Supplier<Vec3> point) {
        return new RotationTarget() {
            @Override
            public Rotation resolve(LocalPlayer p) {
                Vec3 v = point.get();
                return v == null ? null : Rotation.between(p.getEyePosition(), v);
            }

            @Override
            public String describe() {
                return "tracking";
            }
        };
    }

    /**
     * An entity, aimed at {@code heightFraction} of its bounding-box height (0 = feet, 0.5 = centre,
     * ~0.85 = head). Ends when the entity is removed.
     */
    static RotationTarget entity(Entity e, double heightFraction) {
        return new RotationTarget() {
            @Override
            public Rotation resolve(LocalPlayer p) {
                if (e == null || e.isRemoved()) {
                    return null;
                }
                var box = e.getBoundingBox();
                Vec3 aim = new Vec3((box.minX + box.maxX) / 2, box.minY + (box.maxY - box.minY) * heightFraction,
                        (box.minZ + box.maxZ) / 2);
                return Rotation.between(p.getEyePosition(), aim);
            }

            @Override
            public String describe() {
                return "entity " + e.getName().getString();
            }
        };
    }

    /** An entity's bounding-box centre. */
    static RotationTarget entity(Entity e) {
        return entity(e, 0.5);
    }
}
