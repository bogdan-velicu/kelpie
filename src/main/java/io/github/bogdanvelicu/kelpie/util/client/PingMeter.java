package io.github.bogdanvelicu.kelpie.util.client;

import java.util.ArrayDeque;
import java.util.Deque;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.ping.ServerboundPingRequestPacket;
import net.minecraft.util.Util;

/**
 * The way to the server and back, measured while someone needs it: once a second the packet the game itself sends for the
 * ping chart of its debug screen, which the server answers at once. The middle one of the last few answers counts, so it
 * follows a changing connection within a few seconds and a single late answer does not throw it off.
 */
public final class PingMeter {
    /** Milliseconds between two questions. */
    static final long EVERY_MS = 1_000;
    static final int KEPT = 5;
    /** An answer older than this (ms) says nothing about now. */
    static final long OLD_MS = 15_000;
    /** Taken when there is no answer and the server list and tab list say nothing either. */
    static final int GUESS_MS = 100;
    private static final int MAX_MS = 1_000;

    private static final PingMeter OWN = new PingMeter();

    private record Answer(long at, long ms) {
    }

    private final Deque<Answer> answers = new ArrayDeque<>();
    private long askedAt = Long.MIN_VALUE;

    /** Call every tick while the ping is needed. */
    public static void tick() {
        var connection = Minecraft.getInstance().getConnection();
        long now = Util.getMillis();
        if (connection != null && OWN.due(now)) {
            connection.send(new ServerboundPingRequestPacket(now));
        }
    }

    /** The server answered a question asked at {@code sentAt}, by this or by the debug screen. Any thread. */
    public static void answered(long sentAt) {
        OWN.add(sentAt, Util.getMillis());
    }

    /** Another server: what was measured is worth nothing there. */
    public static void reset() {
        OWN.clear();
    }

    /** Milliseconds there and back, as measured, else as the tab list or the server list has it, else a guess. */
    public static int roundTripMs() {
        return choose(measuredMs(), NetworkStats.tabListPing(), NetworkStats.serverListPing());
    }

    /** As measured, or -1 without a recent answer. */
    public static int measuredMs() {
        return OWN.middle(Util.getMillis());
    }

    /** A tab or server list figure of 1 or less is a placeholder. */
    static int choose(int measured, int tabList, long serverList) {
        long ms = measured >= 0 ? measured : tabList > 1 ? tabList : serverList > 1 ? serverList : GUESS_MS;
        return (int) Math.min(ms, MAX_MS);
    }

    synchronized boolean due(long now) {
        if (askedAt != Long.MIN_VALUE && now - askedAt < EVERY_MS) {
            return false;
        }
        askedAt = now;
        return true;
    }

    synchronized void add(long sentAt, long now) {
        if (sentAt > now || now - sentAt > OLD_MS) {
            return; // not one of ours
        }
        answers.addLast(new Answer(now, now - sentAt));
        if (answers.size() > KEPT) {
            answers.removeFirst();
        }
    }

    synchronized int middle(long now) {
        long[] ms = answers.stream().filter(a -> now - a.at <= OLD_MS).mapToLong(Answer::ms).sorted().toArray();
        return ms.length == 0 ? -1 : (int) ms[ms.length / 2];
    }

    synchronized void clear() {
        answers.clear();
        askedAt = Long.MIN_VALUE;
    }
}
