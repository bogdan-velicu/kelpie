package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/**
 * The local player's movement, tick by tick, without a game: the same steps and numbers as the client (26.2
 * {@code LocalPlayer.aiStep}, {@code LivingEntity.travel}, {@code Entity.move}) on any {@link BlockGetter}, with
 * Minecraft's own block collision shapes. Walking, sprinting, jumping (with jump boost), falling, stepping up and
 * sliding along walls; not water, ladders, sneaking at edges, slime or other entities.
 *
 * <p>Fast tests drive it with keys and a camera to see where a macro would really end up, and it is checked against
 * recorded runs of a real player (MoveSimReplayTest).
 */
public final class MoveSim {
    /** What the player holds in one tick. */
    public record Keys(boolean forward, boolean back, boolean left, boolean right, boolean jump, boolean sneak,
                       boolean sprint) {
        public static final Keys NONE = new Keys(false, false, false, false, false, false, false);
    }

    /**
     * The player's movement stats: the movement speed attribute without sprinting, jump boost (0 = none), and how high
     * they step up without a jump (0.6, more with the Autostep Talisman).
     */
    public record Stats(double speed, int jumpBoost, float stepHeight) {
        public static final Stats VANILLA = new Stats(0.1, 0);

        public Stats(double speed, int jumpBoost) {
            this(speed, jumpBoost, PathSettings.STEP_HEIGHT);
        }
    }

    private static final double WIDTH = 0.6;
    private static final double HEIGHT = 1.8;
    private static final double GRAVITY = 0.08;
    private static final float JUMP = 0.42F;

    private final BlockGetter world;
    private final Stats stats;
    public double x;
    public double y;
    public double z;
    public double vx;
    public double vy;
    public double vz;
    public boolean onGround;
    public boolean sprinting;
    public boolean horizontalCollision;
    private boolean minorHorizontalCollision;
    private int noJumpDelay;
    // what the last tick did, to work the velocity back from a recorded position (anchor)
    private boolean lastX;
    private boolean lastZ;
    private boolean lastVertical;
    private double lastFriction;

    public MoveSim(BlockGetter world, Stats stats, double x, double y, double z) {
        this.world = world;
        this.stats = stats;
        this.x = x;
        this.y = y;
        this.z = z;
        this.onGround = !collisions(box().move(0, -1.0E-4, 0)).isEmpty();
    }

    public Vec3 position() {
        return new Vec3(x, y, z);
    }

    private AABB box() {
        return new AABB(x - WIDTH / 2, y, z - WIDTH / 2, x + WIDTH / 2, y + HEIGHT, z + WIDTH / 2);
    }

    /** One client tick with these keys and this camera yaw. */
    public void tick(Keys keys, float yaw) {
        float forwardImpulse = impulse(keys.forward, keys.back);
        float leftImpulse = impulse(keys.left, keys.right);
        boolean forward = forwardImpulse > 1.0E-5F;

        // LocalPlayer.aiStep: sprint
        if (!sprinting && forward && !keys.sneak && keys.sprint) {
            sprinting = true;
        }
        if (sprinting && (!forward || horizontalCollision && !minorHorizontalCollision)) {
            sprinting = false;
        }
        float speed = (float) (stats.speed * (sprinting ? 1.3 : 1.0));

        // LivingEntity.aiStep
        if (noJumpDelay > 0) {
            noJumpDelay--;
        }
        if (vx * vx + vz * vz < 9.0E-6) {
            vx = 0;
            vz = 0;
        }
        if (Math.abs(vy) < 0.003) {
            vy = 0;
        }
        // LocalPlayer.applyInput / modifyInput
        float xxa = 0;
        float zza = 0;
        float len = (float) Math.sqrt(leftImpulse * leftImpulse + forwardImpulse * forwardImpulse);
        if (len > 1.0E-4F) {
            float ix = leftImpulse / len * 0.98F;
            float iz = forwardImpulse / len * 0.98F;
            if (keys.sneak) {
                ix *= 0.3F;
                iz *= 0.3F;
            }
            float l = (float) Math.sqrt(ix * ix + iz * iz);
            float dx = Math.abs(ix / l);
            float dz = Math.abs(iz / l);
            float tan = dz > dx ? dx / dz : dz / dx;
            float modified = Math.min(l * Mth.sqrt(1.0F + tan * tan), 1.0F);
            xxa = ix / l * modified;
            zza = iz / l * modified;
        }
        if (keys.jump) {
            if (onGround && noJumpDelay == 0) {
                float power = JUMP * jumpFactor() + (stats.jumpBoost > 0 ? 0.1F * stats.jumpBoost : 0.0F);
                vy = Math.max(power, vy);
                if (sprinting) {
                    float a = yaw * (float) (Math.PI / 180.0);
                    vx += -Mth.sin(a) * 0.2;
                    vz += Mth.cos(a) * 0.2;
                }
                noJumpDelay = 10;
            }
        } else {
            noJumpDelay = 0;
        }

        // LivingEntity.travelInAir
        float blockFriction = onGround ? friction(below()) : 1.0F;
        float accel = onGround
                ? (blockFriction > 0.6 ? speed * (0.21600002F / (blockFriction * blockFriction * blockFriction)) : speed)
                : (sprinting ? 0.025999999F : 0.02F);
        moveRelative(accel, xxa, zza, yaw);
        move(xxa, zza, yaw);
        double movementY = vy - GRAVITY;
        float f = blockFriction * 0.91F;
        lastFriction = f;
        vx *= f;
        vz *= f;
        vy = movementY * 0.98F;
    }

    /**
     * Puts the player where a recording says they were after the tick just simulated, and works out the velocity
     * the game would carry on with from that real movement (the same friction and gravity the tick applied). One-step
     * checks against a recording then measure the model alone, not drift from earlier ticks.
     */
    public void anchor(double rx, double ry, double rz, double px, double py, double pz) {
        double mx = rx - px;
        double my = ry - py;
        double mz = rz - pz;
        x = rx;
        y = ry;
        z = rz;
        vx = (lastX ? 0 : mx) * lastFriction;
        vz = (lastZ ? 0 : mz) * lastFriction;
        vy = ((lastVertical ? 0 : my) - GRAVITY) * 0.98F;
    }

    /**
     * Sets the velocity, e.g. the one a server teleport left the player with.
     */
    public void velocity(double x, double y, double z) {
        vx = x;
        vy = y;
        vz = z;
    }

    /**
     * Puts a player standing within {@code tolerance} of a floor exactly on it: positions written with few decimals
     * can sit a hair inside a carpet or slab, where collisions no longer work as in the game.
     */
    public void settle(double tolerance) {
        AABB lifted = box().move(0, tolerance, 0);
        double down = Shapes.collide(Direction.Axis.Y, lifted, collisions(lifted.expandTowards(0, -2 * tolerance, 0)),
                -2 * tolerance);
        if (down > -2 * tolerance) {
            y = y + tolerance + down;
        }
    }

    private void moveRelative(float speed, float xxa, float zza, float yaw) {
        double lenSq = xxa * xxa + zza * zza;
        if (lenSq < 1.0E-7) {
            return;
        }
        double ix = xxa;
        double iz = zza;
        if (lenSq > 1.0) {
            double l = Math.sqrt(lenSq);
            ix /= l;
            iz /= l;
        }
        ix *= speed;
        iz *= speed;
        float sin = Mth.sin(yaw * (float) (Math.PI / 180.0));
        float cos = Mth.cos(yaw * (float) (Math.PI / 180.0));
        vx += ix * cos - iz * sin;
        vz += iz * cos + ix * sin;
    }

    /** Entity.move for a player on its own feet: collide (with stepping up), then the collision results. */
    private void move(float xxa, float zza, float yaw) {
        Vec3 delta = new Vec3(vx, vy, vz);
        Vec3 moved = collide(delta);
        x += moved.x;
        y += moved.y;
        z += moved.z;
        boolean xc = !Mth.equal(delta.x, moved.x);
        boolean zc = !Mth.equal(delta.z, moved.z);
        horizontalCollision = xc || zc;
        boolean vertical = delta.y != moved.y;
        onGround = vertical && delta.y < 0.0;
        minorHorizontalCollision = horizontalCollision && minor(moved, xxa, zza, yaw);
        if (xc) {
            vx = 0;
        }
        if (zc) {
            vz = 0;
        }
        if (vertical) {
            vy = 0;
        }
        lastX = xc;
        lastZ = zc;
        lastVertical = vertical;
    }

    private Vec3 collide(Vec3 movement) {
        AABB box = box();
        if (movement.lengthSqr() == 0.0) {
            return movement;
        }
        Vec3 step = collideWith(movement, box, collisions(box.expandTowards(movement)));
        boolean xc = movement.x != step.x;
        boolean yc = movement.y != step.y;
        boolean zc = movement.z != step.z;
        boolean groundAfter = yc && movement.y < 0.0;
        if ((groundAfter || onGround) && (xc || zc)) {
            AABB grounded = groundAfter ? box.move(0.0, step.y, 0.0) : box;
            AABB stepBox = grounded.expandTowards(movement.x, stats.stepHeight, movement.z);
            if (!groundAfter) {
                stepBox = stepBox.expandTowards(0.0, -1.0E-5F, 0.0);
            }
            List<VoxelShape> colliders = collisions(stepBox);
            for (float h : stepHeights(grounded, colliders, stats.stepHeight, (float) step.y)) {
                Vec3 up = collideWith(new Vec3(movement.x, h, movement.z), grounded, colliders);
                if (up.horizontalDistanceSqr() > step.horizontalDistanceSqr()) {
                    return up.subtract(0.0, box.minY - grounded.minY, 0.0);
                }
            }
        }
        return step;
    }

    private static float[] stepHeights(AABB box, List<VoxelShape> colliders, float highest, float skip) {
        it.unimi.dsi.fastutil.floats.FloatSet set = new it.unimi.dsi.fastutil.floats.FloatArraySet(4);
        for (VoxelShape c : colliders) {
            for (double coord : c.getCoords(Direction.Axis.Y)) {
                float rel = (float) (coord - box.minY);
                if (!(rel < 0.0F) && rel != skip) {
                    if (rel > highest) {
                        break;
                    }
                    set.add(rel);
                }
            }
        }
        float[] out = set.toFloatArray();
        java.util.Arrays.sort(out);
        return out;
    }

    private static Vec3 collideWith(Vec3 movement, AABB box, List<VoxelShape> shapes) {
        if (shapes.isEmpty()) {
            return movement;
        }
        Vec3 resolved = Vec3.ZERO;
        for (Direction.Axis axis : Direction.axisStepOrder(movement)) {
            double d = movement.get(axis);
            if (d != 0.0) {
                resolved = resolved.with(axis, Shapes.collide(axis, box.move(resolved), shapes, d));
            }
        }
        return resolved;
    }

    /** The block collision shapes, placed in the world, of every block touching the box (and one around). */
    private List<VoxelShape> collisions(AABB box) {
        List<VoxelShape> out = new ArrayList<>();
        int x0 = Mth.floor(box.minX - 1.0E-7) - 1;
        int x1 = Mth.floor(box.maxX + 1.0E-7) + 1;
        int y0 = Mth.floor(box.minY - 1.0E-7) - 1;
        int y1 = Mth.floor(box.maxY + 1.0E-7) + 1;
        int z0 = Mth.floor(box.minZ - 1.0E-7) - 1;
        int z1 = Mth.floor(box.maxZ + 1.0E-7) + 1;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int bx = x0; bx <= x1; bx++) {
            for (int by = y0; by <= y1; by++) {
                for (int bz = z0; bz <= z1; bz++) {
                    p.set(bx, by, bz);
                    BlockState s = world.getBlockState(p);
                    if (s.isAir()) {
                        continue;
                    }
                    VoxelShape shape = s.getCollisionShape(world, p, CollisionContext.empty());
                    if (!shape.isEmpty()) {
                        out.add(shape.move(bx, by, bz));
                    }
                }
            }
        }
        return out;
    }

    private boolean minor(Vec3 movement, float xxa, float zza, float yaw) {
        float a = yaw * (float) (Math.PI / 180.0);
        double sin = Mth.sin(a);
        double cos = Mth.cos(a);
        double gx = xxa * cos - zza * sin;
        double gz = zza * cos + xxa * sin;
        double aLen = gx * gx + gz * gz;
        double mLen = movement.x * movement.x + movement.z * movement.z;
        if (aLen < 1.0E-5F || mLen < 1.0E-5F) {
            return false;
        }
        double angle = Math.acos((gx * movement.x + gz * movement.z) / Math.sqrt(aLen * mLen));
        return angle < 0.13962634F;
    }

    /** The block whose friction applies: under the middle of the feet, else the nearest one holding the player up. */
    private BlockPos below() {
        BlockPos mid = BlockPos.containing(x, y - 0.500001, z);
        if (!world.getBlockState(mid).getCollisionShape(world, mid, CollisionContext.empty()).isEmpty()) {
            return mid;
        }
        BlockPos best = mid;
        double bestD = Double.MAX_VALUE;
        int by = Mth.floor(y - 0.500001);
        for (int bx = Mth.floor(x - WIDTH / 2); bx <= Mth.floor(x + WIDTH / 2); bx++) {
            for (int bz = Mth.floor(z - WIDTH / 2); bz <= Mth.floor(z + WIDTH / 2); bz++) {
                BlockPos p = new BlockPos(bx, by, bz);
                if (world.getBlockState(p).getCollisionShape(world, p, CollisionContext.empty()).isEmpty()) {
                    continue;
                }
                double d = Vec3.atCenterOf(p).distanceToSqr(x, y, z);
                if (d < bestD) {
                    bestD = d;
                    best = p;
                }
            }
        }
        return best;
    }

    private float friction(BlockPos p) {
        return world.getBlockState(p).getBlock().getFriction();
    }

    private float jumpFactor() {
        float here = world.getBlockState(BlockPos.containing(x, y, z)).getBlock().getJumpFactor();
        return here == 1.0F ? world.getBlockState(below()).getBlock().getJumpFactor() : here;
    }

    private static float impulse(boolean positive, boolean negative) {
        return positive == negative ? 0.0F : positive ? 1.0F : -1.0F;
    }
}
