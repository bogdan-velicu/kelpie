package io.github.bogdanvelicu.kelpie.gametest.mixin;

import io.github.bogdanvelicu.kelpie.gametest.TestSpeed;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Tests only: the client ticks {@link TestSpeed#factor} times faster. Vanilla never lets the client tick faster than
 * 20 a second (it takes the slower of that and the server's rate), so the target is divided here.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftTickSpeedMixin {
    @Inject(method = "getTickTargetMillis", at = @At("RETURN"), cancellable = true)
    private void kelpieTest$faster(float defaultMs, CallbackInfoReturnable<Float> cir) {
        if (TestSpeed.factor > 1) {
            cir.setReturnValue(cir.getReturnValue() / TestSpeed.factor);
        }
    }
}
