package io.github.bogdanvelicu.kelpie.util.input;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.mixin.KeyMappingAccessor;
import io.github.bogdanvelicu.kelpie.module.Module;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Input actuation: holds, taps and clicks vanilla key mappings on behalf of a module, plus hotbar
 * selection and queued {@link InputSequence}s.
 *
 * <h2>Model</h2>
 * Every request is tagged with an <b>owner</b> (normally the calling {@link Module}; any object works,
 * e.g. a {@code PathExecutor}). A key is pressed while at least one owner holds it. Holds are asserted at
 * the <b>start</b> of every client tick (before vanilla reads movement input and runs
 * {@code handleKeybinds}), by writing the mapping's raw {@code isDown} flag — so toggle-sprint/sneak
 * settings do not flip the state, and a physical key event between ticks cannot cancel a hold.
 *
 * <h2>Release contract</h2>
 * Every hold is let go — and the mapping restored to the real physical key state — when:
 * <ul>
 *   <li>its tick count runs out, or its owner calls {@link #release}/{@link #releaseAll(Object)};</li>
 *   <li>its owner {@link Module} is disabled (immediately, via {@code Module.setEnabled}; also re-checked
 *       every tick as a safety net);</li>
 *   <li>the world changes or the player disconnects;</li>
 *   <li>a screen opens that macros pause behind ({@link ScreenPolicy}: the inventory, a container, the pause
 *       menu…). While one is open, {@link #hold} is refused (returns {@code false}), so a module that
 *       re-asserts every tick simply pauses. Container clicks are unaffected — they need a screen.</li>
 * </ul>
 * Behind the chat and the mod's own screens everything keeps going: holds stay asserted (re-asserted the moment
 * the screen opens, which releases every key), and the clicks and held attack/use that vanilla only handles with
 * no screen open are carried out by {@link #tickBehindScreen}, with vanilla's own methods.
 * <ul>
 * </ul>
 *
 * <h2>Threading</h2>
 * Client thread only (module {@code onTick}, {@code Scheduler} callbacks, mixins). Not thread-safe.
 */
public final class InputManager {
    /** owner -> remaining ticks ({@code -1} = until released), per key. */
    private static final EnumMap<InputKey, Map<Object, Integer>> HOLDS = new EnumMap<>(InputKey.class);
    /** Keys whose raw state we wrote last tick, so we know which ones to restore. */
    private static final EnumMap<InputKey, Boolean> ASSERTED = new EnumMap<>(InputKey.class);
    private static final EnumMap<InputKey, Integer> PENDING_CLICKS = new EnumMap<>(InputKey.class);
    private static final List<InputSequence> SEQUENCES = new ArrayList<>();
    private static final List<InputSequence> NEW_SEQUENCES = new ArrayList<>();
    /** owner -> remaining ticks ({@code -1} = until lifted), per key: forced UP while any entry is live. */
    private static final EnumMap<InputKey, Map<Object, Integer>> SUPPRESS = new EnumMap<>(InputKey.class);

    /** Hold until explicitly released. */
    public static final int FOREVER = -1;

    static {
        for (InputKey k : InputKey.values()) {
            HOLDS.put(k, new IdentityHashMap<>());
            SUPPRESS.put(k, new IdentityHashMap<>());
        }
    }

    private InputManager() {
    }

    // --- holds -----------------------------------------------------------------------------------

    /**
     * Hold {@code key} for {@code ticks} client ticks starting with the next tick ({@code ticks <= 0} or
     * {@link #FOREVER} = until released). Re-holding refreshes the count. Returns {@code false} (and does
     * nothing) when no player is in a world or a screen is open.
     */
    public static boolean hold(Object owner, InputKey key, int ticks) {
        if (owner == null || key == null || !canAct()) {
            return false;
        }
        HOLDS.get(key).put(owner, ticks <= 0 ? FOREVER : ticks);
        return true;
    }

    /** Hold {@code key} until {@link #release}d. */
    public static boolean hold(Object owner, InputKey key) {
        return hold(owner, key, FOREVER);
    }

    /** Press {@code key} for exactly one tick (e.g. a single jump). */
    public static boolean tap(Object owner, InputKey key) {
        return hold(owner, key, 1);
    }

    /**
     * Whether the player is pressing {@code mapping}, ignoring holds by modules: a key a macro holds (sneak while
     * mining) reads as down through {@link KeyMapping#isDown}, which is wrong for something steered by the player's own
     * keys, such as the free camera.
     */
    public static boolean userDown(KeyMapping mapping) {
        if (mapping == null) {
            return false;
        }
        for (InputKey k : InputKey.values()) {
            if (k.mapping() == mapping && (!HOLDS.get(k).isEmpty() || ASSERTED.containsKey(k))) {
                return physicallyDown(mapping);
            }
        }
        return mapping.isDown();
    }

    /** Clicks of each key injected by modules at the start of this tick (see {@link #injectedClicks}). */
    private static final EnumMap<InputKey, Integer> INJECTED = new EnumMap<>(InputKey.class);

    /**
     * How many of this tick's pending clicks of {@code key} a module injected (the rest are the player's); for code
     * that swallows the player's clicks but must leave a macro's alone.
     */
    public static int injectedClicks(InputKey key) {
        return INJECTED.getOrDefault(key, 0);
    }

    /**
     * Takes this tick's clicks of {@code key} by the player, so vanilla does not see them, and says how many there were;
     * the ones modules injected stay. Only between {@link #preTick} and vanilla's keybind handling, e.g. in a later
     * phase of the start of the tick.
     */
    public static int takeUserClicks(InputKey key) {
        KeyMapping mapping = key.mapping();
        if (mapping == null) {
            return 0;
        }
        KeyMappingAccessor acc = (KeyMappingAccessor) mapping;
        int clicks = Math.max(0, acc.kelpie$getClickCount() - injectedClicks(key));
        acc.kelpie$setClickCount(acc.kelpie$getClickCount() - clicks);
        return clicks;
    }

    /** Lets go of {@code key} if only the player holds it, until the next press. Same timing as {@link #takeUserClicks}. */
    public static void releaseUserHold(InputKey key) {
        KeyMapping mapping = key.mapping();
        if (mapping != null && !heldByModule(key)) {
            ((KeyMappingAccessor) mapping).kelpie$setDownRaw(false);
        }
    }

    /** True while some module holds {@code key} (not the player's own key press). */
    public static boolean heldByModule(InputKey key) {
        return key != null && !HOLDS.get(key).isEmpty();
    }

    /** Hold or release {@code key} in one call — handy for per-tick "should this be down" logic. */
    public static void set(Object owner, InputKey key, boolean down) {
        if (down) {
            hold(owner, key);
        } else {
            release(owner, key);
        }
    }

    /** Drop {@code owner}'s hold on {@code key}. The key stays down if another owner still holds it. */
    public static void release(Object owner, InputKey key) {
        if (owner != null && key != null) {
            if (HOLDS.get(key).remove(owner) != null) {
                restoreUnheld();
            }
        }
    }

    /** Drop every hold, pending click and running sequence of {@code owner}. */
    public static void releaseAll(Object owner) {
        if (owner == null) {
            return;
        }
        boolean had = false;
        for (Map<Object, Integer> m : HOLDS.values()) {
            had |= m.remove(owner) != null;
        }
        for (Map<Object, Integer> m : SUPPRESS.values()) {
            had |= m.remove(owner) != null;
        }
        PENDING_AIR.removeIf(o -> o == owner);
        for (InputSequence s : SEQUENCES) {
            if (s.owner() == owner) {
                s.cancel("owner released");
            }
        }
        for (InputSequence s : NEW_SEQUENCES) {
            if (s.owner() == owner) {
                s.cancel("owner released");
            }
        }
        if (had) {
            restoreUnheld();
        }
    }

    /** Release everything from every owner (world change, screen open). */
    public static void releaseEverything(String reason) {
        boolean had = false;
        for (Map<Object, Integer> m : HOLDS.values()) {
            had |= !m.isEmpty();
            m.clear();
        }
        if (!"screen open".equals(reason)) {
            for (Map<Object, Integer> m : SUPPRESS.values()) {
                had |= !m.isEmpty();
                m.clear();
            }
        }
        PENDING_CLICKS.clear();
        PENDING_AIR.clear();
        BEHIND_ATTACKS = 0;
        BEHIND_USES = 0;
        if (had) {
            io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("input", "let go of every held key: " + reason);
        }
        restoreUnheld();
    }

    /** True while any owner holds {@code key}. */
    public static boolean isHeld(InputKey key) {
        return !HOLDS.get(key).isEmpty();
    }

    /** True while {@code owner} holds {@code key}. */
    public static boolean isHeldBy(Object owner, InputKey key) {
        return HOLDS.get(key).containsKey(owner);
    }

    /** Keys held right now and the names of those who hold them. */
    public static Map<InputKey, List<String>> held() {
        Map<InputKey, List<String>> held = new EnumMap<>(InputKey.class);
        HOLDS.forEach((key, owners) -> {
            if (!owners.isEmpty()) {
                held.put(key, owners.keySet().stream()
                        .map(o -> o instanceof Module m ? m.getName() : o.getClass().getSimpleName()).toList());
            }
        });
        return held;
    }

    /** Keys held right now and by whom, e.g. "FORWARD(PathExecutor) ATTACK(Mining Macro)"; "" when none. */
    public static String heldSummary() {
        return held().entrySet().stream().map(e -> e.getKey() + "(" + String.join(",", e.getValue()) + ")")
                .collect(Collectors.joining(" "));
    }

    /** True while {@code owner} holds any key. */
    public static boolean holdsAny(Object owner) {
        for (Map<Object, Integer> m : HOLDS.values()) {
            if (m.containsKey(owner)) {
                return true;
            }
        }
        return false;
    }

    // --- suppression (force a key up) -----------------------------------------------------------

    /**
     * Force {@code key} <b>up</b> for {@code ticks} client ticks ({@code <= 0} = until {@link #unsuppress}),
     * even while the player physically holds it or another owner {@link #hold}s it: suppression wins. The
     * key is released at once (so this very tick's movement already sees it up) and re-asserted up at the
     * start of every tick; when the last suppression ends the key returns to its physical / held state.
     * Used for "briefly release the movement keys" helpers. Same release contract as holds
     * (owner disabled, world change).
     */
    public static void suppress(Object owner, InputKey key, int ticks) {
        if (owner == null || key == null) {
            return;
        }
        SUPPRESS.get(key).put(owner, ticks <= 0 ? FOREVER : ticks);
        KeyMapping mapping = key.mapping();
        if (mapping != null) {
            ((KeyMappingAccessor) mapping).kelpie$setDownRaw(false);
            ASSERTED.put(key, Boolean.TRUE);
        }
    }

    /** End {@code owner}'s suppression of {@code key}. */
    public static void unsuppress(Object owner, InputKey key) {
        if (owner != null && key != null && SUPPRESS.get(key).remove(owner) != null) {
            restoreUnheld();
        }
    }

    /** True while any owner suppresses {@code key}. */
    public static boolean isSuppressed(InputKey key) {
        return !SUPPRESS.get(key).isEmpty();
    }

    /**
     * Whether the <b>player</b> is holding {@code key}: the mapping's own state when the framework is not
     * driving it, else the polled physical key (keyboard keys only; mouse buttons report up while the
     * framework drives them).
     */
    public static boolean userHolding(InputKey key) {
        KeyMapping mapping = key.mapping();
        if (mapping == null) {
            return false;
        }
        if (!ASSERTED.containsKey(key)) {
            return mapping.isDown();
        }
        return physicallyDown(mapping);
    }

    // --- clicks ----------------------------------------------------------------------------------

    /**
     * One vanilla left click on the next tick: attacks the looked-at entity or starts mining the
     * looked-at block, exactly as the attack key would (same {@code hitResult}, cooldown and swing). Aim
     * first (see {@code util/rotation}); check what is looked at with {@code Raycast}.
     */
    public static boolean leftClick(Object owner) {
        return click(owner, InputKey.ATTACK);
    }

    /** One vanilla right click on the next tick: uses the held item / interacts with what is looked at. */
    public static boolean rightClick(Object owner) {
        return click(owner, InputKey.USE);
    }

    /**
     * One right click on the block at {@code pos}: it goes out on the next tick, and only if the crosshair is on that
     * block then. A camera on the move may be past it by that time, and the click would use the held item or its ability
     * instead; {@code missed} is told.
     */
    public static boolean rightClickOn(Object owner, net.minecraft.core.BlockPos pos, Runnable missed) {
        if (!click(owner, InputKey.USE)) {
            return false;
        }
        if (!checksUses) {
            checksUses = true;
            UseItemEvents.register(InputManager::offTheBlock);
        }
        useOn = pos;
        useMissed = missed;
        return true;
    }

    private static boolean checksUses;
    private static net.minecraft.core.BlockPos useOn;
    private static Runnable useMissed;

    /** Whether the click going out now was meant for a block the crosshair is not on. */
    private static boolean offTheBlock() {
        net.minecraft.core.BlockPos pos = useOn;
        if (pos == null || injectedClicks(InputKey.USE) == 0) {
            return false;
        }
        useOn = null;
        if (io.github.bogdanvelicu.kelpie.util.rotation.Raycast.isLookingAt(pos)) {
            return false;
        }
        useMissed.run();
        return true;
    }

    /**
     * One right click that only uses the held item, on the next tick at the point a vanilla click would run: no
     * interaction with the entity or block under the crosshair. For teleport items (Aspect of the Void): a plain
     * right click on a Hypixel NPC opens its menu instead of teleporting.
     */
    public static boolean useItemInAir(Object owner) {
        if (owner == null || !canAct()) {
            return false;
        }
        PENDING_AIR.add(owner);
        return true;
    }

    /** Drops {@code owner}'s item uses queued by {@link #useItemInAir} that have not gone out yet. */
    public static boolean dropItemUses(Object owner) {
        return PENDING_AIR.removeIf(o -> o == owner);
    }

    /** Owners of the item uses queued for the next tick; {@link #releaseAll} drops an owner's (a cancelled route). */
    private static final List<Object> PENDING_AIR = new ArrayList<>();

    /** Queue one click of any mapping (consumed by vanilla's {@code consumeClick()} next tick). */
    public static boolean click(Object owner, InputKey key) {
        if (owner == null || !canAct()) {
            return false;
        }
        if (key == InputKey.USE) {
            useOn = null; // the one before never went out
        }
        PENDING_CLICKS.merge(key, 1, Integer::sum);
        return true;
    }

    // --- hotbar ----------------------------------------------------------------------------------

    /** Select hotbar slot {@code slot} (0-8). Vanilla sends the carried-item packet on its own tick. */
    public static boolean selectHotbar(int slot) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || slot < 0 || slot > 8) {
            return false;
        }
        mc.player.getInventory().setSelectedSlot(slot);
        return true;
    }

    /** The selected hotbar slot, or {@code -1} with no player. */
    public static int selectedHotbar() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? -1 : mc.player.getInventory().getSelectedSlot();
    }

    // --- sequences -------------------------------------------------------------------------------

    static void start(InputSequence sequence) {
        NEW_SEQUENCES.add(sequence);
    }

    /** Cancel every running sequence of {@code owner}. */
    public static void cancelSequences(Object owner) {
        for (InputSequence s : SEQUENCES) {
            if (s.owner() == owner) {
                s.cancel("cancelled");
            }
        }
        for (InputSequence s : NEW_SEQUENCES) {
            if (s.owner() == owner) {
                s.cancel("cancelled");
            }
        }
    }

    /** Number of sequences still running (for tests / debug). */
    public static int runningSequences() {
        return SEQUENCES.size() + NEW_SEQUENCES.size();
    }

    // --- framework lifecycle (not for modules) ---------------------------------------------------

    /** Cancel all sequences too (world change). Framework only. */
    public static void resetAll(String reason) {
        for (InputSequence s : SEQUENCES) {
            s.cancel(reason);
        }
        for (InputSequence s : NEW_SEQUENCES) {
            s.cancel(reason);
        }
        SEQUENCES.clear();
        NEW_SEQUENCES.clear();
        releaseEverything(reason);
    }

    /**
     * Start-of-tick driver, called from {@code Actuation} before vanilla processes input. Runs queued
     * sequences, expires holds, asserts every live hold, then hands pending clicks to vanilla.
     */
    public static void preTick() {
        Minecraft mc = Minecraft.getInstance();
        // Sequences first, so a step that holds/clicks takes effect this very tick.
        if (!NEW_SEQUENCES.isEmpty()) {
            SEQUENCES.addAll(NEW_SEQUENCES);
            NEW_SEQUENCES.clear();
        }
        for (Iterator<InputSequence> it = SEQUENCES.iterator(); it.hasNext(); ) {
            InputSequence s = it.next();
            if (s.owner() instanceof Module m && !m.isEnabled()) {
                s.cancel("owner disabled");
            }
            if (!s.isFinished()) {
                try {
                    s.tick();
                } catch (Throwable t) {
                    Kelpie.LOGGER.error("Input sequence failed", t);
                    s.cancel("error: " + t);
                }
            }
            if (s.isFinished()) {
                it.remove();
            }
        }

        if (mc.player == null || mc.level == null) {
            releaseEverything("no world");
            return;
        }
        if (!ScreenPolicy.macrosRun(mc.gui.screen())) {
            releaseEverything("screen open");
            return;
        }
        boolean behind = mc.gui.screen() != null;

        boolean changed = false;
        for (Map<Object, Integer> holders : HOLDS.values()) {
            for (Iterator<Map.Entry<Object, Integer>> it = holders.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<Object, Integer> e = it.next();
                boolean ownerOff = e.getKey() instanceof Module m && !m.isEnabled();
                if (e.getValue() == 0 || ownerOff) {
                    it.remove();
                    changed = true;
                }
            }
        }
        for (Map<Object, Integer> holders : SUPPRESS.values()) {
            for (Iterator<Map.Entry<Object, Integer>> it = holders.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<Object, Integer> e = it.next();
                boolean ownerOff = e.getKey() instanceof Module m && !m.isEnabled();
                if (e.getValue() == 0 || ownerOff) {
                    it.remove();
                    changed = true;
                }
            }
        }
        if (changed || !ASSERTED.isEmpty()) { // also catches keys dropped via release()
            restoreUnheld();
        }

        for (InputKey key : InputKey.values()) {
            Map<Object, Integer> holders = HOLDS.get(key);
            if (holders.isEmpty()) {
                continue;
            }
            KeyMapping mapping = key.mapping();
            if (mapping != null) {
                ((KeyMappingAccessor) mapping).kelpie$setDownRaw(true);
                ASSERTED.put(key, Boolean.TRUE);
            }
            holders.replaceAll((owner, left) -> left > 0 ? left - 1 : left);
        }

        for (InputKey key : InputKey.values()) {
            Map<Object, Integer> sup = SUPPRESS.get(key);
            if (sup.isEmpty()) {
                continue;
            }
            KeyMapping mapping = key.mapping();
            if (mapping != null) {
                ((KeyMappingAccessor) mapping).kelpie$setDownRaw(false);
                ASSERTED.put(key, Boolean.TRUE);
            }
            sup.replaceAll((owner, left) -> left > 0 ? left - 1 : left);
        }

        if (!PENDING_AIR.isEmpty()) {
            Minecraft client = Minecraft.getInstance();
            if (client.player != null && client.gameMode != null && canAct()) {
                for (int i = 0; i < PENDING_AIR.size(); i++) {
                    if (client.gameMode.useItem(client.player, net.minecraft.world.InteractionHand.MAIN_HAND)
                            instanceof net.minecraft.world.InteractionResult.Success) {
                        //? if >=26.4 {
                        client.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND,
                                net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
                        //?} else {
                        /*client.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND);*/
                        //?}
                    }
                }
            }
            PENDING_AIR.clear();
        }
        INJECTED.clear();
        if (behind) {
            // Vanilla consumes attack and use clicks only with no screen: they are ours to carry out this tick.
            BEHIND_ATTACKS += PENDING_CLICKS.getOrDefault(InputKey.ATTACK, 0);
            BEHIND_USES += PENDING_CLICKS.getOrDefault(InputKey.USE, 0);
            PENDING_CLICKS.remove(InputKey.ATTACK);
            PENDING_CLICKS.remove(InputKey.USE);
        }
        if (!PENDING_CLICKS.isEmpty()) {
            INJECTED.putAll(PENDING_CLICKS);
            for (Map.Entry<InputKey, Integer> e : PENDING_CLICKS.entrySet()) {
                KeyMapping mapping = e.getKey().mapping();
                if (mapping != null) {
                    KeyMappingAccessor acc = (KeyMappingAccessor) mapping;
                    acc.kelpie$setClickCount(acc.kelpie$getClickCount() + e.getValue());
                }
            }
            PENDING_CLICKS.clear();
        }
    }

    // --- behind a screen ---------------------------------------------------------------------------

    private static int BEHIND_ATTACKS;
    private static int BEHIND_USES;

    /** What vanilla would do with our keys this tick if no screen were open; see {@link #tickBehindScreen}. */
    public interface VanillaActions {
        boolean startAttack();

        void startUseItem();

        void continueAttack(boolean down);

        boolean canUseAgain();
    }

    /**
     * Called by the Minecraft tick mixin at the point vanilla handles keybinds (it skips that with a screen open):
     * behind a screen macros run behind, carries out the attack and use clicks queued this tick, keeps using while
     * use is held, and keeps mining while attack is held, with vanilla's own methods (same cooldowns, swing and
     * packets). Framework only.
     */
    public static void tickBehindScreen(VanillaActions vanilla) {
        int attacks = BEHIND_ATTACKS, uses = BEHIND_USES;
        BEHIND_ATTACKS = 0;
        BEHIND_USES = 0;
        if (!ScreenPolicy.behindScreen() || Minecraft.getInstance().player == null) {
            return;
        }
        boolean instant = false;
        for (int i = 0; i < attacks; i++) {
            instant |= vanilla.startAttack();
        }
        for (int i = 0; i < uses; i++) {
            vanilla.startUseItem();
        }
        if (heldByModule(InputKey.USE) && vanilla.canUseAgain()) {
            vanilla.startUseItem();
        }
        vanilla.continueAttack(!instant && heldByModule(InputKey.ATTACK));
    }

    /**
     * Called when the screen changes (after vanilla released every key on opening one): behind a screen macros run
     * behind, the holds are put back at once, so the player does not stop for a tick. Framework only.
     */
    public static void onScreenChanged() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() == null || mc.player == null) {
            return;
        }
        if (!ScreenPolicy.macrosRun(mc.gui.screen())) {
            releaseEverything("screen open");
            return;
        }
        for (InputKey key : InputKey.values()) {
            KeyMapping mapping = key.mapping();
            if (mapping == null) {
                continue;
            }
            if (!HOLDS.get(key).isEmpty()) {
                ((KeyMappingAccessor) mapping).kelpie$setDownRaw(true);
                ASSERTED.put(key, Boolean.TRUE);
            }
        }
    }

    // --- internals -------------------------------------------------------------------------------

    private static boolean canAct() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.level != null && ScreenPolicy.macrosRun(mc.gui.screen());
    }

    /** Put every key we pressed but nobody holds any more back to its physical state. */
    private static void restoreUnheld() {
        for (Iterator<Map.Entry<InputKey, Boolean>> it = ASSERTED.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<InputKey, Boolean> e = it.next();
            if (!HOLDS.get(e.getKey()).isEmpty() || !SUPPRESS.get(e.getKey()).isEmpty()) {
                continue;
            }
            KeyMapping mapping = e.getKey().mapping();
            if (mapping != null) {
                ((KeyMappingAccessor) mapping).kelpie$setDownRaw(physicallyDown(mapping));
            }
            it.remove();
        }
    }

    /**
     * Whether the player is physically holding the mapping's key right now. Keyboard keys are polled (the
     * poll call differs between GLFW on 26.2 and SDL on 26.4); mouse buttons and screens report up.
     */
    private static boolean physicallyDown(KeyMapping mapping) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null || mapping.isUnbound()) {
            return false;
        }
        InputConstants.Key key = ((KeyMappingAccessor) mapping).kelpie$getKey();
        if (key == null || key.getValue() == InputConstants.UNKNOWN.getValue()) {
            return false;
        }
        if (PHYSICAL.contains(key)) {
            return true; // last physical event said "down" (mouse buttons, and keys pressed via KeyMapping.set)
        }
        if (key.getType() == InputConstants.Type.MOUSE) {
            return false;
        }
        try {
            //? if >=26.4 {
            return InputConstants.isKeyDown(key.getValue());
            //?} else {
            /*return InputConstants.isKeyDown(mc.getWindow(), key.getValue());*/
            //?}
        } catch (Throwable t) {
            return false;
        }
    }

    /** Keys / buttons whose last physical event ({@code KeyMapping.set}) was a press. */
    private static final java.util.Set<InputConstants.Key> PHYSICAL = new java.util.HashSet<>();

    /** Called by {@code KeyMappingSetMixin} on every physical key / mouse-button event. Framework only. */
    public static void onPhysicalKey(InputConstants.Key key, boolean down) {
        if (key == null) {
            return;
        }
        if (down) {
            PHYSICAL.add(key);
        } else {
            PHYSICAL.remove(key);
        }
    }
}
