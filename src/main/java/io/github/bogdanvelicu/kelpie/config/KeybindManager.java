package io.github.bogdanvelicu.kelpie.config;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.bogdanvelicu.kelpie.gui.ClickGuiScreen;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.util.client.ChatUtil;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Binds each module to a toggle key using vanilla {@link KeyMapping}s, so presses are ignored while a
 * screen/chat has input. Module keys are set in the ClickGUI and saved in the Kelpie config; only the menu's own key and
 * the few feature keys ({@link #extra}) are in the Controls screen. Every binding defaults to unbound.
 *
 * <p><b>Combos.</b> A module's bind can also require modifiers ({@link #CTRL} / {@link #SHIFT} / {@link #ALT},
 * either side), set from the ClickGUI and saved in the Kelpie config; the KeyMapping keeps the main key. On a
 * press the most specific bind wins: with Ctrl held, Ctrl+K beats a plain K, and a plain K still fires when no
 * Ctrl+K exists. A press that matches a combo belongs to it alone: vanilla and plain binds on that key don't
 * see it (Ctrl+Q toggles the module instead of dropping the stack).
 *
 * <p><b>Clashes.</b> Two Kelpie keys on the same key (and modifiers) fire together: a Mining Macro and a Free Cam
 * both on {@code `} start both modules. {@link #tick} warns once in chat for each new set of clashes, on
 * joining a world and after a rebind.
 */
public final class KeybindManager {
    /**
     * The value that means "unbound", read from the running build.
     *
     * <p>It differs between versions: {@code InputConstants.UNKNOWN} is {@code KEYSYM.getOrCreate(-1)} on
     * 26.2 (GLFW) but {@code KEYBOARD.getOrCreate(0)} on 26.4 (SDL). {@code KeyMapping.setAll} indexes the
     * SDL key-state buffer with every bound key's value without a bounds check, so a hardcoded {@code -1}
     * on 26.4 would throw {@code IndexOutOfBoundsException} on world load.
     */
    private static final int UNBOUND = InputConstants.UNKNOWN.getValue();

    private static final Map<Module, KeyMapping> bindings = new LinkedHashMap<>();

    /** Modifier flags for {@link #modifiersOf}; either side of the keyboard counts. */
    public static final int CTRL = 1, SHIFT = 2, ALT = 4;

    private static final Map<Module, Integer> modifiers = new HashMap<>();
    /** Modules whose combo was pressed since the last tick. */
    private static final List<Module> pressedCombos = new ArrayList<>();

    /**
     * Opens the ClickGUI ({@link ClickGuiScreen}). Unbound by default (category "Kelpie").
     *
     * <p>It must not default to a raw GLFW keysym: on the SDL build (26.4) that value is out of range for
     * the scancode buffer {@code KeyMapping.setAll} indexes and crashes on world load. Keys the player binds
     * in Controls carry the correct per-backend value.
     */
    private static KeyMapping openMenu;

    private static KeyMapping.Category category;
    private static final Map<String, KeyMapping> extra = new LinkedHashMap<>();
    /** The clash warning last shown ("" = none), so each set of clashes is reported once. */
    private static String reportedClashes = "";
    private static int clashCheckTicks;

    private KeybindManager() {
    }

    /** Registers a toggle KeyMapping for each module. Call during client init. */
    public static void init(Iterable<Module> modules) {
        category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("kelpie", "modules"));
        openMenu = new KeyMapping(
                "key.kelpie.open_menu", UNBOUND, category);
        KeyMappingHelper.registerKeyMapping(openMenu);
        for (Module module : modules) {
            // Not registered with Controls (bound in the ClickGUI; Controls keeps only the few feature keys). A
            // KeyMapping still joins vanilla's key table when built, so it fires like any other; ConfigManager
            // saves its key, since options.txt only holds registered ones.
            KeyMapping mapping = new KeyMapping(
                    "key.kelpie." + Module.slug(module.getName()), UNBOUND, category);
            bindings.put(module, mapping);
        }
        // Feature keys requested by module constructors before init() ran.
        for (Map.Entry<String, KeyMapping> e : extra.entrySet()) {
            if (e.getValue() == null) {
                e.setValue(create(e.getKey()));
            }
        }
    }

    /**
     * An extra, unbound-by-default key for a feature (beyond the module's own toggle key), e.g. Free Look's
     * "Toggle FreeLook". Shown in Controls as {@code key.kelpie.<id>}. Safe to call from a module
     * constructor (before {@link #init}); read it through {@link #isDown(String)} / {@link #consumeClick(String)}.
     */
    public static void register(String id) {
        if (!extra.containsKey(id)) {
            extra.put(id, category == null ? null : create(id));
        }
    }

    /** True while the extra key {@code id} is held. */
    public static boolean isDown(String id) {
        KeyMapping k = extra.get(id);
        return k != null && k.isDown();
    }

    /** True if the extra key {@code id} is bound to a real key (not unbound). */
    public static boolean isBound(String id) {
        KeyMapping k = extra.get(id);
        return k != null && !k.isUnbound();
    }

    /** True if the extra key {@code id} was pressed since the last call (drains queued presses). */
    public static boolean consumeClick(String id) {
        KeyMapping k = extra.get(id);
        boolean clicked = false;
        while (k != null && k.consumeClick()) {
            clicked = true;
        }
        return clicked;
    }

    private static KeyMapping create(String id) {
        KeyMapping mapping = new KeyMapping("key.kelpie." + Module.slug(id), UNBOUND, category);
        KeyMappingHelper.registerKeyMapping(mapping);
        return mapping;
    }

    /**
     * The toggle {@link KeyMapping} of {@code module}, or {@code null} before {@link #init}. The ClickGUI
     * rebinds it in place ({@code setKey} + {@code KeyMapping.resetMapping()} + {@code options.save()}).
     */
    public static KeyMapping mappingFor(Module module) {
        return bindings.get(module);
    }

    /** Modifiers {@code module}'s toggle key needs held (0 = a plain key). */
    public static int modifiersOf(Module module) {
        return modifiers.getOrDefault(module, 0);
    }

    /** Sets the modifiers {@code module}'s toggle key needs held; the caller saves the config. */
    public static void setModifiers(Module module, int mods) {
        if (mods == 0) {
            modifiers.remove(module);
        } else {
            modifiers.put(module, mods & (CTRL | SHIFT | ALT));
        }
    }

    /** "Ctrl+Shift+Alt+" style prefix for {@code mods} ("" for none). */
    public static String modifierPrefix(int mods) {
        return ((mods & CTRL) != 0 ? "Ctrl+" : "") + ((mods & SHIFT) != 0 ? "Shift+" : "") + ((mods & ALT) != 0 ? "Alt+" : "");
    }

    /** The modifier flag {@code key} itself is (left or right Ctrl/Shift/Alt), else 0. */
    public static int modifierOf(InputConstants.Key key) {
        if (key == null || key.getType() == InputConstants.Type.MOUSE) {
            return 0;
        }
        int v = key.getValue();
        if (v == InputConstants.KEY_LCONTROL || v == InputConstants.KEY_RCONTROL) {
            return CTRL;
        }
        if (v == InputConstants.KEY_LSHIFT || v == InputConstants.KEY_RSHIFT) {
            return SHIFT;
        }
        if (v == InputConstants.KEY_LALT || v == InputConstants.KEY_RALT) {
            return ALT;
        }
        return 0;
    }

    /** Modifiers physically held right now. */
    public static int heldModifiers() {
        return (down(InputConstants.KEY_LCONTROL) || down(InputConstants.KEY_RCONTROL) ? CTRL : 0)
                | (down(InputConstants.KEY_LSHIFT) || down(InputConstants.KEY_RSHIFT) ? SHIFT : 0)
                | (down(InputConstants.KEY_LALT) || down(InputConstants.KEY_RALT) ? ALT : 0);
    }

    private static boolean down(int key) {
        try {
            //? if >=26.4 {
            return InputConstants.isKeyDown(key);
            //?} else {
            /*return InputConstants.isKeyDown(Minecraft.getInstance().getWindow(), key);*/
            //?}
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Called for every physical press reaching key bindings ({@code KeyMapping.set(key, true)}, then
     * {@code KeyMapping.click(key)}). True when the press completes a combo, so the caller hides it from
     * vanilla; on {@code click} the matching modules are queued to toggle on the next tick.
     */
    public static boolean claimPress(InputConstants.Key key, boolean click) {
        if (modifiers.isEmpty()) {
            return false;
        }
        int held = heldModifiers() & ~modifierOf(key);
        int best = 0;
        List<Module> winners = new ArrayList<>();
        for (Map.Entry<Module, Integer> e : modifiers.entrySet()) {
            KeyMapping km = bindings.get(e.getKey());
            int mods = e.getValue();
            if (km == null || (mods & ~held) != 0 || !key.equals(((io.github.bogdanvelicu.kelpie.mixin.KeyMappingAccessor) km).kelpie$getKey())) {
                continue;
            }
            int n = Integer.bitCount(mods);
            if (n > best) {
                best = n;
                winners.clear();
            }
            if (n == best) {
                winners.add(e.getKey());
            }
        }
        if (winners.isEmpty()) {
            return false;
        }
        if (click) {
            pressedCombos.addAll(winners);
        }
        return true;
    }

    /** True when {@code event} is the extra key {@code id} (for keys that also work inside screens). */
    public static boolean matches(String id, net.minecraft.client.input.KeyEvent event) {
        KeyMapping k = extra.get(id);
        return k != null && !k.isUnbound() && k.matches(event);
    }

    /** True when {@code event} is the "open menu" key, so the ClickGUI can close on a second press. */
    public static boolean isMenuKey(net.minecraft.client.input.KeyEvent event) {
        return openMenu != null && !openMenu.isUnbound() && openMenu.matches(event);
    }

    /**
     * Kelpie keys that share a key and modifiers, as {@code "` : Mining Macro, Free Cam"} lines sorted by
     * key; empty when there are none. Unbound keys never clash.
     */
    public static List<String> clashes() {
        Map<String, List<String>> byKey = new TreeMap<>();
        if (openMenu != null) {
            add(byKey, openMenu, 0, "Open Menu");
        }
        for (Map.Entry<Module, KeyMapping> e : bindings.entrySet()) {
            add(byKey, e.getValue(), modifiersOf(e.getKey()), e.getKey().getName());
        }
        for (Map.Entry<String, KeyMapping> e : extra.entrySet()) {
            if (e.getValue() != null) {
                add(byKey, e.getValue(), 0, e.getKey());
            }
        }
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : byKey.entrySet()) {
            if (e.getValue().size() > 1) {
                out.add(e.getKey() + ": " + String.join(", ", e.getValue()));
            }
        }
        return out;
    }

    private static void add(Map<String, List<String>> byKey, KeyMapping mapping, int mods, String name) {
        if (mapping.isUnbound()) {
            return;
        }
        String key = modifierPrefix(mods) + mapping.getTranslatedKeyMessage().getString();
        byKey.computeIfAbsent(key, k -> new ArrayList<>()).add(name);
    }

    /** Once a second in a world: warns in chat when the set of clashing keys changed to a non-empty one. */
    private static void checkClashes() {
        if (++clashCheckTicks < 20 || Minecraft.getInstance().player == null) {
            return;
        }
        clashCheckTicks = 0;
        List<String> found = clashes();
        String now = String.join("; ", found);
        if (!now.equals(reportedClashes)) {
            reportedClashes = now;
            if (!found.isEmpty()) {
                ChatUtil.sendPrefixed("§eThese Kelpie keys share a key and fire together (rebind one in Controls → "
                        + "Kelpie): §f" + now);
            }
        }
    }

    /** Call every client tick: toggles each module whose key was pressed since the last tick. */
    public static void tick() {
        checkClashes();
        if (openMenu != null) {
            boolean open = false;
            while (openMenu.consumeClick()) {
                open = true;
            }
            if (open) {
                // KeyMappings only record a press when no screen/chat is capturing input, so we are
                // necessarily in-world here — open the ClickGUI.
                Minecraft.getInstance().setScreenAndShow(new ClickGuiScreen());
            }
        }
        List<Module> combos = new ArrayList<>(pressedCombos);
        pressedCombos.clear();
        for (Map.Entry<Module, KeyMapping> e : bindings.entrySet()) {
            boolean toggled = false;
            while (e.getValue().consumeClick()) {
                toggled = true;
            }
            // A combo bind ignores presses of its key without the modifiers; claimPress queued the real ones.
            if (toggled && modifiersOf(e.getKey()) == 0 || combos.contains(e.getKey())) {
                e.getKey().toggle();
            }
        }
    }
}
