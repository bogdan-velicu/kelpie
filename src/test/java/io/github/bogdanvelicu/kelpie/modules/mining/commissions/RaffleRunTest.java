package io.github.bogdanvelicu.kelpie.modules.mining.commissions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bogdanvelicu.kelpie.modules.mining.commissions.RaffleRun.Phase;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** When the Raffle run collects and when it heads for the box. */
class RaffleRunTest {
    @Test
    void collectsWhileThereIsTime() {
        // 30 tickets, 2 minutes left, the box 60 blocks off (10 s back + 20 s margin): keep collecting
        assertEquals(Phase.COLLECT, RaffleRun.decide(30, 120, 60, true));
        assertEquals(Phase.COLLECT, RaffleRun.decide(0, 20, 60, true));
    }

    @Test
    void headsBackWhenTheTripBackTakesWhatIsLeft() {
        assertEquals(Phase.DEPOSIT, RaffleRun.decide(30, 30, 60, true));   // 30 s left, 10 s trip + 20 s margin
        assertEquals(Phase.DEPOSIT, RaffleRun.decide(1, 25, 30, true));
    }

    @Test
    void handsInABatchNearTheBoxOrWithNothingLeftToPick() {
        assertEquals(Phase.DEPOSIT, RaffleRun.decide(RaffleRun.BATCH, 150, 80, true));
        assertEquals(Phase.DEPOSIT, RaffleRun.decide(5, 150, 6, true));
        assertEquals(Phase.DEPOSIT, RaffleRun.decide(5, 150, 80, false));
        assertEquals(Phase.WAIT, RaffleRun.decide(0, 150, 80, false));
    }

    @Test
    void timeUnknownStillHandsInOnTheOtherRules() {
        assertEquals(Phase.COLLECT, RaffleRun.decide(20, -1, 60, true));
        assertEquals(Phase.DEPOSIT, RaffleRun.decide(20, -1, 5, true));
    }

    @Test
    void climbingCostsMoreThanDropping() {
        Vec3 at = new Vec3(0, 100, 0);
        assertTrue(RaffleRun.cost(at, new Vec3(5, 110, 0)) > RaffleRun.cost(at, new Vec3(5, 90, 0)));
        assertTrue(RaffleRun.cost(at, new Vec3(12, 100, 0)) > RaffleRun.cost(at, new Vec3(5, 103, 0)));
    }
}
