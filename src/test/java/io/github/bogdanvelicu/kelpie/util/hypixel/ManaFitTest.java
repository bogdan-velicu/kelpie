package io.github.bogdanvelicu.kelpie.util.hypixel;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ManaFit} against a simulated SkyBlock player: mana regenerates once a second (whole points, stopping at the
 * maximum), the action bar shows it once a second at a phase of its own, and a teleport's answer comes back a few
 * ticks after the click, sometimes after the next reading. The fit must find a cost and a regen it was never told.
 */
class ManaFitTest {
    /** A player whose gear makes a teleport cost {@code cost} and regen {@code regen} a second. */
    private static final class Player {
        final int max;
        final int cost;
        final double regen;
        double mana;
        Player(int max, int cost, double regen) {
            this.max = max;
            this.cost = cost;
            this.regen = regen;
            mana = max;
        }
    }

    /**
     * Plays {@code ticks} ticks: bursts of clicks every 3 ticks while mana lasts, then rests. Returns the fit.
     * {@code loreCost} is the starting guess (what the lore says, before gear the lore does not count).
     */
    private static ManaFit play(Player p, int ticks, int maxClicks, double loreCost, long seed) {
        Random r = new Random(seed);
        ManaFit fit = new ManaFit(new double[] {loreCost, 0}, 0.02 * p.max);
        ArrayDeque<long[]> inFlight = new ArrayDeque<>(); // {answer tick, readings at click, click ms}
        int clicks = 0;
        boolean burst = false;
        int phase = r.nextInt(20);
        for (int t = 0; t < ticks; t++) {
            if (t % 20 == 0) {
                p.mana = Math.min(p.max, p.mana + p.regen);
            }
            if (!burst && t > 25 && p.mana >= p.max * 0.9 && clicks < maxClicks) {
                burst = true;
            }
            if (burst && t % 3 == 0 && clicks < maxClicks) {
                if (p.mana >= p.cost) {
                    p.mana -= p.cost;
                    clicks++;
                    inFlight.add(new long[] {t + 2 + r.nextInt(4), fit.readings(), t * 50L});
                } else {
                    burst = false;
                }
            }
            while (!inFlight.isEmpty() && inFlight.peek()[0] <= t) {
                long[] c = inFlight.poll();
                fit.click(0, c[1], c[2]);
            }
            if (t % 20 == phase) {
                fit.reading(t * 50L, (int) Math.floor(p.mana), p.max);
            }
        }
        return fit;
    }

    @Test
    void oneTeleportAlreadyCorrectsTheLore() {
        // The lore says 45; Wise Dragon armour (which the lore does not count) makes it 30.
        ManaFit fit = play(new Player(472, 30, 9.44), 80, 1, 45, 1);
        System.out.printf("after one click: cost %.1f, regen %.2f%n", fit.cost(0), fit.regen());
        assertEquals(1, fit.observed(0));
        assertTrue(Math.abs(fit.cost(0) - 30) < 6, "one click should pull 45 most of the way to 30: " + fit.cost(0));
    }

    @Test
    void aMinuteOfTravelFindsCostAndRegenExactly() {
        for (int[] gear : new int[][] {{472, 12}, {472, 23}, {1500, 30}, {3200, 15}}) {
            double regen = gear[0] * 0.02 * 1.3; // a regen pet on top of base
            ManaFit fit = play(new Player(gear[0], gear[1], regen), 1200, 400, 45, gear[0] + gear[1]);
            System.out.printf("max %d, cost %d, regen %.2f: fitted cost %.2f, regen %.2f from %d clicks, %d windows%n",
                    gear[0], gear[1], regen, fit.cost(0), fit.regen(), fit.observed(0), fit.windows());
            assertEquals(gear[1], fit.cost(0), gear[1] * 0.05 + 0.3);
            assertEquals(regen, fit.regen(), regen * 0.1 + 0.3);
        }
    }

    @Test
    void readingsAtTheMaximumSayNothing() {
        ManaFit fit = new ManaFit(new double[] {45}, 9);
        fit.reading(0, 472, 472);
        fit.reading(1000, 472, 472);
        fit.reading(2000, 472, 472);
        assertEquals(0, fit.windows());
        assertEquals(45, fit.cost(0), 1e-9);
        assertEquals(9, fit.regen(), 1e-9);
    }
}
