package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ground that falls a block every few steps, walked off with the back to it: the camera has to come round like
 * anywhere else. It used to rest for as long as a drop was near, and the player ran the whole slope backwards.
 */
class DropCameraTest {
    @BeforeAll
    static void boot() {
        Mc.boot();
    }

    @Test
    void comesRoundWhileGoingDown() {
        for (int every : new int[] {2, 3, 4}) {
            for (double speed : new double[] {0.1, 0.25, 0.35, 0.4}) {
                for (float back : new float[] {180, 130, -150}) {
                    var world = new WalkSimTest.SnapWorld((x, y, z) -> y < 100 - Math.floorDiv(Math.clamp(x, 0, 40), every)
                            ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), null);
                    List<PathNode> path = new ArrayList<>();
                    for (int x = 0; x <= 40; x++) {
                        int y = 100 - Math.floorDiv(x, every);
                        path.add(new PathNode(x, y, 0, x == 0 ? PathNode.Move.START
                                : x % every == 0 ? PathNode.Move.DESCEND : PathNode.Move.WALK));
                    }
                    float ahead = Rotation.between(new Vec3(0, 0, 0), new Vec3(1, 0, 0)).yaw();
                    int[] backwards = {0};
                    float[] yaw = {ahead + back};
                    SimWalk.OBSERVER = (p, i, step, steer, turned, pos) -> {
                        yaw[0] += turned;
                        if (Math.abs(Rotation.wrap(yaw[0] - ahead)) > 100) {
                            backwards[0]++;
                        }
                    };
                    SimWalk.Result r;
                    try {
                        r = SimWalk.walk(world, path, new MoveSim.Stats(speed, 6), 400, new Vec3(0.5, 100, 0.5), ahead + back);
                    } finally {
                        SimWalk.OBSERVER = null;
                    }
                    String at = String.format(Locale.ROOT, "a drop every %d, speed %.2f, %.0f off: %d of %d ticks backwards, %s",
                            every, speed, back, backwards[0], r.ticks(), r);
                    System.out.println(at);
                    assertTrue(r.arrived(), at);
                    assertTrue(backwards[0] <= 14, at);
                }
            }
        }
    }
}
