package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import io.github.bogdanvelicu.kelpie.util.world.BlockScanner;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Swiftness: from lime block to lime block in the order they appear, with jumps that are known to land. */
final class SwiftnessRun implements DojoRun {
    private static final float TURN = 35f;
    private static final double LOOK = 24;
    /** Ticks without a jump that is sure to land before one is tried anyway: the block underneath will not last. */
    private static final int HESITATE = 25;

    private final HopQueue queue = new HopQueue();
    private BlockScanner.Scan lime;
    private BlockPos last;
    private int unsure;

    @Override
    public void tick(Arena a) {
        if (lime == null) {
            lime = BlockScanner.register(a.owner, Blocks.WOOL.lime());
        }
        BlockPos under = a.player.onGround() ? a.player.getOnPos() : null;
        BlockPos next = queue.next(lime.within(LOOK), under);
        a.sees(next != null, "lime wool");
        if (next == null) {
            a.status = "Waiting for the next block";
            a.goTo(under == null ? last == null ? a.middle : top(last) : top(under), 0.2);
            return;
        }
        if (!next.equals(last)) {
            a.log("goes for the block at " + next.toShortString() + " from " + a.player.blockPosition().toShortString());
            last = next;
            unsure = 0;
        }
        Vec3 target = top(next);
        a.status = "To " + next.toShortString();
        if (Math.hypot(target.x - a.player.getX(), target.z - a.player.getZ()) > 0.8) {
            a.aim(target, TURN);
        }
        Hop.Plan plan = Hop.next(a.player.level(), a.stats(), a.body(), target);
        unsure = plan.sure() || !a.player.onGround() ? 0 : unsure + 1;
        if (unsure > HESITATE) {
            a.log("no jump lands on " + next.toShortString() + " from " + a.player.position() + "; jumps anyway");
            unsure = 0;
            a.hold(Hop.leap());
            return;
        }
        a.hold(plan.move());
    }

    private static Vec3 top(BlockPos block) {
        return new Vec3(block.getX() + 0.5, block.getY() + 1, block.getZ() + 0.5);
    }
}
