package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.rotation.AimPoint;
import io.github.bogdanvelicu.kelpie.util.rotation.Raycast;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationRequest;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationTarget;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Clicks an entity in reach with the crosshair on it: a melee hit, or a right click on an NPC. */
final class ClickAttack implements Attack {
    /** Ticks with the camera on the aim point but the crosshair never on the target before it counts as stuck. */
    static final int STALL_TICKS = 40;
    /** Kept short of the full entity reach (blocks): the server checks reach from its own idea of where we are. */
    static final double REACH_MARGIN = 0.3;

    private final Object owner;
    private final Entity target;
    private final boolean left;
    private final float aimSpeed;
    private final int clickGap;

    private RotationRequest aim;
    private int ticks;
    private int lastClick = -1_000;
    private int offTarget;
    private boolean landed;

    ClickAttack(Object owner, Entity target, boolean left, float aimSpeed, int clickGap) {
        this.owner = owner;
        this.target = target;
        this.left = left;
        this.aimSpeed = aimSpeed;
        this.clickGap = clickGap;
    }

    private static double reach() {
        return Raycast.entityReach() - REACH_MARGIN;
    }

    @Override
    public Status tick(LocalPlayer p) {
        ticks++;
        landed = false;
        if (!reaches(p.level(), p.getEyePosition(), target.getBoundingBox())) {
            stop();
            return Status.NO_LINE;
        }
        if (aim == null || !aim.isActive()) {
            // The point of the target nearest the crosshair (not its middle), in sight and reach.
            aim = RotationManager.request(owner,
                    RotationTarget.tracking(() -> target.isRemoved() ? null : AimPoint.on(p, target, reach())),
                    RotationManager.PRIORITY_AIM, aimSpeed);
        }
        HitResult hit = Raycast.current();
        if (Engage.partOf(hit, target)) {
            offTarget = 0;
            if (ticks - lastClick >= clickGap) {
                if (left) {
                    InputManager.leftClick(owner);
                } else {
                    InputManager.rightClick(owner);
                }
                lastClick = ticks;
                landed = true;
                return Status.CLICKED;
            }
        } else if (aim.isOnTarget(2f) && ++offTarget > STALL_TICKS) {
            DebugLog.log("engage", String.format(Locale.ROOT, "%s at %s: aimed %d ticks from %s, crosshair on %s",
                    EntityUtil.name(target), target.blockPosition().toShortString(), STALL_TICKS,
                    p.blockPosition().toShortString(), Engage.describe(hit)));
            offTarget = 0;
            return Status.STUCK;
        }
        return Status.AIMING;
    }

    @Override
    public void stop() {
        offTarget = 0;
        if (aim != null) {
            aim.cancel();
            aim = null;
        }
    }

    @Override
    public boolean reaches(BlockGetter level, Vec3 eye, AABB box) {
        return Engage.visiblePoint(level, eye, box, reach()) != null;
    }

    @Override
    public List<BlockPos> spots(BlockGetter level, AABB box, Set<BlockPos> exclude, BlockPos from) {
        return Engage.walkSpots(level, box, reach(), exclude, from);
    }

    @Override
    public boolean landed() {
        return landed;
    }
}
