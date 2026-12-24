package io.github.bogdanvelicu.kelpie.modules.common;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which mob a macro hits back at. The first case is a Star Sentry that kept hitting the player while they mined. */
class FightBackTest {
    private static final Vec3 FEET = new Vec3(26.3, 129, 27.11);
    private final FightBack fight = new FightBack(s -> { });

    private static FightBack.Near mob(int id, double x, double z, double lookX, double lookZ) {
        return new FightBack.Near(id, new Vec3(x, 129, z), new Vec3(lookX, 0, lookZ), false);
    }

    @Test
    void theSentryBesideThePlayer() {
        var beside = mob(1, 26.7, 26.2, 0, 1);
        var far = mob(2, 39.3, 24.3, -1, 0);
        assertEquals(-1, fight.update(false, FEET, List.of(beside, far)), "nobody was hit yet");
        assertEquals(1, fight.update(true, FEET, List.of(far, beside)));
        assertEquals(1, fight.update(false, FEET, List.of(far, beside)), "kept until it is dead");
        assertEquals(-1, fight.update(false, FEET, List.of(far)), "dead");
    }

    @Test
    void healthLostToNoMobIsNobodys() {
        assertEquals(-1, fight.update(true, FEET, List.of()));
        assertEquals(-1, fight.update(true, FEET, List.of(mob(1, 28.5, 27.1, 1, 0))), "it looks away");
        assertEquals(-1, fight.update(true, FEET, List.of(mob(1, 32, 27.1, -1, 0))), "too far to have hit");
    }

    @Test
    void theOneTheGameNames() {
        var shooter = new FightBack.Near(2, new Vec3(33, 129, 27.1), new Vec3(1, 0, 0), true);
        assertEquals(2, fight.update(true, FEET, List.of(mob(1, 27.5, 27.1, -1, 0), shooter)));
    }

    @Test
    void oneThatDoesNotDieIsLeftForAWhile() {
        var m = List.of(mob(1, 27.5, 27.1, -1, 0));
        assertEquals(1, fight.update(true, FEET, m));
        for (int i = 0; i < FightBack.LIMIT; i++) {
            assertEquals(1, fight.update(false, FEET, m));
        }
        assertEquals(-1, fight.update(true, FEET, m));
        for (int i = 0; i < FightBack.REST; i++) {
            fight.update(false, FEET, m);
        }
        assertEquals(1, fight.update(true, FEET, m), "it still attacks: try again");
    }
}
