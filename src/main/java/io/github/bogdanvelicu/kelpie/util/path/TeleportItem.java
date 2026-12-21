package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A teleport item on the hotbar (Aspect of the End / Void and the like) and what its abilities do, read from
 * the lore so Tuned Transmission and mana reductions are already counted:
 * <ul>
 *   <li><b>Instant Transmission</b> (right-click): "Teleport 12 blocks ahead of you…", then "Mana Cost: 45".</li>
 *   <li><b>Ether Transmission</b> (sneak + right-click; Etherwarp merged into an Aspect of the Void):
 *       "Teleport to your targeted block up to 61 blocks away.", then its own "Mana Cost".</li>
 * </ul>
 *
 * @param slot           hotbar slot
 * @param instantRange   blocks moved by Instant Transmission, 0 if the item has none
 * @param instantMana    its mana cost
 * @param etherRange     Etherwarp reach, 0 if not merged
 * @param etherMana      its mana cost
 */
public record TeleportItem(int slot, int instantRange, int instantMana, int etherRange, int etherMana) {
    private static final Pattern TELEPORT_AHEAD = Pattern.compile("Teleport (\\d+) blocks? ahead");
    private static final Pattern UP_TO = Pattern.compile("up to (\\d+) blocks?");
    private static final Pattern MANA_COST = Pattern.compile("Mana Cost: ([\\d,]+)");

    public boolean hasEtherwarp() {
        return etherRange > 0;
    }

    public boolean hasInstant() {
        return instantRange > 0;
    }

    /**
     * Reads the abilities from lore lines (formatting already stripped). Each "Mana Cost" belongs to the ability
     * section it follows. Returns null when the lore has neither ability.
     */
    public static TeleportItem parse(int slot, List<String> lore) {
        int iRange = 0;
        int iMana = 0;
        int eRange = 0;
        int eMana = 0;
        String section = "";
        for (String raw : lore) {
            String line = HypixelUtil.strip(raw).trim();
            if (line.startsWith("Ability:")) {
                section = line.contains("Ether Transmission") ? "ether"
                        : line.contains("Instant Transmission") ? "instant" : "other";
                continue;
            }
            Matcher m;
            if (section.equals("instant") && iRange == 0 && (m = TELEPORT_AHEAD.matcher(line)).find()) {
                iRange = Integer.parseInt(m.group(1));
            } else if (section.equals("ether") && eRange == 0 && (m = UP_TO.matcher(line)).find()) {
                eRange = Integer.parseInt(m.group(1));
            } else if ((m = MANA_COST.matcher(line)).find()) {
                int cost = Integer.parseInt(m.group(1).replace(",", ""));
                if (section.equals("instant")) {
                    iMana = cost;
                } else if (section.equals("ether")) {
                    eMana = cost;
                }
            }
        }
        if (iRange == 0 && eRange == 0) {
            return null;
        }
        return new TeleportItem(slot, iRange, iMana, eRange, eMana);
    }

    /** The best teleport item on the hotbar (Etherwarp first, then the longest Instant Transmission), or null. */
    public static TeleportItem find() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            return null;
        }
        TeleportItem best = null;
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.isEmpty()) {
                continue;
            }
            String name = ItemUtil.name(s).toLowerCase(Locale.ROOT);
            if (!name.contains("aspect of the") && !name.contains("transmission")) {
                continue;
            }
            TeleportItem t = parse(i, ItemUtil.lore(s));
            if (t != null && (best == null || t.etherRange > best.etherRange
                    || (t.etherRange == best.etherRange && t.instantRange > best.instantRange))) {
                best = t;
            }
        }
        return best;
    }
}
