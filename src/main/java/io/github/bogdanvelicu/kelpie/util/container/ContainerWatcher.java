package io.github.bogdanvelicu.kelpie.util.container;

import io.github.bogdanvelicu.kelpie.util.client.Scheduler;

import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/**
 * Waiting for a container GUI to open, without polling state machines in every module.
 *
 * <pre>{@code
 * ContainerWatcher.awaitOpen(t -> t.startsWith("Auctions"), 60).thenAccept(id -> {
 *     if (id < 0) { fail("menu did not open"); return; }
 *     int slot = ContainerUtil.findByName("Create Auction");
 *     ...
 * });
 * }</pre>
 *
 * <p>The returned future is completed <b>on the client thread</b> (from a {@link Scheduler} task), so
 * callbacks may read and click the container directly. It completes with the container id once a
 * container whose §-stripped title matches is open <i>and its grid has received at least one item</i>
 * (server GUIs arrive as an empty window first, then the contents), or with {@code -1} on timeout. It
 * never completes exceptionally. For a sequence of clicks, {@code InputSequence.waitForContainer} is
 * usually simpler.
 */
public final class ContainerWatcher {
    private ContainerWatcher() {
    }

    /** Wait up to {@code timeoutTicks} (&le; 0 = forever) for a matching container with contents. */
    public static CompletableFuture<Integer> awaitOpen(Predicate<String> title, int timeoutTicks) {
        return awaitOpen(title, timeoutTicks, true);
    }

    /**
     * Wait for a matching container; with {@code requireItems = false} it completes as soon as the window
     * opens, even before the server filled it.
     */
    public static CompletableFuture<Integer> awaitOpen(Predicate<String> title, int timeoutTicks, boolean requireItems) {
        CompletableFuture<Integer> f = new CompletableFuture<>();
        if (check(title, requireItems)) {
            f.complete(ContainerUtil.containerId());
            return f;
        }
        int[] waited = {0};
        Scheduler.repeatWhile(1, () -> {
            if (f.isDone()) {
                return false;
            }
            if (check(title, requireItems)) {
                f.complete(ContainerUtil.containerId());
                return false;
            }
            if (timeoutTicks > 0 && ++waited[0] >= timeoutTicks) {
                f.complete(-1);
                return false;
            }
            return true;
        });
        return f;
    }

    /** Wait for the open container to close (or a different one to replace it); completes {@code true}. */
    public static CompletableFuture<Boolean> awaitClose(int timeoutTicks) {
        CompletableFuture<Boolean> f = new CompletableFuture<>();
        int id = ContainerUtil.containerId();
        if (id < 0) {
            f.complete(true);
            return f;
        }
        int[] waited = {0};
        Scheduler.repeatWhile(1, () -> {
            if (f.isDone()) {
                return false;
            }
            if (ContainerUtil.containerId() != id) {
                f.complete(true);
                return false;
            }
            if (timeoutTicks > 0 && ++waited[0] >= timeoutTicks) {
                f.complete(false);
                return false;
            }
            return true;
        });
        return f;
    }

    private static boolean check(Predicate<String> title, boolean requireItems) {
        if (!ContainerUtil.isOpen() || !title.test(ContainerUtil.title())) {
            return false;
        }
        return !requireItems || ContainerUtil.find(s -> !s.isEmpty()) >= 0;
    }
}
