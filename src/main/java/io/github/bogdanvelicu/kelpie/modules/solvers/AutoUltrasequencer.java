package io.github.bogdanvelicu.kelpie.modules.solvers;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.util.client.ActionRecorder;
import io.github.bogdanvelicu.kelpie.util.container.ContainerUtil;
import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import net.minecraft.world.item.ItemStack;

import java.util.TreeMap;

/**
 * Plays Ultrasequencer at the Experimentation Table: numbers are shown on the board for a moment and have to be clicked
 * in order once they are hidden. The item at the bottom centre says which of the two it is: "Remember the pattern!" while
 * they show, "Timer: 9s" while it is the player's turn.
 *
 * <p>Every number seen while they show goes into a map sorted by number; on the player's turn its slots are clicked from
 * the lowest up, Click Delay ticks apart. Each round shows all numbers again, with one more.
 */
public class AutoUltrasequencer extends Module {
    static final String TITLE_PREFIX = "Ultrasequencer (";
    static final String REMEMBER = "Remember the pattern!";
    static final String TIMER = "Timer: ";
    /** Phase indicator slot (bottom row, middle). */
    static final int INDICATOR_SLOT = 49;

    private final NumberSetting clickDelay = number("Click Delay",
            "Ticks between two clicks; 20 are a second.", 3, 1, 10, 1);
    private final BooleanSetting stopAtMax = bool("Stop At Max Clicks",
            "Once the extra Superpairs clicks are maxed (the stakes' \"Series of N\", serum-aware), fail the next round "
                    + "on purpose so the game ends and the rewards can be claimed.", true);
    private final BooleanSetting debugBoard = bool("Debug Board",
            "Log the board the solver reads to logs/latest.log ([Kelpie][board]).", false);

    private enum Phase { WAIT, MEMORISE, PLAY }

    private Phase phase = Phase.WAIT;
    /** Slot of each number shown; while playing, of those still to click. */
    private final TreeMap<Integer, Integer> pattern = new TreeMap<>();
    private int cooldown;
    private int containerId = -1;
    private int rounds;
    private int clicks;
    private boolean failedOnPurpose;

    public AutoUltrasequencer() {
        super("Auto Ultrasequencer", Category.SKILLS,
                "Plays Ultrasequencer at the Experimentation Table: remembers the numbers and clicks them in order.");
    }

    @Override
    protected void onEnable() {
        reset(-1);
    }

    private void reset(int id) {
        containerId = id;
        phase = Phase.WAIT;
        pattern.clear();
        cooldown = 0;
        rounds = 0;
        clicks = 0;
        failedOnPurpose = false;
    }

    @Override
    public void onTick() {
        ExperimentRewards.observe();
        if (!ContainerUtil.isOpen() || !ContainerUtil.title().startsWith(TITLE_PREFIX)) {
            if (containerId != -1) {
                reset(-1);
            }
            return;
        }
        int id = ContainerUtil.containerId();
        if (id != containerId) {
            reset(id);
        }
        String indicator = ItemUtil.name(ContainerUtil.item(INDICATOR_SLOT));
        if (indicator.equalsIgnoreCase(REMEMBER)) {
            if (phase != Phase.MEMORISE) {
                phase = Phase.MEMORISE;
                pattern.clear();
            }
            record();
            return;
        }
        if (indicator.startsWith(TIMER) && phase == Phase.MEMORISE) {
            phase = Phase.PLAY;
            rounds++;
            int goal = ExperimentRewards.roundsNeeded(ContainerUtil.title());
            // The round is the highest number on the board: Ultrasequencer has no "Round: N" item (Chronomatron
            // does). Hypixel gives the last click one round early (SkyHanni checks round > N - 1).
            int round = pattern.isEmpty() ? 0 : pattern.lastKey();
            boolean stop = stopAtMax.isEnabled() && goal > 0 && round > goal - 1 && pattern.size() > 1;
            ActionRecorder.event("experiments", "Ultrasequencer round " + round + ", series for max clicks "
                    + (goal > 0 ? goal : "none") + (stop ? ": maxed, failing this round to end the game" : ""));
            if (stop) {
                pattern.headMap(round).clear(); // clicking the highest number first ends the game ("Experiment Over")
                failedOnPurpose = true;
            }
            cooldown = clickDelay.getInt();
            if (debugBoard.isEnabled()) {
                Kelpie.LOGGER.info("[Kelpie][board] Ultrasequencer round {} pattern {}", rounds, pattern);
            }
        }
        if (phase != Phase.PLAY || pattern.isEmpty()) {
            return;
        }
        if (cooldown > 0) {
            cooldown--;
            return;
        }
        ContainerUtil.leftClick(pattern.pollFirstEntry().getValue());
        clicks++;
        cooldown = clickDelay.getInt();
    }

    private void record() {
        int grid = ContainerUtil.containerSize();
        for (int i = 0; i < grid; i++) {
            if (i == INDICATOR_SLOT) {
                continue;
            }
            int n = number(ContainerUtil.item(i));
            if (n > 0) {
                pattern.putIfAbsent(n, i);
            }
        }
    }

    /** The number shown on a pattern item: its name when it is digits, else a dye/terracotta stack count. */
    static int number(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return -1;
        }
        String name = ItemUtil.name(stack).trim();
        if (name.matches("\\d+")) {
            try {
                return Integer.parseInt(name);
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        String id = ItemUtil.vanillaId(stack);
        if (id.endsWith("_dye") || id.endsWith("terracotta")) {
            return stack.getCount();
        }
        return -1;
    }

    /** True once a round was failed on purpose because the clicks were maxed. Gametest seam. */
    public boolean failedOnPurpose() {
        return failedOnPurpose;
    }

    /** Rounds played and clicks sent since the board opened. Gametest seam. */
    public int[] stats() {
        return new int[]{rounds, clicks};
    }
}
