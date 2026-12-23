package io.github.bogdanvelicu.kelpie.modules.slayer;

import io.github.bogdanvelicu.kelpie.modules.combat.MobChoice;

/**
 * Whether the farm goes on with the mob it has begun to hit, whatever else has come nearer. Endermen teleport when hit, so
 * the nearest is soon another one: going by that alone left mob after mob half dead, the own miniboss among them. Knows
 * nothing of Minecraft.
 */
final class Finish {
    private Finish() {
    }

    /**
     * @param struck     the player has hit it
     * @param own        it is the player's own miniboss
     * @param ownWaits   it is not, and there is one
     * @param away       it has to be walked to
     * @param fromPlayer blocks from the player to it
     * @param fromHome   blocks from the middle of the farm to it
     */
    static boolean goesOn(boolean struck, boolean own, boolean ownWaits, boolean away, double fromPlayer, double fromHome) {
        if (!struck || fromHome > EndermanFarm.RADIUS) {
            return false;
        }
        return own || fromPlayer <= MobChoice.DETOUR && !(ownWaits && away);
    }
}
