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
    private static final Pattern TELEPORT_AHEAD = Pattern.compile("Teleport (\\d+)\\s+blocks?\\s+ahead");
    private static final Pattern UP_TO = Pattern.compile("up\\s+to\\s+(\\d+)\\s+blocks?");
    private static final Pattern MANA_COST = Pattern.compile("Mana Cost:\\s+([\\d,]+)");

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
        // Read as whole sections: a long line is broken anywhere, as in "up" / "to 61 blocks away.".
        StringBuilder instant = new StringBuilder();
        StringBuilder ether = new StringBuilder();
        StringBuilder section = null;
        for (String raw : lore) {
            String line = HypixelUtil.strip(raw).trim();
            if (line.startsWith("Ability:")) {
                section = line.contains("Ether Transmission") ? ether : line.contains("Instant Transmission") ? instant : null;
            } else if (section != null) {
                section.append(line).append(' ');
            }
        }
        int iRange = number(TELEPORT_AHEAD, instant);
        int iMana = number(MANA_COST, instant);
        int eRange = number(UP_TO, ether);
        int eMana = number(MANA_COST, ether);
        if (iRange == 0 && eRange == 0) {
            return null;
        }
        return new TeleportItem(slot, iRange, iMana, eRange, eMana);
    }

    /** The number {@code what} finds in {@code text}, 0 when it isn't there. */
    private static int number(Pattern what, CharSequence text) {
        Matcher m = what.matcher(text);
        return m.find() ? Integer.parseInt(m.group(1).replace(",", "")) : 0;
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
        io.github.bogdanvelicu.kelpie.util.client.ActionRecorder.changed("path", "teleport item", best == null ? "none"
                : "teleports " + best.instantRange + " blocks for " + best.instantMana + " mana, etherwarps "
                        + (best.hasEtherwarp() ? best.etherRange + " blocks for " + best.etherMana : "not at all"));
        return best;
    }
}
