package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Where the player has been mining: every block a {@link BlockMiner} breaks, with the time. Mined ore grows back
 * after a while, so "heat" (recent mining nearby, fading with a two-minute half-life) is what the
 * macros' Avoid Fresh Holes steers away from: the next block is taken away from fresh holes and the next place to stand is the one
 * mined least lately. Forgotten after ten minutes, and when the world changes (a new lobby has its own ore).
 */
public final class MiningHeat {
    static final long HALF_LIFE_MS = 120_000;
    static final long KEEP_MS = 600_000;

    private static final Map<BlockPos, Long> MINED = new ConcurrentHashMap<>();
    private static Level level;

    private MiningHeat() {
    }

    public static void record(BlockPos pos) {
        record(pos, Clock.now());
    }

    /** Records a mined block at time {@code now} (tests pass their own clock). */
    public static void record(BlockPos pos, long now) {
        Level current = Minecraft.getInstance().level;
        if (current != level) {
            MINED.clear();
            level = current;
        }
        MINED.put(pos.immutable(), now);
        if (MINED.size() > 4096) {
            MINED.values().removeIf(t -> now - t > KEEP_MS);
        }
    }

    public static void clear() {
        MINED.clear();
    }

    public static int size() {
        return MINED.size();
    }

    /** Recent mining within {@code radius} of {@code center}: 1 per block mined just now, halving every two minutes. */
    public static double heat(double x, double y, double z, double radius, long now) {
        double r2 = radius * radius;
        double h = 0;
        for (Map.Entry<BlockPos, Long> e : MINED.entrySet()) {
            BlockPos p = e.getKey();
            long age = now - e.getValue();
            if (age > KEEP_MS) {
                continue;
            }
            double dx = p.getX() + 0.5 - x;
            double dy = p.getY() + 0.5 - y;
            double dz = p.getZ() + 0.5 - z;
            if (dx * dx + dy * dy + dz * dz <= r2) {
                h += Math.pow(0.5, age / (double) HALF_LIFE_MS);
            }
        }
        return h;
    }

    public static double heat(BlockPos center, double radius) {
        return heat(center.getX() + 0.5, center.getY() + 0.5, center.getZ() + 0.5, radius, Clock.now());
    }

    /**
     * Draws every remembered block, red when just mined fading to blue as it ages (Mined Blocks Heatmap). Call each
     * tick from the macro.
     */
    public static void render() {
        long now = Clock.now();
        for (Map.Entry<BlockPos, Long> e : MINED.entrySet()) {
            double f = Math.min(1.0, (now - e.getValue()) / (double) KEEP_MS);
            if (f >= 1.0) {
                continue;
            }
            int r = (int) (255 * (1 - f));
            int b = (int) (255 * f);
            int rgb = (r << 16) | (40 << 8) | b;
            Render3D.blockBox(e.getKey(), 0x90000000 | rgb, 0x40000000 | rgb, false);
        }
    }
}
