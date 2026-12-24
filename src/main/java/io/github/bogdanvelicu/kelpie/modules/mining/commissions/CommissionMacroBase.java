package io.github.bogdanvelicu.kelpie.modules.mining.commissions;

import io.github.bogdanvelicu.kelpie.modules.common.Travel;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.modules.common.BlockMiner;
import io.github.bogdanvelicu.kelpie.modules.common.MacroHud;
import io.github.bogdanvelicu.kelpie.modules.common.MiningCommon;
import io.github.bogdanvelicu.kelpie.modules.common.MiningRoutes;
import io.github.bogdanvelicu.kelpie.modules.common.RouteWalker;
import io.github.bogdanvelicu.kelpie.modules.mining.MiningBlocks;
import io.github.bogdanvelicu.kelpie.modules.mining.PickaxeAbility;
import io.github.bogdanvelicu.kelpie.util.client.ChatUtil;
import io.github.bogdanvelicu.kelpie.modules.common.Engage;
import io.github.bogdanvelicu.kelpie.modules.common.FightBack;
import io.github.bogdanvelicu.kelpie.modules.common.Weapon;
import io.github.bogdanvelicu.kelpie.modules.common.WeaponChoice;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.container.ContainerUtil;
import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.MiningEvents;
import io.github.bogdanvelicu.kelpie.util.hypixel.ZoneMap;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.input.InputSequence;
import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.path.PathSettings;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import io.github.bogdanvelicu.kelpie.util.rotation.Raycast;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationRequest;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationTarget;
import io.github.bogdanvelicu.kelpie.util.world.EntityScanner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The loop a commission macro runs: choose a commission, travel to it, work on it, claim it, choose again.
 *
 * <ul>
 *   <li>Choosing reads the tab list ({@link CommissionsMacro#parseTab}). A finished commission is claimed first;
 *       otherwise the nearest one the macro knows how to do ({@link #taskFor}) is taken, together with any others the
 *       same ore counts for.</li>
 *   <li>Travelling walks (or teleports, {@link #travel}) to the zone, a spot of the player's, or along a route, and picks
 *       the vein to stand at while on the way.</li>
 *   <li>Working mines ({@link BlockMiner}) or hunts the commission's mob ({@link Engage}) until the tab list shows it
 *       done. A commission whose progress stands still, or whose mob is nowhere to be found, is left for another.</li>
 *   <li>Claiming opens the Commissions menu with the Royal Pigeon or at an Emissary and clicks every finished entry.</li>
 * </ul>
 *
 * <p>It switches itself off when it leaves the island, has no mining tool, cannot open the menu
 * {@value #MAX_CLAIM_FAILURES} times running, or has nothing left it can do.
 */
public abstract class CommissionMacroBase extends Module {
    public enum State {
        CHOOSING("Choosing a commission"), TRAVELLING("On the way"), WORKING("Working on it"),
        CLAIMING("Claiming"), IDLE("Off");

        final String label;

        State(String label) {
            this.label = label;
        }
    }

    /** What a commission needs: blocks to mine (rank map) or a mob to kill, and where to go first. */
    public record Task(String commission, Map<MiningBlocks.Kind, Integer> kinds, String mob, BlockPos spot,
                MiningRoutes.Route route, BlockPos area, String zone) {
        Task(String commission, Map<MiningBlocks.Kind, Integer> kinds, String mob, BlockPos spot,
             MiningRoutes.Route route) {
            this(commission, kinds, mob, spot, route, null, null);
        }

        public Task(String commission, Map<MiningBlocks.Kind, Integer> kinds, String mob, BlockPos spot,
                    MiningRoutes.Route route, BlockPos area) {
            this(commission, kinds, mob, spot, route, area, null);
        }

        /**
         * Whether {@code p} may be mined for this task: inside its zone by the {@link ZoneMap} (the sidebar's zones,
         * learned), else, where the map knows nothing near, within {@link DwarvenAreas#AREA_RADIUS} of its point.
         */
        public boolean inArea(BlockPos p) {
            if (area == null) {
                return true;
            }
            if (zone != null && !HypixelUtil.simulating()) {
                ZoneMap.Found f = ZoneMap.zoneAt(DwarvenAreas.ISLAND, p);
                if (f != null) {
                    return DwarvenAreas.sameZone(f.zone(), zone);
                }
            }
            return p.closerThan(area, DwarvenAreas.AREA_RADIUS);
        }

        boolean mining() {
            return kinds != null && !kinds.isEmpty();
        }
    }

    static final int SEARCH_RADIUS = 48;
    /** Pickobulus breaks the ore within this many blocks of where it lands. */
    static final double PICKOBULUS_RADIUS = 2.5;
    static final int MENU_TIMEOUT = 60;
    static final int MAX_CLAIM_FAILURES = 3;
    static final int HUNT_TIMEOUT = 60 * 20;
    /** Within this many blocks of a hunt area the macro searches instead of walking there. */
    static final int HUNT_AREA_RADIUS = 24;

    /** Nametag words that count for a hunt: Goblin Slayer counts every goblin kind. */
    static final String STAR_SENTRY = "Star Sentry";

    static List<String> huntNames(String mob) {
        return mob.equals("Goblin") ? List.of("Goblin", "Knifethrower", "Fireslinger", "Weakling") : List.of(mob);
    }

    /** Where a hunted mob lives (observed live), or null when it spawns anywhere / is unknown. */
    static BlockPos huntArea(String mob) {
        return switch (mob) {
            case "Goblin" -> new BlockPos(-120, 142, 114); // Goblin Burrows: on the cavern floor (150 was mid-air)
            case "Glacite Walker" -> new BlockPos(0, 128, 166); // Great Ice Wall
            case "Treasure Hoarder" -> new BlockPos(-121, 206, -60); // Upper Mines, at their burrow
            // Star Sentries guard the Fallen Star, wherever chat last said it crashed (unknown: null).
            case STAR_SENTRY -> {
                String z = MiningEvents.fallenStar();
                yield z == null ? null : DwarvenAreas.zonePoint(z);
            }
            default -> null;
        };
    }

    protected final BlockMiner miner = new BlockMiner(this);
    protected State state = State.IDLE;
    protected Task task;
    protected int timer;
    protected int idleTicks;
    protected int claimed;
    protected long startMs;
    private PathExecutor walker;
    private BlockPos walkTarget;
    /** Where the macro is walking to stand in the middle of a vein (see {@link #standSpot}). */
    private BlockPos standTarget;
    /** Whether the stand spot was chosen since arriving (so the first ore is mined from the middle, not the edge). */
    private boolean positioned;
    /** The commission being worked on, as an outcome record (see {@code util.feedback}); null between commissions. */
    private io.github.bogdanvelicu.kelpie.util.feedback.Attempt commissionAttempt;

    private void endCommission(io.github.bogdanvelicu.kelpie.util.feedback.Attempt.Outcome outcome, String cause) {
        if (commissionAttempt != null) {
            commissionAttempt.end(outcome, cause);
            commissionAttempt = null;
        }
    }

    /** The Raffle being run in place of the commission, or null (see {@link #tickEvent}). */
    private RaffleRun raffle;
    private final Set<BlockPos> badStands = new HashSet<>();
    private RouteWalker routeWalker;
    private InputSequence opening;
    private boolean menuSeen;
    private int lastClaimTick;
    private boolean viaEmissary;
    private RouteWalker emissaryWalker;
    private int emissaryTick;
    /** Task blocks around the commission's area, read while travelling there to pick the vein ({@link #chooseVein}). */
    private io.github.bogdanvelicu.kelpie.util.world.BlockScanner.Scan veinScan;
    /** Exposed titanium for titanium tasks ({@link #seekTitanium}). */
    private io.github.bogdanvelicu.kelpie.util.world.BlockScanner.Scan titaniumScan;
    /** Where the walk to the commission goes: the area, until a vein in it is chosen. */
    private Goal goToGoal;
    private int veinChecks;
    private int titaniumChecks;
    /** Radius around an area's point searched for its veins. */
    static final double VEIN_RADIUS = 28;
    /** Titanium this far away is walked to when none is in reach. */
    static final double TITANIUM_SEEK = 40;
    /** A single leftover titanium is walked to only this close (blocks); farther it takes two in reach of one spot. */
    static final double LONE_TITANIUM = 8;
    /** Titanium within this many blocks of another player's mining (in the last {@link #ACTIVE_MS}) is theirs. */
    static final double ACTIVE_RADIUS = 7;
    static final long ACTIVE_MS = 20_000;
    /** Fresh plans after a failed walk to the commission spot. */
    private int goToTries;
    static final int MAX_GO_TO_TRIES = 2;
    /** Reaching and clicking the Emissary once the route is walked. */
    private Engage emissaryEngage;
    /** Until when a Commissions menu that opens again after a claim visit is closed (a late click reopens it). */
    private int closeStrayMenusUntil;
    private BlockPos pickoAt;
    private RotationRequest pickoAim;
    private int pickoTicks;
    static final double EMISSARY_RANGE = 6;
    /** How close to an Emissary's spot the walk ends (it stands on its own block, often behind a counter). */
    static final int EMISSARY_STAND = 2;
    private int toolSlot;
    private final WeaponChoice weapons = new WeaponChoice(this::say);
    private Entity mob;
    /** Reaching and hitting the hunted mob. */
    private Engage engage;
    /** Goblin chase: where mining stopped, the walk after the goblin (or back), its goal, the aim, ticks spent. */
    private BlockPos goblinHome;
    private PathExecutor chase;
    private BlockPos chaseGoal;
    /** Reaching and hitting the goblin being chased. */
    private Engage goblinEngage;
    /** Goblins left alone: out of reach, or the server said they belong to someone else. */
    private final java.util.Set<Integer> skippedGoblins = new java.util.HashSet<>();
    private int goblinTicks;
    private int homeTries;
    private final List<String> unsupported = new ArrayList<>();
    private final Set<Integer> tapped = new HashSet<>();
    /** Lines already said this run by {@link #warnOnce}. */
    private final Set<String> warned = new HashSet<>();
    /** Commissions given up on this run (hunts that found no mob). */
    private final Set<String> skippedTasks = new HashSet<>();
    private final PickaxeAbility ability = new PickaxeAbility(this);
    private Entity goblin;
    /** Mobs that attack while the macro mines; {@link #goblin} is one of them while {@link #hitsBack}. */
    private final FightBack fightBack = new FightBack();
    private boolean hitsBack;
    private int noMobTicks;
    private int claimFailures;
    private int emissaryFailures;
    /** Commissions-menu slot clicked last; counted as claimed once it stops being claimable. */
    private int pendingClaim = -1;
    private boolean claimedThisVisit;
    /**
     * Commissions that showed DONE when a claim visit ended, and when: the tab list lags a few seconds behind a
     * claim, so these are not claimed again until it refreshes (or {@value #TAB_LAG_TICKS} ticks pass).
     */
    private final java.util.Set<String> justClaimed = new java.util.HashSet<>();
    private int justClaimedAt;
    static final int TAB_LAG_TICKS = 200;
    /** Clicks per Commissions-menu slot this visit; a slot that stays claimable is left after three. */
    private final Map<Integer, Integer> slotClicks = new java.util.HashMap<>();
    /** Walks to a hunt's area that ended short; at three the commission is skipped. */
    private int huntWalkFailures;
    /** Moving a better tool from the inventory onto the hotbar ({@link MiningCommon#fetch}), or null. */
    private io.github.bogdanvelicu.kelpie.util.input.InputSequence fetching;
    /** Hits landed on commission mobs (gametest view). */
    public int hits;
    /** Last status line printed (gametest view). */
    public String lastMessage = "";

    protected CommissionMacroBase(String name, Category category, String description) {
        super(name, category, description);
        // The server said the held tool is too weak for a block: hold a stronger one from now on.
        MiningCommon.onToolTooWeak(() -> {
            if (isEnabled() && toolSlot >= 0) {
                toolSlot = MiningCommon.toolSlot();
                DebugLog.log("commissions", "tool too weak, now slot " + toolSlot);
            }
        });
    }

    // ------------------------------------------------------------------ per macro

    @Override
    public boolean hasControl() {
        return isEnabled();
    }

    /** The island ("Dwarven Mines"). */
    protected abstract String island();

    /** What to do for a commission, or null when the macro can't do it. */
    /** Pickobulus is thrown only with this much ore within 6 blocks. */
    public static final int PICKOBULUS_MIN_ORE = 30;

    protected abstract Task taskFor(CommissionsMacro.Commission c);

    protected abstract String statsTitle();

    /** How far away a block may be and still be mined. */
    protected final double reach() {
        return Raycast.blockReach();
    }

    protected abstract boolean sneak();

    /** Hit Each Mob Once: leave a mob after one hit. */
    protected boolean oneTap() {
        return false;
    }

    /** Attack Rare Goblins: go after Golden and Diamond Goblins seen while mining. */
    protected boolean attackGoblins() {
        return false;
    }

    /** Avoid Fresh Holes (see {@code MiningHeat}). */
    protected boolean avoidFreshHoles() {
        return false;
    }

    /** Mined Blocks Heatmap. */
    protected boolean heatmap() {
        return false;
    }

    // ------------------------------------------------------------------ view

    public State state() {
        return state;
    }

    public String currentCommission() {
        return task == null ? "" : task.commission();
    }

    public int claimed() {
        return claimed;
    }

    public int blocksMined() {
        return miner.broken;
    }

    protected void say(String msg) {
        lastMessage = msg;
        ChatUtil.sendPrefixed(msg);
        DebugLog.log(getName().toLowerCase(Locale.ROOT).replace(' ', '-'), msg);
    }

    /** {@link #say} {@code msg} once per run (for checks that repeat every tick). */
    protected void warnOnce(String msg) {
        if (warned.add(msg)) {
            say(msg);
        }
    }

    protected CommissionsMacro shared() {
        return ModuleManager.get(CommissionsMacro.class);
    }

    @Override
    public io.github.bogdanvelicu.kelpie.module.Module sharedSettings() {
        return shared();
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onEnable() {
        state = State.CHOOSING;
        task = null;
        timer = 0;
        idleTicks = 0;
        claimed = 0;
        justClaimed.clear();
        unsupported.clear();
        tapped.clear();
        warned.clear();
        skippedTasks.clear();
        stalledUntil.clear();
        watchName = null;
        ability.reset();
        pickoAt = null;
        resetGoblin();
        noMobTicks = 0;
        claimFailures = 0;
        emissaryFailures = 0;
        pendingClaim = -1;
        hits = 0;
        startMs = Clock.now();
        lastMessage = "";
        if (!HypixelUtil.inArea(island())) {
            say("§cThis macro only works in the " + island() + ".");
            setEnabled(false);
            return;
        }
        CommissionsMacro sh = shared();
        weapons.pick(); // what is held now, before the mining tool is
        toolSlot = MiningCommon.toolSlot();
        int[] move = MiningCommon.upgrade();
        if (move != null) {
            // A better tool (a drill, say) sits in the inventory: onto the hotbar first.
            DebugLog.log("commissions", "better tool in inventory slot " + move[0] + ": to hotbar slot " + move[1]);
            fetching = MiningCommon.fetch(this, move);
            toolSlot = move[1];
        }
        if (toolSlot < 0) {
            say("§cPut a pickaxe, drill or gauntlet on your hotbar first.");
            setEnabled(false);
        }
    }

    @Override
    protected void onDisable() {
        endCommission(io.github.bogdanvelicu.kelpie.util.feedback.Attempt.Outcome.ABANDONED, "module off");
        if (raffle != null) {
            raffle.cancel();
            raffle = null;
        }
        miner.close();
        closeScans();
        stopMotion();
        if (opening != null) {
            opening.cancel();
            opening = null;
        }
        if (emissaryWalker != null) {
            emissaryWalker.cancel();
            emissaryWalker = null;
        }
        if (ContainerUtil.isOpen() && ContainerUtil.titleContains("Commissions")) {
            ContainerUtil.close();
        }
        state = State.IDLE;
    }

    @Override
    protected void onChat(String text, Component raw, boolean overlay) {
        if (!overlay) {
            ability.onChat(text);
            if (raffle != null) {
                raffle.onChat(text.trim());
            }
            if (text.contains("This goblin does not belong to you") && goblin != null) {
                // Another player's goblin takes no damage from us (hit eleven times).
                DebugLog.log("commissions", "the goblin belongs to someone else; leaving it");
                skippedGoblins.add(goblin.getId());
                dropGoblin();
            }
        }
    }

    protected void set(State s) {
        if (s != state) {
            state = s;
            timer = 0;
            idleTicks = 0;
        }
    }

    /** Cancels walks, mining, held keys and rotations. */
    protected void stopMotion() {
        if (walker != null) {
            walker.cancel();
            walker = null;
        }
        if (routeWalker != null) {
            routeWalker.cancel();
            routeWalker = null;
        }
        if (emissaryEngage != null) {
            emissaryEngage.cancel();
            emissaryEngage = null;
        }
        walkTarget = null;
        standTarget = null;
        positioned = false;
        mob = null;
        cancelEngage();
        resetGoblin();
        miner.stop();
        InputManager.releaseAll(this);
        RotationManager.cancelAll(this);
    }

    // ------------------------------------------------------------------ tick

    @Override
    public void onTick() {
        io.github.bogdanvelicu.kelpie.util.client.ActionRecorder.changed(getName(), "state", state);
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            return;
        }
        if (fetching != null) {
            if (fetching.isRunning()) {
                return; // the inventory is open, moving the tool
            }
            fetching = null;
        }
        if (heatmap()) {
            io.github.bogdanvelicu.kelpie.modules.common.MiningHeat.render();
        }
        if (!HypixelUtil.inArea(island())) {
            say("§cThis macro only works in the " + island() + ".");
            setEnabled(false);
            return;
        }
        timer++;
        miner.reach = reach();
        miner.sneak = sneak();
        if (state != State.CLAIMING && timer < closeStrayMenusUntil && ContainerUtil.isOpen()
                && ContainerUtil.titleContains("Commissions")) {
            ContainerUtil.close(); // reopened by a click still on its way when the visit ended
            return;
        }
        if (tickEvent(p)) {
            return;
        }
        if (timer % 20 == 0) {
            readSentryWanted();
        }
        switch (state) {
            case CHOOSING -> check();
            case CLAIMING -> claim();
            case TRAVELLING -> goTo();
            case WORKING -> {
                if (!watchProgress()) {
                    doCommission(p);
                }
            }
            default -> {
            }
        }
    }

    private void check() {
        List<CommissionsMacro.Commission> list = CommissionsMacro.parseTab();
        if (list.isEmpty()) {
            if (timer > 60) {
                say("§cThe tab list shows no commissions. Turn their widget on with /widget.");
                setEnabled(false);
            }
            return;
        }
        boolean lagging = false;
        for (CommissionsMacro.Commission c : list) {
            if (c.done() && stale(c)) {
                lagging = true;
            } else if (c.done()) {
                startClaim();
                return;
            }
        }
        List<String> events = new ArrayList<>();
        List<Task> doable = new ArrayList<>();
        List<Task> stalledOnes = new ArrayList<>();
        List<Task> deferred = new ArrayList<>();
        MiningEvents.Event running = MiningEvents.current();
        for (CommissionsMacro.Commission c : list) {
            if (skippedTasks.contains(c.name()) || c.done()) {
                continue;
            }
            MiningEvents.Kind needs = CommissionsMacro.eventOf(c.name());
            // An event commission is only worked on while its event runs, and only the kinds done like any other
            // (2x Powder: mithril); the Raffle has its own run (tickEvent), the Goblin Raid none yet.
            if (needs != null && (needs != MiningEvents.Kind.DOUBLE_POWDER || running == null || running.kind() != needs)) {
                events.add(c.name());
                continue;
            }
            Task t = taskFor(c);
            if (t != null && STAR_SENTRY.equals(t.mob()) && huntArea(STAR_SENTRY) == null && sighted(STAR_SENTRY) == null) {
                deferred.add(t); // nowhere known to look: other commissions first, sentries punched when met
            } else if (t != null && stalled(c.name())) {
                stalledOnes.add(t);
            } else if (t != null) {
                doable.add(t);
            } else if (!unsupported.contains(c.name())) {
                unsupported.add(c.name());
                say("§eLeaving " + c.name() + " to you, this macro can't do it.");
            }
        }
        LocalPlayer me = Minecraft.getInstance().player;
        BlockPos at = me == null ? null : me.blockPosition();
        Task next = nearest(doable, at, this::sighted);
        if (next == null && !deferred.isEmpty()) {
            next = deferred.getFirst(); // nothing else: go looking (hunt patrols the zones a star falls in)
        }
        if (next == null && !stalledOnes.isEmpty()) {
            // Everything left made no progress last time: try again (the cause may have passed) rather than stop.
            next = nearest(stalledOnes, at, this::sighted);
            stalledUntil.remove(next.commission());
            DebugLog.log("commissions", "only stalled commissions left; trying " + next.commission() + " again");
        }
        if (next != null) {
            Task chosen = preferZone(next, doable, at);
            Task both = alongside(chosen, doable, at);
            if (both != chosen) {
                DebugLog.log("commissions", chosen.commission() + ": also mining for " + String.join(", ", doable.stream()
                        .filter(t -> t != chosen && t.mining() && both.kinds().keySet().containsAll(t.kinds().keySet()))
                        .map(Task::commission).toList()));
            }
            startTask(both);
            return;
        }
        if (lagging) {
            return; // a commission just claimed still shows DONE: wait for the tab list to show its replacement
        }
        if (timer > 40) {
            say(events.isEmpty() ? "§cNone of your commissions is one this macro can do, stopping."
                    : "§eOnly event commissions left (" + String.join(", ", events)
                            + "); they progress during the Goblin Raid / Raffle / 2x Powder events. Disabling.");
            setEnabled(false);
        }
    }

    /**
     * A zone commission for the same ore instead of a generic one ("Rampart's Quarry Titanium" over "Titanium Miner"):
     * ore mined in the zone counts for both, so the zone one first finishes two where the generic one first left the
     * zone's for another trip. The nearest such zone; {@code next} itself when there is none.
     */
    static Task preferZone(Task next, List<Task> doable, BlockPos at) {
        if (!next.mining() || next.area() != null) {
            return next;
        }
        List<Task> zones = new ArrayList<>();
        for (Task t : doable) {
            if (t != next && t.mining() && t.area() != null
                    && t.kinds().keySet().stream().anyMatch(next.kinds()::containsKey)) {
                zones.add(t);
            }
        }
        return zones.isEmpty() ? next : nearest(zones, at);
    }

    /**
     * {@code next} with the blocks of the other mining commissions that progress in the same place added: one with no
     * area ("Mithril Miner", "Titanium Miner") counts wherever it is mined, and one whose area the work happens in
     * counts there too. Mining only the chosen commission's ore left the generic one for a separate trip afterwards.
     * The chosen commission's own ranks win where they overlap; it stays the one that ends the
     * task. {@code next} itself when nothing joins.
     */
    static Task alongside(Task next, List<Task> doable, BlockPos at) {
        if (!next.mining()) {
            return next;
        }
        Map<MiningBlocks.Kind, Integer> kinds = new java.util.LinkedHashMap<>(next.kinds());
        for (Task t : doable) {
            if (t == next || !t.mining()) {
                continue;
            }
            boolean here = t.area() == null
                    || next.area() != null && next.area().equals(t.area())
                    || next.area() == null && at != null && t.inArea(at);
            if (here) {
                t.kinds().forEach(kinds::putIfAbsent);
            }
        }
        return kinds.size() == next.kinds().size() ? next
                : new Task(next.commission(), kinds, next.mob(), next.spot(), next.route(), next.area(), next.zone());
    }

    /**
     * The task to do first: the one whose place is closest to {@code from}, so a commission already being worked on (or
     * one next door) is not left for one across the map. A task's place is its area, else its spot, else the nearest
     * waypoint of its route; a hunt's place is where its mob lives (unknown: last); mining with no place (done wherever the player is) counts as here. Ties keep tab-list order.
     */
    static Task nearest(List<Task> tasks, BlockPos from) {
        return nearest(tasks, from, mob -> null);
    }

    /**
     * {@link #nearest(List, BlockPos)}, where a hunt whose mob is in sight ({@code sighted} gives where, or null)
     * is as far as that mob: a Star Sentry next to the player beats a mining area across the map.
     */
    static Task nearest(List<Task> tasks, BlockPos from, java.util.function.Function<String, BlockPos> sighted) {
        if (tasks.isEmpty()) {
            return null;
        }
        if (from == null) {
            return tasks.getFirst();
        }
        Task best = null;
        double bestD = Double.MAX_VALUE;
        for (Task t : tasks) {
            BlockPos seen = t.mob() == null ? null : sighted.apply(t.mob());
            double d = seen != null ? Math.sqrt(from.distSqr(seen)) : distanceTo(t, from);
            if (d < bestD) {
                best = t;
                bestD = d;
            }
        }
        return best;
    }

    static final double UNKNOWN_PLACE = 1e6;

    /** How far {@code from} is from where {@code t} is done (0 inside its area or when it has no place). */
    static double distanceTo(Task t, BlockPos from) {
        if (t.area() != null) {
            return Math.max(0, Math.sqrt(from.distSqr(t.area())) - DwarvenAreas.AREA_RADIUS);
        }
        if (t.spot() != null) {
            return Math.sqrt(from.distSqr(t.spot()));
        }
        if (t.route() != null && !t.route().waypoints().isEmpty()) {
            double d = Double.MAX_VALUE;
            for (BlockPos w : t.route().waypoints()) {
                d = Math.min(d, Math.sqrt(from.distSqr(w)));
            }
            return d;
        }
        if (t.mob() == null) {
            return 0; // mining that can be done anywhere
        }
        BlockPos home = huntArea(t.mob());
        // A mob with no known home may be nowhere near: after every commission with a known place.
        return home == null ? UNKNOWN_PLACE : Math.max(0, Math.sqrt(from.distSqr(home)) - HUNT_AREA_RADIUS);
    }

    /** Where the nearest {@code mob} in sight is (as the hunt finds them), or null. */
    private BlockPos sighted(String mob) {
        List<String> names = huntNames(mob);
        return EntityScanner.query().within(SEARCH_RADIUS)
                .where(e -> EntityUtil.isMob(e) && !tapped.contains(e.getId()))
                .where(e -> EntityScanner.nametagOf(e).map(a -> names.stream().anyMatch(
                        HypixelUtil.strip(a.getDisplayName().getString())::contains)).orElse(false))
                .alive().nearest().map(Entity::blockPosition).orElse(null);
    }

    // ------------------------------------------------------------------ progress watchdog

    /** A commission whose tab percentage has not moved for this long (ms) while being worked on is set aside. */
    static final long STALL_MS = 3 * 60_000;
    /** For this long (ms), unless nothing else is left. */
    static final long STALL_SKIP_MS = 10 * 60_000;

    private final Map<String, Long> stalledUntil = new HashMap<>();
    private String watchName;
    private double watchFraction = -1;
    private long watchSince;

    private boolean stalled(String commission) {
        Long until = stalledUntil.get(commission);
        return until != null && System.currentTimeMillis() < until;
    }

    /**
     * The safety net under every commission: while one is worked on, its tab percentage must move. When it has not
     * for {@value #STALL_MS} ms (wrong place, a block that never breaks, a commission that needs an event), the macro
     * says so, sets it aside for {@value #STALL_SKIP_MS} ms and picks another. True when it gave up on the task.
     */
    private boolean watchProgress() {
        if (task == null) {
            watchName = null;
            return false;
        }
        long now = System.currentTimeMillis();
        if (!task.commission().equals(watchName)) {
            watchName = task.commission();
            watchFraction = -1;
            watchSince = now;
        }
        if (timer % 20 != 0) {
            return false;
        }
        for (CommissionsMacro.Commission c : CommissionsMacro.parseTab()) {
            if (c.name().equals(watchName)) {
                if (c.fraction() > watchFraction + 1e-9 || c.done()) {
                    if (watchFraction >= 0) {
                        watchSince = now;
                    }
                    watchFraction = c.fraction();
                }
                break;
            }
        }
        if (now - watchSince < STALL_MS) {
            return false;
        }
        say("§e" + watchName + " has not moved from " + Math.round(Math.max(0, watchFraction) * 100) + "% in "
                + STALL_MS / 60_000 + " minutes; trying another commission.");
        DebugLog.log("commissions", "stalled: " + watchName + " at " + watchFraction + " since " + (now - watchSince) / 1000 + " s");
        stalledUntil.put(watchName, now + STALL_SKIP_MS);
        io.github.bogdanvelicu.kelpie.util.feedback.Incidents.report("no_progress", watchName, commissionAttempt);
        endCommission(io.github.bogdanvelicu.kelpie.util.feedback.Attempt.Outcome.TIMEOUT, "no_progress");
        watchName = null;
        miner.stop();
        stopMotion();
        resetGoblin();
        RotationManager.cancelAll(this);
        task = null;
        set(State.CHOOSING);
        return true;
    }

    /** A DONE commission that was already claimed and the tab list has not caught up yet. */
    private boolean stale(CommissionsMacro.Commission c) {
        return justClaimed.contains(c.name()) && timer - justClaimedAt < TAB_LAG_TICKS;
    }

    private void startTask(Task t) {
        endCommission(io.github.bogdanvelicu.kelpie.util.feedback.Attempt.Outcome.ABANDONED, "another commission");
        commissionAttempt = io.github.bogdanvelicu.kelpie.util.feedback.Attempts.begin(getName(), "commission", t.commission());
        task = t;
        patrolLeft = null;
        noMobTicks = 0;
        huntWalkFailures = 0;
        positioned = false;
        standTarget = null;
        badStands.clear();
        stopMotion();
        miner.targets(this::isTaskBlock, this::rankOf);
        miner.spread(avoidFreshHoles());
        miner.filter(t::inArea);
        miner.start();
        miner.reach = reach();
        closeScans();
        if (t.mining() && t.kinds().containsKey(MiningBlocks.TITANIUM)) {
            titaniumScan = io.github.bogdanvelicu.kelpie.util.world.BlockScanner.register(this, MiningBlocks.TITANIUM::matches);
        }
        if (t.route() != null && !t.route().waypoints().isEmpty()) {
            routeWalker = new RouteWalker(this, t.route().waypoints(), RouteWalker.nearestIndex(t.route().waypoints()))
                    .settings(travel());
        } else if (t.spot() != null) {
            // An area's point is approximate (it may sit in rock), so anywhere close to it will do, until a vein in the
            // area is chosen from the blocks seen on the way (chooseVein) and the walk goes straight there.
            goToGoal = Goal.near(t.spot(), t.area() != null ? 4 : 1);
            walker = PathExecutor.walkTo(this, goToGoal, travel()).arriveTolerance(0.8);
            if (t.mining() && t.area() != null) {
                java.util.Set<MiningBlocks.Kind> kinds = java.util.Set.copyOf(t.kinds().keySet());
                veinScan = io.github.bogdanvelicu.kelpie.util.world.BlockScanner.register(this,
                        st -> kinds.stream().anyMatch(k -> k.matches(st))).focus(t.spot()).want(VEIN_RADIUS);
            }
        }
        goToTries = 0;
        say("Next: " + t.commission());
        set(State.TRAVELLING);
    }

    private boolean isTaskBlock(BlockState s) {
        if (task == null || !task.mining()) {
            return false;
        }
        for (MiningBlocks.Kind k : task.kinds().keySet()) {
            if (k.matches(s)) {
                return true;
            }
        }
        return false;
    }

    private int rankOf(BlockState s) {
        if (task == null || !task.mining()) {
            return 0;
        }
        for (Map.Entry<MiningBlocks.Kind, Integer> e : task.kinds().entrySet()) {
            if (e.getKey().matches(s)) {
                return e.getValue();
            }
        }
        return 0;
    }

    private void goTo() {
        if (routeWalker != null) {
            RouteWalker.Status st = routeWalker.tick();
            if (st == RouteWalker.Status.ARRIVED) {
                set(State.WORKING);
            } else if (st == RouteWalker.Status.FAILED) {
                say("§eSkipping a waypoint, no way there: " + routeWalker.failure());
                routeWalker.go(routeWalker.index() + 1);
            }
            return;
        }
        if (walker != null) {
            if (!walker.isDone()) {
                chooseVein();
                return;
            }
            if (!walker.hasArrived() && goToTries < MAX_GO_TO_TRIES) {
                // Plan again from where the walk ended (a fall into a pit, a missed teleport) instead of mining there.
                goToTries++;
                DebugLog.log("commissions", "walk to " + task.spot().toShortString() + " failed (" + walker.failure()
                        + "), planning again from " + Minecraft.getInstance().player.blockPosition().toShortString());
                walker = PathExecutor.walkTo(this, goToGoal, travel()).arriveTolerance(0.8);
                return;
            }
            if (!walker.hasArrived()) {
                say("§eCouldn't get all the way to " + task.spot().toShortString() + ", mining from here.");
            }
            walker = null;
        }
        set(State.WORKING);
    }

    /**
     * While travelling to an area: once its chunks are loaded and scanned, picks the vein to mine with the same
     * scoring as on arrival ({@link #standSpot}: the best ore in reach, blue wool and titanium first) and sends the
     * walk straight there, instead of to the area's point and then on to a vein.
     */
    private void chooseVein() {
        if (veinScan == null || (++veinChecks % 10) != 0 || !veinScan.isComplete()) {
            return;
        }
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || p.level().getChunkSource().getChunkNow(task.spot().getX() >> 4, task.spot().getZ() >> 4) == null) {
            return;
        }
        net.minecraft.world.phys.Vec3 center = net.minecraft.world.phys.Vec3.atCenterOf(task.spot());
        List<BlockPos> blocks = new ArrayList<>();
        for (BlockPos b : veinScan.within(center, VEIN_RADIUS)) {
            if (task.inArea(b)) {
                blocks.add(b);
            }
        }
        if (blocks.size() < 8) {
            return; // the area is not in view yet (or mined out): keep going to its point
        }
        var level = p.level();
        BlockPos spot = standSpot(level, blocks, b -> spotWeight(rankOf(level.getBlockState(b))), center, reach(),
                badStands, avoidFreshHoles() ? SPREAD_STAND : 0);
        veinScan.close();
        veinScan = null;
        if (spot == null) {
            return;
        }
        walker.cancel();
        goToGoal = Goal.block(spot);
        walker = PathExecutor.walkTo(this, goToGoal, travel()).arriveTolerance(0.4);
        DebugLog.log("commissions", "vein chosen on the way: " + spot.toShortString() + " ("
                + (int) reachScore(blocks, b -> spotWeight(rankOf(level.getBlockState(b))),
                net.minecraft.world.phys.Vec3.atBottomCenterOf(spot).add(0, 1.62, 0), reach()) + ")");
    }

    /**
     * On titanium tasks, when none can be mined from here: walks to stand by titanium other players left in the veins
     * (within {@value #TITANIUM_SEEK} blocks, in the task's area, see {@link #veinTitanium}). True when a walk started.
     */
    private boolean seekTitanium(LocalPlayer p) {
        if (titaniumWay != null) {
            return titaniumWay.isDone() && walkToTitanium(p);
        }
        if (titaniumScan == null || (++titaniumChecks % 20) != 0) {
            return false;
        }
        var level = p.level();
        BlockPos current = miner.target();
        if (current != null && MiningBlocks.TITANIUM.matches(level.getBlockState(current))) {
            return false;
        }
        List<BlockPos> found = new ArrayList<>();
        for (BlockPos b : titaniumScan.within(TITANIUM_SEEK)) {
            if (b.closerToCenterThan(p.getEyePosition(), reach() - 0.2) && MiningBlocks.TITANIUM.matches(level.getBlockState(b))
                    && !(task.inArea(b) && veinTitanium(level, b) && !claimed(level, p, b))) {
                // Titanium in reach passed over: say why, the next report shows it.
                DebugLog.log("commissions", "titanium in reach at " + b.toShortString() + " skipped: "
                        + (!task.inArea(b) ? "outside " + task.commission() : !veinTitanium(level, b) ? "not in a vein"
                        : io.github.bogdanvelicu.kelpie.util.world.BreakProgress.othersBreakingNear(b, ACTIVE_RADIUS, ACTIVE_MS)
                                ? "another player's cracks near" : "another player near"));
            }
            if (task.inArea(b) && veinTitanium(level, b) && !claimed(level, p, b)) {
                if (miner.aimPointFor(p, b) != null && b.closerToCenterThan(p.getEyePosition(), reach() - 0.2)) {
                    return false; // the miner takes titanium first
                }
                found.add(b);
            }
        }
        if (found.isEmpty()) {
            return false;
        }
        List<BlockPos> spots = sightSpots(level, found, p.position(), reach(), badStands);
        if (spots.isEmpty()) {
            return false;
        }
        BlockPos spot = spots.getFirst();
        if (spot.closerToCenterThan(p.position().add(0, 0.5, 0), 0.6)) {
            badStands.add(spot); // there already, and none can be aimed at: another one next time
            return false;
        }
        // Leaving the vein being mined (which makes titanium of its own) pays only for several blocks, or one close by.
        net.minecraft.world.phys.Vec3 eye = net.minecraft.world.phys.Vec3.atBottomCenterOf(spot).add(0, 1.62, 0);
        if (inSight(level, found, eye, reach()) < 2 && spot.distToCenterSqr(p.position()) > LONE_TITANIUM * LONE_TITANIUM) {
            return false;
        }
        titaniumAt = found.getFirst();
        if (spot.distToCenterSqr(p.position()) > 24 * 24) {
            standAt(spot, travel());
            return true;
        }
        // Mining goes on while the way is looked for: a spot nobody can get to takes seconds to find out about, and
        // standing still for each of them in turn was most of the time at a vein.
        titaniumSpots = spots.subList(0, Math.min(STAND_CHOICES, spots.size()));
        BlockPos start = io.github.bogdanvelicu.kelpie.util.path.Pathfinder.playerStart();
        titaniumWay = start == null ? null : io.github.bogdanvelicu.kelpie.util.path.Pathfinder.findAsync(start,
                Goal.oneOf(titaniumSpots), new PathSettings().allowPartial(false));
        return false;
    }

    /** The search for a way to one of {@link #titaniumSpots}, from which {@link #titaniumAt} can be mined; null when none runs. */
    private java.util.concurrent.CompletableFuture<io.github.bogdanvelicu.kelpie.util.path.PathResult> titaniumWay;
    private List<BlockPos> titaniumSpots = List.of();
    private BlockPos titaniumAt;

    /** The search is done: walks to the spot it reached, or leaves all of them out from now on. True when a walk started. */
    private boolean walkToTitanium(LocalPlayer p) {
        var way = titaniumWay.getNow(null);
        titaniumWay = null;
        if (way == null || way.status() != io.github.bogdanvelicu.kelpie.util.path.PathResult.Status.FOUND) {
            badStands.addAll(titaniumSpots);
            DebugLog.log("commissions", "titanium at " + titaniumAt.toShortString() + ": no way to any of "
                    + titaniumSpots.size() + " spots");
            return false;
        }
        if (!MiningBlocks.TITANIUM.matches(p.level().getBlockState(titaniumAt))) {
            return false; // gone meanwhile
        }
        standAt(way.last().pos(), new PathSettings().allowPartial(false));
        return true;
    }

    private void standAt(BlockPos spot, PathSettings how) {
        standTarget = spot;
        standChoices = new ArrayList<>(List.of(spot));
        walker = PathExecutor.walkTo(this, Goal.block(spot), how).arriveTolerance(0.4);
        DebugLog.log("commissions", "titanium at " + titaniumAt.toShortString() + ": standing at " + spot.toShortString());
    }

    private void dropTitaniumWay() {
        if (titaniumWay != null) {
            titaniumWay.cancel(true);
            titaniumWay = null;
        }
    }

    /**
     * Whether titanium at {@code b} belongs to someone mining there now: another player cracked blocks near it in the
     * last {@link #ACTIVE_MS} or stands within {@link #ACTIVE_RADIUS} of it. Only what players leave is taken.
     */
    static boolean claimed(net.minecraft.world.level.Level level, LocalPlayer self, BlockPos b) {
        if (io.github.bogdanvelicu.kelpie.util.world.BreakProgress.othersBreakingNear(b, ACTIVE_RADIUS, ACTIVE_MS)) {
            return true;
        }
        for (var other : level.players()) {
            if (other != self && !io.github.bogdanvelicu.kelpie.util.game.EntityUtil.isNpcPlayer(other)
                    && other.position().closerThan(net.minecraft.world.phys.Vec3.atCenterOf(b), ACTIVE_RADIUS)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Titanium a player left in a vein: open to the air on some side and next to mithril or to bedrock (a mined vein
     * block), so polished diorite built into walls and buildings is not mistaken for it.
     */
    static boolean veinTitanium(net.minecraft.world.level.BlockGetter level, BlockPos b) {
        boolean open = false;
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            if (level.getBlockState(b.relative(d)).isAir()) {
                open = true;
                break;
            }
        }
        if (!open) {
            return false;
        }
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockState s = level.getBlockState(m.set(b.getX() + dx, b.getY() + dy, b.getZ() + dz));
                    if (s.is(net.minecraft.world.level.block.Blocks.BEDROCK) || MiningBlocks.LOW_MITHRIL.matches(s)
                            || MiningBlocks.MEDIUM_MITHRIL.matches(s) || MiningBlocks.HIGH_MITHRIL.matches(s)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void closeScans() {
        dropTitaniumWay();
        if (veinScan != null) {
            veinScan.close();
            veinScan = null;
        }
        if (titaniumScan != null) {
            titaniumScan.close();
            titaniumScan = null;
        }
    }

    private boolean taskDone() {
        for (CommissionsMacro.Commission c : CommissionsMacro.parseTab()) {
            if (c.name().equals(task.commission())) {
                return c.done();
            }
        }
        return true; // gone from the list
    }

    private void doCommission(LocalPlayer p) {
        if (timer % 10 == 0 && taskDone()) {
            stopMotion();
            endCommission(io.github.bogdanvelicu.kelpie.util.feedback.Attempt.Outcome.OK, "");
            say(task.commission() + " is done.");
            startClaim();
            return;
        }
        if (walker != null && task.mining()) {
            // On the way somewhere (it may teleport, with the AOTV in hand): no mining, and the hand is the walker's.
            miner.stop();
        } else if (toolSlot >= 0 && goblin == null && task.mining() && InputManager.selectedHotbar() != toolSlot && !ability.swapping()) {
            InputManager.selectHotbar(toolSlot);
        }
        if (task.mining()) {
            Entity attacker = fightBack.tick(p);
            if (goblin == null && walker == null && attacker != null) {
                goblin = attacker;
                hitsBack = true;
                startGoblin(p);
            }
            if ((goblin != null || goblinHome != null || attackGoblins() || sentryWanted) && tickGoblin(p, attacker)) {
                return;
            }
            if (pickoAt != null) {
                tickPickobulus();
            } else {
                mine(p);
                tickAbility(p);
            }
        } else {
            hunt(p);
        }
    }

    /** A Raffle with less than this left (seconds) is not joined: no time to collect ten tickets and hand them in. */
    static final int RAFFLE_MIN_LEFT = 40;

    /** Whether this macro runs timed Mining Events (only the Dwarven Mines have a Raffle). */
    protected boolean runsEvents() {
        return false;
    }

    /**
     * Timed Mining Events come before commissions (they only run for minutes): while a Raffle runs and Join Raffle is
     * on, the commission stops where it is (never in the middle of the commission menu) and {@link RaffleRun} takes
     * over; when the Raffle is over the macro looks at its commissions again. True while an event has the player.
     */
    private boolean tickEvent(LocalPlayer p) {
        if (raffle == null) {
            CommissionsMacro sh = shared();
            MiningEvents.Event ev = MiningEvents.current();
            if (!runsEvents() || sh == null || !sh.joinRaffle() || ev == null || ev.kind() != MiningEvents.Kind.RAFFLE
                    || ev.secondsLeft() >= 0 && ev.secondsLeft() < RAFFLE_MIN_LEFT
                    || state == State.CLAIMING || ContainerUtil.isOpen() || raffleDoneAt > 0 && timer - raffleDoneAt < 0) {
                return false;
            }
            say("§eRaffle in " + (ev.zone().isEmpty() ? "this lobby" : ev.zone()) + ": collecting tickets.");
            DebugLog.log("commissions", "raffle started (" + ev + "): commission on hold");
            miner.stop();
            stopMotion();
            resetGoblin();
            RotationManager.cancelAll(this);
            raffle = new RaffleRun(this, travel());
        }
        if (raffle.tick(p) != RaffleRun.Phase.DONE) {
            return true;
        }
        say("§eRaffle over: " + raffle.registered() + " tickets registered. Back to commissions.");
        lastRaffleTickets = raffle.registered();
        raffle = null;
        watchName = null; // the Raffle's minutes are not the commission standing still
        raffleDoneAt = timer + 20 * 60; // not the same raffle again if the boss bar lingers
        set(State.CHOOSING);
        return false;
    }

    private int raffleDoneAt;
    /** Tickets the last finished Raffle registered; -1 before one has finished. */
    public int lastRaffleTickets = -1;

    /** A golden / diamond goblin this close (blocks) is chased; farther ones are left. */
    static final int GOBLIN_SEEK = 16;
    /** The chase ends when the goblin runs this far from where mining stopped. */
    static final int GOBLIN_LEASH = 28;
    /** And after this long (ticks) without a kill. */
    static final int GOBLIN_CHASE_TICKS = 25 * 20;

    /**
     * Golden / Diamond goblins: one within {@value #GOBLIN_SEEK} blocks is chased on foot and hit until it dies, runs
     * off past {@value #GOBLIN_LEASH} blocks from where mining stopped, or {@value #GOBLIN_CHASE_TICKS} ticks pass; then
     * the macro walks back to that spot and mines on. True while it is busy with one (mining waits). The same goes for a
     * mob that attacks the player ({@link FightBack}), for as long as that says.
     */
    private boolean tickGoblin(LocalPlayer p, Entity attacker) {
        if (goblin != null && hitsBack && goblin.isAlive() && goblin != attacker) {
            DebugLog.log("commissions", "leaving the attacker; back to mining");
            dropGoblin();
        }
        if (goblin != null && !hitsBack && isSentry(goblin) && !sentryWanted) {
            DebugLog.log("commissions", "star sentry commission done; back to mining");
            dropGoblin();
        }
        if (goblin != null && (!goblin.isAlive() || goblin.isRemoved() || ++goblinTicks > GOBLIN_CHASE_TICKS
                || goblinHome != null && !goblin.blockPosition().closerThan(goblinHome, GOBLIN_LEASH))) {
            DebugLog.log("commissions", "goblin " + (goblin.isAlive() ? "lost" : "killed") + " after " + goblinTicks + " ticks");
            dropGoblin();
        }
        if (goblin == null) {
            Optional<Entity> g = findGoblin(p);
            if (g.isEmpty()) {
                return goblinHome != null && returnHome(p);
            }
            goblin = g.get();
            hitsBack = false;
            startGoblin(p);
        }
        Render3D.entityBox(goblin, 0xFFFFAA00, true);
        io.github.bogdanvelicu.kelpie.util.record.MobTag tag = hitsBack ? FightBack.tag(goblin) : null;
        int tool = tag == null ? -1 : huntTool(tag.name());
        if (tool >= 0) {
            InputManager.selectHotbar(tool);
        }
        Weapon weapon = tool >= 0 ? null : weapons.hold(); // none: with the mining tool in hand
        if (goblinEngage == null || goblinEngage.target() != goblin) {
            if (goblinEngage != null) {
                goblinEngage.cancel();
            }
            cancelChase();
            goblinEngage = Engage.fight(this, goblin, weapon, 20f, 4);
        }
        Engage.Status st = goblinEngage.tick(p);
        if (goblinEngage.problem() != null) {
            warnOnce("§e" + goblinEngage.problem());
        }
        if (st != Engage.Status.MOVING && st != Engage.Status.AIMING) {
            DebugLog.log("commissions", "can't get to where the goblin can be hit; leaving it");
            if (hitsBack) {
                fightBack.leave();
            } else {
                skippedGoblins.add(goblin.getId());
            }
            dropGoblin();
        }
        return true;
    }

    /** Mining stops for {@link #goblin}; the macro comes back to where it stood. */
    private void startGoblin(LocalPlayer p) {
        goblinTicks = 0;
        if (goblinHome == null) {
            goblinHome = p.blockPosition();
        }
        miner.stop();
        dropTitaniumWay(); // it began where the player is about to leave
        if (walker != null) {
            walker.cancel(); // a walk to the next stand spot; mining picks one again on the way back
            walker = null;
            walkTarget = null;
            standTarget = null;
        }
        DebugLog.log("commissions", (hitsBack ? "hitting back at " : "chasing ") + goblin.getName().getString() + " from "
                + goblinHome.toShortString());
    }

    /** Whether Star Sentry Puncher is open (not done) in the tab list; read every second by {@link #onTick}. */
    private boolean sentryWanted;

    private static boolean isSentry(Entity e) {
        return EntityScanner.nametagOf(e).map(a -> HypixelUtil.strip(a.getDisplayName().getString()).contains(STAR_SENTRY))
                .orElse(false);
    }

    private void readSentryWanted() {
        boolean want = false;
        if (runsEvents() && (task == null || !STAR_SENTRY.equals(task.mob()))) {
            for (CommissionsMacro.Commission c : CommissionsMacro.parseTab()) {
                if (c.name().startsWith("Star Sentry") && !c.done()) {
                    want = true;
                }
            }
        }
        sentryWanted = want;
    }

    /** Stops chasing the current goblin (the walk home, if any, starts on the next tick). */
    private void dropGoblin() {
        goblin = null;
        if (goblinEngage != null) {
            goblinEngage.cancel();
            goblinEngage = null;
        }
        RotationManager.cancelAll(this);
        cancelChase();
    }

    /** Not about to run off past the leash: one let go of there was taken up again the next tick, over and over. */
    private boolean nearHome(Entity e) {
        return goblinHome == null || e.blockPosition().closerThan(goblinHome, GOBLIN_LEASH - 6);
    }

    private Optional<Entity> findGoblin(LocalPlayer p) {
        if (sentryWanted) {
            // Star Sentry Puncher open: one met on the way is punched now (there may be no other chance).
            Optional<Entity> s = EntityScanner.query().within(GOBLIN_SEEK)
                    .where(e -> EntityUtil.isMob(e) && nearHome(e) && isSentry(e) && Math.abs(e.getY() - p.getY()) < 6
                            && !skippedGoblins.contains(e.getId()))
                    .alive().nearest();
            if (s.isPresent()) {
                return s;
            }
        }
        if (!attackGoblins()) {
            return Optional.empty();
        }
        for (String name : List.of("Golden Goblin", "Diamond Goblin")) {
            Optional<Entity> g = EntityScanner.query().within(GOBLIN_SEEK).withNametag(name).alive()
                    .where(e -> EntityUtil.isMob(e) && nearHome(e) && Math.abs(e.getY() - p.getY()) < 6 && !skippedGoblins.contains(e.getId())).nearest();
            if (g.isPresent()) {
                return g;
            }
        }
        return Optional.empty();
    }

    /** Walks back to where mining stopped for a goblin; true until there (or the walk failed twice). */
    private boolean returnHome(LocalPlayer p) {
        if (p.blockPosition().closerThan(goblinHome, 1.5)) {
            DebugLog.log("commissions", "back from the goblin chase");
            goblinHome = null;
            homeTries = 0;
            cancelChase();
            return false;
        }
        if (chase == null || chase.isDone()) {
            if (chase != null && !chase.hasArrived() && ++homeTries > 2) {
                DebugLog.log("commissions", "could not walk back from the goblin chase; mining from here");
                goblinHome = null;
                homeTries = 0;
                positioned = false;
                cancelChase();
                return false;
            }
            chase = PathExecutor.walkTo(this, Goal.near(goblinHome, 0)).arriveTolerance(0.6);
            chaseGoal = goblinHome;
        }
        return true;
    }

    private void cancelChase() {
        if (chase != null) {
            chase.cancel();
            chase = null;
        }
        chaseGoal = null;
    }

    private void resetGoblin() {
        fightBack.reset();
        goblin = null;
        if (goblinEngage != null) {
            goblinEngage.cancel();
            goblinEngage = null;
        }
        goblinHome = null;
        homeTries = 0;
        cancelChase();
    }

    /** Stand-spot penalty per unit of recent mining in reach, with Avoid Fresh Holes. */
    static final double SPREAD_STAND = 1.5;

    /** Movement rules for travel (to the area, a hunt spot, an Emissary): teleports per the shared config. */
    protected PathSettings travel() {
        CommissionsMacro sh = shared();
        return sh == null ? Travel.settings() : sh.travel();
    }

    /**
     * Uses the pickaxe ability when the shared Use Pickaxe Ability is on. Pickobulus is thrown, like a player
     * would, at a cluster off to the side ({@link #pickobulusSpot}) so the block being mined and its neighbours
     * stay for the pickaxe; it waits until such a cluster has enough blocks.
     */
    private void tickAbility(LocalPlayer p) {
        CommissionsMacro sh = shared();
        if (sh == null || !sh.usePickaxeAbility() || !ability.ready() || !io.github.bogdanvelicu.kelpie.util.hypixel.AreaRules.abilitiesWork() || ability.swapping() || miner.target() == null) {
            return;
        }
        if (ability.mayBe("Pickobulus")) {
            BlockPos spot = pickobulusSpot(miner.candidates(reach() + 2), miner.target(), PICKOBULUS_MIN_ORE,
                    c -> miner.aimPointFor(p, c) != null);
            if (spot == null) {
                return;
            }
            pickoAt = spot;
            pickoTicks = 0;
            miner.stop();
            pickoAim = RotationManager.request(this, RotationTarget.point(miner.aimPointFor(p, spot)),
                    RotationManager.PRIORITY_AIM, 16f);
            return;
        }
        ability.use(toolSlot);
    }

    /** Throws Pickobulus once the crosshair is on the chosen cluster (gives up after a second). */
    private void tickPickobulus() {
        if (Raycast.isLookingAt(pickoAt)) {
            ability.use(toolSlot);
        } else if (++pickoTicks < 20) {
            return;
        }
        if (pickoAim != null) {
            pickoAim.cancel();
            pickoAim = null;
        }
        pickoAt = null;
    }

    /**
     * Where to throw Pickobulus among {@code blocks}: the visible one whose blast ({@value #PICKOBULUS_RADIUS} blocks) holds the
     * most task blocks while leaving the current target out of it; null when no cluster reaches {@code min}.
     */
    public static BlockPos pickobulusSpot(List<BlockPos> blocks, BlockPos current, int min,
                                          java.util.function.Predicate<BlockPos> visible) {
        double r2 = PICKOBULUS_RADIUS * PICKOBULUS_RADIUS;
        BlockPos best = null;
        int bestCount = 0;
        for (BlockPos c : blocks) {
            if (current != null && c.distSqr(current) <= (PICKOBULUS_RADIUS + 0.5) * (PICKOBULUS_RADIUS + 0.5)) {
                continue;
            }
            int n = 0;
            for (BlockPos d : blocks) {
                if (d.distSqr(c) <= r2) {
                    n++;
                }
            }
            if (n > bestCount && visible.test(c)) {
                best = c;
                bestCount = n;
            }
        }
        return bestCount >= Math.max(1, min) ? best : null;
    }

    /** Spots within this share of the best spot's score are walked to as one goal ({@link #walkToStand}). */
    static final double STAND_CHOICE = 0.7;
    static final int STAND_CHOICES = 8;
    /** The spots of the walk to a vein in progress. */
    private List<BlockPos> standChoices = List.of();

    private void mine(LocalPlayer p) {
        if (walker != null && standTarget != null) {
            if (walker.isDone()) {
                // Arrived but not standing there (slid off a ledge onto the floor below) counts as a failed spot too:
                // otherwise the same titanium is walked to again and again (five times in 20 s).
                BlockPos at = p.blockPosition();
                if (!walker.hasArrived() || standChoices.stream().noneMatch(c -> at.closerThan(c, 1.5))) {
                    badStands.addAll(standChoices);
                }
                walker = null;
                standTarget = null;
            }
            return;
        }
        if (walker == null && !positioned) {
            positioned = true;
            if (walkToStand(p, 3)) {
                return;
            }
        }
        if (walker != null) {
            if (walkTarget != null && (!isTaskBlock(p.level().getBlockState(walkTarget))
                    || miner.aimPointFor(p, walkTarget) != null || walker.isDone())) {
                if (walker.isDone() && !walker.hasArrived()) {
                    miner.skip(walkTarget);
                }
                walker.cancel();
                walker = null;
                walkTarget = null;
            }
            return;
        }
        if (seekTitanium(p)) {
            return;
        }
        if (miner.tick()) {
            idleTicks = 0;
            return;
        }
        idleTicks++;
        if (idleTicks < 10) {
            return;
        }
        if (routeWalker != null) {
            routeWalker.go(routeWalker.index() + 1);
            set(State.TRAVELLING);
            return;
        }
        if (idleTicks == 10 && walkToStand(p, 0)) {
            return;
        }
        for (BlockPos c : miner.candidates(SEARCH_RADIUS)) {
            if (!c.closerToCenterThan(p.getEyePosition(), reach())) {
                walkTarget = c;
                // Only whole routes: a block out of reach (high up a wall) is skipped instead of walked under.
                walker = PathExecutor.walkTo(this, Goal.near(c, 2), new PathSettings().allowPartial(false))
                        .arriveTolerance(0.6);
                return;
            }
        }
        if (idleTicks == 10) {
            say("§eNo ore for " + task.commission() + " here.");
        }
    }

    /**
     * Walks to the middle of the best vein nearby ({@link #standSpot}) when it beats the current position by more than
     * {@code margin} (rank-weighted blocks in reach). True when a walk started.
     */
    private boolean walkToStand(LocalPlayer p, double margin) {
        List<BlockPos> blocks = miner.candidates(SEARCH_RADIUS);
        if (blocks.isEmpty()) {
            return false;
        }
        var level = p.level();
        java.util.function.ToIntFunction<BlockPos> weight = b -> spotWeight(rankOf(level.getBlockState(b)));
        List<Map.Entry<BlockPos, Double>> ranked = standSpots(level, blocks, weight, p.position(), reach(), badStands,
                avoidFreshHoles() ? SPREAD_STAND : 0);
        BlockPos spot = ranked.isEmpty() ? null : ranked.getFirst().getKey();
        if (spot == null || spot.equals(p.blockPosition())) {
            return false;
        }
        double here = reachScore(blocks, weight, p.getEyePosition(), reach());
        double there = reachScore(blocks, weight, new net.minecraft.world.phys.Vec3(spot.getX() + 0.5, spot.getY() + 1.62,
                spot.getZ() + 0.5), reach());
        if (there <= here + margin) {
            return false;
        }
        // The best few spots go to one search, which ends at whichever it reaches first: the best alone was often out
        // of reach (35 blocks up behind a ceiling), and each unreachable one cost a 3 s search
        // standing still. Only spots nearly as good, so the nearest is not a poor one.
        double floor = Math.max(here + margin, ranked.getFirst().getValue() * STAND_CHOICE);
        standChoices = new ArrayList<>();
        for (Map.Entry<BlockPos, Double> e : ranked) {
            if (standChoices.size() >= STAND_CHOICES || e.getValue() < floor) {
                break;
            }
            standChoices.add(e.getKey());
        }
        standTarget = spot;
        walker = PathExecutor.walkTo(this, Goal.oneOf(standChoices), new PathSettings().allowPartial(false))
                .arriveTolerance(0.4);
        DebugLog.log("commissions", "standing in the vein at " + spot.toShortString() + " or " + (standChoices.size() - 1)
                + " other spots (" + (int) there + " vs " + (int) here + ")");
        return true;
    }

    /**
     * A block's weight when choosing where to stand, by rank (Low mithril 1, Medium 2, High 3, Titanium 4): steeply
     * rising, so a spot with the best ore in reach (blue wool, where players mine) beats a corner full of gray wool and
     * prismarine. With linear ranks the common low tiers outvoted the blue wool.
     */
    public static int spotWeight(int rank) {
        return switch (rank) {
            case 0, 1 -> 1;
            case 2 -> 2;
            case 3 -> 8;
            default -> 16;
        };
    }

    /** Rank-weighted count of {@code blocks} within {@code reach} of {@code eye}. */
    public static double reachScore(List<BlockPos> blocks, java.util.function.ToIntFunction<BlockPos> weight,
                                    net.minecraft.world.phys.Vec3 eye, double reach) {
        double r2 = (reach - 0.2) * (reach - 0.2);
        double s = 0;
        for (BlockPos b : blocks) {
            if (eye.distanceToSqr(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5) <= r2) {
                s += weight.applyAsInt(b);
            }
        }
        return s;
    }

    /**
     * Where a player would stand to mine this vein: the walkable spot near the target blocks with the most of them
     * (weighted by rank, so the best ore counts more) in reach of the eye, minus a little per block of walking and,
     * with {@code heatWeight}, per unit of recent mining in reach ({@code MiningHeat}).
     * Null when no spot has any block in reach.
     */
    public static BlockPos standSpot(net.minecraft.world.level.BlockGetter level, List<BlockPos> blocks,
                                     java.util.function.ToIntFunction<BlockPos> weight, net.minecraft.world.phys.Vec3 from,
                                     double reach, Set<BlockPos> exclude, double heatWeight) {
        List<Map.Entry<BlockPos, Double>> all = standSpots(level, blocks, weight, from, reach, exclude, heatWeight);
        return all.isEmpty() ? null : all.getFirst().getKey();
    }

    /**
     * The {@link #standSpots} from which {@code blocks} can be aimed at, not just reached, the ones with most of them first:
     * a block a few steps off may have its open sides turned away from the player.
     */
    static List<BlockPos> sightSpots(net.minecraft.world.level.BlockGetter level, List<BlockPos> blocks, net.minecraft.world.phys.Vec3 from,
                              double reach, Set<BlockPos> exclude) {
        Map<BlockPos, Double> scores = new HashMap<>();
        int looked = 0;
        for (Map.Entry<BlockPos, Double> e : standSpots(level, blocks, b -> 1, from, reach, exclude, 0)) {
            if (scores.size() >= 4 * STAND_CHOICES || ++looked > 400) {
                break; // most in reach first: enough to choose from
            }
            net.minecraft.world.phys.Vec3 feet = net.minecraft.world.phys.Vec3.atBottomCenterOf(e.getKey());
            int seen = inSight(level, blocks, feet.add(0, 1.62, 0), reach);
            double score = seen - 0.04 * feet.distanceTo(from);
            if (seen > 0) {
                scores.put(e.getKey(), score);
            }
        }
        List<BlockPos> out = new ArrayList<>(scores.keySet());
        out.sort(java.util.Comparator.comparingDouble(b -> -scores.get(b)));
        return out;
    }

    /** How many of {@code blocks} the crosshair can get to from {@code eye}. */
    static int inSight(net.minecraft.world.level.BlockGetter level, List<BlockPos> blocks, net.minecraft.world.phys.Vec3 eye, double reach) {
        int n = 0;
        for (BlockPos b : blocks) {
            if (b.closerToCenterThan(eye, reach - 0.2) && sideInSight(level, b, eye)) {
                n++;
            }
        }
        return n;
    }

    /** Whether a ray from {@code eye} gets to one of the block's sides: to its middle or towards a corner of it. */
    private static boolean sideInSight(net.minecraft.world.level.BlockGetter level, BlockPos b, net.minecraft.world.phys.Vec3 eye) {
        net.minecraft.world.phys.Vec3 middle = net.minecraft.world.phys.Vec3.atCenterOf(b);
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            net.minecraft.world.phys.Vec3 out = new net.minecraft.world.phys.Vec3(d.getStepX(), d.getStepY(), d.getStepZ());
            if (eye.subtract(middle).dot(out) <= 0.5) {
                continue; // that side faces away
            }
            for (double[] at : SIDE_POINTS) {
                net.minecraft.world.phys.Vec3 pt = middle.add(out.scale(0.49)).add(switch (d.getAxis()) {
                    case X -> new net.minecraft.world.phys.Vec3(0, at[0], at[1]);
                    case Y -> new net.minecraft.world.phys.Vec3(at[0], 0, at[1]);
                    case Z -> new net.minecraft.world.phys.Vec3(at[0], at[1], 0);
                });
                var hit = level.clip(new net.minecraft.world.level.ClipContext(eye, pt, net.minecraft.world.level.ClipContext.Block.OUTLINE,
                        net.minecraft.world.level.ClipContext.Fluid.NONE, net.minecraft.world.phys.shapes.CollisionContext.empty()));
                if (hit.getBlockPos().equals(b)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static final double[][] SIDE_POINTS = {{0, 0}, {0.3, 0.3}, {-0.3, 0.3}, {0.3, -0.3}, {-0.3, -0.3}};

    /** Every {@link #standSpot} candidate with a positive score, best first. */
    public static List<Map.Entry<BlockPos, Double>> standSpots(net.minecraft.world.level.BlockGetter level, List<BlockPos> blocks,
                                     java.util.function.ToIntFunction<BlockPos> weight, net.minecraft.world.phys.Vec3 from,
                                     double reach, Set<BlockPos> exclude, double heatWeight) {
        // Spots are looked for around the 300 nearest blocks and around every block of the best weight, wherever it
        // is: the best ore (blue wool) sits in clusters 13-24 blocks off, which the nearest 300 alone never reached
        // (StandSpotTest, on the cached Mines). Every spot is scored against all the blocks.
        List<BlockPos> sorted = new ArrayList<>(blocks);
        sorted.sort(java.util.Comparator.comparingDouble(b -> from.distanceToSqr(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5)));
        int top = 0;
        for (BlockPos b : sorted) {
            top = Math.max(top, weight.applyAsInt(b));
        }
        java.util.LinkedHashSet<BlockPos> seeds = new java.util.LinkedHashSet<>(sorted.subList(0, Math.min(300, sorted.size())));
        for (BlockPos b : sorted) {
            if (seeds.size() >= 600) {
                break;
            }
            if (weight.applyAsInt(b) == top) {
                seeds.add(b);
            }
        }
        List<BlockPos> near = sorted;
        Set<BlockPos> seen = new HashSet<>();
        long now = Clock.now();
        List<Map.Entry<BlockPos, Double>> scored = new ArrayList<>();
        int r = (int) Math.floor(reach);
        for (BlockPos b : seeds) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    for (int dy = -3; dy <= 1; dy++) {
                        BlockPos c = b.offset(dx, dy, dz);
                        if (!seen.add(c) || seen.size() > 40_000 || exclude.contains(c) || !standable(level, c)) {
                            continue;
                        }
                        double s = reachScore(near, weight, new net.minecraft.world.phys.Vec3(c.getX() + 0.5, c.getY() + 1.62,
                                c.getZ() + 0.5), reach);
                        s -= 0.04 * Math.sqrt(from.distanceToSqr(c.getX() + 0.5, c.getY(), c.getZ() + 0.5));
                        if (heatWeight > 0) {
                            s -= heatWeight * io.github.bogdanvelicu.kelpie.modules.common.MiningHeat.heat(c.getX() + 0.5, c.getY() + 1.62,
                                    c.getZ() + 0.5, reach, now);
                        }
                        if (s > 0) {
                            scored.add(Map.entry(c, s));
                        }
                    }
                }
            }
        }
        scored.sort(Map.Entry.<BlockPos, Double>comparingByValue().reversed());
        return scored;
    }

    private static boolean standable(net.minecraft.world.level.BlockGetter level, BlockPos c) {
        return Engage.standable(level, c);
    }

    /** Mobs only a mining tool hurts (Hypixel: Glacite Walkers take damage from pickaxes, drills and gauntlets only). */
    public static boolean needsMiningTool(String mob) {
        return "Glacite Walker".equals(mob);
    }

    /** The mining tool's slot for {@link #needsMiningTool} mobs, else -1: they are fought with the weapon. */
    private int huntTool(String mob) {
        return !needsMiningTool(mob) ? -1 : toolSlot >= 0 ? toolSlot : MiningCommon.toolSlot();
    }

    /** Leaves the current hunt's commission for the rest of the run, saying why. */
    private void skipHunt(String why) {
        say("§e" + why + " Skipping " + task.commission() + ".");
        skippedTasks.add(task.commission());
        stopMotion();
        set(State.CHOOSING);
    }

    private void cancelEngage() {
        if (engage != null) {
            engage.cancel();
            engage = null;
        }
    }

    /** A mob on the way must be this much cheaper ({@link #huntCost}) than the one being walked to, to switch. */
    static final double HUNT_SWITCH_GAIN = 6;

    /** Mobs of the hunt's kind around, not given up on. */
    private List<Entity> huntCandidates(LocalPlayer p) {
        List<String> names = huntNames(task.mob());
        return EntityScanner.query().within(SEARCH_RADIUS)
                .where(e -> EntityUtil.isMob(e) && !tapped.contains(e.getId()))
                .where(e -> EntityScanner.nametagOf(e).map(a -> names.stream().anyMatch(
                        HypixelUtil.strip(a.getDisplayName().getString())::contains)).orElse(false))
                .alive().list();
    }

    /**
     * How costly a mob is to go and hit: flat distance, height (climbing counted double) and, out of sight, a walk
     * around whatever hides it. The nearest in a straight line was often behind a wall or a floor away, with others
     * in plain sight passed on the way.
     */
    static double huntCost(LocalPlayer p, Entity e) {
        return huntCost(p.position(), e.position(), Raycast.canSee(e.getBoundingBox().getCenter()));
    }

    static double huntCost(net.minecraft.world.phys.Vec3 from, net.minecraft.world.phys.Vec3 to, boolean visible) {
        double dy = to.y - from.y;
        return Math.hypot(to.x - from.x, to.z - from.z) + (dy > 0 ? 2 * dy : -dy) + (visible ? 0 : 12);
    }

    private void hunt(LocalPlayer p) {
        if (mob == null || !mob.isAlive()) {
            mob = null;
            Optional<Entity> found = huntCandidates(p).stream()
                    .min(java.util.Comparator.comparingDouble(e -> huntCost(p, e)));
            BlockPos area = found.isEmpty() ? huntArea(task.mob()) : null;
            if (area != null && Math.sqrt(p.blockPosition().distSqr(area)) > HUNT_AREA_RADIUS) {
                // Nothing around: head to where this mob lives first (doesn't count toward the timeout).
                if (walker != null && walker.isDone() && !walker.hasArrived() && ++huntWalkFailures >= 3) {
                    say("§eCould not get to the " + task.mob() + " area, skipping " + task.commission());
                    skippedTasks.add(task.commission());
                    walker = null;
                    stopMotion();
                    set(State.CHOOSING);
                    return;
                }
                if (walker == null || walker.isDone()) {
                    walker = PathExecutor.walkTo(this, Goal.near(area, 3), travel()).arriveTolerance(1.5);
                }
                return;
            }
            if (found.isEmpty() && area == null && STAR_SENTRY.equals(task.mob()) && patrol(p)) {
                return; // walking the star zones looking for sentries
            }
            if (found.isEmpty()) {
                if (walker != null) {
                    walker.cancel();
                    walker = null;
                }
                if (++noMobTicks > HUNT_TIMEOUT) {
                    say("§eNo " + task.mob() + " found for " + HUNT_TIMEOUT / 20 + "s, skipping " + task.commission());
                    skippedTasks.add(task.commission());
                    stopMotion();
                    set(State.CHOOSING);
                }
                return;
            }
            noMobTicks = 0;
            mob = found.get();
            cancelEngage();
        }
        Render3D.entityBox(mob, 0xFFFF5555, true);
        int tool = huntTool(task.mob());
        Weapon weapon = tool >= 0 ? null : weapons.hold();
        if (tool >= 0) {
            InputManager.selectHotbar(tool);
        } else if (weapon == null) {
            skipHunt("No weapon on the hotbar: hold the one you fight with when you start.");
            return;
        }
        if (walker != null) {
            walker.cancel(); // the walk to the mobs' area: the engage walks from here
            walker = null;
        }
        if (engage == null || engage.target() != mob) {
            cancelEngage();
            engage = Engage.fight(this, mob, weapon, 20f, 4);
        }
        Engage.Status st = engage.tick(p);
        if (engage.problem() != null) {
            skipHunt(engage.problem());
            return;
        }
        if (st == Engage.Status.MOVING && timer % 10 == 0) {
            // On the way to one, another may have come much closer (one walked past, one stepped out from behind a
            // wall): take that one instead of walking by it (players hit what is in front of them).
            double now = huntCost(p, mob);
            Entity better = null;
            double bestCost = now - HUNT_SWITCH_GAIN;
            for (Entity e : huntCandidates(p)) {
                double c = huntCost(p, e);
                if (e != mob && c < bestCost) {
                    better = e;
                    bestCost = c;
                }
            }
            if (better != null) {
                DebugLog.log("commissions", String.format(java.util.Locale.ROOT, "switching to a closer %s (%.0f vs %.0f)",
                        task.mob(), bestCost, now));
                cancelEngage();
                mob = better;
                return;
            }
        }
        if (st == Engage.Status.UNREACHABLE) {
            // Hit from nowhere near (a Treasure Hoarder deep in its burrow): another one.
            DebugLog.log("commissions", "can't get to where the " + task.mob() + " at " + mob.blockPosition().toShortString()
                    + " can be hit; looking for another");
            tapped.add(mob.getId());
            cancelEngage();
            mob = null;
            return;
        }
        if (engage.landed()) {
            hits++;
            if (oneTap()) {
                tapped.add(mob.getId());
                cancelEngage();
                mob = null;
                RotationManager.cancelAll(this);
            }
        }
    }

    /** Zone points still to look in for Star Sentries (nearest first), or null before the patrol starts. */
    private List<BlockPos> patrolLeft;

    /**
     * No Fallen Star announced since joining and no sentry in sight: walk the zones a star falls in, nearest first,
     * until a sentry is seen (or chat names the zone). False once every zone has been looked at.
     */
    private boolean patrol(LocalPlayer p) {
        if (patrolLeft == null) {
            patrolLeft = new ArrayList<>(DwarvenAreas.starZones());
            say("§eNo Fallen Star known: looking for Star Sentries in " + patrolLeft.size() + " zones.");
        }
        if (walker != null && !walker.isDone()) {
            return true;
        }
        walker = null;
        BlockPos here = p.blockPosition();
        patrolLeft.removeIf(z -> z.closerThan(here, HUNT_AREA_RADIUS));
        if (patrolLeft.isEmpty()) {
            return false;
        }
        patrolLeft.sort(java.util.Comparator.comparingDouble(z -> z.distSqr(here)));
        BlockPos next = patrolLeft.removeFirst();
        DebugLog.log("commissions", "looking for Star Sentries at " + next.toShortString());
        walker = PathExecutor.walkTo(this, Goal.near(next, 4), travel()).arriveTolerance(1.5);
        return true;
    }

    // ------------------------------------------------------------------ claiming

    /** A claim attempt failed: retry, after {@value #MAX_CLAIM_FAILURES} in a row stop. */
    private void claimFailed(String why) {
        say(why);
        if (viaEmissary) {
            emissaryFailures++;
        }
        viaEmissary = false;
        if (++claimFailures >= MAX_CLAIM_FAILURES) {
            say("§cCouldn't claim after " + MAX_CLAIM_FAILURES + " tries, stopping.");
            setEnabled(false);
            return;
        }
        RotationManager.cancelAll(this);
        set(State.CHOOSING);
    }

    private void startClaim() {
        stopMotion();
        set(State.CLAIMING);
        menuSeen = false;
        lastClaimTick = 0;
        pendingClaim = -1;
        claimedThisVisit = false;
        slotClicks.clear();
        // A failing Emissary falls back to the Royal Pigeon.
        List<BlockPos> route = emissaryFailures >= MAX_CLAIM_FAILURES - 1 ? List.of() : emissaryRoute();
        viaEmissary = !route.isEmpty();
        if (viaEmissary) {
            // Claim at the Emissary at the end of the route instead of with the pigeon.
            emissaryWalker = new RouteWalker(this, route, RouteWalker.nearestIndex(route)).lastRadius(EMISSARY_STAND)
                    .settings(travel());
            emissaryTick = timer;
            say(route.size() == 1 ? "Walking to the nearest Emissary" : "Walking the emissary route");
            return;
        }
        int pigeon = MiningCommon.hotbarSlot("Royal Pigeon");
        if (pigeon < 0) {
            say("§cTo claim, put the Royal Pigeon on your hotbar.");
            setEnabled(false);
            return;
        }
        say("Claiming with the Royal Pigeon");
        CommissionsMacro sh = shared();
        InputSequence seq = InputSequence.of(this);
        if (sh != null && sh.rodBeforeClaim()) {
            int rod = rodSlot();
            if (rod < 0) {
                say("§eCast Rod Before Claiming is on, but there is no fishing rod on your hotbar.");
            } else {
                seq.selectHotbar(rod).rightClick().waitTicks(Math.max(1, sh.rodDelayTicks()));
            }
        }
        opening = seq.selectHotbar(pigeon).waitTicks(1).rightClick()
                .waitForContainer(t -> t.contains("Commissions"), MENU_TIMEOUT)
                .onDone(() -> menuSeen = true)
                .onFail(r -> claimFailed("§cCouldn't open the commissions menu: " + r))
                .start();
    }

    private static int rodSlot() {
        LocalPlayer p = Minecraft.getInstance().player;
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.getInventory().getItem(i);
            String id = ItemUtil.vanillaId(s);
            if ("fishing_rod".equals(id) || ItemUtil.name(s).contains("Rod")) {
                return i;
            }
        }
        return -1;
    }

    static boolean claimable(List<String> lore) {
        for (String l : lore) {
            if (l.contains("Click to claim rewards") || l.contains("COMPLETED")) {
                return true;
            }
        }
        return false;
    }

    private void claim() {
        if (viaEmissary && !menuSeen) {
            tickEmissary();
            return;
        }
        if (!menuSeen) {
            return;
        }
        if (!ContainerUtil.isOpen() || !ContainerUtil.titleContains("Commissions")) {
            claimFailed("§eThe Commissions menu closed before everything was claimed.");
            return;
        }
        if (timer - lastClaimTick < 6) {
            return;
        }
        lastClaimTick = timer;
        if (pendingClaim >= 0) {
            if (!claimable(ContainerUtil.lore(pendingClaim))) {
                claimed++;
                claimedThisVisit = true;
                claimFailures = 0;
                emissaryFailures = 0;
            }
            pendingClaim = -1;
        }
        int slot = ContainerUtil.findSlot(v -> !v.playerInventory() && !v.isEmpty() && claimable(v.lore())
                && slotClicks.getOrDefault(v.index(), 0) < 3);
        if (slot >= 0) {
            ContainerUtil.leftClick(slot);
            slotClicks.merge(slot, 1, Integer::sum);
            pendingClaim = slot;
            return;
        }
        ContainerUtil.close();
        closeStrayMenusUntil = timer + 60;
        // The menu is the truth: what still shows DONE in the tab list now is only lagging behind it.
        justClaimed.clear();
        for (CommissionsMacro.Commission c : CommissionsMacro.parseTab()) {
            if (c.done()) {
                justClaimed.add(c.name());
            }
        }
        justClaimedAt = timer;
        if (!claimedThisVisit) {
            claimFailed("§cNothing could be claimed in the commissions menu.");
            return;
        }
        set(State.CHOOSING);
    }

    /**
     * The route to an Emissary to claim at instead of using the Royal Pigeon (Claim at Emissary);
     * empty (the default) keeps the pigeon.
     */
    protected List<BlockPos> emissaryRoute() {
        return List.of();
    }

    private void tickEmissary() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (ContainerUtil.isOpen() && ContainerUtil.titleContains("Commissions")) {
            menuSeen = true;
            RotationManager.cancelAll(this);
            return;
        }
        LivingEntity npc = emissary(p);
        if (emissaryWalker != null && npc != null && inClickReach(p, npc)) {
            // Close enough to click it: stop here instead of walking (or teleporting) on to the planned spot.
            emissaryWalker.cancel();
            emissaryWalker = null;
            emissaryTick = timer;
        }
        if (emissaryWalker != null) {
            RouteWalker.Status st = emissaryWalker.tick();
            if (st == RouteWalker.Status.ARRIVED && emissaryWalker.index() < emissaryRoute().size() - 1) {
                emissaryWalker.go(emissaryWalker.index() + 1);
            } else if (st == RouteWalker.Status.ARRIVED) {
                emissaryWalker = null;
                emissaryTick = timer;
            } else if (st == RouteWalker.Status.FAILED) {
                String why = emissaryWalker.failure();
                emissaryWalker.cancel();
                emissaryWalker = null;
                claimFailed("§cCouldn't walk the emissary route: " + why);
            }
            return;
        }
        if (npc == null || timer - emissaryTick > MENU_TIMEOUT * 2) {
            claimFailed(npc == null ? "§cNo Emissary at the end of the emissary route!" : "§cThe Emissary doesn't respond.");
            return;
        }
        // A click that misses the NPC uses the held item: never hold the teleport item (or a pickaxe ability) here.
        int hand = MiningCommon.plainHandSlot();
        if (hand >= 0 && InputManager.selectedHotbar() != hand) {
            InputManager.selectHotbar(hand);
            return;
        }
        if (emissaryEngage == null || emissaryEngage.target() != npc) {
            if (emissaryEngage != null) {
                emissaryEngage.cancel();
            }
            emissaryEngage = new Engage(this, npc, Engage.Kind.INTERACT, 25f, 20);
        }
        Engage.Status st = emissaryEngage.tick(p);
        if (st == Engage.Status.MOVING) {
            emissaryTick = timer; // the menu timeout runs from when it can be clicked
        } else if (st == Engage.Status.UNREACHABLE) {
            emissaryEngage.cancel();
            emissaryEngage = null;
            claimFailed("§cCan't get to where the Emissary can be clicked.");
        }
    }

    /** The Emissary NPC near the player, or null. */
    private static LivingEntity emissary(LocalPlayer p) {
        for (Entity e : EntityScanner.query().around(p.position()).within(EMISSARY_RANGE).list()) {
            if (e instanceof LivingEntity le && !(e instanceof ArmorStand) && e != p
                    && EntityUtil.labels(le).contains("Emissary")) {
                return le;
            }
        }
        return null;
    }

    /** True when the NPC can be clicked from where the player stands: the crosshair reaches it within entity reach. */
    static boolean inClickReach(LocalPlayer p, Entity npc) {
        return Engage.visiblePoint(p.level(), p.getEyePosition(), npc.getBoundingBox(), Raycast.entityReach() - 0.3) != null;
    }

    // ------------------------------------------------------------------ HUD

    protected List<MacroHud.Row> hudRows() {
        List<MacroHud.Row> rows = new ArrayList<>();
        rows.add(new MacroHud.Row("State", state.label));
        rows.add(new MacroHud.Row("Commission", task == null ? "-" : task.commission()));
        rows.add(new MacroHud.Row("Claimed", String.valueOf(claimed)));
        rows.add(new MacroHud.Row("Blocks", String.valueOf(miner.broken)));
        rows.add(new MacroHud.Row("Time", MacroHud.time(startMs)));
        return rows;
    }
}
