package io.github.bogdanvelicu.kelpie.module;

import io.github.bogdanvelicu.kelpie.util.client.ChatUtil;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Central registry of modules; drives per-tick dispatch. */
public final class ModuleManager {
    /** Modules whose tick error was already written to the debug log (one line each, no spam). */
    private static final java.util.Set<Module> FAILED_ONCE = new java.util.HashSet<>();

    private static final List<Module> MODULES = new ArrayList<>();

    private ModuleManager() {
    }

    public static <M extends Module> M register(M module) {
        MODULES.add(module);
        return module;
    }

    public static List<Module> getModules() {
        return Collections.unmodifiableList(MODULES);
    }

    /** The registered module of the given class, or {@code null}. */
    public static <M extends Module> M get(Class<M> type) {
        for (Module module : MODULES) {
            if (type.isInstance(module)) {
                return type.cast(module);
            }
        }
        return null;
    }

    /** Another module than {@code asking} that has control of the player ({@link Module#hasControl}), or null. */
    public static Module inControl(Module asking) {
        return inControl(MODULES, asking);
    }

    static Module inControl(List<Module> modules, Module asking) {
        for (Module m : modules) {
            if (m != asking && m.isEnabled() && m.hasControl()) {
                return m;
            }
        }
        return null;
    }

    /** Invoked from the client-tick event; ticks every enabled module. */
    public static void tickAll() {
        for (Module module : MODULES) {
            if (module.isEnabled()) {
                try {
                    module.onTick();
                } catch (Exception e) {
                    fail(module, "tick", e);
                }
            }
        }
    }

    /**
     * Invoked from {@code ChatListener}; passes the line to every enabled module. The mod's own
     * {@code [Kelpie]} lines are skipped, so a module's message can't re-trigger itself or another module.
     */
    public static void dispatchChat(String text, Component raw, boolean overlay) {
        if (text.startsWith(ChatUtil.PLAIN_PREFIX)) {
            return;
        }
        for (Module module : MODULES) {
            if (module.isEnabled()) {
                try {
                    module.onChat(text, raw, overlay);
                } catch (Exception e) {
                    fail(module, "chat", e);
                }
            }
        }
    }

    /** One misbehaving module must not break the loop: log it, and note it once in the debug log. */
    private static void fail(Module module, String where, Exception e) {
        io.github.bogdanvelicu.kelpie.Kelpie.LOGGER.error("Module '{}' threw during {}", module.getName(), where, e);
        if (FAILED_ONCE.add(module)) {
            io.github.bogdanvelicu.kelpie.util.client.DebugLog.log(module.getName(), where + " error: " + e);
        }
    }
}
