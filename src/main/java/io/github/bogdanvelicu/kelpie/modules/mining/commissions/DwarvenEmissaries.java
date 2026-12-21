package io.github.bogdanvelicu.kelpie.modules.mining.commissions;

import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * Where the Dwarven Mines Emissaries stand (they hand out and claim commissions, unlocked by commission milestone I).
 * Ceanna, Eliza, Fraiser and Lilith were checked live; all seven match the SkyBlock wiki's Emissaries page
 * (2026-12-18). There is no Great Ice Wall Emissary; Sisko (Crystal Nucleus) and Lissandra (Dwarven Base Camp)
 * stand outside the Mines.
 */
public final class DwarvenEmissaries {
    public record Emissary(String name, String area, BlockPos pos) {
    }

    public static final List<Emissary> ALL = List.of(
            new Emissary("Lilith", "Lava Springs", new BlockPos(58, 198, -8)),
            new Emissary("Ceanna", "Cliffside Veins", new BlockPos(42, 134, 22)),
            new Emissary("Fraiser", "Upper Mines", new BlockPos(-132, 174, -50)),
            new Emissary("Carlton", "Rampart's Quarry", new BlockPos(-72, 153, -10)),
            new Emissary("Wilson", "Royal Mines", new BlockPos(171, 150, 31)),
            new Emissary("Eliza", "Dwarven Village", new BlockPos(-37, 200, -131)),
            new Emissary("Braum", "Crystal Hollows entrance", new BlockPos(89, 198, -92)));

    private DwarvenEmissaries() {
    }

    /** The Emissary closest to {@code from} (straight-line). */
    public static Emissary nearest(BlockPos from) {
        Emissary best = ALL.get(0);
        for (Emissary e : ALL) {
            if (e.pos().distSqr(from) < best.pos().distSqr(from)) {
                best = e;
            }
        }
        return best;
    }
}
