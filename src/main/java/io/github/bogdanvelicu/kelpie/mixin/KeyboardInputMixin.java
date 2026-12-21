package io.github.bogdanvelicu.kelpie.mixin;

import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.render.CameraHooks;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Zeroes the local player's movement input after {@code KeyboardInput.tick} while a {@link CameraHooks}
 * override blocks movement (Free Cam flies the camera with WASD instead). The key mappings themselves keep
 * their pressed state, so the override can still read them. Identical on 26.2 and 26.4.
 */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin extends ClientInput {
    @Inject(method = "tick", at = @At("TAIL"))
    private void kelpie$blockMovement(CallbackInfo ci) {
        if (CameraHooks.movementBlocked()) {
            // The player's own keys fly the camera; keys a macro holds still move the player, so a macro keeps
            // walking (and sneaking) while it is watched from the free camera.
            boolean f = InputManager.heldByModule(InputKey.FORWARD), b = InputManager.heldByModule(InputKey.BACK);
            boolean l = InputManager.heldByModule(InputKey.LEFT), r = InputManager.heldByModule(InputKey.RIGHT);
            this.keyPresses = new Input(f, b, l, r, InputManager.heldByModule(InputKey.JUMP),
                    InputManager.heldByModule(InputKey.SNEAK), InputManager.heldByModule(InputKey.SPRINT));
            float x = (l == r ? 0 : l ? 1 : -1), z = (f == b ? 0 : f ? 1 : -1);
            this.moveVector = x == 0 && z == 0 ? Vec2.ZERO : new Vec2(x, z).normalized();
        }
    }
}
