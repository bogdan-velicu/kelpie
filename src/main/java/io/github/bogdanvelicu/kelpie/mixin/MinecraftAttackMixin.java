package io.github.bogdanvelicu.kelpie.mixin;

import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * A held attack counts only with the mouse grabbed ({@code continueAttack(keyAttack.isDown() && isMouseGrabbed())},
 * same on 26.2 and 26.4). A menu closed while the game window is in the background leaves it ungrabbed, so a module
 * holding attack never started breaking and every click was aborted in its own tick (Titanium).
 * Attack held by a module counts whatever the mouse; a physical hold still needs the grab, as in vanilla.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftAttackMixin {
    @Redirect(method = "handleKeybinds",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/MouseHandler;isMouseGrabbed()Z"))
    private boolean kelpie$attackWithoutGrab(MouseHandler mouse) {
        return mouse.isMouseGrabbed() || InputManager.heldByModule(InputKey.ATTACK);
    }
}
