package io.github.bogdanvelicu.kelpie.module;

import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.ModeSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.setting.Setting;
import io.github.bogdanvelicu.kelpie.setting.StringListSetting;
import io.github.bogdanvelicu.kelpie.setting.StringSetting;
import io.github.bogdanvelicu.kelpie.util.client.ChatUtil;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Base class for every feature: a named, categorized, toggleable unit that owns settings and receives client ticks while enabled. */
public abstract class Module {
    private final String name;
    private final Category category;
    private final String description;
    private final List<Setting<?>> settings = new ArrayList<>();
    private boolean enabled;

    /**
     * Invoked after this module's enabled state changes so the config can persist it. Set once at
     * startup by {@link io.github.bogdanvelicu.kelpie.config.ConfigManager}; null (no-op) before that.
     * (Keybinds are owned by Minecraft's KeyMapping system, not stored here.)
     */
    public static Runnable onChanged;

    protected Module(String name, Category category, String description) {
        this.name = name;
        this.category = category;
        this.description = description;
    }

    /** Registers a setting and returns it, for field-assignment at construction. */
    protected <S extends Setting<?>> S addSetting(S setting) {
        settings.add(setting);
        return setting;
    }

    /** An on/off setting. Settings show in the GUI in declaration order. */
    /** Adds a setting that other modules have too ({@code SharedSettings}). */
    protected <S extends Setting<?>> S shared(S setting) {
        return addSetting(setting);
    }

    protected BooleanSetting bool(String name, String description, boolean defaultValue) {
        return addSetting(new BooleanSetting(name, description, defaultValue));
    }

    /** A slider from {@code min} to {@code max} in steps of {@code step}. */
    protected NumberSetting number(String name, String description, double defaultValue,
                                   double min, double max, double step) {
        return addSetting(new NumberSetting(name, description, defaultValue, min, max, step));
    }

    /** A choice between {@code options}; {@code defaultIndex} picks the default. */
    protected ModeSetting mode(String name, String description, String[] options, int defaultIndex) {
        return addSetting(new ModeSetting(name, description, options, defaultIndex));
    }

    /** One line of text, at most {@code maxLength} characters. */
    protected StringSetting text(String name, String description, String defaultValue, int maxLength) {
        return addSetting(new StringSetting(name, description, defaultValue, maxLength));
    }

    /** A list of strings (e.g. player names), empty by default. */
    protected StringListSetting strings(String name, String description) {
        return addSetting(new StringListSetting(name, description));
    }

    /** A list of strings with a default. */
    protected StringListSetting strings(String name, String description, List<String> defaultValue) {
        return addSetting(new StringListSetting(name, description, defaultValue));
    }

    /**
     * Whether this module is switched back on at launch when it was on at the last save. Macros are not: one
     * starting by itself on the next launch, before the player even chose where to be, is never wanted. Modules
     * named "... Macro" and those that override this are left off.
     */
    public boolean restoresOnLaunch() {
        return !name.endsWith("Macro");
    }

    /** Whether this module is on until the player switches it off: also in a config from before it existed. */
    public boolean startsOn() {
        return false;
    }

    /**
     * Whether this module is playing for the player right now: a running macro, also while it stands still, mines or
     * waits. Another module must not walk or turn the player then; {@code Actuation.othersInControl} asks for it.
     */
    public boolean hasControl() {
        return false;
    }

    public final void setEnabled(boolean enabled) {
        if (this.enabled == enabled) {
            return;
        }
        this.enabled = enabled;
        if (enabled) {
            onEnable();
        } else {
            try {
                onDisable();
            } finally {
                // Release contract: every key, sequence, rotation and path walk this module owns ends now.
                io.github.bogdanvelicu.kelpie.util.input.Actuation.onModuleDisabled(this);
                // ...and so does whatever it was trying (outcome records).
                io.github.bogdanvelicu.kelpie.util.feedback.Attempts.abandonOwnedBy(getName());
            }
        }
        fireChanged();
    }

    /**
     * Toggle by the player (from a keybind). Flips the enabled state and prints a client-side
     * confirmation so the player always sees whether a module is now on or off. Config loading uses
     * {@link #setEnabled(boolean)} directly, so startup never prints these.
     */
    public final void toggle() {
        setEnabled(!enabled);
        ChatUtil.sendPrefixed(name + (enabled ? " §aON" : " §cOFF"));
        io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("module", name + (enabled ? " enabled" : " disabled"));
    }

    public final boolean isEnabled() {
        return enabled;
    }

    private void fireChanged() {
        Runnable r = onChanged;
        if (r != null) {
            r.run();
        }
    }

    /** Called once when the module is switched on. */
    protected void onEnable() {
    }

    /** Called once when the module is switched off. */
    protected void onDisable() {
    }

    /** Called every client tick while the module is enabled. */
    public void onTick() {
    }

    /**
     * Called for every incoming chat and action-bar line while the module is enabled, on the client
     * thread. {@code text} is the §-stripped plain text (never null); {@code overlay} marks action-bar
     * text. The mod's own {@code [Kelpie]} lines are not passed. To observe chat while disabled, register
     * with {@code ChatListener} instead.
     */
    protected void onChat(String text, Component raw, boolean overlay) {
    }

    /**
     * The HUD component this module draws, or {@code null} if it has none. Registered once at
     * startup by {@link io.github.bogdanvelicu.kelpie.util.hud.HudManager}; it is drawn only while the module
     * is enabled, so implementations need not check {@link #isEnabled()} themselves.
     */
    public HudComponent hudComponent() {
        return null;
    }

    public String getName() {
        return name;
    }

    public Category getCategory() {
        return category;
    }

    public String getDescription() {
        return description;
    }

    public List<Setting<?>> getSettings() {
        return Collections.unmodifiableList(settings);
    }

    /** The module this one folds under in the GUI ({@link ModuleGroups}), or null. */
    public Module groupParent() {
        return ModuleGroups.parentOf(this);
    }

    /**
     * A module whose settings this one also uses (the commission macros share the Commissions Macro's travel and tool
     * settings), or null. The GUI shows them with this module's ({@link #displaySettings}); bug reports list them.
     */
    public Module sharedSettings() {
        return null;
    }

    /** The settings the GUI shows for this module: its own, then the {@link #sharedSettings} it has no own one for. */
    public List<Setting<?>> displaySettings() {
        Module shared = sharedSettings();
        if (shared == null || shared == this) {
            return getSettings();
        }
        List<Setting<?>> out = new ArrayList<>(settings);
        for (Setting<?> s : shared.getSettings()) {
            if (settings.stream().noneMatch(o -> o.getName().equals(s.getName()))) {
                out.add(s);
            }
        }
        return out;
    }

    /**
     * Turns a display name into an id: lowercase, every character outside {@code [a-z0-9]} replaced
     * by {@code _}. Used for keybind translation keys and HUD element ids, so the mapping must not change.
     */
    public static String slug(String name) {
        StringBuilder sb = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = Character.toLowerCase(name.charAt(i));
            sb.append((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') ? c : '_');
        }
        return sb.toString();
    }
}
