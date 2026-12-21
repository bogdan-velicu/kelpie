package io.github.bogdanvelicu.kelpie.util.world;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.Map;

/**
 * The crack stage (0-9) of blocks being broken, from every source the client draws cracks for: its own breaking and
 * the server's block-destruction packets (Hypixel slows the player's own breaking and sends the crack itself). Lets a
 * miner tell a block that is really breaking from one the server is not progressing.
 */
public final class BreakProgress {
    /** A block's last stage and when it last went up (ms); {@code resets} counts drops without the block breaking. */
    public static final class Crack {
        public int stage = -1;
        public long advancedAt;
        public int resets;
    }

    /** Per block and breaker: the client's own breaking and the server's packets report separately. */
    private record Key(BlockPos pos, int breaker) {
    }

    private static final Map<Key, Crack> CRACKS = new HashMap<>();
    /** Blocks other players cracked, and when (ms): where someone is mining right now. */
    private static final Map<BlockPos, Long> OTHERS = new HashMap<>();
    private static long lastAny;

    private BreakProgress() {
    }

    /** From {@code ClientLevel.destroyBlockProgress}: {@code stage} 0-9, anything else clears the crack. */
    public static void on(int breaker, BlockPos pos, int stage) {
        long now = Clock.now();
        Key k = new Key(pos.immutable(), breaker);
        if (stage < 0 || stage > 9) {
            CRACKS.remove(k);
            return;
        }
        // 0: Hypixel's crack for the player's own breaking. A crack on the block under the player's own crosshair is
        // theirs whatever id it came with: Hypixel sends some with a made-up entity id, and counting those as another
        // player's left titanium next to the player "claimed" (titanium in reach passed over for
        // a cluster 33 blocks up).
        if (breaker != 0 && breaker != selfId() && !underOwnCrosshair(pos)) {
            OTHERS.put(k.pos(), now);
            if (OTHERS.size() > 512) {
                OTHERS.values().removeIf(t -> now - t > 60_000);
            }
        }
        Crack c = CRACKS.computeIfAbsent(k, x -> new Crack());
        if (stage > c.stage) {
            c.advancedAt = now;
            lastAny = now;
        } else if (stage < c.stage) {
            c.resets++;
            c.advancedAt = now;
        }
        c.stage = stage;
        if (CRACKS.size() > 256) {
            CRACKS.values().removeIf(x -> now - x.advancedAt > 60_000);
        }
    }

    /**
     * The crack on {@code pos} over all breakers (highest stage, latest gain, all resets), or null when there is none.
     */
    public static Crack at(BlockPos pos) {
        Crack out = null;
        for (Map.Entry<Key, Crack> e : CRACKS.entrySet()) {
            if (e.getKey().pos().equals(pos)) {
                Crack c = e.getValue();
                if (out == null) {
                    out = new Crack();
                }
                out.stage = Math.max(out.stage, c.stage);
                out.advancedAt = Math.max(out.advancedAt, c.advancedAt);
                out.resets += c.resets;
            }
        }
        return out;
    }

    private static boolean underOwnCrosshair(BlockPos pos) {
        var hit = net.minecraft.client.Minecraft.getInstance().hitResult;
        return hit instanceof net.minecraft.world.phys.BlockHitResult b && b.getType() != net.minecraft.world.phys.HitResult.Type.MISS
                && b.getBlockPos().equals(pos);
    }

    private static int selfId() {
        var p = net.minecraft.client.Minecraft.getInstance().player;
        return p == null ? Integer.MIN_VALUE : p.getId();
    }

    /** Whether another player cracked a block within {@code radius} of {@code center} in the last {@code ms}. */
    public static boolean othersBreakingNear(BlockPos center, double radius, long ms) {
        long now = Clock.now();
        double r2 = radius * radius;
        for (Map.Entry<BlockPos, Long> e : OTHERS.entrySet()) {
            if (now - e.getValue() < ms && e.getKey().distSqr(center) <= r2) {
                return true;
            }
        }
        return false;
    }

    /** Forgets {@code pos} (a new attempt on it starts from scratch). */
    public static void forget(BlockPos pos) {
        CRACKS.keySet().removeIf(k -> k.pos().equals(pos));
    }

    /** Whether any crack advanced in the last {@code ms}: progress is being reported at all. */
    public static boolean seenWithin(long ms) {
        return Clock.now() - lastAny < ms;
    }
}
