package io.github.bogdanvelicu.kelpie.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.bogdanvelicu.kelpie.util.render.CameraHooks;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Does not draw an entity the view override hides ({@link CameraHooks.Override#hides}): the one whose eyes the camera is
 * in. {@code isEntityVisible} has more parameters on 26.4 than on 26.2; the entity is the only one needed.
 * {@code require = 0}: this is only looks, so if another mod replaces the method the client still starts.
 */
@Mixin(LevelExtractor.class)
public abstract class LevelExtractorMixin {
    @ModifyReturnValue(method = "isEntityVisible", at = @At("RETURN"), require = 0)
    private boolean kelpie$hide(boolean visible, @Local(argsOnly = true) Entity entity) {
        return visible && !CameraHooks.hidden(entity);
    }
}
