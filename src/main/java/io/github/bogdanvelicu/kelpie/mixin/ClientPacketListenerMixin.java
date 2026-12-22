package io.github.bogdanvelicu.kelpie.mixin;

import io.github.bogdanvelicu.kelpie.util.client.NetworkStats;
import io.github.bogdanvelicu.kelpie.util.event.TitleListener;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Feeds world-time updates to {@link NetworkStats}, particle packets to
 * {@link io.github.bogdanvelicu.kelpie.util.event.ParticleListener}, and titles to
 * {@link TitleListener}, and block-breaking packets to {@link io.github.bogdanvelicu.kelpie.util.client.MiningTrace}.
 * Both handlers first bounce themselves from the network thread to the client thread (via
 * {@code PacketUtils.ensureRunningOnSameThread}, which throws on the network thread): TAIL runs
 * exactly once, on the client thread, and the HEAD particle hook skips the network-thread pass.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    // Tab list and scoreboard: the cached tab lines / sidebar (and the area and sub-area read from them) are rebuilt
    // on the next read. TAIL only runs on the client thread: each handler first re-queues itself from the network
    // thread by throwing.
    @Inject(method = "handlePlayerInfoUpdate", at = @At("TAIL"))
    private void kelpie$tabUpdated(net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket packet, CallbackInfo ci) {
        io.github.bogdanvelicu.kelpie.util.hypixel.PlayerListUtil.invalidate();
        io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil.tabReceived(packet.entries().stream()
                .filter(e -> e.displayName() != null).map(e -> e.displayName().getString()).toList());
    }

    @Inject(method = "handlePlayerInfoRemove", at = @At("TAIL"))
    private void kelpie$tabRemoved(net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket packet, CallbackInfo ci) {
        io.github.bogdanvelicu.kelpie.util.hypixel.PlayerListUtil.invalidate();
    }

    @Inject(method = "handleSetScore", at = @At("TAIL"))
    private void kelpie$scoreSet(net.minecraft.network.protocol.game.ClientboundSetScorePacket packet, CallbackInfo ci) {
        io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil.sidebarChanged();
    }

    @Inject(method = "handleResetScore", at = @At("TAIL"))
    private void kelpie$scoreReset(net.minecraft.network.protocol.game.ClientboundResetScorePacket packet, CallbackInfo ci) {
        io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil.sidebarChanged();
    }

    @Inject(method = "handleAddObjective", at = @At("TAIL"))
    private void kelpie$objective(net.minecraft.network.protocol.game.ClientboundSetObjectivePacket packet, CallbackInfo ci) {
        io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil.sidebarChanged();
        io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil.titleReceived();
    }

    @Inject(method = "handleSetDisplayObjective", at = @At("TAIL"))
    private void kelpie$displayObjective(net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket packet, CallbackInfo ci) {
        io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil.sidebarChanged();
    }

    @Inject(method = "handleSetPlayerTeamPacket", at = @At("TAIL"))
    private void kelpie$team(net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket packet, CallbackInfo ci) {
        // Sidebar lines are team prefix + suffix; tab order also sorts by team.
        io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil.sidebarChanged();
        io.github.bogdanvelicu.kelpie.util.hypixel.PlayerListUtil.invalidate();
    }

    @Inject(method = "handleForgetLevelChunk", at = @At("TAIL"))
    private void kelpie$chunkTakenBack(net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket packet, CallbackInfo ci) {
        io.github.bogdanvelicu.kelpie.util.world.SentChunks.takenBack(packet.pos().x(), packet.pos().z());
    }

    @Inject(method = "handlePongResponse", at = @At("TAIL"))
    private void kelpie$onPong(net.minecraft.network.protocol.ping.ClientboundPongResponsePacket packet, CallbackInfo ci) {
        io.github.bogdanvelicu.kelpie.util.client.PingMeter.answered(packet.time());
    }

    @Inject(method = "handleSetTime", at = @At("TAIL"))
    private void kelpie$onSetTime(ClientboundSetTimePacket packet, CallbackInfo ci) {
        NetworkStats.onTimeUpdate(packet.gameTime());
    }

    @Inject(method = "handleParticleEvent", at = @At("HEAD"))
    private void kelpie$onParticles(ClientboundLevelParticlesPacket packet, CallbackInfo ci) {
        if (!Minecraft.getInstance().packetProcessor().isSameThread()) {
            return; // network-thread pass; the handler re-runs on the client thread
        }
        //? if >=26.4 {
        io.github.bogdanvelicu.kelpie.util.event.ParticleListener.fire(packet.particle().getType(), packet.x(), packet.y(), packet.z(),
                packet.count());
        //?} else {
        /*io.github.bogdanvelicu.kelpie.util.event.ParticleListener.fire(packet.getParticle().getType(), packet.getX(), packet.getY(),
                packet.getZ(), packet.getCount());
        *///?}
    }

    @Inject(method = "handleSoundEvent", at = @At("HEAD"))
    private void kelpie$onSound(net.minecraft.network.protocol.game.ClientboundSoundPacket packet, CallbackInfo ci) {
        if (Minecraft.getInstance().packetProcessor().isSameThread()) {
            io.github.bogdanvelicu.kelpie.util.event.SoundListener.fire(packet.getSound().value().location().getPath(),
                    packet.getX(), packet.getY(), packet.getZ(), packet.getVolume(), packet.getPitch());
        }
    }

    /** Mining packets for {@link io.github.bogdanvelicu.kelpie.util.client.MiningTrace}, once, on the client thread, before applied. */
    private static void kelpie$trace(net.minecraft.network.protocol.Packet<?> packet) {
        if (Minecraft.getInstance().packetProcessor().isSameThread()) {
            io.github.bogdanvelicu.kelpie.util.client.MiningTrace.onReceive(packet);
        }
    }

    @Inject(method = "handleBlockDestruction", at = @At("HEAD"))
    private void kelpie$traceBlockDestruction(net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket packet, CallbackInfo ci) {
        kelpie$trace(packet);
    }

    @Inject(method = "handleBlockUpdate", at = @At("HEAD"))
    private void kelpie$traceBlockUpdate(net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        kelpie$trace(packet);
    }

    @Inject(method = "handleBlockChangedAck", at = @At("HEAD"))
    private void kelpie$traceBlockChangedAck(net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket packet, CallbackInfo ci) {
        kelpie$trace(packet);
    }

    @Inject(method = "handleUpdateAttributes", at = @At("HEAD"))
    private void kelpie$traceUpdateAttributes(net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket packet, CallbackInfo ci) {
        kelpie$trace(packet);
    }

    @Inject(method = "handleUpdateMobEffect", at = @At("HEAD"))
    private void kelpie$traceUpdateMobEffect(net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket packet, CallbackInfo ci) {
        kelpie$trace(packet);
    }

    @Inject(method = "handleContainerSetSlot", at = @At("HEAD"))
    private void kelpie$traceContainerSetSlot(net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket packet, CallbackInfo ci) {
        kelpie$trace(packet);
    }

    @Inject(method = "setTitleText", at = @At("TAIL"))
    private void kelpie$onTitle(ClientboundSetTitleTextPacket packet, CallbackInfo ci) {
        TitleListener.fire(packet.text(), false);
    }

    @Inject(method = "setSubtitleText", at = @At("TAIL"))
    private void kelpie$onSubtitle(ClientboundSetSubtitleTextPacket packet, CallbackInfo ci) {
        TitleListener.fire(packet.text(), true);
    }
}
