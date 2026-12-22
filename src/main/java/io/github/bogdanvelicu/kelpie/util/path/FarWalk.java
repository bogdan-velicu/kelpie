package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.input.ScreenPolicy;
import io.github.bogdanvelicu.kelpie.util.world.SentChunks;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.Consumer;

/**
 * Walks to a place anywhere on the island, also when its blocks or the way there have not arrived yet. A single
 * {@link PathExecutor} walk cannot: to the pathfinder an unloaded chunk is a wall.
 *
 * <p>It walks in legs. On an island with a {@link NavGraph} the way is known beforehand and a leg ends at its last node
 * that is loaded. Elsewhere, or when that fails, a leg ends at the edge of what has been seen, where the way on to the
 * goal promises to be shortest ({@link Goal#explore}); the next leg is searched as soon as the chunk behind that edge
 * arrives, usually long before the player gets there. Everything seen on the way is kept in a {@link TerrainMemory}, so
 * a dead end is walked into once: each leg ends somewhere new until the goal is reached or nothing new is left. Then, or
 * when leg after leg fails without getting nearer, it walks as near as it can, and ends as failed unless that
 * brought it on.
 *
 * <p>The owner calls {@link #tick} every client tick; the walk ends with {@code onArrive} or {@code onFail}.
 */
public final class FarWalk {
    /** How long (ms) to wait at an edge for the next chunk before taking it for one that never comes. */
    static final long CHUNK_WAIT_MS = 4_000;
    /** At least this long (ms) between two searches made while walking. */
    static final long REPLAN_MS = 1_500;
    /** A walk that got this far (blocks) since it last failed may try again. */
    static final double RETRY_AFTER = 8;
    /** A graph leg is extended when its end is this near (blocks). */
    static final double LEG_NEAR = 40;

    /** Failed legs in a row that did not bring the walk {@link #RETRY_AFTER} blocks nearer to the goal before it gives up. */
    static final int MAX_SETBACKS = 3;

    /**
     * With digging, every direction is open and an exact search would look at all the rock around; this much greed finds
     * a way across the Crystal Hollows in a second or two, at worst about five (measured on a saved lobby).
     */
    static final double DIG_HEURISTIC = 2;

    private enum Mode { GRAPH, EXPLORE, NEAREST }

    private final Object owner;
    private final TerrainMemory memory = new TerrainMemory();
    private final Runnable onArrive;
    private final Consumer<String> onFail;
    private BlockPos to;
    /** 0 or more around {@link #to}, or -1 when {@link #target} is something else. */
    private int radius;
    private Goal target;
    /** {@link #target}, or the edge of what has been seen on the way to it. */
    private Goal goal;
    /** What may be dug through, or null. */
    private final DigRule dig;
    private Mode mode;
    private PathExecutor leg;
    /** The next leg is searched as soon as the {@link #memory} has all that is loaded. */
    private boolean pending;
    private final Setbacks setbacks = new Setbacks();
    /** The graph's way to the goal and the node the current leg ends at ({@link Mode#GRAPH}). */
    private List<BlockPos> route;
    private int routeAt;
    /** Set by the leg's callbacks, handled in {@link #tick}: a callback must not start the next leg itself. */
    private boolean legArrived;
    private String legFailed;
    private long waitingSince = -1;
    private long plannedAt;
    private Vec3 failedAt;
    private String noWay = "";
    private boolean done;

    private final LongOpenHashSet visited = new LongOpenHashSet();
    private long progressAt;
    private long notedAt;
    private int dug;
    /** The world this walk is in: what is remembered of it is worth nothing in another. */
    private ClientLevel world;
    private List<PathNode> progressPath = List.of();
    private int progressIndex;
    private double progressLeft;

    private FarWalk(Object owner, DigRule dig, Runnable onArrive, Consumer<String> onFail) {
        this.owner = owner;
        this.dig = dig;
        this.onArrive = onArrive;
        this.onFail = onFail;
    }

    /** Starts walking to within {@code radius} blocks of the feet block {@code to}. Client thread. */
    public static FarWalk start(Object owner, BlockPos to, int radius, Runnable onArrive, Consumer<String> onFail) {
        FarWalk w = new FarWalk(owner, null, onArrive, onFail);
        w.aim(to, radius);
        return w.begin();
    }

    /** Starts walking to {@code target}, digging through what {@code dig} allows (null: nothing). Client thread. */
    public static FarWalk start(Object owner, Goal target, DigRule dig, Runnable onArrive, Consumer<String> onFail) {
        FarWalk w = new FarWalk(owner, dig, onArrive, onFail);
        w.to = target.hint();
        w.radius = -1;
        w.target = target;
        w.goal = Goal.explore(target, w.memory);
        return w.begin();
    }

    private FarWalk begin() {
        FarWalk w = this;
        w.progressAt = w.notedAt = Clock.now();
        LocalPlayer p = Minecraft.getInstance().player;
        ClientLevel level = Minecraft.getInstance().level;
        w.world = level;
        if (p != null && level != null && !loaded(level, to)) {
            w.route = NavPlanner.route(NavPlanner.forArea(HypixelUtil.area()), p.blockPosition(), to);
        }
        w.mode = w.route == null ? Mode.EXPLORE : Mode.GRAPH;
        w.next();
        return w;
    }

    /** Longer searches than a plain walk's: the way may lead around anything in sight. */
    static PathSettings settings(TerrainMemory memory) {
        PathSettings s = new PathSettings().maxNodes(400_000).timeoutMs(5_000).allowPartial(false);
        s.horizontalMargin = 128;
        s.verticalMargin = 64;
        s.memory = memory;
        return s;
    }

    /**
     * Lets the legs teleport as {@code travel} says ({@link PathSettings#teleport}, {@link PathSettings#direct},
     * {@link PathSettings#airTravel}, {@link PathSettings#manaReserve}); walking only by default.
     */
    public FarWalk travel(PathSettings travel) {
        this.travel = travel;
        return this;
    }

    private PathSettings travel;

    private PathSettings legSettings() {
        PathSettings s = settings(memory).dig(dig);
        if (travel != null) {
            s.teleport(travel.teleport).direct(travel.direct).airTravel(travel.airTravel).manaReserve(travel.manaReserve);
        }
        if (dig != null) {
            s.heuristicWeight = DIG_HEURISTIC;
            s.maxNodes(1_000_000).timeoutMs(8_000);
        }
        return s;
    }

    private void aim(BlockPos to, int radius) {
        this.to = to;
        this.radius = radius;
        target = Goal.near(to, radius);
        goal = Goal.explore(target, memory);
    }

    /** The place turned out to be somewhere else (the NPC came into sight): walk there instead, without stopping. */
    public void retarget(BlockPos newTo) {
        if (done || newTo.equals(to)) {
            return;
        }
        aim(newTo, radius);
        if (mode != Mode.GRAPH) {
            mode = Mode.EXPLORE;
            replan();
        }
    }

    public boolean isDone() {
        return done;
    }

    /** The leg being walked (tests and debugging); null between legs. */
    public PathExecutor leg() {
        return leg;
    }

    /** Ends the walk without calling back. */
    public void cancel() {
        done = true;
        if (leg != null) {
            leg.cancel();
        }
    }

    private void end(String why) {
        cancel();
        onFail.accept(why);
    }

    /**
     * Milliseconds since the walk last got anywhere: onto ground it had not walked yet, further along its path, or
     * through a block. Searches, waits for chunks and open menus do not count.
     */
    public long idleMs() {
        return Clock.now() - progressAt;
    }

    /** Every client tick, from the owner. */
    public void tick() {
        LocalPlayer p = Minecraft.getInstance().player;
        ClientLevel level = Minecraft.getInstance().level;
        if (done || p == null || level == null) {
            return;
        }
        if (level != world) {
            end("you are in another world now");
            return;
        }
        PathSettings s = settings(memory);
        Pathfinder.Area a = Pathfinder.area(p.blockPosition(), to, s);
        boolean seenAll = memory.gather(TerrainMemory.of(level), p.getBlockX() >> 4, p.getBlockZ() >> 4,
                Minecraft.getInstance().options.getEffectiveRenderDistance() + 1, a.minX(), a.maxX(), a.minZ(), a.maxZ());
        noteProgress(p);
        if (pending) {
            if (seenAll) {
                pending = false;
                search(level);
            }
        } else if (legFailed != null) {
            String why = legFailed;
            legFailed = null;
            failed(p, why);
        } else if (legArrived) {
            legArrived(p, level);
        } else if (leg != null && leg.state() == PathExecutor.State.WALKING && !leg.isRetargeting()
                && Clock.now() - plannedAt >= REPLAN_MS) {
            extend(p, level);
        }
    }

    private void legArrived(LocalPlayer p, ClientLevel level) {
        BlockPos feet = Pathfinder.playerStart();
        if (target.isEnd(feet.getX(), feet.getY(), feet.getZ())) {
            done = true;
            onArrive.run();
            return;
        }
        // At the edge of what was seen (or loaded): the chunk behind it is on its way.
        long now = Clock.now();
        if (waitingSince < 0) {
            waitingSince = now;
        }
        if (mode == Mode.GRAPH) {
            if (routeAt == route.size() - 1 || lastLoaded(level) > routeAt || now - waitingSince >= CHUNK_WAIT_MS) {
                next();
            }
            return;
        }
        List<PathNode> path = leg.path();
        int x = path.isEmpty() ? feet.getX() : path.getLast().x();
        int z = path.isEmpty() ? feet.getZ() : path.getLast().z();
        if (memory.open(x, z)) {
            if (now - waitingSince < CHUNK_WAIT_MS) {
                return;
            }
            memory.giveUpAround(x, z);
        }
        next();
    }

    /** While walking: a longer leg as soon as more of the island is there. */
    private void extend(LocalPlayer p, ClientLevel level) {
        if (mode == Mode.GRAPH) {
            if (p.blockPosition().closerThan(route.get(routeAt), LEG_NEAR) && lastLoaded(level) > routeAt) {
                routeLeg(level, true);
            }
            return;
        }
        List<PathNode> path = leg.path();
        if (mode == Mode.EXPLORE && !path.isEmpty()) {
            PathNode end = path.getLast();
            if (!target.isEnd(end.x(), end.y(), end.z()) && !memory.open(end.x(), end.z())) {
                replan();
            }
        }
    }

    private void replan() {
        plannedAt = Clock.now();
        if (leg != null && leg.state() == PathExecutor.State.WALKING) {
            leg.retarget(goal);
        } else {
            next();
        }
    }

    /** Starts the next leg from where the player stands. */
    private void next() {
        legArrived = false;
        waitingSince = -1;
        plannedAt = Clock.now();
        PathExecutor last = leg;
        leg = null; // first, so that ending it is no failure
        if (last != null) {
            last.cancel();
        }
        pending = true;
        memory.lookNow();
    }

    private void search(ClientLevel level) {
        if (mode == Mode.GRAPH && routeLeg(level, false)) {
            return;
        }
        if (mode == Mode.GRAPH) {
            mode = Mode.EXPLORE;
        }
        if (mode == Mode.NEAREST) {
            // Nothing new to explore: the plain search's partial path ends at the reachable spot nearest to the goal.
            walk(target, legSettings().allowPartial(true), 0);
        } else {
            walk(goal, legSettings(), 3);
        }
    }

    private void walk(Goal g, PathSettings settings, int repaths) {
        PathExecutor[] self = new PathExecutor[1];
        leg = null; // starting a walk cancels the owner's last one, which is no failure of this leg
        self[0] = PathExecutor.walkTo(owner, g, settings).sprint(true).maxRepaths(repaths)
                .onArrive(() -> legArrived = true)
                .onFail(why -> {
                    if (leg == self[0]) {
                        legFailed = why;
                    }
                });
        leg = self[0];
        if (leg.isDone() && !leg.hasArrived()) {
            legFailed = leg.failure();
        }
    }

    /** A leg along the graph's way, to its last node that is loaded; false when that gets no further. */
    private boolean routeLeg(ClientLevel level, boolean walking) {
        int last = lastLoaded(level);
        if (last == route.size() - 1 && loaded(level, to) && memory.knows(to.getX() >> 4, to.getZ() >> 4)) {
            mode = Mode.EXPLORE; // all there now: the blocks know better
            if (walking) {
                replan();
                return true;
            }
            return false;
        }
        if (!walking && last <= routeAt) {
            return false;
        }
        routeAt = last;
        plannedAt = Clock.now();
        Goal node = Goal.near(route.get(last), 1);
        if (walking) {
            leg.retarget(node);
        } else {
            walk(node, legSettings(), 3);
        }
        return true;
    }

    /** {@link #reach} from where the current leg ends. */
    private int lastLoaded(ClientLevel level) {
        return reach(route, routeAt, TerrainMemory.of(level), memory);
    }

    /** The last node of the way before the first one whose chunk is not loaded or not copied yet: a search sees only copies. */
    static int reach(List<BlockPos> route, int from, TerrainMemory.Chunks chunks, TerrainMemory memory) {
        int i = from;
        while (i + 1 < route.size()) {
            int cx = route.get(i + 1).getX() >> 4;
            int cz = route.get(i + 1).getZ() >> 4;
            if (!chunks.loaded(cx, cz) || !memory.knows(cx, cz)) {
                break;
            }
            i++;
        }
        return i;
    }

    private void failed(LocalPlayer p, String why) {
        DebugLog.log("path", "far walk, " + mode + " leg: " + why);
        if (dig != null && dig.useless()) {
            end(PathExecutor.DIG_USELESS);
            return;
        }
        double left = p.position().distanceTo(Vec3.atBottomCenterOf(to));
        boolean tooMany = setbacks.tooMany(left);
        boolean gotOn = failedAt == null || failedAt.distanceTo(p.position()) >= RETRY_AFTER;
        failedAt = p.position();
        if (mode == Mode.GRAPH) {
            mode = Mode.EXPLORE;
        } else if (mode == Mode.NEAREST) {
            if (!setbacks.nearerThanMarked(left)) {
                done = true;
                onFail.accept(noWay);
                return;
            }
            mode = Mode.EXPLORE; // it did bring the walk on: from here there may be a way
        } else if (why.startsWith("no path") || !gotOn || tooMany) {
            noWay = why.startsWith("no path") ? "no way there on foot that I can find" : "stuck";
            mode = Mode.NEAREST;
            setbacks.mark(left);
        }
        memory.refresh();
        next();
    }

    /** Counts failed legs; one after getting nearer to the goal than ever starts over. */
    static final class Setbacks {
        private double nearest = Double.MAX_VALUE;
        private int count;
        private double marked;

        /** Another leg failed, with {@code left} blocks to go as the crow flies. */
        boolean tooMany(double left) {
            if (left <= nearest - RETRY_AFTER) {
                nearest = left;
                count = 0;
            }
            return ++count > MAX_SETBACKS;
        }

        /** The walk now only goes as near as it can, from {@code left} blocks to go. */
        void mark(double left) {
            marked = left;
        }

        /** Whether that brought it {@link #RETRY_AFTER} blocks on. */
        boolean nearerThanMarked(double left) {
            return left <= marked - RETRY_AFTER;
        }
    }

    private void noteProgress(LocalPlayer p) {
        long now = Clock.now();
        boolean on = visited.add(BlockPos.asLong(p.getBlockX() >> 1, p.getBlockY() >> 1, p.getBlockZ() >> 1));
        if (dig != null && dig.broken() != dug) {
            dug = dig.broken();
            on = true;
        }
        // Searches and waits end by themselves, and behind an open menu every walk pauses: the clock stands still.
        boolean walking = leg != null && leg.state() == PathExecutor.State.WALKING && !ScreenPolicy.paused();
        if (!walking) {
            progressAt += now - notedAt;
        }
        notedAt = now;
        if (!on && walking) {
            List<PathNode> path = leg.path();
            int i = leg.nodeIndex();
            double left = i < path.size() ? path.get(i).center().distanceTo(p.position()) : 0;
            if (path != progressPath || i != progressIndex) {
                on = path == progressPath && i > progressIndex;
                progressPath = path;
                progressIndex = i;
                progressLeft = left;
            } else if (left < progressLeft - 1) {
                on = true;
                progressLeft = left;
            }
        }
        if (on) {
            progressAt = now;
        }
    }

    private static boolean loaded(ClientLevel level, BlockPos pos) {
        return SentChunks.isLoaded(level, pos.getX() >> 4, pos.getZ() >> 4);
    }
}
