package io.github.bogdanvelicu.kelpie.util.client;

import io.github.bogdanvelicu.kelpie.Kelpie;

import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Straight into SkyBlock on a launch made for testing: {@code ./gradlew :26.2:play} starts the game joining Hypixel
 * and leaves a one-time note, {@code Kelpie/autojoin-skyblock}. On joining Hypixel with a fresh note (written in the
 * last {@value #FRESH_MINUTES} minutes) the note is deleted and {@code /skyblock} is sent from the lobby, once, again
 * after {@value #RETRY_TICKS} ticks if SkyBlock has not come up (at most {@value #MAX_TRIES} times). Launches without
 * the note (the player's own) are left alone.
 */
public final class AutoJoin {
    static final String MARKER = "autojoin-skyblock";
    static final int FRESH_MINUTES = 10;
    /** Wait this long in the lobby before the command (it is refused while the lobby is still loading). */
    static final int FIRST_DELAY = 60;
    /** A transfer to a SkyBlock server can take ~30 s: wait this long before sending the command again. */
    static final int RETRY_TICKS = 900;
    static final int MAX_TRIES = 2;

    private static boolean armed;
    private static int wait;
    private static int tries;

    private AutoJoin() {
    }

    public static void init() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> onJoin());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> armed = false);
        ClientTickEvents.END_CLIENT_TICK.register(client -> tick());
    }

    static Path marker() {
        return Kelpie.DIR.resolve(MARKER);
    }

    private static void onJoin() {
        if (armed || !HypixelUtil.onHypixel()) {
            return;
        }
        Path f = marker();
        try {
            if (!Files.exists(f)) {
                return;
            }
            long age = System.currentTimeMillis() - Files.getLastModifiedTime(f).toMillis();
            Files.delete(f);
            if (age > FRESH_MINUTES * 60_000L) {
                DebugLog.log("autojoin", "stale note (" + age / 60_000 + " min old) removed; not joining SkyBlock");
                return;
            }
        } catch (IOException e) {
            DebugLog.log("autojoin", "note unreadable: " + e);
            return;
        }
        armed = true;
        wait = FIRST_DELAY;
        tries = 0;
        DebugLog.log("autojoin", "test launch: joining SkyBlock");
    }

    private static void tick() {
        if (!armed) {
            return;
        }
        if (!HypixelUtil.area().isEmpty()) {
            armed = false; // the tab list shows a SkyBlock area: in
            DebugLog.log("autojoin", "in SkyBlock (" + HypixelUtil.area() + ")");
            return;
        }
        if (--wait > 0) {
            return;
        }
        if (tries++ >= MAX_TRIES) {
            armed = false;
            DebugLog.log("autojoin", "SkyBlock did not come up; giving up");
            return;
        }
        ChatUtil.command("skyblock");
        wait = RETRY_TICKS;
    }
}
