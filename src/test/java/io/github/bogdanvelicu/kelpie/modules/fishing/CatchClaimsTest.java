package io.github.bogdanvelicu.kelpie.modules.fishing;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CatchClaimsTest {
    private static CatchClaims.Mob mob(int id, double x) {
        return new CatchClaims.Mob(id, x, 0, 0);
    }

    @Test
    void claimsWhatComesUpAtTheBobberOnce() {
        CatchClaims c = new CatchClaims();
        assertEquals(List.of(), c.tick(0, List.of(mob(1, 1))), "around before any catch");
        c.reeled(1_000, 0, 0, 0);
        assertEquals(List.of(2), c.tick(1_100, List.of(mob(1, 1), mob(2, 2), mob(3, 7))), "1 was here, 3 is too far off");
        assertEquals(List.of(), c.tick(1_150, List.of(mob(1, 1), mob(2, 2), mob(3, 2))), "each once; 3 only walked up");
        assertEquals(List.of(4), c.tick(3_000, List.of(mob(4, 0))));
        assertEquals(List.of(), c.tick(3_050, List.of(mob(5, 0))), "too late");
    }

    @Test
    void aMobPresentWhenReelingIsNotOurs() {
        CatchClaims c = new CatchClaims();
        c.tick(0, List.of());
        c.tick(50, List.of(mob(1, 0)));
        c.reeled(100, 0, 0, 0);
        assertEquals(List.of(), c.tick(150, List.of(mob(1, 0))));
    }

    @Test
    void fiveFailuresInARowAreTooMany() {
        FailStreak f = new FailStreak();
        for (int i = 0; i < 4; i++) {
            assertEquals(false, f.failed());
        }
        f.bite();
        for (int i = 0; i < 4; i++) {
            assertEquals(false, f.failed());
        }
        assertEquals(true, f.failed());
        assertEquals(5, f.count());
    }
}
