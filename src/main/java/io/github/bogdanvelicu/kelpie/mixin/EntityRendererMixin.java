package io.github.bogdanvelicu.kelpie.mixin;

import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies {@link Render3D#glow} colours: after vanilla filled the render state, an entity an ESP
 * module asked to glow gets that outline colour, so vanilla's entity-outline pass draws it (the
 * same pass the Glowing effect uses, visible through walls). Client-side only.
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void kelpie$espGlow(Entity entity, EntityRenderState state, float partialTicks, CallbackInfo ci) {
        Integer color = Render3D.glowColor(entity);
        if (color != null) {
            state.outlineColor = ARGB.opaque(color);
        }
    }
}
