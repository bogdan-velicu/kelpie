package io.github.bogdanvelicu.kelpie.util.input;

import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.world.BlockScanner;
import io.github.bogdanvelicu.kelpie.util.world.SentChunks;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * Lifecycle hub for the actuation framework ({@code util/input}, {@code util/rotation},
 * {@code util/path}, {@code util/world}). Owns the tick ordering and the cleanup contract so the
 * individual subsystems stay simple. Not for modules — they only see the effects:
 *
 * <ul>
 *   <li><b>Start of client tick</b> ({@link #startTick()}): world-change detection, path executors,
 *       then {@link InputManager#preTick()} (sequences, holds, clicks) — all before vanilla reads input.</li>
 *   <li><b>End of client tick</b> ({@link #endTick()}): after modules ticked, the rotation manager applies
 *       this tick's turn (vanilla interpolates it smoothly across the following frames).</li>
 *   <li><b>Module disabled</b> ({@link #onModuleDisabled}): every key, sequence, rotation request and
 *       path walk the module owns is released immediately.</li>
 *   <li><b>World change / disconnect</b>: everything is released and all caches dropped.</li>
 * </ul>
 */
public final class Actuation {
    private static ClientLevel lastLevel;

    private Actuation() {
    }

    /** Register the tick drivers and chunk events. Called once from the mod initializer. */
    public static void init() {
        Strikes.init();
        ClientTickEvents.START_CLIENT_TICK.register(client -> startTick());
        ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
            SentChunks.arrived(level, chunk.getPos().x(), chunk.getPos().z());
            BlockScanner.onChunkChanged(chunk.getPos().x(), chunk.getPos().z());
        });
        ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) ->
                BlockScanner.onChunkChanged(chunk.getPos().x(), chunk.getPos().z()));
    }

    /** Called from {@code ClientTickEvents.START_CLIENT_TICK}. */
    public static void startTick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != lastLevel) {
            onWorldChange(lastLevel == null ? "world loaded" : mc.level == null ? "left world" : "world changed");
            lastLevel = mc.level;
            Strikes.forget();
        }
        io.github.bogdanvelicu.kelpie.util.event.LocationListener.tick();
        PathExecutor.tickAll();
        InputManager.preTick();
    }

    /** Called from {@code ClientTickEvents.END_CLIENT_TICK}, after modules ticked. */
    public static void endTick() {
        if (held()) {
            RotationManager.reset(); // macros ask again every tick; none is carried out until the hold ends
        } else if (ScreenPolicy.paused()) {
            RotationManager.pause(); // nobody turns with their inventory open
        } else {
            RotationManager.tick();
        }
        BlockScanner.tick();
    }

    /** Called by {@link Module#setEnabled} when a module turns off. */
    public static void onModuleDisabled(Module module) {
        PathExecutor.cancelAll(module);
        InputManager.releaseAll(module);
        RotationManager.cancelAll(module);
        BlockScanner.closeAll(module);
    }

    /**
     * Whether something other than {@code asking} plays for the player: a macro, walking or not, or any other walk. A
     * module that only helps the player along must not start moving them then, and stops if it was.
     */
    public static boolean othersInControl(Module asking) {
        if (ModuleManager.inControl(asking) != null) {
            return true;
        }
        for (PathExecutor p : PathExecutor.active()) {
            if (p.owner() != asking && !p.isDone()) {
                return true;
            }
        }
        return false;
    }

    private static boolean held;
    private static boolean away;

    /** Pauses everything that plays for the player, as an open inventory does, and holds the view still. */
    public static void hold(boolean hold) {
        held = hold;
    }

    public static boolean held() {
        return held || away;
    }

    /** Somebody plays from another game (remote play): everything here is held until they hand back. */
    public static void away(boolean elsewhere) {
        away = elsewhere;
    }

    public static boolean away() {
        return away;
    }

    /** Switches off every module that has control of the player, except {@code asking}, and ends all walks, keys and turns. */
    public static void stopAll(Module asking, String reason) {
        for (Module m = ModuleManager.inControl(asking); m != null; m = ModuleManager.inControl(asking)) {
            m.setEnabled(false);
        }
        PathExecutor.resetAll(reason);
        InputManager.resetAll(reason);
        RotationManager.reset();
    }

    private static void onWorldChange(String reason) {
        PathExecutor.resetAll(reason);
        InputManager.resetAll(reason);
        RotationManager.reset();
        BlockScanner.reset();
        io.github.bogdanvelicu.kelpie.util.event.WorldListener.fire();
    }
}
