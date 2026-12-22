package io.github.bogdanvelicu.kelpie.module;

import io.github.bogdanvelicu.kelpie.modules.crimson.FactionDailies;
import io.github.bogdanvelicu.kelpie.modules.crimson.FactionQuests;
import io.github.bogdanvelicu.kelpie.modules.combat.MobFarm;
import io.github.bogdanvelicu.kelpie.modules.hud.DebugLogHud;
import io.github.bogdanvelicu.kelpie.modules.hud.PathfinderDebugHud;
import io.github.bogdanvelicu.kelpie.modules.hud.ProfitTracker;
import io.github.bogdanvelicu.kelpie.modules.hud.RotationDebugHud;
import io.github.bogdanvelicu.kelpie.modules.mining.ChestSolver;
import io.github.bogdanvelicu.kelpie.modules.mining.PassRenewal;
import io.github.bogdanvelicu.kelpie.modules.mining.MiningMacro;
import io.github.bogdanvelicu.kelpie.modules.mining.NucleusRoute;
import io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionsMacro;
import io.github.bogdanvelicu.kelpie.modules.mining.commissions.DwarvenCommissionsMacro;
import io.github.bogdanvelicu.kelpie.modules.qol.FreeCam;
import io.github.bogdanvelicu.kelpie.modules.qol.Freelook;
import io.github.bogdanvelicu.kelpie.modules.qol.NpcFinder;
import io.github.bogdanvelicu.kelpie.modules.solvers.AutoChronomatron;
import io.github.bogdanvelicu.kelpie.modules.solvers.AutoExperiments;
import io.github.bogdanvelicu.kelpie.modules.solvers.AutoSuperpairs;
import io.github.bogdanvelicu.kelpie.modules.solvers.AutoUltrasequencer;

/**
 * The single list of every module: add a {@code register(new YourModule())} line below, in alphabetical
 * order. Everything else (HUD, config persistence, keybinds, per-tick dispatch) is handled by the framework
 * once a module is registered here — see {@code docs/AUTHORING.md}.
 */
public final class ModuleRegistry {
    private ModuleRegistry() {
    }

    public static void registerAll() {
        register(new AutoChronomatron());
        register(new AutoExperiments());
        register(new AutoSuperpairs());
        register(new AutoUltrasequencer());
        register(new ChestSolver());
        register(new CommissionsMacro());
        register(new DebugLogHud());
        register(new DwarvenCommissionsMacro());
        register(new FreeCam());
        register(new Freelook());
        register(new MiningMacro());
        register(new FactionDailies());
        register(new FactionQuests());
        register(new MobFarm());
        register(new NpcFinder());
        register(new NucleusRoute());
        register(new PassRenewal());
        register(new PathfinderDebugHud());
        register(new ProfitTracker());
        register(new RotationDebugHud());
        // --- new modules go here (alphabetical) ---
    }

    private static void register(Module module) {
        ModuleManager.register(module);
    }
}
