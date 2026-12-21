package io.github.bogdanvelicu.kelpie.util.container;

import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Open-container reading and slot-click automation — the adapter every chest
 * macro / GUI solver (Experiment/Superpairs auto-solver, chest-move macros,
 * auto-sell, etc.) drives through.
 *
 * <p><b>What a "container" is here.</b> A chest-style server GUI (Skyblock menus
 * are all chest GUIs) shows as an {@link AbstractContainerScreen}. Its
 * {@link AbstractContainerMenu} holds every visible slot in {@code menu.slots}:
 * the GUI's own slots first, then always the player's 36 inventory slots (27 main
 * + 9 hotbar) last. So {@link #containerSize()} == {@code size() - 36} is the
 * GUI-grid slot count, and slots {@code 0 .. containerSize()-1} are the grid.
 *
 * <p><b>Clicking.</b> This MC era replaced {@code handleInventoryMouseClick} /
 * {@code ClickType} with {@code MultiPlayerGameMode.handleContainerInput(
 * containerId, slotId, button, ContainerInput, player)} and the
 * {@link ContainerInput} enum (PICKUP / QUICK_MOVE / SWAP / CLONE / THROW /
 * QUICK_CRAFT / PICKUP_ALL). The named helpers below ({@link #leftClick},
 * {@link #shiftClick}, …) cover the common inputs so modules never touch the
 * Minecraft API directly. Signatures verified identical on 26.2 and 26.4.
 *
 * <p><b>Threading / rate.</b> Call from a module's {@code onTick()}. Real GUIs
 * react over several ticks (the server resends slot contents); don't fire a burst
 * of clicks in one tick — click, then wait and re-read on a later tick (use the
 * {@code Scheduler}). All reads return {@link ItemStack#EMPTY} / {@code -1} / empty
 * when no container is open, so callers can poll safely.
 */
public final class ContainerUtil {
    /** The player's inventory is always the last this many slots of any container menu. */
    private static final int PLAYER_INV_SLOTS = 36;

    private ContainerUtil() {
    }

    /** The open chest-style GUI screen, or {@code null} if none is open. */
    private static AbstractContainerScreen<?> screen() {
        Minecraft mc = Minecraft.getInstance();
        Screen s = mc == null || mc.gui == null ? null : mc.gui.screen();
        return (s instanceof AbstractContainerScreen<?> acs) ? acs : null;
    }

    /** True when a chest-style container GUI is open. */
    public static boolean isOpen() {
        return screen() != null;
    }

    /** The open container's menu, or {@code null} if none is open. */
    public static AbstractContainerMenu menu() {
        AbstractContainerScreen<?> s = screen();
        return s == null ? null : s.getMenu();
    }

    /** The open container's network id (changes each time a new GUI opens), or {@code -1} if none. */
    public static int containerId() {
        AbstractContainerMenu m = menu();
        return m == null ? -1 : m.containerId;
    }

    /** The open container's title, §-stripped (e.g. {@code "Experimentation Table"}); {@code ""} if none. */
    public static String title() {
        AbstractContainerScreen<?> s = screen();
        return s == null ? "" : HypixelUtil.strip(s.getTitle().getString());
    }

    /** True when a container is open and its title contains {@code substring} (case-sensitive). */
    public static boolean titleContains(String substring) {
        return isOpen() && title().contains(substring);
    }

    /** Total slot count of the open menu (GUI grid + 36 player slots), or 0 if none. */
    public static int size() {
        AbstractContainerMenu m = menu();
        return m == null ? 0 : m.slots.size();
    }

    /** The GUI grid's slot count, i.e. {@link #size()} minus the 36 player slots (0 if none/too small). */
    public static int containerSize() {
        return Math.max(0, size() - PLAYER_INV_SLOTS);
    }

    /** The item in slot {@code index} of the open menu; {@link ItemStack#EMPTY} if out of range or none open. */
    public static ItemStack item(int index) {
        AbstractContainerMenu m = menu();
        if (m == null || index < 0 || index >= m.slots.size()) {
            return ItemStack.EMPTY;
        }
        return m.slots.get(index).getItem();
    }

    /** The item currently held on the cursor; {@link ItemStack#EMPTY} if none open. */
    public static ItemStack carried() {
        AbstractContainerMenu m = menu();
        return m == null ? ItemStack.EMPTY : m.getCarried();
    }

    /**
     * The index of the first slot whose item matches, or {@code -1}. Searches only the GUI grid by
     * default (not the player inventory) — use {@link #findAll} to include player slots.
     */
    public static int find(Predicate<ItemStack> test) {
        return search(test, containerSize());
    }

    /** Like {@link #find} but searches every slot, player inventory included. */
    public static int findAll(Predicate<ItemStack> test) {
        return search(test, size());
    }

    private static int search(Predicate<ItemStack> test, int upto) {
        AbstractContainerMenu m = menu();
        if (m == null) {
            return -1;
        }
        int limit = Math.min(upto, m.slots.size());
        for (int i = 0; i < limit; i++) {
            if (test.test(m.slots.get(i).getItem())) {
                return i;
            }
        }
        return -1;
    }

    // --- slot views -----------------------------------------------------------------------------

    /**
     * A read-only snapshot of one slot: index in the open menu, the stack, its §-stripped name and lore,
     * Skyblock id ({@code ""} if none), and whether it belongs to the player's inventory part of the menu.
     */
    public record SlotView(int index, ItemStack stack, String name, List<String> lore, String skyblockId,
                           boolean playerInventory) {
        public boolean isEmpty() {
            return stack.isEmpty();
        }

        /** True when any lore line contains {@code text}. */
        public boolean loreContains(String text) {
            for (String l : lore) {
                if (l.contains(text)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** Every slot of the open menu (GUI grid first, then the 36 player slots); empty if none open. */
    public static List<SlotView> slots() {
        AbstractContainerMenu m = menu();
        if (m == null) {
            return List.of();
        }
        int grid = containerSize();
        List<SlotView> out = new ArrayList<>(m.slots.size());
        for (int i = 0; i < m.slots.size(); i++) {
            out.add(view(i, m.slots.get(i).getItem(), i >= grid));
        }
        return out;
    }

    /** Only the GUI grid's slots (not the player inventory). */
    public static List<SlotView> gridSlots() {
        List<SlotView> all = slots();
        return all.subList(0, Math.min(all.size(), containerSize()));
    }

    /** One slot as a {@link SlotView}, or {@code null} if out of range / none open. */
    public static SlotView slot(int index) {
        AbstractContainerMenu m = menu();
        if (m == null || index < 0 || index >= m.slots.size()) {
            return null;
        }
        return view(index, m.slots.get(index).getItem(), index >= containerSize());
    }

    /** The §-stripped display name of slot {@code index}, or {@code ""}. */
    public static String name(int index) {
        ItemStack s = item(index);
        return s.isEmpty() ? "" : ItemUtil.name(s);
    }

    /** The §-stripped lore lines of slot {@code index} (empty if none). */
    public static List<String> lore(int index) {
        ItemStack s = item(index);
        return s.isEmpty() ? List.of() : ItemUtil.lore(s);
    }

    /** First GUI-grid slot matching a {@link SlotView} predicate, or {@code -1}. */
    public static int findSlot(Predicate<SlotView> test) {
        for (SlotView v : gridSlots()) {
            if (test.test(v)) {
                return v.index();
            }
        }
        return -1;
    }

    /** Every GUI-grid slot matching a {@link SlotView} predicate. */
    public static List<SlotView> findSlots(Predicate<SlotView> test) {
        List<SlotView> out = new ArrayList<>();
        for (SlotView v : gridSlots()) {
            if (test.test(v)) {
                out.add(v);
            }
        }
        return out;
    }

    /** True when a container is open and {@code test} accepts its §-stripped title. */
    public static boolean titleMatches(Predicate<String> test) {
        return isOpen() && test.test(title());
    }

    private static SlotView view(int index, ItemStack stack, boolean playerInv) {
        if (stack.isEmpty()) {
            return new SlotView(index, stack, "", List.of(), "", playerInv);
        }
        String id = ItemUtil.skyblockId(stack);
        return new SlotView(index, stack, ItemUtil.name(stack), ItemUtil.lore(stack), id == null ? "" : id, playerInv);
    }

    /** First GUI-grid slot whose display name contains {@code substring} (§-stripped), or {@code -1}. */
    public static int findByName(String substring) {
        return find(s -> !s.isEmpty() && ItemUtil.name(s).contains(substring));
    }

    /** First GUI-grid slot whose Skyblock id equals {@code id} (e.g. {@code "HYPERION"}), or {@code -1}. */
    public static int findBySkyblockId(String id) {
        return find(s -> id.equals(ItemUtil.skyblockId(s)));
    }

    /** First GUI-grid slot any of whose lore lines contains {@code substring} (§-stripped), or {@code -1}. */
    public static int findByLore(String substring) {
        return find(s -> ItemUtil.lore(s).stream().anyMatch(l -> l.contains(substring)));
    }

    // --- clicking -------------------------------------------------------------------------------

    /**
     * Raw slot interaction. {@code button} is the mouse button (0 left, 1 right, 2 middle) or the
     * hotbar index for {@link ContainerInput#SWAP}. No-ops if no container is open or the slot is
     * out of range.
     */
    public static void click(int slotIndex, int button, ContainerInput input) {
        AbstractContainerMenu m = menu();
        if (m == null || slotIndex < 0 || slotIndex >= m.slots.size()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameMode == null || mc.player == null) {
            return;
        }
        mc.gameMode.handleContainerInput(m.containerId, slotIndex, button, input, mc.player);
    }

    /** Left-click a slot (pick up / place a stack). */
    public static void leftClick(int slotIndex) {
        click(slotIndex, 0, ContainerInput.PICKUP);
    }

    /** Right-click a slot (pick up / place half). */
    public static void rightClick(int slotIndex) {
        click(slotIndex, 1, ContainerInput.PICKUP);
    }

    /** Shift-click a slot (quick-move to the other grid). */
    public static void shiftClick(int slotIndex) {
        click(slotIndex, 0, ContainerInput.QUICK_MOVE);
    }

    /** Middle-click a slot (clone; creative only). */
    public static void middleClick(int slotIndex) {
        click(slotIndex, 2, ContainerInput.CLONE);
    }

    /** Swap a slot with hotbar index {@code hotbar} (0-8). */
    public static void swapToHotbar(int slotIndex, int hotbar) {
        click(slotIndex, hotbar, ContainerInput.SWAP);
    }

    /** Drop one item from a slot (THROW button 0, like Q). */
    public static void dropOne(int slotIndex) {
        click(slotIndex, 0, ContainerInput.THROW);
    }

    /** Drop the whole stack in a slot (THROW button 1, like Ctrl+Q). */
    public static void dropStack(int slotIndex) {
        click(slotIndex, 1, ContainerInput.THROW);
    }

    /**
     * Close the open container the way the Escape key does: sends the close packet and returns to the
     * world. No-op when no container is open.
     */
    public static void close() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && isOpen()) {
            mc.player.closeContainer();
        }
    }
}
