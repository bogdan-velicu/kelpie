package io.github.bogdanvelicu.kelpie.gametest;

import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.ModeSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.setting.Setting;
import io.github.bogdanvelicu.kelpie.util.container.ContainerUtil;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Offline tests of the experimentation-table solvers. The GUI games are recreated as server-side chest menus with
 * the real Hypixel titles and items; a {@link FakeMenu} records every slot click the server receives and applies
 * the game's reaction (pane turns lime, colour cycles, …), so the assertions check what actually reached
 * the "server". Screenshots: {@code solv_*}.
 */
public class SolversGameTest implements FabricClientGameTest {
    /** Clicks the fake server menus received: {slot, button, input ordinal}. */
    static final List<int[]> CLICKS = new CopyOnWriteArrayList<>();

    /** Server-side reaction to a click on a grid slot. */
    interface Reaction {
        void click(Container c, int slot, int button, ContainerInput input);
    }

    /** A chest menu that records clicks and reacts like a Hypixel GUI (never moves items). */
    static final class FakeMenu extends ChestMenu {
        private final Reaction reaction;
        private final int grid;

        FakeMenu(MenuType<?> type, int id, Inventory inv, Container c, int rows, Reaction reaction) {
            super(type, id, inv, c, rows);
            this.reaction = reaction;
            this.grid = rows * 9;
        }

        @Override
        public void clicked(int slot, int button, ContainerInput input, Player player) {
            CLICKS.add(new int[]{slot, button, input.ordinal()});
            if (slot >= 0 && slot < grid && reaction != null) {
                reaction.click(getContainer(), slot, button, input);
            }
            broadcastChanges();
        }

        @Override
        public ItemStack quickMoveStack(Player player, int slot) {
            return ItemStack.EMPTY;
        }
    }

    static volatile SimpleContainer openContainer;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (Suites.skip("solvers")) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            context.waitTicks(20);
            world.getServer().runCommand("gamemode survival @p");
            world.getServer().runCommand("difficulty peaceful");
            world.getServer().runCommand("time set noon");

            ultrasequencer(context, world);
            chronomatron(context, world);
            experimentsFlow(context, world);
            stopAtMaxClicks(context, world);
            superpairs(context, world);
            log("PASS");
        }
    }

    // ================================================================== experimentation table

    private static void ultrasequencer(ClientGameTestContext context, TestSingleplayerContext world) {
        Module m = module("Auto Ultrasequencer");
        setNum(m, "Click Delay", 2);
        context.runOnClient(mc -> m.setEnabled(true));
        int[] slots = {11, 24, 15, 30, 20}; // numbers 1..5 at these slots
        open(world, "Ultrasequencer (Supreme)", 6, cont -> {
            for (int n = 1; n <= slots.length; n++) {
                cont.setItem(slots[n - 1], named(item("lime_dye"), String.valueOf(n)));
            }
            cont.setItem(49, named(Items.GLOWSTONE, "Remember the pattern!"));
        }, (cont, slot, button, input) -> { });
        context.waitTicks(10);
        check(CLICKS.isEmpty(), "ultrasequencer clicked while memorising");
        context.takeScreenshot("solv_08_ultrasequencer_memorise");
        world.getServer().runOnServer(s -> {
            for (int slot : slots) {
                openContainer.setItem(slot, named(item("gray_stained_glass_pane"), " "));
            }
            openContainer.setItem(49, named(Items.CLOCK, "Timer: 10s"));
        });
        context.waitTicks(30);
        List<Integer> got = new ArrayList<>();
        for (int[] c : CLICKS) {
            got.add(c[0]);
        }
        List<Integer> want = new ArrayList<>();
        for (int sl : slots) {
            want.add(sl);
        }
        check(got.equals(want), "ultrasequencer order " + got + " expected " + want);
        log("ultrasequencer ok");
        closeScreen(context, world);
        context.runOnClient(mc -> m.setEnabled(false));
    }

    /** Server-side Superpairs: 4 pairs face-down; a mismatch flips back on the next click. */
    private static void superpairs(ClientGameTestContext context, TestSingleplayerContext world) {
        Module m = module("Auto Superpairs");
        setNum(m, "Click Delay", 2);
        set(m, "Debug Board", false);
        context.runOnClient(mc -> m.setEnabled(true));
        int[] tiles = {10, 11, 12, 13, 19, 20, 21, 22};
        Item[] faces = {Items.DIAMOND, Items.EMERALD, Items.GOLD_INGOT, Items.DIAMOND,
                Items.IRON_INGOT, Items.GOLD_INGOT, Items.EMERALD, Items.IRON_INGOT};
        int[] lastTurn = {-1, -1, 0}; // first, second, revealed-in-turn count
        open(world, "Superpairs (Grand)", 6, cont -> {
            for (int t : tiles) {
                cont.setItem(t, faceDown());
            }
        }, (cont, slot, button, input) -> {
            int idx = -1;
            for (int i = 0; i < tiles.length; i++) {
                if (tiles[i] == slot) {
                    idx = i;
                }
            }
            if (idx < 0 || !isFaceDown(cont.getItem(slot))) {
                return;
            }
            if (lastTurn[2] == 2) { // a new turn: hide the previous mismatch
                ItemStack a = cont.getItem(lastTurn[0]);
                ItemStack b = cont.getItem(lastTurn[1]);
                if (!a.is(b.getItem())) {
                    cont.setItem(lastTurn[0], faceDown());
                    cont.setItem(lastTurn[1], faceDown());
                }
                lastTurn[2] = 0;
            }
            cont.setItem(slot, named(faces[idx], faces[idx].getName(new ItemStack(faces[idx])).getString()));
            lastTurn[lastTurn[2]] = slot;
            lastTurn[2]++;
        });
        for (int i = 0; i < 60; i++) {
            context.waitTicks(5);
            boolean done = world.getServer().computeOnServer(s -> {
                for (int t : tiles) {
                    if (isFaceDown(openContainer.getItem(t))) {
                        return false;
                    }
                }
                return true;
            });
            if (done) {
                break;
            }
        }
        context.takeScreenshot("solv_09_superpairs_solved");
        boolean solved = world.getServer().computeOnServer(s -> {
            for (int t : tiles) {
                if (isFaceDown(openContainer.getItem(t))) {
                    return false;
                }
            }
            return true;
        });
        check(solved, "superpairs board not solved");
        // Optimal-ish: 8 tiles, 4 pairs; a memory player needs at most 2 clicks per tile.
        check(CLICKS.size() <= 16, "superpairs used too many clicks: " + CLICKS.size());
        log("superpairs ok (" + CLICKS.size() + " clicks)");
        closeScreen(context, world);
        context.runOnClient(mc -> m.setEnabled(false));
    }

    /** A hidden tile as Hypixel sends it (captured 2026-12-17): cyan stained glass, no lore. */
    static ItemStack faceDown() {
        return named(item("cyan_stained_glass"), "Click any button!");
    }

    static boolean isFaceDown(ItemStack s) {
        return s.is(item("cyan_stained_glass"));
    }

    static ItemStack lored(Item item, String name, String... lore) {
        ItemStack s = named(item, name);
        List<Component> lines = new ArrayList<>();
        for (String l : lore) {
            lines.add(Component.literal(l));
        }
        s.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(lines));
        return s;
    }

    /**
     * Chronomatron as captured on Hypixel: colours are stained glass (two slots stacked), a colour plays by turning
     * to terracotta for ~8 ticks; slot 4 "Round: N", slot 49 glowstone "Remember the pattern!" then a clock
     * "Timer: Ns". Rounds replay the whole sequence plus one; the last colour lights on the tick the clock appears,
     * and round 2+'s first colour lights on the tick "Remember" returns. Orange twice checks repeated colours.
     */
    private static void chronomatron(ClientGameTestContext context, TestSingleplayerContext world) {
        Module m = module("Auto Chronomatron");
        setNum(m, "Click Delay", 2);
        context.runOnClient(mc -> m.setEnabled(true));
        String[] names = {"Red", "Blue", "Lime", "Yellow", "Aqua", "Pink", "Green", "Cyan", "Orange", "Purple"};
        String[] ids = {"red", "blue", "lime", "yellow", "light_blue", "pink", "green", "cyan", "orange", "purple"};
        int[] tops = {11, 12, 13, 14, 15, 29, 30, 31, 32, 33};
        open(world, "Chronomatron (Metaphysical)", 6, cont -> {
            for (int i = 0; i < 54; i++) {
                cont.setItem(i, named(item("black_stained_glass_pane"), " "));
            }
            for (int c = 0; c < names.length; c++) {
                cont.setItem(tops[c], named(item(ids[c] + "_stained_glass"), names[c]));
                cont.setItem(tops[c] + 9, named(item(ids[c] + "_stained_glass"), names[c]));
            }
            cont.setItem(4, named(Items.BOOKSHELF, "Round: 1"));
            cont.setItem(49, named(Items.GLOWSTONE, "Remember the pattern!"));
        }, (cont, slot, button, input) -> { });
        int[] seq = {8, 1, 8}; // Orange, Blue, Orange
        for (int round = 1; round <= seq.length; round++) {
            int r = round;
            context.waitTicks(4);
            CLICKS.clear();
            for (int k = 0; k < r; k++) {
                int c = seq[k];
                boolean first = k == 0;
                boolean lastOne = k == r - 1;
                world.getServer().runOnServer(srv -> {
                    if (first) {
                        ItemStack book = named(Items.BOOKSHELF, "Round: " + r);
                        book.setCount(r);
                        openContainer.setItem(4, book);
                        openContainer.setItem(49, named(Items.GLOWSTONE, "Remember the pattern!"));
                    }
                    openContainer.setItem(tops[c], named(item(ids[c] + "_terracotta"), names[c]));
                    openContainer.setItem(tops[c] + 9, named(item(ids[c] + "_terracotta"), names[c]));
                    if (lastOne) {
                        ItemStack clock = named(Items.CLOCK, "Timer: " + (r + 2) + "s");
                        clock.setCount(r + 2);
                        openContainer.setItem(49, clock);
                    }
                });
                context.waitTicks(8);
                world.getServer().runOnServer(srv -> {
                    openContainer.setItem(tops[c], named(item(ids[c] + "_stained_glass"), names[c]));
                    openContainer.setItem(tops[c] + 9, named(item(ids[c] + "_stained_glass"), names[c]));
                });
                context.waitTicks(2);
            }
            context.waitTicks(r * 3 + 10);
            List<Integer> got = new ArrayList<>();
            for (int[] click : CLICKS) {
                got.add(click[0]);
            }
            List<Integer> want = new ArrayList<>();
            for (int k = 0; k < r; k++) {
                want.add(tops[seq[k]]);
            }
            check(got.equals(want), "chronomatron round " + r + " clicked " + got + " expected " + want);
        }
        log("chronomatron ok");
        closeScreen(context, world);
        context.runOnClient(mc -> m.setEnabled(false));
    }

    /**
     * Auto Experiments in the captured menus: the table (Chronomatron on cooldown, Ultrasequencer playable,
     * Superpairs waiting on add-ons) → Ultrasequencer; stakes (Metaphysical locked) → Transcendent;
     * "Experiment Over" → claim, never Decline. It enables the three solvers and turns them off again.
     */
    private static void experimentsFlow(ClientGameTestContext context, TestSingleplayerContext world) {
        Module m = module("Auto Experiments");
        setNum(m, "Menu Delay", 2);
        Module chrono = module("Auto Chronomatron");
        context.runOnClient(mc -> m.setEnabled(true));
        check(context.computeOnClient(mc -> chrono.isEnabled()), "auto experiments enables the solvers");
        open(world, "Experimentation Table", 6, cont -> {
            cont.setItem(22, lored(Items.PLAYER_HEAD, "Superpairs", "Main Experiment", "", "Charges: 3/3", "", "Play add-ons first!"));
            cont.setItem(29, lored(Items.PLAYER_HEAD, "Chronomatron", "Add-on Experiment", "", "Right-Click to practice!", "On cooldown!"));
            cont.setItem(33, lored(Items.PLAYER_HEAD, "Ultrasequencer", "Add-on Experiment", "", "Click to play!"));
            cont.setItem(49, named(Items.BARRIER, "Close"));
        }, (cont, slot, button, input) -> { });
        context.waitTicks(10);
        check(firstClick() == 33, "table: picked Ultrasequencer, clicked " + firstClick());
        open(world, "Ultrasequencer ➜ Stakes", 5, cont -> {
            cont.setItem(21, lored(item("orange_dye"), "Supreme Experiment", "Ultrasequencer", "", "Click to play!"));
            cont.setItem(22, lored(item("red_dye"), "Transcendent Experiment", "Ultrasequencer", "", "Click to play!"));
            cont.setItem(23, lored(item("magenta_dye"), "Metaphysical Experiment", "Ultrasequencer", "", "Requires: Enchanting XL"));
        }, (cont, slot, button, input) -> { });
        context.waitTicks(10);
        check(firstClick() == 22, "stakes: picked the highest unlocked tier, clicked " + firstClick());
        open(world, "Experiment Over", 3, cont -> {
            cont.setItem(11, lored(Items.PLAYER_HEAD, "Ultrasequencer", "Stakes: Metaphysical", "", "Click to claim rewards!"));
            cont.setItem(15, lored(Items.REDSTONE_BLOCK, "Decline", "Click to decline rewards!"));
        }, (cont, slot, button, input) -> { });
        context.waitTicks(10);
        check(firstClick() == 11 && CLICKS.stream().noneMatch(c -> c[0] == 15), "over: claimed and never declined " + firstClick());
        closeScreen(context, world);
        context.runOnClient(mc -> m.setEnabled(false));
        check(!context.computeOnClient(mc -> chrono.isEnabled()), "auto experiments turns its solvers off again");
        log("experiments flow ok");
    }

    /**
     * "Stop At Max Clicks": the stakes lore's "Series of N" / "Chain of N" (serum-aware) is the round count for the
     * maximum Superpairs clicks. Past it, the solver fails the round on purpose (one wrong click) so the game ends.
     * Ultrasequencer stops one round early (Hypixel off-by-one, as SkyHanni's alert).
     */
    private static void stopAtMaxClicks(ClientGameTestContext context, TestSingleplayerContext world) {
        Module ultra = module("Auto Ultrasequencer");
        Module chrono = module("Auto Chronomatron");
        setNum(ultra, "Click Delay", 2);
        setNum(chrono, "Click Delay", 2);
        context.runOnClient(mc -> {
            ultra.setEnabled(true);
            chrono.setEnabled(true);
        });
        open(world, "Ultrasequencer ➜ Stakes", 5, cont -> cont.setItem(22, lored(item("red_dye"), "Grand Experiment",
                "Ultrasequencer", "", "Rewards:", "Series of 2: +1 Click", "Series of 3: +2 Clicks", "", "Click to play!")), (cont, slot, button, input) -> { });
        context.waitTicks(5);
        int[] slots = {11, 24, 15};
        open(world, "Ultrasequencer (Grand)", 6, cont -> {
            for (int n = 1; n <= slots.length; n++) {
                cont.setItem(slots[n - 1], named(item("lime_dye"), String.valueOf(n)));
            }
            cont.setItem(4, named(Items.BOOKSHELF, "Experiment")); // no round on it, as on Hypixel
            cont.setItem(49, named(Items.GLOWSTONE, "Remember the pattern!"));
        }, (cont, slot, button, input) -> { });
        context.waitTicks(6);
        world.getServer().runOnServer(s -> openContainer.setItem(49, named(Items.CLOCK, "Timer: 10s")));
        context.waitTicks(20);
        check(CLICKS.size() == 1 && CLICKS.get(0)[0] == slots[2],
                "ultrasequencer at max clicks: one wrong click on the last number, got " + CLICKS.size() + " first " + firstClick());
        closeScreen(context, world);

        open(world, "Chronomatron ➜ Stakes", 5, cont -> cont.setItem(22, lored(item("red_dye"), "Grand Experiment",
                "Chronomatron", "", "Chain of 1: +1 Click", "", "Click to play!")), (cont, slot, button, input) -> { });
        context.waitTicks(5);
        open(world, "Chronomatron (Grand)", 6, cont -> {
            cont.setItem(11, named(item("red_stained_glass"), "Red"));
            cont.setItem(12, named(item("blue_stained_glass"), "Blue"));
            ItemStack book = named(Items.BOOKSHELF, "Round: 2");
            book.setCount(2);
            cont.setItem(4, book);
            cont.setItem(49, named(Items.GLOWSTONE, "Remember the pattern!"));
        }, (cont, slot, button, input) -> { });
        context.waitTicks(4);
        world.getServer().runOnServer(s -> openContainer.setItem(11, named(item("red_terracotta"), "Red")));
        context.waitTicks(6);
        world.getServer().runOnServer(s -> openContainer.setItem(11, named(item("red_stained_glass"), "Red")));
        context.waitTicks(2);
        world.getServer().runOnServer(s -> {
            openContainer.setItem(11, named(item("red_terracotta"), "Red"));
            openContainer.setItem(49, named(Items.CLOCK, "Timer: 5s"));
        });
        context.waitTicks(25);
        check(CLICKS.size() == 1 && CLICKS.get(0)[0] == 12,
                "chronomatron past its chain: one wrong click (Blue), got " + CLICKS.size() + " first " + firstClick());
        closeScreen(context, world);

        // No stakes menu seen for this tier: the wiki fallback (Metaphysical Ultrasequencer, no serums: series 9).
        int[] nine = {10, 11, 12, 13, 14, 19, 20, 21, 22};
        open(world, "Ultrasequencer (Metaphysical)", 6, cont -> {
            for (int n = 1; n <= nine.length; n++) {
                cont.setItem(nine[n - 1], named(item("lime_dye"), String.valueOf(n)));
            }
            cont.setItem(4, named(Items.BOOKSHELF, "Experiment"));
            cont.setItem(49, named(Items.GLOWSTONE, "Remember the pattern!"));
        }, (cont, slot, button, input) -> { });
        context.waitTicks(6);
        world.getServer().runOnServer(s -> openContainer.setItem(49, named(Items.CLOCK, "Timer: 10s")));
        context.waitTicks(20);
        check(CLICKS.size() == 1 && CLICKS.get(0)[0] == nine[8],
                "ultrasequencer wiki fallback: one wrong click on the last number, got " + CLICKS.size() + " first " + firstClick());
        closeScreen(context, world);
        context.runOnClient(mc -> {
            ultra.setEnabled(false);
            chrono.setEnabled(false);
        });
        log("stop at max clicks ok");
    }

    private static int firstClick() {
        return CLICKS.isEmpty() ? -1 : CLICKS.get(0)[0];
    }

    // ================================================================== helpers

    static void tellraw(TestSingleplayerContext world, String text) {
        world.getServer().runCommand("tellraw @a {\"text\":\"" + text.replace("\"", "\\\"") + "\"}");
    }

    /** Opens a fake Hypixel GUI for the player and waits for it on the client. */
    static void open(TestSingleplayerContext world, String title, int rows, Consumer<SimpleContainer> fill,
                     Reaction reaction) {
        CLICKS.clear();
        MenuType<?> type = switch (rows) {
            case 1 -> MenuType.GENERIC_9x1;
            case 2 -> MenuType.GENERIC_9x2;
            case 3 -> MenuType.GENERIC_9x3;
            case 4 -> MenuType.GENERIC_9x4;
            case 5 -> MenuType.GENERIC_9x5;
            default -> MenuType.GENERIC_9x6;
        };
        world.getServer().runOnServer(server -> {
            SimpleContainer cont = new SimpleContainer(rows * 9);
            fill.accept(cont);
            openContainer = cont;
            player(server).openMenu(new SimpleMenuProvider(
                    (id, inv, p) -> new FakeMenu(type, id, inv, cont, rows, reaction), Component.literal(title)));
        });
        world.getConnection().waitForClientboundPackets();
    }

    static void closeScreen(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> player(server).closeContainer());
        world.getConnection().waitForClientboundPackets();
        context.waitTicks(3);
    }

    static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().get(0);
    }

    static void fillBorder(Container c, int size) {
        for (int i = 0; i < size; i++) {
            int r = i / 9;
            int col = i % 9;
            if (r == 0 || r == size / 9 - 1 || col == 0 || col == 8) {
                c.setItem(i, named(item("black_stained_glass_pane"), " "));
            }
        }
    }

    static ItemStack paneStack(String color) {
        return new ItemStack(item(color + "_stained_glass_pane"));
    }

    /** An item by registry path (coloured items are not plain {@code Items} fields on every version). */
    static Item item(String path) {
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(
                net.minecraft.resources.Identifier.withDefaultNamespace(path));
    }

    static ItemStack named(Item item, String name) {
        ItemStack s = new ItemStack(item);
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return s;
    }

    static ItemStack glint(ItemStack s) {
        s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return s;
    }

    static Module module(String name) {
        for (Module m : ModuleManager.getModules()) {
            if (m.getName().equals(name)) {
                return m;
            }
        }
        throw new AssertionError("module not registered: " + name);
    }

    static Setting<?> setting(Module m, String name) {
        for (Setting<?> s : m.getSettings()) {
            if (s.getName().equals(name)) {
                return s;
            }
        }
        throw new AssertionError(m.getName() + " has no setting " + name);
    }

    static void set(Module m, String name, boolean value) {
        ((BooleanSetting) setting(m, name)).set(value);
    }

    static void set(Module m, String name, int modeIndex) {
        ((ModeSetting) setting(m, name)).set(modeIndex);
    }

    static void setNum(Module m, String name, double value) {
        ((NumberSetting) setting(m, name)).set(value);
    }

    static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }

    static void log(String s) {
        System.out.println("[solvers-gametest] " + s);
    }
}
