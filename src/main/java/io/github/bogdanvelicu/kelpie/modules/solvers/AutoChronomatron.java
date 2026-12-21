package io.github.bogdanvelicu.kelpie.modules.solvers;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.util.container.ContainerUtil;
import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import net.minecraft.world.item.ItemStack;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Auto Chronomatron: plays the Experimentation Table "Chronomatron" add-on (repeat the colour sequence).
 *
 * <p>Board as captured on Hypixel (6 rows, title {@code "Chronomatron (<tier>)"}): each colour is stained glass
 * named after it ("Red", "Aqua"…), usually two slots stacked vertically. A colour "plays" by turning into
 * terracotta of the same name for ~0.4 s. Slot 4 is a bookshelf "Round: N" (count N); slot 49 is glowstone
 * "Remember the pattern!" while the sequence plays and a clock "Timer: Ns" while the player repeats it. Each round
 * replays the whole sequence plus one new colour; the last colour often lights on the same tick the clock appears.
 *
 * <p>The solver records every colour that lights up (a rising edge per colour name) during "Remember the pattern!"
 * and on the tick the clock appears, waits until it has as many colours as the round number (or a short grace),
 * then clicks one slot of each colour in order, {@code Click Delay} ticks apart. Lights while repeating are the
 * game's click feedback and are ignored.
 */
public class AutoChronomatron extends Module {
    static final String TITLE_PREFIX = "Chronomatron (";
    static final String REMEMBER = "Remember the pattern!";
    static final String TIMER = "Timer: ";
    static final int INDICATOR_SLOT = 49;
    static final int ROUND_SLOT = 4;
    /** Ticks to keep listening after the clock appears when fewer colours than the round were seen. */
    private static final int GRACE_TICKS = 10;

    private final NumberSetting clickDelay = number("Click Delay",
            "Ticks between clicks (20 ticks = 1s). The timer gives several seconds per round.", 4, 1, 20, 1);
    private final BooleanSetting stopAtMax = bool("Stop At Max Clicks",
            "Once the extra Superpairs clicks are maxed (the stakes' \"Chain of N\", serum-aware), fail the next round "
                    + "on purpose so the game ends and the rewards can be claimed.", true);
    private final BooleanSetting debugBoard = bool("Debug Board",
            "Log each round's sequence to logs/latest.log ([Kelpie][board]).", false);

    private enum Phase { WAIT, MEMORISE, PLAY }

    private Phase phase = Phase.WAIT;
    private final List<String> sequence = new ArrayList<>();
    private final Set<String> litLastTick = new HashSet<>();
    private final List<String> queue = new ArrayList<>();
    private int containerId = -1;
    private int cooldown;
    private int grace;
    private int rounds;
    private int clicks;
    private boolean failedOnPurpose;

    public AutoChronomatron() {
        super("Auto Chronomatron", Category.SKILLS,
                "Plays the Experimentation Table \"Chronomatron\" (watch the colour sequence, repeat it).");
    }

    @Override
    protected void onEnable() {
        reset(-1);
    }

    private void reset(int id) {
        containerId = id;
        phase = Phase.WAIT;
        sequence.clear();
        litLastTick.clear();
        queue.clear();
        cooldown = 0;
        grace = 0;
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
        Set<String> lit = litColours();
        if (indicator.equalsIgnoreCase(REMEMBER)) {
            if (phase != Phase.MEMORISE) {
                phase = Phase.MEMORISE;
                sequence.clear();
                queue.clear();
                grace = 0;
                litLastTick.clear(); // the first colour can light on the same tick "Remember" appears
            }
            recordEdges(lit);
            return;
        }
        if (indicator.startsWith(TIMER) && phase == Phase.MEMORISE) {
            recordEdges(lit); // the last colour can light on the clock's tick
            if (sequence.size() < round() && grace++ < GRACE_TICKS) {
                return;
            }
            phase = Phase.PLAY;
            rounds++;
            int round = round();
            // A click-feedback flash still lit when "Remember" appeared lands at the front: keep the last N.
            queue.addAll(round > 0 && sequence.size() > round ? sequence.subList(sequence.size() - round, sequence.size()) : sequence);
            int goal = ExperimentRewards.roundsNeeded(ContainerUtil.title());
            if (stopAtMax.isEnabled() && goal > 0 && round > goal) {
                // Max clicks reached after round `goal`: a wrong first click ends the game ("Experiment Over").
                String wrong = wrongColour(queue.isEmpty() ? "" : queue.get(0));
                queue.clear();
                if (wrong != null) {
                    queue.add(wrong);
                    failedOnPurpose = true;
                }
            }
            cooldown = clickDelay.getInt();
            if (debugBoard.isEnabled()) {
                Kelpie.LOGGER.info("[Kelpie][board] Chronomatron round {} sequence {}", round(), sequence);
            }
        }
        litLastTick.clear();
        litLastTick.addAll(lit);
        if (phase != Phase.PLAY || queue.isEmpty()) {
            return;
        }
        if (cooldown > 0) {
            cooldown--;
            return;
        }
        int slot = slotOf(queue.remove(0));
        if (slot >= 0) {
            ContainerUtil.leftClick(slot);
            clicks++;
        }
        cooldown = clickDelay.getInt();
    }

    /** Appends each colour that lit up since the last tick. */
    private void recordEdges(Set<String> lit) {
        for (String colour : lit) {
            if (!litLastTick.contains(colour)) {
                sequence.add(colour);
            }
        }
        litLastTick.clear();
        litLastTick.addAll(lit);
    }

    /** Names of the colours currently shown as terracotta (lit). */
    private static Set<String> litColours() {
        Set<String> lit = new HashSet<>();
        int grid = ContainerUtil.containerSize();
        for (int i = 0; i < grid; i++) {
            ItemStack s = ContainerUtil.item(i);
            if (isLit(s)) {
                lit.add(ItemUtil.name(s));
            }
        }
        return lit;
    }

    static boolean isLit(ItemStack s) {
        return !s.isEmpty() && ItemUtil.vanillaId(s).endsWith("_terracotta") && !ItemUtil.name(s).isBlank();
    }

    static boolean isColour(ItemStack s) {
        if (s.isEmpty() || ItemUtil.name(s).isBlank()) {
            return false;
        }
        String id = ItemUtil.vanillaId(s);
        return id.endsWith("_terracotta") || id.endsWith("_stained_glass");
    }

    /** A colour on the board other than {@code expected}, or null when there is none. */
    private static String wrongColour(String expected) {
        int grid = ContainerUtil.containerSize();
        for (int i = 0; i < grid; i++) {
            ItemStack s = ContainerUtil.item(i);
            if (isColour(s) && !ItemUtil.name(s).equals(expected)) {
                return ItemUtil.name(s);
            }
        }
        return null;
    }

    /** First slot showing {@code colour} (lit or not). */
    private static int slotOf(String colour) {
        int grid = ContainerUtil.containerSize();
        for (int i = 0; i < grid; i++) {
            ItemStack s = ContainerUtil.item(i);
            if (isColour(s) && ItemUtil.name(s).equals(colour)) {
                return i;
            }
        }
        return -1;
    }

    /** The round number from the bookshelf ("Round: N", count N); 0 when unreadable. */
    private static int round() {
        ItemStack s = ContainerUtil.item(ROUND_SLOT);
        String name = ItemUtil.name(s);
        if (name.startsWith("Round: ")) {
            try {
                return Integer.parseInt(name.substring(7).trim());
            } catch (NumberFormatException ignored) {
                // fall through to the stack count
            }
        }
        return s.isEmpty() ? 0 : s.getCount();
    }

    /** Rounds played and clicks sent since the board opened. Gametest seam. */
    public int[] stats() {
        return new int[]{rounds, clicks};
    }

    /** True once a round was failed on purpose because the clicks were maxed. Gametest seam. */
    public boolean failedOnPurpose() {
        return failedOnPurpose;
    }
}
