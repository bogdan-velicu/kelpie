package io.github.bogdanvelicu.kelpie.modules.common;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Set;

/**
 * Attacking one entity from wherever the player is: aims and clicks, and never moves the player or changes the held
 * item. {@link Engage} adds the walking; something that decides on its own where to stand (a boss fight) ticks the attack
 * itself, next to its own walk, and can ask {@link #reaches} and {@link #spots} where it would work from. Hold the weapon
 * first ({@link WeaponChoice#hold}, {@link Weapon#hold}).
 *
 * <p>The camera is the attack's while it ticks ({@code RotationManager.PRIORITY_AIM}), so a walk alongside should be made
 * with {@code faceMovement(false)}.
 */
public interface Attack {
    /** What came of a tick. */
    enum Status {
        /** Turning, or waiting for the next click. */
        AIMING,
        /** A click (or an arrow) went out. */
        CLICKED,
        /** Cannot be hit from where the player is. */
        NO_LINE,
        /** Aimed right for a while and it does not work from here: try another place. */
        STUCK,
        /** This weapon does nothing to the target ({@link Weapon#canHurt}). */
        CANT_HURT,
        /** The bow has nothing to shoot. */
        NO_ARROWS
    }

    /**
     * The way {@code weapon} attacks {@code target} for {@code owner}: {@code aimSpeed} in degrees a tick,
     * {@code clickGap} ticks between melee hits (1 is a hit every tick; a shortbow goes by its own cooldown). A new
     * {@link Weapon.Style} gets its own class here.
     */
    static Attack with(Object owner, Weapon weapon, Entity target, float aimSpeed, int clickGap) {
        return switch (weapon.style()) {
            case MELEE, MAGE -> new ClickAttack(owner, target, true, aimSpeed, clickGap);
            case BOW -> new BowAttack(owner, weapon, target, aimSpeed);
        };
    }

    /** One tick: aim, and click when it would hit. Client thread. */
    Status tick(LocalPlayer p);

    /** Lets go of the camera and the keys; the next {@link #tick} takes them again. */
    void stop();

    /** Whether the target with hit box {@code box} can be hit by a player whose eyes are at {@code eye}. */
    boolean reaches(BlockGetter level, Vec3 eye, AABB box);

    /** Whether {@code eye} is good enough to stop walking at; a bow walks nearer than it has to. */
    default boolean settles(BlockGetter level, Vec3 eye, AABB box) {
        return reaches(level, eye, box);
    }

    /** How long (ticks) to wait for a target that went out of {@link #reaches} to come back before walking after it. */
    default int patience() {
        return 0;
    }

    /** Whether the player had better step back, now that {@code eye} is this near. */
    default boolean tooClose(Vec3 eye, AABB box) {
        return false;
    }

    /** Feet blocks to hit it from, nearest {@code from} first, without {@code exclude}. */
    List<BlockPos> spots(BlockGetter level, AABB box, Set<BlockPos> exclude, BlockPos from);

    /** Goes for the target's feet rather than its middle, where the way of attacking leaves the choice. */
    default void aimLow() {
    }

    /** Whether the last tick saw a hit land: the click itself in melee, the target flinching or losing health with a bow. */
    boolean landed();
}
