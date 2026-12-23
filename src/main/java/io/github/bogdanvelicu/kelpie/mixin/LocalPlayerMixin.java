package io.github.bogdanvelicu.kelpie.mixin;

import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Draws the player's own view between two ticks while {@link RotationManager} turns it: vanilla shows the tick's rotation
 * as it is. The mouse still moves the view at once: it moves the old and the new rotation alike.
 * From 26.4 on, vanilla eases the pitch itself.
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {
    @Inject(method = "getViewYRot", at = @At("HEAD"), cancellable = true)
    private void kelpie$viewYaw(float partialTick, CallbackInfoReturnable<Float> cir) {
        if (RotationManager.isBusy()) {
            LocalPlayer self = (LocalPlayer) (Object) this;
            cir.setReturnValue(RotationManager.viewYaw(self.yRotO, self.getYRot(), partialTick));
        }
    }

    //? if <26.4 {
    /*@Inject(method = "getViewXRot", at = @At("HEAD"), cancellable = true)
    private void kelpie$viewPitch(float partialTick, CallbackInfoReturnable<Float> cir) {
        if (RotationManager.isBusy()) {
            LocalPlayer self = (LocalPlayer) (Object) this;
            cir.setReturnValue(RotationManager.viewPitch(self.xRotO, self.getXRot(), partialTick));
        }
    }*/
    //?}
}
