package io.github.bogdanvelicu.kelpie.util.client;


import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Tiny client-tick scheduler for deferred and repeating work, so modules never
 * spin up their own threads or {@code Thread.sleep}. Driven once per client tick
 * from {@code Kelpie} via {@link #tick()}; one tick is ~50&nbsp;ms at 20&nbsp;TPS.
 *
 * <p>All callbacks run on the client thread, so they may touch Minecraft state
 * freely. A task that throws is logged and dropped; it never breaks the loop.
 */
public final class Scheduler {
    @FunctionalInterface
    public interface Task {
        /** @return true to reschedule after the same delay, false to stop (one-shot). */
        boolean run();
    }

    private static final class Entry {
        final Task task;
        final int period;
        int remaining;

        Entry(Task task, int delayTicks, int period) {
            this.task = task;
            this.remaining = delayTicks;
            this.period = period;
        }
    }

    private static final List<Entry> TASKS = new ArrayList<>();
    private static final List<Entry> PENDING = new ArrayList<>();

    private Scheduler() {
    }

    /** Run {@code r} once after {@code ticks} client ticks (minimum 0 = next tick). */
    public static void after(int ticks, Runnable r) {
        add(new Entry(() -> { r.run(); return false; }, Math.max(0, ticks), 0));
    }

    /** Run {@code r} every {@code ticks} client ticks, starting {@code ticks} ticks from now. */
    public static void every(int ticks, Runnable r) {
        int p = Math.max(1, ticks);
        add(new Entry(() -> { r.run(); return true; }, p - 1, p));
    }

    /**
     * Repeat {@code task} every {@code ticks} ticks for as long as it returns true.
     * Starts {@code ticks} ticks from now.
     */
    public static void repeatWhile(int ticks, Task task) {
        int p = Math.max(1, ticks);
        add(new Entry(task, p - 1, p));
    }

    private static synchronized void add(Entry e) {
        PENDING.add(e);
    }

    /** Called once per client tick by Kelpie. Not for module use. */
    public static void tick() {
        synchronized (Scheduler.class) {
            if (!PENDING.isEmpty()) {
                TASKS.addAll(PENDING);
                PENDING.clear();
            }
        }
        for (Iterator<Entry> it = TASKS.iterator(); it.hasNext(); ) {
            Entry e = it.next();
            if (e.remaining > 0) {
                e.remaining--;
                continue;
            }
            boolean repeat;
            try {
                repeat = e.task.run();
            } catch (Throwable t) {
                io.github.bogdanvelicu.kelpie.Kelpie.LOGGER.error("Scheduled task failed", t);
                repeat = false;
            }
            if (repeat && e.period > 0) {
                e.remaining = e.period - 1; // this tick counts: the next run is period ticks after it
            } else {
                it.remove();
            }
        }
    }
}
