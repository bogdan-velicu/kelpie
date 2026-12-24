package io.github.bogdanvelicu.kelpie.modules.slayer;

import io.github.bogdanvelicu.kelpie.modules.common.Attack;
import io.github.bogdanvelicu.kelpie.modules.common.Weapon;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;

import java.util.function.Consumer;
import java.util.function.Supplier;

/** A shortbow for the hit phases, where every arrow counts, and the katana for the damage; without a bow the blade does both. */
final class BowAndBlade implements Attacker {
    /** Ticks between two hits with the blade. The bow goes by its own cooldown. */
    private static final int GAP = 2;
    private static final float AIM_SPEED = 25;
    private static final double BOW_RANGE = 10;
    private static final double BLADE_RANGE = 2.4;

    private final Object owner;
    private final Supplier<Loadout> loadout;
    private final Consumer<String> log;
    /** The bow turned out to be of no use: no arrows, or none that hurt Endermen. */
    private boolean bowUseless;

    private Attack attack;
    private Entity target;
    private int with = -1;

    BowAndBlade(Object owner, Supplier<Loadout> loadout, Consumer<String> log) {
        this.owner = owner;
        this.loadout = loadout;
        this.log = log;
    }

    private boolean shoots(Brain.Weapon weapon) {
        return weapon == Brain.Weapon.HITS && loadout.get().bow() >= 0 && !bowUseless;
    }

    @Override
    public int slot(Brain.Weapon weapon) {
        return shoots(weapon) ? loadout.get().bow() : loadout.get().melee();
    }

    @Override
    public double range(Brain.Weapon weapon) {
        return shoots(weapon) ? BOW_RANGE : BLADE_RANGE;
    }

    @Override
    public boolean attack(LocalPlayer p, Entity boss, Brain.Weapon weapon) {
        int slot = InputManager.selectedHotbar();
        if (attack == null || target != boss || with != slot) {
            stop();
            Weapon held = Weapon.of(slot, p.getInventory().getItem(slot));
            if (held == null) {
                return false;
            }
            attack = Attack.with(owner, held.shortbow() ? fastest(held) : held, boss, AIM_SPEED, GAP);
            if (shoots(weapon)) {
                attack.aimLow();
            }
            target = boss;
            with = slot;
        }
        switch (attack.tick(p)) {
            case NO_LINE -> {
                return false;
            }
            case CANT_HURT, NO_ARROWS -> {
                bowUseless = true;
                log.accept("the bow is of no use here (no arrows, or none that hurt Endermen): the blade does the hit phases too");
                return false;
            }
            default -> {
            }
        }
        return true;
    }

    /**
     * The bow as with all the attack speed there is, for when the tab list does not show the player's: a click too many is
     * nothing, but at the bow's own pace a hit phase takes twice as long, and the boss leaves after four minutes.
     */
    private static Weapon fastest(Weapon w) {
        return new Weapon(w.slot(), w.id(), w.name(), w.style(), true, w.shotCooldown(), 100, w.hurtsEndermen(), w.ability());
    }

    @Override
    public void stop() {
        if (attack != null) {
            attack.stop();
        }
    }

    @Override
    public String describe() {
        Loadout l = loadout.get();
        return "hit phase with " + (l.bow() >= 0 ? "a shortbow in slot " + (l.bow() + 1) : "what is in slot " + (l.melee() + 1))
                + ", damage with " + (l.katana() ? "a katana" : "what is") + " in slot " + (l.melee() + 1);
    }
}
