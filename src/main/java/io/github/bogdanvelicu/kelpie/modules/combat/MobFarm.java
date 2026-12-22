package io.github.bogdanvelicu.kelpie.modules.combat;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.MacroModule;
import io.github.bogdanvelicu.kelpie.modules.common.Engage;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.setting.StringSetting;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.hud.HudCanvas;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.path.Goal;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.path.Pathfinder;
import io.github.bogdanvelicu.kelpie.util.path.RoamPoints;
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
 * Kills the mobs named in its setting around where it was started, over and over: the nearest one in sight, else
 * walks on along a round of the places where they turn up ({@link FarmRoute}, learned in this lobby). They appear as
 * the player comes near, so it never stands waiting for one. Nothing about where mobs are is fixed, so it works wherever Hypixel put the place this time (the Crystal Hollows' Lost Precursor City moves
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
    /** A mob that vanishes this close (blocks) died: the client sees mobs much further off than this. */
    static final double GONE_NEAR = 24;

    private final StringSetting mobs = text("Mobs",
            "The mobs to kill, by the name over their heads, separated by commas: \"Automaton\", \"Smoldering Blaze\".",
            "Automaton", 200);
    private final NumberSetting radius = number("Area Radius",
            "Only mobs this far (blocks) from where you start it.", 60, 10, 200, 5);
    private final NumberSetting weapon = number("Weapon Slot",
            "The hotbar slot (1 to 9) of what to hit with; 0 keeps what you hold.", 0, 0, 9, 1);

    private BlockPos home;
    /** The points around the start, once worked out; null until then. */
    private FarmRoute route;
    private CompletableFuture<RoamPoints> finding;
    private Engage engage;
    private Entity target;
    private PathExecutor walker;
    /** The point of the route being walked to; -1 = none. */
    private int walkingTo = -1;
    private final Map<Integer, Long> skipped = new HashMap<>();
    /** Mobs of the farm in sight last look, by entity id: where, and whether already counted as dead. */
    private final Map<Integer, Vec3> inSight = new HashMap<>();
    private int kills;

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
        home = p.blockPosition();
        route = null;
        BlockPos start = Pathfinder.playerStart();
        finding = RoamPoints.around(start == null ? home : start, radius.getDouble());
        skipped.clear();
        inSight.clear();
        kills = 0;
        set(State.WAIT, "Looking for " + mobs.get() + ".");
    }

    @Override
    protected void onStop() {
        dropTarget();
        cancelWalk();
        RotationManager.cancelAll(this);
        set(State.IDLE);
    }

    /** The names to look for, as typed. */
    List<String> names() {
        List<String> out = new ArrayList<>();
        for (String n : mobs.get().split(",")) {
            if (!n.isBlank()) {
                out.add(n.strip().toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }

    /** A body of the farm's mobs, alive or dying ({@link EntityUtil#isMob} leaves the dying out). */
    private boolean isFarmedBody(Entity e, List<String> names) {
        return e instanceof LivingEntity && !(e instanceof net.minecraft.world.entity.decoration.ArmorStand)
                && !(e instanceof net.minecraft.world.entity.player.Player && !EntityUtil.isNpcPlayer(e))
                && hasName(e, names);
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
        if (Math.sqrt(p.blockPosition().distSqr(home)) > radius.getDouble() + LEFT_MARGIN) {
            stop("§cMob Farm: you are far from where it started (a death or a warp?), so it stopped. Kills: " + kills + ".");
            return;
        }
        long now = Clock.now();
        List<String> names = names();
        if (names.isEmpty()) {
            stop("§cMob Farm: name the mobs to kill in its Mobs setting.");
            return;
        }
        if (route == null && finding != null && finding.isDone()) {
            plan(finding.join());
        }
        look(p, names);
        if (route != null) {
            route.playerAt(p.getX(), p.getY(), p.getZ(), now);
        }
        skipped.values().removeIf(until -> until < now);

        if (target != null && (target.isRemoved() || target instanceof LivingEntity l && l.isDeadOrDying())) {
            dropTarget();
        }
        if (target == null) {
            target = EntityScanner.query().around(Vec3.atCenterOf(home)).within(radius.getDouble())
                    .where(e -> !skipped.containsKey(e.getId()) && isFarmed(e, names))
                    .alive().list().stream()
                    .min(java.util.Comparator.comparingDouble(e -> e.distanceToSqr(p))).orElse(null);
        }
        if (target != null) {
            fight(p);
            return;
        }
        roam(now);
    }

    private void plan(RoamPoints found) {
        finding = null;
        route = new FarmRoute(found.points().stream()
                .map(b -> new double[] {b.getX() + 0.5, b.getY(), b.getZ() + 0.5}).toList(), found.cost(), radius.getDouble());
        inSight.values().forEach(at -> route.mobAt(at.x, at.y, at.z));
        DebugLog.log("mob-farm", found.points().size() + " points to walk to around " + home.toShortString());
    }

    /**
     * Notes where the farm's mobs are, and which of those in sight last time have died since: dying now, or gone
     * from close by ({@value #GONE_NEAR} blocks; further off a mob may only have left the client's view).
     */
    private void look(LocalPlayer p, List<String> names) {
        Map<Integer, Vec3> seenNow = new HashMap<>();
        for (Entity e : EntityScanner.query().around(Vec3.atCenterOf(home)).within(radius.getDouble() + 16)
                .where(e -> isFarmedBody(e, names)).list()) {
            boolean dying = e.isRemoved() || e instanceof LivingEntity l && l.isDeadOrDying();
            if (dying) {
                Vec3 was = inSight.remove(e.getId());
                if (was != null) {
                    died(e.position());
                }
                continue;
            }
            if (route != null) {
                route.mobAt(e.getX(), e.getY(), e.getZ());
            }
            seenNow.put(e.getId(), e.position());
        }
        inSight.forEach((id, was) -> {
            if (!seenNow.containsKey(id) && was.distanceTo(p.position()) <= GONE_NEAR) {
                died(was);
            }
        });
        inSight.clear();
        inSight.putAll(seenNow);
    }

    private void died(Vec3 at) {
        kills++;
        DebugLog.log("mob-farm", "died at " + BlockPos.containing(at).toShortString() + ", kills " + kills);
    }

    private void fight(LocalPlayer p) {
        cancelWalk();
        if (state != State.FIGHT) {
            set(State.FIGHT, "Fighting " + EntityUtil.name(target) + ". Kills: " + kills + ".");
        }
        int slot = weapon.getInt();
        if (slot > 0 && p.getInventory().getSelectedSlot() != slot - 1) {
            InputManager.selectHotbar(slot - 1);
        }
        Render3D.entityBox(target, 0xFFFF5555, true);
        if (engage == null || engage.target() != target) {
            if (engage != null) {
                engage.cancel();
            }
            engage = new Engage(this, target, Engage.Kind.ATTACK, AIM_SPEED, CLICK_GAP);
        }
        if (engage.tick(p) == Engage.Status.UNREACHABLE) {
            DebugLog.log("mob-farm", "can't get to where " + EntityUtil.name(target) + " can be hit; leaving it");
            skipped.put(target.getId(), Clock.now() + SKIP_MS);
            dropTarget();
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
            set(State.WAIT, "No " + mobs.get() + " around here. Kills: " + kills + ".");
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
            set(State.ROAM, "Going round " + route.loop().size() + " points, " + Math.round(route.length())
                    + " blocks. Kills: " + kills + ".");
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
