package io.github.bogdanvelicu.kelpie.util.record;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Hypixel's {@code [Sacks] +5 items. (Last 30s.)} message: the items are listed in its hover text. */
public final class SackMessage {
    private static final Pattern LINE = Pattern.compile("([+-])([\\d,]+) (.+?) \\([^()]*Sack[^()]*\\)");

    private SackMessage() {
    }

    public static boolean matches(String chat) {
        return chat.startsWith("[Sacks]");
    }

    /** Item name to how many went in (negative: came out). {@code hover}: the hover texts, §-stripped, each once. */
    public static Map<String, Integer> items(Iterable<String> hover) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (String text : hover) {
            Matcher m = LINE.matcher(text);
            while (m.find()) {
                int n = Integer.parseInt(m.group(2).replace(",", ""));
                out.merge(m.group(3).strip(), m.group(1).equals("-") ? -n : n, Integer::sum);
            }
        }
        return out;
    }
}
