package io.github.bogdanvelicu.kelpie.util.event;


import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Server-side teleports of the local player ({@code ClientboundPlayerPositionPacket}), reported on the client
 * thread with the position the player was put at, after vanilla applied it ({@code ServerTeleportMixin}).
 */
public final class ServerTeleports {
    private static final List<Consumer<Vec3>> LISTENERS = new CopyOnWriteArrayList<>();

    private ServerTeleports() {
    }

    public static void register(Consumer<Vec3> listener) {
        LISTENERS.add(listener);
    }

    /** Called from the mixin. */
    public static void fire(Vec3 position) {
        for (Consumer<Vec3> l : LISTENERS) {
            l.accept(position);
        }
    }
}
