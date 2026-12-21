package io.github.bogdanvelicu.kelpie.mixin;

import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Opening a screen releases every key ({@code KeyMapping.releaseAll}) before the player moves that tick: behind the
 * screens macros run behind, the macro holds go back at once ({@link InputManager#onScreenChanged}).
 */
@Mixin(Gui.class)
public abstract class GuiSetScreenMixin {
    @Inject(method = "setScreen", at = @At("TAIL"))
    private void kelpie$afterSetScreen(Screen screen, CallbackInfo ci) {
        InputManager.onScreenChanged();
    }
}
