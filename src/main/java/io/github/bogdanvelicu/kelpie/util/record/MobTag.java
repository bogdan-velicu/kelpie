package io.github.bogdanvelicu.kelpie.util.record;

import java.util.Collection;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What a SkyBlock mob's nametag says: {@code [Lv67] Automaton 15,000/15,000❤}. */
public record MobTag(int level, String name, long health, long maxHealth) {
    // Between level and name there can be symbols for the mob's types.
    private static final Pattern TAG = Pattern.compile(
            "\\[Lv(\\d+)]\\s*[^\\p{L}\\p{N}]*(.+?)\\s+([\\d.,]+[kKmMbB]?)/([\\d.,]+[kKmMbB]?)\\s*\\P{Alnum}*");

    /** The tag in {@code text} (§-stripped), or null when it is not a mob's: pets and players show no health like this. */
    public static MobTag parse(String text) {
        Matcher m = TAG.matcher(text.strip());
        if (!m.matches()) {
            return null;
        }
        try {
            return new MobTag(Integer.parseInt(m.group(1)), m.group(2), number(m.group(3)), number(m.group(4)));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Whether the name says the mob is one of {@code players}' ("Somebody's Skeleton"): recording it would name them. */
    public boolean belongsTo(Collection<String> players) {
        return players.stream().anyMatch(p -> name.contains(p + "'s") || name.contains(p + "' "));
    }

    private static long number(String s) {
        double unit = switch (Character.toLowerCase(s.charAt(s.length() - 1))) {
            case 'k' -> 1e3;
            case 'm' -> 1e6;
            case 'b' -> 1e9;
            default -> 1;
        };
        String digits = unit == 1 ? s : s.substring(0, s.length() - 1);
        return Math.round(Double.parseDouble(digits.replace(",", "")) * unit);
    }
}
