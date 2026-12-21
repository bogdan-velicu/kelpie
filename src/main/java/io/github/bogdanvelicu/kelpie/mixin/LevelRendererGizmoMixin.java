package io.github.bogdanvelicu.kelpie.mixin;

import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hands {@link Render3D}'s shapes to the world render in every frame, just before it collects the frame's gizmos. Driven
 * from the HUD they were missing from most frames when the HUD is drawn less often than the world (HUD caching mods), and
 * from all of them with the HUD hidden. Same method on 26.2 and 26.4.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererGizmoMixin {
    @Inject(method = "finalizeGizmoCollection", at = @At("HEAD"))
    private void kelpie$submitShapes(CallbackInfo ci) {
        Render3D.submitFrame();
    }
}
