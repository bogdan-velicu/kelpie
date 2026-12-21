package io.github.bogdanvelicu.kelpie.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.bogdanvelicu.kelpie.config.KeybindManager;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Physical key / mouse-button events ({@code KeyMapping.set(Key, boolean)} and {@code KeyMapping.click(Key)},
 * the static entries the keyboard and mouse handlers call; same on 26.2 and 26.4). {@link InputManager} learns
 * whether a key is physically held, and a press that completes a Kelpie combo bind is cancelled so vanilla
 * mappings on that key don't act on it ({@link KeybindManager#claimPress}).
 */
@Mixin(KeyMapping.class)
public abstract class KeyMappingSetMixin {
    @Inject(method = "set(Lcom/mojang/blaze3d/platform/InputConstants$Key;Z)V", at = @At("HEAD"), cancellable = true)
    private static void kelpie$onPhysical(InputConstants.Key key, boolean down, CallbackInfo ci) {
        InputManager.onPhysicalKey(key, down);
        if (down && KeybindManager.claimPress(key, false)) {
            ci.cancel();
        }
    }

    @Inject(method = "click(Lcom/mojang/blaze3d/platform/InputConstants$Key;)V", at = @At("HEAD"), cancellable = true)
    private static void kelpie$onClick(InputConstants.Key key, CallbackInfo ci) {
        if (KeybindManager.claimPress(key, true)) {
            ci.cancel();
        }
    }
}
