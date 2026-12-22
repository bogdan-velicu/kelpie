package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.util.hypixel.AreaRules;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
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
import net.minecraft.world.level.Level;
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
    private final PathSettings settings;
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
    private double arriveTolerance = 0.5;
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
        BlockPos start = Pathfinder.playerStart();
        if (state != State.WALKING || direct != Direct.OFF || start == null) {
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
        retargetSearch = Pathfinder.findAsync(start, newGoal, settings);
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
    private int landingLooks;

    private static int jumpBoost() {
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
        }
        if (settings.useJumpBoost) {
            settings.applyJumpBoost(jumpBoost());
        }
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
        mend = Pathfinder.findAsync(Pathfinder.playerStart(), Goal.oneOf(on), s);
    }

    private void startSearch() {
        if (mend != null) {
            mend.cancel(false);
            mend = null;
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
        if (startDirect(start)) {
            return;
        }
        if (teleports() && settings.airTravel && !settings.direct && flightFailures < MAX_FLIGHT_FAILURES) {
            item = TeleportItem.find();
            itemCheckedAt = ticks;
            // Plan with flights whenever a few hops are affordable; when mana runs out mid-route the walker re-plans on
            // foot from there, and takes flights again once mana has come back (see manaBack()).
            if (item != null && item.hasInstant() && ticks >= manaWaitUntil
                    && ManaTracker.canAfford(MIN_FLIGHT_HOPS * item.instantMana(), settings.manaReserve)) {
                settings.flight(item.instantRange(), item.instantMana());
            } else {
                settings.flight(0, 0);
            }
        } else {
            settings.flight(0, 0);
        }
        // Islands with a navigation graph plan long routes on it; elsewhere (or off the graph) the block search runs.
        NavGraph graph = settings.useNavGraph ? NavPlanner.forArea(io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil.area()) : null;
        CompletableFuture<PathResult> viaGraph = graph == null ? null : NavPlanner.planAsync(graph, start, goal, settings);
        search = viaGraph != null ? viaGraph : Pathfinder.findAsync(start, goal, settings);
    }

    /** A planned re-plan (mana ran out or came back): not a failure, so it does not count toward maxRepaths. */
    private void replan(String why) {
        io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", "re-plan: " + why);
        if (attempt != null) {
            attempt.count("replan");
        }
        InputManager.dropItemUses(this);
        startSearch();
    }

    private void repath(String why) {
        if (direct == Direct.WALK) {
            // A walk along the line went wrong: click from where the player is, or end direct travel from there.
            releaseMovement();
            direct = Direct.CLICK;
            return;
        }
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
        InputManager.dropItemUses(this); // a teleport queued for the old route must not fly off the new one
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
        } else if (direct != Direct.OFF) {
            io.github.bogdanvelicu.kelpie.util.client.ActionRecorder.changed("path", "step", "DIRECT " + direct
                    + (line == null ? "" : " " + lineAt + "/" + line.size()));
        } else {
            io.github.bogdanvelicu.kelpie.util.client.ActionRecorder.changed("path", "step", state);
        }
        if (p == null || mc.level == null) {
            finish(State.CANCELLED, "no world");
            return;
        }
        ticks++;
        if (hopCooldown > 0) {
            hopCooldown--;
        }
        if (landThenPlan) {
            if (p.onGround() || p.isInWater()) {
                landThenPlan = false;
                startSearch();
            }
            publish();
            return;
        }
        if (direct == Direct.LINE) {
            tickLine(p);
            publish();
            return;
        }
        if (direct == Direct.CLICK) {
            tickDirect(mc, p);
            publish();
            return;
        }
        if (state == State.SEARCHING) {
            if (searchDelay > 0) {
                searchDelay--;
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
            if (direct == Direct.WALK && (r == null || !r.usable())) {
                endDirect("no walk along the line (" + (r == null ? "no result" : r.reason()) + ")", true);
                return;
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
                noGround = true;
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
            if (r != null && r.usable()) {
                path = r.nodes();
                checks.newPath();
                ReportSnapshot.recordPath(path, goal);
                progress.reset();
                index = WalkSteer.advance(body(p), path, 1);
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
        if (direct == Direct.WALK && (index >= path.size() || (ticks & 3) == 0 && p.onGround() && clickAvailable(p))) {
            // Walked along the line far enough (or a click gets on from here): back to clicking.
            releaseMovement();
            direct = Direct.CLICK;
            return;
        }
        if (directBack(p)) {
            return;
        }
        if (index >= path.size()) {
            if (result != null && result.status() == PathResult.Status.PARTIAL) {
                noGround = true;
                repath("end of partial path");
            } else if (arrived(p, 1.0)) {
                finish(State.ARRIVED, "");
            } else {
                repath("path ended short of the goal");
            }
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
            resetFlight(); // the index moved on (e.g. landed exactly on a later node)
        }
        if (manaBack() && (p.onGround() || p.isInWater())) {
            replan("mana is back, taking flights again");
            return;
        }
        if (glide(mc, p)) {
            publish();
            if (renderPath) {
                draw();
            }
            return;
        }
        if (path.get(index).move() == PathNode.Move.FLIGHT) {
            tickFlight(p);
            publish();
            if (renderPath) {
                draw();
            }
            return;
        }
        if (hop != null || startHop(mc, p)) {
            tickHop(p);
            publish();
            if (renderPath) {
                draw();
            }
            return;
        }

        PathNode target = path.get(index);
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

    // --- steered teleports (Glide) ----------------------------------------------------------------

    /** Ticks between clicks while gliding (players: 3 most of the time). */
    static final int GLIDE_CLICK_GAP = 3;
    /** Camera speed while gliding: between clicks the aim moves a degree or two, a new direction a little faster. */
    static final float GLIDE_TURN = 7f;
    /**
     * Camera speed for a big turn (over {@link #FLICK_ANGLE}) in the air: at {@link #GLIDE_TURN} a line doubling back
     * over a wall takes as long as falling back down; a player flicks.
     */
    static final float FLICK_TURN = 24f;
    static final float FLICK_ANGLE = 45f;
    /** Downward speed (blocks a tick) past which the camera turns at {@link #FLICK_TURN} whatever the angle. */
    static final double FALLING_SPEED = 0.25;
    private List<PathNode> glidePath;
    private Glide.Route glideRoute;
    private double[] glideArc;
    /** Where on {@link #glideRoute} the player is (only moves forward). */
    private int glideAt;
    private boolean gliding;
    private Vec3 glideClickPos;
    private int glideClickTick = -100;
    private int glideFailures;
    private int glideAimTicks;
    private int glideOffUntil;
    private int glideClicks;

    /**
     * Steered teleport travel (see {@link Glide}): while flights are planned and mana allows, click every
     * {@value #GLIDE_CLICK_GAP} ticks toward the farthest point of the route a click reaches from where the player
     * really is, in the air or on the ground. True while it drives this tick; false hands back to walking (and to the
     * planned flights, which stay as the fallback).
     */
    private boolean glide(Minecraft mc, LocalPlayer p) {
        if (clickOutcome(p)) {
            return endGlide("three clicks in a row did not move us");
        }
        if (!teleports() || !settings.airTravel || settings.direct || flightFailures >= MAX_FLIGHT_FAILURES || flightIndex >= 0 || hop != null
                || io.github.bogdanvelicu.kelpie.util.input.ScreenPolicy.paused() || ticks < glideOffUntil) {
            return endGlide(!teleports() ? "teleport off" : !settings.airTravel || settings.direct ? "ground route only" : flightFailures >= MAX_FLIGHT_FAILURES ? "too many failed flights"
                    : flightIndex >= 0 ? "a planned flight took over" : hop != null ? "a teleport shortcut took over"
                    : io.github.bogdanvelicu.kelpie.util.input.ScreenPolicy.paused() ? "a screen is open" : "paused after refused clicks");
        }
        if (item == null && ticks - itemCheckedAt > 40) {
            item = TeleportItem.find();
            itemCheckedAt = ticks;
        }
        if (item == null || !item.hasInstant()) {
            return endGlide("no teleport item");
        }
        // Any route will do, walked or flown: on a walking route (mana ran low earlier) a click is still taken
        // whenever one is affordable, since one covers in a few ticks what takes over a second to walk.
        int range = settings.flightRange > 0 ? settings.flightRange : item.instantRange();
        if (glidePath != path) {
            glidePath = path;
            glideRoute = Glide.densify(path);
            glideArc = Glide.arc(glideRoute.nodes());
            glideAt = 0;
        }
        List<PathNode> route = glideRoute.nodes();
        while (glideAt < route.size() - 1 && glideRoute.orig()[glideAt] < index - 1) {
            glideAt++; // the walker moved on
        }
        Vec3 pos = p.position();
        if (glideClickPos != null) {
            return true; // a click is on its way (see clickOutcome)
        }
        int at = Math.max(glideAt, Glide.nearest(route, glideAt, pos.x, pos.y, pos.z));
        if (glideArc[glideArc.length - 1] - glideArc[at] < 6) {
            return endGlide("the last few blocks are walked");
        }
        Transmission.Free free = Transmission.Free.of(p.level());
        java.util.function.BiPredicate<Float, Float> allowed = (yw, pt) -> !refused(pos, yw, pt);
        Glide.Choice c = Glide.choose(free, route, glideArc, at, pos.x, pos.y, pos.z, p.getYRot(), p.getXRot(), range,
                allowed);
        if (c == null && glideClickPos == null && p.onGround() && ticks - glideJumpTick > 20
                && Glide.choose(free, route, glideArc, at, pos.x, pos.y + JUMP_CLICK_HEIGHT, pos.z, p.getYRot(),
                p.getXRot(), range, allowed) != null) {
            // Something in front blocks every click from the ground, but not from a jump: jump, and the clicks are
            // picked again from the air.
            glideJumpTick = ticks;
            InputManager.click(this, InputKey.JUMP);
            io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", "glide: jumping over what blocks the click");
            return true;
        }
        if (c == null) {
            return endGlide("no click from here lands on the route");
        }
        if (!ManaTracker.canAfford(item.instantMana(), settings.manaReserve) || ManaTracker.recentlyEmpty(3_000)) {
            return endGlide("mana low");
        }
        if (!gliding) {
            gliding = true;
            glideAimTicks = 0;
            releaseMovement();
            io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", String.format(Locale.ROOT,
                    "glide: from %.1f %.1f %.1f toward node %d (%.0f blocks along)", pos.x, pos.y, pos.z, c.node(), c.gain()));
        }
        if (InputManager.selectedHotbar() != item.slot()) {
            if (restoreSlot < 0) {
                restoreSlot = InputManager.selectedHotbar();
            }
            InputManager.selectHotbar(item.slot());
        }
        RotationRequest aim = RotationManager.request(this, RotationTarget.angles(c.yaw(), c.pitch()),
                RotationManager.PRIORITY_NORMAL, GLIDE_TURN).easing(RotationRequest.Easing.SMOOTH);
        if (glideClickPos == null && ticks - glideClickTick >= GLIDE_CLICK_GAP) {
            if (aim.isOnTarget(1.5f) && serverHasRotation()) {
                InputManager.useItemInAir(this); // not rightClick: an NPC in the way would take it
                glideClickTick = ticks;
                glideClickPos = pos;
                glideClickYaw = p.getYRot();
                glideClickPitch = p.getXRot();
                glideClicks++;
                glideAimTicks = 0;
            } else if (++glideAimTicks > 30) {
                // The camera never gets there (another module holds it?): walk for a while.
                glideOffUntil = ticks + 100;
                return endGlide("the camera never got to the aim");
            }
        }
        return true;
    }

    /** Feet height gained by a jump that a click is tried from when none works from the ground. */
    static final double JUMP_CLICK_HEIGHT = 1.2;
    /** A refused click is not tried again from the same block within this many degrees, for this many ticks. */
    static final float REFUSED_DEGREES = 10f;
    static final int REFUSED_TICKS = 1200;
    private int glideJumpTick = -1000;
    private float glideClickYaw;
    private float glideClickPitch;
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
                "glide: a click did not move us (from %.2f %.2f %.2f, yaw %.1f pitch %.1f); within 4 blocks:%s",
                from.x, from.y, from.z, yaw, pitch, seen.length() == 0 ? " only air" : seen));
    }

    /** Whether a click from {@code pos} at (yaw, pitch) was refused lately. */
    private boolean refused(Vec3 pos, float yaw, float pitch) {
        int bx = (int) Math.floor(pos.x);
        int by = (int) Math.floor(pos.y + 0.5);
        int bz = (int) Math.floor(pos.z);
        for (float[] r : refusedClicks) {
            if (r[0] == bx && r[1] == by && r[2] == bz && ticks - r[5] <= REFUSED_TICKS
                    && Math.abs(Glide.wrap(yaw - r[3])) < REFUSED_DEGREES && Math.abs(pitch - r[4]) < REFUSED_DEGREES) {
                return true;
            }
        }
        return false;
    }

    /**
     * Settles a click on its way, whether or not gliding goes on: once the server moves us, the route (and the
     * walker's place on the path) carries on from where we landed; a click that moves nothing in 10 ticks is
     * remembered as refused. Handled before anything else so a glide that stops meanwhile never loses a landing, which
     * would leave the walker heading back to a node already flown past. True after a third refusal in a row.
     */
    private boolean clickOutcome(LocalPlayer p) {
        if (glideClickPos == null) {
            return false;
        }
        Vec3 pos = p.position();
        if (pos.distanceTo(glideClickPos) > 0.9) {
            glideClickPos = null;
            glideFailures = 0;
            if (glidePath == path && glideRoute != null) {
                List<PathNode> route = glideRoute.nodes();
                glideAt = Math.max(glideAt, Glide.nearest(route, glideAt, pos.x, pos.y, pos.z));
                index = Math.max(index, Math.min(path.size() - 1, glideRoute.orig()[glideAt]));
            }
            lastProgressPos = pos;
            stuck = 0;
        } else if (ticks - glideClickTick > 10) {
            refuse(p, glideClickPos, glideClickYaw, glideClickPitch);
            glideClickPos = null;
            if (++glideFailures >= 3) {
                glideFailures = 0;
                glideOffUntil = ticks + 200;
                return true;
            }
        }
        return false;
    }

    /** Stops gliding (if it was), noting why; always false, for {@code return endGlide(why)}. */
    private boolean endGlide(String why) {
        if (gliding) {
            gliding = false;
            RotationManager.cancelAll(this);
            io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", "glide: walking on (" + glideClicks + " clicks so far): " + why);
        }
        return false;
    }

    // --- direct teleport travel (Approach) --------------------------------------------------------

    /** Direct travel: off, waiting for the line, clicking along it, or walking a stretch of it no click gets on. */
    private enum Direct { OFF, LINE, CLICK, WALK }

    private Direct direct = Direct.OFF;
    private CompletableFuture<List<int[]>> lineSearch;
    private List<int[]> line;
    private double[] lineArc;
    private int lineAt;
    /** Lines searched this walk; at {@link #MAX_LINES} the rest is walked. */
    private int lines;
    static final int MAX_LINES = 4;
    /** This many blocks of line left are walked (the ground planner's short search). */
    static final double DIRECT_CLOSE = 8;
    /** A trip shorter than this (straight, blocks) is walked. */
    static final double DIRECT_MIN_TRIP = 16;
    /** Walks along the line per line: a line that keeps needing them is given up for a new one. */
    static final int MAX_LINE_WALKS = 6;
    private int lineWalks;
    /** The least line left after any click on this line, and clicks since it last went down by {@link #CLICK_GAIN}. */
    private double bestLeft;
    private int clicksSinceGain;
    /** The click being aimed at (kept while it still works from where the player is). */
    private Approach.Choice directAim;
    /** A click where the camera already looks is taken when it gains this share of the aimed click's gain. */
    static final double NOW_GAIN = 0.6;
    /** Clicks in a row without getting {@link #CLICK_GAIN} blocks further along the line before it is walked. */
    static final int MAX_CLICKS_WITHOUT_GAIN = 6;
    static final double CLICK_GAIN = 2;
    private Vec3 directClickPos;
    private int directClickTick = -100;
    private float directClickYaw;
    private float directClickPitch;
    private int directFailures;
    private int directAimTicks;
    private int directJumpTick = -100;
    private int directClicks;
    /** Tick before which direct travel is not started again (after it ended for want of mana, or found nothing). */
    private int directRetryAt;
    /** Plan as soon as the player is on the ground (direct travel ended in the air). */
    private boolean landThenPlan;
    /** The last search on foot found no way: clicking is tried however short the trip is. */
    private boolean noGround;
    /** This line was started for want of a way on foot, so it is clicked to its very end. */
    private boolean lineOnly;

    /**
     * Starts direct travel (see {@link Approach}) when it is on, the trip is long enough, a teleport item is on the
     * hotbar and mana pays for a couple of clicks: snapshots the box around the trip and searches the line off the
     * client thread. True when the search started.
     */
    private boolean startDirect(BlockPos start) {
        boolean only = noGround;
        noGround = false;
        if (!settings.direct || !teleports() || lines >= MAX_LINES || !only && ticks < directRetryAt) {
            return false;
        }
        BlockPos to = goal.hint();
        if (to == null || Math.sqrt(start.distSqr(to)) < (only ? 2 : DIRECT_MIN_TRIP)) {
            return false;
        }
        item = TeleportItem.find();
        itemCheckedAt = ticks;
        if (item == null || !item.hasInstant() || !ManaTracker.canAfford(2 * item.instantMana(), settings.manaReserve)) {
            return false;
        }
        net.minecraft.client.multiplayer.ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return false;
        }
        int[] from = {start.getX(), start.getY(), start.getZ()};
        int[] end = {to.getX(), to.getY(), to.getZ()};
        int[] box = Approach.box(from, end);
        BlockSnapshot snap = BlockSnapshot.capture(level, box[0] - 3, box[1] - 3, box[2] - 3, box[3] + 3, box[4] + 3,
                box[5] + 3);
        CompletableFuture<List<int[]>> f = new CompletableFuture<>();
        long t0 = System.nanoTime();
        Pathfinder.runAsync(() -> {
            try {
                List<int[]> l = f.isDone() ? null : Approach.route(snap::get, from, end, f::isCancelled);
                io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", String.format(Locale.ROOT,
                        "direct: line %s (%d explored, %d ms)", l == null ? "not found" : String.format(Locale.ROOT,
                                "%.0f blocks to %d,%d,%d", Approach.arc(l)[l.size() - 1], l.getLast()[0], l.getLast()[1],
                                l.getLast()[2]), Approach.lastExplored, (System.nanoTime() - t0) / 1_000_000));
                f.complete(l);
            } catch (Throwable t) {
                io.github.bogdanvelicu.kelpie.Kelpie.LOGGER.error("Direct travel line search failed", t);
                f.complete(null);
            }
        });
        lineSearch = f;
        lineOnly = only;
        lines++;
        direct = Direct.LINE;
        state = State.SEARCHING;
        return true;
    }

    /** The ground route searched when the open-air line stops short ({@link #tickLine}). */
    private CompletableFuture<PathResult> groundLine;

    /**
     * A ground route as a line for clicking: its nodes a block up where there is headroom (clicks land in the air
     * anyway), string-pulled through open air ({@link Approach#smooth}).
     */
    static List<int[]> straightened(Level level, List<PathNode> nodes) {
        return straightened((Approach.Blocks) (x, y, z) -> level.getBlockState(new BlockPos(x, y, z)), nodes);
    }

    static List<int[]> straightened(Approach.Blocks w, List<PathNode> nodes) {
        if (nodes.size() < 2) {
            return null;
        }
        List<int[]> pts = new ArrayList<>();
        for (PathNode n : nodes) {
            boolean up = (BlockClass.of(w.at(n.x(), n.y() + 2, n.z())) & BlockClass.PASSABLE) != 0;
            pts.add(new int[] {n.x(), up ? n.y() + 1 : n.y(), n.z()});
        }
        return Approach.smooth(w, pts, pts.getFirst(), pts.getLast());
    }

    private void tickLine(LocalPlayer p) {
        if (lineSearch != null && !lineSearch.isDone() || groundLine != null && !groundLine.isDone()) {
            return;
        }
        List<int[]> l;
        if (groundLine != null) {
            PathResult r = groundLine.getNow(null);
            groundLine = null;
            l = r != null && r.usable() ? straightened(p.level(), r.nodes()) : null;
            io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", "direct: ground route " + (l == null
                    ? "not found either (" + (r == null ? "no result" : r.reason()) + ")"
                    : String.format(Locale.ROOT, "straightened to a %.0f-block line", Approach.arc(l)[l.size() - 1])));
        } else {
            l = lineSearch == null ? null : lineSearch.getNow(null);
            lineSearch = null;
            BlockPos to = goal.hint();
            int[] e = l == null ? null : l.getLast();
            if (to != null && (e == null || Math.sqrt(to.distSqr(new BlockPos(e[0], e[1], e[2]))) > DIRECT_CLOSE)) {
                // The open-air line stops short (a dead end near the destination, or past the time it may take): the
                // ground route, straightened through open air, is the line instead. The ground planner knows the tunnels.
                io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", "direct: the open-air line stops short"
                        + (e == null ? "" : " at " + e[0] + "," + e[1] + "," + e[2]) + "; straightening the ground route");
                groundLine = Pathfinder.findAsync(Pathfinder.playerStart(), goal, settings.copy().teleport(false));
                return;
            }
        }
        if (l == null || l.size() < 3) {
            direct = Direct.OFF;
            directRetryAt = ticks + 200;
            startSearch(); // on foot
            return;
        }
        line = l;
        lineArc = Approach.arc(l);
        lineAt = 0;
        lineWalks = 0;
        bestLeft = Double.MAX_VALUE;
        clicksSinceGain = 0;
        directAim = null;
        path = List.of();
        index = 0;
        direct = Direct.CLICK;
        state = State.WALKING;
        lastProgressPos = p.position();
        stuck = 0;
    }

    /**
     * One tick of clicking along the line: settles the click on its way, then picks the next one from where the player
     * really is ({@link Approach#choose}), aims, and clicks once the server has the aim. With nothing to click: waits
     * out a fall, jumps when a click works from a jump, walks to where the line has a floor ({@link Approach#walkTarget}),
     * or ends direct travel.
     */
    private void tickDirect(Minecraft mc, LocalPlayer p) {
        if (arrived(p)) {
            finish(State.ARRIVED, "");
            return;
        }
        if (directClickPos != null) {
            if (p.position().distanceTo(directClickPos) > 0.9) {
                directClickPos = null;
                directFailures = 0;
                lastProgressPos = p.position();
                stuck = 0;
            } else if (ticks - directClickTick > 10) {
                refuse(p, directClickPos, directClickYaw, directClickPitch);
                directClickPos = null;
                if (++directFailures >= 3) {
                    endDirect("three clicks in a row did not move us", false);
                    return;
                }
            } else {
                return; // a click is on its way
            }
        }
        if (io.github.bogdanvelicu.kelpie.util.input.ScreenPolicy.paused()) {
            return;
        }
        if (item == null || ticks - itemCheckedAt > 40) {
            item = TeleportItem.find();
            itemCheckedAt = ticks;
        }
        if (item == null || !item.hasInstant()) {
            endDirect("no teleport item", false);
            return;
        }
        Vec3 pos = p.position();
        lineAt = Approach.nearest(line, lineAt, pos.x, pos.y, pos.z);
        drawLine(p);
        Transmission.Free free = Transmission.Free.of(p.level());
        // Close to the end the rest is walked, but only where walking gets there: under a ledge, or in the air with
        // the floor far below it (a 10-block fall and no way back up), one more click goes onto it.
        BlockPos to = goal.hint();
        int[] end = to == null ? line.getLast() : new int[] {to.getX(), to.getY(), to.getZ()};
        boolean close = lineArc[lineArc.length - 1] - lineArc[lineAt] <= DIRECT_CLOSE;
        boolean onLedge = lineOnly || end[1] - Approach.groundBelow(free, p.getBlockX(), p.getBlockY(), p.getBlockZ())
                > settings.maxJump;
        if (close && !onLedge) {
            endDirect("the last few blocks are walked", false);
            return;
        }
        if (!ManaTracker.canAfford(item.instantMana(), settings.manaReserve) || ManaTracker.recentlyEmpty(3_000)) {
            directRetryAt = ticks + MANA_WAIT_TICKS;
            endDirect("mana low", false);
            return;
        }
        int range = item.instantRange();
        java.util.function.BiPredicate<Float, Float> allowed = (yw, pt) -> !refused(pos, yw, pt);
        // Near enough for the ledge itself: the clicks onto it, or while none is found the ones along the line.
        if (!onLedge || pos.distanceTo(new Vec3(end[0] + 0.5, end[1], end[2] + 0.5)) > 2 * range || !close
                && Approach.finish(free, end, pos.x, pos.y, pos.z, p.getYRot(), p.getXRot(), range, allowed) == null) {
            end = null;
        }
        // Keep the click being aimed at while it still works from here: choosing afresh every tick favours whatever
        // the turning camera is nearest, so the aim chases itself and, falling, never settles
        // (no click on a 29-block fall).
        // In the air the aim is judged from where the player will be once the camera gets there, not from here: falling
        // a block or more a tick, an aim chosen for this spot is stale on arrival, the next one is chosen, and the camera
        // chases aims to the floor (40 ticks, a 53-block fall, no click).
        boolean airborne = !p.onGround() && !p.isInWater();
        Approach.Choice c = null;
        if (directAim != null && allowed.test(directAim.yaw(), directAim.pitch())) {
            Vec3 at = airborne ? predict(p, turnTicks(p, directAim.yaw(), directAim.pitch())) : pos;
            c = clickAt(free, end, at, directAim.yaw(), directAim.pitch(), range);
        }
        if (c == null) {
            c = chooseClick(free, end, pos, p, range, allowed);
            if (c != null && airborne) {
                Vec3 at = predict(p, turnTicks(p, c.yaw(), c.pitch()));
                Approach.Choice ahead = chooseClick(free, end, at, p, range, allowed);
                if (ahead != null) {
                    c = ahead;
                }
            }
        }
        directAim = c;
        if (c == null && p.onGround() && ticks - directJumpTick > 20 && Approach.choose(free, line, lineArc, lineAt, pos.x,
                pos.y + Approach.JUMP_HEIGHT, pos.z, p.getYRot(), p.getXRot(), range, allowed) != null) {
            directJumpTick = ticks;
            InputManager.click(this, InputKey.JUMP);
            io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", "direct: jumping over what blocks the click");
            return;
        }
        if (c == null) {
            if (!p.onGround() && !p.isInWater()) {
                return; // falling: look again on the way down, and from the floor
            }
            if (end != null) {
                endDirect("no click gets onto the last ledge", false);
                return;
            }
            int[] t = Approach.walkTarget(free, line, lineArc, lineAt);
            if (t != null && ++lineWalks <= MAX_LINE_WALKS) {
                RotationManager.cancelAll(this);
                io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", String.format(Locale.ROOT,
                        "direct: no click gets on from %.1f %.1f %.1f; walking along the line to %d,%d,%d", pos.x, pos.y,
                        pos.z, t[0], t[1], t[2]));
                direct = Direct.WALK;
                state = State.SEARCHING;
                search = Pathfinder.findAsync(Pathfinder.playerStart(), Goal.near(new BlockPos(t[0], t[1], t[2]), 1),
                        settings);
                return;
            }
            endDirect("no click or walk along the line from here", true);
            return;
        }
        if (InputManager.selectedHotbar() != item.slot()) {
            if (restoreSlot < 0) {
                restoreSlot = InputManager.selectedHotbar();
            }
            InputManager.selectHotbar(item.slot());
        }
        releaseMovement();
        // Falling, every tick of turning costs height the next click may not make up (a 74 degree
        // turn at the glide speed while dropping, the click window closed, then a 50-block fall): a player flicks.
        boolean falling = !p.onGround() && !p.isInWater() && p.getDeltaMovement().y < -FALLING_SPEED;
        boolean flick = !p.onGround() && (falling || Math.abs(Rotation.wrap(c.yaw() - p.getYRot())) > FLICK_ANGLE);
        RotationRequest aim = RotationManager.request(this, RotationTarget.angles(c.yaw(), c.pitch()),
                RotationManager.PRIORITY_NORMAL, flick ? FLICK_TURN : GLIDE_TURN).easing(RotationRequest.Easing.SMOOTH);
        if (ticks - directClickTick >= GLIDE_CLICK_GAP) {
            // Or where the camera already looks, when that click is nearly as good: no waiting on the last degree.
            Approach.Choice now = serverHasRotation() && allowed.test(p.getYRot(), p.getXRot())
                    ? clickAt(free, end, pos, p.getYRot(), p.getXRot(), range)
                    : null;
            if (serverHasRotation() && (aim.isOnTarget(1.5f) || now != null && now.gain() >= c.gain() * NOW_GAIN)) {
                directAim = null;
                InputManager.useItemInAir(this); // not rightClick: an NPC in the way would take it
                directClickTick = ticks;
                directClickPos = pos;
                directClickYaw = p.getYRot();
                directClickPitch = p.getXRot();
                directClicks++;
                directAimTicks = 0;
                double left = lineArc[lineArc.length - 1] - lineArc[lineAt];
                if (left < bestLeft - CLICK_GAIN) {
                    bestLeft = left;
                    clicksSinceGain = 0;
                } else if (++clicksSinceGain >= MAX_CLICKS_WITHOUT_GAIN) {
                    // Clicking up and falling back (a turn not made in time, a ledge it never lands on): walk instead.
                    endDirect(String.format(Locale.ROOT, "%d clicks without getting further than %.0f blocks from the end",
                            clicksSinceGain, bestLeft), false);
                    return;
                }
                if (attempt != null) {
                    attempt.count("teleport");
                }
                if (directClicks == 1 || directClicks % 5 == 0) {
                    io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", String.format(Locale.ROOT,
                            "direct: click %d from %.1f %.1f %.1f (yaw %.0f pitch %.0f), %.0f blocks of line left",
                            directClicks, pos.x, pos.y, pos.z, c.yaw(), c.pitch(),
                            lineArc[lineArc.length - 1] - lineArc[lineAt]));
                }
            } else if (++directAimTicks > 30) {
                directRetryAt = ticks + 200;
                endDirect("the camera never got to the aim", false);
            }
        }
    }

    /** The best click from {@code at}: along the line, or onto {@code end} when that is not null. */
    private Approach.Choice chooseClick(Transmission.Free free, int[] end, Vec3 at, LocalPlayer p, int range,
                                        java.util.function.BiPredicate<Float, Float> allowed) {
        return end != null ? Approach.finish(free, end, at.x, at.y, at.z, p.getYRot(), p.getXRot(), range, allowed)
                : Approach.choose(free, line, lineArc, lineAt, at.x, at.y, at.z, p.getYRot(), p.getXRot(), range, allowed);
    }

    /** What the click at exactly this aim does from {@code at} (see {@link #chooseClick}), or null when no good. */
    private Approach.Choice clickAt(Transmission.Free free, int[] end, Vec3 at, float yaw, float pitch, int range) {
        return end != null ? Approach.finishes(free, end, at.x, at.y, at.z, yaw, pitch, range)
                : Approach.evaluate(free, line, lineArc, lineAt, at.x, at.y, at.z, yaw, pitch, range);
    }

    /** Ticks the camera takes from where it looks to ({@code yaw}, {@code pitch}) at the airborne turn speed. */
    static int turnTicks(LocalPlayer p, float yaw, float pitch) {
        double angle = Math.max(Math.abs(Rotation.wrap(yaw - p.getYRot())), Math.abs(pitch - p.getXRot()));
        return (int) Math.ceil(angle / FLICK_TURN) + 1;
    }

    /** Where an airborne player with no keys held is {@code ticks} ticks from now (vanilla air physics, no blocks). */
    static Vec3 predict(LocalPlayer p, int ticks) {
        Vec3 v = p.getDeltaMovement();
        double x = p.getX(), y = p.getY(), z = p.getZ(), vx = v.x, vy = v.y, vz = v.z;
        for (int i = 0; i < ticks; i++) {
            x += vx;
            y += vy;
            z += vz;
            vx *= 0.91;
            vz *= 0.91;
            vy = (vy - 0.08) * 0.98;
        }
        return new Vec3(x, y, z);
    }

    /** Whether a click along the line gets on from where the player stands (checked while walking a stretch of it). */
    private boolean clickAvailable(LocalPlayer p) {
        if (line == null || item == null) {
            return false;
        }
        Vec3 pos = p.position();
        int at = Approach.nearest(line, lineAt, pos.x, pos.y, pos.z);
        return Approach.choose(Transmission.Free.of(p.level()), line, lineArc, at, pos.x, pos.y, pos.z, p.getYRot(),
                p.getXRot(), item.instantRange(), (yw, pt) -> !refused(pos, yw, pt)) != null;
    }

    /**
     * Ends clicking along the line: with {@code newLine}, a new line is searched from where the player lands (up to
     * {@link #MAX_LINES} a walk); otherwise the rest is planned on foot. Either way once the player is on the ground.
     */
    private void endDirect(String why, boolean newLine) {
        io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", "direct: stopped clicking after " + directClicks + " clicks: " + why);
        direct = Direct.OFF;
        directClickPos = null;
        directAim = null;
        RotationManager.cancelAll(this);
        releaseMovement();
        if (!newLine) {
            directRetryAt = Math.max(directRetryAt, ticks + 100);
        }
        landThenPlan = true;
        state = State.SEARCHING;
    }

    /**
     * While walking the rest on foot: goes back to clicking (a new line from here) once mana is back and the
     * destination is still far, checked every second. True when it did.
     */
    private boolean directBack(LocalPlayer p) {
        if (!settings.direct || !teleports() || direct != Direct.OFF || lines >= MAX_LINES || ticks < directRetryAt
                || ticks % 20 != 0 || !p.onGround()) {
            return false;
        }
        BlockPos to = goal.hint();
        if (to == null || Math.sqrt(p.blockPosition().distSqr(to)) < 3 * DIRECT_MIN_TRIP || item == null
                || !ManaTracker.canAfford(4 * item.instantMana(), settings.manaReserve)) {
            return false;
        }
        replan("mana is back: clicking toward the destination again");
        return true;
    }

    private void drawLine(LocalPlayer p) {
        if (!renderPath || line == null) {
            return;
        }
        List<Vec3> pts = new ArrayList<>();
        pts.add(p.position().add(0, 0.1, 0));
        for (int i = lineAt; i < line.size(); i += 2) {
            int[] n = line.get(i);
            pts.add(new Vec3(n[0] + 0.5, n[1] + 0.1, n[2] + 0.5));
        }
        Render3D.polyline(pts, 0xFFFFAA33, true);
        int[] e = line.getLast();
        Render3D.blockBox(new BlockPos(e[0], e[1], e[2]), 0xFF55FF55, 0x3055FF55, true);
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
    private int restoreSlot = -1;

    /** Looks for a teleport shortcut (every 4 ticks, on the ground, when mana allows); true when one starts. */
    private boolean startHop(Minecraft mc, LocalPlayer p) {
        if (!teleports() || hopCooldown > 0 || hopFailures >= 3 || io.github.bogdanvelicu.kelpie.util.input.ScreenPolicy.paused() || !p.onGround()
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
        boolean ether = item.hasEtherwarp() && ManaTracker.canAfford(item.etherMana(), settings.manaReserve);
        // With flights planned, Instant Transmission is already in the path; shortcuts are Etherwarp only.
        boolean instant = settings.flightRange <= 0 && !settings.direct && item.hasInstant()
                && ManaTracker.canAfford(item.instantMana(), settings.manaReserve);
        if (!ether && !instant) {
            return false;
        }
        TeleportPlanner.Hop h = TeleportPlanner.pick(TeleportPlanner.Blocks.of(mc.level), p.position(), true, path,
                index, item, settings.teleportMinSaving, ether, instant);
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

    // --- flights (Instant Transmission chains planned by the pathfinder) -----------------------------

    private int flightIndex = -1;
    private int flightTicks;
    private int flightClicks;
    private int flightLastClick;
    private Vec3 flightClickPos;
    private boolean flightLanding;
    /** Flights that went wrong in a row; at this many, the rest of the walk is on foot. A good landing resets it. */
    private int flightFailures;
    static final int MAX_FLIGHT_FAILURES = 4;
    /** Ticks spent stepping onto the launch spot before a flight. */
    private int centerTicks;

    /** Hops a fresh plan must be able to pay for before it uses flights. */
    static final int MIN_FLIGHT_HOPS = 4;
    /** Walk at least this long after running out of mana before planning flights again. */
    static final int MANA_WAIT_TICKS = 100;
    /** Tick before which plans leave flights out (mana ran out). */
    private int manaWaitUntil;

    /**
     * True while walking a plan without flights that could use them again: the teleport item is there, the walk
     * has waited out {@link #MANA_WAIT_TICKS} and mana pays for {@link #MIN_FLIGHT_HOPS} hops. Checked every second.
     */
    private boolean manaBack() {
        if (!teleports() || !settings.airTravel || settings.direct || flightFailures >= MAX_FLIGHT_FAILURES || item == null || !item.hasInstant() || settings.flightRange > 0
                || ticks < manaWaitUntil || ticks % 20 != 0 || path == null || path.size() - index < 24) {
            return false;
        }
        return ManaTracker.known() && ManaTracker.canAfford(MIN_FLIGHT_HOPS * item.instantMana(), settings.manaReserve);
    }

    private void resetFlight() {
        flightIndex = -1;
        flightTicks = 0;
        flightClicks = 0;
        flightLastClick = 0;
        flightClickPos = null;
        flightLanding = false;
        flightYaw = Float.NaN;
        if (centerTicks > 0) {
            InputManager.release(this, InputKey.SNEAK);
            centerTicks = 0;
        }
    }

    /** How close to the launch spot's centre a flight starts (graph edges are checked for 0.45 blocks off). */
    static final double LAUNCH_TOLERANCE = 0.2;

    /**
     * A {@link PathNode.Move#FLIGHT}: take the teleport item, look the planned way (from where the player really stands,
     * toward the planned first landing), click once per hop after the server has moved us, then fall and check that
     * the landing is the planned node.
     */
    private void tickFlight(LocalPlayer p) {
        PathNode n = path.get(index);
        PathNode from = path.get(index - 1);
        if (flightIndex != index) {
            resetFlight();
            if (item == null || !ManaTracker.canAfford(n.hops() * item.instantMana(), settings.manaReserve)
                    || ManaTracker.recentlyEmpty(3_000)) {
                // Out of mana: walk the rest from here; flights come back once mana has (manaBack()).
                resetFlight();
                manaWaitUntil = ticks + MANA_WAIT_TICKS;
                replan("low on mana, walking");
                return;
            }
            flightIndex = index;
            releaseMovement();
        }
        flightTicks++;
        if (flightTicks > 30 + 15 * n.hops()) {
            failFlight("timed out");
            return;
        }
        if (flightLanding) {
            if (p.onGround() || p.isInWater()) {
                Vec3 pos = p.position();
                boolean onNode = Math.abs(pos.x - n.center().x) < 2.5 && Math.abs(pos.z - n.center().z) < 2.5
                        && Math.abs(pos.y - n.y()) < 2;
                RotationManager.cancelAll(this);
                resetFlight();
                if (onNode) {
                    index++;
                    flightFailures = 0;
                    lastProgressPos = pos;
                    stuck = 0;
                    walk.reset();
                } else {
                    repath("flight landed off the path");
                }
            }
            return;
        }
        if (InputManager.selectedHotbar() != item.slot()) {
            if (restoreSlot < 0) {
                restoreSlot = InputManager.selectedHotbar();
            }
            InputManager.selectHotbar(item.slot());
        }
        // A chain only lands as planned from (near) its launch spot: wait to be on the ground (a replan right after a
        // landing starts mid-air), then step onto the spot, sneaking for precision.
        if (flightClicks == 0 && !p.onGround() && !p.isInWater()) {
            return;
        }
        if (flightClicks == 0 && p.onGround() && centerTicks < 40) {
            RotationManager.request(this, RotationTarget.angles(Float.isNaN(flightYaw) ? n.yaw() : flightYaw, n.pitch()),
                    RotationManager.PRIORITY_NORMAL, human == null ? 18f : human.aimSpeed() + 6f)
                    .easing(RotationRequest.Easing.SMOOTH);
            double cx = from.x() + 0.5 - p.getX();
            double cz = from.z() + 0.5 - p.getZ();
            double yr0 = Math.toRadians(p.getYRot());
            boolean behind = cx * -Math.sin(yr0) + cz * Math.cos(yr0) < -0.05;
            // Never step back onto a launch spot (players don't): from here the aim is fitted instead, and when none
            // fits, steered clicks or walking take over.
            if (!behind && cx * cx + cz * cz > LAUNCH_TOLERANCE * LAUNCH_TOLERANCE) {
                centerTicks++;
                double yr = Math.toRadians(p.getYRot());
                double fwd = cx * -Math.sin(yr) + cz * Math.cos(yr);
                double right = cx * -Math.cos(yr) + cz * -Math.sin(yr);
                InputManager.set(this, InputKey.SNEAK, true);
                InputManager.set(this, InputKey.FORWARD, fwd > 0.05);
                InputManager.set(this, InputKey.RIGHT, right > 0.05);
                InputManager.set(this, InputKey.LEFT, right < -0.05);
                return;
            }
        }
        if (flightClicks == 0 && centerTicks > 0) {
            releaseMovement();
            InputManager.release(this, InputKey.SNEAK);
            centerTicks = 0;
        }
        if (Float.isNaN(flightYaw)) {
            // The plan flew from the node's centre; from where the player really stands, find the yaw whose chain of
            // clicks (as Hypixel resolves them) still ends over the planned landing. None: do not click into a wall.
            flightYaw = fitFlightYaw(p, n);
            if (Float.isNaN(flightYaw)) {
                // Not a sign that flights fail (nothing was clicked): re-plan from here without counting it.
                resetFlight();
                RotationManager.cancelAll(this);
                io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", "flight skipped: no aim from here lands where planned");
                repath("flight could not be lined up");
                return;
            }
        }
        float yaw = flightYaw;
        RotationRequest aim = RotationManager.request(this, RotationTarget.angles(yaw, n.pitch()), RotationManager.PRIORITY_NORMAL,
                human == null ? 18f : human.aimSpeed() + 6f).easing(RotationRequest.Easing.SMOOTH);
        if (flightClickPos != null) {
            if (p.position().distanceTo(flightClickPos) > 0.9) {
                flightClickPos = null; // the server moved us
                if (flightClicks >= n.hops()) {
                    flightLanding = true;
                }
            } else if (flightTicks - flightLastClick > 12) {
                failFlight("no teleport after the click");
            }
            return;
        }
        if (flightTicks >= 3 && flightTicks - flightLastClick >= 2 && aim.isOnTarget(flightClicks == 0 ? 1.5f : 3f)
                && serverHasRotation()) {
            InputManager.useItemInAir(this); // not rightClick: an NPC in the way would take it
            flightClicks++;
            flightLastClick = flightTicks;
            flightClickPos = p.position();
        }
    }

    /** Yaw offsets tried, in order, to fit a flight from the player's real position. */
    private static final float[] YAW_FIT = {0, 1.5f, -1.5f, 3, -3, 5, -5, 7.5f, -7.5f, 10, -10};
    /** The yaw this flight is flown with, or NaN until fitted. */
    private float flightYaw = Float.NaN;

    private float fitFlightYaw(LocalPlayer p, PathNode n) {
        Transmission.Free free = Transmission.Free.of(p.level());
        double range = settings.flightRange > 0 ? settings.flightRange : (item != null ? item.instantRange() : 8);
        for (float off : YAW_FIT) {
            float yaw = n.yaw() + off;
            int[][] c = Transmission.chain(free, p.getX(), p.getY(), p.getZ(), yaw, n.pitch(), range, n.hops());
            if (c.length < n.hops()) {
                continue;
            }
            int[] last = c[c.length - 1];
            double dx = last[0] - n.x();
            double dz = last[2] - n.z();
            if (dx * dx + dz * dz <= 2.25 && last[1] >= n.y()) {
                return yaw;
            }
        }
        return Float.NaN;
    }

    private void failFlight(String why) {
        flightFailures++;
        resetFlight();
        RotationManager.cancelAll(this);
        io.github.bogdanvelicu.kelpie.util.client.DebugLog.log("path", "flight failed: " + why);
        if (flightFailures >= MAX_FLIGHT_FAILURES) {
            settings.flight(0, 0);
        }
        repath("flight failed (" + why + ")");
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
                endHop(true, "");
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
        if (ether) {
            InputManager.hold(this, InputKey.SNEAK);
        }
        RotationRequest aim = RotationManager.lookAt(this, hop.aim(), RotationManager.PRIORITY_NORMAL,
                human == null ? 16f : human.aimSpeed() + 4f).easing(RotationRequest.Easing.SMOOTH);
        if (hopTicks < 4 || !aim.isOnTarget(ether ? 1.5f : 1.0f) || !serverHasRotation()) {
            return;
        }
        if (ether) {
            // The real (outline-shape) ray must land on the floor block's top, as the server's will.
            BlockHitResult hit = Raycast.block(Rotation.player(), item.etherRange());
            if (hit == null || !hit.getBlockPos().equals(hop.land().below()) || hit.getDirection() != Direction.UP) {
                if (hopTicks > 20) {
                    endHop(false, "landing not in sight");
                }
                return;
            }
        }
        InputManager.useItemInAir(this); // not rightClick: an NPC in the way would take it
        clickedAt = hopTicks;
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

    private void endHop(boolean ok, String why) {
        InputManager.release(this, InputKey.SNEAK);
        RotationManager.cancelAll(this);
        walk.reset();
        if (ok) {
            hopCooldown = 2;
            hopFailures = 0;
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
        // Players look a little down the way they go; up before a climb, further down before a drop.
        float pitch = switch (target.move()) {
            case ASCEND, GAP_JUMP -> -6f;
            case DESCEND -> 32f;
            default -> 14f;
        };
        PathNode last = path.get(path.size() - 1);
        double toEnd = p.position().distanceTo(last.center());
        if (toEnd < 3.5) {
            pitch = Rotation.between(p.getEyePosition(), last.center()).pitch(); // eyes on the destination
        }
        float[] a = human.update(desiredYaw, pitch, precise);
        RotationManager.request(this, RotationTarget.angles(a[0], a[1]), RotationManager.PRIORITY_PATH,
                precise ? rotationSpeed : human.saccadeSpeed()).easing(RotationRequest.Easing.SMOOTH);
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
        double along = Math.hypot(path.get(index).center().x - pos.x, path.get(index).center().z - pos.z);
        for (int j = index + 1; j < path.size() && along <= FLIGHT_TURN_AHEAD; j++) {
            PathNode n = path.get(j);
            if (n.move() == PathNode.Move.FLIGHT) {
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
        return new MoveSim.Stats(speed, jump == null || !AreaRules.jumpBoostWorks() ? 0 : jump.getAmplifier() + 1,
                p.maxUpStep());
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
            RotationManager.request(this, RotationTarget.angles(flight.yaw(), flight.pitch()), RotationManager.PRIORITY_PATH,
                    human == null ? rotationSpeed : human.saccadeSpeed()).easing(RotationRequest.Easing.SMOOTH);
        } else if (faceMovement && step.distance() > 0.2) {
            look(p, target, step.cameraYaw(), step.precise());
        }
        InputManager.set(this, InputKey.FORWARD, step.forward());
        InputManager.set(this, InputKey.BACK, step.back());
        trouble(checks.tick(step.back() && p.onGround(), path.get(index).pos().asLong()),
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
            pts.add(path.get(i).center().add(0, 0.1, 0));
        }
        Render3D.polyline(pts, pathColor, true);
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
        if (lineSearch != null) {
            lineSearch.cancel(false);
            lineSearch = null;
        }
        if (groundLine != null) {
            groundLine.cancel(false);
            groundLine = null;
        }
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
