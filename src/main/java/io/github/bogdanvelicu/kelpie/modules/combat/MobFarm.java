package io.github.bogdanvelicu.kelpie.modules.combat;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.MacroModule;
import io.github.bogdanvelicu.kelpie.modules.common.Engage;
import io.github.bogdanvelicu.kelpie.modules.common.Hunted;
import io.github.bogdanvelicu.kelpie.modules.common.Weapon;
import io.github.bogdanvelicu.kelpie.modules.common.WeaponChoice;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.setting.StringListSetting;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.hud.HudCanvas;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.path.Pathfinder;
import io.github.bogdanvelicu.kelpie.util.path.RoamPoints;
import io.github.bogdanvelicu.kelpie.util.path.WalkArea;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.world.EntityScanner;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Kills the mobs named in its setting around where it was started, over and over: one a short walk away that a
 * player would have seen ({@link MobSight}), nearest on foot and rather ahead than behind ({@link MobChoice}), else walks on along a round of the places where they turn up ({@link FarmRoute}, one
 * round per floor, learned in this lobby). They appear as the player comes near, so it never stands waiting for one. Nothing about where mobs are is fixed, so it works wherever Hypixel put the place this time (the Crystal Hollows' Lost Precursor City moves
 * from lobby to lobby). Stops when the player ends up far from where it started (death, a warp).
 */
public class MobFarm extends MacroModule<MobFarm.State> {
    enum State { IDLE, FIGHT, ROAM, WAIT }

    /** The player further than this beyond the area means they were moved off: a death, a warp. */
    static final double LEFT_MARGIN = 40;
    /** A mob the engage gave up on is left alone this long (ms). */
    static final long SKIP_MS = 30_000;
    static final float AIM_SPEED = 20f;
    static final int CLICK_GAP = 4;
    /** A mob that dies or vanishes this soon (ms) after it was hit was killed by the player: others farm here too. */
    static final long HIT_MS = 3_000;
    /** Ticks between two measurements of the ways to the mobs. */
    static final int MEASURE_TICKS = 5;
    /** How far (blocks walked) the ways are measured: further than any mob that is gone for. */
    static final double MEASURE = MobChoice.LOST + 4;

    private final StringListSetting mobs = strings("Mobs",
            "The mobs to kill, by the name over their heads: \"Automaton\", \"Zealot Bruiser\". Untick one to leave it alone.",
            List.of("Automaton")).checkable();
    private final NumberSetting radius = number("Area Radius",
            "Only mobs this far (blocks) from where you start it.", 60, 10, 200, 5);

    private final WeaponChoice weapons = new WeaponChoice(this::say);

    private BlockPos home;
    /** The points around the start, once worked out; null until then. */
    private FarmRoute route;
    private CompletableFuture<RoamPoints> finding;
    private WalkArea area;
    /** The ways around as last measured, and the next measurement; null until there is one. */
    private WalkArea.Reach reach;
    private CompletableFuture<WalkArea.Reach> measuring;
    private int measuredAt;
    private Engage engage;
    private Entity target;
    private PathExecutor walker;
    /** The point of the route being walked to; -1 = none. */
    private int walkingTo = -1;
    private final Map<Integer, Long> skipped = new HashMap<>();
    /** Mobs hit by this farm, by entity: when last (ms). */
    private final Map<Entity, Long> hit = new HashMap<>();
    private MobWatch watch = new MobWatch();
    /** Whether a mob was gone for since the round was last walked. */
    private boolean fought;
    private int kills;
    private int ticks;

    public MobFarm() {
        super("Mob Farm", Category.SKILLS,
                "Kills the mobs you name around where you start it, and keeps walking round the places where they appear. "
                        + "Automatons in the Lost Precursor City, Smoldering Blazes for a faction quest.",
                State.IDLE);
    }

    @Override
    protected void onStart() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) {
            setEnabled(false);
            return;
        }
        if (weapons.pick() == null) {
            stop(WeaponChoice.NONE);
            return;
        }
        home = p.blockPosition();
        route = null;
        BlockPos start = Pathfinder.playerStart();
        area = WalkArea.around(start == null ? home : start, radius.getDouble());
        finding = area == null ? null : area.roamPoints();
        reach = null;
        measuring = null;
        measuredAt = -MEASURE_TICKS;
        ticks = 0;
        skipped.clear();
        hit.clear();
        watch = new MobWatch();
        fought = false;
        kills = 0;
        set(State.WAIT, "Looking for " + shown() + ".");
    }

    @Override
    protected void onStop() {
        dropTarget();
        cancelWalk();
        RotationManager.cancelAll(this);
        area = null;
        set(State.IDLE);
    }

    /** The ticked names, in lower case. */
    List<String> names() {
        return mobs.active().stream().map(n -> n.strip().toLowerCase(Locale.ROOT)).filter(n -> !n.isEmpty()).toList();
    }

    private String shown() {
        return String.join(", ", mobs.active());
    }

    private boolean isFarmed(Entity e, List<String> names) {
        return EntityUtil.isMob(e) && hasName(e, names);
    }

    private boolean hasName(Entity e, List<String> names) {
        return EntityScanner.nametagOf(e).map(a -> {
            String tag = HypixelUtil.strip(a.getDisplayName().getString()).toLowerCase(Locale.ROOT);
            return names.stream().anyMatch(tag::contains);
        }).orElse(false);
    }

    @Override
    public void onTick() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || home == null) {
            return;
        }
        stateTicks++;
        ticks++;
        if (Math.sqrt(p.blockPosition().distSqr(home)) > radius.getDouble() + LEFT_MARGIN) {
            stop("§cMob Farm: you are far from where it started (a death or a warp?), so it stopped. Kills: " + kills + ".");
            return;
        }
        long now = Clock.now();
        List<String> names = names();
        if (names.isEmpty()) {
            stop("§cMob Farm: add the mobs to kill to its Mobs list and tick them.");
            return;
        }
        if (route == null && finding != null && finding.isDone()) {
            plan(finding.join());
        }
        List<Entity> around = EntityScanner.query().around(Vec3.atCenterOf(home)).within(radius.getDouble())
                .where(e -> isFarmed(e, names)).alive().list();
        countKills(now);
        measure(p);
        if (route != null) {
            around.forEach(e -> route.mobAt(e.getX(), e.getY(), e.getZ()));
        }
        if (route != null) {
            route.playerAt(p.getX(), p.getY(), p.getZ(), now);
        }
        skipped.values().removeIf(until -> until < now);

        watch.look(p, around, now);
        choose(p, around, now);
        if (target != null) {
            fight(p);
            fought = true;
            return;
        }
        if (fought && route != null) {
            fought = false;
            route.resume(p.getX(), p.getZ(), MobWatch.heading(p), now);
        }
        roam(now);
    }

    private void plan(RoamPoints found) {
        finding = null;
        route = new FarmRoute(found.points().stream()
                .map(b -> new double[] {b.getX() + 0.5, b.getY(), b.getZ() + 0.5}).toList(), found.cost());
        DebugLog.log("mob-farm", found.points().size() + " points on " + route.floors() + " floors to walk to around " + home.toShortString());
    }

    /** Measures the ways to everything near again when due; the last measurement counts until the next is there. */
    private void measure(LocalPlayer p) {
        if (measuring != null && measuring.isDone()) {
            reach = measuring.join();
            measuring = null;
        }
        if (area != null && measuring == null && ticks - measuredAt >= MEASURE_TICKS && (p.onGround() || reach == null)) {
            BlockPos feet = Pathfinder.playerStart();
            if (feet != null) {
                measuredAt = ticks;
                measuring = area.reach(feet, MEASURE);
            }
        }
    }

    /** Keeps, changes or drops the mob being gone for. One already within reach is finished off first. */
    private void choose(LocalPlayer p, List<Entity> around, long nowMs) {
        if (target != null && (target.isRemoved() || target instanceof LivingEntity l && l.isDeadOrDying())) {
            dropTarget();
        }
        if (target != null && Hunted.leave(target, Hunted.hunters())) {
            DebugLog.log("mob-farm", "somebody hunts " + EntityUtil.name(target) + "; leaving it");
            hit.remove(target); // its end is not this farm's doing
            dropTarget();
        }
        if (reach == null || target != null && engage != null && !engage.moving()) {
            return;
        }
        List<Entity> choice = watch.open(around, target, nowMs).stream().filter(e -> !skipped.containsKey(e.getId())).toList();
        double[] ways = choice.stream().mapToDouble(e -> reach.to(e.getX(), e.getY(), e.getZ())).toArray();
        double[] turns = MobWatch.turns(p, choice);
        int was = choice.indexOf(target);
        int now = MobChoice.pick(ways, turns, was);
        if (now == was && was >= 0) {
            return;
        }
        if (target != null) {
            DebugLog.log("mob-farm", "leaving " + EntityUtil.name(target) + " at " + target.blockPosition().toShortString()
                    + (was < 0 ? "" : ", " + Math.round(ways[was]) + " blocks to walk"));
            dropTarget();
        }
        if (now >= 0) {
            target = choice.get(now);
            DebugLog.log("mob-farm", "going for " + EntityUtil.name(target) + " at " + target.blockPosition().toShortString()
                    + ", " + Math.round(ways[now]) + " blocks to walk, " + Math.round(turns[now])
                    + " degrees off; knows " + choice.size() + " of " + around.size());
        }
    }

    private void countKills(long now) {
        hit.entrySet().removeIf(h -> {
            Entity e = h.getKey();
            if (e.isRemoved() || e instanceof LivingEntity l && l.isDeadOrDying()) {
                if (now - h.getValue() <= HIT_MS) {
                    kills++;
                    DebugLog.log("mob-farm", "killed at " + e.blockPosition().toShortString() + ", kills " + kills);
                }
                return true;
            }
            return false;
        });
    }

    private void fight(LocalPlayer p) {
        cancelWalk();
        if (state != State.FIGHT) {
            set(State.FIGHT, "Fighting " + EntityUtil.name(target) + ". Kills: " + kills + ".");
        }
        Weapon weapon = weapons.hold();
        if (weapon == null) {
            stop(WeaponChoice.NONE);
            return;
        }
        Render3D.entityBox(target, 0xFFFF5555, true);
        if (engage == null || engage.target() != target) {
            if (engage != null) {
                engage.cancel();
            }
            engage = Engage.fight(this, target, weapon, AIM_SPEED, CLICK_GAP);
        }
        Engage.Status status = engage.tick(p);
        if (engage.clicked() || engage.landed()) {
            hit.put(target, Clock.now());
        }
        switch (status) {
            case UNREACHABLE -> {
                DebugLog.log("mob-farm", "can't get to where " + EntityUtil.name(target) + " can be hit; leaving it");
                skipped.put(target.getId(), Clock.now() + SKIP_MS);
                dropTarget();
            }
            case CANT_HURT, NO_ARROWS -> stop("§cMob Farm stopped. " + engage.problem());
            default -> {
            }
        }
    }

    /** Walks on along the round. A point counts as reached a little before it, so the walk goes on without a stop. */
    private void roam(long now) {
        if (route == null) {
            set(State.WAIT, "Looking around. Kills: " + kills + ".");
            return;
        }
        int next = route.next(now);
        if (next < 0) {
            cancelWalk();
            set(State.WAIT, "No " + shown() + " around here. Kills: " + kills + ".");
            return;
        }
        if (walker != null && walkingTo == next && walker.state() == PathExecutor.State.FAILED) {
            DebugLog.log("mob-farm", "no way to a point of the round; leaving it out");
            route.failed(next, now);
            cancelWalk();
            return;
        }
        if (walker == null || walker.isDone() || walkingTo != next) {
            double[] at = route.at(next);
            walkingTo = next;
            walker = PathExecutor.walkTo(this, Goal.near(BlockPos.containing(at[0], at[1], at[2]), 3));
            set(State.ROAM, "Going round " + route.loop().size() + " points, " + Math.round(route.length()) + " blocks, on floor "
                    + route.floor() + " of " + route.floors() + ". Kills: " + kills + ".");
        }
        drawRound();
    }

    private void drawRound() {
        List<Vec3> line = new ArrayList<>();
        for (int i : route.loop()) {
            double[] at = route.at(i);
            line.add(new Vec3(at[0], at[1] + 0.2, at[2]));
        }
        if (line.size() > 1) {
            line.add(line.get(0));
            Render3D.polyline(line, 0x8055AAFF, true);
        }
    }

    private void dropTarget() {
        target = null;
        if (engage != null) {
            engage.cancel();
            engage = null;
        }
    }

    private void cancelWalk() {
        if (walker != null) {
            walker.cancel();
            walker = null;
            walkingTo = -1;
        }
    }

    /** Kills so far (gametest view). */
    public int kills() {
        return kills;
    }

    @Override
    public HudComponent hudComponent() {
        return new HudComponent() {
            @Override
            public void render(HudCanvas c) {
                String line = "Mob Farm: " + lastMessage;
                c.rect(4, 4, c.textWidth(line) + 6, c.lineHeight() + 4, 0x90000000);
                c.text(line, 7, 6, 0xFFFFFFFF);
            }
        };
    }
}
