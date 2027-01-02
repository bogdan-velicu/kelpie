package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.util.hypixel.AreaRules;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.hypixel.ManaModel;
import io.github.bogdanvelicu.kelpie.util.hypixel.ManaTracker;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import io.github.bogdanvelicu.kelpie.util.rotation.Raycast;
import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationRequest;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationTarget;
import io.github.bogdanvelicu.kelpie.util.world.SentChunks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Walks the player along a {@link Pathfinder} path using {@code util/input} (movement keys, sprint,
 * jump) and {@code util/rotation} (turning toward the next node), re-pathing when stuck or knocked off
 * the path. One executor per owner; starting a new walk for the same owner cancels the old one.
 *
 * <pre>{@code
 * walker = PathExecutor.walkTo(this, Goal.near(chestPos, 1))
 *         .sprint(true)
 *         .onArrive(() -> state = State.OPEN_CHEST)
 *         .onFail(reason -> ChatUtil.sendPrefixed("Couldn't walk there: " + reason));
 * // later, every tick: if (walker.isDone()) ...
 * }</pre>
 *
 * <h2>How it walks</h2>
 * Each client tick (start of tick, before vanilla reads input): advance past nodes already reached, steer
 * toward the next one, and press the movement keys that point at it relative to the player's current yaw
 * (so the player moves the right way even while still turning). With {@link #faceMovement(boolean)} on
 * (default) it also asks the rotation manager — at {@link RotationManager#PRIORITY_PATH}, so any module
 * aim wins — to turn toward the path; turned off, it strafes and leaves the view alone. Jumps for
 * step-ups and gap jumps, swims up in water, and jumps when blocked by a low obstacle.
 *
 * <h2>How it teleports</h2>
 * With {@link PathSettings#teleport} and an Aspect of the End or Void on the hotbar, {@link TravelPlanner} may put flights in
 * the path. They are clicked where the plan has them ({@link FlightPilot}), never on a stretch planned on foot, but for one
 * click when its speed bonus was measured to save time ({@link SpeedBonus}).
 *
 * <h2>Recovery and finish</h2>
 * Re-paths (from wherever the player is) when no progress is made for {@link #stuckTicks(int)} ticks,
 * when more than 2.5 blocks off the path, or at the end of a partial path. Gives up after
 * {@link #maxRepaths(int)} re-paths. Arrives when the goal accepts the player's feet block and the player
 * is within {@link #arriveTolerance(double)} blocks (horizontal) of the final node's centre.
 *
 * <h2>Cleanup</h2>
 * All keys and the rotation request are released on arrival, failure, {@link #cancel()}, owner module
 * disable, and world change. While a screen is open the walk pauses (keys are refused) without counting
 * as stuck. Live state is exposed through {@link #debugSnapshot()} (read by the Pathfinder Debug HUD); the path is drawn in-world via
 * {@link Render3D} when {@link #renderPath(boolean)} is on.
 */
public final class PathExecutor {
    public enum State { SEARCHING, WALKING, ARRIVED, FAILED, CANCELLED }

    /** Live state of the walk in progress, for the debug HUD. */
    public record DebugSnapshot(String state, int goalX, int goalY, int goalZ, int pathLength, int nodes,
                                String timings) {
    }

    /** Last published state; {@code null} while no path is being walked. */
    private static volatile DebugSnapshot debugSnapshot;
    /** Debug: receives one line per walking tick (position, camera, keys, node) when set. */
    public static volatile Consumer<String> trace;

    private static final List<PathExecutor> ACTIVE = new ArrayList<>();

    private final Object owner;
    private Goal goal;
    /** Blocks above a climb's node at which landing re-plans from there (see the walking tick). */
    static final double HIGH_LANDING = 1.25;
    static final int MAX_HIGH_LANDINGS = 3;
    private int highLandings;
    /** This walk's outcome record and running checks (see {@code util.feedback}). */
    private io.github.bogdanvelicu.kelpie.util.feedback.Attempt attempt;
    private final io.github.bogdanvelicu.kelpie.util.feedback.WalkChecks checks = new io.github.bogdanvelicu.kelpie.util.feedback.WalkChecks();
    /** A search for a new goal while the current path is still walked ({@link #retarget}). */
    private CompletableFuture<PathResult> retargetSearch;
    private PathSettings settings;
    private State state = State.SEARCHING;
    private String failure = "";
    private CompletableFuture<PathResult> search;
    private PathResult result;
    private List<PathNode> path = List.of();
    private int index;
    private int repaths;
    private int stuck;
    private Vec3 lastProgressPos;
    private int searchDelay;
    private long walkStartMs;
    private long totalSearchMs;
    private int ticks;

    private boolean sprint = true;
    private boolean faceMovement = true;
    private float rotationSpeed = 14f;
    private static final double DEFAULT_TOLERANCE = 0.5;
    private double arriveTolerance = DEFAULT_TOLERANCE;
    private int stuckTicks = 40;
    /** Squared distance from the last progress point that counts as progress (0.6 blocks). */
    static final double PROGRESS_SQ = 0.36;
    private int maxRepaths = 6;
    private boolean renderPath = true;
    private int pathColor = 0xFF55FFFF;
    private Runnable onArrive;
    private Consumer<String> onFail;

    private PathExecutor(Object owner, Goal goal, PathSettings settings) {
        this.owner = owner;
        this.goal = goal;
        this.settings = settings == null ? new PathSettings() : settings.copy();
    }

    private void endAttempt(State end, String why) {
        if (attempt == null) {
            return;
        }
        try {
            recordPace(end);
            if (highLandings > 0) {
                attempt.count("high_landing", highLandings);
            }
            if (end == State.FAILED) {
                io.github.bogdanvelicu.kelpie.util.feedback.Incidents.report("walk_failed", why, attempt);
            }
            attempt.end(end == State.ARRIVED ? io.github.bogdanvelicu.kelpie.util.feedback.Attempt.Outcome.OK
                    : end == State.FAILED ? io.github.bogdanvelicu.kelpie.util.feedback.Attempt.Outcome.FAILED
                    : io.github.bogdanvelicu.kelpie.util.feedback.Attempt.Outcome.ABANDONED, why);
        } catch (RuntimeException e) {
            io.github.bogdanvelicu.kelpie.Kelpie.LOGGER.warn("Walk record failed: {}", e.toString());
        }
    }

    // --- start / configure ----------------------------------------------------------------------

    /** Start walking to {@code goal} with default movement rules. Client thread. */
    public static PathExecutor walkTo(Object owner, Goal goal) {
        return walkTo(owner, goal, null);
    }

    /** Start walking to {@code goal}; cancels {@code owner}'s previous walk. Client thread. */
    public static PathExecutor walkTo(Object owner, Goal goal, PathSettings settings) {
        cancelAll(owner);
        // A macro that crouched for what it did before: walked crouching the player can't step off a ledge, and a
        // teleport click while crouching is an Etherwarp.
        InputManager.release(owner, InputKey.SNEAK);
        PathExecutor ex = new PathExecutor(owner, goal, settings);
        ACTIVE.add(ex);
        ex.walkStartMs = Clock.now();
        ex.attempt = io.github.bogdanvelicu.kelpie.util.feedback.Attempts.begin(ownerName(owner), "walk", String.valueOf(goal));
        ex.startSearch();
        return ex;
    }

    /** Hold sprint while walking straight (default on). */
    public PathExecutor sprint(boolean v) {
        sprint = v;
        return this;
    }

    /** Turn the player toward the path (default on); off = strafe without touching the rotation. */
    public PathExecutor faceMovement(boolean v) {
        faceMovement = v;
        if (!v) {
            RotationManager.cancelAll(this);
        }
        return this;
    }

    /** Humanised camera and movement (default on); off = face the walking line exactly. */
    public PathExecutor humanize(boolean v) {
        humanize = v;
        return this;
    }

    /** Seed for the humanised camera's randomness (default: random per walk). */
    public PathExecutor seed(long v) {
        seed = v;
        return this;
    }

    private long seed = new java.util.Random().nextLong();

    /** Maximum turn speed (degrees per tick) used when facing the path. */
    public PathExecutor rotationSpeed(float degreesPerTick) {
        rotationSpeed = degreesPerTick;
        return this;
    }

    /** Horizontal distance (blocks) from the final node's centre that counts as arrived. */
    public PathExecutor arriveTolerance(double blocks) {
        arriveTolerance = Math.max(0.1, blocks);
        return this;
    }

    /** Ticks without progress before re-pathing. */
    public PathExecutor stuckTicks(int t) {
        stuckTicks = Math.max(5, t);
        return this;
    }

    public PathExecutor maxRepaths(int n) {
        maxRepaths = Math.max(0, n);
        return this;
    }

    public PathExecutor renderPath(boolean v) {
        renderPath = v;
        return this;
    }

    public PathExecutor pathColor(int argb) {
        pathColor = argb;
        return this;
    }

    /** Called once on arrival (client thread). */
    public PathExecutor onArrive(Runnable r) {
        onArrive = r;
        if (state == State.ARRIVED && r != null) {
            r.run();
        }
        return this;
    }

    /** Called once on failure or cancellation, with the reason (client thread). */
    public PathExecutor onFail(Consumer<String> c) {
        onFail = c;
        return this;
    }

    // --- query / control -------------------------------------------------------------------------

    public State state() {
        return state;
    }

    public boolean isDone() {
        return state == State.ARRIVED || state == State.FAILED || state == State.CANCELLED;
    }

    public boolean hasArrived() {
        return state == State.ARRIVED;
    }

    public String failure() {
        return failure;
    }

    /** The path currently being walked (empty while searching). */
    public List<PathNode> path() {
        return path;
    }

    /** Index of the node being walked toward. */
    public int nodeIndex() {
        return index;
    }

    public int repaths() {
        return repaths;
    }

    public Goal goal() {
        return goal;
    }

    public Object owner() {
        return owner;
    }

    /**
     * Walk to {@code newGoal} instead, without stopping: the current path is walked on while the new one is searched,
     * then swapped in where the player is (a moving target, a goblin that ran off). Cancelling and starting a new walk
     * instead released every key and stood still for the whole search (36 such stops in one
     * chase). Outside plain walking it just starts the new search.
     */
    public void retarget(Goal newGoal) {
        goal = newGoal;
        // A flight is over long before or after the search is: the new way starts where it lands.
        flightOn = state == State.WALKING && airborneFlight() ? path.get(index) : null;
        BlockPos start = flightOn != null ? flightOn.pos() : Pathfinder.playerStart();
        if (state != State.WALKING || start == null) {
            if (!isDone()) {
                startSearch();
            }
            return;
        }
        if (retargetSearch != null) {
            retargetSearch.cancel(false);
        }
        if (mend != null) {
            mend.cancel(false);
            mend = null;
        }
        applyMovement();
        applyTeleports();
        retargetSearch = Pathfinder.findAsync(start, newGoal, settings);
    }

    /**
     * Walks to {@code newGoal} without stopping, for something else than so far: how near to get, what to look at and the
     * count of re-paths begin anew.
     */
    public PathExecutor onTo(Goal newGoal) {
        repaths = 0;
        replans = 0;
        arriveTolerance = DEFAULT_TOLERANCE;
        watch = null;
        retarget(newGoal);
        return this;
    }

    /** Whether it is walking and no teleport is left on the way, so that the camera is free for something else. */
    public boolean onFootOnly() {
        return state == State.WALKING && retargetSearch == null
                && path.subList(Math.min(index, path.size()), path.size()).stream().noneMatch(PathNode::teleport);
    }

    /** Whether the way to the last {@link #retarget} is still being searched; another one would throw that search away. */
    public boolean isRetargeting() {
        return retargetSearch != null;
    }

    private static String ownerName(Object owner) {
        return owner instanceof io.github.bogdanvelicu.kelpie.module.Module m ? m.getName()
                : owner == null ? "?" : owner.getClass().getSimpleName();
    }

    /** A check that noticed trouble: an automatic report, once per walk and place. */
    private void trouble(String check, String why) {
        if (check != null && attempt != null) {
            io.github.bogdanvelicu.kelpie.util.feedback.Incidents.report(check, why, attempt);
        }
    }

    /** Stop walking and release everything. */
    public void cancel() {
        finish(State.CANCELLED, "cancelled");
    }

    /** Ends the walk as one that got there: it is close to its end, and its owner goes on to the next place from here. */
    public void closeEnough() {
        finish(State.ARRIVED, null);
    }

    /** Stop every walk owned by {@code owner}. */
    public static void cancelAll(Object owner) {
        for (PathExecutor ex : new ArrayList<>(ACTIVE)) {
            if (ex.owner == owner) {
                ex.cancel();
            }
        }
    }

    /** The walk in progress as shown by the Pathfinder Debug HUD; {@code null} while none is walked. */
    public static DebugSnapshot debugSnapshot() {
        return debugSnapshot;
    }

    /** The walks in progress (read-only view). */
    public static List<PathExecutor> active() {
        return List.copyOf(ACTIVE);
    }

    // --- framework lifecycle ---------------------------------------------------------------------

    /** Start-of-tick driver, called from {@code Actuation}. Framework only. */
    public static void tickAll() {
        if (ACTIVE.isEmpty()) {
            return;
        }
        for (PathExecutor ex : new ArrayList<>(ACTIVE)) {
            if (ex.owner instanceof Module m && !m.isEnabled()) {
                ex.finish(State.CANCELLED, "owner disabled");
                continue;
            }
            try {
                ex.tick();
            } catch (Throwable t) {
                io.github.bogdanvelicu.kelpie.Kelpie.LOGGER.error("Path executor failed", t);
                ex.finish(State.FAILED, "error: " + t);
            }
        }
    }

    /** Cancel everything (world change). Framework only. */
    public static void resetAll(String reason) {
        for (PathExecutor ex : new ArrayList<>(ACTIVE)) {
            ex.finish(State.CANCELLED, reason);
        }
        debugSnapshot = null;
    }

    // --- engine ----------------------------------------------------------------------------------

    /** Clears the way where the path leads through stone; null until a path of a walk that may dig is walked. */
    private Digger digger;

    /** The way around a gap that digging left in the floor ({@link Digger#undercut}); {@link #path} goes on after it. */
    private CompletableFuture<PathResult> mend;
    static final String DIG_USELESS = "your tool does not break the blocks here";
    /** Re-plans because of digging that one place may take. */
    private static final int MAX_DUG_HERE = 8;
    private Vec3 dugFrom;
    private int dugHere;
    /** Searches made at the goal in the air (2 ticks apart): a jump takes a second, and then something else is wrong. */
    private static final int MAX_LANDING_LOOKS = 50;
    /** Ticks a search waits for the player to come down at most (a fall of 60 blocks takes 40). */
    private static final int MAX_LANDING_TICKS = 80;
    /** A search that ends after so few places found the player closed in, not the goal out of reach. */
    private static final int ENCLOSED = 400;
    /** How deep a drop is taken to get out of there. */
    private static final int ESCAPE_FALL = 40;
    /** The last teleport click of any walk: a new walk waits for what the one before it clicked. */
    private static final TeleportAnswer ANSWER = new TeleportAnswer();
    /** Whether the next search waits for the end of a fall or a teleport, and for how long searches have waited. */
    private boolean falling;
    private int landingTicks;
    /** The flight the running {@link #retarget} search goes on from; null when it began where the player stood. */
    private PathNode flightOn;
    private int landingLooks;

    static int jumpBoost() {
        LocalPlayer self = Minecraft.getInstance().player;
        var boost = self == null ? null : self.getEffect(net.minecraft.world.effect.MobEffects.JUMP_BOOST);
        return boost == null || !AreaRules.jumpBoostWorks() ? -1 : boost.getAmplifier();
    }

    /** Whether this walk may teleport here: it is allowed to, and abilities work where the player is. */
    private boolean teleports() {
        return settings.teleport && AreaRules.abilitiesWork();
    }

    private void applyMovement() {
        LocalPlayer self = Minecraft.getInstance().player;
        if (self != null) {
            settings.stepHeight(self.maxUpStep());
            settings.runSpeed(runSpeed(self));
        }
        settings.runAllowance = TravelPace.runAllowance();
        // Without it too: the longer drop out of a place nothing leads out of is set here.
        settings.applyJumpBoost(settings.useJumpBoost ? jumpBoost() : -1);
    }

    /** Blocks a tick the player makes on open ground now. */
    private double runSpeed(LocalPlayer p) {
        return sprintSpeed(p) / (sprint ? 1 : 1.3);
    }

    /** Blocks a tick {@code p} runs at now. */
    static double sprintSpeed(LocalPlayer p) {
        return stats(p).speed() * PathSettings.RUN_PER_SPEED;
    }

    /** What the plan may use of the teleport item: its range, what a hop costs, and the mana there is and that comes back. */
    private void applyTeleports() {
        settings.flight(0, 0).warp(0, 0);
        lowMana = false;
        if (!teleports()) {
            return;
        }
        // Read again for every plan: the range changes with what is built into the item.
        item = TeleportItem.find();
        itemCheckedAt = ticks;
        boolean flies = item != null && item.hasInstant() && flightFailures < MAX_FLIGHT_FAILURES;
        boolean warps = item != null && item.hasEtherwarp() && hopFailures < MAX_WARP_FAILURES;
        if (!flies && !warps) {
            return;
        }
        settings.hopTicks = TravelPace.hopTicks();
        if (flies) {
            settings.flight(item.instantRange(), hopMana());
        }
        if (warps) {
            settings.warp(item.etherRange(), warpMana());
        }
        int spendable = ManaTracker.spendable();
        if (spendable < 0) {
            settings.mana(Double.MAX_VALUE, 0, Double.MAX_VALUE); // unknown: every hop is checked anyway
        } else {
            double spare = ManaTracker.recentlyEmpty(2_000) ? 0 : spendable - settings.manaReserve;
            settings.mana(spare, ManaModel.regen() / 20, ManaTracker.max() + ManaTracker.overflow() - settings.manaReserve);
            lowMana = flies && spare < MANA_BACK_HOPS * hopMana();
        }
    }

    /** Mana one hop takes: measured from this player's clicks once there were some, else what the item says. */
    private double hopMana() {
        return ManaModel.observed(ManaModel.INSTANT) > 0 ? ManaModel.cost(ManaModel.INSTANT) : item.instantMana();
    }

    /** Mana one Etherwarp takes, the same way. */
    private double warpMana() {
        return ManaModel.observed(ManaModel.ETHER) > 0 ? ManaModel.cost(ManaModel.ETHER) : item.etherMana();
    }

    /** Whether the rest of the path climbs higher than the player can jump since their Jump Boost got weaker. */
    private boolean boostLost() {
        if (!settings.useJumpBoost || jumpBoost() >= settings.jumpAmplifier) {
            return false;
        }
        int climb = settings.climbWith(jumpBoost());
        for (int j = Math.max(1, index); j < path.size(); j++) {
            if (path.get(j).move() == PathNode.Move.ASCEND && path.get(j).y() - path.get(j - 1).y() > climb) {
                return true;
            }
        }
        return false;
    }

    /** The first of the next nodes whose chunk is not there: it reads as air, which says nothing about the floor. */
    private int loadedUntil() {
        ClientLevel level = Minecraft.getInstance().level;
        for (int j = index; j < Math.min(path.size(), index + 2 * Digger.LOOK); j++) {
            if (level == null || !SentChunks.isLoaded(level, path.get(j).x() >> 4, path.get(j).z() >> 4)) {
                return j;
            }
        }
        return path.size();
    }

    /** Another way because of what digging did or could not do. Not counted, unless it happens over and over in one place. */
    private void replanDig(LocalPlayer p, String why) {
        if (settings.dig.useless()) {
            finish(State.FAILED, DIG_USELESS);
            return;
        }
        if (dugFrom == null || dugFrom.distanceTo(p.position()) > 1.5) {
            dugFrom = p.position();
            dugHere = 0;
        }
        if (++dugHere > MAX_DUG_HERE) {
            finish(State.FAILED, "digging gets no further here (" + why + ")");
            return;
        }
        replan(why);
    }

    /** Starts looking for a way around a gap in the floor ahead, or takes the one that was found. */
    private void mendFloor(LocalPlayer p) {
        if (mend != null) {
            if (!mend.isDone()) {
                return;
            }
            PathResult r = mend.getNow(null);
            mend = null;
            List<PathNode> joined = r == null || r.status() != PathResult.Status.FOUND ? List.of() : Digger.join(r.nodes(), path);
            if (joined.size() < 2) {
                replanDig(p, "the floor was dug away and there is no way around the gap");
                return;
            }
            path = joined;
            checks.newPath();
            ReportSnapshot.recordPath(path, goal);
            walk.reset();
            progress.reset();
            index = WalkSteer.advance(body(p), path, 1);
            stuck = 0;
            lastProgressPos = p.position();
            return;
        }
        List<PathNode> there = path.subList(0, loadedUntil());
        int gap = p.onGround() && retargetSearch == null ? Digger.undercut(p.level(), there, index) : -1;
        if (gap < 0) {
            return;
        }
        List<BlockPos> on = Digger.rejoin(p.level(), there, gap);
        if (on.isEmpty()) {
            replanDig(p, "the floor at the path's end was dug away");
            return;
        }
        io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", "floor gone at " + path.get(gap).pos().toShortString() + ", mending");
        applyMovement();
        PathSettings s = settings.copy().allowPartial(false).maxNodes(20_000).timeoutMs(500);
        s.horizontalMargin = 8;
        s.verticalMargin = 8;
        s.heuristicWeight = 1;
        s.memory = null; // it is a moment old and may still have the floor
        s.flight(0, 0).warp(0, 0);
        mend = Pathfinder.findAsync(Pathfinder.playerStart(), Goal.oneOf(on), s);
    }

    private void startSearch() {
        if (mend != null) {
            mend.cancel(false);
            mend = null;
        }
        if (retargetSearch != null) {
            retargetSearch.cancel(false); // from where the player no longer goes
            retargetSearch = null;
        }
        BlockPos start = Pathfinder.playerStart();
        if (start == null) {
            finish(State.FAILED, "no world");
            return;
        }
        if (search != null) {
            search.cancel(false);
        }
        state = State.SEARCHING;
        releaseMovement();
        Digger.stop(this);
        applyMovement();
        applyTeleports();
        falling = !settled() && landingTicks < MAX_LANDING_TICKS;
        if (falling) {
            search = null; // no way starts in mid-air or before a teleport: look from where the player ends up
            return;
        }
        // Islands with a navigation graph plan long routes on it; elsewhere (or off the graph) the block search runs.
        NavGraph graph = settings.useNavGraph ? NavPlanner.forArea(io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil.area()) : null;
        CompletableFuture<PathResult> viaGraph = graph == null ? null : NavPlanner.planAsync(graph, start, goal, settings);
        search = viaGraph != null ? viaGraph : Pathfinder.findAsync(start, goal, settings);
    }

    /** Whether the player is where a way can start: not in mid-air, and no teleport is about to move them. */
    private static boolean settled() {
        LocalPlayer p = Minecraft.getInstance().player;
        return Pathfinder.floorKnown() && (p == null || !ANSWER.due(p.position(), Clock.now()));
    }

    /** Takes back a teleport click that has not gone out yet. */
    private void dropClick() {
        if (InputManager.dropItemUses(this)) {
            ANSWER.dropped();
        }
    }

    /** A planned re-plan (mana ran out or came back): not a failure, so it does not count toward maxRepaths. */
    private void replan(String why) {
        io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", "re-plan: " + why);
        if (attempt != null) {
            attempt.count("replan");
        }
        dropClick();
        replans++;
        startSearch();
    }

    private void repath(String why) {
        repaths++;
        if (attempt != null) {
            attempt.count("repath");
        }
        trouble(checks.replan(Clock.now()), why);
        if (repaths > maxRepaths) {
            finish(State.FAILED, "gave up after " + maxRepaths + " re-paths (" + why + ")");
            return;
        }
        io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", "re-path #" + repaths + ": " + why);
        dropClick(); // a teleport queued for the old route must not fly off the new one
        startSearch();
    }

    private void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (path != null && index < path.size() && state == State.WALKING) {
            PathNode n = path.get(index);
            io.github.bogdanvelicu.kelpie.util.client.ActionRecorder.changed("path", "step",
                    index + "/" + path.size() + " " + n.move() + " to " + n.x() + "," + n.y() + "," + n.z()
                            + (n.move() == PathNode.Move.FLIGHT ? " (" + n.hops() + " hops, yaw " + n.yaw() + ", pitch " + n.pitch() + ")" : ""));
        } else {
            io.github.bogdanvelicu.kelpie.util.client.ActionRecorder.changed("path", "step", state);
        }
        if (p == null || mc.level == null) {
            finish(State.CANCELLED, "no world");
            return;
        }
        ticks++;
        paused |= io.github.bogdanvelicu.kelpie.util.input.ScreenPolicy.paused();
        if (hopCooldown > 0) {
            hopCooldown--;
        }
        BONUS.tick(ticks, stats(p).speed());
        if (state == State.SEARCHING) {
            if (searchDelay > 0) {
                searchDelay--;
                publish();
                return;
            }
            if (falling) {
                landingTicks++;
                if (settled() || landingTicks >= MAX_LANDING_TICKS) {
                    startSearch();
                }
                publish();
                return;
            }
            if (search == null || !search.isDone()) {
                publish();
                return;
            }
            PathResult r = search.getNow(null);
            search = null;
            result = r;
            if (r != null) {
                totalSearchMs += r.millis();
            }
            if (r == null || !r.usable()) {
                if (r != null && r.status() == PathResult.Status.FOUND) {
                    // The search started at the goal: there, wherever on it the player stands. In the air, look again
                    // once they have landed: a path of one node is no path, and the walk would fail inside its goal.
                    BlockPos feet = Pathfinder.playerStart();
                    if ((p.onGround() || p.isInWater() || p.onClimbable()) && feet != null
                            && goal.isEnd(feet.getX(), feet.getY(), feet.getZ())) {
                        finish(State.ARRIVED, "");
                    } else if (++landingLooks > MAX_LANDING_LOOKS) {
                        finish(State.FAILED, "no ground under the player");
                    } else {
                        searchDelay = 2;
                        startSearch();
                    }
                    return;
                }
                String why = r == null ? "no result" : r.reason();
                if (r != null && settings.escapeFall == 0 && r.explored() <= ENCLOSED && p.getHealth() > p.getMaxHealth() / 2) {
                    settings = settings.copy();
                    settings.escapeFall = ESCAPE_FALL;
                    settings.useJumpBoost = true; // a leap is better than staying here
                    io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", "nothing leads out of here (" + r.explored()
                            + " places): looks for a longer drop or a leap");
                    startSearch();
                    return;
                }
                repaths++;
                if (repaths > maxRepaths) {
                    finish(State.FAILED, "no path: " + why);
                } else {
                    searchDelay = 10; // fixed back-off before trying again
                    startSearch();
                }
                return;
            }
            path = r.nodes();
            landingTicks = 0;
            planned(r);
            checks.newPath();
            ReportSnapshot.recordPath(path, goal);
            walk.reset();
            progress.reset();
            index = 1;
            stuck = 0;
            lastProgressPos = p.position();
            state = State.WALKING;
        }
        if (state != State.WALKING) {
            return;
        }
        if (retargetSearch != null && retargetSearch.isDone()) {
            PathResult r = retargetSearch.getNow(null);
            retargetSearch = null;
            boolean flying = airborneFlight();
            if (flying && path.get(index) != flightOn) {
                retarget(goal); // it took off meanwhile, from where that search began or beyond
            } else if (flying) {
                // The flight goes on as it is, and the new way from its end. None from there: look again once landed.
                List<PathNode> on = new ArrayList<>(path.subList(index - 1, index + 1));
                if (r != null && r.usable()) {
                    on.addAll(r.nodes().subList(1, r.nodes().size()));
                    planned(r);
                }
                flightIndex = 1;
                path = on;
                index = 1;
                checks.newPath();
                ReportSnapshot.recordPath(path, goal);
                progress.reset();
            } else if (r != null && r.usable()) {
                path = r.nodes();
                planned(r);
                checks.newPath();
                ReportSnapshot.recordPath(path, goal);
                progress.reset();
                index = WalkSteer.join(p.level(), body(p), path, p.maxUpStep());
                stuck = 0;
                lastProgressPos = p.position();
            } else {
                startSearch(); // nothing from here: the usual search with its back-off and failure count
                return;
            }
        }

        if (arrived(p)) {
            finish(State.ARRIVED, "");
            return;
        }

        if (p.onGround() && hop == null && boostLost()) {
            replan("Jump Boost got weaker, the path climbs too high");
            return;
        }
        if (settings.dig != null) {
            mendFloor(p);
            if (state != State.WALKING) {
                return;
            }
        }
        // Where the path leads through stone, the walk goes up to it and no further until the way is clear.
        int digAt = path.size();
        if (settings.dig != null) {
            if (digger == null) {
                digger = new Digger(settings.dig);
            }
            digAt = Digger.end(p.level(), settings.dig, path, index);
        }
        List<PathNode> way = path.subList(0, digAt);

        // Advance past nodes already reached. The look-ahead steering walks straight lines that skip whole runs of
        // nodes, so search as far ahead as it can aim.
        int next = index < digAt ? WalkSteer.advance(body(p), way, index) : index;
        if (next != index) {
            PathNode made = path.get(next - 1);
            index = next;
            stuck = 0;
            // A climb that landed well above its ledge (on the block beside it) left the rest of the plan below the
            // player: steering down to it dropped them off a one-block ledge. Plan again from
            // where they stand; the way on is often along the top.
            if (made.move() == PathNode.Move.ASCEND && p.onGround() && p.getY() - made.y() > HIGH_LANDING
                    && highLandings < MAX_HIGH_LANDINGS) {
                highLandings++;
                replan("landed " + String.format(Locale.ROOT, "%.1f", p.getY() - made.y()) + " above the climb");
                return;
            }
        }
        if (index >= path.size()) {
            if (result != null && result.status() == PathResult.Status.PARTIAL) {
                repath("end of partial path");
                return;
            }
            if (arrived(p, 1.0)) {
                finish(State.ARRIVED, "");
                return;
            }
            // Coming down on the last node, or on the rim beside it: there in a moment. Looking for a new path to it from
            // half a block away had the player stop, and stop again, right at the end.
            if (path.getLast().teleport() || endTicks > 2 * END_PATIENCE) {
                repath("path ended short of the goal");
                return;
            }
            index = path.size() - 1;
        }
        endTicks = index == path.size() - 1 && nearEnd(p) ? endTicks + 1 : 0;
        if (endTicks > END_PATIENCE && closeEnough(p) && result != null && result.status() == PathResult.Status.FOUND) {
            finish(State.ARRIVED, "");
            return;
        }

        if (digAt < path.size()) {
            boolean waiting = index >= digAt;
            if (io.github.bogdanvelicu.kelpie.util.input.ScreenPolicy.macrosRun() && hop == null
                    && !digger.tick(this, p, path, digAt, waiting)) {
                replanDig(p, "a block in the way does not break");
                return;
            }
            if (waiting && distanceToSegmentXZ(p.position(), path.get(digAt - 1).center(), path.get(digAt).center()) <= 2.5
                    && p.getY() > path.get(digAt - 1).y() - 4) {
                releaseMovement();
                stuck = 0;
                lastProgressPos = p.position();
                progress.reset();
                publish();
                if (renderPath) {
                    draw();
                }
                return;
            }
        } else if (digger != null) {
            digger.settle(p.level());
            Digger.stop(this);
        }

        if (flightIndex >= 0 && index != flightIndex) {
            resetFlight(); // the index moved on
        }
        if (manaBack() && (p.onGround() || p.isInWater())) {
            replan("mana is back, teleporting again");
            return;
        }
        if (path.get(index).move() == PathNode.Move.FLIGHT) {
            tickFlight(p);
            publish();
            if (renderPath && state == State.WALKING && index < path.size()) {
                draw();
            }
            return;
        }
        if (path.get(index).move() == PathNode.Move.WARP ? hop != null || startWarp(mc, p) : hop != null || startHop(mc, p)) {
            tickHop(p);
            publish();
            if (renderPath) {
                draw();
            }
            return;
        }

        PathNode target = path.get(index);
        if (state != State.WALKING || target.move() == PathNode.Move.WARP) {
            publish(); // getting ready for an Etherwarp, or looking for another way
            return;
        }
        PathNode prev = path.get(index - 1);
        Vec3 pos = p.position();

        // Knocked off the path? (Measured against the next stretch: the look-ahead steering cuts corners.)
        double offPath = Double.MAX_VALUE;
        for (int j = index; j < Math.min(path.size(), index + 10); j++) {
            offPath = Math.min(offPath, distanceToSegmentXZ(pos, path.get(j - 1).center(), path.get(j).center()));
        }
        if (offPath > 2.5 || pos.y < Math.min(prev.y(), target.y()) - 4) {
            repath("off path");
            return;
        }

        // Stuck? (Paused while a screen is open: keys are refused then.) Progress is measured from a fixed anchor, so
        // shuffling back and forth against a wall does not count as moving.
        if (io.github.bogdanvelicu.kelpie.util.input.ScreenPolicy.macrosRun()) {
            if (lastProgressPos == null || pos.distanceToSqr(lastProgressPos) > PROGRESS_SQ) {
                lastProgressPos = pos;
                stuck = 0;
            } else if (++stuck > stuckTicks) {
                repath("stuck");
                return;
            }
            if (progress.stalled(index, Math.hypot(target.center().x - pos.x, target.center().z - pos.z), stuckTicks * 2)) {
                progress.reset();
                repath("not getting any further along the path");
                return;
            }
        }

        steer(p, prev, target, index < digAt ? way : path);
        Consumer<String> tr = trace;
        if (tr != null) {
            tr.accept(String.format(Locale.ROOT, "t%d pos %.2f %.2f %.2f yaw %.1f pitch %.1f keys %s%s%s%s%s%s node %d/%d %s %d,%d,%d",
                    ticks, pos.x, pos.y, pos.z, p.getYRot(), p.getXRot(),
                    InputManager.isHeldBy(this, InputKey.FORWARD) ? "W" : "", InputManager.isHeldBy(this, InputKey.LEFT) ? "A" : "",
                    InputManager.isHeldBy(this, InputKey.BACK) ? "S" : "", InputManager.isHeldBy(this, InputKey.RIGHT) ? "D" : "",
                    InputManager.isHeldBy(this, InputKey.SPRINT) ? "+spr" : "", InputManager.isHeldBy(this, InputKey.JUMP) ? "+jmp" : "",
                    index, path.size(), target.move(), target.x(), target.y(), target.z()));
        }
        publish();
        if (renderPath) {
            draw();
        }
    }

    // --- clicks ----------------------------------------------------------------------------------

    /** Ticks between two clicks at least (players: 3 most of the time). */
    static final int CLICK_GAP = 3;
    /** Camera speed for a flight's aims: between clicks they move a degree or two, a new direction a little faster. */
    static final float AIM_TURN = 7f;
    /**
     * Camera speed for a big turn (over {@link #FLICK_ANGLE}) in the air: at {@link #AIM_TURN} a flight doubling back
     * over a wall takes as long as falling back down; a player flicks.
     */
    static final float FLICK_TURN = 24f;
    static final float FLICK_ANGLE = 45f;
    /** Downward speed (blocks a tick) past which the camera turns at {@link #FLICK_TURN} whatever the angle. */
    static final double FALLING_SPEED = 0.25;
    /** Ticks after which a click that did not move the player is taken as refused. */
    static final int ANSWER_TICKS = 10;

    /** A refused click is not tried again from the same block within this many degrees, for this many ticks. */
    static final float REFUSED_DEGREES = 10f;
    static final int REFUSED_TICKS = 1200;
    /** Clicks Hypixel did not move us for: {x, y, z (feet block), yaw, pitch, tick}. */
    private final List<float[]> refusedClicks = new java.util.ArrayList<>();

    /**
     * Remembers a click that did not move the player, so it is not tried again from there, and logs what the client
     * sees along its line (to compare with what Hypixel counted as in the way).
     */
    private void refuse(LocalPlayer p, Vec3 from, float yaw, float pitch) {
        refusedClicks.removeIf(r -> ticks - r[5] > REFUSED_TICKS);
        refusedClicks.add(new float[] {(float) Math.floor(from.x), (float) Math.floor(from.y + 0.5),
                (float) Math.floor(from.z), yaw, pitch, ticks});
        double[] d = Transmission.dir(yaw, pitch);
        StringBuilder seen = new StringBuilder();
        BlockPos last = null;
        for (double t = 0.2; t <= 4 && seen.length() < 300; t += 0.2) {
            for (int up = 0; up <= 1; up++) {
                BlockPos b = BlockPos.containing(from.x + d[0] * t, from.y + 0.5 + up + d[1] * t, from.z + d[2] * t);
                if (!b.equals(last) && !p.level().getBlockState(b).isAir()) {
                    seen.append(' ').append(b.toShortString()).append('=')
                            .append(net.minecraft.core.registries.BuiltInRegistries.BLOCK
                                    .getKey(p.level().getBlockState(b).getBlock()).getPath());
                    last = b;
                }
            }
        }
        io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", String.format(Locale.ROOT,
                "a click did not move us (from %.2f %.2f %.2f, yaw %.1f pitch %.1f); within 4 blocks:%s",
                from.x, from.y, from.z, yaw, pitch, seen.length() == 0 ? " only air" : seen));
    }

    /** Whether a click from {@code pos} at (yaw, pitch) was refused lately. */
    private boolean refused(Vec3 pos, float yaw, float pitch) {
        int bx = (int) Math.floor(pos.x);
        int by = (int) Math.floor(pos.y + 0.5);
        int bz = (int) Math.floor(pos.z);
        for (float[] r : refusedClicks) {
            if (r[0] == bx && r[1] == by && r[2] == bz && ticks - r[5] <= REFUSED_TICKS
                    && Math.abs(Rotation.wrap(yaw - r[3])) < REFUSED_DEGREES && Math.abs(pitch - r[4]) < REFUSED_DEGREES) {
                return true;
            }
        }
        return false;
    }

    /** Ticks the camera takes from where it looks to ({@code yaw}, {@code pitch}) at the airborne turn speed. */
    static int turnTicks(LocalPlayer p, float yaw, float pitch) {
        double angle = Math.max(Math.abs(Rotation.wrap(yaw - p.getYRot())), Math.abs(pitch - p.getXRot()));
        return (int) Math.ceil(angle / FLICK_TURN) + 1;
    }

    private static Vec3 predict(LocalPlayer p, int ticks) {
        return predict(p.level(), p.position(), p.getDeltaMovement(), ticks);
    }

    /**
     * Where an airborne player with no keys held is {@code ticks} ticks from now: vanilla air physics, down to the floor.
     * Without the floor a click was judged from inside a roof just landed on, where only the way back up is open.
     */
    static Vec3 predict(net.minecraft.world.level.BlockGetter level, Vec3 from, Vec3 v, int ticks) {
        double x = from.x, y = from.y, z = from.z, vx = v.x, vy = v.y, vz = v.z;
        for (int i = 0; i < ticks; i++) {
            x += vx;
            z += vz;
            for (int by = (int) Math.floor(y - 1e-4); by >= Math.floor(y + vy); by--) {
                BlockPos b = BlockPos.containing(x, by, z);
                var shape = level.getBlockState(b).getCollisionShape(level, b);
                double top = shape.isEmpty() ? Double.NEGATIVE_INFINITY : by + shape.max(Direction.Axis.Y);
                if (top <= y + 1e-4 && top >= y + vy) {
                    return new Vec3(x, top, z);
                }
            }
            y += vy;
            vx *= 0.91;
            vz *= 0.91;
            vy = (vy - 0.08) * 0.98;
        }
        return new Vec3(x, y, z);
    }

    // --- teleport shortcuts ----------------------------------------------------------------------

    private TeleportPlanner.Hop hop;
    private TeleportItem item;
    private int itemCheckedAt = -1000;
    private int hopTicks;
    private int clickedAt;
    private Vec3 hopFrom;
    private int hopCooldown;
    private int hopFailures;
    /** Etherwarps and single teleports that went wrong in a row; at this many, the rest of the walk does without. */
    private static final int MAX_WARP_FAILURES = 3;
    /** Ticks an Etherwarp waits for its mana before another way is looked for. */
    private static final int WARP_PATIENCE = 40;
    private int warpWaited;
    private int restoreSlot = -1;

    /**
     * At the launch spot of an Etherwarp: true once it can be aimed from here. Until then the player steps onto the middle of
     * the spot or waits a moment for mana; when neither helps, another way is looked for.
     */
    private boolean startWarp(Minecraft mc, LocalPlayer p) {
        if (io.github.bogdanvelicu.kelpie.util.input.ScreenPolicy.paused()) {
            return false;
        }
        lastProgressPos = p.position();
        stuck = 0;
        if (item == null || !item.hasEtherwarp() || !teleports()) {
            replan("no Etherwarp");
            return false;
        }
        if (!p.onGround()) {
            releaseMovement();
            if (++warpWaited > WARP_PATIENCE) {
                replan("not on the ground for the Etherwarp");
            }
            return false;
        }
        if (!ManaTracker.canAfford((int) Math.ceil(warpMana()), settings.manaReserve)) {
            releaseMovement();
            if (++warpWaited > WARP_PATIENCE) {
                replan("low on mana");
            }
            return false;
        }
        PathNode n = path.get(index);
        Vec3 eye = p.position().add(0, WarpEye.height(), 0);
        Vec3 aim = TeleportPlanner.etherAim(TeleportPlanner.Blocks.of(mc.level), eye, n.x(), n.y(), n.z(), item.etherRange());
        if (aim == null) {
            if (!lineUp(p)) {
                warpFailed("landing not in sight");
            }
            return false;
        }
        hop = new TeleportPlanner.Hop(TeleportPlanner.Kind.ETHERWARP, index, aim, n.pos(), 0);
        hopTicks = 0;
        clickedAt = -1;
        hopFrom = p.position();
        releaseMovement();
        io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", String.format(Locale.ROOT, "etherwarp to %d,%d,%d, %.0f blocks",
                n.x(), n.y(), n.z(), eye.distanceTo(aim)));
        return true;
    }

    /** Another way, without this Etherwarp. */
    private void warpFailed(String why) {
        settings.noWarp.add(path.get(index).pos().asLong());
        hopFailures++;
        resetFlight();
        replan("Etherwarp: " + why);
    }

    /** Looks for a teleport shortcut (every 4 ticks, on the ground, when mana allows); true when one starts. */
    private boolean startHop(Minecraft mc, LocalPlayer p) {
        if (!teleports() || hopCooldown > 0 || hopFailures >= MAX_WARP_FAILURES || io.github.bogdanvelicu.kelpie.util.input.ScreenPolicy.paused() || !p.onGround()
                || flightIndex >= 0
                || (ticks & 3) != 0) {
            return false;
        }
        if (ticks - itemCheckedAt > 40) {
            item = TeleportItem.find();
            itemCheckedAt = ticks;
        }
        if (item == null) {
            return false;
        }
        // Teleports are in the plan where they are faster; here one is clicked only for the speed it gives.
        if (!item.hasInstant() || !bonusClick() || !ManaTracker.canAfford(item.instantMana(), settings.manaReserve)) {
            return false;
        }
        TeleportPlanner.Hop h = TeleportPlanner.pick(TeleportPlanner.Blocks.of(mc.level), p.position(), true,
                path.subList(0, nextFlight()), index, item, 0, false, true);
        if (h == null) {
            return false;
        }
        hop = h;
        hopTicks = 0;
        clickedAt = -1;
        hopFrom = p.position();
        releaseMovement();
        io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", String.format(Locale.ROOT, "%s to node %d (%d,%d,%d), saves %.0f",
                h.kind(), h.index(), h.land().getX(), h.land().getY(), h.land().getZ(), h.saving()));
        return true;
    }

    /** What clicks were seen to do to the player's speed, over all walks. */
    private static final SpeedBonus BONUS = new SpeedBonus();
    /** Ticks a click for its speed must save beyond what it takes. */
    static final double BONUS_SAVING = 10;

    /** Whether a click now, for the speed it was seen to give, saves clearly more than it takes on the run ahead. */
    private boolean bonusClick() {
        double run = 0;
        for (int j = index; j < nextFlight(); j++) {
            run += Math.hypot(path.get(j).x() - path.get(j - 1).x(), path.get(j).z() - path.get(j - 1).z());
        }
        return BONUS.saves(run / settings.runSpeed) > BONUS_SAVING + TravelClock.TAKE_OFF + TravelClock.LANDING;
    }

    /** The index of the next flight or Etherwarp of the path, or its end. */
    private int nextFlight() {
        int j = index;
        while (j < path.size() && !path.get(j).teleport()) {
            j++;
        }
        return j;
    }

    // --- flights (planned by TravelPlanner, flown by FlightPilot) --------------------------------------

    private int flightIndex = -1;
    private int flightTicks;
    /** Hops of the flight made so far. */
    private int flightMade;
    private int flightClicks;
    private int flightClickTick;
    private Vec3 flightClickPos;
    /** Speed upwards (blocks a tick, falling is negative) at that click. */
    private double flightClickRise;
    /** What that click was made for; null when it is not expected to get on. */
    private FlightPilot.Click flightClick;
    /** The look of the click before, for how much of the time between two clicks went into turning. */
    private double[] flightLastLook;
    private float flightClickYaw;
    private float flightClickPitch;
    private int flightRefused;
    private int flightAimTicks;
    private int flightJumpTick = -1000;
    private int flightNoClick;
    /** The click being aimed at (kept while it still works from where the player is). */
    private FlightPilot.Click flightAim;
    /** Flights that went wrong in a row; at this many, the rest of the walk is on foot. A good landing resets it. */
    private int flightFailures;
    static final int MAX_FLIGHT_FAILURES = 4;
    /** This near (blocks) to the planned spot, on its floor, a flight may go over into walking. */
    private static final double BESIDE_LANDING = 6;
    /** Ticks a flight waits for its mana at most beyond the time the measured regeneration needs. */
    static final int MANA_PATIENCE = 60;
    /** A plan made with mana for fewer hops than this is made again once there is mana for twice as many. */
    static final int MANA_BACK_HOPS = 4;
    /** The plan was made while mana was low. */
    private boolean lowMana;

    /** Whether mana has come back since a plan was made without much of it, and enough of the way is left. Checked every second. */
    private boolean manaBack() {
        return lowMana && teleports() && item != null && item.hasInstant() && ticks % 20 == 0 && path.size() - index >= 24
                && flightFailures < MAX_FLIGHT_FAILURES && ManaTracker.known()
                && ManaTracker.canAfford((int) Math.ceil(2 * MANA_BACK_HOPS * hopMana()), settings.manaReserve);
    }

    /** Whether the player is on one of the path's flights, past its first click. */
    private boolean airborneFlight() {
        return index < path.size() && flightIndex == index && flightClicks > 0;
    }

    private void resetFlight() {
        flightIndex = -1;
        flightTicks = 0;
        flightMade = 0;
        flightClicks = 0;
        flightClickTick = -100;
        flightClickPos = null;
        flightLastLook = null;
        flightRefused = 0;
        flightAimTicks = 0;
        flightNoClick = 0;
        flightLineUp = 0;
        flightAim = null;
    }

    /**
     * One tick of a {@link PathNode.Move#FLIGHT}: settles the click on its way, then asks {@link FlightPilot} for the
     * next one from where the player really is, aims, and clicks once the server has the aim. Over the planned floor it
     * falls, and the walk goes on along the same path.
     */
    private void tickFlight(LocalPlayer p) {
        PathNode n = path.get(index);
        if (io.github.bogdanvelicu.kelpie.util.input.ScreenPolicy.paused()) {
            return;
        }
        if (flightIndex != index) {
            resetFlight();
            if (item == null || !item.hasInstant()) {
                item = TeleportItem.find();
                itemCheckedAt = ticks;
            }
            if (item == null || !item.hasInstant() || !teleports()) {
                replan("no teleport item");
                return;
            }
            flightIndex = index;
            releaseMovement();
        }
        flightTicks++;
        Vec3 pos = p.position();
        lastProgressPos = pos;
        stuck = 0;
        if (flightClickPos != null) {
            if (FlightPilot.teleported(flightClickPos.x, flightClickPos.y, flightClickPos.z, flightClickRise,
                    ticks - flightClickTick, pos.x, pos.y, pos.z)) {
                flightClickPos = null;
                flightRefused = 0;
                flightMade = FlightPilot.made(n, flightMade, flightClick, pos.x, pos.y, pos.z);
                flightClick = null;
            } else if (ticks - flightClickTick > ANSWER_TICKS) {
                refuse(p, flightClickPos, flightClickYaw, flightClickPitch);
                flightClickPos = null;
                if (++flightRefused >= 3) {
                    failFlight("three clicks in a row did not move us");
                    return;
                }
            } else {
                return; // a click is on its way
            }
        }
        Transmission.Free free = Transmission.Free.of(p.level());
        boolean airborne = !p.onGround() && !p.isInWater();
        if (flightClicks > 0 && FlightPilot.over(free, n, p.getBlockX(), (int) Math.floor(pos.y + 0.01), p.getBlockZ())) {
            if (!airborne) {
                landed();
            }
            return;
        }
        if (flightClicks > 0 && besideLanding(p, n, free, airborne)) {
            return;
        }
        if (waitingForMana(p, n)) {
            return;
        }
        if (flightClicks > 0 && ticks - flightClickTick > 60) {
            failFlight("timed out");
            return;
        }
        if (InputManager.selectedHotbar() != item.slot()) {
            if (restoreSlot < 0) {
                restoreSlot = InputManager.selectedHotbar();
            }
            InputManager.selectHotbar(item.slot());
        }
        int range = item.instantRange();
        java.util.function.BiPredicate<Float, Float> allowed = (yw, pt) -> !refused(pos, yw, pt);
        // The click being aimed at is kept while it still works: choosing afresh every tick favours whatever the turning
        // camera is nearest, so the aim chases itself. In the air it is judged from where the player will be once the
        // camera gets there: falling a block a tick, an aim chosen for this spot is stale on arrival.
        FlightPilot.Click c = null;
        if (flightAim != null && allowed.test(flightAim.yaw(), flightAim.pitch())) {
            Vec3 at = airborne ? predict(p, turnTicks(p, flightAim.yaw(), flightAim.pitch())) : pos;
            c = FlightPilot.good(free, n, flightMade, at.x, at.y, at.z, flightAim.yaw(), flightAim.pitch(), range);
        }
        if (c == null) {
            c = !airborne ? FlightPilot.next(free, n, flightMade, pos.x, pos.y, pos.z, p.getYRot(), p.getXRot(), range, allowed)
                    : FlightPilot.aim(free, n, flightMade, (yw, pt) -> {
                        Vec3 at = predict(p, turnTicks(p, yw, pt));
                        return new double[] {at.x, at.y, at.z};
                    }, pos.x, pos.y, pos.z, p.getYRot(), p.getXRot(), range, allowed);
        }
        flightAim = c;
        if (c == null) {
            noClick(p, n, free, range, allowed, airborne);
            return;
        }
        flightNoClick = 0;
        if (flightLineUp > 0) {
            releaseMovement();
        }
        boolean falling = airborne && p.getDeltaMovement().y < -FALLING_SPEED;
        boolean flick = airborne && (falling || Math.abs(Rotation.wrap(c.yaw() - p.getYRot())) > FLICK_ANGLE);
        // On the ground the turn before the take-off costs as much as in the air: quicker than a nudge between clicks.
        float speed = flick ? FLICK_TURN : airborne ? AIM_TURN : human == null ? 18f : human.aimSpeed() + 6f;
        RotationRequest aim = RotationManager.request(this, RotationTarget.angles(c.yaw(), c.pitch()),
                RotationManager.PRIORITY_NORMAL, speed).easing(RotationRequest.Easing.SMOOTH);
        if (ticks - flightClickTick < CLICK_GAP) {
            return;
        }
        // Or where the camera already looks, when that click does as well: no waiting on the last degree.
        boolean click = serverHasRotation();
        if (click && !aim.isOnTarget(1.5f)) {
            FlightPilot.Click now = allowed.test(p.getYRot(), p.getXRot())
                    ? FlightPilot.good(free, n, flightMade, pos.x, pos.y, pos.z, p.getYRot(), p.getXRot(), range) : null;
            click = now != null && now.hop() >= c.hop();
        }
        if (!click) {
            if (++flightAimTicks > 30) {
                failFlight("the camera never got to the aim");
            }
            return;
        }
        double[] look = Transmission.dir(p.getYRot(), p.getXRot());
        if (flightLastLook != null) {
            TravelPace.hop(ticks - flightClickTick, TravelClock.bend(TravelClock.angle(flightLastLook, look)));
        }
        BONUS.click(ticks, stats(p).speed());
        InputManager.useItemInAir(this); // not rightClick: an NPC in the way would take it
        ANSWER.clicked(pos, p.onGround() ? 0 : p.getDeltaMovement().y, Clock.now());
        flightLastLook = look;
        flightClickTick = ticks;
        flightClickPos = pos;
        flightClickRise = p.onGround() ? 0 : p.getDeltaMovement().y;
        flightClick = FlightPilot.clicked(free, n, flightMade, pos.x, pos.y, pos.z, p.getYRot(), p.getXRot(), range);
        flightClickYaw = p.getYRot();
        flightClickPitch = p.getXRot();
        flightAimTicks = 0;
        flightAim = null;
        teleportClicks++;
        if (attempt != null) {
            attempt.count("teleport");
        }
        if (++flightClicks > n.hops() + 6) {
            failFlight("more clicks than planned and still not there");
        }
    }

    /** Whether the flight still has to wait for its mana, on the ground; plans again when that takes too long. */
    private boolean waitingForMana(LocalPlayer p, PathNode n) {
        int spendable = ManaTracker.spendable();
        boolean empty = ManaTracker.recentlyEmpty(2_000);
        if (spendable < 0 && !empty) {
            return false;
        }
        double perTick = ManaModel.regen() / 20;
        double left = Math.max(1, n.hops() - flightMade);
        double need = flightClicks > 0 ? hopMana() : left * hopMana() - (left - 1) * perTick * settings.hopTicks;
        if (!empty && spendable >= need + settings.manaReserve) {
            return false;
        }
        double patience = MANA_PATIENCE + (perTick <= 0 ? 0 : hopMana() * left / perTick);
        if (p.onGround() && (flightClicks > 0 || flightTicks > patience)) {
            resetFlight();
            replan("low on mana");
        }
        return true;
    }

    /** No click gets on: wait out a fall, jump when that helps, else plan again from here. */
    private void noClick(LocalPlayer p, PathNode n, Transmission.Free free, int range,
                         java.util.function.BiPredicate<Float, Float> allowed, boolean airborne) {
        if (airborne) {
            return; // look again on the way down, and from the floor
        }
        Vec3 pos = p.position();
        if (ticks - flightJumpTick > 20 && FlightPilot.next(free, n, flightMade, pos.x, pos.y + FlightPilot.JUMP_HEIGHT, pos.z,
                p.getYRot(), p.getXRot(), range, allowed) != null) {
            flightJumpTick = ticks;
            InputManager.click(this, InputKey.JUMP);
            return;
        }
        if (lineUp(p)) {
            return;
        }
        if (++flightNoClick > 3) {
            failFlight("no click from here gets on");
        }
    }

    /** Ticks spent stepping onto the launch spot, and how long that may take. */
    private int flightLineUp;
    private static final int LINE_UP_TICKS = 20;

    /**
     * Before the first click: steps onto the middle of the launch spot the clicks were planned from. A steep one out of a
     * pit does not go from half a block beside it, and planning again from there gave the same plan each time.
     */
    private boolean lineUp(LocalPlayer p) {
        Vec3 spot = path.get(index - 1).center();
        double off = Math.hypot(spot.x - p.getX(), spot.z - p.getZ());
        if (flightClicks > 0 || off < 0.15 || off > 1.5 || flightLineUp >= LINE_UP_TICKS) {
            releaseMovement();
            return false;
        }
        flightLineUp++;
        BlockPos feet = p.blockPosition();
        WalkSteer.Step step = walk.stats(stats(p)).steer(body(p), p.level(),
                List.of(new PathNode(feet.getX(), feet.getY(), feet.getZ(), PathNode.Move.START), path.get(index - 1)), 1, false);
        InputManager.set(this, InputKey.FORWARD, step.forward());
        InputManager.set(this, InputKey.BACK, step.back());
        InputManager.set(this, InputKey.LEFT, step.left());
        InputManager.set(this, InputKey.RIGHT, step.right());
        return true;
    }

    /**
     * On the flight's floor a few blocks from the planned spot, or about to fall onto it, with a straight walk to that spot
     * or to where the path goes on: as good as landed, true. A teleport goes its full range where nothing stops it, and the
     * longer that is the further from the spot it may end; clicking on for the exact spot then meant turning round
     * and teleporting back and forth over it.
     */
    private boolean besideLanding(LocalPlayer p, PathNode n, Transmission.Free free, boolean airborne) {
        int feet = FlightPilot.groundBelow(free, p.getBlockX(), (int) Math.floor(p.getY() + 0.01), p.getBlockZ());
        if (feet == Integer.MIN_VALUE) {
            return false;
        }
        Vec3 pos = new Vec3(p.getX(), airborne ? feet : p.getY(), p.getZ());
        PathNode next = index + 1 < path.size() && path.get(index + 1).move() == PathNode.Move.WALK ? path.get(index + 1) : null;
        boolean on = next != null && walkOver(p.level(), pos, feet, n, next, stats(p).stepHeight());
        if (!on && !walkOver(p.level(), pos, feet, n, n, stats(p).stepHeight())) {
            return false;
        }
        if (airborne) {
            return true; // falling onto it
        }
        if (!on) {
            List<PathNode> rest = new java.util.ArrayList<>();
            rest.add(new PathNode(p.getBlockX(), feet, p.getBlockZ(), PathNode.Move.START));
            rest.add(new PathNode(n.x(), n.y(), n.z(), PathNode.Move.WALK));
            rest.addAll(path.subList(index + 1, path.size()));
            path = rest;
            checks.newPath();
            ReportSnapshot.recordPath(path, goal);
            index = 0;
        }
        landed();
        return true;
    }

    /** Whether the player, on floor {@code feet} near the landing {@code n} of a flight, can walk straight on to {@code to}. */
    static boolean walkOver(net.minecraft.world.level.BlockGetter level, Vec3 pos, int feet, PathNode n, PathNode to, float stepHeight) {
        return Math.abs(feet - n.y()) <= 1 && Math.hypot(pos.x - n.x() - 0.5, pos.z - n.z() - 0.5) <= BESIDE_LANDING
                && WalkSteer.clearSlope(level, pos, feet, to.center(), to.y(), stepHeight);
    }

    /** On the planned floor: the walk goes on from there. */
    private void landed() {
        RotationManager.cancelAll(this);
        resetFlight();
        flightFailures = 0;
        index++;
        progress.reset();
        walk.reset();
    }

    private void failFlight(String why) {
        flightFailures++;
        resetFlight();
        RotationManager.cancelAll(this);
        repath("flight failed (" + why + ")");
    }

    // --- how long it took ------------------------------------------------------------------------

    /** Ticks the first plan was to take (-1 = no figure), the part on foot of the plan being walked, and when each began. */
    private double planTicks = -1;
    private double planRun;
    private int planAt;
    private int firstPlanAt = -1;
    private int replans;
    private int teleportClicks;
    private boolean paused;

    private void planned(PathResult r) {
        planRun = r.run();
        planAt = ticks;
        if (firstPlanAt < 0) {
            firstPlanAt = ticks;
            planTicks = r.ticks() > 0 ? r.ticks() : -1;
        }
        if (r.ticks() > 0) {
            io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", String.format(Locale.ROOT,
                    "plan: %.0f ticks, %d hops (%d ms search)", r.ticks(), r.hops(), r.millis()));
        }
    }

    /** Predicted and real time into the walk's record; a walk made as planned, on foot, adjusts {@link TravelPace}. */
    private void recordPace(State end) {
        if (end != State.ARRIVED || planTicks <= 0) {
            return;
        }
        attempt.count("predicted_ms", (int) Math.round(planTicks * 50));
        attempt.count("walked_ms", (ticks - firstPlanAt) * 50);
        attempt.count("hop_ticks_x10", (int) Math.round(TravelPace.hopTicks() * 10));
        attempt.count("run_allowance_x100", (int) Math.round(TravelPace.runAllowance() * 100));
        if (teleportClicks == 0 && repaths == 0 && replans == 0 && !paused && settings.dig == null) {
            TravelPace.run(ticks - planAt, planRun);
        }
    }

    /** Take the item, sneak for Etherwarp, aim at the landing, verify the aim, click, then wait for the server to move us. */
    private void tickHop(LocalPlayer p) {
        hopTicks++;
        if (hopTicks > 45) {
            endHop(false, "timed out");
            return;
        }
        if (clickedAt >= 0) {
            if (p.position().distanceTo(hopFrom) > 2.0) {
                index = Math.min(hop.index() + 1, path.size());
                lastProgressPos = p.position();
                stuck = 0;
                boolean warped = hop.kind() == TeleportPlanner.Kind.ETHERWARP;
                BlockPos land = hop.land();
                if (warped) {
                    WarpEye.ended(Transmission.Free.of(p.level()), hopClickFrom, hopClickYaw, hopClickPitch, item.etherRange(),
                            p.getBlockX(), (int) Math.floor(p.getY() + 0.01), p.getBlockZ());
                }
                endHop(true, "");
                if (warped && p.position().distanceTo(Vec3.atBottomCenterOf(land)) > WARP_OFF) {
                    replan("the Etherwarp ended somewhere else");
                }
            } else if (hopTicks - clickedAt > 12) {
                endHop(false, "no teleport after the click");
            }
            return;
        }
        if (InputManager.selectedHotbar() != item.slot()) {
            if (restoreSlot < 0) {
                restoreSlot = InputManager.selectedHotbar();
            }
            InputManager.selectHotbar(item.slot());
        }
        boolean ether = hop.kind() == TeleportPlanner.Kind.ETHERWARP;
        float speed = human == null ? 16f : human.aimSpeed() + 4f;
        RotationRequest aim;
        if (ether) {
            InputManager.hold(this, InputKey.SNEAK);
            Rotation to = Rotation.between(p.position().add(0, WarpEye.height(), 0), hop.aim());
            aim = RotationManager.request(this, RotationTarget.angles(to.yaw(), to.pitch()), RotationManager.PRIORITY_NORMAL, speed);
        } else {
            aim = RotationManager.lookAt(this, hop.aim(), RotationManager.PRIORITY_NORMAL, speed);
        }
        aim.easing(RotationRequest.Easing.SMOOTH);
        if (hopTicks < 4 || !aim.isOnTarget(ether ? 1.5f : 1.0f) || !serverHasRotation()) {
            return;
        }
        if (ether) {
            // The real (outline-shape) ray must end on the floor block, as the server's will.
            BlockHitResult hit = Raycast.block(p.position().add(0, WarpEye.height(), 0), Rotation.player(), item.etherRange());
            // What lies on that floor, a carpet, is as good: the player ends up on it.
            if (hit == null || !hit.getBlockPos().equals(hop.land().below()) && !hit.getBlockPos().equals(hop.land())) {
                if (hopTicks > 20) {
                    endHop(false, "landing not in sight");
                }
                return;
            }
        }
        InputManager.useItemInAir(this); // not rightClick: an NPC in the way would take it
        ANSWER.clicked(p.position(), 0, Clock.now());
        clickedAt = hopTicks;
        hopClickFrom = p.position();
        hopClickYaw = p.getYRot();
        hopClickPitch = p.getXRot();
        teleportClicks++;
        if (ether && attempt != null) {
            attempt.count("etherwarp");
        }
        if (!ether) {
            BONUS.click(ticks, stats(p).speed());
        }
    }

    /**
     * True when the camera has not turned since the rotation last sent to the server: Hypixel teleports along that
     * rotation, and the click goes out at the start of the next tick, before this tick's rotation is sent. A click
     * while still turning flew along the stale angle (10 degrees off, 2 blocks aside, over a drop).
     */
    private static boolean serverHasRotation() {
        var p = net.minecraft.client.Minecraft.getInstance().player;
        if (p == null) {
            return false;
        }
        var sent = (io.github.bogdanvelicu.kelpie.mixin.LocalPlayerAccessor) p;
        return Math.abs(net.minecraft.util.Mth.wrapDegrees(p.getYRot() - sent.kelpie$yRotLast())) < 0.5f
                && Math.abs(p.getXRot() - sent.kelpie$xRotLast()) < 0.5f;
    }

    /** An Etherwarp that ends further than this (blocks) from its landing went somewhere else. */
    private static final double WARP_OFF = 2.5;
    private Vec3 hopClickFrom;
    private float hopClickYaw;
    private float hopClickPitch;

    private void endHop(boolean ok, String why) {
        boolean planned = hop != null && hop.kind() == TeleportPlanner.Kind.ETHERWARP;
        warpWaited = 0;
        InputManager.release(this, InputKey.SNEAK);
        RotationManager.cancelAll(this);
        walk.reset();
        if (ok) {
            hopCooldown = 2;
            hopFailures = 0;
        } else if (planned) {
            hop = null;
            warpFailed(why);
            return;
        } else {
            hopCooldown = 60;
            hopFailures++;
            io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", "teleport skipped: " + why);
        }
        hop = null;
    }

    /** The walking decisions (keys, heading, jumps), shared with the movement simulator's tests. */
    private final WalkSteer walk = new WalkSteer();
    /** Progress along the path: catches shuffling back and forth, which the anchor check below counts as moving. */
    private final WalkSteer.Progress progress = new WalkSteer.Progress();
    private HumanLook human;
    private boolean humanize = true;

    /**
     * Camera while walking. Humanised (default): a lazy, slightly noisy aim at a point ahead on the ground (see
     * {@link HumanLook}); exact: faces the walking direction.
     */
    private void look(LocalPlayer p, PathNode target, float desiredYaw, boolean precise) {
        if (!humanize) {
            RotationManager.request(this, RotationTarget.yaw(desiredYaw), RotationManager.PRIORITY_PATH, rotationSpeed)
                    .easing(RotationRequest.Easing.TRACK);
            return;
        }
        if (human == null) {
            human = new HumanLook(seed);
        }
        // Players look about level where they go, a little up before a climb and a little down before a drop.
        float pitch = switch (target.move()) {
            case ASCEND, GAP_JUMP -> -6f;
            case DESCEND -> 16f;
            default -> 5f;
        };
        float yaw = desiredYaw;
        Vec3 seen = watch == null || precise ? null : watch.get();
        if (seen != null && seen.distanceTo(p.getEyePosition()) < WATCH_FROM) {
            Rotation r = Rotation.between(p.getEyePosition(), seen);
            if (Math.abs(Rotation.wrap(r.yaw() - desiredYaw)) < WATCH_MAX_OFF) {
                yaw = r.yaw();
                pitch = r.pitch();
            }
        }
        float[] a = human.update(yaw, pitch, precise);
        float off = (float) Math.hypot(Rotation.wrap(a[0] - p.getYRot()), a[1] - p.getXRot());
        RotationManager.request(this, RotationTarget.angles(a[0], a[1]), RotationManager.PRIORITY_PATH,
                precise ? rotationSpeed : human.turnSpeed(off)).easing(RotationRequest.Easing.SMOOTH);
    }

    /** From this close (blocks) the camera is on what the walk is about, unless that is this far off the way (degrees). */
    private static final double WATCH_FROM = 12;
    private static final float WATCH_MAX_OFF = 40f;
    private java.util.function.Supplier<Vec3> watch;

    /** Where to look for the last stretch of the walk (the mob it goes to); null from it: along the way as usual. */
    public PathExecutor watch(java.util.function.Supplier<Vec3> point) {
        this.watch = point;
        return this;
    }

    /** Distance along the path (blocks) within which the camera already turns to an upcoming teleport's aim. */
    static final double FLIGHT_TURN_AHEAD = 5.0;

    /** Further than this from the launch spot (blocks), the camera only turns early toward an aim this close to the way. */
    static final double FLIGHT_TURN_ON_SPOT = 1.2;
    /** How far (degrees) the early turn may take the camera from the walking direction. */
    static final float FLIGHT_TURN_MAX_OFF = 70f;

    /**
     * Whether to turn the camera to a teleport's aim ({@code flightYaw}) already, {@code toLaunch} blocks before its
     * launch spot while walking toward {@code headingYaw}: only when that aim is roughly the way it walks. An aim off
     * to the side or behind would have it walk to the spot looking backwards (BACK held, no sprint: every report
     * with the walker's camera on "angles" and S held); then it faces the way and turns at the spot.
     */
    static boolean turnEarly(float flightYaw, float headingYaw, double toLaunch) {
        return toLaunch <= FLIGHT_TURN_ON_SPOT || Math.abs(Rotation.wrap(flightYaw - headingYaw)) <= FLIGHT_TURN_MAX_OFF;
    }

    private double flightAlong;

    /**
     * The next flight whose launch spot is within {@link #FLIGHT_TURN_AHEAD} blocks of walking, or null; its distance
     * along the path is left in {@link #flightAlong}.
     */
    private PathNode flightAhead(Vec3 pos) {
        int from = WalkSteer.ahead(pos, path, index);
        double along = Math.hypot(path.get(from).center().x - pos.x, path.get(from).center().z - pos.z);
        for (int j = from + 1; j < path.size() && along <= FLIGHT_TURN_AHEAD; j++) {
            PathNode n = path.get(j);
            if (n.teleport()) {
                flightAlong = along;
                return n;
            }
            PathNode a = path.get(j - 1);
            along += Math.hypot(n.x() - a.x(), n.z() - a.z());
        }
        return null;
    }

    /** The player's speed as the server set it, without the sprint bonus, Jump Boost level (0 = none) and step height. */
    public static MoveSim.Stats stats(LocalPlayer p) {
        double speed = p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        if (p.isSprinting()) {
            speed /= 1.3; // the sprint modifier multiplies the total
        }
        var jump = p.getEffect(net.minecraft.world.effect.MobEffects.JUMP_BOOST);
        return new MoveSim.Stats(speed, jump == null || !AreaRules.jumpBoostWorks() ? 0 : jump.getAmplifier() + 1, p.maxUpStep());
    }

    private static WalkSteer.Body body(LocalPlayer p) {
        return new WalkSteer.Body(p.position(), p.getDeltaMovement(), p.getYRot(), p.onGround(), p.isInWater(),
                p.horizontalCollision);
    }

    private void steer(LocalPlayer p, PathNode prev, PathNode target, List<PathNode> way) {
        // Read every tick: gear, potions and the place all change the speed.
        WalkSteer.Step step = walk.stats(stats(p)).steer(body(p), p.level(), way, index, sprint);
        PathNode flight = faceMovement ? flightAhead(p.position()) : null;
        if (flight != null && !turnEarly(flight.yaw(), step.headingYaw(), flightAlong)) {
            flight = null;
        }
        if (flight != null) {
            // A teleport is a few steps away: turn toward where it will be aimed now and walk onto the launch spot
            // with the keys, instead of facing the walking direction and turning back at the spot.
            float off = (float) Math.hypot(Rotation.wrap(flight.yaw() - p.getYRot()), flight.pitch() - p.getXRot());
            RotationManager.request(this, RotationTarget.angles(flight.yaw(), flight.pitch()), RotationManager.PRIORITY_PATH,
                    human == null ? rotationSpeed : human.turnSpeed(off)).easing(RotationRequest.Easing.SMOOTH);
        } else if (faceMovement && step.distance() > 0.2) {
            look(p, target, step.cameraYaw(), step.precise());
        }
        InputManager.set(this, InputKey.FORWARD, step.forward());
        InputManager.set(this, InputKey.BACK, step.back());
        trouble(checks.tick(faceMovement && step.back() && p.onGround(), path.get(index).pos().asLong()),
                "at node " + index + " of " + path.size());
        InputManager.set(this, InputKey.LEFT, step.left());
        InputManager.set(this, InputKey.RIGHT, step.right());
        InputManager.set(this, InputKey.SPRINT, step.sprint());
        InputManager.set(this, InputKey.SNEAK, step.sneak());
        switch (step.jump()) {
            case PRESS -> InputManager.hold(this, InputKey.JUMP, 2);
            case LET_GO_ON_GROUND -> {
                // keep any jump that is still in progress; only drop an indefinite swim hold
                if (InputManager.isHeldBy(this, InputKey.JUMP) && p.onGround()) {
                    InputManager.release(this, InputKey.JUMP);
                }
            }
            case KEEP -> {
            }
        }
    }

    /** Ticks about the last node after which standing right beside it will do. */
    private static final int END_PATIENCE = 8;
    /** A walk that may end this far from the middle of its last node is not about that very block. */
    private static final double ROUGHLY = 0.5;
    private int endTicks;

    private boolean nearEnd(LocalPlayer p) {
        Vec3 end = path.getLast().center();
        return Math.hypot(end.x - p.getX(), end.z - p.getZ()) < 1 && Math.abs(p.getY() - path.getLast().y()) <= 1.25;
    }

    /** Standing next to the last node or on its rim, for a walk that does not need the exact spot. */
    private boolean closeEnough(LocalPlayer p) {
        return arriveTolerance >= ROUGHLY && p.onGround() && nearEnd(p);
    }

    private boolean arrived(LocalPlayer p) {
        return arrived(p, arriveTolerance);
    }

    private boolean arrived(LocalPlayer p, double tolerance) {
        BlockPos feet = Pathfinder.playerStart();
        if (feet == null || !goal.isEnd(feet.getX(), feet.getY(), feet.getZ())) {
            return false;
        }
        // Airborne, the start block is the floor the fall ends on, which may be the goal while the player sails past
        // it ("arrived" stepping off a ledge four blocks above the stand spot).
        if (!p.onGround() && !p.isInWater() && !p.onClimbable() && p.getDeltaMovement().y < -0.1) {
            return false;
        }
        if (path.isEmpty()) {
            return p.onGround() || p.isInWater() || p.onClimbable(); // teleported here: landed, not just above it
        }
        PathNode last = path.get(path.size() - 1);
        Vec3 pos = p.position();
        double dx = last.x() + 0.5 - pos.x;
        double dz = last.z() + 0.5 - pos.z;
        // Accept either "close to the planned end" or "standing in any goal block" (goals with a radius).
        return dx * dx + dz * dz <= tolerance * tolerance || !goal.isEnd(last.x(), last.y(), last.z());
    }

    private static double distanceToSegmentXZ(Vec3 p, Vec3 a, Vec3 b) {
        double abx = b.x - a.x;
        double abz = b.z - a.z;
        double len2 = abx * abx + abz * abz;
        double t = len2 < 1e-9 ? 0 : Math.clamp(((p.x - a.x) * abx + (p.z - a.z) * abz) / len2, 0.0, 1.0);
        double cx = a.x + abx * t - p.x;
        double cz = a.z + abz * t - p.z;
        return Math.sqrt(cx * cx + cz * cz);
    }

    private void draw() {
        List<Vec3> pts = new ArrayList<>(path.size() - index + 2);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            pts.add(mc.player.position().add(0, 0.1, 0));
        }
        for (int i = index; i < path.size(); i++) {
            List<PathNode.Hop> via = path.get(i).via();
            for (int k = i == flightIndex ? flightMade : 0; k < via.size(); k++) {
                pts.add(new Vec3(via.get(k).x() + 0.5, via.get(k).y() + 0.1, via.get(k).z() + 0.5));
            }
            pts.add(path.get(i).center().add(0, 0.1, 0));
        }
        Render3D.polyline(io.github.bogdanvelicu.kelpie.util.render.SmoothLine.of(pts), pathColor, true);
        PathNode end = path.get(path.size() - 1);
        Render3D.blockBox(end.pos(), 0xFF55FF55, 0x3055FF55, true);
    }

    private void publish() {
        BlockPos hint = goal.hint();
        String timing = String.format(Locale.ROOT, "%d ms search, %d explored, %d re-paths, %ds",
                totalSearchMs, result == null ? 0 : result.explored(), repaths,
                (Clock.now() - walkStartMs) / 1000);
        debugSnapshot = new DebugSnapshot(
                state == State.WALKING ? "Walking " + index + "/" + (path.size() - 1) : state.name().toLowerCase(Locale.ROOT),
                hint == null ? 0 : hint.getX(), hint == null ? 0 : hint.getY(), hint == null ? 0 : hint.getZ(),
                path.size(), result == null ? 0 : result.explored(), timing);
    }

    private void releaseMovement() {
        for (InputKey k : new InputKey[] {InputKey.FORWARD, InputKey.BACK, InputKey.LEFT, InputKey.RIGHT,
                InputKey.SPRINT, InputKey.JUMP}) {
            InputManager.release(this, k);
        }
    }

    private void finish(State end, String reason) {
        if (isDone()) {
            return;
        }
        state = end;
        failure = reason == null ? "" : reason;
        endAttempt(end, failure);
        if (search != null) {
            search.cancel(false);
            search = null;
        }
        if (mend != null) {
            mend.cancel(false);
            mend = null;
        }
        dropClick();
        InputManager.releaseAll(this);
        RotationManager.cancelAll(this);
        if (restoreSlot >= 0) {
            InputManager.selectHotbar(restoreSlot);
            restoreSlot = -1;
        }
        ACTIVE.remove(this);
        if (ACTIVE.isEmpty()) {
            debugSnapshot = null;
        }
        io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", end + (failure.isEmpty() ? "" : ": " + failure));
        if (end == State.ARRIVED) {
            if (onArrive != null) {
                onArrive.run();
            }
        } else if (onFail != null) {
            onFail.accept(failure);
        }
    }
}
