package io.github.bogdanvelicu.kelpie.module;

import io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionsMacro;
import io.github.bogdanvelicu.kelpie.modules.mining.commissions.DwarvenCommissionsMacro;
import io.github.bogdanvelicu.kelpie.modules.solvers.AutoChronomatron;
import io.github.bogdanvelicu.kelpie.modules.solvers.AutoExperiments;
import io.github.bogdanvelicu.kelpie.modules.solvers.AutoSuperpairs;
import io.github.bogdanvelicu.kelpie.modules.solvers.AutoUltrasequencer;

import java.util.Map;

/**
 * Families of modules the GUI folds under one parent row (open it to see the rest). Each pair here is tied in the code:
 * the parent starts the children, shares their settings, or only exists to group them. A child sits in its parent's
 * category, so it folds in every style; while searching every match is listed on its own.
 */
public final class ModuleGroups {
    /** child -> parent. */
    private static final Map<Class<? extends Module>, Class<? extends Module>> PARENT = Map.ofEntries(
            // starts it, and holds the settings every commission macro uses
            e(DwarvenCommissionsMacro.class, CommissionsMacro.class),
            // runs the three add-on solvers through the experimentation table
            e(AutoChronomatron.class, AutoExperiments.class),
            e(AutoSuperpairs.class, AutoExperiments.class),
            e(AutoUltrasequencer.class, AutoExperiments.class));

    private static Map.Entry<Class<? extends Module>, Class<? extends Module>> e(Class<? extends Module> child,
                                                                              Class<? extends Module> parent) {
        return Map.entry(child, parent);
    }

    private ModuleGroups() {
    }

    /** The module {@code m} folds under in the GUI, or null. */
    public static Module parentOf(Module m) {
        Class<? extends Module> p = PARENT.get(m.getClass());
        if (p == null) {
            return null;
        }
        Module parent = ModuleManager.get(p);
        return parent != null && parent.getCategory() == m.getCategory() ? parent : null;
    }
}
