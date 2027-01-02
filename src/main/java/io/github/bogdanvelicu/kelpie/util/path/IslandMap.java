package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.util.hypixel.SkyblockIsland;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntPredicate;

/**
 * The ways people walk on an island: points a few blocks apart and which of them lead to which, placed by hand by the
 * SkyHanni project ({@code scripts/maps.py}). It says which tunnel, bridge or stairs lead somewhere before any of the
 * blocks are there; {@link Pathfinder} still finds the steps from point to point, so a point need only be about right.
 *
 * <p>Some links are nothing this walker can do: ladders, long jumps with a point in mid-air, deep drops. {@link #plan}
 * tries every link whose blocks are there and leads around those.
 */
public final class IslandMap {
    /** How far (blocks, height counting {@link #HEIGHT} times) a place may be from the points it is tied to. */
    static final double REACH = 32;
    /** Nobody knows what is between a place and a point near it: a point on another floor is probably not the way. */
    static final double HEIGHT = 3;
    /** Getting to the first point and from the last costs this much more than the way between points. */
    static final double OFF_MAP = 2;
    /** What a one-way drop deeper than the player falls unharmed costs on top (blocks): only when there is no other way. */
    static final double DEEP_DROP = 80;

    /** Links found impassable before a plan ends with what it has. */
    private static final int MAX_BLOCKED = 200;
    /** Nodes to look at for one link: they are short. */
    private static final int LINK_NODES = 6_000;
    /** A link with nothing known this near (blocks) to its end may only look impassable. */
    private static final int KNOWN_AROUND = 12;

    private static final Map<SkyblockIsland, Optional<IslandMap>> LOADED = new EnumMap<>(SkyblockIsland.class);
    private static IslandMap override;

    private final BlockPos[] at;
    private final int[][] links;
    private final double[][] costs;

    private IslandMap(BlockPos[] at, int[][] links, double[][] costs) {
        this.at = at;
        this.links = links;
        this.costs = costs;
    }

    /** The map of {@code island}, or null when there is none. */
    public static synchronized IslandMap of(SkyblockIsland island) {
        return override != null ? override : island == null ? null : LOADED.computeIfAbsent(island, i -> {
            try (InputStream in = IslandMap.class.getResourceAsStream("/assets/kelpie/maps/" + i.id() + ".map")) {
                return Optional.ofNullable(in == null ? null : read(in));
            } catch (IOException | RuntimeException e) {
                Kelpie.LOGGER.warn("The map of {} is unavailable: {}", i.label(), e.toString());
                return Optional.empty();
            }
        }).orElse(null);
    }

    /** Tests: the map in {@code rows} everywhere, null for the shipped ones again. */
    public static synchronized void overrideForTest(String rows) throws IOException {
        override = rows == null ? null : read(new ByteArrayInputStream(rows.getBytes(StandardCharsets.UTF_8)));
    }

    static IslandMap read(InputStream in) throws IOException {
        List<String[]> rows = new ArrayList<>();
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        for (String l = r.readLine(); l != null; l = r.readLine()) {
            if (!l.isBlank() && l.charAt(0) != '#') {
                rows.add(l.trim().split(" "));
            }
        }
        BlockPos[] at = new BlockPos[rows.size()];
        for (int i = 0; i < at.length; i++) {
            String[] f = rows.get(i);
            at[i] = new BlockPos(Integer.parseInt(f[0]), Integer.parseInt(f[1]), Integer.parseInt(f[2]));
        }
        int[][] links = new int[at.length][];
        double[][] costs = new double[at.length][];
        for (int i = 0; i < at.length; i++) {
            String[] f = rows.get(i);
            links[i] = new int[f.length - 3];
            costs[i] = new double[f.length - 3];
            for (int k = 0; k < links[i].length; k++) {
                String[] link = f[k + 3].split(":");
                int to = Integer.parseInt(link[0]);
                links[i][k] = to;
                costs[i][k] = link.length > 1 ? Integer.parseInt(link[1]) : Math.sqrt(at[i].distSqr(at[to]));
            }
        }
        return new IslandMap(at, links, costs);
    }

    int size() {
        return at.length;
    }

    private static double off(BlockPos a, BlockPos b) {
        return OFF_MAP * Math.hypot(Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()), HEIGHT * (a.getY() - b.getY()));
    }

    private boolean leads(int from, int to) {
        return Arrays.stream(links[from]).anyMatch(l -> l == to);
    }

    /** The way from one point to the next, or from a place off the map to its first point. */
    record Link(BlockPos from, BlockPos to) {
    }

    /**
     * @param way     the points to walk by, or null when there is no way
     * @param checked the last of them known to be reachable, -1 for none
     * @param blocked the links found impassable so far
     */
    record Plan(List<BlockPos> way, int checked, Set<Link> blocked) {
    }

    /**
     * The way to {@code to} by links that can be walked, as far as {@code snap} has the blocks. It goes on from the end of
     * {@code walked} (checked points, kept as they are), or when that is empty starts at the feet block {@code from}.
     */
    Plan plan(BlockSnapshot snap, List<BlockPos> walked, BlockPos from, BlockPos to, PathSettings settings, Set<Link> known,
              BooleanSupplier cancelled) {
        PathSettings s = settings.copy().maxNodes(LINK_NODES).allowPartial(false);
        Set<Link> blocked = new HashSet<>(known);
        Map<Link, BlockPos> passed = new HashMap<>(); // and where one stands then
        BlockPos start = walked.isEmpty() ? from : walked.getLast();
        while (!cancelled.getAsBoolean()) {
            List<BlockPos> tail = route(start, to, s.maxFall, blocked, !walked.isEmpty());
            if (tail == null) {
                return new Plan(null, -1, blocked);
            }
            List<BlockPos> way = new ArrayList<>(walked);
            way.addAll(walked.isEmpty() ? tail : tail.subList(1, tail.size()));
            BlockPos feet = walked.isEmpty() ? from : standing(snap, start, s);
            BlockPos last = start;
            int i = walked.size();
            boolean bad = false;
            for (; i < way.size(); i++) {
                Link link = new Link(last, way.get(i));
                BlockPos end = passed.get(link);
                if (end == null) {
                    if (!knows(snap, link.to(), 0)) {
                        break;
                    }
                    PathResult r = Pathfinder.search(snap, feet, about(link.to()), s, cancelled, System.nanoTime());
                    if (r.status() != PathResult.Status.FOUND) {
                        bad = knows(snap, link.to(), KNOWN_AROUND);
                        if (bad) {
                            blocked.add(link);
                        }
                        break;
                    }
                    end = r.nodes().getLast().pos();
                    passed.put(link, end);
                }
                feet = end;
                last = link.to();
            }
            if (!bad || blocked.size() - known.size() >= MAX_BLOCKED) {
                return new Plan(way, i - 1, blocked);
            }
        }
        return new Plan(null, -1, blocked);
    }

    private static boolean knows(BlockSnapshot snap, BlockPos p, int around) {
        return snap.get(p.getX() - around, p.getY(), p.getZ()) != null && snap.get(p.getX() + around, p.getY(), p.getZ()) != null
                && snap.get(p.getX(), p.getY(), p.getZ() - around) != null && snap.get(p.getX(), p.getY(), p.getZ() + around) != null;
    }

    /** Where one stands at {@code point}, itself when nowhere. */
    private static BlockPos standing(BlockSnapshot snap, BlockPos point, PathSettings s) {
        Pathfinder.Grid grid = new Pathfinder.Grid(snap, s);
        return BlockPos.betweenClosedStream(point.offset(-1, -1, -1), point.offset(1, 1, 1))
                .filter(b -> grid.walkable(b.getX(), b.getY(), b.getZ())).map(BlockPos::immutable)
                .min(Comparator.comparingDouble(b -> b.distSqr(point))).orElse(point);
    }

    /** The points to walk by from {@code from} to {@code to} without checking them, or null when the map has no way. */
    List<BlockPos> route(BlockPos from, BlockPos to, int fall, Set<Link> blocked) {
        return route(from, to, fall, blocked, false);
    }

    /**
     * @param fall    how deep (blocks) the player drops unharmed
     * @param onPoint {@code from} is one of the points, to start at that very one
     */
    private List<BlockPos> route(BlockPos from, BlockPos to, int fall, Set<Link> blocked, boolean onPoint) {
        int n = at.length; // stands for the place itself
        double[] cost = new double[n + 1];
        int[] parent = new int[n + 1];
        Arrays.fill(cost, Double.MAX_VALUE);
        Arrays.fill(parent, -1);
        PriorityQueue<double[]> open = new PriorityQueue<>((a, b) -> Double.compare(a[1], b[1]));
        for (int i = 0; i < n; i++) {
            double c = off(at[i], from);
            if (onPoint ? at[i].equals(from) : c <= OFF_MAP * REACH && !blocked.contains(new Link(from, at[i]))) {
                cost[i] = c;
                open.add(new double[] {i, c});
            }
        }
        while (!open.isEmpty()) {
            double[] o = open.poll();
            int i = (int) o[0];
            if (i == n) {
                List<BlockPos> out = new ArrayList<>();
                for (int k = parent[n]; k >= 0; k = parent[k]) {
                    out.add(at[k]);
                }
                Collections.reverse(out);
                return out;
            }
            if (o[1] > cost[i]) {
                continue;
            }
            double end = off(at[i], to);
            if (end <= OFF_MAP * REACH) {
                relax(i, n, cost[i] + end, cost, parent, open);
            }
            for (int k = 0; k < links[i].length; k++) {
                int j = links[i][k];
                if (blocked.contains(new Link(at[i], at[j]))) {
                    continue;
                }
                int drop = at[i].getY() - at[j].getY();
                boolean deep = drop > fall && drop > Math.hypot(at[i].getX() - at[j].getX(), at[i].getZ() - at[j].getZ())
                        && !leads(j, i); // up again the same way: stairs, a ladder or water
                relax(i, j, cost[i] + costs[i][k] + (deep ? DEEP_DROP : 0), cost, parent, open);
            }
        }
        return null;
    }

    private static void relax(int from, int to, double c, double[] cost, int[] parent, PriorityQueue<double[]> open) {
        if (c < cost[to]) {
            cost[to] = c;
            parent[to] = from;
            open.add(new double[] {to, c});
        }
    }

    /** The point of {@code route} the player is at, no earlier than {@code from}: the nearest of the next few. */
    static int progress(List<BlockPos> route, int from, Vec3 pos, double ahead) {
        int best = from;
        double along = 0;
        for (int i = from; i < route.size(); i++) {
            along += i == from ? 0 : length(route, i);
            if (along > ahead) {
                break;
            }
            if (Vec3.atBottomCenterOf(route.get(i)).distanceToSqr(pos) < Vec3.atBottomCenterOf(route.get(best)).distanceToSqr(pos)) {
                best = i;
            }
        }
        return best;
    }

    /**
     * The last point within {@code ahead} blocks of way from point {@code from} (at least the next one) before the first
     * that is not {@code there} yet; {@code from} when the next one is not.
     */
    static int end(List<BlockPos> route, int from, double ahead, IntPredicate there) {
        int i = from;
        double along = 0;
        while (i + 1 < route.size() && there.test(i + 1)) {
            along += length(route, i + 1);
            if (along > ahead && i > from) {
                break;
            }
            i++;
        }
        return i;
    }

    private static double length(List<BlockPos> route, int i) {
        return Math.sqrt(route.get(i).distSqr(route.get(i - 1)));
    }

    /** Stand at about {@code point}: they were placed by hand, some a block beside or above where one can stand. */
    static Goal about(BlockPos point) {
        return Goal.inside(point.offset(-1, -1, -1), point.offset(1, 1, 1));
    }
}
