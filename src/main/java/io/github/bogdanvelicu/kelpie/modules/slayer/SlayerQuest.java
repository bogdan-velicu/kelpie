package io.github.bogdanvelicu.kelpie.modules.slayer;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The slayer quest as chat and sidebar tell it. The chat says at once when something happens; the sidebar has the tier
 * and the progress, and may lag behind or miss a line for a moment.
 */
final class SlayerQuest {
    enum Event { NONE, STARTED, MINIBOSS, BOSS, COMPLETE, FAILED, CANCELLED }

    private static final Pattern PROGRESS = Pattern.compile("\\(?([\\d.,]+)([kKmM]?)/([\\d.,]+)([kKmM]?)\\)?\\s*(?:Combat|Kills)");
    private static final Pattern GOAL = Pattern.compile("Slay ([\\d.,]+)([kKmM]?) Combat XP worth of (\\w+)");

    private int tier;
    private boolean running;
    private boolean enderman = true;
    private boolean bossUp;
    private double progress;
    private double goal;

    /** One chat line. */
    Event chat(String text) {
        if (text.contains("SLAYER QUEST STARTED!")) {
            running = true;
            enderman = true;
            bossUp = false;
            progress = 0;
            return Event.STARTED;
        }
        Matcher g = GOAL.matcher(text);
        if (g.find()) {
            goal = SlayerText.number(g.group(1), g.group(2));
            enderman = g.group(3).startsWith("Enderm");
            return Event.NONE;
        }
        if (SlayerText.miniboss(text) != null) {
            return Event.MINIBOSS;
        }
        if (text.contains("SLAYER BOSS!") && SlayerText.isBoss(text)) {
            running = true;
            bossUp = true;
            tier = SlayerText.tier(text) > 0 ? SlayerText.tier(text) : tier;
            return Event.BOSS;
        }
        if (text.contains("SLAYER QUEST COMPLETE!")) {
            end();
            return Event.COMPLETE;
        }
        if (text.contains("SLAYER QUEST FAILED!")) {
            end();
            return Event.FAILED;
        }
        if (text.contains("Your Slayer Quest has been cancelled!")) {
            end();
            return Event.CANCELLED;
        }
        return Event.NONE;
    }

    private void end() {
        running = false;
        bossUp = false;
        progress = 0;
    }

    /** What the sidebar says now; without a word about a quest it changes nothing. */
    void sidebar(List<String> lines) {
        boolean shown = lines.stream().anyMatch(l -> l.contains("Slayer Quest"));
        if (!shown) {
            return;
        }
        int seen = 0;
        for (String l : lines) {
            seen = Math.max(seen, SlayerText.tier(l));
            Matcher m = PROGRESS.matcher(l);
            if (m.find()) {
                progress = SlayerText.number(m.group(1), m.group(2));
                goal = SlayerText.number(m.group(3), m.group(4));
            }
        }
        if (seen > 0) {
            tier = seen;
        }
    }

    /** For the start, when no chat line has said anything yet: whether the sidebar shows an Enderman quest under way. */
    void begin(List<String> lines) {
        tier = 0;
        end();
        sidebar(lines);
        running = tier > 0 && lines.stream().noneMatch(l -> l.toLowerCase(java.util.Locale.ROOT).contains("boss slain"));
        enderman = running;
        bossUp = lines.stream().anyMatch(l -> l.contains("Slay the boss"));
    }

    /** Whether the sidebar shows a quest that is about another boss. */
    static boolean another(List<String> lines) {
        return lines.stream().anyMatch(l -> l.contains("Slayer Quest")) && lines.stream().noneMatch(SlayerText::isBoss);
    }

    int tier() {
        return tier;
    }

    boolean running() {
        return running && enderman;
    }

    boolean bossUp() {
        return bossUp;
    }

    /** What is done of the quest, in the unit the sidebar counts in: kills or Combat XP. */
    double done() {
        return progress;
    }

    double goal() {
        return goal;
    }

    /** "2,416 of 6,600", or "" while unknown. */
    String progress() {
        return goal <= 0 ? "" : String.format(java.util.Locale.ROOT, "%,.0f of %,.0f", progress, goal);
    }
}
