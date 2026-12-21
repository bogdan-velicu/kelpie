package io.github.bogdanvelicu.kelpie.util.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SchedulerTest {
    /** The ticks (1 = the next one) at which a task ran, out of {@code ticks}. */
    private static List<Integer> runs(int ticks, java.util.function.Consumer<Runnable> schedule) {
        List<Integer> at = new ArrayList<>();
        int[] now = {0};
        schedule.accept(() -> at.add(now[0]));
        for (now[0] = 1; now[0] <= ticks; now[0]++) {
            Scheduler.tick();
        }
        return List.copyOf(at);
    }

    @Test
    void everyTickIsEveryTick() {
        boolean[] go = {true};
        List<Integer> at = runs(5, r -> Scheduler.repeatWhile(1, () -> {
            r.run();
            return go[0];
        }));
        go[0] = false;
        Scheduler.tick();
        assertEquals(List.of(1, 2, 3, 4, 5), at);
    }

    @Test
    void everyThreeTicks() {
        boolean[] go = {true};
        List<Integer> at = runs(9, r -> Scheduler.repeatWhile(3, () -> {
            r.run();
            return go[0];
        }));
        go[0] = false;
        for (int i = 0; i < 3; i++) {
            Scheduler.tick();
        }
        assertEquals(List.of(3, 6, 9), at);
    }

    @Test
    void afterRunsOnce() {
        assertEquals(List.of(1), runs(4, r -> Scheduler.after(0, r)));
        assertEquals(List.of(3), runs(4, r -> Scheduler.after(2, r)));
    }
}
