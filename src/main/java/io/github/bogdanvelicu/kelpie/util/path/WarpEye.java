package io.github.bogdanvelicu.kelpie.util.path;

import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * The height above the feet Hypixel looks from when it works out an Etherwarp. Minecraft lowered the sneaking eye over the
 * years and the server need not use the client's: a quarter of a block there is several blocks at the far end of a flat
 * look. Starts from the client's own and changes when a real Etherwarp ends where only another height explains it.
 */
final class WarpEye {
    private static final double[] HEIGHTS = {TeleportPlanner.SNEAK_EYE, 1.54, 1.62};
    private static volatile double height = TeleportPlanner.SNEAK_EYE;

    private WarpEye() {
    }

    static double height() {
        return height;
    }

    /** An Etherwarp clicked at {@code feet} along (yaw, pitch) ended in feet block (x, y, z). */
    static void ended(Transmission.Free g, Vec3 feet, float yaw, float pitch, double range, int x, int y, int z) {
        double fits = Double.NaN;
        for (double h : HEIGHTS) {
            int[] l = new TravelAbility.Etherwarp(range, h).land(g, feet.x, feet.y, feet.z, yaw, pitch);
            if (l != null && l[0] == x && l[1] == y && l[2] == z) {
                if (h == height) {
                    return;
                }
                fits = Double.isNaN(fits) ? h : fits;
            }
        }
        DebugLog.log("path", String.format(Locale.ROOT, "etherwarp ended at %d,%d,%d, not where eye height %.2f says%s", x, y, z, height,
                Double.isNaN(fits) ? "" : "; " + fits + " fits"));
        if (!Double.isNaN(fits)) {
            height = fits;
        }
    }

    static void reset() {
        height = TeleportPlanner.SNEAK_EYE;
    }
}
