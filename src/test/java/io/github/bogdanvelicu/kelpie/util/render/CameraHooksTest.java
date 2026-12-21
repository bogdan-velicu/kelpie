package io.github.bogdanvelicu.kelpie.util.render;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bogdanvelicu.kelpie.modules.qol.FreeCam;
import io.github.bogdanvelicu.kelpie.modules.qol.Freelook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Which of several view overrides gets the camera. */
class CameraHooksTest {
    private final View look = new View(0);
    private final View otherLook = new View(0);
    private final View cam = new View(1);

    @AfterEach
    void uninstall() {
        CameraHooks.uninstall(look);
        CameraHooks.uninstall(otherLook);
        CameraHooks.uninstall(cam);
    }

    @Test
    void theHigherPriorityWinsWhateverTheOrder() {
        CameraHooks.install(look);
        CameraHooks.install(cam);
        assertSame(cam, CameraHooks.active());
        CameraHooks.install(look); // now the latest
        assertSame(cam, CameraHooks.active());
    }

    @Test
    void theOtherOneShowsWhenItEnds() {
        CameraHooks.install(cam);
        CameraHooks.install(look);
        cam.active = false;
        assertSame(look, CameraHooks.active());
        cam.active = true;
        CameraHooks.uninstall(cam);
        assertSame(look, CameraHooks.active());
        look.active = false;
        assertNull(CameraHooks.active());
    }

    @Test
    void theLatestOfEqualsWins() {
        CameraHooks.install(look);
        CameraHooks.install(otherLook);
        assertSame(otherLook, CameraHooks.active());
        CameraHooks.install(look);
        assertSame(look, CameraHooks.active());
    }

    @Test
    void freeCamGoesBeforeFreeLook() {
        assertTrue(new FreeCam().priority() > new Freelook().priority());
    }

    private static final class View implements CameraHooks.Override {
        private final int priority;
        private boolean active = true;

        View(int priority) {
            this.priority = priority;
        }

        @Override
        public boolean active() {
            return active;
        }

        @Override
        public int priority() {
            return priority;
        }

        @Override
        public float yaw() {
            return 0;
        }

        @Override
        public float pitch() {
            return 0;
        }

        @Override
        public void turn(double dx, double dy) {
        }

        @Override
        public boolean scroll(double amount) {
            return false;
        }
    }
}
