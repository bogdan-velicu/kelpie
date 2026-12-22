package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the sidebar says about the test: whether it names the Dojo Arena, which test runs (null for none) and its points
 * (0 until shown). Also reads the chat line that ends a test.
 */
public record DojoBoard(boolean arena, Challenge challenge, int points) {
    private static final Pattern CHALLENGE = Pattern.compile("challenge:\\s*([a-z]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern POINTS = Pattern.compile("points:\\s*(\\d[\\d,]*)", Pattern.CASE_INSENSITIVE);
    /** Hypixel puts icons and invisible symbols into sidebar lines, also inside words. */
    private static final Pattern SYMBOLS = Pattern.compile("[^\\x20-\\x7E]");
    /** Points of one rank; the first is D. */
    static final int RANK = 200;
    private static final String[] RANKS = {"none", "D", "C", "B", "A", "S"};

    static DojoBoard parse(List<String> sidebar) {
        boolean arena = false;
        Challenge challenge = null;
        int points = 0;
        for (String raw : sidebar) {
            String line = clean(raw);
            arena |= line.toLowerCase(java.util.Locale.ROOT).contains("dojo arena");
            Matcher c = CHALLENGE.matcher(line);
            if (c.find()) {
                challenge = Challenge.named(c.group(1));
            }
            Matcher p = POINTS.matcher(line);
            if (p.find()) {
                String digits = p.group(1).replace(",", "");
                points = digits.length() > 9 ? 0 : Integer.parseInt(digits);
            }
        }
        return new DojoBoard(arena, challenge, points);
    }

    static String clean(String raw) {
        return SYMBOLS.matcher(HypixelUtil.strip(raw)).replaceAll("").strip();
    }

    /** The rank {@code points} are worth: "none" below 200, then D, C, B, A and S. */
    static String rank(int points) {
        return RANKS[Math.clamp(points / RANK, 0, RANKS.length - 1)];
    }

    /** Whether the chat line {@code text} ends a test; what a player says ("name: ...") does not. */
    static boolean ends(String text) {
        String line = clean(text);
        int at = Math.max(line.indexOf("CHALLENGE COMPLETED"), line.indexOf("CHALLENGE FAILED"));
        return at >= 0 && line.lastIndexOf(':', at) < 0;
    }
}
