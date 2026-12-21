package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Small reads the mining macros share: the mining tool on the hotbar, the Glacite cold meter, the
 * pickaxe-ability cooldown chat and death messages.
 */
public final class MiningCommon {
    private MiningCommon() {
    }

    /** Name fragments of Skyblock mining tools (vanilla pickaxes count too). */
    static final String[] TOOL_NAMES = {"Drill", "Pickaxe", "Pickonimbus", "Bingonimbus", "Gemstone Gauntlet", "Gauntlet"};

    static final Pattern COLD = Pattern.compile("Cold: ?-?(\\d+)");
    static final Pattern ABILITY_READY = Pattern.compile("^(.+) is now available!$");
    static final Pattern ABILITY_USED = Pattern.compile("^You used your (.+) Pickaxe Ability!$");

    static final Pattern BREAKING_POWER = Pattern.compile("Breaking Power (\\d+)");
    static final Pattern MINING_SPEED = Pattern.compile("^Mining Speed: \\+?([\\d,]+)");
    static final Pattern FUEL = Pattern.compile("^Fuel: ([\\d,]+)/");
    static final Pattern NEED_POWER = Pattern.compile("You need a tool with a Breaking Power of (\\d+)");

    /** A mining tool on the hotbar as its lore describes it; {@code fuel} is -1 for tools without fuel. */
    public record Tool(int slot, int speed, int power, int fuel) {
    }

    /** Breaking Power the server last asked for ("You need a tool with a Breaking Power of N"); 0 = none yet. */
    private static int neededPower;
    private static final java.util.List<Runnable> NEED_LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    static {
        io.github.bogdanvelicu.kelpie.util.event.ChatListener.register((text, raw, overlay) -> {
            Matcher m = NEED_POWER.matcher(text);
            if (!overlay && m.find()) {
                int need = Integer.parseInt(m.group(1));
                if (need > neededPower) {
                    neededPower = need;
                    NEED_LISTENERS.forEach(Runnable::run);
                }
            }
        });
        io.github.bogdanvelicu.kelpie.util.event.WorldListener.onChange(() -> neededPower = 0);
    }

    /** Runs when the server says the held tool is too weak, so a macro can pick again ({@link #toolSlot}). */
    public static void onToolTooWeak(Runnable r) {
        NEED_LISTENERS.add(r);
    }

    /**
     * The best mining tool on the hotbar, or -1: the fastest (lore "Mining Speed") among the tools with fuel left and
     * at least the Breaking Power the server last asked for, then the strongest. Nothing to configure: whatever the
     * player carries, the macro holds the one a player would.
     */
    public static int toolSlot() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return -1;
        }
        java.util.List<Tool> tools = new java.util.ArrayList<>();
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (isTool(s)) {
                tools.add(read(i, ItemUtil.lore(s)));
            }
        }
        return best(tools, neededPower);
    }

    /**
     * A tool in the main inventory that would be picked over everything on the hotbar ({@link #best}), and where it
     * goes: {inventory slot (9-35), hotbar slot}, the hotbar slot being the hotbar's best tool (swapped out to the
     * inventory) or else an empty one. Null when the hotbar already holds the best tool, or there is no room.
     */
    public static int[] upgrade() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return null;
        }
        java.util.List<Tool> hotbar = new java.util.ArrayList<>();
        java.util.List<Tool> main = new java.util.ArrayList<>();
        int empty = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (isTool(s)) {
                (i < 9 ? hotbar : main).add(read(i, ItemUtil.lore(s)));
            } else if (i < 9 && s.isEmpty() && empty < 0) {
                empty = i;
            }
        }
        return upgrade(hotbar, main, empty, neededPower);
    }

    static int[] upgrade(java.util.List<Tool> hotbar, java.util.List<Tool> main, int emptyHotbar, int minPower) {
        java.util.List<Tool> all = new java.util.ArrayList<>(hotbar);
        all.addAll(main);
        int pick = best(all, minPower);
        if (pick < 9) {
            return null;
        }
        int to = best(hotbar, minPower);
        if (to < 0) {
            to = emptyHotbar;
        }
        return to < 0 ? null : new int[] {pick, to};
    }

    /**
     * Moves {@code move} ({@link #upgrade}) the way a player does: opens the inventory, swaps the tool onto the hotbar
     * slot with its number key, and closes it.
     */
    public static io.github.bogdanvelicu.kelpie.util.input.InputSequence fetch(Object owner, int[] move) {
        return io.github.bogdanvelicu.kelpie.util.input.InputSequence.of(owner)
                .run(() -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player != null) {
                        mc.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                    }
                })
                .waitTicks(4)
                .swapSlot(move[0], move[1])
                .waitTicks(3)
                .closeContainer()
                .start();
    }

    /** {@code slot}'s tool from its lore lines (formatting stripped); unknown stats are 0. */
    static Tool read(int slot, java.util.List<String> lore) {
        int speed = 0, power = 0, fuel = -1;
        for (String line : lore) {
            String t = line.trim();
            Matcher m = MINING_SPEED.matcher(t);
            if (m.find()) {
                speed = Math.max(speed, Integer.parseInt(m.group(1).replace(",", "")));
            }
            m = BREAKING_POWER.matcher(t);
            if (m.find()) {
                power = Math.max(power, Integer.parseInt(m.group(1)));
            }
            m = FUEL.matcher(t);
            if (m.find()) {
                fuel = Integer.parseInt(m.group(1).replace(",", ""));
            }
        }
        return new Tool(slot, speed, power, fuel);
    }

    /**
     * The slot to hold among {@code tools}: drills out of fuel are left out, then the tools strong enough for
     * {@code minPower} (all of them when none is, so the player still gets the strongest), fastest first, then strongest,
     * then the leftmost; -1 when there are none.
     */
    static int best(java.util.List<Tool> tools, int minPower) {
        java.util.List<Tool> usable = tools.stream().filter(t -> t.fuel() != 0).toList();
        if (usable.isEmpty()) {
            usable = tools;
        }
        boolean anyStrong = usable.stream().anyMatch(t -> t.power() >= minPower);
        Tool best = null;
        for (Tool t : usable) {
            if (anyStrong && t.power() < minPower) {
                continue;
            }
            if (best == null || t.speed() > best.speed() || (t.speed() == best.speed() && t.power() > best.power())) {
                best = t;
            }
        }
        return best == null ? -1 : best.slot();
    }

    static boolean isTool(ItemStack s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        String id = ItemUtil.vanillaId(s);
        if (id != null && id.endsWith("_pickaxe")) {
            return true;
        }
        String name = ItemUtil.name(s);
        for (String t : TOOL_NAMES) {
            if (name.contains(t)) {
                return true;
            }
        }
        return false;
    }

    /** The hotbar slot whose item name contains {@code fragment} (case-insensitive), or -1. */
    public static int hotbarSlot(String fragment) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || fragment == null) {
            return -1;
        }
        String f = fragment.toLowerCase(Locale.ROOT);
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (!s.isEmpty() && ItemUtil.name(s).toLowerCase(Locale.ROOT).contains(f)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * A hotbar slot that does nothing on a right click: an empty one, else an item with no right-click ability (no
     * teleport, pickaxe ability or rod). Clicking an NPC with it can never teleport or fire an ability when the click
     * misses. -1 when every slot has one.
     */
    public static int plainHandSlot() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return -1;
        }
        for (int i = 0; i < 9; i++) {
            if (p.getInventory().getItem(i).isEmpty()) {
                return i;
            }
        }
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.getInventory().getItem(i);
            String name = ItemUtil.name(s);
            boolean ability = ItemUtil.lore(s).stream().anyMatch(l -> l.contains("RIGHT CLICK") || l.contains("Right-click")
                    || l.contains("Right click"));
            if (!ability && !isTool(s) && !name.contains("Rod") && !name.contains("Aspect of the") && quietOnUse(s)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Whether a right click with {@code s} does nothing in vanilla either: no use animation (a bow draws, food is
     * eaten, a shield is raised), nothing thrown, placed or cast, and not the SkyBlock Menu
     * (clicks at the Emissary that missed drew the bow).
     */
    static boolean quietOnUse(ItemStack s) {
        if (s.getUseAnimation() != net.minecraft.world.item.ItemUseAnimation.NONE) {
            return false;
        }
        var item = s.getItem();
        if (item instanceof net.minecraft.world.item.BlockItem || item instanceof net.minecraft.world.item.ProjectileItem
                || item instanceof net.minecraft.world.item.FishingRodItem || item instanceof net.minecraft.world.item.SpawnEggItem
                || item instanceof net.minecraft.world.item.EnderEyeItem
                || s.has(net.minecraft.core.component.DataComponents.CONSUMABLE)) {
            return false;
        }
        return !ItemUtil.name(s).contains("SkyBlock Menu");
    }

    /** The Glacite Tunnels cold meter from the sidebar ("Cold: -23❄") as a positive number, 0 when absent. */
    public static int cold() {
        for (String line : HypixelUtil.sidebarLines()) {
            Matcher m = COLD.matcher(line);
            if (m.find()) {
                return Integer.parseInt(m.group(1));
            }
        }
        return 0;
    }

    /** "☠ You were killed by …" / "☠ You died …" (and the plain "You died!"). */
    public static boolean isDeath(String text) {
        String t = text.trim();
        return t.startsWith("☠ You ") || t.equals("You died!");
    }

    /** The name of the ability that just came off cooldown, or null. */
    public static String abilityReady(String text) {
        Matcher m = ABILITY_READY.matcher(text.trim());
        return m.matches() ? m.group(1) : null;
    }

    public static boolean abilityUsed(String text) {
        return ABILITY_USED.matcher(text.trim()).matches() || text.contains("Your pickaxe ability is on cooldown")
                || text.contains("This ability is on cooldown");
    }
}
