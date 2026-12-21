package io.github.bogdanvelicu.kelpie.mixin;

import io.github.bogdanvelicu.kelpie.util.render.CameraHooks;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While the camera is away from the player's eyes ({@link CameraHooks#awayFromPlayer}), leaves out what vanilla draws as
 * seen through them: the hand, and the shaking of the view when the player walks or is hurt. The methods have the same
 * names on 26.2 and 26.4. {@code require = 0}: this is only looks, so if another mod replaces one of them the client
 * still starts.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Inject(method = {"renderItemInHand", "bobView", "bobHurt"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void kelpie$notThroughPlayersEyes(CallbackInfo ci) {
        if (CameraHooks.awayFromPlayer()) {
            ci.cancel();
        }
    }
}
