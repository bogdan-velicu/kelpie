package io.github.bogdanvelicu.kelpie.util.client;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;

/**
 * The last right-click on a block or entity, from the game-mode hooks, so a module can repeat the click that opened
 * a menu (Hypixel opens many menus from a block or an entity, not always the vanilla one under them).
 */
public final class LastInteraction {
    /** What was clicked: exactly one of {@code block} and {@code entityId} is set. */
    public record Click(BlockHitResult block, int entityId, EntityHitResult entityHit, long ms) {
    }

    private static volatile Click last;

    private LastInteraction() {
    }

    public static void onBlock(BlockHitResult hit) {
        last = new Click(hit, -1, null, tick());
    }

    public static void onEntity(Entity entity, EntityHitResult hit) {
        last = new Click(null, entity.getId(), hit, tick());
    }

    /** The last click if it came within {@code ms} milliseconds, else null. */
    public static Click within(long ms) {
        Click c = last;
        return c != null && tick() - c.ms() <= ms ? c : null;
    }

    private static long tick() {
        return System.currentTimeMillis();
    }
}
