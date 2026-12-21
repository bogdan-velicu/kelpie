package io.github.bogdanvelicu.kelpie.mixin;

import io.github.bogdanvelicu.kelpie.util.event.ServerTeleports;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Reports server teleports of the local player to {@link ServerTeleports}. The handler bounces itself to the
 * client thread first ({@code PacketUtils.ensureRunningOnSameThread} throws on the network thread), so TAIL
 * runs once, on the client thread, with the new position applied. Same signature on 26.2 and 26.4.
 */
@Mixin(ClientPacketListener.class)
public abstract class ServerTeleportMixin {
    @Inject(method = "handleMovePlayer", at = @At("TAIL"))
    private void kelpie$onServerTeleport(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            ServerTeleports.fire(mc.player.position());
            io.github.bogdanvelicu.kelpie.util.client.WaypointRun.onServerMove(mc.player);
        }
    }
}
