package io.github.bogdanvelicu.kelpie.util.input;

import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;

/**
 * Which entity the player's left clicks really struck. A click a module asks for goes out a tick later, when the crosshair
 * may be on something else or nothing: ask here afterwards rather than taking the hit for granted. Client thread only.
 */
public final class Strikes {
    private static Entity last;
    private static int count;

    private Strikes() {
    }

    static void init() {
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide()) {
                last = entity;
                count++;
            }
            return InteractionResult.PASS;
        });
    }

    /** How many there were so far: keep it when asking for a click, to see whether one came since. */
    public static int count() {
        return count;
    }

    /** What was struck last, or null. */
    public static Entity last() {
        return last;
    }

    /** Nothing of an old world is kept. */
    static void forget() {
        last = null;
    }
}
