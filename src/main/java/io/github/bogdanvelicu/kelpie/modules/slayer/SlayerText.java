package io.github.bogdanvelicu.kelpie.modules.slayer;

import io.github.bogdanvelicu.kelpie.util.record.MobTag;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The fixed parts of what Hypixel writes about slayer quests: over mobs, in chat and on the sidebar. Colours are stripped. */
final class SlayerText {
    static final String BOSS = "Voidgloom Seraph";
    /** What comes in place of a normal mob at tiers III and IV, the most worth first. */
    static final List<String> MINIBOSSES = List.of("Voidcrazed Maniac", "Voidling Radical", "Voidling Devotee");
    /** The Endermen of the Void Sepulture. */
    static final List<String> MOBS = List.of("Voidling Extremist", "Voidling Fanatic");

    private static final Pattern TIER = Pattern.compile(BOSS + " (IV|III|II|I)\\b");
    private static final Pattern HITS = Pattern.compile("([\\d,]+)\\s*Hits?\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEALTH = Pattern.compile("\\s([\\d.,]+)([kKmMbB]?)\\s*\\P{Alnum}*$");
    private static final Pattern OWNER = Pattern.compile("Spawned by:?\\s*(?:\\[[^]]*]\\s*)?(\\w+)|(\\w+)'s? SLAYER BOSS", Pattern.CASE_INSENSITIVE);
    private static final Pattern MINIBOSS = Pattern.compile("MINIBOSS! An? (.+?) spawned!");

    /** The health (hit points) of each tier's boss. */
    private static final double[] HEALTH_OF = {300e3, 12e6, 50e6, 210e6};
    /** Slayer experience a boss gives. */
    private static final int[] XP = {5, 25, 100, 500};

    /** What the boss's name tag says: hits left on its shield or -1, or its share of health left (0 to 1) or -1. */
    record Tag(int hits, double health) {
    }

    private SlayerText() {
    }

    static boolean isBoss(String text) {
        return text.contains(BOSS);
    }

    static boolean isMiniboss(String text) {
        return MINIBOSSES.stream().anyMatch(text::contains);
    }

    /** An ordinary Enderman of the Void Sepulture. */
    static boolean isMob(String text) {
        return MOBS.stream().anyMatch(text::contains);
    }

    /** Whether a mob's tag shows no health left: it still falls over for most of a second. */
    static boolean dead(String text) {
        MobTag tag = MobTag.parse(text);
        return tag != null && tag.maxHealth() > 0 && tag.health() <= 0;
    }

    /** 1 to 4, or 0 when {@code text} names no Voidgloom Seraph with a tier. */
    static int tier(String text) {
        Matcher m = TIER.matcher(text);
        return !m.find() ? 0 : switch (m.group(1)) {
            case "I" -> 1;
            case "II" -> 2;
            case "III" -> 3;
            default -> 4;
        };
    }

    /** The boss's tag; both parts -1 when it says neither. */
    static Tag tag(String text) {
        Matcher h = HITS.matcher(text);
        if (h.find()) {
            return new Tag(Integer.parseInt(h.group(1).replace(",", "")), -1);
        }
        MobTag full = MobTag.parse(text);
        if (full != null && full.maxHealth() > 0) {
            return new Tag(-1, (double) full.health() / full.maxHealth());
        }
        Matcher m = HEALTH.matcher(text);
        int tier = tier(text);
        if (tier > 0 && m.find()) {
            return new Tag(-1, Math.min(1, number(m.group(1), m.group(2)) / HEALTH_OF[tier - 1]));
        }
        return new Tag(-1, -1);
    }

    /** The player whose boss it is, by a line "Spawned by: Somebody" or "Somebody's SLAYER BOSS"; null for any other. For comparing in memory only. */
    static String owner(String text) {
        Matcher m = OWNER.matcher(text);
        return !m.find() ? null : m.group(1) != null ? m.group(1) : m.group(2);
    }

    /** The miniboss a chat line says has spawned, or null. */
    static String miniboss(String chat) {
        Matcher m = MINIBOSS.matcher(chat);
        return m.find() ? m.group(1) : null;
    }

    /** This share of the health of a tier's boss, as its tag would say it: "175M"; "" for an unknown tier. */
    static String health(int tier, double share) {
        if (tier < 1 || tier > 4) {
            return "";
        }
        double h = share * HEALTH_OF[tier - 1];
        return h >= 1e6 ? String.format(Locale.ROOT, "%.0fM", h / 1e6) : String.format(Locale.ROOT, "%.0fk", h / 1e3);
    }

    /** {@code text} with nothing left of the names in it, for the log: letters are x, digits 0. */
    static String masked(String text) {
        return text.replaceAll("\\p{L}", "x").replaceAll("\\p{N}", "0");
    }

    static int xp(int tier) {
        return tier < 1 || tier > 4 ? 0 : XP[tier - 1];
    }

    static String roman(int tier) {
        return tier < 1 || tier > 4 ? "?" : List.of("I", "II", "III", "IV").get(tier - 1);
    }

    /** "22,000", "6.6k", "1.5M". */
    static double number(String digits, String unit) {
        double n;
        try {
            n = Double.parseDouble(digits.replace(",", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
        return n * switch (unit.toLowerCase(Locale.ROOT)) {
            case "k" -> 1e3;
            case "m" -> 1e6;
            case "b" -> 1e9;
            default -> 1;
        };
    }
}
