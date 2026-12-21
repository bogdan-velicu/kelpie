package io.github.bogdanvelicu.kelpie.mixin;

import io.github.bogdanvelicu.kelpie.util.input.UseItemEvents;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fires {@link UseItemEvents} on every right click ({@code startUseItem}, same name on 26.2 and 26.4). */
@Mixin(Minecraft.class)
public abstract class MinecraftUseItemMixin {
    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void kelpie$onUseItem(CallbackInfo ci) {
        if (UseItemEvents.fire()) {
            ci.cancel();
        }
    }
}
