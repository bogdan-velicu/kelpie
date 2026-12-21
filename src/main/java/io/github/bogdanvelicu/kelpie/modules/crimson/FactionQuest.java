package io.github.bogdanvelicu.kelpie.modules.crimson;

import io.github.bogdanvelicu.kelpie.util.hypixel.TabWidgets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.core.BlockPos;

/**
 * One Crimson Isle daily faction quest, as the tab list's "Faction Quests:" widget shows it: "✖ Rescue Mission" (open)
 * or "✔ Digested Mushrooms x20" (done, waiting at the Town Board). Five a day, for Mage or Barbarian reputation.
 */
public record FactionQuest(String name, int amount, boolean done, Kind kind) {
    public enum Kind { MINIBOSS, KUUDRA, DOJO, RESCUE, FETCH_OR_FISH }

    static final String HEADER = "Faction Quests:";
    private static final Pattern LINE = Pattern.compile("^([✖✔])\\s+(.+?)(?:\\s+x(\\d+))?$");

    /** Where each miniboss spawns: fixed points of the Crimson Isle. */
    static final Map<String, BlockPos> MINIBOSSES = Map.of(
            "Bladesoul", new BlockPos(-294, 82, -517),
            "Mage Outlaw", new BlockPos(-180, 106, -859),
            "Barbarian Duke X", new BlockPos(-535, 118, -902),
            "Ashfang", new BlockPos(-484, 136, -1015),
            "Magma Boss", new BlockPos(-368, 63, -804));
    static final BlockPos DOJO = new BlockPos(-235, 109, -597);
    static final BlockPos KUUDRA = new BlockPos(-372, 114, -1034);

    /** The quests in a tab list (formatting may still be in it). */
    public static List<FactionQuest> parse(List<String> tab) {
        List<FactionQuest> out = new ArrayList<>();
        for (String line : TabWidgets.section(tab, HEADER)) {
            Matcher m = LINE.matcher(line);
            if (m.matches()) {
                String name = m.group(2).strip();
                out.add(new FactionQuest(name, m.group(3) == null ? 1 : Integer.parseInt(m.group(3)),
                        m.group(1).equals("✔"), kindOf(name)));
            }
        }
        return out;
    }

    static Kind kindOf(String name) {
        if (MINIBOSSES.containsKey(name)) {
            return Kind.MINIBOSS;
        }
        String low = name.toLowerCase(Locale.ROOT);
        if (low.startsWith("kill kuudra")) {
            return Kind.KUUDRA;
        }
        if (low.equals("rescue mission")) {
            return Kind.RESCUE;
        }
        if (low.matches("(mastery|tenacity|stamina|swiftness|discipline|control|force) rank .*")) {
            return Kind.DOJO;
        }
        return Kind.FETCH_OR_FISH;
    }

    /** Where the quest is done, when that is one place; null otherwise. */
    public BlockPos place() {
        return switch (kind) {
            case MINIBOSS -> MINIBOSSES.get(name);
            case DOJO -> DOJO;
            case KUUDRA -> KUUDRA;
            default -> null;
        };
    }

    /** What to do for it, in a few words. */
    public String hint() {
        if (done) {
            return "done: hand it in at the Town Board";
        }
        return switch (kind) {
            case MINIBOSS -> "kill it " + (amount > 1 ? amount + " times " : "") + "(Mob Farm, Mobs \"" + name + "\")";
            case KUUDRA -> "at the Kuudra portal";
            case DOJO -> "at the Dojo";
            case RESCUE -> "rescue mission";
            case FETCH_OR_FISH -> "get " + amount;
        };
    }
}
