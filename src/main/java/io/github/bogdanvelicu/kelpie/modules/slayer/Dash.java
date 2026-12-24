package io.github.bogdanvelicu.kelpie.modules.slayer;

import net.minecraft.world.phys.Vec3;

/**
 * The way to a beacon while the beams turn: tries a good number of ways (straight, after waiting between two beams, round
 * the boss) by going along each in thought, with a jump where one helps, and takes the soonest of those that no beam
 * touches. Asked again every tick, it follows what really happens.
 */
final class Dash {
    /** Waits (ticks) between two beams before setting off. */
    private static final int[] WAITS = {0, 6, 12, 20, 30, 40, 55, 70};
    /** Ways round the boss: turns (degrees) from where the player is and distances (blocks). */
    private static final double[] TURNS = {-120, -80, -40, 0, 40, 80, 120};
    private static final double[] ROUNDS = {4, 6.5, 10};
    /** Shares of the speed: turning, slopes and the eight directions of the keys take some. */
    private static final double[] PACES = {1, 0.8, 1.15};
    /** Ticks a way is looked at, and those at the beacon until it is seen to be gone. */
    private static final int LONGEST = 130;
    private static final int THERE = 4;
    /** A tick with less to spare over or beside a beam than there should be. */
    private static final double NEARLY = 12;
    /** A tick in a beam counts like this many ticks of way. */
    private static final double TOUCHED = 1_000;
    /** Feet higher (blocks) than this over a beacon have not reached it yet. */
    private static final double REACH = 1;
    /** And one this near (blocks) to a beam like so many: nothing goes exactly as thought. */
    private static final double CLOSE = 1.5;
    private static final double TIGHT = 30;
    /** Being late is as bad as it gets. */
    private static final double LATE = 1_000_000;

    /** Nearer (blocks) than this there is no way to look for, and the ticks left when nothing is urgent. */
    static final double NEAR = 0.6;
    static final double NO_HURRY = 1_000;

    /**
     * Where to go this tick, and whether to jump.
     *
     * @param cost ticks until there, and a lot more for each in a beam and for being late: for comparing ways
     */
    record Way(Vec3 goal, boolean jump, double cost) {
    }

    /**
     * What {@code hop} and the way on from its end cost, like {@link Way#cost}: until it is made the player stands still.
     * The worse of making it when expected and a little sooner, as the camera may be there before.
     */
    static double hop(Beams beams, Fight.Me me, Fight.Hop hop, Vec3 to, double left, long tick, Fight.Ground ground) {
        double cost = made(beams, me, hop, to, left, tick, ground);
        int sooner = hop.ticks() - Brain.SWING_EASE;
        return sooner <= 0 ? cost : Math.max(cost, made(beams, me, new Fight.Hop(hop.yaw(), hop.pitch(), hop.end(), sooner), to, left, tick, ground));
    }

    private static double made(Beams beams, Fight.Me me, Fight.Hop hop, Vec3 to, double left, long tick, Fight.Ground ground) {
        Dash d = new Dash(beams, me, to, left, tick);
        Body b = d.new Body(new Vec3(me.pos().x, 0, me.pos().z), me.velocity(), Math.max(0, me.pos().y - beams.floor()), !me.onGround());
        double cost = hop.ticks();
        for (int t = 1; t <= hop.ticks(); t++) {
            b.step(b.at);
            cost += beams.threatens(b.feet(), tick + t, Beams.TOUCH) ? TOUCHED : beams.threatens(b.feet(), tick + t, Beams.WIDE, d.high) ? NEARLY : 0;
        }
        Fight.Me there = new Fight.Me(hop.end(), Vec3.ZERO, me.eye(), me.look(), me.health(), me.speed(), me.boost(), me.room(), true,
                me.range(), me.orbit());
        return cost + find(beams, there, to, left - hop.ticks(), tick + hop.ticks(), ground).cost;
    }

    private final Beams beams;
    private final Fight.Me me;
    private final Vec3 to;
    private final double left;
    private final long tick;
    private final double[] jump;
    /** Where to steer until the feet are down for the first time, or null. */
    private Vec3 land;
    /** How high (blocks) the beams are taken to be. */
    private final double high;

    private double best = Double.MAX_VALUE;
    private double speed;
    private Way begun;
    private Way way;

    private Dash(Beams beams, Fight.Me me, Vec3 to, double left, long tick) {
        this.beams = beams;
        this.me = me;
        this.to = to;
        this.left = left;
        this.tick = tick;
        this.jump = Leap.clears(me.boost(), me.room()) ? Leap.heights(me.boost()) : null;
        this.high = Leap.height(me.boost());
    }

    static Way find(Beams beams, Fight.Me me, Vec3 to, double left, long tick, Fight.Ground ground) {
        return find(beams, me, to, left, tick, ground, null);
    }

    /** @param land where a jump that was begun already is to come down, or null: it may go on there first */
    static Way find(Beams beams, Fight.Me me, Vec3 to, double left, long tick, Fight.Ground ground, Vec3 land) {
        Dash d = new Dash(beams, me, to, left, tick);
        if (!me.onGround()) {
            for (Vec3 l : new Vec3[]{land, me.pos()}) {
                d.land = l;
                if (l != null) {
                    d.go(0, null);
                }
            }
            d.land = null;
        }
        for (int wait : WAITS) {
            d.go(wait, null);
        }
        if (d.best >= d.left) {
            double from = beams.bearing(me.pos());
            for (double r : ROUNDS) {
                for (double turn : TURNS) {
                    Vec3 via = beams.point(from + turn, r);
                    if (ground.stand(via)) {
                        d.go(0, via);
                        d.go(20, via);
                    }
                }
            }
        }
        return new Way(d.way.goal, d.way.jump, d.best);
    }

    /**
     * Where a jump at the next tick on to {@code to} takes the player: by ticks from now, as if on the floor all the time.
     *
     * @param steers whether they press on in the air, or let themselves be carried
     */
    static java.util.function.IntFunction<Vec3> jump(Beams beams, Fight.Me me, Vec3 to, int ticks, boolean steers) {
        Dash d = new Dash(beams, me, to, NO_HURRY, 0);
        d.speed = me.speed();
        Body b = d.new Body(new Vec3(me.pos().x, 0, me.pos().z), me.velocity(), 0, false);
        b.leave(Leap.heights(me.boost())[0]);
        Vec3[] out = new Vec3[ticks + 1];
        out[0] = new Vec3(me.pos().x, beams.floor(), me.pos().z);
        for (int t = 1; t <= ticks; t++) {
            b.step(b.air && t > 1 && !steers ? b.at : to);
            out[t] = b.at.add(0, beams.floor(), 0);
        }
        return t -> out[Math.min(t, ticks)];
    }

    /** Ticks after coming down in which no beam should reach the player either. */
    private static final int LANDED = 4;
    /** Half the width of a beam with so much beside it that being wrong about the flight does not matter. */
    private static final double ROOMY = 1.2;
    /** What a tick with only that much beside it counts, less than {@link #NEARLY} in all; and each block nearer the boss than that, where beams take longest to pass. */
    private static final double BESIDE = 0.1;
    private static final double INWARD = 0.05;
    private static final double NEAREST = 5.5;
    /** How far (blocks) off somewhere to steer for in the air is: further than anyone gets. */
    private static final double AWAY = 6;

    /**
     * Where to steer for while in the air: {@code land}, unless a beam would touch the player on the way there and less
     * elsewhere.
     *
     * @param hurry whether only a touch is reason enough, not a near miss
     */
    static Vec3 steer(Beams beams, Fight.Me me, Vec3 land, long tick, boolean hurry) {
        Dash d = new Dash(beams, me, land, NO_HURRY, tick);
        d.speed = me.speed();
        double least = d.flight(land);
        Vec3 out = land;
        if (least < (hurry ? TOUCHED : NEARLY)) {
            return land;
        }
        for (int i = -1; i < 16 && least > 0; i++) {
            double a = Math.toRadians(22.5 * i);
            Vec3 to = i < 0 ? me.pos() : me.pos().add(Math.cos(a) * AWAY, 0, Math.sin(a) * AWAY);
            double cost = d.flight(to);
            if (cost < least) {
                least = cost;
                out = new Vec3(to.x, beams.floor(), to.z);
            }
        }
        return out;
    }

    private double flight(Vec3 to) {
        Body b = new Body(new Vec3(me.pos().x, 0, me.pos().z), me.velocity(), Math.max(0, me.pos().y - beams.floor()), true);
        double cost = 0;
        int down = 0;
        for (int t = 1; t < LONGEST && down < LANDED; t++) {
            b.step(b.air ? to : b.at);
            down += b.air ? 0 : 1;
            cost += beams.threatens(b.feet(), tick + t, Beams.TOUCH) ? TOUCHED : beams.threatens(b.feet(), tick + t, Beams.WIDE, high) ? NEARLY
                    : beams.threatens(b.feet(), tick + t, ROOMY, high) ? BESIDE : 0;
            cost += INWARD * Math.max(0, NEAREST - beams.distance(b.at));
        }
        return cost;
    }

    private Vec3 gap(Vec3 p, long tick) {
        return Brain.between(beams, me, p, tick + 2);
    }

    /** Judges a way by its worse outcome: a little slower or faster than thought. */
    private void go(int wait, Vec3 via) {
        double cost = 0;
        Way first = null;
        for (double pace : PACES) {
            speed = me.speed() * pace;
            cost = Math.max(cost, walk(wait, via));
            first = first == null ? begun : first;
            if (cost >= best) {
                return;
            }
        }
        best = cost;
        way = first;
    }

    private double walk(int wait, Vec3 via) {
        Vec3 first = null;
        boolean jumps = false;
        Body b = new Body(new Vec3(me.pos().x, 0, me.pos().z), me.velocity(), Math.max(0, me.pos().y - beams.floor()), !me.onGround());
        boolean passed = via == null;
        boolean flies = land != null;
        double cost = 0;
        int there = 0;
        for (int t = 0; t < LONGEST && there < THERE && cost < best; t++) {
            Vec3 p = b.at;
            if (!passed && flat(p, via) < 0.8) {
                passed = true;
            }
            flies &= b.air;
            Vec3 goal = flies ? land : t < wait ? gap(p, tick + t) : passed ? to : via;
            first = first == null ? goal : first;
            if (jump != null && !b.air && beams.on(tick + t + jump.length / 2)) {
                if (helps(b, goal, tick + t)) {
                    b.leave(jump[0]);
                    jumps |= t == 0;
                }
            }
            b.step(goal);
            p = b.at;
            Vec3 feet = b.feet();
            if (beams.threatens(feet, tick + t + 1, Beams.WIDE, high)) {
                cost += beams.threatens(feet, tick + t + 1, Beams.TOUCH) ? TOUCHED : NEARLY;
            } else if (!beams.over(feet) && beams.on(tick + t + 1) && beams.gapTo(feet, tick + t + 1) < CLOSE) {
                cost += TIGHT;
            }
            if (passed && t >= wait && flat(p, to) < Brain.BESIDE && b.up < REACH) {
                there++;
                cost += there == 1 ? t + (t > left ? LATE : 0) : 0;
            }
        }
        if (there == 0) {
            cost += LATE + flat(b.at, to);
        }
        begun = new Way(first, jumps && me.onGround(), 0);
        return cost;
    }

    /** Whether a beam would reach the player on the ground about as soon as a jump is over them, and none during the jump. */
    private boolean helps(Body b, Vec3 goal, long tick) {
        int up = 1;
        while (jump[up - 1] <= high + Leap.SPARE) {
            up++;
        }
        Body walks = new Body(b);
        boolean hit = false;
        for (int n = 1; n <= up + 5 && !hit; n++) {
            walks.step(goal);
            hit = beams.threatens(walks.feet(), tick + n);
        }
        if (!hit) {
            return false;
        }
        Body jumps = new Body(b);
        jumps.leave(jump[0]);
        for (int n = 1; jumps.air; n++) {
            jumps.step(goal);
            if (beams.threatens(jumps.feet(), tick + n, Beams.WIDE, high)) {
                return false;
            }
        }
        return true;
    }

    /** The player in thought: quick on the ground, hardly to be steered in the air. */
    private final class Body {
        /** On the ground speed settles within a few ticks; in the air it is kept, and only little is added. */
        private static final double GRIP = 0.546;
        private static final double DRAG = 0.91;
        private static final double PUSH = 0.026;
        /** The speed (blocks a tick) at the start for each block such a flight goes. */
        private static final double CARRIES = 0.1;
        /** A jump while sprinting pushes forward; not every one is. */
        private static final double LEAP = 0.15;

        Vec3 at;
        double vx;
        double vz;
        double up;
        double rise;
        boolean air;
        /** Leaves the ground this tick, still pushing off from it. */
        private boolean leaves;

        Body(Vec3 at, Vec3 velocity, double up, boolean air) {
            this.at = at;
            this.vx = velocity.x;
            this.vz = velocity.z;
            this.up = up;
            this.air = air;
            this.rise = air ? velocity.y : 0;
        }

        Body(Body b) {
            at = b.at;
            vx = b.vx;
            vz = b.vz;
            up = b.up;
            rise = b.rise;
            air = b.air;
            leaves = b.leaves;
        }

        void leave(double speed) {
            air = true;
            leaves = true;
            rise = speed;
        }

        void step(Vec3 goal) {
            double way = flat(at, goal);
            double keep = air && !leaves ? DRAG : GRIP;
            double push = Math.min(!air ? speed * (1 - GRIP) : leaves ? speed * (1 - GRIP) + (runs(goal, way) ? LEAP : 0) : PUSH, way);
            if (leaves) { // the keys are chosen by where it comes down: no harder a push than it takes to get there
                double wantX = (goal.x - at.x) * CARRIES - vx * keep;
                double wantZ = (goal.z - at.z) * CARRIES - vz * keep;
                double share = Math.min(1, push / Math.max(1e-6, Math.hypot(wantX, wantZ)));
                vx = vx * keep + wantX * share;
                vz = vz * keep + wantZ * share;
            } else {
                vx = vx * keep + (way < 0.01 ? 0 : (goal.x - at.x) / way * push);
                vz = vz * keep + (way < 0.01 ? 0 : (goal.z - at.z) / way * push);
            }
            leaves = false;
            at = at.add(vx, 0, vz);
            if (air) {
                up += rise;
                rise = (rise - 0.08) * 0.98;
                if (up <= 0) {
                    up = 0;
                    air = false;
                }
            }
        }

        /** Whether it is already on its way there: right after turning round nobody sprints yet. */
        private boolean runs(Vec3 goal, double way) {
            return way > 0.01 && (vx * (goal.x - at.x) + vz * (goal.z - at.z)) / way > speed / 3;
        }

        Vec3 feet() {
            return at.add(0, beams.floor() + up, 0);
        }
    }

    private static double flat(Vec3 a, Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }
}
