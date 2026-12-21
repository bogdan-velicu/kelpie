package io.github.bogdanvelicu.kelpie.mixin;

import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Macro clicks and held attack/use behind the screens macros run behind (the chat, the mod's own; see
 * {@code ScreenPolicy}). Vanilla handles keybinds only with no screen open, so {@link InputManager#tickBehindScreen}
 * does it at the same point of the tick (after the crosshair target is picked, before the GUI ticks), through
 * vanilla's own attack and use methods.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftBehindScreenMixin {
    @Shadow
    public int missTime;
    @Shadow
    private int rightClickDelay;
    @Shadow
    public LocalPlayer player;

    @Shadow
    private boolean startAttack() {
        throw new AssertionError();
    }

    @Shadow
    private void startUseItem() {
        throw new AssertionError();
    }

    @Shadow
    private void continueAttack(boolean down) {
        throw new AssertionError();
    }

    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;tick()V"))
    private void kelpie$actBehindScreen(CallbackInfo ci) {
        InputManager.tickBehindScreen(new InputManager.VanillaActions() {
            @Override
            public boolean startAttack() {
                // A screen sets the attack cooldown to 10000 every tick (no attack right after closing one); our
                // clicks behind it are not the player's, so it does not apply to them.
                missTime = 0;
                return MinecraftBehindScreenMixin.this.startAttack();
            }

            @Override
            public void startUseItem() {
                MinecraftBehindScreenMixin.this.startUseItem();
            }

            @Override
            public void continueAttack(boolean down) {
                if (down) {
                    missTime = 0;
                }
                MinecraftBehindScreenMixin.this.continueAttack(down);
            }

            @Override
            public boolean canUseAgain() {
                return rightClickDelay == 0 && player != null && !player.isUsingItem();
            }
        });
    }
}
