package io.github.bogdanvelicu.kelpie.modules.slayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the hotbar has for the fight, by Skyblock id and lore. Nothing is set by the player: the slots are looked up when
 * the fight begins and when they change.
 *
 * @param bow     slot of a shortbow Endermen can be hit with, or -1
 * @param melee   slot of the katana, else of what the player held at the start
 * @param katana  whether that is a katana
 * @param soulcry its ability, or null
 * @param wand    heals over time, or null
 * @param burst   heals at once, or null
 * @param orb     a power orb that gives mana, or null
 */
record Loadout(int bow, int melee, boolean katana, Ability soulcry, Ability wand, Ability burst, Ability orb) {
    /**
     * A right click ability as its lore describes it.
     *
     * @param mana     what it costs, or below 0 the share of all mana in percent
     * @param cooldown ms between two uses
     * @param lasts    ms it goes on working
     * @param charges  uses before it has to recharge, or 0
     * @param recharge ms for one of them
     * @param range    blocks it reaches
     * @param soulflow whether it takes Soulflow
     * @param vitality the Vitality it costs
     */
    record Ability(int slot, String id, int mana, long cooldown, long lasts, int charges, long recharge, double range,
                   boolean soulflow, int vitality) {
        Ability(int slot, String id, int mana, long cooldown, long lasts, int charges, long recharge, double range, boolean soulflow) {
            this(slot, id, mana, cooldown, lasts, charges, recharge, range, soulflow, 0);
        }

        int manaOf(int max) {
            return mana >= 0 ? mana : max * -mana / 100;
        }
    }

    /** An item of the hotbar; lore without colours. */
    record Item(int slot, String id, String name, List<String> lore) {
    }

    /** Endermen dodge every other arrow. Best first. */
    private static final List<String> BOWS = List.of("TERMINATOR", "JUJU_SHORTBOW");
    private static final List<String> KATANAS = List.of("ATOMSPLIT_KATANA", "VORPAL_KATANA", "VOIDEDGE_KATANA", "VOIDWALKER_KATANA");
    private static final List<String> WANDS = List.of("WAND_OF_ATONEMENT", "WAND_OF_RESTORATION", "WAND_OF_MENDING", "WAND_OF_HEALING");
    private static final List<String> BURSTS = List.of("FLORID_ZOMBIE_SWORD", "ORNATE_ZOMBIE_SWORD", "ZOMBIE_SWORD");
    private static final List<String> ORBS = List.of("PLASMAFLUX_POWER_ORB", "OVERFLUX_POWER_ORB", "MANA_FLUX_POWER_ORB");

    /** Healing at once again before the last heal is seen would be a waste: no more than one instant heal in this long (ms). */
    private static final long BURST_GAP = 1_000;

    private static final Pattern MANA = Pattern.compile("Mana Cost: ([\\d,]+)(%?)");
    private static final Pattern VITALITY = Pattern.compile("Vitality Cost: ([\\d,]+)");
    private static final Pattern COOLDOWN = Pattern.compile("Cooldown: ([\\d.]+)s");
    private static final Pattern LASTS = Pattern.compile("for ([\\d.]+)s\\b");
    private static final Pattern CHARGES = Pattern.compile("Charges: (\\d+) ?/ ?([\\d.]+)s");
    private static final Pattern RANGE = Pattern.compile("within (\\d+) blocks");

    static Loadout read(List<Item> hotbar, int held) {
        Item bow = best(hotbar, BOWS, "short ?bow", null);
        Item katana = best(hotbar, KATANAS, "katana", null);
        Item cry = katana != null && says(katana, "soulcry") ? katana : null;
        return new Loadout(bow == null ? -1 : bow.slot, katana == null ? held : katana.slot, katana != null,
                cry == null ? null : ability(cry, "soulcry", 200, 4_000, 4_000, 0),
                ability(best(hotbar, WANDS, "wand of ", "heal"), "heal", 0, 1_000, 6_000, 0),
                ability(best(hotbar, BURSTS, "zombie sword", "heal"), "heal", 0, BURST_GAP, 0, 0),
                ability(best(hotbar, ORBS, "power orb", "mana"), "", -50, 0, 60_000, 18));
    }

    /** The first of {@code ids} there is; else an item with that name whose lore has {@code word}. */
    private static Item best(List<Item> hotbar, List<String> ids, String name, String word) {
        for (String id : ids) {
            for (Item i : hotbar) {
                if (i.id.equals(id) || i.id.equals("STARRED_" + id)) {
                    return i;
                }
            }
        }
        Pattern named = Pattern.compile(name);
        for (Item i : hotbar) {
            if (i.id.isEmpty() && named.matcher(i.name.toLowerCase(Locale.ROOT)).find() && (word == null || says(i, word))) {
                return i;
            }
        }
        return null;
    }

    private static boolean says(Item i, String word) {
        return i.lore.stream().anyMatch(l -> l.toLowerCase(Locale.ROOT).contains(word));
    }

    /** The ability whose title has {@code title} in it (else all of the lore), with what is known of it where the lore says nothing. */
    private static Ability ability(Item i, String title, int mana, long cooldown, long lasts, double range) {
        if (i == null) {
            return null;
        }
        List<String> part = new ArrayList<>();
        boolean in = false;
        for (String l : i.lore) {
            if (l.contains("Ability:")) {
                in = l.toLowerCase(Locale.ROOT).contains(title);
            }
            if (in) {
                part.add(l);
            }
        }
        String text = String.join(" ", part.isEmpty() ? i.lore : part);
        Matcher m = MANA.matcher(text);
        if (m.find()) {
            mana = Integer.parseInt(m.group(1).replace(",", "")) * (m.group(2).isEmpty() ? 1 : -1);
        }
        m = COOLDOWN.matcher(text);
        if (m.find()) {
            cooldown = ms(m.group(1));
        }
        m = LASTS.matcher(text);
        if (lasts > 0 && m.find()) {
            lasts = ms(m.group(1));
        }
        m = CHARGES.matcher(text);
        boolean charged = m.find();
        int charges = charged ? Integer.parseInt(m.group(1)) : 0;
        long recharge = charged ? ms(m.group(2)) : 0;
        m = RANGE.matcher(text);
        if (range > 0 && m.find()) {
            range = Double.parseDouble(m.group(1));
        }
        m = VITALITY.matcher(text);
        int vitality = m.find() ? Integer.parseInt(m.group(1).replace(",", "")) : 0;
        return new Ability(i.slot, i.id, mana, cooldown, lasts, charges, recharge, range, text.contains("Soulflow Cost"), vitality);
    }

    private static long ms(String seconds) {
        return Math.round(Double.parseDouble(seconds) * 1000);
    }
}
