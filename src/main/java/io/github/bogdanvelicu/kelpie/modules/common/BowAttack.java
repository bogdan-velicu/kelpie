package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.event.ChatListener;
import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.PlayerListUtil;
import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.rotation.Raycast;
import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationRequest;
import io.github.bogdanvelicu.kelpie.util.world.EntityScanner;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shoots an entity with a bow: aims ahead of it for the arrow's flight and drop ({@link ArrowAim}) and for the time
 * between client and server, and shoots when the flight is clear of blocks.
 *
 * <p>A shortbow shoots on a left click, as often as its cooldown and the player's attack speed allow. With an entity
 * under the crosshair in reach a left click would be a melee hit and no shot, so there it right-clicks. Any other bow is
 * drawn fully and let go once on target.
 *
 * <p>How fast the arrows fly and how late they appear is not known in advance: both are measured on the player's own
 * arrows.
 */
final class BowAttack implements Attack {
    /** Shot at up to this far (blocks); a walk towards the target ends at {@link #SETTLE}. */
    static final double FAR = 16, SETTLE = 12;
    /** Stand spots are at least this far (blocks) from the target; nearer than {@link #CLOSE} it steps back. */
    static final double NEAR = 6, CLOSE = 3.5;
    /** Stand spots are looked for this far above and below the target's feet. */
    static final int SPOT_HEIGHT = 5;
    /** A drawn bow is kept drawn this long (ticks) while the target is hidden, then let go. */
    static final int HIDDEN_TICKS = 10;
    /** Shots in a row that did nothing to the target before the place counts as bad. */
    static final int WASTED_SHOTS = 12;
    /** The aim turning by more than this (degrees) in a tick is a jump, not a movement that goes on. */
    static final float STEADY = 10;
    /** How much of the newest turn goes into the one that is expected. */
    private static final float CALM = 0.3f;
    /** Ticks a bow is drawn for its full speed. */
    static final int FULL_DRAW = 20;
    /** Ticks in which a bow would not draw before the arrows count as gone. */
    static final int NO_DRAW = 20;

    private static final Pattern ATTACK_SPEED = Pattern.compile("Attack Speed:\\D*(\\d+)");
    /** Heights on the target (share of it) shot at, the best first. */
    private static final double[] MIDDLE = {0.5, 0.8, 0.2};
    private static final double[] FEET = {0.12, 0.35, 0.6};
    /** Blocks a tick of each bow's arrows as last seen, by item id: one alone may have been slowed by what it hit. */
    private static final Map<String, Deque<Double>> SPEEDS = new HashMap<>();
    private static final int SAMPLES = 9;
    /** Ticks from deciding to shoot to the arrow being seen: the way to the server and back. */
    private static double delay = 2;
    /** The server said the quiver is empty; until arrows are seen again. */
    private static boolean quiverEmpty;

    static {
        ChatListener.onText(BowAttack::readChat);
    }

    static void readChat(String text) {
        if (text.contains("Your quiver is now completely empty!")) {
            quiverEmpty = true;
        } else if (text.contains("filled your quiver") || text.startsWith("Jax forged")) {
            quiverEmpty = false;
        }
    }

    /** The player may have refilled the quiver by hand: believe in arrows until told otherwise. */
    static void trustQuiver() {
        quiverEmpty = false;
    }

    private final Object owner;
    private final Weapon weapon;
    private final Entity target;
    private final float aimSpeed;

    private RotationRequest aim;
    /** Where to look this tick, or null when no shot reaches. */
    private Rotation want;
    /** Where that will be a tick later, as fast as it turns: the camera gets there only then. */
    private Rotation ahead;
    /** How far the aim turns in a tick (degrees), without its trembling. */
    private float turnYaw, turnPitch;
    private final TargetMotion motion = new TargetMotion();
    private int ticks;
    private int lastShot = -1_000;
    /** When a shot went out after a pause long enough that the next arrow seen must be its own; -1 for none. */
    private int timedShot = -1;
    private int lastArrow = -1;
    private int hidden;
    private int noDraw;
    private int wasted;
    private int hurtBefore;
    private String tagBefore = "";
    private boolean landed;
    private int gap;
    private double[] heights = MIDDLE;

    BowAttack(Object owner, Weapon weapon, Entity target, float aimSpeed) {
        this.owner = owner;
        this.weapon = weapon;
        this.target = target;
        this.aimSpeed = aimSpeed;
        this.gap = weapon.shotGap(weapon.attackSpeed());
        this.tagBefore = tag();
        this.hurtBefore = hurtTime();
    }

    private double speed() {
        Deque<Double> seen = SPEEDS.get(weapon.id());
        return seen == null ? ArrowAim.FULL_SPEED : median(seen);
    }

    static double median(Collection<Double> seen) {
        return seen.stream().sorted().skip(seen.size() / 2).findFirst().orElse(ArrowAim.FULL_SPEED);
    }

    private void sawSpeed(double v) {
        Deque<Double> seen = SPEEDS.computeIfAbsent(weapon.id(), id -> new ArrayDeque<>());
        seen.addLast(v);
        if (seen.size() > SAMPLES) {
            seen.removeFirst();
        } else if (seen.size() == SAMPLES) {
            DebugLog.log("engage", "arrows of " + weapon.name() + " fly at " + seen.stream()
                    .map(s -> String.format(java.util.Locale.ROOT, "%.2f", s)).toList() + " blocks a tick, seen after "
                    + String.format(java.util.Locale.ROOT, "%.1f", delay) + " ticks");
        }
    }

    @Override
    public void aimLow() {
        heights = FEET;
    }

    @Override
    public Status tick(LocalPlayer p) {
        ticks++;
        motion.see(target.position());
        watchArrows(p);
        watchTarget();
        if (!weapon.canHurt(target)) {
            stop();
            return Status.CANT_HURT;
        }
        if (quiverEmpty) {
            stop();
            return Status.NO_ARROWS;
        }
        ArrowAim.Shot shot = target.isAlive() && distance(p.getEyePosition(), target.getBoundingBox()) <= FAR
                ? shot(p.level(), p.getEyePosition(), target.getBoundingBox(), velocity(), delay + motion.late(), speed(), heights) : null;
        if (shot == null) {
            if (++hidden > HIDDEN_TICKS) {
                stop();
            }
            return Status.NO_LINE;
        }
        hidden = 0;
        Rotation before = want;
        want = Rotation.between(Vec3.ZERO, shot.direction());
        boolean goesOn = before != null && before.distanceTo(want) <= STEADY;
        turnYaw = goesOn ? turnYaw + CALM * (Mth.wrapDegrees(want.yaw() - before.yaw()) - turnYaw) : 0;
        turnPitch = goesOn ? turnPitch + CALM * (want.pitch() - before.pitch() - turnPitch) : 0;
        ahead = new Rotation(want.yaw() + turnYaw, Math.clamp(want.pitch() + turnPitch, -90, 90));
        if (aim == null || !aim.isActive()) {
            aim = RotationManager.request(owner, player -> ahead, RotationManager.PRIORITY_AIM, aimSpeed);
        }
        boolean onTarget = Rotation.player().distanceTo(want) <= tolerance(p);
        boolean out = weapon.shortbow() ? clickShortbow(onTarget) : drawBow(p, onTarget);
        if (noDraw > NO_DRAW) {
            stop();
            return Status.NO_ARROWS;
        }
        if (!out) {
            return Status.AIMING;
        }
        timedShot = ticks - lastShot > 20 ? ticks : -1;
        lastShot = ticks;
        if (++wasted > WASTED_SHOTS) {
            wasted = 0;
            DebugLog.log("engage", WASTED_SHOTS + " shots at " + EntityUtil.name(target) + " did nothing from "
                    + p.blockPosition().toShortString());
            return Status.STUCK;
        }
        return Status.CLICKED;
    }

    private boolean clickShortbow(boolean onTarget) {
        if (ticks % 20 == 1) {
            gap = weapon.shotGap(attackSpeed(PlayerListUtil.tabLines(), weapon.attackSpeed()));
        }
        if (!onTarget || ticks - lastShot < gap) {
            return false;
        }
        return Raycast.current() instanceof EntityHitResult ? InputManager.useItemInAir(owner) : InputManager.leftClick(owner);
    }

    /** Draws, and lets go when drawn fully and on target. True when an arrow went. */
    private boolean drawBow(LocalPlayer p, boolean onTarget) {
        if (p.isUsingItem()) {
            noDraw = 0;
            if (p.getTicksUsingItem() >= FULL_DRAW && onTarget) {
                InputManager.release(owner, InputKey.USE);
                return true;
            }
            InputManager.hold(owner, InputKey.USE);
        } else if (ticks - lastShot > 1 && InputManager.useItemInAir(owner)) {
            // Started in the air: a held right click would first use the block or entity under the crosshair.
            InputManager.hold(owner, InputKey.USE);
            noDraw++;
        }
        return false;
    }

    @Override
    public void stop() {
        want = null;
        ahead = null;
        if (aim != null) {
            aim.cancel();
            aim = null;
        }
        InputManager.release(owner, InputKey.USE);
        motion.forget(); // not watched from now on
    }

    /** The player's attack speed as the tab list shows it (the Stats widget), else {@code own}, the item's. */
    static int attackSpeed(List<String> tab, int own) {
        for (String line : tab) {
            Matcher m = ATTACK_SPEED.matcher(line);
            if (m.find()) {
                return Integer.parseInt(m.group(1));
            }
        }
        return own;
    }

    /** Degrees off the aim at which the arrow still hits: half the target's width as seen from here. */
    private double tolerance(LocalPlayer p) {
        AABB box = target.getBoundingBox();
        double half = Math.min(box.getXsize(), box.getYsize()) / 2;
        return Math.clamp(Math.toDegrees(Math.atan2(half, box.getCenter().distanceTo(p.getEyePosition()))), 1, 15);
    }

    /** Blocks a tick the target moves; none up or down while it stands on the ground. */
    private Vec3 velocity() {
        Vec3 v = motion.expected();
        return target.onGround() ? new Vec3(v.x, 0, v.z) : v;
    }

    /** Learns this bow's arrow speed and the delay from the player's new arrows. */
    private void watchArrows(LocalPlayer p) {
        int newest = lastArrow;
        for (Entity e : EntityScanner.query().type(AbstractArrow.class).within(16).list()) {
            if (e.getId() <= lastArrow || e.tickCount > 2 || ((AbstractArrow) e).getOwner() != p) {
                continue;
            }
            newest = Math.max(newest, e.getId());
            quiverEmpty = false;
            double v = e.getDeltaMovement().length() / Math.pow(ArrowAim.DRAG, e.tickCount);
            if (v > 1 && v < 10) {
                sawSpeed(v);
            }
            if (timedShot >= 0) {
                int took = Math.clamp(ticks - timedShot - e.tickCount, 0, 15); // until it was there, not since
                delay += (took - delay) / 2; // one sample alone can be a lag spike
                timedShot = -1;
            }
        }
        lastArrow = newest;
    }

    private int hurtTime() {
        return target instanceof LivingEntity l ? l.hurtTime : 0;
    }

    private String tag() {
        return EntityScanner.nametagOf(target).map(EntityUtil::displayName).orElse("");
    }

    /** A hit shows as the target flinching, or as another number on the name tag over it. */
    private void watchTarget() {
        landed = false;
        int hurt = hurtTime();
        String tag = tag();
        if (ticks - lastShot < 40 && (hurt > hurtBefore || !tag.equals(tagBefore) || !target.isAlive())) {
            landed = true;
            wasted = 0;
        }
        hurtBefore = hurt;
        tagBefore = tag;
    }

    @Override
    public boolean landed() {
        return landed;
    }

    // ------------------------------------------------------------------ geometry

    private static double distance(Vec3 eye, AABB box) {
        return Engage.distance(eye, box);
    }

    /**
     * The shot from {@code eye} that meets {@code box} (its middle, else higher or lower where that is hidden) without
     * a block in the way, for a target moving by {@code velocity}; null when there is none.
     */
    static ArrowAim.Shot shot(BlockGetter level, Vec3 eye, AABB box, Vec3 velocity, double delay, double speed) {
        return shot(level, eye, box, velocity, delay, speed, MIDDLE);
    }

    private static ArrowAim.Shot shot(BlockGetter level, Vec3 eye, AABB box, Vec3 velocity, double delay, double speed, double[] heights) {
        Vec3 from = eye.add(0, -ArrowAim.BELOW_EYES, 0);
        for (double height : heights) {
            Vec3 at = new Vec3(box.getCenter().x, box.minY + box.getYsize() * height, box.getCenter().z);
            ArrowAim.Shot s = ArrowAim.solve(from, at, velocity, delay, speed);
            if (s != null && ArrowAim.clear(level, from, s, speed)) {
                return s;
            }
        }
        return null;
    }

    private boolean reaches(BlockGetter level, Vec3 eye, AABB box, double far) {
        return distance(eye, box) <= far && shot(level, eye, box, Vec3.ZERO, 0, speed()) != null;
    }

    @Override
    public boolean reaches(BlockGetter level, Vec3 eye, AABB box) {
        return reaches(level, eye, box, FAR);
    }

    @Override
    public boolean settles(BlockGetter level, Vec3 eye, AABB box) {
        return reaches(level, eye, box, SETTLE);
    }

    @Override
    public int patience() {
        return HIDDEN_TICKS;
    }

    @Override
    public boolean tooClose(Vec3 eye, AABB box) {
        return distance(eye, box) < CLOSE;
    }

    @Override
    public List<BlockPos> spots(BlockGetter level, AABB box, Set<BlockPos> exclude, BlockPos from) {
        return spots(level, box, exclude, from, speed());
    }

    static List<BlockPos> spots(BlockGetter level, AABB box, Set<BlockPos> exclude, BlockPos from, double speed) {
        BlockPos at = BlockPos.containing(box.getCenter().x, box.minY, box.getCenter().z);
        int side = (int) SETTLE;
        List<BlockPos> ring = new ArrayList<>();
        for (BlockPos c : BlockPos.betweenClosed(at.offset(-side, -SPOT_HEIGHT, -side), at.offset(side, SPOT_HEIGHT, side))) {
            double d = distance(eyeAt(c), box);
            if (d >= NEAR && d <= SETTLE - 1 && !exclude.contains(c) && Engage.standable(level, c)) {
                ring.add(c.immutable());
            }
        }
        ring.sort(Comparator.comparingDouble(c -> c.distSqr(from)));
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos c : ring) { // nearest first, so the flights of most spots are never worked out
            if (shot(level, eyeAt(c), box, Vec3.ZERO, 0, speed) != null) {
                out.add(c);
                if (out.size() == Engage.SPOTS) {
                    break;
                }
            }
        }
        return out;
    }

    private static Vec3 eyeAt(BlockPos feet) {
        return new Vec3(feet.getX() + 0.5, feet.getY() + 1.62, feet.getZ() + 0.5);
    }
}
