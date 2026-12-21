package io.github.bogdanvelicu.kelpie.mixin;

import io.github.bogdanvelicu.kelpie.util.world.BlockScanner;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Feeds client-side block changes (server block-update packets, section updates and local break/place
 * predictions all end in {@code LevelChunk.setBlockState}) to {@link BlockScanner} so its chunk-cached
 * results stay exact. Server-side chunks of the integrated server are ignored. Signature identical on
 * 26.2 and 26.4.
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkMixin {
    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void kelpie$blockChanged(BlockPos pos, BlockState state, int flags,
                                     CallbackInfoReturnable<BlockState> cir) {
        BlockState old = cir.getReturnValue();
        if (old == null || old == state) {
            return; // no change
        }
        Level level = ((LevelChunk) (Object) this).getLevel();
        if (level != null && level.isClientSide()) {
            BlockScanner.onBlockChanged(pos, old, state);
            io.github.bogdanvelicu.kelpie.util.hypixel.TreasureChests.onBlockChanged(pos, old, state);
        }
    }
}
