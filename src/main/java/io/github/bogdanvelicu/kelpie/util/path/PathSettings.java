package io.github.bogdanvelicu.kelpie.util.path;

/**
 * Movement rules, costs and limits for one search. Mutable fluent builder; {@link Pathfinder} copies it
 * before searching, so callers may reuse/modify an instance afterwards.
 *
 * <p>Every cost is time, counted in <b>blocks run</b>: what one block of straight running takes at {@link #runSpeed}, the
 * player's own speed. A cost known in ticks (a jump's air time, a teleport) is turned into it with {@link #blocks}, so a
 * fast player takes the way round where a slow one jumps or teleports.
 */
public final class PathSettings {
    /** How high a player steps up without a jump (blocks), with nothing that raises it. */
    public static final float STEP_HEIGHT = 0.6F;

    /** Highest drop (blocks) the path may take in one step. */
    public int maxFall = 3;
    /** Drops up to this deep are taken too, damage or not: the player is somewhere nothing else leads out of. 0 = not. */
    int escapeFall;
    /** Highest ledge (blocks) the path may jump up onto in one step; see {@link #applyJumpBoost}. */
    public int maxJump = 1;
    /** Raise {@link #maxJump}/{@link #maxFall} to the player's Jump Boost when a walk searches (default on). */
    public boolean useJumpBoost = true;
    /** Highest rise (blocks) walked up without a jump; a walk sets it to the player's own when it searches. */
    public float stepHeight = STEP_HEIGHT;
    /** Allow diagonal steps (only when both side cells are clear, so corners are never cut). */
    public boolean allowDiagonal = true;
    /** Allow sprint-jumping across one-block gaps on the same level. */
    public boolean allowGapJumps = true;
    /** Allow swimming through water. */
    public boolean allowWater = true;
    /** Lava is never entered unless this is set (then it costs {@link #lavaPenalty}). */
    public boolean allowLava = false;
    public double waterPenalty = 3.0;
    public double lavaPenalty = 200.0;
    /** Extra cost of a node touching a {@link BlockClass#DANGER} block (fire, magma, cactus, …). */
    public double dangerPenalty = 10.0;
    /**
     * Extra cost of each block walked right beside a wall or a drop, less up to three blocks away
     * ({@link Pathfinder.Grid#closeness}): the route keeps to the middle of a corridor, as a player does. 0 = shortest.
     */
    public double wallPenalty = 1.0;
    public double jumpPenalty = 0.6;
    public double fallPenaltyPerBlock = 0.25;
    /** Give up after expanding this many nodes. */
    public int maxNodes = 150_000;
    /** Give up after this many milliseconds of search. */
    public long timeoutMs = 2_000;
    /** When a limit is hit, return the path to the explored node closest to the goal instead of failing. */
    public boolean allowPartial = true;
    /** Blocks of padding around the start/goal box that the search may use (at least; long routes get more). */
    public int horizontalMargin = 24;
    public int verticalMargin = 12;
    /** Hard cap on the search region's horizontal half-size around the start. */
    public int maxRange = 400;
    /** Weight on the heuristic (1 = optimal A*, higher = faster but less optimal). */
    public double heuristicWeight = 1.15;
    /**
     * Let the walk teleport with a teleport item on the hotbar where that is faster than running ({@link TravelPlanner}):
     * Instant Transmission flights, across gaps too, and Etherwarp shortcuts. Off = on foot only.
     */
    public boolean teleport = false;
    /** An Etherwarp must save at least this much running (blocks) beyond its own cost. */
    public double teleportMinSaving = 6.0;
    /** Mana kept back: a teleport is skipped when it would leave less than this. */
    public int manaReserve = 0;
    /** Jump Boost amplifier the costs assume ({@code -1} = none); set by {@link #applyJumpBoost}. */
    public int jumpAmplifier = -1;
    /** {@link #maxJump} and {@link #maxFall} without Jump Boost, once {@link #applyJumpBoost} raised them; -1 before. */
    private int plainJump = -1;
    private int plainFall = -1;
    /** Blocks a tick the player runs on open ground, sprinting; a walk sets it to the player's own when it searches. */
    public double runSpeed = BLOCKS_PER_TICK;
    /** How much longer than {@link TravelClock} says this player's runs take ({@link TravelPace}); 1 = as it says. */
    public double runAllowance = 1;
    /** Ticks from one Instant Transmission click to the next in a flight, straight on ({@link TravelPace}). */
    public double hopTicks = TravelPace.HOP_TICKS;
    /** Instant Transmission range (blocks) for {@link PathNode.Move#FLIGHT} moves; 0 = no flights. */
    public int flightRange = 0;
    /** Mana per hop. */
    public double flightMana = 0;
    /** Etherwarp reach (blocks) for {@link PathNode.Move#WARP} moves, 0 = none, and the mana one takes. */
    public int warpRange = 0;
    public double warpMana = 0;
    /** Floors (feet blocks) an Etherwarp did not get to: not tried again on this walk. */
    public it.unimi.dsi.fastutil.longs.LongOpenHashSet noWarp = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    /** Mana the plan may spend at once, and what comes back per tick: a hop beyond both costs the wait for its mana. */
    public double manaSpare = Double.MAX_VALUE;
    public double manaPerTick = 0;
    /** The most mana there can be to spend at once: a flight that needs more is never planned. */
    public double manaMost = Double.MAX_VALUE;
    /** Highest fall (blocks) after a flight. */
    public int flightMaxFall = 40;

    public PathSettings maxFall(int v) {
        maxFall = Math.max(0, v);
        return this;
    }

    public PathSettings allowDiagonal(boolean v) {
        allowDiagonal = v;
        return this;
    }

    public PathSettings allowGapJumps(boolean v) {
        allowGapJumps = v;
        return this;
    }

    public PathSettings allowWater(boolean v) {
        allowWater = v;
        return this;
    }

    public PathSettings allowLava(boolean v) {
        allowLava = v;
        return this;
    }

    public PathSettings waterPenalty(double v) {
        waterPenalty = v;
        return this;
    }

    public PathSettings dangerPenalty(double v) {
        dangerPenalty = v;
        return this;
    }

    public PathSettings wallPenalty(double v) {
        wallPenalty = Math.max(0, v);
        return this;
    }

    public PathSettings maxNodes(int v) {
        maxNodes = Math.max(100, v);
        return this;
    }

    public PathSettings timeoutMs(long v) {
        timeoutMs = Math.max(10, v);
        return this;
    }

    public PathSettings allowPartial(boolean v) {
        allowPartial = v;
        return this;
    }

    public PathSettings maxJump(int v) {
        maxJump = Math.max(1, v);
        return this;
    }

    public PathSettings stepHeight(float v) {
        stepHeight = v;
        return this;
    }

    public PathSettings useJumpBoost(boolean v) {
        useJumpBoost = v;
        return this;
    }

    /**
     * Peak jump height (blocks) with Jump Boost {@code amplifier} ({@code -1} = none), from vanilla physics:
     * initial speed 0.42 + 0.1 per level, then {@code v = (v - 0.08) * 0.98} per tick. None 1.25, I 1.84,
     * II 2.52, III 3.29, IV 4.15, V 5.10, VI 6.13.
     */
    public static double jumpPeak(int amplifier) {
        double v = 0.42 + 0.1 * (amplifier + 1);
        double y = 0;
        double peak = 0;
        for (int i = 0; i < 60 && v > 0; i++) {
            y += v;
            peak = Math.max(peak, y);
            v = (v - 0.08) * 0.98;
        }
        return peak;
    }

    /**
     * Allow the ledges and drops Jump Boost {@code amplifier} makes possible: ledges up to the peak height minus a
     * margin (5 blocks with VI), drops up to the damage-free 3 + level blocks (9 with VI). Never goes below the limits
     * set by the caller; what an earlier, stronger boost allowed is forgotten.
     */
    public PathSettings applyJumpBoost(int amplifier) {
        if (plainJump < 0) {
            plainJump = maxJump;
            plainFall = maxFall;
        }
        jumpAmplifier = Math.max(-1, amplifier);
        maxJump = climbWith(amplifier);
        maxFall = Math.max(escapeFall, amplifier < 0 ? plainFall : Math.max(plainFall, 3 + amplifier + 1));
        return this;
    }

    /** The highest ledge a walk may plan with Jump Boost {@code amplifier} (negative: none). */
    int climbWith(int amplifier) {
        int plain = plainJump < 0 ? maxJump : plainJump;
        return amplifier < 0 ? plain : Math.max(plain, (int) Math.floor(jumpPeak(amplifier) - 0.15));
    }

    /** The highest rise (blocks, from the floor stood on to the floor landed on) a jump may be planned for. */
    double jumpRise() {
        return jumpAmplifier < 0 ? maxJump + 0.2 : Math.max(maxJump, jumpPeak(jumpAmplifier) - 0.15);
    }

    public PathSettings teleport(boolean v) {
        teleport = v;
        return this;
    }

    public PathSettings teleportMinSaving(double v) {
        teleportMinSaving = Math.max(0, v);
        return this;
    }

    public PathSettings manaReserve(int v) {
        manaReserve = Math.max(0, v);
        return this;
    }

    /** Enable flights with an Instant Transmission of {@code range} blocks costing {@code mana} per hop. */
    public PathSettings flight(int range, double mana) {
        flightRange = Math.max(0, range);
        flightMana = Math.max(0, mana);
        return this;
    }

    /** Enable Etherwarps of up to {@code range} blocks costing {@code mana} each. */
    public PathSettings warp(int range, double mana) {
        warpRange = Math.max(0, range);
        warpMana = Math.max(0, mana);
        return this;
    }

    /** The mana a flight may use: {@code spare} now, {@code perTick} coming back, never more than {@code most} at once. */
    public PathSettings mana(double spare, double perTick, double most) {
        manaSpare = Math.max(0, spare);
        manaPerTick = Math.max(0, perTick);
        manaMost = Math.max(0, most);
        return this;
    }

    /** Blocks a tick at the vanilla sprint, the speed costs assume unless told the player's own. */
    public static final double BLOCKS_PER_TICK = 0.28;
    /** Blocks a tick a sprinting player gets out of each point of the movement speed attribute (sprint not included). */
    static final double RUN_PER_SPEED = 2.806;

    /** Run at {@code v} blocks a tick on open ground. */
    public PathSettings runSpeed(double v) {
        runSpeed = Math.max(0.05, v);
        return this;
    }

    /** The cost of {@code ticks} of time. */
    double blocks(double ticks) {
        return ticks * runSpeed;
    }

    /** How many vanilla-speed blocks a block at {@link #runSpeed} is: fixed times given in vanilla blocks grow with it. */
    double scale() {
        return runSpeed / BLOCKS_PER_TICK;
    }

    /** Ticks in the air for a jump that lands {@code rise} blocks higher (negative = lower) with Jump Boost {@code amplifier}. */
    public static int jumpTicks(int amplifier, double rise) {
        double v = 0.42 + 0.1 * (amplifier + 1);
        double y = 0;
        for (int t = 1; t < 200; t++) {
            y += v;
            v = (v - 0.08) * 0.98;
            if (v < 0 && y <= rise) {
                return t;
            }
        }
        return 200;
    }

    /** Ticks to fall {@code height} blocks from rest. */
    public static int fallTicks(double height) {
        double v = 0;
        double y = 0;
        for (int t = 1; t < 400; t++) {
            v = (v - 0.08) * 0.98;
            y += v;
            if (-y >= height) {
                return t;
            }
        }
        return 400;
    }

    public PathSettings maxRange(int v) {
        maxRange = Math.max(8, v);
        return this;
    }

    /** Plan long routes on the island's navigation graph when there is one ({@link NavPlanner}). */
    public boolean useNavGraph = true;

    /** What the walk may dig through on its way; null = nothing, blocks are walls. */
    public DigRule dig;

    public PathSettings dig(DigRule v) {
        dig = v;
        return this;
    }

    /** What a long walk has seen of the island so far, for the search to use besides what is loaded; null = none. */
    TerrainMemory memory;

    public PathSettings copy() {
        PathSettings c = new PathSettings();
        c.maxFall = maxFall;
        c.escapeFall = escapeFall;
        c.maxJump = maxJump;
        c.useJumpBoost = useJumpBoost;
        c.stepHeight = stepHeight;
        c.allowDiagonal = allowDiagonal;
        c.allowGapJumps = allowGapJumps;
        c.allowWater = allowWater;
        c.allowLava = allowLava;
        c.waterPenalty = waterPenalty;
        c.lavaPenalty = lavaPenalty;
        c.dangerPenalty = dangerPenalty;
        c.wallPenalty = wallPenalty;
        c.jumpPenalty = jumpPenalty;
        c.fallPenaltyPerBlock = fallPenaltyPerBlock;
        c.maxNodes = maxNodes;
        c.timeoutMs = timeoutMs;
        c.allowPartial = allowPartial;
        c.horizontalMargin = horizontalMargin;
        c.verticalMargin = verticalMargin;
        c.maxRange = maxRange;
        c.heuristicWeight = heuristicWeight;
        c.teleport = teleport;
        c.teleportMinSaving = teleportMinSaving;
        c.manaReserve = manaReserve;
        c.jumpAmplifier = jumpAmplifier;
        c.plainJump = plainJump;
        c.plainFall = plainFall;
        c.flightRange = flightRange;
        c.runSpeed = runSpeed;
        c.runAllowance = runAllowance;
        c.hopTicks = hopTicks;
        c.flightMana = flightMana;
        c.warpRange = warpRange;
        c.warpMana = warpMana;
        c.noWarp = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(noWarp);
        c.manaSpare = manaSpare;
        c.manaPerTick = manaPerTick;
        c.manaMost = manaMost;
        c.flightMaxFall = flightMaxFall;
        c.useNavGraph = useNavGraph;
        c.memory = memory;
        c.dig = dig;
        return c;
    }
}
