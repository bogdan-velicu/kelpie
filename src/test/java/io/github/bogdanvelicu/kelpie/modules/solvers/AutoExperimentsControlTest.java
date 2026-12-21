package io.github.bogdanvelicu.kelpie.modules.solvers;

import io.github.bogdanvelicu.kelpie.util.event.WorldListener;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When Auto Experiments keeps others from moving the player, and when it only waits. */
class AutoExperimentsControlTest {
    private boolean atTable = true;
    private final AutoExperiments module = new AutoExperiments() {
        @Override
        boolean tableInReachNow() {
            return atTable;
        }
    };

    @BeforeEach
    void enable() {
        module.setEnabled(true);
        assertFalse(module.hasControl(), "nothing begun");
    }

    @Test
    void leavingAGameAndWalkingAwayFreesThePlayer() {
        module.claimedSinceOpen = true;
        assertTrue(module.hasControl(), "about to open the table again");
        atTable = false;
        assertFalse(module.hasControl());
        atTable = true;
        assertTrue(module.hasControl(), "back at the table it goes on");
    }

    @Test
    void soDoesWalkingAwayWhileLevelsAreShort() {
        module.needLevels = 30;
        assertTrue(module.hasControl());
        atTable = false;
        assertFalse(module.hasControl());
    }

    @Test
    void aGameHasControlWhereverItsTableIs() {
        module.inGame = true;
        atTable = false;
        assertTrue(module.hasControl());
    }

    @Test
    void anotherWorldEndsAllOfIt() {
        module.inGame = true;
        module.claimedSinceOpen = true;
        module.needLevels = 30;
        WorldListener.fire();
        assertFalse(module.hasControl(), "even with a table in reach there");
        assertFalse(module.inGame || module.claimedSinceOpen || module.needLevels > 0);
        assertTrue(module.isEnabled());
    }
}
