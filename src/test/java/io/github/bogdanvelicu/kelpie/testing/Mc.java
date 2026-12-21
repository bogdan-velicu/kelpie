package io.github.bogdanvelicu.kelpie.testing;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;

/** Minecraft's registries for fast tests (blocks, items): call {@link #boot} once before touching them. */
public final class Mc {
    private static boolean booted;

    private Mc() {
    }

    public static synchronized void boot() {
        if (!booted) {
            SharedConstants.tryDetectVersion();
            Bootstrap.bootStrap();
            booted = true;
        }
    }
}
