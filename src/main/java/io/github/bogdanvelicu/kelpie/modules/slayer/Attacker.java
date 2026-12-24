package io.github.bogdanvelicu.kelpie.modules.slayer;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;

/** A way of fighting: which slot each phase needs, how near, and hitting. The {@link Hands} hold the items. */
interface Attacker {
    /** The hotbar slot (0 to 8) to hold. */
    int slot(Brain.Weapon weapon);

    /** The distance (blocks) from the boss it works best at. */
    double range(Brain.Weapon weapon);

    /**
     * Called every tick with the slot in hand and the boss to be hit: aims, and clicks when it would hit.
     *
     * @return whether it has the camera; false when the boss cannot be hit from here
     */
    boolean attack(LocalPlayer p, Entity boss, Brain.Weapon weapon);

    /** Lets go of the camera; the next {@link #attack} takes it again. */
    void stop();

    /** A line for the log. */
    String describe();
}
