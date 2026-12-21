package io.github.bogdanvelicu.kelpie.mixin;

import io.github.bogdanvelicu.kelpie.util.world.BreakProgress;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Feeds every crack the client draws (its own breaking and the server's packets) to {@link BreakProgress}. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @Inject(method = "destroyBlockProgress", at = @At("HEAD"))
    private void kelpie$onCrack(int breakerId, BlockPos pos, int progress, CallbackInfo ci) {
        BreakProgress.on(breakerId, pos, progress);
    }
}
