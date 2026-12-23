package io.github.bogdanvelicu.kelpie;

import io.github.bogdanvelicu.kelpie.config.ConfigManager;
import io.github.bogdanvelicu.kelpie.config.KeybindManager;
import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.module.ModuleRegistry;
import io.github.bogdanvelicu.kelpie.util.client.NetworkStats;
import io.github.bogdanvelicu.kelpie.util.client.Scheduler;
import io.github.bogdanvelicu.kelpie.util.client.ServerTickUtil;
import io.github.bogdanvelicu.kelpie.util.event.ChatListener;
import io.github.bogdanvelicu.kelpie.util.hud.HudManager;
import io.github.bogdanvelicu.kelpie.util.input.Actuation;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Kelpie implements ClientModInitializer {
    public static final String MOD_ID = "kelpie";
    public static final Logger LOGGER = LoggerFactory.getLogger("Kelpie");
    /** The mod's folder in the game directory: config, themes, logs, bug reports, runs. */
    public static final Path DIR = FabricLoader.getInstance().getGameDir().resolve("Kelpie");
    /** Root of the mod's client commands; every module adds its subcommand under this one literal. */
    public static final String COMMAND = "kelpie";

    @Override
    public void onInitializeClient() {
        // Framework services the modules build on: incoming-chat dispatch must be
        // wired before modules register their listeners.
        ChatListener.init();
        // Mana from the actionbar (teleport travel checks it).
        io.github.bogdanvelicu.kelpie.util.hypixel.ManaTracker.init();
        io.github.bogdanvelicu.kelpie.util.hypixel.ManaModel.init();
        io.github.bogdanvelicu.kelpie.util.hypixel.MiningEvents.init();
        io.github.bogdanvelicu.kelpie.util.hypixel.TreasureChests.init();
        // Connection health (packet timestamps, server TPS) starts fresh on every join.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            NetworkStats.reset();
            io.github.bogdanvelicu.kelpie.util.client.PingMeter.reset();
        });

        // Chat for enabled modules (Module#onChat), after the util trackers above so they see each line first.
        ChatListener.register(ModuleManager::dispatchChat);

        // Register every module (see ModuleRegistry).
        ModuleRegistry.registerAll();

        // Register HUD components for any module that draws on-screen.
        HudManager.registerAll(ModuleManager.getModules());

        // Register a toggle keybinding (unbound by default) for each module.
        KeybindManager.init(ModuleManager.getModules());

        // Load saved enabled-state / settings, then auto-save on any later change.
        ConfigManager.init();

        // Actuation framework (input/rotation/path/world): start-of-tick input before vanilla reads it.
        Actuation.init();
        io.github.bogdanvelicu.kelpie.util.client.ActionRecorder.init();
        io.github.bogdanvelicu.kelpie.util.client.WaypointRun.init();
        io.github.bogdanvelicu.kelpie.util.record.Recorder.init();
        io.github.bogdanvelicu.kelpie.util.record.GainWatcher.init();
        io.github.bogdanvelicu.kelpie.util.client.AutoJoin.init();
        io.github.bogdanvelicu.kelpie.util.hypixel.ZoneMap.init();
        io.github.bogdanvelicu.kelpie.util.hypixel.NpcWatch.init();

        // Drive per-tick dispatch + keybind polling from the Fabric client-tick event.
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            NetworkStats.onClientTick();
            ServerTickUtil.tick(); // advance the shared timer clock before modules read it
            Scheduler.tick();
            ModuleManager.tickAll();
            Actuation.endTick(); // rotation manager applies this tick's turn after modules requested it
            Render3D.snapshotTick(); // capture this tick's shapes; submitted in every frame by the world render
            KeybindManager.tick();
            io.github.bogdanvelicu.kelpie.util.client.ActionRecorder.tick();
            io.github.bogdanvelicu.kelpie.util.client.WaypointRun.tick();
            io.github.bogdanvelicu.kelpie.util.record.Recorder.tick();
            io.github.bogdanvelicu.kelpie.util.record.GainWatcher.tick();
            io.github.bogdanvelicu.kelpie.util.price.ItemPrices.tick();
        });

        // Which weapon the player fights with (macros take it up).
        io.github.bogdanvelicu.kelpie.modules.common.WeaponChoice.init();

        // Persist once more on a clean shutdown.
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> ConfigManager.save());

        // Development bridge (docs/DEV_BRIDGE.md): its classes ship only in builds made with -Pdevbridge, and it
        // starts only when the JVM has -Dkelpie.devbridge=true.
        loadDevBridge();

        LOGGER.info("Kelpie initialized with {} module(s).", ModuleManager.getModules().size());
    }

    /** Starts the Dev Bridge when this build contains it (built with -Pdevbridge); a release jar has no such class. */
    // The class name below is a string: keep it in step with package renames (and with build.gradle's gametest entry).
    static void loadDevBridge() {
        try {
            Class.forName("io.github.bogdanvelicu.kelpie.dev.bridge.DevBridge").getMethod("init").invoke(null);
        } catch (ClassNotFoundException e) {
            // release build: no bridge
        } catch (ReflectiveOperationException e) {
            LOGGER.error("Dev Bridge failed to start", e);
        }
    }
}
