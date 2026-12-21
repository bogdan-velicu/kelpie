package io.github.bogdanvelicu.kelpie.modules.solvers;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.util.client.ChatUtil;
import io.github.bogdanvelicu.kelpie.util.container.ContainerUtil;
import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Solves the Experimentation Table "Superpairs" matching game for Enchanting XP / Experiments.
 *
 * <p>Superpairs is a memory game played in a chest GUI titled {@code "Superpairs (<tier>)"}. As captured on
 * Hypixel, a face-down tile is cyan stained glass named {@code "Click any button!"}, {@code "Click a second
 * button!"} or {@code "?"} (older boards: the lore {@code "Click to play!"}). Clicking a tile reveals its reward
 * item ("130k Enchanting Exp", a book…; powerups such as "Gained +3 Clicks" have no pair). You reveal two tiles
 * per turn: a matching pair stays face-up; a mismatch flips back after ~1.5 s. Slot 4 counts the remaining
 * clicks; at 0 every tile is revealed with the lore {@code "Click any to proceed!"} and clicking one opens
 * "Superpairs Rewards". The solver remembers which face sits at which slot and clicks known pairs.
 *
 * <p>Assumptions: a revealed face is uniquely identified by name + material + lore; a matched pair
 * stays face-up (two tiles showing the same face between turns are matched; a slot that goes empty is
 * also treated as matched). Turn on {@code Debug Board} to dump what the solver sees.
 *
 * <p>The click delay is fixed. The surrounding Experimentation Table flow
 * (walking to the table, Guardian pet, buying bottles/charges, priority settings) is not part of this
 * module. Built on {@code ContainerUtil}; see {@code AutoUltrasequencer} and
 * {@code AutoChronomatron} for the sibling chest-GUI solvers.
 */
public class AutoSuperpairs extends Module {
    /** Title prefix ({@code "Superpairs ("}, e.g. "Superpairs (Grand)"). */
    static final String TITLE_PREFIX = "Superpairs (";

    private static final String LORE_FACE_DOWN = "Click to play!";
    private static final String LORE_CLAIM = "Click to claim rewards!";
    private static final String LORE_PROCEED = "Click any to proceed!";

    /** Safety cap: if a clicked tile hasn't revealed after this many ticks, abandon the turn. */
    private static final int REVEAL_TIMEOUT_TICKS = 40;
    /** Ticks after the end-of-game click before closing the board instead. */
    private static final int END_CLOSE_TICKS = 20;
    private int endTicks;

    private final NumberSetting clickDelay =
            number("Click Delay", "Ticks between clicks (20 ticks = 1s). Higher is slower but safer.", 4, 1, 20, 1);


    private final BooleanSetting showHud =
            bool("Show Stats HUD", "Show a small solver status overlay while Superpairs is open.", true);

    private final BooleanSetting debugBoard =
            bool("Debug Board",
                    "When the GUI opens, print what the solver sees (grid size, tiles, a sample tile). "
                            + "Helps tune tile-reading; turn off once it works.", false);

    /** Turn state: IDLE picks a tile to reveal; AWAIT_* are waiting for a clicked tile to flip up. */
    private enum Phase { IDLE, AWAIT_FIRST, AWAIT_SECOND }

    private Phase phase = Phase.IDLE;

    /** Slots that have been seen face-down this game — i.e. the playable tile set. */
    private final Set<Integer> tileSlots = new HashSet<>();
    /** Remembered faces of tiles we've revealed and that have flipped back (slot -> face key). */
    private final Map<Integer, String> known = new HashMap<>();
    /** Tile slots that have been matched/claimed (skip them). */
    private final Set<Integer> matched = new HashSet<>();

    private int firstSlot = -1;
    private int secondSlot = -1;

    /** Ticks remaining before the next allowed click. */
    private int cooldown;
    /** Ticks spent waiting in the current AWAIT_* phase (reveal-timeout guard). */
    private int waitTicks;
    /** The container id of the board we're currently tracking (reset state when it changes). */
    private int boardId = -1;
    /** The last container id we printed a diagnostic for. */
    private int lastDumpId = -1;

    // Stats for the HUD / diagnostics.
    private int clicks;
    private int pairsMatched;

    public AutoSuperpairs() {
        super("Auto Superpairs", Category.SKILLS,
                "Solves the Experimentation Table \"Superpairs\" matching game.");
    }

    @Override
    protected void onEnable() {
        resetBoard(-1);
        lastDumpId = -1;
    }

    @Override
    public void onTick() {
        if (!ContainerUtil.isOpen()) {
            lastDumpId = -1;
            resetBoard(-1);
            return;
        }

        int id = ContainerUtil.containerId();

        if (!isSuperpairsGui()) {
            resetBoard(-1);
            return;
        }

        // Diagnostic: dump each Superpairs board we open once.
        if (debugBoard.isEnabled() && id != lastDumpId) {
            lastDumpId = id;
            reportBoard(ContainerUtil.title());
        }

        // New board opened: forget everything and start learning from scratch.
        if (id != boardId) {
            resetBoard(id);
        }

        learnTiles();

        if (cooldown > 0) {
            cooldown--;
            return;
        }

        // End-of-game: claim any reward tile and stop driving the board.
        int reward = ContainerUtil.findByLore(LORE_CLAIM);
        if (reward < 0) {
            reward = ContainerUtil.findByLore(LORE_PROCEED);
        }
        if (reward >= 0) {
            // One click, then close if the board stays: repeated "proceed" clicks left the board open
            // for good, while closing it (Escape) brought up "Superpairs Rewards".
            if (endTicks == 0) {
                Kelpie.LOGGER.info("[Kelpie][board] game over, clicking slot {} name='{}' lore={}", reward,
                        ItemUtil.name(ContainerUtil.item(reward)), ItemUtil.lore(ContainerUtil.item(reward)));
                click(reward);
            } else if (endTicks >= END_CLOSE_TICKS) {
                Kelpie.LOGGER.info("[Kelpie][board] board still open {} ticks after the end click; closing it",
                        endTicks);
                ContainerUtil.close();
                return;
            }
            endTicks++;
            return;
        }

        switch (phase) {
            case IDLE -> stepIdle();
            case AWAIT_FIRST -> stepAwaitFirst();
            case AWAIT_SECOND -> stepAwaitSecond();
        }
    }

    // ---- turn state machine -------------------------------------------------

    /** Start a turn: reveal a tile — preferring one half of a known pair, else an unknown. */
    private void stepIdle() {
        updateMemory();

        int target = slotOfKnownPairHalf();
        if (target < 0) {
            target = firstUnknownFaceDown();
        }
        if (target < 0) {
            // Every face-down tile is known but its partner is still showing from a mismatch:
            // revealing it flips the mismatch back, so the partner becomes clickable next.
            for (int slot : known.keySet()) {
                if (isPlayableFaceDown(slot)) {
                    target = slot;
                    break;
                }
            }
        }
        if (target < 0) {
            return; // nothing to reveal (board settling / finished) — wait.
        }
        click(target);
        firstSlot = target;
        secondSlot = -1;
        phase = Phase.AWAIT_FIRST;
        waitTicks = 0;
        cooldown = nextCooldown();
    }

    /** First tile was clicked: once it flips up, either complete a known pair or reveal a second. */
    private void stepAwaitFirst() {
        String faceA = revealedFace(firstSlot);
        if (faceA == null) {
            if (timedOut()) {
                phase = Phase.IDLE;
            }
            return;
        }
        known.put(firstSlot, faceA);

        int partner = faceDownPartner(faceA, firstSlot);
        int target = partner >= 0 ? partner : firstUnknownFaceDown(firstSlot);
        if (target < 0) {
            // Only one tile left on the board — nothing to pair it with this turn.
            phase = Phase.IDLE;
            cooldown = postTurnCooldown();
            return;
        }
        click(target);
        secondSlot = target;
        phase = Phase.AWAIT_SECOND;
        waitTicks = 0;
        cooldown = nextCooldown();
    }

    /** Second tile was clicked: record its face, then end the turn (match or mismatch settles). */
    private void stepAwaitSecond() {
        String faceB = revealedFace(secondSlot);
        if (faceB == null) {
            if (timedOut()) {
                phase = Phase.IDLE;
            }
            return;
        }
        known.put(secondSlot, faceB);
        phase = Phase.IDLE;
        waitTicks = 0;
        cooldown = postTurnCooldown(); // let a mismatch flip back / a match animate out.
    }

    // ---- board reading ------------------------------------------------------

    /** Learn the playable tile set: any grid slot currently face-down is a tile. */
    private void learnTiles() {
        int grid = ContainerUtil.containerSize();
        for (int i = 0; i < grid; i++) {
            if (isFaceDown(i)) {
                tileSlots.add(i);
            }
        }
    }

    /**
     * Reconcile memory with the board: drop tiles that have been matched away (gone empty),
     * and refresh remembered faces for any tile currently showing one.
     */
    private void updateMemory() {
        // Between turns, two tiles showing the same face are a matched pair: they stay face-up.
        Map<String, Integer> shown = new HashMap<>();
        for (int slot : tileSlots) {
            if (matched.contains(slot)) {
                continue;
            }
            String face = faceOf(ContainerUtil.item(slot));
            if (face == null) {
                continue;
            }
            Integer other = shown.putIfAbsent(face, slot);
            if (other != null) {
                matched.add(slot);
                matched.add(other);
                known.remove(slot);
                known.remove(other);
                pairsMatched += 2;
            }
        }
        for (int slot : new ArrayList<>(tileSlots)) {
            if (matched.contains(slot)) {
                continue;
            }
            ItemStack s = ContainerUtil.item(slot);
            if (s.isEmpty()) {
                // A known tile slot gone empty = its pair was matched/claimed.
                if (known.remove(slot) != null) {
                    pairsMatched++; // counted per tile removed; halved for display.
                }
                matched.add(slot);
                continue;
            }
            String face = faceOf(s);
            if (face != null) {
                known.put(slot, face);
            }
        }
    }

    /** A face-down tile slot whose remembered face already has a known face-down partner. */
    private int slotOfKnownPairHalf() {
        for (Map.Entry<Integer, String> a : known.entrySet()) {
            int slotA = a.getKey();
            if (!isPlayableFaceDown(slotA)) {
                continue;
            }
            if (faceDownPartner(a.getValue(), slotA) >= 0) {
                return slotA;
            }
        }
        return -1;
    }

    /** A face-down, unmatched tile whose remembered face equals {@code face}, other than {@code exclude}. */
    private int faceDownPartner(String face, int exclude) {
        for (Map.Entry<Integer, String> e : known.entrySet()) {
            int slot = e.getKey();
            if (slot == exclude) {
                continue;
            }
            if (face.equals(e.getValue()) && isPlayableFaceDown(slot)) {
                return slot;
            }
        }
        return -1;
    }

    private int firstUnknownFaceDown() {
        return firstUnknownFaceDown(-1);
    }

    /** First face-down tile we have not yet remembered (to gain new information). */
    private int firstUnknownFaceDown(int exclude) {
        for (int slot : tileSlots) {
            if (slot == exclude || matched.contains(slot) || known.containsKey(slot)) {
                continue;
            }
            if (isFaceDown(slot)) {
                return slot;
            }
        }
        return -1;
    }

    /** True if the slot is a tile that is currently face-down and not yet matched. */
    private boolean isPlayableFaceDown(int slot) {
        return !matched.contains(slot) && isFaceDown(slot);
    }

    private boolean isFaceDown(int slot) {
        return isFaceDown(ContainerUtil.item(slot));
    }

    /** A hidden tile: cyan stained glass (current boards) or the {@code "Click to play!"} lore (older ones). */
    static boolean isFaceDown(ItemStack s) {
        if (s.isEmpty()) {
            return false;
        }
        return "cyan_stained_glass".equals(ItemUtil.vanillaId(s))
                || ItemUtil.lore(s).stream().anyMatch(line -> line.contains(LORE_FACE_DOWN));
    }

    /** The face key of a currently-revealed tile at {@code slot}, or {@code null} if still face-down/empty. */
    private String revealedFace(int slot) {
        if (slot < 0) {
            return null;
        }
        ItemStack s = ContainerUtil.item(slot);
        return faceOf(s);
    }

    /**
     * A match key for a revealed tile: name + material + lore. {@code null} for an empty tile or one
     * still face-down (see {@link #isFaceDown(ItemStack)}).
     */
    private String faceOf(ItemStack s) {
        if (s.isEmpty() || isFaceDown(s)) {
            return null;
        }
        // The end-of-game "Click any to proceed!" line is not part of the face.
        List<String> lore = ItemUtil.lore(s).stream().filter(l -> !l.contains(LORE_PROCEED)).toList();
        return ItemUtil.name(s) + "|" + ItemUtil.vanillaId(s) + "|" + String.join("\n", lore).strip();
    }

    // ---- helpers ------------------------------------------------------------

    private void click(int slot) {
        ContainerUtil.leftClick(slot);
        clicks++;
    }

    /** {clicks sent, matched tiles} for the open board. Gametest seam. */
    public int[] stats() {
        return new int[]{clicks, matched.size()};
    }

    private boolean timedOut() {
        return ++waitTicks >= REVEAL_TIMEOUT_TICKS;
    }

    private boolean isSuperpairsGui() {
        if (!ContainerUtil.isOpen()) {
            return false;
        }
        return ContainerUtil.title().startsWith(TITLE_PREFIX);
    }

    private void resetBoard(int id) {
        boardId = id;
        phase = Phase.IDLE;
        firstSlot = -1;
        secondSlot = -1;
        cooldown = 0;
        waitTicks = 0;
        tileSlots.clear();
        known.clear();
        matched.clear();
        clicks = 0;
        endTicks = 0;
        pairsMatched = 0;
    }

    private int nextCooldown() {
        return clickDelay.getInt(); // fixed
    }

    /** A longer pause after a full turn so a mismatch can flip back and a match can animate out. */
    private int postTurnCooldown() {
        return nextCooldown() + clickDelay.getInt();
    }

    /** One-shot diagnostic: what the solver sees on the open board. */
    private void reportBoard(String title) {
        int grid = ContainerUtil.containerSize();
        int faceDown = 0;
        String sample = "none";
        for (int i = 0; i < grid; i++) {
            ItemStack s = ContainerUtil.item(i);
            if (s.isEmpty()) {
                continue;
            }
            if (ItemUtil.lore(s).stream().anyMatch(l -> l.contains(LORE_FACE_DOWN))) {
                faceDown++;
            }
            if ("none".equals(sample)) {
                sample = "slot " + i + " name='" + ItemUtil.name(s) + "' x" + s.getCount()
                        + " id=" + ItemUtil.vanillaId(s);
            }
        }
        ChatUtil.sendPrefixed("GUI \"" + title + "\": " + grid + " grid slots, " + faceDown
                + " face-down tiles. Full board -> logs/latest.log ([Kelpie][board]).");

        Kelpie.LOGGER.info("[Kelpie][board] GUI \"{}\" grid={} total={}", title, grid, ContainerUtil.size());
        for (int i = 0; i < grid; i++) {
            ItemStack s = ContainerUtil.item(i);
            if (s.isEmpty()) {
                continue;
            }
            Kelpie.LOGGER.info("[Kelpie][board] slot {} name='{}' x{} id={} lore={}",
                    i, ItemUtil.name(s), s.getCount(), ItemUtil.vanillaId(s), ItemUtil.lore(s));
        }
    }

    @Override
    public HudComponent hudComponent() {
        return new HudComponent() {
            @Override
            public boolean visible() {
                return showHud.isEnabled() && isSuperpairsGui();
            }

            @Override
            public void render(io.github.bogdanvelicu.kelpie.util.hud.HudCanvas c) {
                String line = "Superpairs: " + phase + "  known " + known.size()
                        + "/" + tileSlots.size() + "  pairs " + (pairsMatched / 2) + "  clicks " + clicks;
                c.centeredText(line, c.width() / 2, 4, 0xFF55FFAA);
            }
        };
    }
}
