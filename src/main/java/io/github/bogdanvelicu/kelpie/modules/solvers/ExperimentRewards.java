package io.github.bogdanvelicu.kelpie.modules.solvers;

import io.github.bogdanvelicu.kelpie.util.container.ContainerUtil;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How many add-on rounds give the maximum extra Superpairs clicks, read from the {@code "<Game> ➜ Stakes"} menu.
 *
 * <p>Each stakes dye ({@code "<Tier> Experiment"}) lists its click rewards in the lore, ending with
 * {@code "Chain of N: …"} (Chronomatron) or {@code "Series of N: …"} (Ultrasequencer). N already accounts for
 * Metaphysical Serums (each lowers it, up to 3). Practice mode ("Practice mode has no rewards") has no goal. Playing
 * past N only costs time, so the solvers fail the next round on purpose once it is reached, which ends the game and
 * opens "Experiment Over" (the same check as SkyHanni's "Max Clicks Alert").
 *
 * <p>When the stakes menu was not seen (e.g. the mod was enabled mid-game), {@link #FALLBACK} has the wiki's
 * no-serum values. With serums those are a few rounds late, never early, so no click is lost.
 */
final class ExperimentRewards {
    private static final Pattern GOAL = Pattern.compile("(?:Chain|Series) of (\\d+):");
    static final String[] TIERS = AutoExperiments.TIERS;
    /** "Chronomatron:Metaphysical" → rounds for max clicks; -1 = no rewards (practice). */
    private static final Map<String, Integer> GOALS = new HashMap<>();
    /**
     * Hypixel SkyBlock wiki ("Experiments", hypixelskyblock.minecraft.wiki, 2026-12-21), with no Metaphysical Serums: Chronomatron gives
     * +1/+2 clicks at chains 5/9 and Metaphysical +3 at 12; Ultrasequencer +1/+2 at series 5/7, Metaphysical +3 at 9.
     * Each serum lowers these by one, which only the stakes lore knows.
     */
    private static final Map<String, Integer> FALLBACK = Map.of(
            "Chronomatron:High", 9, "Chronomatron:Grand", 9, "Chronomatron:Supreme", 9,
            "Chronomatron:Transcendent", 9, "Chronomatron:Metaphysical", 12,
            "Ultrasequencer:Supreme", 7, "Ultrasequencer:Transcendent", 7, "Ultrasequencer:Metaphysical", 9);

    private ExperimentRewards() {
    }

    /** Called every tick by the solvers: records the goals while a stakes menu is open. */
    static void observe() {
        if (!ContainerUtil.isOpen()) {
            return;
        }
        String title = ContainerUtil.title();
        if (!title.endsWith(AutoExperiments.STAKES)) {
            return;
        }
        String game = title.substring(0, title.length() - AutoExperiments.STAKES.length()).trim();
        for (String tier : TIERS) {
            int slot = ContainerUtil.findByName(tier + " Experiment");
            if (slot >= 0) {
                int goal = parse(ContainerUtil.lore(slot));
                if (goal != 0) {
                    GOALS.put(game + ":" + tier, goal);
                }
            }
        }
    }

    /** The last "Chain/Series of N" in {@code lore}; -1 for practice mode; 0 when neither is present. */
    static int parse(List<String> lore) {
        if (lore.stream().anyMatch(l -> l.contains("Practice mode has no rewards"))) {
            return -1;
        }
        for (int i = lore.size() - 1; i >= 0; i--) {
            Matcher m = GOAL.matcher(lore.get(i));
            if (m.find()) {
                return Integer.parseInt(m.group(1));
            }
        }
        return 0;
    }

    /**
     * Rounds needed for the maximum clicks on the board whose title is {@code "<Game> (<Tier>)"}: the stakes lore's
     * value, else the wiki fallback; 0 when there are no rewards (practice) or the tier is unknown.
     */
    static int roundsNeeded(String boardTitle) {
        int open = boardTitle.indexOf(" (");
        if (open < 0 || !boardTitle.endsWith(")")) {
            return 0;
        }
        String key = boardTitle.substring(0, open) + ":" + boardTitle.substring(open + 2, boardTitle.length() - 1);
        Integer seen = GOALS.get(key);
        return Math.max(0, seen != null ? seen : FALLBACK.getOrDefault(key, 0));
    }

    /** Test seam. */
    static void put(String game, String tier, int goal) {
        GOALS.put(game + ":" + tier, goal);
    }
}
