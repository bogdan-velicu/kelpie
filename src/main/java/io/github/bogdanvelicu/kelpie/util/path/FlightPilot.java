package io.github.bogdanvelicu.kelpie.util.path;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * Picks the clicks of a planned flight ({@link PathNode.Move#FLIGHT}) from where the player really is: the plan says
 * which blocks the hops end in, and a landing a block off, or a fall while the camera turned, only changes the next aim.
 * The last click has to end over the planned floor. When none does, two are looked for that get there (a ledge is often
 * open to one side only). Pure: the walker asks every tick, tests fly whole flights.
 */
final class FlightPilot {
    /**
     * A click: look this way; the model lands it in feet block {@code landing}, which does for hop {@code hop} of the
     * flight (its last one: the player then falls onto the planned floor).
     */
    record Click(float yaw, float pitch, int[] landing, int hop) {
    }

    /** How far from the planned block a hop in mid-flight may end. */
    static final double OFF_COURSE = 2.6;
    /** The same for a click that saves a flight gone wrong. */
    private static final double RESCUED = 5;
    /** This near to where a click was meant to end, it went as meant (it fell a little since). */
    private static final double AS_MEANT = 2;
    /** A click that moved the player moved them further (blocks) than this. */
    private static final double MOVED = 0.9;
    /** A click has to get this far, or it cannot be told from a refused one. */
    private static final double SHORTEST = 0.95;
    /** Ends of rescuing clicks from which the whole search for a landing is made: it takes a while. */
    private static final int LANDINGS_TRIED = 8;
    /** Clicks of the plan checked ahead. */
    private static final int FOLLOWED = 5;
    /** Offsets (degrees) tried around each aim. */
    private static final float[] OFFSETS = {0f, -4f, 4f, -8f, 8f};
    /** Feet height gained by a jump: a click blocked from the ground is tried from there. */
    static final double JUMP_HEIGHT = 1.2;
    private static final BiPredicate<Float, Float> ANY = (yaw, pitch) -> true;

    private FlightPilot() {
    }

    /**
     * Whether a teleport explains being at (x, y, z), {@code ticks} after a click at (fromX, fromY, fromZ) while moving up
     * at {@code rise} blocks a tick. Falling alone does not count: it covers as much as a short teleport while the click
     * is still on its way, and the next click then went out before the first had ended.
     */
    static boolean teleported(double fromX, double fromY, double fromZ, double rise, int ticks, double x, double y, double z) {
        double low = fromY;
        double v = Math.min(0, rise);
        for (int i = 0; i < ticks; i++) {
            low += v;
            v = (v - 0.08) * 0.98;
        }
        low += v; // what is seen may be a tick on
        return Math.hypot(x - fromX, z - fromZ) > MOVED || y > fromY + MOVED || y < low - MOVED;
    }

    /** How many hops of the flight are made at feet position (x, y, z), {@code made} of them before. */
    static int made(PathNode flight, int made, double x, double y, double z) {
        List<PathNode.Hop> via = flight.via();
        for (int j = via.size() - 1; j >= made; j--) {
            PathNode.Hop v = via.get(j);
            if (sq(v.x() + 0.5 - x) + sq((v.y() - y) * 0.7) + sq(v.z() + 0.5 - z) <= (OFF_COURSE + 0.6) * (OFF_COURSE + 0.6)) {
                return j + 1;
            }
        }
        return made;
    }

    /**
     * The same after {@code click}: where it was meant to end, its hop is made. A rescuing click may end further from the
     * planned block than a hop counts from; judged by the distance alone the same hop was aimed at again, from its other
     * side, back and forth until the mana was gone.
     */
    static int made(PathNode flight, int made, Click click, double x, double y, double z) {
        int by = made(flight, made, x, y, z);
        if (click == null) {
            return by;
        }
        int[] l = click.landing();
        boolean there = sq(l[0] + 0.5 - x) + sq(l[1] - y) + sq(l[2] + 0.5 - z) <= AS_MEANT * AS_MEANT;
        return there ? Math.max(by, Math.min(click.hop() + 1, flight.via().size() - 1)) : by;
    }

    /** What a click at exactly this aim does for the flight, rescuing ones included; null when nothing. */
    static Click clicked(Transmission.Free g, PathNode flight, int made, double x, double y, double z, float yaw, float pitch,
                         double range) {
        Click c = at(g, flight, made, x, y, z, yaw, pitch, range);
        return c != null ? c : at(g, flight, made, x, y, z, yaw, pitch, range, RESCUED);
    }

    /** Whether falling from feet block (x, y, z) ends on the flight's floor. */
    static boolean over(Transmission.Free g, PathNode flight, int x, int y, int z) {
        return Math.abs(x - flight.x()) <= 1 && Math.abs(z - flight.z()) <= 1 && y >= flight.y() - 1
                && Math.abs(groundBelow(g, x, y, z) - flight.y()) <= 1;
    }

    /** The next click, or null when none from here gets on. {@code yaw}, {@code pitch}: the camera; less turning wins. */
    static Click next(Transmission.Free g, PathNode flight, int made, double x, double y, double z, float yaw, float pitch,
                      double range, BiPredicate<Float, Float> allowed) {
        List<PathNode.Hop> via = flight.via();
        // The planned click while it still ends where planned: the rest of the plan was checked from there.
        if (made < via.size()) {
            PathNode.Hop v = via.get(made);
            Click c = allowed.test(v.yaw(), v.pitch()) ? at(g, flight, made, x, y, z, v.yaw(), v.pitch(), range) : null;
            if (c != null && Math.abs(c.landing()[0] - v.x()) <= 1 && Math.abs(c.landing()[1] - v.y()) <= 1
                    && Math.abs(c.landing()[2] - v.z()) <= 1 && follows(g, flight, c, range)) {
                return c;
            }
        }
        List<Scored> found = new ArrayList<>();
        for (int j = Math.min(made + 1, via.size() - 1); j >= Math.min(made, via.size() - 1); j--) {
            PathNode.Hop v = via.get(j);
            double dx = v.x() + 0.5 - x;
            double dz = v.z() + 0.5 - z;
            float ty = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float tp = (float) -Math.toDegrees(Math.atan2(v.y() + 0.5 - Transmission.ORIGIN - y, Math.hypot(dx, dz)));
            for (int i = 0; i <= OFFSETS.length * OFFSETS.length; i++) {
                // The planned aim itself, then ones around the way to the planned block from here.
                float ay = i == 0 ? v.yaw() : ty + OFFSETS[(i - 1) / OFFSETS.length];
                float ap = i == 0 ? v.pitch() : Math.clamp(tp + OFFSETS[(i - 1) % OFFSETS.length], -89f, 89f);
                Click c = allowed.test(ay, ap) ? at(g, flight, made, x, y, z, ay, ap, range) : null;
                if (c == null) {
                    continue;
                }
                PathNode.Hop to = via.get(c.hop());
                double off = Math.sqrt(sq(c.landing()[0] - to.x()) + sq(c.landing()[1] - to.y()) + sq(c.landing()[2] - to.z()));
                double score = c.hop() * 20 - 3 * off - 0.03 * (Math.abs(wrap(ay - yaw)) + Math.abs(ap - pitch));
                found.add(new Scored(c, score));
            }
        }
        found.sort(Comparator.comparingDouble(f -> -f.score));
        Set<Long> off = new HashSet<>();
        for (Scored f : found) {
            int[] l = f.click.landing();
            if (off.add(net.minecraft.core.BlockPos.asLong(l[0], l[1], l[2])) && follows(g, flight, f.click, range)) {
                return f.click;
            }
        }
        Set<Long> dead = new HashSet<>();
        for (Scored f : found) {
            int[] l = f.click.landing();
            long at = net.minecraft.core.BlockPos.asLong(l[0], l[1], l[2]);
            if (!dead.contains(at) && goesOn(g, flight, f.click, range)) {
                return f.click;
            }
            dead.add(at);
        }
        // Near the end and off course: what still gets onto the floor.
        int[] end = {flight.x(), flight.y(), flight.z()};
        if (sq(end[0] + 0.5 - x) + sq(end[1] - y) + sq(end[2] + 0.5 - z) <= 4 * range * range) {
            Click last = finish(g, end, via.size() - 1, x, y, z, yaw, pitch, range, allowed);
            if (last != null) {
                return last;
            }
        }
        return rescue(g, flight, made, x, y, z, yaw, pitch, range, allowed);
    }

    /**
     * Off course with nothing near the plan open, as a block too low in front of a ledge: the click, whatever its look,
     * from whose end the plan can be flown on.
     */
    private static Click rescue(Transmission.Free g, PathNode flight, int made, double x, double y, double z, float yaw,
                                float pitch, double range, BiPredicate<Float, Float> allowed) {
        PathNode.Hop v = flight.via().get(Math.min(made, flight.via().size() - 1));
        float ty = (float) Math.toDegrees(Math.atan2(-(v.x() + 0.5 - x), v.z() + 0.5 - z));
        List<Scored> found = new ArrayList<>();
        for (int dy = -75; dy <= 75; dy += 15) {
            for (int ap = -85; ap <= 43; ap += 8) {
                float ay = ty + dy;
                Click c = allowed.test(ay, (float) ap) ? at(g, flight, made, x, y, z, ay, ap, range, RESCUED) : null;
                if (c != null) {
                    PathNode.Hop to = flight.via().get(c.hop());
                    found.add(new Scored(c, -Math.sqrt(sq(c.landing()[0] - to.x()) + sq(c.landing()[1] - to.y())
                            + sq(c.landing()[2] - to.z())) - 0.03 * (Math.abs(wrap(ay - yaw)) + Math.abs(ap - pitch))));
                }
            }
        }
        found.sort(Comparator.comparingDouble(f -> -f.score));
        Set<Long> dead = new HashSet<>();
        for (Scored f : found) {
            int[] l = f.click.landing();
            if (dead.add(net.minecraft.core.BlockPos.asLong(l[0], l[1], l[2])) && (goesOn(g, flight, f.click, range)
                    || dead.size() <= LANDINGS_TRIED && lands(g, flight, f.click, range))) {
                return f.click;
            }
        }
        return null;
    }

    /** Whether one or two clicks more than planned get onto the floor from the end of {@code c}. */
    private static boolean lands(Transmission.Free g, PathNode flight, Click c, double range) {
        int[] l = c.landing();
        int[] end = {flight.x(), flight.y(), flight.z()};
        if (sq(end[0] - l[0]) + sq(end[1] - l[1]) + sq(end[2] - l[2]) > 4 * range * range) {
            return false;
        }
        double[] on = {end[0] - l[0], end[1] - l[1], end[2] - l[2]};
        double turn = TravelClock.angle(Transmission.dir(c.yaw(), c.pitch()), TravelClock.unit(on[0], on[1], on[2]));
        return finish(g, end, flight.via().size() - 1, l[0] + 0.5, l[1] - TravelClock.fallen(g, l[0], l[1], l[2], turn, 0), l[2] + 0.5,
                c.yaw(), c.pitch(), range, ANY) != null;
    }

    /** Where the player will be (x, y, z) by the time the camera has turned to a look: in the air it falls meanwhile. */
    interface Ahead {
        double[] at(float yaw, float pitch);
    }

    /**
     * The next click, judged from where the player will be when the camera is on it: first for the look the plan has here,
     * then from right here.
     */
    static Click aim(Transmission.Free g, PathNode flight, int made, Ahead ahead, double x, double y, double z, float yaw,
                     float pitch, double range, BiPredicate<Float, Float> allowed) {
        PathNode.Hop planned = flight.via().get(Math.min(made, flight.via().size() - 1));
        double[] p = ahead.at(planned.yaw(), planned.pitch());
        Click c = next(g, flight, made, p[0], p[1], p[2], yaw, pitch, range, allowed);
        if (c == null) {
            c = next(g, flight, made, x, y, z, yaw, pitch, range, allowed);
        }
        if (c == null) {
            return null;
        }
        // It may turn further, or less, than the planned one.
        p = ahead.at(c.yaw(), c.pitch());
        Click same = good(g, flight, made, p[0], p[1], p[2], c.yaw(), c.pitch(), range);
        if (same != null) {
            return same;
        }
        Click other = next(g, flight, made, p[0], p[1], p[2], yaw, pitch, range, allowed);
        return other != null ? other : c;
    }

    private record Scored(Click click, double score) {
    }

    /** Whether the next few clicks of the plan, just as planned, still get on after {@code c}. */
    private static boolean follows(Transmission.Free g, PathNode flight, Click c, double range) {
        int last = flight.via().size() - 1;
        for (int i = 0; i < FOLLOWED; i++) {
            int[] l = c.landing();
            if (over(g, flight, l[0], l[1], l[2])) {
                return true;
            }
            int made = Math.min(c.hop() + 1, last);
            PathNode.Hop v = flight.via().get(made);
            double y = l[1] - fallen(g, l[0], l[1], l[2], Transmission.dir(c.yaw(), c.pitch()), v.yaw(), v.pitch(), 0);
            c = at(g, flight, made, l[0] + 0.5, y, l[2] + 0.5, v.yaw(), v.pitch(), range);
            if (c == null) {
                return false;
            }
        }
        return true;
    }

    /** Whether the flight can go on from where {@code c} ends: it is over the floor, or another click gets on from there. */
    private static boolean goesOn(Transmission.Free g, PathNode flight, Click c, double range) {
        int[] l = c.landing();
        if (over(g, flight, l[0], l[1], l[2])) {
            return true;
        }
        List<PathNode.Hop> via = flight.via();
        int made = Math.min(c.hop() + 1, via.size() - 1);
        double x = l[0] + 0.5;
        double z = l[2] + 0.5;
        double[] came = Transmission.dir(c.yaw(), c.pitch());
        for (int j = Math.min(made + 1, via.size() - 1); j >= made; j--) {
            PathNode.Hop v = via.get(j);
            double dx = v.x() + 0.5 - x;
            double dz = v.z() + 0.5 - z;
            float ty = (float) Math.toDegrees(Math.atan2(-dx, dz));
            double turn = TravelClock.angle(came, TravelClock.unit(dx, v.y() - l[1], dz));
            double y = l[1] - TravelClock.fallen(g, l[0], l[1], l[2], turn, 0);
            float tp = (float) -Math.toDegrees(Math.atan2(v.y() + 0.5 - Transmission.ORIGIN - y, Math.hypot(dx, dz)));
            if (at(g, flight, made, x, l[1] - fallen(g, x, l[1], z, came, v.yaw(), v.pitch(), 0), z, v.yaw(), v.pitch(), range) != null) {
                return true;
            }
            for (float oy : OFFSETS) {
                for (float op : OFFSETS) {
                    if (at(g, flight, made, x, y, z, ty + oy, Math.clamp(tp + op, -89f, 89f), range) != null) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** The click at exactly this aim when it gets on and the flight can go on from its end, or null. */
    static Click good(Transmission.Free g, PathNode flight, int made, double x, double y, double z, float yaw, float pitch,
                      double range) {
        Click c = at(g, flight, made, x, y, z, yaw, pitch, range);
        return c != null && (follows(g, flight, c, range) || goesOn(g, flight, c, range)) ? c : null;
    }

    /** What the click at exactly this aim is good for, or null. */
    static Click at(Transmission.Free g, PathNode flight, int made, double x, double y, double z, float yaw, float pitch,
                    double range) {
        return at(g, flight, made, x, y, z, yaw, pitch, range, OFF_COURSE);
    }

    private static Click at(Transmission.Free g, PathNode flight, int made, double x, double y, double z, float yaw, float pitch,
                            double range, double off) {
        double[] d = Transmission.dir(yaw, pitch);
        int[] l = Transmission.hop(g, x, y, z, d, range);
        double travel = Transmission.travel(x, y, z, l);
        if (travel < SHORTEST) {
            return null;
        }
        List<PathNode.Hop> via = flight.via();
        int hop = -1;
        if (over(g, flight, l[0], l[1], l[2])) {
            hop = via.size() - 1;
        } else {
            for (int j = Math.min(made + 1, via.size() - 2); j >= made && hop < 0; j--) {
                PathNode.Hop v = via.get(j);
                if (sq(l[0] - v.x()) + sq(l[1] - v.y()) + sq(l[2] - v.z()) <= off * off) {
                    hop = j;
                }
            }
        }
        return hop >= 0 && Transmission.roomy(g, x, y, z, d, travel - 0.5, Transmission.MARGIN)
                ? new Click(yaw, pitch, l, hop) : null;
    }

    /**
     * The click after which the player falls onto the floor {@code end} (feet block) or a cell beside it, or else the
     * first of two that do; null when neither gets there.
     */
    static Click finish(Transmission.Free g, int[] end, int hop, double x, double y, double z, float yaw, float pitch,
                        double range, BiPredicate<Float, Float> allowed) {
        Click best = null;
        double bestScore = Double.MAX_VALUE;
        for (float[] aim : endAims(end, x, y, z, range)) {
            int[] l = allowed.test(aim[0], aim[1]) ? last(g, end, x, y, z, aim[0], aim[1], range) : null;
            double score = l == null ? Double.MAX_VALUE : (Math.abs(wrap(aim[0] - yaw)) + Math.abs(aim[1] - pitch)) * 0.01
                    + Math.hypot(l[0] - end[0], l[2] - end[2]);
            if (score < bestScore) {
                bestScore = score;
                best = new Click(aim[0], aim[1], l, hop);
            }
        }
        if (best != null) {
            return best;
        }
        java.util.Map<Long, Boolean> tried = new java.util.HashMap<>();
        for (int aimYaw = -180; aimYaw < 180; aimYaw += 15) {
            for (int aimPitch = -88; aimPitch <= 60; aimPitch += 6) {
                double turn = Math.abs(wrap(aimYaw - yaw)) + Math.abs(aimPitch - pitch);
                if (turn >= bestScore || !allowed.test((float) aimYaw, (float) aimPitch)) {
                    continue;
                }
                int[] l = first(g, end, x, y, z, aimYaw, aimPitch, range, tried);
                if (l != null) {
                    bestScore = turn;
                    best = new Click(aimYaw, aimPitch, l, Math.max(0, hop - 1));
                }
            }
        }
        return best;
    }

    /** Aims worth trying for the last click: at the end from just above its floor, and over it at full range. */
    private static float[][] endAims(int[] end, double x, double y, double z, double range) {
        double tx = end[0] + 0.5 - x, tz = end[2] + 0.5 - z, flat = Math.hypot(tx, tz);
        float yaw = (float) Math.toDegrees(Math.atan2(-tx, tz));
        float over = (float) -Math.toDegrees(Math.acos(Math.min(1, flat / range)));
        float[][] out = new float[12][];
        for (int i = 0; i < 4; i++) {
            float pitch = i == 3 ? over : (float) -Math.toDegrees(Math.atan2(end[1] + 0.2 + i * 0.6 - y, flat));
            for (int k = 0; k < 3; k++) {
                out[i * 3 + k] = new float[] {yaw + (k == 0 ? 0 : k == 1 ? -6 : 6), Math.clamp(pitch, -89f, 89f)};
            }
        }
        return out;
    }

    private static int[] last(Transmission.Free g, int[] end, double x, double y, double z, float yaw, float pitch, double range) {
        double[] d = Transmission.dir(yaw, pitch);
        int[] l = Transmission.hop(g, x, y, z, d, range);
        if (Math.abs(l[0] - end[0]) > 1 || Math.abs(l[2] - end[2]) > 1 || l[1] < end[1] - 1
                || Math.abs(groundBelow(g, l[0], l[1], l[2]) - end[1]) > 1) {
            return null; // not over the floor, or falls past it
        }
        return clear(g, x, y, z, d, l) ? l : null;
    }

    private static int[] first(Transmission.Free g, int[] end, double x, double y, double z, float yaw, float pitch,
                               double range, java.util.Map<Long, Boolean> tried) {
        double[] d = Transmission.dir(yaw, pitch);
        int[] l = Transmission.hop(g, x, y, z, d, range);
        double nx = l[0] + 0.5, nz = l[2] + 0.5;
        double ny = l[1] - TravelClock.fallen(g, l[0], l[1], l[2],
                TravelClock.angle(d, TravelClock.unit(end[0] - l[0], end[1] - l[1], end[2] - l[2])), 0);
        if (Math.sqrt(sq(end[0] - l[0]) + sq(end[1] - l[1]) + sq(end[2] - l[2])) > range + 1) {
            return null;
        }
        boolean on = tried.computeIfAbsent(net.minecraft.core.BlockPos.asLong(l[0], l[1], l[2]), k -> {
            for (float[] aim : endAims(end, nx, ny, nz, range)) {
                if (last(g, end, nx, ny, nz, aim[0], aim[1], range) != null) {
                    return true;
                }
            }
            return false;
        });
        return on && clear(g, x, y, z, d, l) ? l : null;
    }

    private static boolean clear(Transmission.Free g, double x, double y, double z, double[] d, int[] l) {
        double travel = Transmission.travel(x, y, z, l);
        return travel >= SHORTEST && Transmission.roomy(g, x, y, z, d, travel - 0.5, Transmission.MARGIN);
    }

    /** The feet height a fall from (x, y, z) ends at (40 blocks down at most), or Integer.MIN_VALUE. */
    static int groundBelow(Transmission.Free g, int x, int y, int z) {
        for (int fy = y; fy > y - 40; fy--) {
            if (!g.free(x, fy - 1, z)) {
                return fy;
            }
        }
        return Integer.MIN_VALUE;
    }

    /** How a flight went in the model; {@code fell}: ticks spent falling to a floor to click on from. */
    record Flown(boolean landed, int clicks, List<int[]> landings, int fell) {
    }

    /**
     * Flies the whole flight from feet position (x, y, z), each click but the first aimed from where the player has fallen to by the
     * time the camera is there, {@code late} ticks off.
     */
    static Flown fly(Transmission.Free g, PathNode flight, double x, double y, double z, double range, int late) {
        List<int[]> at = new java.util.ArrayList<>();
        int made = 0;
        int fell = 0;
        float yaw = flight.yaw();
        float pitch = flight.pitch();
        for (int i = 0; i < flight.hops() + 4; i++) {
            Click c;
            if (i == 0) {
                c = next(g, flight, made, x, y, z, yaw, pitch, range, ANY);
            } else {
                double[] came = Transmission.dir(yaw, pitch);
                double ax = x;
                double ay = y;
                double az = z;
                c = aim(g, flight, made, (yw, pt) -> new double[] {ax, ay - fallen(g, ax, ay, az, came, yw, pt, 0), az},
                        x, y, z, yaw, pitch, range, ANY);
                if (c != null) {
                    y -= fallen(g, x, y, z, came, c.yaw(), c.pitch(), late);
                    Click same = good(g, flight, made, x, y, z, c.yaw(), c.pitch(), range);
                    c = same != null ? same : next(g, flight, made, x, y, z, c.yaw(), c.pitch(), range, ANY);
                }
            }
            if (c == null) {
                int floor = groundBelow(g, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
                c = floor == Integer.MIN_VALUE ? null : next(g, flight, made, x, floor, z, yaw, pitch, range, ANY);
                if (c == null) {
                    break;
                }
                fell += PathSettings.fallTicks(Math.max(0, y - floor));
            }
            int[] l = c.landing();
            at.add(l);
            if (over(g, flight, l[0], l[1], l[2])) {
                return new Flown(true, at.size(), at, fell);
            }
            made = Math.max(c.hop() + 1, made);
            made = Math.min(made, flight.via().size() - 1);
            yaw = c.yaw();
            pitch = c.pitch();
            x = l[0] + 0.5;
            y = l[1];
            z = l[2] + 0.5;
        }
        return new Flown(false, at.size(), at, fell);
    }

    private static double fallen(Transmission.Free g, double x, double y, double z, double[] came, float yaw, float pitch, int late) {
        return TravelClock.fallen(g, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z),
                TravelClock.angle(came, Transmission.dir(yaw, pitch)), late);
    }

    static float wrap(float deg) {
        return net.minecraft.util.Mth.wrapDegrees(deg);
    }

    private static double sq(double v) {
        return v * v;
    }
}
