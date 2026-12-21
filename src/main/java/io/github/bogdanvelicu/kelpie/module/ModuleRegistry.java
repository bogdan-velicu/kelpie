package io.github.bogdanvelicu.kelpie.module;

import io.github.bogdanvelicu.kelpie.modules.hud.DebugLogHud;
import io.github.bogdanvelicu.kelpie.modules.hud.PathfinderDebugHud;
import io.github.bogdanvelicu.kelpie.modules.hud.RotationDebugHud;
import io.github.bogdanvelicu.kelpie.modules.mining.MiningMacro;
import io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionsMacro;
import io.github.bogdanvelicu.kelpie.modules.mining.commissions.DwarvenCommissionsMacro;

/**
 * The single list of every module: add a {@code register(new YourModule())} line below, in alphabetical
 * order. Everything else (HUD, config persistence, keybinds, per-tick dispatch) is handled by the framework
 * once a module is registered here — see {@code docs/AUTHORING.md}.
 */
public final class ModuleRegistry {
    private ModuleRegistry() {
    }

    public static void registerAll() {
        register(new CommissionsMacro());
        register(new DebugLogHud());
        register(new DwarvenCommissionsMacro());
        register(new MiningMacro());
        register(new PathfinderDebugHud());
        register(new RotationDebugHud());
        // --- new modules go here (alphabetical) ---
    }

    private static void register(Module module) {
        ModuleManager.register(module);
    }
}
