package io.github.bogdanvelicu.kelpie.util.game;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * The player's bobber as the client sees it this tick.
 *
 * @param hooked the name of the entity it is stuck in, or null
 */
public record Bobber(Vec3 pos, boolean water, boolean lava, boolean onGround, String hooked) {
    /** A floating bobber sits at the surface, now and then just above the liquid's block (blocks). */
    private static final double SURFACE_SLACK = 0.2;

    /** The player's bobber, or null while none is out. */
    public static Bobber own() {
        LocalPlayer p = Minecraft.getInstance().player;
        FishingHook hook = p == null ? null : p.fishing;
        if (hook == null || hook.isRemoved()) {
            return null;
        }
        Vec3 at = hook.position();
        Level level = hook.level();
        BlockState in = liquid(level, at.y, at);
        BlockState under = liquid(level, at.y - SURFACE_SLACK, at);
        return new Bobber(at, in.is(Blocks.WATER) || under.is(Blocks.WATER),
                in.is(Blocks.LAVA) || under.is(Blocks.LAVA), hook.onGround(),
                hook.getHookedIn() == null ? null : EntityUtil.name(hook.getHookedIn()));
    }

    /** The liquid at a height as its own block, also where it only fills another block (seagrass, stairs). */
    private static BlockState liquid(Level level, double y, Vec3 at) {
        return level.getFluidState(BlockPos.containing(at.x, y, at.z)).createLegacyBlock();
    }

    /** Where other players' bobbers are. */
    public static List<Vec3> others() {
        LocalPlayer p = Minecraft.getInstance().player;
        List<Vec3> out = new ArrayList<>();
        EntityUtil.where(e -> e instanceof FishingHook && (p == null || e != p.fishing)).forEach(e -> out.add(e.position()));
        return out;
    }
}
