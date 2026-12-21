package io.github.bogdanvelicu.kelpie.modules.qol;

/** Decides each tick, while the module is on, whether Free Look shows its view. */
final class FreelookTrigger {
    enum Decision {
        VIEW,
        NO_VIEW,
        /** Toggle mode: the player ended it, so the module goes off with it. */
        MODULE_OFF
    }

    /** Hold mode: the player ended the view with the key still held; it stays ended until the key is let go. */
    private boolean endedWhileHeld;

    /**
     * @param hold              Hold mode, else Toggle
     * @param keyHeld           the extra key is down
     * @param keyPressed        the extra key was pressed since the last tick
     * @param perspectiveChosen the player changed the perspective while the view was shown
     */
    Decision tick(boolean hold, boolean keyHeld, boolean keyPressed, boolean perspectiveChosen) {
        if (!hold) {
            endedWhileHeld = false;
            return keyPressed || perspectiveChosen ? Decision.MODULE_OFF : Decision.VIEW;
        }
        endedWhileHeld = keyHeld && (endedWhileHeld || perspectiveChosen);
        return keyHeld && !endedWhileHeld ? Decision.VIEW : Decision.NO_VIEW;
    }
}
