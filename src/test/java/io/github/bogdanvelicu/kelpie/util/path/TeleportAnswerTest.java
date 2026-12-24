package io.github.bogdanvelicu.kelpie.util.path;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** From a run in which the macro chose another goal right after a teleport click, and then ran back to where it had been. */
class TeleportAnswerTest {
    private static final Vec3 FROM = new Vec3(13.15, 145, -14.25);
    private final TeleportAnswer answer = new TeleportAnswer();

    @Test
    void waitsUntilThePlayerIsMoved() {
        assertFalse(answer.due(FROM, 0), "no click");
        answer.clicked(FROM, 0, 1_000);
        assertTrue(answer.due(FROM, 1_050));
        assertTrue(answer.due(FROM, 1_300));
        assertFalse(answer.due(new Vec3(16.57, 147, -6.89), 1_350), "the teleport came");
        assertFalse(answer.due(new Vec3(16.57, 147, -6.89), 1_400));
    }

    @Test
    void notForAClickThatIsRefusedOrTakenBack() {
        answer.clicked(FROM, 0, 1_000);
        assertFalse(answer.due(FROM, 1_000 + 50 * (PathExecutor.ANSWER_TICKS + 1)), "refused");
        answer.clicked(FROM, 0, 5_000);
        answer.dropped();
        assertFalse(answer.due(FROM, 5_050));
    }
}
