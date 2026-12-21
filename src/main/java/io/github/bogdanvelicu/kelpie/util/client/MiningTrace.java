package io.github.bogdanvelicu.kelpie.util.client;

import io.github.bogdanvelicu.kelpie.mixin.MultiPlayerGameModeAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Block-breaking traffic for bug reports, macro or by hand: what the client tells the server (start, abort, stop
 * breaking, arm swings, sneak, slot) and what the server answers (crack stages, block changes, acks, mining
 * attributes and effects, held-item updates), plus the game's own breaking state each tick. Only while attack is held
 * or the game is breaking a block, and for a moment after, so ordinary play stays out of the report.
 */
public final class MiningTrace {
    private static final String SRC = "mining-net";
    /** Keep tracing this long after the last attack (ms): the server's answers arrive late. */
    private static final long LINGER_MS = 2_000;
    private static long activeUntil;
    private static int swings;
    /** The last breaking actions sent, as "tick ACTION x, y, z", newest last (tests read it). */
    private static final java.util.ArrayDeque<String> RECENT = new java.util.ArrayDeque<>();
    /** When the game last told the server it starts breaking each block ({@link Clock} ms). */
    private static final java.util.Map<BlockPos, Long> STARTED = new java.util.HashMap<>();
    private static long swingsSince;

    private MiningTrace() {
    }

    private static boolean active() {
        return Clock.now() < activeUntil;
    }

    /** End of each client tick: refreshes the window and notes the game's breaking state when it changes. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null) {
            return;
        }
        boolean destroying = mc.gameMode.isDestroying();
        if (mc.options.keyAttack.isDown() || destroying) {
            activeUntil = Clock.now() + LINGER_MS;
        }
        if (!active()) {
            return;
        }
        flushSwings(false);
        MultiPlayerGameModeAccessor gm = (MultiPlayerGameModeAccessor) mc.gameMode;
        String hit = "nothing";
        if (mc.hitResult instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK) {
            hit = b.getBlockPos().toShortString() + " " + b.getDirection().getName();
        }
        String state = (destroying
                ? "breaking " + gm.kelpie$destroyBlockPos().toShortString() + " stage " + mc.gameMode.getDestroyStage()
                : "not breaking")
                + " | crosshair " + hit + " | attack " + (mc.options.keyAttack.isDown() ? "down" : "up")
                + (p.isShiftKeyDown() ? " | sneaking" : "");
        ActionRecorder.changed(SRC, "client", state);
    }

    /** Every packet the client sends ({@code ClientCommonPacketListenerImpl.send}). */
    public static void onSend(Packet<?> packet) {
        if (packet instanceof ServerboundPlayerActionPacket a) {
            switch (a.getAction()) {
                case START_DESTROY_BLOCK, ABORT_DESTROY_BLOCK, STOP_DESTROY_BLOCK -> {
                    activeUntil = Clock.now() + LINGER_MS;
                    flushSwings(true);
                    if (a.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK) {
                        synchronized (STARTED) {
                            if (STARTED.size() > 64) {
                                STARTED.clear();
                            }
                            STARTED.put(a.getPos().immutable(), Clock.now());
                        }
                    }
                    synchronized (RECENT) {
                        RECENT.addLast(ActionRecorder.currentTick() + " " + a.getAction() + " " + a.getPos().toShortString());
                        while (RECENT.size() > 32) {
                            RECENT.removeFirst();
                        }
                    }
                    ActionRecorder.event(SRC, "-> " + a.getAction() + " " + a.getPos().toShortString() + " "
                            + a.getDirection().getName() + " seq " + a.getSequence());
                }
                default -> {
                }
            }
            return;
        }
        if (!active()) {
            return;
        }
        //? if <26.4 {
        /*if (packet instanceof net.minecraft.network.protocol.game.ServerboundSwingPacket) {
            if (swings++ == 0) {
                swingsSince = Clock.now();
            }
            return;
        }
        *///?}
        if (packet instanceof ServerboundPlayerInputPacket in) {
            ActionRecorder.changed(SRC, "sent sneak", in.input().shift());
        } else if (packet instanceof ServerboundSetCarriedItemPacket s) {
            ActionRecorder.event(SRC, "-> held slot " + s.getSlot());
        }
    }

    /** Whether the game told the server it starts breaking {@code pos} at or after {@code since} ({@link Clock} ms). */
    public static boolean startedSince(BlockPos pos, long since) {
        synchronized (STARTED) {
            Long t = STARTED.get(pos);
            return t != null && t >= since;
        }
    }

    /** The last breaking actions sent ("tick ACTION x, y, z"), oldest first. */
    public static java.util.List<String> recentActions() {
        synchronized (RECENT) {
            return new java.util.ArrayList<>(RECENT);
        }
    }

    /** Swings are summarised (one per tick while breaking): on the next breaking action, or once a second. */
    private static void flushSwings(boolean now) {
        if (swings > 0 && (now || Clock.now() - swingsSince >= 1_000)) {
            ActionRecorder.event(SRC, "-> " + swings + " arm swings in " + (Clock.now() - swingsSince) + " ms");
            swings = 0;
        }
    }

    /** Every packet the client handles, on the client thread ({@code ClientPacketListener} handlers). */
    public static void onReceive(Packet<?> packet) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || !active()) {
            return;
        }
        if (packet instanceof ClientboundBlockDestructionPacket d) {
            ActionRecorder.event(SRC, "<- crack " + d.getPos().toShortString() + " stage " + d.getProgress()
                    + (d.getId() == p.getId() ? " (breaker: me)" : " (breaker id " + d.getId() + ")"));
        } else if (packet instanceof ClientboundBlockUpdatePacket u) {
            BlockPos pos = u.getPos();
            if (pos.distToCenterSqr(p.position()) < 64) {
                String was = mc.level == null ? "?" : name(mc.level.getBlockState(pos));
                ActionRecorder.event(SRC, "<- block " + pos.toShortString() + " " + was + " -> " + name(u.getBlockState()));
            }
        } else if (packet instanceof ClientboundBlockChangedAckPacket ack) {
            ActionRecorder.event(SRC, "<- ack seq " + ack.sequence());
        } else if (packet instanceof ClientboundUpdateAttributesPacket at && at.getEntityId() == p.getId()) {
            for (var s : at.getValues()) {
                String id = s.attribute().getRegisteredName();
                if (id.contains("break") || id.contains("mining") || id.contains("speed") && id.contains("block")) {
                    ActionRecorder.changed(SRC, id, s.base() + " " + s.modifiers().size() + " modifiers");
                }
            }
        } else if (packet instanceof ClientboundUpdateMobEffectPacket e && e.getEntityId() == p.getId()) {
            ActionRecorder.event(SRC, "<- effect " + e.getEffect().getRegisteredName() + " " + (e.getEffectAmplifier() + 1)
                    + " for " + e.getEffectDurationTicks() + " ticks");
        } else if (packet instanceof ClientboundContainerSetSlotPacket s && s.getContainerId() == 0
                && s.getSlot() == 36 + p.getInventory().getSelectedSlot()) {
            ActionRecorder.event(SRC, "<- held item updated: " + s.getItem().getHoverName().getString());
        }
    }

    private static String name(net.minecraft.world.level.block.state.BlockState s) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
    }
}
