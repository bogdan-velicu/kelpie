package io.github.bogdanvelicu.kelpie.gametest;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;

/**
 * {@code -Pspeed=N}: the suites run up to N times faster than real time. The client ticks faster (see
 * {@code MinecraftTickSpeedMixin}), every test world's server ticks at N x 20 a second, and the mod's {@link Clock}
 * moves 50 ms per client tick, so everything measured in ticks or in the mod's milliseconds keeps its length whatever
 * speed is really reached. Things that take real time (chunks arriving from the server) are waited for at normal speed
 * ({@link #normal}).
 */
public final class TestSpeed implements ClientModInitializer {
    /** The speed asked for; {@link #factor} is the one in effect. */
    static float asked = 1;
    public static volatile float factor = 1;
    private static volatile MinecraftServer server;

    @Override
    public void onInitializeClient() {
        asked = Float.parseFloat(System.getProperty("kelpie.speed", "1"));
        if (asked <= 1) {
            return;
        }
        Clock.tickDriven();
        ClientTickEvents.START_CLIENT_TICK.register(mc -> Clock.tick());
        // A test ticks at most once a frame: do not wait for the monitor either (see FramerateLimitTrackerMixin).
        ClientLifecycleEvents.CLIENT_STARTED.register(mc -> mc.options.enableVsync().set(false));
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            apply();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> server = null);
        factor = asked;
        System.out.println("[gametest] running up to " + asked + "x faster than real time");
    }

    /** Whether this run was started with a speed above 1. */
    public static boolean spedUp() {
        return asked > 1;
    }

    /** Back to real time, for waits on things that take real time; {@link #fast} returns to the asked speed. */
    public static void normal() {
        factor = 1;
        apply();
    }

    public static void fast() {
        factor = asked;
        apply();
    }

    private static void apply() {
        MinecraftServer s = server;
        if (s != null) {
            float rate = 20 * factor;
            s.execute(() -> s.tickRateManager().setTickRate(rate));
        }
    }
}
