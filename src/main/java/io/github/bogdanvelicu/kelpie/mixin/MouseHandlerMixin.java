package io.github.bogdanvelicu.kelpie.mixin;

import io.github.bogdanvelicu.kelpie.util.render.CameraHooks;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Routes mouse look and scroll to {@link CameraHooks} while a view override is active. */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Redirect(method = "turnPlayer",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void kelpie$turn(LocalPlayer player, double dx, double dy) {
        CameraHooks.Override o = CameraHooks.active();
        if (o != null) {
            o.turn(dx, dy);
        } else {
            player.turn(dx, dy);
        }
    }

    @Inject(method = "onScroll", cancellable = true,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/ScrollWheelHandler;onMouseScroll(DD)Lorg/joml/Vector2i;"))
    private void kelpie$scroll(long handle, double xoffset, double yoffset, CallbackInfo ci) {
        CameraHooks.Override o = CameraHooks.active();
        if (o != null && yoffset != 0 && o.scroll(yoffset)) {
            ci.cancel();
        }
    }
}
