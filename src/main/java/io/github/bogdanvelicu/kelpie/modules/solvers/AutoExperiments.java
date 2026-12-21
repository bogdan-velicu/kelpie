package io.github.bogdanvelicu.kelpie.modules.solvers;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.ModeSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.util.container.ContainerUtil;
import io.github.bogdanvelicu.kelpie.util.client.ChatUtil;
import io.github.bogdanvelicu.kelpie.util.event.WorldListener;
import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.Entity;
import io.github.bogdanvelicu.kelpie.util.client.LastInteraction;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Auto Experiments: drives the whole Experimentation Table. It picks the next game in the table menu, picks the
 * stakes, lets {@link AutoChronomatron} / {@link AutoUltrasequencer} / {@link AutoSuperpairs} play, claims the
 * rewards, and reopens the table to continue.
 *
 * <p>Menus as captured on Hypixel:
 * <ul>
 *   <li>{@code "Experimentation Table"}: player heads "Superpairs" (lore "Charges: N/3"), "Chronomatron" and
 *       "Ultrasequencer"; a playable game's lore ends with "Click to play!", a used add-on says "On cooldown!".
 *       Add-ons are played first (they add Superpairs clicks).</li>
 *   <li>{@code "<Game> ➜ Stakes"}: one dye per tier ("High/Grand/Supreme/Transcendent/Metaphysical Experiment"),
 *       "Click to play!" in the lore when unlocked.</li>
 *   <li>{@code "Experiment Over"} (add-ons): the game's head with "Click to claim rewards!" and a "Decline" block,
 *       which is never clicked.</li>
 *   <li>{@code "Superpairs Rewards"}: closed once seen; one charge is then used, and the table is reopened for the
 *       next one (the module stops when the table has nothing left to play).</li>
 * </ul>
 * <p>Superpairs stakes cost XP levels ({@code "Starting cost: N XP Levels"}). With too few, the module uses the
 * Experience Bottles in the inventory, then (if allowed) buys bottles from the table's {@code "Experience Bottles"}
 * button, whose shop lists each bottle with {@code "Level When Applied: N"}; failing that it plays the best stakes
 * the level allows.
 *
 * <p>After a claim Hypixel closes the menu; with "Reopen Table" on, the module opens the enchanting table within reach
 * again (clicking the block itself, wherever the player faces) for the next game. It never walks, and never opens
 * the table on its own otherwise.
 */
public class AutoExperiments extends Module {
    static final String TABLE = "Experimentation Table";
    static final String STAKES = " ➜ Stakes";
    static final String OVER = "Experiment Over";
    static final String REWARDS = "Superpairs Rewards";
    static final String PLAY = "Click to play!";
    static final String CLAIM = "Click to claim rewards!";
    static final String[] TIERS = {"Beginner", "High", "Grand", "Supreme", "Transcendent", "Metaphysical"};

    private final BooleanSetting chronomatron = bool("Play Chronomatron", "Play the Chronomatron add-on.", true);
    private final BooleanSetting ultrasequencer = bool("Play Ultrasequencer", "Play the Ultrasequencer add-on.", true);
    private final BooleanSetting superpairs = bool("Play Superpairs",
            "Play Superpairs after the add-ons. Its stakes cost XP levels.", true);
    private final ModeSetting maxTier = mode("Max Tier",
            "Stakes to pick. \"Highest Unlocked\" picks the best tier your Enchanting level allows; choose a tier only "
                    + "to cap it lower.",
            new String[]{"Highest Unlocked", "Transcendent", "Supreme", "Grand", "High", "Beginner"}, 0);
    private final BooleanSetting reopen = bool("Reopen Table",
            "After a game, open the table again for the next one, repeating the click that opened it (no need to face it).", true);
    private final BooleanSetting ownBottles = bool("Use Own XP Bottles",
            "When the Superpairs stakes cost more XP levels than you have, use the Experience Bottles in your "
                    + "inventory first (Experience, Grand, Titanic or Colossal).", true);
    private final BooleanSetting buyBottles = bool("Buy XP Bottles",
            "When levels are still short, buy bottles from the table's Experience Bottles button. Costs coins. "
                    + "Off, or if buying fails: play the best stakes your level allows.", false);
    private final NumberSetting menuDelay = number("Menu Delay",
            "Ticks to wait in a menu before clicking (20 ticks = 1s).", 10, 2, 40, 1);

    private final List<Module> enabledByMe = new ArrayList<>();
    private int menuId = -1;
    private int wait;
    private int reopenCooldown;
    boolean claimedSinceOpen;
    /** A game or its claim menu is open; closing it, however, leads back to the table. */
    boolean inGame;
    /** The click that last opened the table; repeated to reopen it. */
    private LastInteraction.Click opener;
    private String last = "";

    /** XP levels the chosen Superpairs stakes cost while getting them (0 = not getting levels). */
    int needLevels;
    /** Getting levels failed (no bottle, no coins, no shop): play the stakes the level allows until a game starts. */
    private boolean levelsFailed;
    /** Buying from the bottle shop: the next table click is its button. */
    private boolean buying;
    private int shopClicks;
    private int shopWaitTicks;
    private int purchases;
    private boolean cannotAfford;
    /** Using an inventory bottle: ticks since it started (0 = not using one). */
    private int bottleStep;
    private int bottleSlot = -1;
    private int restoreSlot = -1;

    static final String BOTTLE_SHOP = "Experience Bottles";
    static final java.util.regex.Pattern LEVELS_COST = java.util.regex.Pattern.compile("(\\d[\\d,]*) XP Levels");
    static final java.util.regex.Pattern LEVEL_WHEN_APPLIED =
            java.util.regex.Pattern.compile("Level When Applied: (\\d[\\d,]*)");
    /** Safety cap on bottles bought for one game. */
    static final int MAX_PURCHASES = 12;

    public AutoExperiments() {
        super("Auto Experiments", Category.SKILLS,
                "Runs the Experimentation Table: add-ons, stakes, rewards and Superpairs, using the three solvers.");
        WorldListener.onChange(this::worldChanged);
    }

    /** The table is not in this world: nothing to go on with until the player opens one. */
    private void worldChanged() {
        inGame = false;
        claimedSinceOpen = false;
        int step = bottleStep;
        resetLevels();
        bottleStep = step; // ends by itself, with the hotbar slot put back
    }

    @Override
    protected void onEnable() {
        enabledByMe.clear();
        for (Module m : Arrays.asList(ModuleManager.get(AutoChronomatron.class), ModuleManager.get(AutoUltrasequencer.class),
                ModuleManager.get(AutoSuperpairs.class))) {
            if (m != null && !m.isEnabled()) {
                m.setEnabled(true);
                enabledByMe.add(m);
            }
        }
        menuId = -1;
        wait = 0;
        reopenCooldown = 0;
        claimedSinceOpen = false;
        inGame = false;
        last = "";
        resetLevels();
        levelsFailed = false;
    }

    private void resetLevels() {
        needLevels = 0;
        buying = false;
        shopClicks = 0;
        shopWaitTicks = 0;
        purchases = 0;
        cannotAfford = false;
        bottleStep = 0;
    }

    @Override
    protected void onChat(String text, net.minecraft.network.chat.Component raw, boolean overlay) {
        if (!overlay && buying && text.contains("You cannot afford this!")) {
            cannotAfford = true;
        }
    }

    @Override
    protected void onDisable() {
        for (Module m : enabledByMe) {
            m.setEnabled(false);
        }
        enabledByMe.clear();
    }

    /**
     * From a game until the table is open again, and while it gets the levels for one. Not once the player has left the
     * table: it goes on if they come back, but until then it only waits.
     */
    @Override
    public boolean hasControl() {
        return isEnabled() && (inGame || bottleStep > 0
                || (claimedSinceOpen && reopen.isEnabled() || needLevels > 0) && tableInReachNow());
    }

    @Override
    public void onTick() {
        if (reopenCooldown > 0) {
            reopenCooldown--;
        }
        if (bottleStep > 0) {
            useBottleTick();
            return;
        }
        if (!ContainerUtil.isOpen()) {
            menuId = -1;
            if (needLevels > 0 && !buying) {
                gatherLevels();
            }
            if (inGame) {
                // A game closed (finished, or left with Escape): the table comes next either way.
                inGame = false;
                claimedSinceOpen = true;
            }
            if (claimedSinceOpen && reopen.isEnabled() && reopenCooldown == 0) {
                if (reopenTable()) {
                    claimedSinceOpen = false;
                }
                reopenCooldown = 40;
            }
            return;
        }
        int id = ContainerUtil.containerId();
        if (id != menuId) {
            menuId = id;
            wait = menuDelay.getInt();
            String opened = ContainerUtil.title();
            if (opened.equals(TABLE)) {
                // Remember what opened the table (a block or an entity, whatever Hypixel answers to) to repeat it.
                LastInteraction.Click c = LastInteraction.within(3_000);
                if (c != null) {
                    opener = c;
                    io.github.bogdanvelicu.kelpie.util.client.ActionRecorder.changed("experiments", "table opened by",
                            c.block() != null ? "block " + c.block().getBlockPos().toShortString() + " "
                                    + Minecraft.getInstance().level.getBlockState(c.block().getBlockPos()).getBlock().getName().getString()
                                    : "entity " + describe(c.entityId()));
                }
            }
            inGame = opened.startsWith(AutoSuperpairs.TITLE_PREFIX) || opened.startsWith(AutoChronomatron.TITLE_PREFIX)
                    || opened.startsWith(AutoUltrasequencer.TITLE_PREFIX) || opened.equals(OVER);
        }
        if (wait > 0) {
            wait--;
            return;
        }
        String title = ContainerUtil.title();
        if (buying && ContainerUtil.findByLore("Level When Applied") >= 0) {
            onBottleShop();
        } else if (title.equals(TABLE) && buying) {
            onTableForBottles();
        } else if (buying && !title.endsWith(STAKES)) {
            // Some other menu (a Booster Cookie notice, a confirmation?) instead of the bottles: give it 3 seconds.
            if (++shopWaitTicks > 60) {
                levelsGaveUp("The Experience Bottles menu \"" + title + "\" shows no bottles to buy.");
            }
        } else if (title.equals(TABLE)) {
            onTable();
        } else if (title.endsWith(STAKES)) {
            onStakes();
        } else if (title.equals(OVER)) {
            int claim = ContainerUtil.findByLore(CLAIM);
            if (claim >= 0) {
                click(claim, "Claiming rewards");
                claimedSinceOpen = true;
            }
        } else if (title.equals(REWARDS)) {
            // One Superpairs charge is over, not the day (up to 3 charges): reopen the table, whose "Charges: N/3"
            // says whether another run is left; it stops when nothing is.
            ContainerUtil.close();
            claimedSinceOpen = true;
            ChatUtil.sendPrefixed("§7Auto Experiments: Superpairs done; checking the table for charges left.");
            last = "";
        }
    }

    private void onTable() {
        for (String game : nextGames()) {
            int slot = ContainerUtil.findByName(game);
            if (slot >= 0 && playable(game, ContainerUtil.lore(slot))) {
                click(slot, "Starting " + game);
                return;
            }
        }
        ContainerUtil.close();
        stop("Nothing left to play at the Experimentation Table.");
    }

    /**
     * "Click to play!" in the lore; Superpairs also counts with charges left (its lore says "Play add-ons first!"
     * while an add-on is still available; whether it then still opens was not observed).
     */
    static boolean playable(String game, List<String> lore) {
        if (lore.stream().anyMatch(l -> l.contains(PLAY))) {
            return true;
        }
        if (!game.equals("Superpairs")) {
            return false;
        }
        for (String l : lore) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("Charges: (\\d+)/").matcher(l);
            if (m.find()) {
                return Integer.parseInt(m.group(1)) > 0;
            }
        }
        return false;
    }

    private List<String> nextGames() {
        List<String> games = new ArrayList<>();
        if (chronomatron.isEnabled()) {
            games.add("Chronomatron");
        }
        if (ultrasequencer.isEnabled()) {
            games.add("Ultrasequencer");
        }
        if (superpairs.isEnabled()) {
            games.add("Superpairs");
        }
        return games;
    }

    private void onStakes() {
        int start = TIERS.length - 1 - maxTier.getIndex();
        int level = playerLevel();
        boolean shortOfLevels = false;
        for (int t = start; t >= 0; t--) {
            int slot = ContainerUtil.findByName(TIERS[t] + " Experiment");
            if (slot < 0 || ContainerUtil.lore(slot).stream().noneMatch(l -> l.contains(PLAY))) {
                continue;
            }
            int cost = levelsCost(ContainerUtil.lore(slot));
            if (cost > level) {
                if (!levelsFailed && (ownBottles.isEnabled() || buyBottles.isEnabled())) {
                    // Get the levels first (bottles), then come back to these stakes.
                    resetLevels();
                    needLevels = cost;
                    ContainerUtil.close();
                    ChatUtil.sendPrefixed("§7Auto Experiments: " + TIERS[t] + " stakes cost " + cost
                            + " XP levels, you have " + level + "; getting levels.");
                    return;
                }
                shortOfLevels = true;
                continue;
            }
            levelsFailed = false;
            click(slot, "Stakes: " + TIERS[t]);
            return;
        }
        ContainerUtil.close();
        stop(shortOfLevels ? "Not enough XP levels for any unlocked stakes."
                : maxTier.getIndex() == 0 ? "No unlocked stakes." : "No unlocked stakes at or below " + maxTier.getSelected() + ".");
    }

    /** The XP levels a stakes item costs ("Starting cost: 30 XP Levels"); 0 when the lore names none. */
    static int levelsCost(List<String> lore) {
        for (String l : lore) {
            java.util.regex.Matcher m = LEVELS_COST.matcher(l);
            if (m.find()) {
                return Integer.parseInt(m.group(1).replace(",", ""));
            }
        }
        return 0;
    }

    /**
     * The bottle to buy from the shop's {@code "Level When Applied: N"} lores (index = slot, null = no bottle): the
     * cheapest one that reaches {@code need}, else the one that raises the level most; -1 when none raises it.
     */
    static int chooseBottle(List<List<String>> lores, int level, int need) {
        int reach = -1, reachLevel = Integer.MAX_VALUE, most = -1, mostLevel = level;
        for (int i = 0; i < lores.size(); i++) {
            List<String> lore = lores.get(i);
            if (lore == null) {
                continue;
            }
            for (String l : lore) {
                java.util.regex.Matcher m = LEVEL_WHEN_APPLIED.matcher(l);
                if (!m.find()) {
                    continue;
                }
                int after = Integer.parseInt(m.group(1).replace(",", ""));
                if (after >= need && after < reachLevel) {
                    reach = i;
                    reachLevel = after;
                }
                if (after > mostLevel) {
                    most = i;
                    mostLevel = after;
                }
            }
        }
        return reach >= 0 ? reach : most;
    }

    private static int playerLevel() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p == null ? 0 : p.experienceLevel;
    }

    /** Out of menus with levels short: use an own bottle, else go buy (reopening the table), else give up. */
    private void gatherLevels() {
        int level = playerLevel();
        if (level >= needLevels) {
            ChatUtil.sendPrefixed("§7Auto Experiments: " + level + " XP levels; back to the stakes.");
            resetLevels();
            claimedSinceOpen = true;
            return;
        }
        if (ownBottles.isEnabled() && startOwnBottle()) {
            return;
        }
        if (buyBottles.isEnabled()) {
            buying = true;
            claimedSinceOpen = true;
            return;
        }
        levelsGaveUp("No Experience Bottles left in your inventory.");
    }

    private void levelsGaveUp(String why) {
        ChatUtil.sendPrefixed("§7Auto Experiments: " + why + " Playing the stakes your level allows.");
        resetLevels();
        levelsFailed = true;
        if (ContainerUtil.isOpen()) {
            ContainerUtil.close();
        }
        claimedSinceOpen = true;
    }

    private void onTableForBottles() {
        if (++shopClicks > 3) {
            levelsGaveUp("The Experience Bottles button doesn't open a shop.");
            return;
        }
        int slot = ContainerUtil.findByName(BOTTLE_SHOP);
        if (slot < 0) {
            levelsGaveUp("The table has no Experience Bottles button.");
            return;
        }
        click(slot, "Opening Experience Bottles");
        wait = Math.max(wait, 20);
    }

    private void onBottleShop() {
        int level = playerLevel();
        if (level >= needLevels) {
            ChatUtil.sendPrefixed("§7Auto Experiments: " + level + " XP levels; back to the stakes.");
            resetLevels();
            ContainerUtil.close();
            claimedSinceOpen = true;
            return;
        }
        if (cannotAfford) {
            levelsGaveUp("You can't afford the next Experience Bottle.");
            return;
        }
        if (purchases >= MAX_PURCHASES) {
            levelsGaveUp("Bought " + purchases + " bottles and still short.");
            return;
        }
        List<List<String>> lores = new ArrayList<>();
        for (int i = 0; i < ContainerUtil.containerSize(); i++) {
            ItemStack s = ContainerUtil.item(i);
            lores.add(s.isEmpty() ? null : ItemUtil.lore(s));
        }
        int slot = chooseBottle(lores, level, needLevels);
        if (slot < 0) {
            levelsGaveUp("No bottle in the shop would raise your level.");
            return;
        }
        purchases++;
        click(slot, "Buying " + ItemUtil.name(ContainerUtil.item(slot)));
        wait = Math.max(wait, 20); // let the level update before the next pick
    }

    /** True for an Experience Bottle of any size (Experience, Grand, Titanic, Colossal). */
    static boolean isXpBottle(ItemStack s) {
        return !s.isEmpty() && ItemUtil.name(s).endsWith("Experience Bottle");
    }

    /**
     * Starts using an inventory bottle: a hotbar one directly, else one from the main inventory swapped into an empty
     * hotbar slot. False if there is none (or no free hotbar slot for it).
     */
    private boolean startOwnBottle() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null) {
            return false;
        }
        var inv = p.getInventory();
        int hotbar = -1, main = -1, empty = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (isXpBottle(s)) {
                if (i < 9 && hotbar < 0) {
                    hotbar = i;
                } else if (i >= 9 && main < 0) {
                    main = i;
                }
            } else if (i < 9 && s.isEmpty() && empty < 0) {
                empty = i;
            }
        }
        if (hotbar < 0) {
            if (main < 0 || empty < 0) {
                return false;
            }
            // Player inventory menu: slots 9-35 are the main inventory, the button is the hotbar slot to swap with.
            mc.gameMode.handleContainerInput(p.inventoryMenu.containerId, main, empty,
                    net.minecraft.world.inventory.ContainerInput.SWAP, p);
            hotbar = empty;
        }
        ChatUtil.sendPrefixed("§7Auto Experiments: Using " + ItemUtil.name(inv.getItem(hotbar).isEmpty()
                ? inv.getItem(main) : inv.getItem(hotbar)) + " (" + playerLevel() + "/" + needLevels + " levels)");
        bottleSlot = hotbar;
        restoreSlot = InputManager.selectedHotbar();
        bottleStep = 1;
        return true;
    }

    /** Select the bottle, use it in the air (not on the table under the crosshair), switch back, let XP land. */
    private void useBottleTick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        int step = bottleStep++;
        if (p == null || mc.gameMode == null) {
            bottleStep = 0;
            return;
        }
        if (step == 1) {
            InputManager.selectHotbar(bottleSlot);
        } else if (step == 3) {
            if (isXpBottle(p.getMainHandItem())) {
                mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
            }
        } else if (step == 5) {
            InputManager.selectHotbar(restoreSlot);
        } else if (step >= 25) {
            bottleStep = 0; // gatherLevels runs again next tick with the new level
        }
    }

    private void click(int slot, String what) {
        ContainerUtil.leftClick(slot);
        wait = menuDelay.getInt();
        if (!what.equals(last)) {
            last = what;
            ChatUtil.sendPrefixed("§7Auto Experiments: " + what);
        }
    }

    private void stop(String why) {
        ChatUtil.sendPrefixed("§7Auto Experiments: " + why);
        setEnabled(false);
    }

    /**
     * Opens the table again: repeats the click that opened it last (block or entity) while that is still in reach,
     * else clicks an enchanting table within reach. False if neither is there.
     */
    private boolean reopenTable() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (mc.gameMode == null || p == null || mc.level == null) {
            return false;
        }
        HitResult hit = toReopen();
        if (hit instanceof EntityHitResult e) {
            mc.gameMode.interact(p, e.getEntity(), e, InteractionHand.MAIN_HAND);
        } else if (hit instanceof BlockHitResult b) {
            mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, b);
        } else {
            return false;
        }
        //? if >=26.4 {
        p.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
        //?} else {
        /*p.swing(InteractionHand.MAIN_HAND);*/
        //?}
        return true;
    }

    /** Whether {@link #reopenTable} has something to click. */
    boolean tableInReachNow() {
        return toReopen() != null;
    }

    /** What opens the table from here: the last opening click if still in reach, else an enchanting table; or null. */
    private HitResult toReopen() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            return null;
        }
        Vec3 eye = p.getEyePosition();
        if (opener != null && opener.block() != null && eye.distanceTo(opener.block().getLocation()) <= OPEN_REACH) {
            return opener.block();
        }
        if (opener != null && opener.entityId() >= 0) {
            Entity e = mc.level.getEntity(opener.entityId());
            if (e != null && e.isAlive() && eye.distanceTo(e.getBoundingBox().getCenter()) <= OPEN_REACH) {
                return new EntityHitResult(e, e.getBoundingBox().getCenter());
            }
        }
        return tableInReach();
    }

    private static String describe(int entityId) {
        Minecraft mc = Minecraft.getInstance();
        Entity e = mc.level == null ? null : mc.level.getEntity(entityId);
        return e == null ? "#" + entityId : net.minecraft.world.entity.EntityType.getKey(e.getType()).getPath() + " '" + e.getName().getString() + "' at "
                + e.blockPosition().toShortString();
    }

    /** Reach for repeating the opening click: within the 4.5 blocks a player reaches, with a margin. */
    static final double OPEN_REACH = 4.4;

    /** Reach for opening the table: under the 4.5 blocks a survival player reaches, with a margin. */
    static final double TABLE_REACH = 4.0;

    /**
     * The nearest enchanting table within {@link #TABLE_REACH} of the eyes with a clear line to it, as a hit on its
     * face toward the player; null if none.
     */
    private static BlockHitResult tableInReach() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (mc.level == null || p == null) {
            return null;
        }
        Vec3 eye = p.getEyePosition();
        BlockPos base = p.blockPosition();
        BlockHitResult best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(base.offset(-5, -2, -5), base.offset(5, 3, 5))) {
            if (!mc.level.getBlockState(pos).is(Blocks.ENCHANTING_TABLE)) {
                continue;
            }
            Vec3 c = new Vec3(pos.getX() + 0.5, pos.getY() + 0.375, pos.getZ() + 0.5); // the table is 0.75 high
            double d = eye.distanceTo(c);
            if (d > TABLE_REACH || d >= bestD) {
                continue;
            }
            BlockHitResult h = mc.level.clip(new ClipContext(eye, c, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
            if (h.getType() == HitResult.Type.BLOCK && h.getBlockPos().equals(pos)) {
                best = h;
                bestD = d;
            }
        }
        return best;
    }
}
