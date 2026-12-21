package io.github.bogdanvelicu.kelpie;

import io.github.bogdanvelicu.kelpie.config.ConfigManager;
import io.github.bogdanvelicu.kelpie.config.KeybindManager;
import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.module.ModuleRegistry;
import io.github.bogdanvelicu.kelpie.util.client.Scheduler;
import io.github.bogdanvelicu.kelpie.util.client.ServerTickUtil;
import io.github.bogdanvelicu.kelpie.util.hud.HudManager;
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
        // Register every module (see ModuleRegistry).
        ModuleRegistry.registerAll();

        // Register HUD components for any module that draws on-screen.
        HudManager.registerAll(ModuleManager.getModules());

        // Register a toggle keybinding (unbound by default) for each module.
        KeybindManager.init(ModuleManager.getModules());

        // Load saved enabled-state / settings, then auto-save on any later change.
        ConfigManager.init();

        // Drive per-tick dispatch + keybind polling from the Fabric client-tick event.
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            ServerTickUtil.tick(); // advance the shared timer clock before modules read it
            Scheduler.tick();
            ModuleManager.tickAll();
            KeybindManager.tick();
        });

        // Persist once more on a clean shutdown.
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> ConfigManager.save());

        LOGGER.info("Kelpie initialized with {} module(s).", ModuleManager.getModules().size());
    }
}
