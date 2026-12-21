package io.github.bogdanvelicu.kelpie.util.hypixel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;

/**
 * The tab list's info widgets ("Commissions:", "Faction Quests:", …) without the player entries, so they can go into
 * recordings and bug reports with no player names in them.
 */
public final class TabWidgets {
    private TabWidgets() {
    }

    /** The live tab list with every line naming a listed player (the player too) left out. */
    public static List<String> current() {
        List<String> names = new ArrayList<>(PlayerListUtil.igns());
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            names.add(mc.player.getGameProfile().name());
        }
        return withoutPlayers(PlayerListUtil.tabLines(), names);
    }

    /** {@code lines} without blank lines and without any line that has one of {@code names} in it as a word. */
    public static List<String> withoutPlayers(List<String> lines, Collection<String> names) {
        List<Pattern> words = new ArrayList<>();
        for (String n : names) {
            if (n != null && !n.isBlank()) {
                words.add(Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(n.toLowerCase(Locale.ROOT)) + "(?![A-Za-z0-9_])"));
            }
        }
        List<String> out = new ArrayList<>();
        for (String raw : lines) {
            String line = HypixelUtil.strip(raw).strip();
            if (line.isEmpty()) {
                continue;
            }
            String low = line.toLowerCase(Locale.ROOT);
            if (words.stream().noneMatch(w -> w.matcher(low).find())) {
                out.add(line);
            }
        }
        return out;
    }

    /**
     * The lines under {@code header} ("Faction Quests:"), up to the next header (a line ending in ':' that starts at
     * the left, as the widget titles do) or a blank line.
     */
    public static List<String> section(List<String> lines, String header) {
        List<String> out = new ArrayList<>();
        boolean in = false;
        for (String raw : lines) {
            String stripped = HypixelUtil.strip(raw);
            String line = stripped.strip();
            if (!in) {
                in = line.equalsIgnoreCase(header);
                continue;
            }
            if (line.isEmpty() || (!stripped.startsWith(" ") && line.endsWith(":"))) {
                break;
            }
            out.add(line);
        }
        return out;
    }
}
