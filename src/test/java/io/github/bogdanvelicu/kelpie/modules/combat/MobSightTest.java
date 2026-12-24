package io.github.bogdanvelicu.kelpie.modules.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MobSightTest {
    @Test
    void whatIsBehindOrBehindAWallIsNotSeen() {
        assertTrue(MobSight.inView(20, 30, true));
        assertFalse(MobSight.inView(20, 120, true));
        assertFalse(MobSight.inView(20, 30, false));
        assertTrue(MobSight.inView(3, 170, false), "right beside the player");
    }

    @Test
    void aMobIsNoticedAMomentAfterItComesIntoView() {
        MobSight s = new MobSight();
        assertFalse(s.knows(7, 1000));
        s.see(7, 1000);
        assertFalse(s.knows(7, 1100));
        s.see(7, 1000 + MobSight.NOTICE_MS);
        assertTrue(s.knows(7, 1000 + MobSight.NOTICE_MS));
    }

    @Test
    void itIsRememberedForAWhile() {
        MobSight s = new MobSight();
        s.know(7, 1000);
        assertTrue(s.knows(7, 1000));
        assertTrue(s.knows(7, 1000 + MobSight.REMEMBER_MS));
        assertFalse(s.knows(7, 1001 + MobSight.REMEMBER_MS));
        s.see(7, 5000 + MobSight.REMEMBER_MS);
        assertFalse(s.knows(7, 5000 + MobSight.REMEMBER_MS), "seen anew, noticed anew");
    }
}
