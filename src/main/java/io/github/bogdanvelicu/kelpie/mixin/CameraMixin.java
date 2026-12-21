package io.github.bogdanvelicu.kelpie.mixin;

import io.github.bogdanvelicu.kelpie.util.render.CameraHooks;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.world.phys.Vec3;

/**
 * Supplies the camera yaw/pitch from {@link CameraHooks} while a view override is active, by replacing
 * the two entity view-rotation reads in {@code Camera.alignWithEntity} (both the minecart and normal
 * branches). Everything after them — third-person offset, wall clipping — is vanilla.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Inject(method = "alignWithEntity", at = @At("HEAD"))
    private void kelpie$beforeFrame(float partialTicks, CallbackInfo ci) {
        CameraHooks.Override o = CameraHooks.active();
        if (o != null) {
            o.beforeFrame();
        }
    }

    @Redirect(method = "alignWithEntity",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewYRot(F)F"))
    private float kelpie$yaw(Entity entity, float partialTicks) {
        CameraHooks.Override o = CameraHooks.active();
        return o != null ? o.yaw() : entity.getViewYRot(partialTicks);
    }

    @Redirect(method = "alignWithEntity",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewXRot(F)F"))
    private float kelpie$pitch(Entity entity, float partialTicks) {
        CameraHooks.Override o = CameraHooks.active();
        return o != null ? o.pitch() : entity.getViewXRot(partialTicks);
    }

    @Shadow
    private boolean detached;

    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    /**
     * Free-camera position (used by Free Cam): when the active override supplies a position, the camera is
     * moved there after vanilla's alignment, faces the override's yaw/pitch (no third-person offset or
     * mirroring), and is marked detached so the local player model renders.
     */
    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void kelpie$position(float partialTicks, CallbackInfo ci) {
        CameraHooks.Override o = CameraHooks.active();
        Vec3 pos = o != null ? o.position(partialTicks) : null;
        if (pos != null) {
            this.detached = true;
            setRotation(o.yaw(), o.pitch());
            setPosition(pos);
        }
    }

    /**
     * World FOV from the active override ({@link CameraHooks.Override#fov}); vanilla's value is passed in.
     * {@code require = 0}: if another mod (Iris/zoom mods) replaces {@code calculateFov}, only the custom FOV
     * is lost instead of the client failing to start.
     */
    @Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true, require = 0)
    private void kelpie$fov(float partialTicks, CallbackInfoReturnable<Float> cir) {
        CameraHooks.Override o = CameraHooks.active();
        if (o != null) {
            cir.setReturnValue(o.fov(cir.getReturnValueF()));
        }
    }
}
