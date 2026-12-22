package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import net.minecraft.world.entity.LivingEntity;

/** Discipline: each zombie is hit once, with the sword its helmet asks for. */
final class DisciplineRun extends ZombieRun {
    private boolean toldMissing;

    DisciplineRun() {
        super(20); // one hit does it; still there after a second, the hit was lost
    }

    private static int slotFor(Arena a, LivingEntity z) {
        String sword = Foes.swordFor(Arena.helmet(z));
        return sword == null ? -1 : Foes.slotOf(a.hotbar(), sword);
    }

    @Override
    boolean wanted(Arena a, LivingEntity z) {
        if (slotFor(a, z) >= 0) {
            return true;
        }
        if (!toldMissing) {
            toldMissing = true;
            a.log("no sword for a zombie with '" + Arena.helmet(z) + "', hotbar " + a.hotbar());
        }
        return false;
    }

    @Override
    boolean wrong(Arena a, LivingEntity target, LivingEntity other) {
        return !Arena.helmet(target).equals(Arena.helmet(other));
    }

    @Override
    boolean ready(Arena a, LivingEntity target) {
        return a.select(slotFor(a, target));
    }
}
