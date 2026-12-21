package io.github.bogdanvelicu.kelpie.modules.mining;

import io.github.bogdanvelicu.kelpie.util.client.ChatUtil;

/**
 * Clearing the Glacite Tunnels' cold: warp to the Base Camp and wait for the campfire's chat line. The macro calls
 * {@link #start} when it is too cold, passes chat on, and calls {@link #tick} until the result is no longer
 * {@link Status#WAITING}. A warp that brings no campfire line (refused, or lost in a lobby change) is sent again.
 */
public final class ColdReset {
    public enum Status { WAITING, WARM, FAILED }

    /** Ticks to wait for the campfire's line before warping again. */
    static final int TRY_TICKS = 200;
    static final int TRIES = 3;
    /** "The warmth of the campfire reduced your ❄ Cold to 0!" */
    static final String WARMED = "campfire reduced your ❄ Cold to 0";

    private final Runnable warp;
    private boolean running;
    private boolean warm;
    private int tries;
    private int ticks;

    public ColdReset() {
        this(() -> ChatUtil.command("warp camp"));
    }

    ColdReset(Runnable warp) {
        this.warp = warp;
    }

    public void start() {
        running = true;
        warm = false;
        tries = 0;
        warp();
    }

    /** Forgets a reset in progress. */
    public void cancel() {
        running = false;
    }

    /** True from {@link #start} until {@link #tick} has reported how it ended. */
    public boolean running() {
        return running;
    }

    public void onChat(String text) {
        warm |= running && text.contains(WARMED);
    }

    public Status tick() {
        if (warm) {
            running = false;
            return Status.WARM;
        }
        if (++ticks < TRY_TICKS) {
            return Status.WAITING;
        }
        if (tries == TRIES) {
            running = false;
            return Status.FAILED;
        }
        warp();
        return Status.WAITING;
    }

    private void warp() {
        tries++;
        ticks = 0;
        warp.run();
    }
}
