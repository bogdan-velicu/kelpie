package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.path.TeleportItem;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A weapon on the hotbar and how it is fought with, read from its lore ({@link #parse}).
 *
 * @param slot         hotbar slot, 0 to 8
 * @param id           SkyBlock item id ("JUJU_SHORTBOW"), or the item's name when it has none
 * @param name         name as shown, for messages
 * @param style        how to fight with it
 * @param shortbow     shoots on each click, without drawing
 * @param shotCooldown ticks between a shortbow's shots before attack speed ("Shot Cooldown: 0.5s")
 * @param attackSpeed  the item's own Attack Speed, percent
 * @param hurtsEndermen whether its hits count on Endermen (most arrows make them teleport away)
 * @param ability      the right-click ability that makes it a {@link Style#MAGE} weapon, else null
 */
public record Weapon(int slot, String id, String name, Style style, boolean shortbow, int shotCooldown, int attackSpeed,
                     boolean hurtsEndermen, Ability ability) {
    /** How a weapon is fought with. Casting is only recognised so far: {@link Attack#with} left-clicks with it. */
    public enum Style { MELEE, BOW, MAGE }

    /** A right-click ability: what it costs (mana) and how long until it can be cast again (ticks). */
    public record Ability(String name, int mana, int cooldown) {
    }

    /** A shortbow without a "Shot Cooldown" line shoots this often (ticks). */
    static final int DEFAULT_SHOT_COOLDOWN = 10;
    /** Shots never come closer together than this (ticks): 100% attack speed, the most that counts. */
    static final int FASTEST_SHOT = 4;

    /** The last line of an item: rarity, "DUNGEON" or "SLAYER", and type; a recombobulated item has a scrambled letter on each side. */
    private static final Pattern TYPE = Pattern.compile("^(?:\\S )?(?:SHINY )?(?:COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHIC"
            + "|DIVINE|ULTIMATE|VERY SPECIAL|SPECIAL|ADMIN)(?: DUNGEON| SLAYER)?((?: [A-Z]{2,})*)(?: \\S)?$");
    private static final Set<String> MELEE_TYPES = Set.of("SWORD", "LONGSWORD");
    private static final Pattern ABILITY = Pattern.compile("^Ability: (.+?)\\s+RIGHT CLICK$");
    private static final Pattern MANA_COST = Pattern.compile("^Mana Cost: ([\\d,]+)");
    private static final Pattern COOLDOWN = Pattern.compile("^Cooldown: ([\\d.]+)s");
    private static final Pattern SHOT_COOLDOWN = Pattern.compile("^Shot Cooldown: ([\\d.]+)s");
    private static final Pattern STAT = Pattern.compile("^(Strength|Intelligence|(?:Bonus )?Attack Speed): \\+?([\\d,]+)");

    /** The weapon {@code stack} in {@code slot} is, or null when it is none. */
    public static Weapon of(int slot, ItemStack stack) {
        return stack == null || stack.isEmpty() ? null : parse(slot, idOf(stack), ItemUtil.name(stack), ItemUtil.lore(stack));
    }

    /** What an item is remembered by: its SkyBlock id, or its name without one. */
    static String idOf(ItemStack stack) {
        String id = ItemUtil.skyblockId(stack);
        return id.isEmpty() ? ItemUtil.name(stack) : id;
    }

    /**
     * Reads a weapon from its lore lines (formatting stripped). Null when the type on the last line is not a weapon's
     * (tools, fishing rods, wands, the Royal Pigeon) or the item teleports (Aspect of the End and Void are swords by type).
     *
     * <p>Telling a mage's weapon from a sword with an ability is a heuristic: the ability costs mana and deals damage,
     * and the weapon gives at least as much Intelligence as Strength.
     */
    static Weapon parse(int slot, String id, String name, List<String> lore) {
        String type = type(lore);
        boolean bow = type.equals("BOW");
        if (!bow && !MELEE_TYPES.contains(type) || TeleportItem.parse(slot, lore) != null) {
            return null;
        }
        boolean shortbow = false, endermen = !bow, damaging = false;
        int shot = DEFAULT_SHOT_COOLDOWN, strength = 0, intelligence = 0, speed = 0;
        Ability ability = null;
        String section = null;
        int mana = 0, cooldown = 0;
        boolean hurts = false;
        for (String raw : lore) {
            String line = raw.trim();
            Matcher m;
            if (line.startsWith("Shortbow:")) {
                shortbow = true;
            } else if (line.toLowerCase(Locale.ROOT).contains("can damage endermen")) {
                endermen = true;
            } else if ((m = SHOT_COOLDOWN.matcher(line)).find()) {
                shot = ticks(m.group(1));
            } else if (section == null && (m = STAT.matcher(line)).find()) {
                int v = Integer.parseInt(m.group(2).replace(",", ""));
                switch (m.group(1)) {
                    case "Strength" -> strength = v;
                    case "Intelligence" -> intelligence = v;
                    default -> speed = v;
                }
            }
            if (line.startsWith("Ability:") || line.isEmpty()) {
                if (ability == null && section != null && mana > 0 && hurts) {
                    ability = new Ability(section, mana, cooldown);
                }
                m = ABILITY.matcher(line);
                section = m.matches() ? m.group(1) : null;
                mana = 0;
                cooldown = 0;
                hurts = false;
            } else if (section != null) {
                hurts |= line.toLowerCase(Locale.ROOT).contains("damage");
                if ((m = MANA_COST.matcher(line)).find()) {
                    mana = Integer.parseInt(m.group(1).replace(",", ""));
                } else if ((m = COOLDOWN.matcher(line)).find()) {
                    cooldown = ticks(m.group(1));
                }
            }
        }
        boolean mage = !bow && ability != null && intelligence >= strength;
        return new Weapon(slot, id, name, bow ? Style.BOW : mage ? Style.MAGE : Style.MELEE, bow && shortbow, shot, speed,
                endermen, mage ? ability : null);
    }

    /** The item type on the lore's last line that has one ("SWORD", "FISHING ROD"); "" for none. */
    static String type(List<String> lore) {
        for (int i = lore.size() - 1; i >= 0; i--) {
            Matcher m = TYPE.matcher(lore.get(i).trim());
            if (m.matches()) {
                return m.group(1).trim();
            }
        }
        return "";
    }

    private static int ticks(String seconds) {
        return (int) Math.round(Double.parseDouble(seconds) * 20);
    }

    /**
     * Ticks between a shortbow's shots at {@code attackSpeed} percent: 9 without any and 4 at 100, for the usual 0.5 s
     * cooldown.
     */
    int shotGap(int attackSpeed) {
        double gap = shotCooldown / (1 + Math.clamp(attackSpeed, 0, 100) / 100.0);
        return Math.max(FASTEST_SHOT, (int) Math.ceil(gap - 1e-9) - 1);
    }

    /** Whether hits with it count on {@code target}: only some bows hurt Endermen. */
    public boolean canHurt(Entity target) {
        return hurtsEndermen || target.getType() != EntityTypes.ENDERMAN;
    }

    /** Selects its hotbar slot; true once it is the one held. */
    public boolean hold() {
        return InputManager.selectedHotbar() == slot || InputManager.selectHotbar(slot);
    }

    Weapon inSlot(int other) {
        return other == slot ? this
                : new Weapon(other, id, name, style, shortbow, shotCooldown, attackSpeed, hurtsEndermen, ability);
    }
}
