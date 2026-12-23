package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.ReportReplay;
import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Down a slope of slabs the walker runs one straight line, as it does up one: no kink, no braking and no other keys at
 * every half block it falls. A real ledge is still lined up ({@link DropSimTest}).
 */
class SlopeDownTest {
    @BeforeAll
    static void boot() {
        WalkSimTest.boot();
    }

    /** How a run went: the turning of its direction and of the camera (degrees), ticks with S held, key changes. */
    private record Run(SimWalk.Result result, double bends, double camera, int back, int changes) {
        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%s; bends %.0f, camera %.0f, back %d, key changes %d", result, bends, camera, back, changes);
        }
    }

    private static Run run(BlockGetter w, List<PathNode> path, MoveSim.Stats stats, Vec3 start, float yaw) {
        double[] camera = new double[1];
        int[] keys = new int[3];
        PathNode last = path.getLast();
        SimWalk.OBSERVER = (p, index, step, steer, turned, pos) -> {
            if (Math.hypot(last.x() + 0.5 - pos.x, last.z() + 0.5 - pos.z) < 4) {
                return; // braking onto the end
            }
            camera[0] += Math.abs(turned);
            int held = (step.forward() ? 1 : 0) | (step.back() ? 2 : 0) | (step.left() ? 4 : 0) | (step.right() ? 8 : 0);
            keys[0] += step.back() ? 1 : 0;
            keys[1] += held != keys[2] ? 1 : 0;
            keys[2] = held;
        };
        SimWalk.Result r;
        try {
            r = SimWalk.walk(w, path, stats, 600, start, yaw);
        } finally {
            SimWalk.OBSERVER = null;
        }
        double bends = 0;
        List<Vec3> t = r.track();
        for (int i = 8; i < t.size() && Math.hypot(last.x() + 0.5 - t.get(i).x, last.z() + 0.5 - t.get(i).z) > 4; i += 2) {
            bends += Math.abs(Rotation.wrap(yaw(t.get(i - 2), t.get(i)) - yaw(t.get(i - 4), t.get(i - 2))));
        }
        return new Run(r, bends, camera[0], keys[0], keys[1]);
    }

    private static float yaw(Vec3 a, Vec3 b) {
        return (float) Math.toDegrees(Math.atan2(a.x - b.x, b.z - a.z));
    }

    /** The slope of a report from the End, at speed 352 with an Autostep Talisman: with the path of then and a new one. */
    @Test
    void theSlopeInTheEnd() throws Exception {
        Path f = Path.of("src/test/resources/replays/slab-slope-down.txt");
        ReportReplay r = ReportReplay.read(Files.exists(f) ? f : Path.of("../../" + f));
        Run then = run(r.world(), r.path(), r.stats(), r.player(), r.yaw());
        System.out.println("[slope down] report's path: " + then);
        PathNode last = r.path().getLast();
        MoveSim at = new MoveSim(r.world(), r.stats(), r.player().x, r.player().y, r.player().z);
        List<PathNode> plan = SimWalk.plan(r.world(), r.stats(), at, last);
        Run now = run(r.world(), plan, r.stats(), r.player(), r.yaw());
        System.out.println("[slope down] planned anew, " + plan.size() + " nodes: " + now);
        plan.forEach(n -> System.out.println("    " + n.x() + " " + n.y() + " " + n.z() + " " + n.move()));
        assertTrue(then.result().arrived() && now.result().arrived(), then + " / " + now);
        assertTrue(now.bends() < 90, now.toString());
        assertTrue(now.back() <= 4, now.toString());
    }

    /** The ledges below that slope, 3, 2 and 8 blocks down: flying a little past a landing is no reason to look back at it. */
    @Test
    void theCameraDoesNotSpinOverALedge() throws Exception {
        Path f = Path.of("src/test/resources/replays/slab-slope-down.txt");
        ReportReplay r = ReportReplay.read(Files.exists(f) ? f : Path.of("../../" + f));
        int[][] down = {{-544, 54, -238}, {-542, 54, -238}, {-541, 51, -238}, {-540, 50, -238}, {-539, 49, -239}, {-538, 48, -240},
                {-536, 48, -241}, {-535, 46, -241}, {-534, 38, -241}, {-523, 38, -250}};
        List<PathNode> path = new java.util.ArrayList<>();
        for (int[] n : down) {
            PathNode.Move m = path.isEmpty() ? PathNode.Move.START : n[1] < path.getLast().y() ? PathNode.Move.DESCEND : PathNode.Move.WALK;
            path.add(new PathNode(n[0], n[1], n[2], m));
        }
        double most = 0;
        for (double off : new double[] {-0.2, 0, 0.2}) {
            for (double fast : new double[] {0.2, 0.3, 0.352, 0.4}) {
                MoveSim.Stats stats = new MoveSim.Stats(fast, r.stats().jumpBoost(), r.stats().stepHeight());
                Run run = run(r.world(), path, stats, new Vec3(-543.5, 54, -237.5 + off), -96);
                System.out.printf(Locale.ROOT, "[slope down] ledges, speed %.2f, %.1f off: %s%n", fast, off, run);
                assertTrue(run.result().arrived(), run.toString());
                most = Math.max(most, run.camera());
            }
        }
        assertTrue(most < 90, most + " degrees turned by the camera on a way that bends by 40");
    }

    /** Half a block down every block along both axes, run at an angle. */
    @Test
    void aSlopeAtAnAngle() {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        BlockState stone = Blocks.STONE.defaultBlockState();
        WalkSimTest.SnapWorld w = WalkSimTest.world((x, y, z) -> {
            int half = Math.clamp(24 - x, 0, 24);
            int full = half / 2;
            return y < 100 + full ? stone : y == 100 + full && half % 2 == 1 ? slab : null;
        });
        PathResult r = WalkSimTest.find(w.snap(), new BlockPos(0, 112, 0), new BlockPos(26, 100, 11));
        assertEquals(PathResult.Status.FOUND, r.status());
        Run run = run(w, r.nodes(), WalkSimTest.HYPIXEL, new Vec3(0.5, 112, 0.5), -90);
        System.out.println("[slope down] at an angle, " + r.nodes().size() + " nodes: " + run);
        assertTrue(run.result().arrived(), run.toString());
        assertTrue(run.bends() < 45, run.toString());
        assertTrue(run.back() <= 2, run.toString());
        assertTrue(run.result().ticks() < 60, run.toString());
    }
}
