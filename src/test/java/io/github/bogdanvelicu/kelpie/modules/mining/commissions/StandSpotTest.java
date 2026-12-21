package io.github.bogdanvelicu.kelpie.modules.mining.commissions;

import io.github.bogdanvelicu.kelpie.modules.mining.MiningBlocks;
import io.github.bogdanvelicu.kelpie.testing.RegionWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Where a mithril commission stands, on the cached Dwarven Mines: with the rank weights the spot should have blue wool
 * (High Mithril) in reach, as players' spots do, not a corner of gray wool and prismarine.
 */
class StandSpotTest {
    static final double REACH = 4.5;

    @Test
    void mithrilSpotsHaveBlueWoolInReach() {
        Path cache = RegionWorld.minesCache();
        Assumptions.assumeTrue(cache != null, "no Mines cache here");
        RegionWorld w = new RegionWorld(cache); // starts the registries MiningBlocks needs
        List<MiningBlocks.Kind> MITHRIL = List.of(MiningBlocks.HIGH_MITHRIL, MiningBlocks.MEDIUM_MITHRIL,
                MiningBlocks.LOW_MITHRIL);
        int better = 0, areas = 0;
        StringBuilder out = new StringBuilder();
        for (BlockPos c : List.of(new BlockPos(-130, 174, -50), new BlockPos(-140, 177, -41), new BlockPos(40, 128, 40),
                new BlockPos(130, 154, 30))) {
            List<BlockPos> blocks = new ArrayList<>();
            for (BlockPos q : BlockPos.betweenClosed(c.offset(-20, -12, -20), c.offset(20, 12, 20))) {
                BlockState s = w.getBlockState(q);
                if (MITHRIL.stream().anyMatch(k -> k.matches(s))) {
                    blocks.add(q.immutable());
                }
            }
            if (blocks.isEmpty()) {
                continue;
            }
            ToIntFunction<BlockPos> rank = b -> {
                BlockState s = w.getBlockState(b);
                return MITHRIL.stream().filter(k -> k.matches(s)).mapToInt(k -> 3 - MITHRIL.indexOf(k)).max().orElse(1);
            };
            ToIntFunction<BlockPos> steep = b -> CommissionMacroBase.spotWeight(rank.applyAsInt(b));
            Vec3 from = Vec3.atBottomCenterOf(c);
            BlockPos before = CommissionMacroBase.standSpot(w, blocks, rank, from, REACH, new HashSet<>(), 0);
            long t0 = System.nanoTime();
            BlockPos after = CommissionMacroBase.standSpot(w, blocks, steep, from, REACH, new HashSet<>(), 0);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            out.append(String.format(Locale.ROOT, "%n    search took %d ms over %d blocks", ms, blocks.size()));
            int blueBefore = blue(w, blocks, before), blueAfter = blue(w, blocks, after);
            out.append(String.format(Locale.ROOT, "%n  near %s: linear %s (%d blue, %d ore) -> steep %s (%d blue, %d ore)",
                    c.toShortString(), before == null ? "-" : before.toShortString(), blueBefore, ore(blocks, before),
                    after == null ? "-" : after.toShortString(), blueAfter, ore(blocks, after)));
            List<BlockPos> blues = blocks.stream().filter(b -> MiningBlocks.HIGH_MITHRIL.matches(w.getBlockState(b))).toList();
            BlockPos blueBest = blues.isEmpty() ? null : CommissionMacroBase.standSpot(w, blues, b -> 1, from, REACH, new HashSet<>(), 0);
            out.append(String.format(Locale.ROOT, "%n    %d blue of %d ore in the box; most blue at %s (%d blue, %d ore, %.0f away)",
                    blues.size(), blocks.size(), blueBest == null ? "-" : blueBest.toShortString(), blue(w, blocks, blueBest),
                    ore(blocks, blueBest), blueBest == null ? 0 : Math.sqrt(blueBest.distSqr(c))));
            areas++;
            if (blueAfter >= blueBefore) {
                better++;
            }
            boolean anyBlue = blocks.stream().anyMatch(b -> MiningBlocks.HIGH_MITHRIL.matches(w.getBlockState(b)));
            assertTrue(!anyBlue || blueAfter > 0, "no blue wool in reach of the spot near " + c.toShortString() + out);
        }
        System.out.println("[stand-spots]" + out);
        assertTrue(areas > 0 && better == areas, "steep weights lost blue wool somewhere:" + out);
    }

    private static int blue(RegionWorld w, List<BlockPos> blocks, BlockPos spot) {
        return spot == null ? 0 : (int) CommissionMacroBase.reachScore(blocks,
                b -> MiningBlocks.HIGH_MITHRIL.matches(w.getBlockState(b)) ? 1 : 0, eye(spot), REACH);
    }

    private static int ore(List<BlockPos> blocks, BlockPos spot) {
        return spot == null ? 0 : (int) CommissionMacroBase.reachScore(blocks, b -> 1, eye(spot), REACH);
    }

    private static Vec3 eye(BlockPos p) {
        return new Vec3(p.getX() + 0.5, p.getY() + 1.62, p.getZ() + 0.5);
    }
}
