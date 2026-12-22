package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import net.minecraft.world.entity.LivingEntity;

/** Force: zombies are knocked outward, off the platform; the ones with a leather helmet cost points and are never hit. */
final class ForceRun extends ZombieRun {
    ForceRun() {
        super(10); // a mob takes no second hit within half a second
    }

    @Override
    boolean wanted(Arena a, LivingEntity z) {
        return !Arena.helmet(z).equals(Foes.PENALTY_HELMET);
    }

    @Override
    boolean wrong(Arena a, LivingEntity target, LivingEntity other) {
        return !wanted(a, other);
    }

    @Override
    boolean ready(Arena a, LivingEntity target) {
        return true;
    }
}
