package io.github.bogdanvelicu.kelpie.modules.mining;

import net.minecraft.world.phys.Vec3;
import net.minecraft.core.Direction;
import io.github.bogdanvelicu.kelpie.modules.mining.commissions.CommissionMacroBase;
import io.github.bogdanvelicu.kelpie.util.path.TeleportItem;
import io.github.bogdanvelicu.kelpie.util.path.PathSettings;
import io.github.bogdanvelicu.kelpie.modules.common.TravelMode;
import io.github.bogdanvelicu.kelpie.config.KeybindManager;
import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.MacroModule;
import io.github.bogdanvelicu.kelpie.modules.common.BlockMiner;
import io.github.bogdanvelicu.kelpie.modules.common.MacroHud;
import io.github.bogdanvelicu.kelpie.modules.common.MiningCommon;
import io.github.bogdanvelicu.kelpie.modules.common.MiningHeat;
import io.github.bogdanvelicu.kelpie.modules.common.MiningRoutes;
import io.github.bogdanvelicu.kelpie.modules.common.RouteWalker;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.ModeSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.setting.StringListSetting;
import io.github.bogdanvelicu.kelpie.util.client.Scheduler;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import io.github.bogdanvelicu.kelpie.util.rotation.Raycast;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationTarget;
import io.github.bogdanvelicu.kelpie.util.world.EntityScanner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Mines one kind of ore: whatever of it is in reach, and with Movement on whatever it can walk to, or along a saved
 * route waypoint by waypoint. What counts as ore, and which block goes first, is up to the Ore settings ({@link MiningBlocks});
 * {@link BlockMiner} does the aiming and breaking.
 *
 * <p>On the side it can fight rare goblins that come into reach, use the pickaxe ability ({@link PickaxeAbility}), place
 * a mining deployable at the start and warp away to warm up ({@link ColdReset}). After that warp, or a death, it walks
 * the Return Route and mines on. Changing worlds in any other way stops it.
 */
public class MiningMacro extends MacroModule<MiningMacro.State> {
    public enum State {
        STARTING("Starting"), MINING("Mining"), MOVING("Walking to ore"), ROUTE("Walking the route"),
        RETURNING("Walking back"), WARPING("Warming up"), GOBLIN("Fighting a goblin"), IDLE("No ore in reach");

        final String label;

        State(String label) {
            this.label = label;
        }
    }

    /** How a route's anchor blocks are treated. */
    enum Anchors {
        IGNORE("Like any block"), NEVER("Never mine"), ONLY("Mine nothing else"), FIRST("Mine first"), LAST("Mine last");

        private final String label;

        Anchors(String label) {
            this.label = label;
        }

        static String[] labels() {
            return Arrays.stream(values()).map(a -> a.label).toArray(String[]::new);
        }
    }

    static final String ADD_BLOCK_KEY = "Add Looked-At Block";
    static final int ROUTE_IDLE_TICKS = 10;
    /** So many walks in a vein in a row that did not arrive end the work at a waypoint (a search can take seconds). */
    static final int FAILED_WALKS = 3;
    /** At most this long for the blocks around a waypoint to be looked through (a few ticks when chunks are loaded). */
    static final int VEIN_SCAN_TICKS = 40;
    /** Degrees a tick at a Turn Time of 1. */
    static final double TURN_SPEED = 18;
    /** Outweighs every ore rank. */
    private static final int ANCHOR_RANK = 1000;

    // ===================== What to mine =====================

    private final ModeSetting ore = mode("Ore", "What to mine. With Titanium and Mithril, titanium goes first.",
            MiningBlocks.Target.labels(), MiningBlocks.Target.MITHRIL.ordinal());

    private final ModeSetting mithrilFirst = mode("Mithril First",
            "Which mithril to mine first: gray wool and cyan terracotta are the softest, light blue wool is the hardest.",
            new String[]{"Softest", "Hardest"}, 0).visibleWhen(() -> target().hasMithril());

    private final BooleanSetting bestBlocksOnly = bool("Best Blocks Only",
            "Mine only red sandstone (smooth blocks and slabs) for umber and clay for tungsten, "
                    + "not terracotta or infested cobblestone.", false)
            .visibleWhen(() -> target().hasBestBlocks());

    private final StringListSetting pureOres = strings("Pure Ores", "The pure ores to mine, e.g. Gold. Empty mines all of them.")
            .visibleWhen(() -> target() == MiningBlocks.Target.PURE_ORES);

    private final StringListSetting gemstones = strings("Gemstones", "The gemstones to mine, e.g. Ruby. Empty mines all of them.")
            .visibleWhen(() -> target() == MiningBlocks.Target.GEMSTONES);

    private final StringListSetting customTargets = strings("Custom Targets",
            "The blocks to mine, by their Minecraft id, e.g. diamond_ore. The " + ADD_BLOCK_KEY + " key adds the one you look at.")
            .visibleWhen(() -> target() == MiningBlocks.Target.CUSTOM);

    // 4.5 is vanilla's block reach.
    private final NumberSetting reach = number("Block Reach", "How far away a block may be and still be mined.", 4.5, 2.0, 6.0, 0.1);

    // 18 degrees a tick turns around in half a second; 0.1 is a half turn within one tick, so there is nothing below it.
    private final NumberSetting turnTime = number("Turn Time", "How long turning to a block takes: 2 is twice as long, 0.5 half.", 1.0, 0.1, 3.0, 0.1);

    private final BooleanSetting sneak = bool("Sneak While Mining", "Stay crouched while mining.", false);

    private final BooleanSetting avoidFreshHoles = bool("Avoid Fresh Holes", "Take ore away from where you just mined, so each spot has time to grow back.", false);

    private final BooleanSetting heatmap = bool("Mined Blocks Heatmap", "Mark the blocks mined in the last ten minutes, from red (just now) to blue.", false);

    private final BooleanSetting attackGoblins = bool("Attack Rare Goblins", "Stop mining to hit a Golden or Diamond Goblin that comes into reach.", false);

    // ===================== Getting around =====================

    private final BooleanSetting movement = bool("Movement", "Walk to the next ore once nothing is left in reach. On a route: to the rest of the vein at each waypoint, before going on.", false);

    private final BooleanSetting stayAtHeight = bool("Stay at Start Height", "Only walk to ore at most one block above or below where you started.", false)
            .visibleWhen(movement::isEnabled);

    private final BooleanSetting routeMode = bool("Route Mode", "Walk a saved route over and over, mining at each waypoint.", false);

    private final StringListSetting routeName = strings("Route Name", "The route to walk (/kelpie routes list shows yours).")
            .visibleWhen(routeMode::isEnabled);

    private final ModeSetting travelMode = mode("Travel Mode",
            "How to get from waypoint to waypoint, on the Return Route too. Walk: on foot. AOTV: Direct: teleports straight "
                    + "toward the waypoint through open air, and walks where that isn't possible and the last few blocks. "
                    + "AOTV: Ground Route: walks and teleports along the way.",
            new String[]{TravelMode.WALK, TravelMode.DIRECT, TravelMode.GROUND}, 0)
            .visibleWhen(this::usesRoutes);

    private final NumberSetting manaReserve = number("Mana Reserve", "Mana a teleport must leave behind; below it the macro walks.", 0, 0, 2000, 10)
            .visibleWhen(() -> usesRoutes() && TravelMode.teleports(travelMode.getSelected()));

    private final BooleanSetting renderRoute = bool("Render Route", "Draw the route in the world.", true)
            .visibleWhen(routeMode::isEnabled);

    private final ModeSetting anchorUse = mode("Anchor Blocks", "What to do with the blocks marked as anchors in the route.",
            Anchors.labels(), Anchors.IGNORE.ordinal()).visibleWhen(routeMode::isEnabled);

    private final BooleanSetting skipEmptyWaypoints = bool("Skip Empty Waypoints", "Pass by waypoints whose anchor blocks are all mined out.", false)
            .visibleWhen(routeMode::isEnabled);

    private final BooleanSetting faceWalkDirection = bool("Face Walk Direction", "Look where you are going while walking to ore.", true)
            .visibleWhen(movement::isEnabled);

    private final StringListSetting returnRoute = strings("Return Route",
            "The route from where you respawn or warm up back to your mining spot. Needed for Warp When Cold.");

    // ===================== Cold =====================

    private final BooleanSetting warpWhenCold = bool("Warp When Cold", "Warp to the Base Camp to warm up in the Glacite Tunnels, then walk the Return Route.", false);

    private final NumberSetting coldThreshold = number("Cold Threshold", "The cold at which to warp. You freeze to death at 100.", 50.0, 10.0, 95.0, 1.0)
            .visibleWhen(warpWhenCold::isEnabled);

    // ===================== Pickaxe ability =====================

    private final BooleanSetting usePickaxeAbility = bool("Use Pickaxe Ability", "Use your pickaxe ability each time it is ready.", false);
    private final BooleanSetting speedBoostOnTopaz = bool("Speed Boost on Topaz Only", "Save Mining Speed Boost for topaz.", false)
            .visibleWhen(this::usesAbility);
    private final NumberSetting pickobulusMinOre = number("Pickobulus Min Ore", "Throw Pickobulus only with this much ore within 6 blocks.", 30.0, 5.0, 64.0, 1.0)
            .visibleWhen(this::usesAbility);
    private final BooleanSetting pickobulusInTunnels = bool("Pickobulus in Glacite Tunnels", "Throw Pickobulus in the Glacite Tunnels too.", false)
            .visibleWhen(this::usesAbility);
    private final BooleanSetting blueCheeseSwap = bool("Swap to Blue Cheese Drill", "Use the ability with the Blue Cheese drill on your hotbar, then go back to your tool.", false)
            .visibleWhen(this::usesAbility);

    private final BooleanSetting placeDeployable = bool("Place Deployable", "Put down the Will-o'-wisp or Glacite Lantern on your hotbar when starting.", false);

    private final BooleanSetting showStatsHud = bool("Show Stats HUD", "Show what is mined, how much and how fast.", true);

    // ------------------------------------------------------------------ runtime

    private final BlockMiner miner = new BlockMiner(this);
    private Map<MiningBlocks.Kind, Integer> kinds = Map.of();
    private Set<Block> custom = Set.of();
    private MiningRoutes.Route route;
    private RouteWalker routeWalker;
    private RouteWalker returnWalker;
    /** The way back being walked. */
    private MiningRoutes.Route back;
    /** What the macro goes on with after a goblin. */
    private State afterGoblin = State.MINING;
    /** With Movement on a route: what is left of the vein at this waypoint, each block mined once; else null. */
    private Set<BlockPos> vein;
    /** Places in the vein already mined from or out of reach, and the ones the walk under way may end at. */
    private final Set<BlockPos> usedStands = new HashSet<>();
    private List<BlockPos> stands = List.of();
    /** {@code miner.broken} on arriving at the last such place, and how many walks in a row did not get to one. */
    private int brokenAtStand;
    private int failedWalks;
    /** Ticks since arriving at a waypoint whose vein is not known yet, else -1. */
    private int veinWait = -1;
    private PathExecutor walker;
    private BlockPos walkTarget;
    private int idleTicks;
    private int timer;
    private final ColdReset coldReset = new ColdReset();
    private int startY;
    private int toolSlot = -1;
    private final PickaxeAbility ability = new PickaxeAbility(this);
    private Entity goblin;
    private boolean pendingReturn;
    private Level startLevel;

    public MiningMacro() {
        super("Mining Macro", Category.MINING, "Mines the ore you pick: around you, further away on foot, or along a saved route.", State.IDLE);
        KeybindManager.register(ADD_BLOCK_KEY);
        Scheduler.every(1, this::pollAddBlockKey);
        MiningRoutes.registerCommands();
        // The server said the held tool is too weak for a block: hold a stronger one from now on.
        MiningCommon.onToolTooWeak(() -> {
            if (isEnabled() && toolSlot >= 0) {
                toolSlot = MiningCommon.toolSlot();
            }
        });
    }

    // ------------------------------------------------------------------ public view (gametest)

    public int blocksMined() {
        return miner.broken;
    }

    private MiningBlocks.Target target() {
        return MiningBlocks.Target.values()[ore.getIndex()];
    }

    /** Every block broken this run, in order (gametest view). */
    public final List<BlockPos> brokenLog = new ArrayList<>();

    public boolean abilityReady() {
        return ability.ready();
    }

    private boolean usesAbility() {
        return usePickaxeAbility.isEnabled();
    }

    /** Gametest seam: stores a route in memory (never written to disk). */
    public static void addRouteForTest(String name, List<BlockPos> waypoints, List<BlockPos> anchors) {
        MiningRoutes.memoryOnlyForTest = true;
        MiningRoutes.putForTest(new MiningRoutes.Route(name, List.copyOf(waypoints), List.copyOf(anchors)));
    }

    // ------------------------------------------------------------------ adding custom targets

    private void pollAddBlockKey() {
        if (KeybindManager.consumeClick(ADD_BLOCK_KEY)) {
            addLookedAtBlock();
        }
    }

    /** Adds the looked-at block's registry id to Custom Targets (the {@value #ADD_BLOCK_KEY} key). */
    public void addLookedAtBlock() {
        Minecraft mc = Minecraft.getInstance();
        HitResult hit = mc.hitResult;
        if (mc.level == null || !(hit instanceof BlockHitResult bh) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }
        String id = MiningBlocks.idOf(mc.level.getBlockState(bh.getBlockPos()).getBlock());
        List<String> list = new ArrayList<>(customTargets.get());
        if (list.stream().anyMatch(s -> s.trim().equalsIgnoreCase(id) || s.trim().equalsIgnoreCase("minecraft:" + id))) {
            say(id + " is already a custom target.");
            return;
        }
        list.add(id);
        customTargets.set(list);
        say(id + " is now a custom target.");
    }

    private boolean usesRoutes() {
        return routeMode.isEnabled() || !returnRoute.get().isEmpty();
    }

    private PathSettings travel() {
        return TravelMode.settings(travelMode.getSelected(), manaReserve.getInt());
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onStart() {
        state = State.STARTING;
        idleTicks = 0;
        timer = 0;
        coldReset.cancel();
        ability.reset();
        goblin = null;
        walker = null;
        routeWalker = null;
        returnWalker = null;
        pendingReturn = false;
        vein = null;
        veinWait = -1;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            setEnabled(false);
            return;
        }
        if (!resolveTargets()) {
            setEnabled(false);
            return;
        }
        toolSlot = MiningCommon.toolSlot();
        if (toolSlot < 0) {
            stop("§cPut a pickaxe, drill or gauntlet on your hotbar first.");
            return;
        }
        if (routeMode.isEnabled()) {
            route = MiningRoutes.first(routeName.get());
            if (route == null || route.waypoints().isEmpty()) {
                stop("§cRoute Name doesn't name a saved route with waypoints. /kelpie routes list shows yours.");
                return;
            }
            if (TravelMode.teleports(travelMode.getSelected()) && TeleportItem.find() == null) {
                say("§eNo Aspect of the End or Void on your hotbar, so the route is walked.");
            }
        } else {
            route = null;
        }
        startY = p.getBlockY();
        startLevel = p.level();
        miner.targetsAt(this::isTargetState, (pos, st) -> rankOf(st) + anchorBonus(pos)).filter(pos -> allowed(pos) && (vein == null || vein.contains(pos)));
        brokenLog.clear();
        miner.onBroken(brokenLog::add);
        miner.spread(avoidFreshHoles.isEnabled());
        miner.start();
        applyMinerSettings();
        InputManager.selectHotbar(toolSlot);
        if (placeDeployable.isEnabled()) {
            placeDeployable();
        }
    }

    @Override
    protected void onStop() {
        miner.close();
        walker = null;
        routeWalker = null;
        returnWalker = null;
        vein = null;
    }

    /** Builds the block matcher from the Ore settings; false when empty. */
    private boolean resolveTargets() {
        MiningBlocks.Target target = target();
        if (target == MiningBlocks.Target.CUSTOM) {
            Set<Block> set = new HashSet<>();
            for (String e : customTargets.get()) {
                Block b = MiningBlocks.parseBlockId(e);
                if (b == null) {
                    say("§cThere is no block called " + e + "; leaving it out.");
                } else {
                    set.add(b);
                }
            }
            if (set.isEmpty()) {
                say("§cCustom Targets has no block to mine.");
                return false;
            }
            custom = set;
            kinds = Map.of();
            return true;
        }
        kinds = switch (target) {
            case PURE_ORES -> MiningBlocks.named(target.ranks(), pureOres.get());
            case GEMSTONES -> MiningBlocks.named(target.ranks(), gemstones.get());
            default -> target.ranks(mithrilFirst.getIndex() == 1, bestBlocksOnly.isEnabled());
        };
        custom = Set.of();
        if (kinds.isEmpty()) {
            say("§cNone of the names in the " + target.label + " list is one. Fix them, or empty the list to mine all.");
            return false;
        }
        return true;
    }

    boolean isTargetState(BlockState s) {
        if (!custom.isEmpty()) {
            return custom.contains(s.getBlock());
        }
        for (MiningBlocks.Kind k : kinds.keySet()) {
            if (k.matches(s)) {
                return true;
            }
        }
        return false;
    }

    int rankOf(BlockState s) {
        for (Map.Entry<MiningBlocks.Kind, Integer> e : kinds.entrySet()) {
            if (e.getKey().matches(s)) {
                return e.getValue();
            }
        }
        return 0;
    }

    private Anchors anchorUse() {
        return route == null || route.anchors().isEmpty() ? Anchors.IGNORE : Anchors.values()[anchorUse.getIndex()];
    }

    private boolean allowed(BlockPos pos) {
        return switch (anchorUse()) {
            case NEVER -> !route.anchors().contains(pos);
            case ONLY -> route.anchors().contains(pos);
            default -> true;
        };
    }

    private int anchorBonus(BlockPos pos) {
        return switch (anchorUse()) {
            case FIRST -> route.anchors().contains(pos) ? ANCHOR_RANK : 0;
            case LAST -> route.anchors().contains(pos) ? -ANCHOR_RANK : 0;
            default -> 0;
        };
    }

    private void applyMinerSettings() {
        miner.reach = reach.getDouble();
        miner.speed = (float) (TURN_SPEED / turnTime.getDouble());
        miner.sneak = sneak.isEnabled();
    }

    // ------------------------------------------------------------------ chat

    @Override
    protected void onChat(String text, Component raw, boolean overlay) {
        ability.onChat(text);
        coldReset.onChat(text);
        if (MiningCommon.isDeath(text)) {
            coldReset.cancel();
            walkBack(true);
        }
    }

    /** After a death or warming up: walk the Return Route, then mine again. */
    private void walkBack(boolean died) {
        miner.stop();
        cancelTravel();
        back = MiningRoutes.first(returnRoute.get());
        if (back == null || back.waypoints().isEmpty()) {
            stop("§cNo way back to the ore: set a Return Route.");
            return;
        }
        returnWalker = new RouteWalker(this, back.waypoints(), 0).settings(travel());
        pendingReturn = died;
        timer = 0;
        state = State.RETURNING;
    }

    // ------------------------------------------------------------------ tick

    @Override
    public void onTick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            return;
        }
        if (heatmap.isEnabled()) {
            MiningHeat.render();
        }
        if (mc.level != startLevel && state != State.WARPING) {
            stop("§cYou left the world you were mining in.");
            return;
        }
        applyMinerSettings();
        timer++;
        if (renderRoute.isEnabled() && route != null) {
            MiningRoutes.render(route, 0xFF00E5FF);
        }
        switch (state) {
            case RETURNING -> {
                tickReturn();
                return;
            }
            case WARPING -> {
                tickWarp();
                return;
            }
            default -> {
            }
        }
        int cold = MiningCommon.cold();
        if (warpWhenCold.isEnabled() && cold > 0 && cold >= coldThreshold.getInt()) {
            startWarp();
            return;
        }
        if (attackGoblins.isEnabled() && tickGoblin(p)) {
            return;
        }
        if (vein != null && timer % 5 == 0) {
            // Ore that has grown back is for the next round, or a waypoint would never be done.
            vein.removeIf(b -> !isTargetState(mc.level.getBlockState(b)));
        }
        if (state == State.STARTING) {
            state = route != null ? State.ROUTE : State.MINING;
            if (route != null) {
                routeWalker = new RouteWalker(this, route.waypoints(), RouteWalker.nearestIndex(route.waypoints()))
                        .settings(travel());
            }
        }
        // On the way to a waypoint the hand is the walker's: it may hold the teleport item, and gives the tool back.
        if (state != State.ROUTE && toolSlot >= 0 && InputManager.selectedHotbar() != toolSlot && !ability.swapping()) {
            InputManager.selectHotbar(toolSlot);
        }
        switch (state) {
            case ROUTE -> {
                if (!ability.swapping()) {
                    tickRoute();
                }
            }
            case MOVING -> tickMoving();
            default -> tickMining();
        }
        if (usePickaxeAbility.isEnabled() && state != State.ROUTE) {
            tickAbility(p);
        }
    }

    private void tickMining() {
        if (route != null && !veinKnown()) {
            return;
        }
        boolean mining = miner.tick();
        if (mining) {
            state = State.MINING;
            idleTicks = 0;
            return;
        }
        idleTicks++;
        if (route != null) {
            if (idleTicks > ROUTE_IDLE_TICKS && !walkInVein()) {
                // Done at this waypoint: on to the next one.
                vein = null;
                routeWalker.go(routeWalker.index() + 1);
                state = State.ROUTE;
            }
            return;
        }
        if (movement.isEnabled() && idleTicks > 5) {
            startWalkToOre();
        } else {
            state = State.IDLE;
        }
    }

    private void tickRoute() {
        BlockPos w = routeWalker.current();
        if (skipEmptyWaypoints.isEnabled() && !route.anchors().isEmpty() && !anchorsLeftNear(w)) {
            routeWalker.go(routeWalker.index() + 1);
            return;
        }
        switch (routeWalker.tick()) {
            case ARRIVED -> {
                idleTicks = 0;
                vein = null;
                veinWait = movement.isEnabled() ? 0 : -1;
                state = State.MINING;
            }
            case FAILED -> {
                say("§eSkipping waypoint " + (routeWalker.index() + 1) + ", no way there: " + routeWalker.failure());
                routeWalker.go(routeWalker.index() + 1);
            }
            default -> {
            }
        }
    }

    private boolean anchorsLeftNear(BlockPos w) {
        Minecraft mc = Minecraft.getInstance();
        for (BlockPos a : route.anchors()) {
            if (a.closerThan(w, reach.getDouble() + 2) && isTargetState(mc.level.getBlockState(a))) {
                return true;
            }
        }
        return false;
    }

    /**
     * At a waypoint with Movement on: remembers the vein here, to mine all of it before going on. False while the
     * blocks around are still being looked through, for a few ticks after arriving.
     */
    private boolean veinKnown() {
        if (veinWait < 0) {
            return true;
        }
        List<BlockPos> ore = miner.candidates(RouteVein.RADIUS);
        // The scan learns the radius from the line above and says whether it is through with it a tick later.
        if (++veinWait < 3 || !miner.scan().isComplete() && veinWait < VEIN_SCAN_TICKS) {
            return false;
        }
        veinWait = -1;
        vein = RouteVein.of(ore, Minecraft.getInstance().player.getEyePosition(), reach.getDouble() + 1);
        usedStands.clear();
        failedWalks = 0;
        brokenAtStand = -1;
        return true;
    }

    /** Nothing more in reach: walks to where most of the rest of the vein is. False when the waypoint is done. */
    private boolean walkInVein() {
        if (vein == null) {
            return false;
        }
        LocalPlayer p = Minecraft.getInstance().player;
        Level level = p.level();
        if (miner.broken == brokenAtStand) {
            // Nothing could be seen from here: the ore near this place is behind something, so the rest is chosen from.
            vein.removeIf(b -> b.closerToCenterThan(p.getEyePosition(), reach.getDouble()));
        }
        useUp(p.blockPosition());
        int y = routeWalker.current().getY();
        List<BlockPos> left = vein.stream().filter(b -> isTargetState(level.getBlockState(b)) && isOpen(level, b)
                && (!stayAtHeight.isEnabled() || Math.abs(b.getY() - y) <= 1)).toList();
        if (left.isEmpty() || failedWalks >= FAILED_WALKS) {
            return false;
        }
        List<Map.Entry<BlockPos, Double>> ranked = CommissionMacroBase.standSpots(level, left, b -> 1, p.position(),
                reach.getDouble(), usedStands, 0);
        if (ranked.isEmpty()) {
            return false;
        }
        // The best few go to one search, which ends at the one reached first (see CommissionMacroBase#walkToStand).
        double good = ranked.getFirst().getValue() * 0.7;
        stands = ranked.stream().limit(8).filter(e -> e.getValue() >= good).map(Map.Entry::getKey).toList();
        walkTarget = null;
        walker = PathExecutor.walkTo(this, Goal.oneOf(stands), new PathSettings().allowPartial(false)).arriveTolerance(0.4)
                .faceMovement(faceWalkDirection.isEnabled());
        state = State.MOVING;
        return true;
    }

    /** The end of a walk within the vein. */
    private void tickWalkInVein() {
        if (!walker.isDone()) {
            return;
        }
        if (walker.hasArrived()) {
            failedWalks = 0;
            brokenAtStand = miner.broken;
        } else {
            failedWalks++;
            stands.forEach(this::useUp);
            brokenAtStand = -1;
        }
        cancelWalk();
        idleTicks = 0;
        state = State.MINING;
    }

    /** The blocks around a place see the same ore: none of them is tried again at this waypoint. */
    private void useUp(BlockPos at) {
        for (BlockPos b : BlockPos.betweenClosed(at.offset(-1, -1, -1), at.offset(1, 1, 1))) {
            usedStands.add(b.immutable());
        }
    }

    /** Whether some side of the block is free, so it can be seen; mined ore turns to bedrock and hides what is behind. */
    private static boolean isOpen(Level level, BlockPos b) {
        for (Direction d : Direction.values()) {
            if (!level.getBlockState(b.relative(d)).isSolidRender()) {
                return true;
            }
        }
        return false;
    }

    private void startWalkToOre() {
        LocalPlayer p = Minecraft.getInstance().player;
        for (BlockPos c : miner.candidates(48)) {
            if (stayAtHeight.isEnabled() && Math.abs(c.getY() - startY) > 1) {
                continue;
            }
            if (c.closerToCenterThan(p.getEyePosition(), reach.getDouble())) {
                continue; // in reach but not visible: walking next to it won't help
            }
            walkTarget = c;
            walker = PathExecutor.walkTo(this, Goal.near(c, 2)).arriveTolerance(0.6)
                    .faceMovement(faceWalkDirection.isEnabled());
            state = State.MOVING;
            return;
        }
        state = State.IDLE;
    }

    private void tickMoving() {
        if (vein != null && walker != null) {
            tickWalkInVein();
            return;
        }
        LocalPlayer p = Minecraft.getInstance().player;
        if (walkTarget != null && !isTargetState(Minecraft.getInstance().level.getBlockState(walkTarget))) {
            cancelWalk();
            state = State.MINING;
            return;
        }
        // Stop as soon as something is minable from here.
        if (walkTarget != null && miner.aimPointFor(p, walkTarget) != null) {
            cancelWalk();
            state = State.MINING;
            return;
        }
        if (walker == null || walker.isDone()) {
            if (walker != null && !walker.hasArrived() && walkTarget != null) {
                miner.skip(walkTarget);
            }
            cancelWalk();
            state = State.MINING;
        }
    }

    /** Stops every walk of the macro and forgets the vein: it is about to be somewhere else. */
    private void cancelTravel() {
        cancelWalk();
        vein = null;
        veinWait = -1;
        if (routeWalker != null) {
            routeWalker.cancel();
        }
        if (returnWalker != null) {
            returnWalker.cancel();
        }
    }

    private void cancelWalk() {
        if (walker != null) {
            walker.cancel();
            walker = null;
        }
        walkTarget = null;
    }

    private void tickReturn() {
        if (pendingReturn && timer < 40) {
            return; // let the respawn land first
        }
        RouteWalker.Status s = returnWalker.tick();
        if (s == RouteWalker.Status.ARRIVED) {
            if (returnWalker.index() >= back.waypoints().size() - 1) {
                returnWalker = null;
                say("Back at the ore, mining on.");
                state = State.STARTING;
                miner.start();
            } else {
                returnWalker.go(returnWalker.index() + 1);
            }
        } else if (s == RouteWalker.Status.FAILED) {
            stop("§cCouldn't walk the Return Route: " + returnWalker.failure());
        }
    }

    // ------------------------------------------------------------------ cold

    private void startWarp() {
        miner.stop();
        cancelTravel();
        state = State.WARPING;
        coldReset.start();
    }

    private void tickWarp() {
        switch (coldReset.tick()) {
            case WARM -> {
                startLevel = Minecraft.getInstance().level;
                walkBack(false);
            }
            case FAILED -> stop("§cThe Base Camp warp never warmed you up. Is the warp unlocked?");
            default -> {
            }
        }
    }

    // ------------------------------------------------------------------ goblins

    private boolean tickGoblin(LocalPlayer p) {
        if (goblin == null || !goblin.isAlive() || goblin.distanceTo(p) > reach.getDouble() + 1) {
            goblin = null;
            Optional<Entity> g = EntityScanner.query().within(reach.getDouble()).withNametag("Golden Goblin").alive().nearest();
            if (g.isEmpty()) {
                g = EntityScanner.query().within(reach.getDouble()).withNametag("Diamond Goblin").alive().nearest();
            }
            if (g.isEmpty()) {
                if (state == State.GOBLIN) {
                    state = afterGoblin;
                    idleTicks = 0;
                    RotationManager.cancelAll(this);
                }
                return false;
            }
            goblin = g.get();
            miner.stop();
            if (state != State.GOBLIN) {
                // Any walk ends here: the tool is needed now. A leg to a waypoint starts again afterwards.
                afterGoblin = state == State.ROUTE || state == State.STARTING ? state : State.MINING;
                cancelWalk();
                if (state == State.ROUTE) {
                    routeWalker.cancel();
                }
            }
            RotationManager.request(this, RotationTarget.entity(goblin), RotationManager.PRIORITY_AIM, 20f);
        }
        state = State.GOBLIN;
        if (Raycast.isLookingAt(goblin) && timer % 4 == 0) {
            InputManager.leftClick(this);
        }
        Render3D.entityBox(goblin, 0xFFFFAA00, true);
        return true;
    }

    // ------------------------------------------------------------------ pickaxe ability / deployable

    private void tickAbility(LocalPlayer p) {
        if (!ability.ready() || !io.github.bogdanvelicu.kelpie.util.hypixel.AreaRules.abilitiesWork() || ability.swapping() || miner.target() == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        BlockState at = mc.level.getBlockState(miner.target());
        // While the ability's name is unknown every gate applies.
        if (speedBoostOnTopaz.isEnabled() && ability.mayBe("Mining Speed Boost")) {
            MiningBlocks.Kind topaz = MiningBlocks.gemstone("Topaz");
            if (topaz == null || !topaz.matches(at)) {
                return;
            }
        }
        if (ability.mayBe("Pickobulus")) {
            if (!pickobulusInTunnels.isEnabled() && HypixelUtil.inZone("Glacite Tunnels")) {
                return;
            }
            if (miner.candidates(6).size() < pickobulusMinOre.getInt()) {
                return;
            }
        }
        ability.use(toolSlot, blueCheeseSwap.isEnabled());
    }

    private void placeDeployable() {
        int slot = MiningCommon.hotbarSlot("Will-o'-wisp");
        if (slot < 0) {
            slot = MiningCommon.hotbarSlot("Glacite Lantern");
        }
        if (slot < 0) {
            say("§ePlace Deployable is on, but there is no Will-o'-wisp or Glacite Lantern on your hotbar.");
            return;
        }
        ability.swapThenClick(slot, toolSlot);
    }

    // ------------------------------------------------------------------ HUD

    @Override
    public HudComponent hudComponent() {
        return MacroHud.of(showStatsHud, "Mining Macro", () -> List.of(
                new MacroHud.Row("State", state.label),
                new MacroHud.Row("Ore", ore.getSelected()),
                new MacroHud.Row("Blocks", miner.broken + " (" + MacroHud.perHour(miner.broken, startMs) + "/h)"),
                new MacroHud.Row("Time", MacroHud.time(startMs))));
    }
}
