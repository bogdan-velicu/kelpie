package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import io.github.bogdanvelicu.kelpie.util.rotation.AimPoint;
import io.github.bogdanvelicu.kelpie.util.rotation.Raycast;
import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What Discipline and Force share: go for the zombie that is quickest to hit, stay between it and the middle, and click
 * only when the click hits it and none that must not be hit.
 */
abstract class ZombieRun implements DojoRun {
    private static final float TURN = 30f;
    /** Kept short of the full reach (blocks): the server checks it from its own idea of where both are. */
    private static final double REACH_MARGIN = 0.3;
    /** How far (blocks) short of the reach to stand. */
    private static final double CLOSE = 0.8;
    /** Not further than this (blocks) from the middle. */
    private static final double LEASH = 7;

    private final int hitAgain;
    private final Map<Integer, Integer> struck = new HashMap<>();
    private int current = -1;
    private int hits;

    /** A zombie that was hit is left alone for {@code hitAgain} ticks. */
    ZombieRun(int hitAgain) {
        this.hitAgain = hitAgain;
    }

    /** Whether {@code z} is worth hitting at all. */
    abstract boolean wanted(Arena a, LivingEntity z);

    /** Whether hitting {@code other} instead of {@code target} would cost something. */
    abstract boolean wrong(Arena a, LivingEntity target, LivingEntity other);

    /** Takes what {@code target} must be hit with in hand; whether it already was. */
    abstract boolean ready(Arena a, LivingEntity target);

    @Override
    public void tick(Arena a) {
        struck.values().removeIf(t -> a.ticks - t >= hitAgain);
        double reach = Raycast.entityReach() - REACH_MARGIN;
        List<LivingEntity> zombies = a.mobs(e -> e instanceof Zombie);
        zombies.removeIf(z -> z.getY() < a.middle.y - 1.5);
        a.sees(!zombies.isEmpty(), "zombies");
        Vec3 eye = a.player.getEyePosition();
        Map<Integer, LivingEntity> byId = new HashMap<>();
        List<Foes.Foe> foes = new ArrayList<>();
        for (LivingEntity z : zombies) {
            if (struck.containsKey(z.getId()) || !wanted(a, z)) {
                continue;
            }
            Vec3 point = z.getBoundingBox().getCenter();
            boolean blocked = !Foes.onlyHits(eye, point.subtract(eye), 64, z.getBoundingBox(), wrongOnes(a, z, zombies));
            byId.put(z.getId(), z);
            foes.add(new Foes.Foe(z.getId(), eye.distanceTo(point), Rotation.player().distanceTo(Rotation.toward(point)), blocked));
        }
        Foes.Foe pick = Foes.pick(foes, current, reach);
        if (pick == null) {
            current = -1;
            a.goTo(a.middle, 1);
            a.status = "Waiting for a zombie";
            return;
        }
        LivingEntity target = byId.get(pick.id());
        if (current != pick.id()) {
            a.log("goes for a zombie with '" + Arena.helmet(target) + "', one of " + zombies.size());
        }
        current = pick.id();
        a.status = "Hits: " + hits;
        a.goTo(Foes.standFor(a.middle, target.position(), reach - CLOSE, LEASH), 0.5);
        boolean inHand = ready(a, target);
        List<AABB> others = wrongOnes(a, target, zombies);
        AABB box = target.getBoundingBox();
        Vec3 look = a.player.getViewVector(1f);
        Vec3 aim = AimPoint.on(a.player, target, reach);
        if (!Foes.onlyHits(eye, aim.subtract(eye), reach, box, others)) {
            Vec3 clean = Foes.cleanPoint(eye, look, reach, box, others);
            aim = clean != null ? clean : aim;
        }
        a.aim(aim, TURN);
        // The click goes out next tick, after this tick's turn: both the look now and the one aimed at have to be clean.
        if (inHand && Raycast.isLookingAt(target) && Foes.onlyHits(eye, look, reach, box, others)
                && Foes.onlyHits(eye, aim.subtract(eye), reach, box, others)) {
            a.click();
            hits++;
            struck.put(target.getId(), a.ticks);
        }
    }

    private List<AABB> wrongOnes(Arena a, LivingEntity target, List<LivingEntity> zombies) {
        List<AABB> out = new ArrayList<>();
        for (LivingEntity z : zombies) {
            if (z != target && wrong(a, target, z)) {
                out.add(z.getBoundingBox());
            }
        }
        return out;
    }
}
