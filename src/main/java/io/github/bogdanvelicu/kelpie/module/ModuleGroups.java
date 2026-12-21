package io.github.bogdanvelicu.kelpie.module;


import java.util.Map;

/**
 * Families of modules the GUI folds under one parent row (open it to see the rest). Each pair here is tied in the code:
 * the parent starts the children, shares their settings, or only exists to group them. A child sits in its parent's
 * category, so it folds in every style; while searching every match is listed on its own.
 */
public final class ModuleGroups {
    /** child -> parent. */
    private static final Map<Class<? extends Module>, Class<? extends Module>> PARENT = Map.of();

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
