package io.github.bogdanvelicu.kelpie.gametest.mixin;

import com.mojang.blaze3d.platform.FramerateLimitTracker;
import io.github.bogdanvelicu.kelpie.gametest.TestSpeed;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Tests only: no frame rate limit in a sped-up run. A game test ticks at most once a frame, and Minecraft draws 30
 * frames a second once nobody has touched mouse or keyboard for a minute, and 10 while the window is minimized; that
 * limit was the speed of every suite longer than a minute.
 */
@Mixin(FramerateLimitTracker.class)
public abstract class FramerateLimitTrackerMixin {
    @Inject(method = "getFramerateLimit", at = @At("RETURN"), cancellable = true)
    private void kelpieTest$unlimited(CallbackInfoReturnable<Integer> cir) {
        if (TestSpeed.spedUp()) {
            cir.setReturnValue(Options.UNLIMITED_FRAMERATE_CUTOFF);
        }
    }
}
