package io.github.bogdanvelicu.kelpie.util.path;

import java.util.List;

/**
 * How long a path takes, in ticks: running at the player's own speed with what corners, walls, jumps and drops add
 * (fitted on the movement simulator over real Dwarven Mines routes), and flights hop by hop with the turns between
 * them, the fall and the wait for mana (fitted on recorded clicks). The planner compares whole plans with it.
 */
final class TravelClock {
    /** Ticks lost to a 90 degree corner at full speed (1.12 blocks a tick); less when slower. */
    static final double CORNER = 3;
    /** Ticks from running to the first click: the item in hand, the aim. */
    static final double TAKE_OFF = 4;
    /** Ticks from touching down to walking on. */
    static final double LANDING = 3;
    /** Ticks from running to an Etherwarp's click: the item, sneaking, an aim that has to be exact. */
    static final double WARP_AIM = 9;
    /** Extra ticks a turn between two clicks takes, per degree and at most. */
    static final double BEND = 0.16;
    static final double MAX_BEND = 7;
    /** Ticks to get up to speed from standing, per block a tick of speed. */
    static final double SPEED_UP = 6;

    /**
     * Ticks a climb of two blocks and more takes beyond its jump: braking and lining up under the ledge (5, in the
     * simulator), and the tries that miss it. Of 246 recorded ones a third were given up, after 50 ticks on average,
     * against a sixth of the plain steps; and those made took 4 ticks longer on average than most of them did.
     */
    static final double TALL_CLIMB = 13;
    /** The same for a jump up one block or over a gap. */
    static final double LOW_CLIMB = 1;
    static final double GAP = 4;
    /** Ticks a drop of two blocks and more takes beyond the fall; one block down, run off without stopping, takes 3 in all. */
    static final double DROP = 4;
    static final double LOW_DROP = 3;
    /** Ticks a step up takes. */
    static final double STEP = 1;

    /**
     * What turning right round costs beyond its time when plans are compared, in ticks: a player goes round by another way
     * rather than fly back over where they came from, and a plan that does looks lost.
     */
    static final double TURN_BACK = 24;
    /** Up to this many degrees a change of direction is just a bend. */
    static final double TURN_FREE = 75;

    private TravelClock() {
    }

    /** The price ({@link #TURN_BACK}) of going on along (bx, bz) after coming along (ax, az). */
    static double turnBack(double ax, double az, double bx, double bz) {
        double len = Math.hypot(ax, az) * Math.hypot(bx, bz);
        if (len < 1e-6) {
            return 0;
        }
        double turn = Math.toDegrees(Math.acos(Math.clamp((ax * bx + az * bz) / len, -1.0, 1.0)));
        return Math.max(0, turn - TURN_FREE) / (180 - TURN_FREE) * TURN_BACK;
    }

    /** All a plan's {@link #turnBack turning back} at its teleports: on taking off, between hops and on landing. */
    static double turningBack(List<PathNode> path) {
        double sum = 0;
        double[] came = null;
        boolean landed = false;
        for (int i = 1; i < path.size(); i++) {
            PathNode a = path.get(i - 1);
            PathNode b = path.get(i);
            if (b.teleport()) {
                for (PathNode.Hop h : b.via()) {
                    double[] look = Transmission.dir(h.yaw(), 0);
                    sum += came == null ? 0 : turnBack(came[0], came[2], look[0], look[2]);
                    came = look;
                }
                landed = true;
                continue;
            }
            double[] way = {b.x() - a.x(), 0, b.z() - a.z()};
            if (way[0] == 0 && way[2] == 0) {
                continue;
            }
            sum += landed && came != null ? turnBack(came[0], came[2], way[0], way[2]) : 0;
            landed = false;
            came = way;
        }
        return sum;
    }

    // What a move takes besides the run over its blocks: from the simulator (stepping, climbing and dropping 1 to 9 blocks at
    // 0.1 to 0.4 speed, with and without Jump Boost VI) and recorded walks. The same at any speed, so more blocks of a
    // fast run. The search and the clock both use these.

    /** Ticks a jump onto a ledge {@code rise} blocks up adds. */
    static double climb(PathSettings s, int rise) {
        return PathSettings.jumpTicks(s.jumpAmplifier, rise) + (rise > 1 ? TALL_CLIMB : LOW_CLIMB);
    }

    /** Ticks a jump over a one-block gap adds: the time in the air is long with Jump Boost, the two blocks are run in it. */
    static double gap(PathSettings s) {
        return Math.max(0, PathSettings.jumpTicks(s.jumpAmplifier, 0) - 2 / s.runSpeed) + GAP;
    }

    /** Ticks a drop of {@code fall} blocks adds. */
    static double drop(int fall) {
        return fall > 1 ? PathSettings.fallTicks(fall) + DROP : LOW_DROP;
    }

    /** What a path takes. {@code run} is the part on foot, without the allowance; {@code manaWait} the wait for mana. */
    record Time(double ticks, double run, double manaWait, int hops) {
    }

    /** Extra ticks for turning the camera {@code degrees} between two clicks. */
    static double bend(double degrees) {
        return Math.min(MAX_BEND, BEND * degrees);
    }

    /** Ticks between arriving from one hop and clicking the next one straight on: the rest of a hop's time it is on its way. */
    private static final int AIR_TICKS = 4;

    /**
     * Blocks the player falls from {@code y} feet over block (x, z) before the next click goes, when the camera turns
     * {@code degrees} for it (and {@code late} ticks later than usual); a floor on the way stops it.
     */
    static double fallen(Transmission.Free free, int x, int y, int z, double degrees, int late) {
        int ticks = Math.max(1, AIR_TICKS + (int) Math.round(bend(degrees)) + late);
        double v = 0;
        double fall = 0;
        for (int t = 0; t < ticks; t++) {
            v = (v - 0.08) * 0.98;
            fall -= v;
        }
        for (int d = 0; d < fall; d++) {
            if (!free.free(x, y - 1 - d, z)) {
                return d;
            }
        }
        return fall;
    }

    /** Degrees between two look directions. */
    static double angle(double[] a, double[] b) {
        return Math.toDegrees(Math.acos(Math.clamp(a[0] * b[0] + a[1] * b[1] + a[2] * b[2], -1.0, 1.0)));
    }

    static Time time(Pathfinder.Grid g, List<PathNode> path) {
        PathSettings s = g.s;
        double v = s.runSpeed;
        double run = SPEED_UP * v;
        double air = 0;
        double wait = 0;
        double mana = s.manaSpare;
        double since = 0; // ticks at the last hop, for the mana that came back
        int hops = 0;
        double[] heading = null;
        for (int i = 1; i < path.size(); i++) {
            PathNode a = path.get(i - 1);
            PathNode b = path.get(i);
            double d = Math.hypot(b.x() - a.x(), b.z() - a.z());
            if (b.move() == PathNode.Move.WARP) {
                double[] look = Transmission.dir(b.yaw(), b.pitch());
                air += WARP_AIM + (heading == null ? 0 : bend(angle(heading, flat(look)))) + s.hopTicks;
                double now = run * s.runAllowance + air + wait;
                mana = Math.min(s.manaMost, mana + (now - since) * s.manaPerTick);
                since = now;
                if (mana < s.warpMana) {
                    double w = s.manaPerTick <= 0 ? 10_000 : (s.warpMana - mana) / s.manaPerTick;
                    wait += w;
                    since += w;
                    mana = s.warpMana;
                }
                mana -= s.warpMana;
                hops++;
                air += LANDING;
                run += SPEED_UP * v / 2;
                heading = flat(look);
                continue;
            }
            if (b.move() == PathNode.Move.FLIGHT) {
                double[] look = Transmission.dir(b.yaw(), b.pitch());
                air += TAKE_OFF + (heading == null ? 0 : bend(angle(heading, flat(look))) / 2);
                for (int k = 0; k < b.hops(); k++) {
                    PathNode.Hop to = k < b.via().size() ? b.via().get(k) : null;
                    double[] next = to == null ? look : Transmission.dir(to.yaw(), to.pitch());
                    air += s.hopTicks + bend(angle(look, next));
                    look = next;
                    double now = run * s.runAllowance + air + wait;
                    mana = Math.min(s.manaMost, mana + (now - since) * s.manaPerTick);
                    since = now;
                    if (mana < s.flightMana) {
                        double w = s.manaPerTick <= 0 ? 10_000 : (s.flightMana - mana) / s.manaPerTick;
                        wait += w;
                        since += w;
                        mana = s.flightMana;
                    }
                    mana -= s.flightMana;
                    hops++;
                }
                int top = b.via().isEmpty() ? b.y() : b.via().getLast().y();
                air += PathSettings.fallTicks(Math.max(0, top - b.y())) + LANDING;
                run += SPEED_UP * v / 2;
                heading = flat(look);
                continue;
            }
            double ticks = d / v + 0.6 * beside(g, a, b, d) / v;
            int rise = b.y() - a.y();
            switch (b.move()) {
                case ASCEND -> ticks += climb(s, Math.max(1, rise));
                case GAP_JUMP -> ticks += gap(s);
                case DESCEND -> ticks += drop(Math.max(1, -rise));
                case STEP -> ticks += STEP;
                case SWIM_UP, SWIM_DOWN -> ticks = 8;
                default -> {
                }
            }
            ticks += g.penalty(b.x(), b.y(), b.z()) / v;
            if (d > 0) {
                double[] h = {(b.x() - a.x()) / d, 0, (b.z() - a.z()) / d};
                if (heading != null) {
                    ticks += CORNER * angle(heading, h) / 90 * Math.min(1, v / 1.12);
                }
                heading = h;
            }
            run += ticks;
        }
        return new Time(run * s.runAllowance + air + wait, run, wait, hops);
    }

    private static double beside(Pathfinder.Grid g, PathNode a, PathNode b, double d) {
        return a.y() == b.y() ? g.lineCost(a, b) - d : d * g.closeness(b.x(), b.y(), b.z());
    }

    private static double[] flat(double[] look) {
        double h = Math.hypot(look[0], look[2]);
        return h < 1e-6 ? new double[] {0, 0, 1} : new double[] {look[0] / h, 0, look[2] / h};
    }

    static double[] unit(double x, double y, double z) {
        double l = Math.sqrt(x * x + y * y + z * z);
        return l < 1e-9 ? new double[] {0, 0, 1} : new double[] {x / l, y / l, z / l};
    }
}
