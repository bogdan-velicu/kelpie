package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

import java.util.HashSet;
import java.util.Set;

/** A made-up world of stone blocks that a test can add and take away. */
final class Blocky implements BlockGetter, Solid {
    private final Set<BlockPos> stone = new HashSet<>();

    Blocky set(int x, int y, int z, boolean solid) {
        if (solid) {
            stone.add(new BlockPos(x, y, z));
        } else {
            stone.remove(new BlockPos(x, y, z));
        }
        return this;
    }

    /** A square floor whose top is y 64, {@code radius} blocks around 0 0. */
    Blocky floor(int radius) {
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                set(x, 63, z, true);
            }
        }
        return this;
    }

    @Override
    public boolean at(int x, int y, int z) {
        return stone.contains(new BlockPos(x, y, z));
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        return stone.contains(pos) ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
    }

    @Override
    public BlockEntity getBlockEntity(BlockPos pos) {
        return null;
    }

    @Override
    public FluidState getFluidState(BlockPos pos) {
        return getBlockState(pos).getFluidState();
    }

    @Override
    public int getHeight() {
        return 384;
    }

    @Override
    public int getMinY() {
        return -64;
    }
}
