package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.RegionWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * Where the walker's camera turning goes on the random Mines routes ({@link WalkSimTest#walksRandomRoutesInTheMines}):
 * each degree is put down to the move of the node being walked to, the steering branch, and whether the player
 * stands on a slab or stair. "Wobble" is turning undone within a second (turn one way, then back): jerking, as
 * opposed to following a real bend.
 */
class WalkTurnReportTest {
    @BeforeAll
    static void boot() {
        WalkSimTest.boot();
    }

    @Test
    void report() {
        Path cache = RegionWorld.minesCache();
        Assumptions.assumeTrue(cache != null, "no Mines cache here");
        RegionWorld w = new RegionWorld(cache);
        Random rnd = new Random(7);
        Map<String, double[]> by = new TreeMap<>(); // key -> {turn, wobble, ticks}
        double[] total = new double[4]; // turn, wobble, ticks, blocks
        List<String> worst = new ArrayList<>();
        int tried = 0;
        for (int attempt = 0; attempt < 4000 && tried < 60; attempt++) {
            BlockPos a = WalkSimTest.standable(w, -200 + rnd.nextInt(400), 140 + rnd.nextInt(70), -150 + rnd.nextInt(450));
            if (a == null) {
                continue;
            }
            BlockPos b = WalkSimTest.standable(w, a.getX() - 20 + rnd.nextInt(41), a.getY() - 6 + rnd.nextInt(13), a.getZ() - 20 + rnd.nextInt(41));
            if (b == null || b.distManhattan(a) < 8) {
                continue;
            }
            BlockSnapshot snap = w.snapshot(Math.min(a.getX(), b.getX()) - 24, Math.min(a.getY(), b.getY()) - 12,
                    Math.min(a.getZ(), b.getZ()) - 24, Math.max(a.getX(), b.getX()) + 24, Math.max(a.getY(), b.getY()) + 12,
                    Math.max(a.getZ(), b.getZ()) + 24);
            PathResult r = Pathfinder.search(snap, a, Goal.block(b), new PathSettings().allowWater(false)
                    .applyJumpBoost(WalkSimTest.HYPIXEL.jumpBoost() - 1), () -> false, System.nanoTime());
            if (r.status() != PathResult.Status.FOUND || r.nodes().size() < 6) {
                continue;
            }
            tried++;
            List<float[]> turns = new ArrayList<>();
            List<String> keys = new ArrayList<>();
            double[] route = new double[2];
            SimWalk.OBSERVER = (path, index, step, steer, turned, pos) -> {
                PathNode t = path.get(index);
                var under = w.state((int) Math.floor(pos.x), (int) Math.floor(pos.y - 0.01), (int) Math.floor(pos.z));
                boolean slab = under != null && (under.getBlock() instanceof SlabBlock || under.getBlock() instanceof StairBlock);
                turns.add(new float[] {turned});
                keys.add(t.move() + " | " + steer.lastBranch + (slab ? " | on slab/stair" : ""));
                route[0] += Math.abs(turned);
            };
            SimWalk.Result res = SimWalk.walk(w, r.nodes(), WalkSimTest.HYPIXEL, 20 * 30);
            SimWalk.OBSERVER = null;
            // wobble: the part of each tick's turn that is undone within the next 20 ticks
            for (int i = 0; i < turns.size(); i++) {
                float tv = turns.get(i)[0];
                double net = 0, abs = 0;
                for (int j = i; j < Math.min(turns.size(), i + 20); j++) {
                    net += turns.get(j)[0];
                    abs += Math.abs(turns.get(j)[0]);
                }
                double wob = abs < 1e-6 ? 0 : Math.abs(tv) * (1 - Math.abs(net) / abs);
                double[] e = by.computeIfAbsent(keys.get(i), k -> new double[3]);
                e[0] += Math.abs(tv);
                e[1] += wob;
                e[2]++;
                total[1] += wob;
                route[1] += wob;
            }
            total[0] += route[0];
            total[2] += turns.size();
            double blocks = 0;
            for (int i = 1; i < res.track().size(); i++) {
                blocks += res.track().get(i).subtract(res.track().get(i - 1)).horizontalDistance();
            }
            total[3] += blocks;
            worst.add(String.format(Locale.ROOT, "%6.0f deg wobble, %5.0f turn, %3.0f blocks  %s -> %s", route[1], route[0],
                    blocks, a.toShortString(), b.toShortString()));
        }
        System.out.printf(Locale.ROOT, "[turns] %d routes: %.0f deg turned, %.0f wobble, over %.0f blocks (%.1f deg/block, %.1f wobble/block)%n",
                tried, total[0], total[1], total[3], total[0] / total[3], total[1] / total[3]);
        by.entrySet().stream().sorted((x, y) -> Double.compare(y.getValue()[1], x.getValue()[1])).limit(16)
                .forEach(e -> System.out.printf(Locale.ROOT, "[turns] %6.0f wobble %6.0f turn %5.0f ticks  %s%n",
                        e.getValue()[1], e.getValue()[0], e.getValue()[2], e.getKey()));
        worst.sort((x, y) -> y.compareTo(x));
        worst.stream().limit(6).forEach(s -> System.out.println("[turns] worst " + s));
    }
}
