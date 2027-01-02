package io.github.bogdanvelicu.kelpie.util.rotation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

/**
 * "What would I hit?" — ray casts from the player's eyes along a rotation, for checking an aim before
 * clicking ({@code InputManager.leftClick}) or picking a reachable target. Client thread only; every method
 * returns {@code null}/{@code false} with no world.
 */
public final class Raycast {
    private Raycast() {
    }

    /** The block hit looking along {@code rotation} within {@code reach} blocks (outline shapes), or null. */
    public static BlockHitResult block(Rotation rotation, double reach) {
        LocalPlayer p = Minecraft.getInstance().player;
        return p == null ? null : block(p.getEyePosition(), rotation, reach);
    }

    /** The same looking from {@code eye}. */
    public static BlockHitResult block(Vec3 eye, Rotation rotation, double reach) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || rotation == null) {
            return null;
        }
        Vec3 end = eye.add(rotation.direction().scale(reach));
        BlockHitResult hit = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, p));
        return hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    /**
     * The first entity matching {@code filter} along {@code rotation} within {@code reach}, stopping at the
     * first block in the way. Null if none.
     */
    public static EntityHitResult entity(Rotation rotation, double reach, Predicate<Entity> filter) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return null;
        }
        Vec3 eye = p.getEyePosition();
        BlockHitResult wall = block(rotation, reach);
        return entityThroughWalls(eye, rotation, wall == null ? reach : wall.getLocation().distanceTo(eye), filter);
    }

    /**
     * The first entity but the player that matches {@code filter}, looking from any point (such as a free camera) along
     * {@code rotation} within {@code reach}, whatever blocks are in the way. Null if none.
     */
    public static EntityHitResult entityThroughWalls(Vec3 from, Rotation rotation, double reach, Predicate<Entity> filter) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || rotation == null) {
            return null;
        }
        Vec3 end = from.add(rotation.direction().scale(reach));
        AABB sweep = new AABB(from, end).inflate(1.0);
        Predicate<Entity> pred = e -> !e.isSpectator() && e.isPickable() && e != p
                && (filter == null || filter.test(e));
        return ProjectileUtil.getEntityHitResult(p, from, end, sweep, pred, reach * reach);
    }

    /**
     * The entity a left click asked for now will meet: from where the player is by now, while {@link #current} is from
     * before this tick's step, a block back at full speed. Null for a block or nothing.
     */
    public static EntityHitResult ahead() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p == null ? null : entity(new Rotation(p.getYRot(), p.getXRot()), entityReach(), null);
    }

    /** What the player's current rotation hits (block or entity) within the vanilla interaction ranges. */
    public static HitResult current() {
        Minecraft mc = Minecraft.getInstance();
        return mc.hitResult;
    }

    /** True when the current crosshair target is {@code e}. */
    public static boolean isLookingAt(Entity e) {
        return current() instanceof EntityHitResult eh && eh.getEntity() == e;
    }

    /** True when the current crosshair target is the block at {@code pos}. */
    public static boolean isLookingAt(BlockPos pos) {
        return current() instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK
                && bh.getBlockPos().equals(pos);
    }

    /** True when looking along {@code rotation} would hit {@code e} within {@code reach}. */
    public static boolean wouldHit(Rotation rotation, Entity e, double reach) {
        EntityHitResult hit = entity(rotation, reach, x -> x == e);
        return hit != null && hit.getEntity() == e;
    }

    /** True when looking along {@code rotation} would hit the block at {@code pos} within {@code reach}. */
    public static boolean wouldHit(Rotation rotation, BlockPos pos, double reach) {
        BlockHitResult hit = block(rotation, reach);
        return hit != null && hit.getBlockPos().equals(pos);
    }

    /** True when nothing solid lies between the player's eyes and {@code point} (collider shapes). */
    public static boolean canSee(Vec3 point) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || point == null) {
            return false;
        }
        BlockHitResult hit = mc.level.clip(new ClipContext(p.getEyePosition(), point, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, p));
        return hit.getType() == HitResult.Type.MISS;
    }

    /** The player's block reach (vanilla attribute). */
    public static double blockReach() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p == null ? 4.5 : p.blockInteractionRange();
    }

    /** The player's entity reach (vanilla attribute). */
    public static double entityReach() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p == null ? 3.0 : p.entityInteractionRange();
    }
}
