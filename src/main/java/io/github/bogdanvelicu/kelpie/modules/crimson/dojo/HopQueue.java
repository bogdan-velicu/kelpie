package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import net.minecraft.core.BlockPos;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The lime blocks in the order they appeared, without the ones already stood on and those gone again. */
final class HopQueue {
    private final LinkedHashSet<BlockPos> waiting = new LinkedHashSet<>();
    private final Set<BlockPos> done = new HashSet<>();

    /** The block to go to next, or null. {@code lime} are those lime now, {@code under} the block stood on (or null). */
    BlockPos next(Collection<BlockPos> lime, BlockPos under) {
        waiting.retainAll(new HashSet<>(lime));
        done.retainAll(new HashSet<>(lime));
        List<BlockPos> fresh = lime.stream().filter(p -> !waiting.contains(p) && !done.contains(p))
                .sorted(Comparator.comparingDouble(p -> under == null ? 0 : p.distSqr(under))).toList();
        waiting.addAll(fresh);
        if (under != null && waiting.contains(under)) {
            // Any before it were passed over: going back for them would cost more than they give.
            for (BlockPos p : List.copyOf(waiting)) {
                waiting.remove(p);
                done.add(p);
                if (p.equals(under)) {
                    break;
                }
            }
        }
        return waiting.isEmpty() ? null : waiting.getFirst();
    }
}
