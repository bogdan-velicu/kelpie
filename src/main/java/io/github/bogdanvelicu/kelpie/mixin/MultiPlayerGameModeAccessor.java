package io.github.bogdanvelicu.kelpie.mixin;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The block the game is breaking, for {@link io.github.bogdanvelicu.kelpie.util.client.MiningTrace}. */
@Mixin(MultiPlayerGameMode.class)
public interface MultiPlayerGameModeAccessor {
    @Accessor("destroyBlockPos")
    BlockPos kelpie$destroyBlockPos();
}
