package io.github.bogdanvelicu.kelpie.dev.bridge;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Records the game for N seconds to a JSON fixture under {@code <gameDir>/captures/}: an opening
 * snapshot, periodic snapshots, and every event in between. The long-term aim is to turn these into
 * gametest fixtures (sidebar/tab/chat/containers can be replayed through the existing test seams).
 */
final class Capture {
    static final int MAX_SECONDS = 300;

    private Capture() {
    }

    /**
     * Records for {@code seconds}. {@code filter} narrows which events are kept (types; particle/sound ids
     * and distance); its ids are exempt from the per-tick cap for the whole capture, and {@code cap} (when
     * not null) sets the cap for every other particle/sound meanwhile (-1 = unlimited, 0 = none).
     */
    static JsonObject record(String name, double seconds, double snapshotEvery, double radius,
                             EventFilter filter, Integer cap) throws Exception {
        if (seconds <= 0 || seconds > MAX_SECONDS) {
            throw new IllegalArgumentException("seconds must be in (0, " + MAX_SECONDS + "]");
        }
        String watchKey = "capture:" + java.util.UUID.randomUUID();
        if (filter.hasNoiseFilter() || cap != null) {
            EventLog.watch(watchKey, filter, (long) (seconds * 1000) + 2000, cap);
        }
        try {
            return run(name, seconds, snapshotEvery, radius, filter, cap);
        } finally {
            EventLog.unwatch(watchKey);
        }
    }

    private static JsonObject run(String name, double seconds, double snapshotEvery, double radius,
                                  EventFilter filter, Integer cap) throws Exception {
        String safe = (name == null || name.isBlank() ? "capture" : name).replaceAll("[^A-Za-z0-9_.-]", "_");
        GameReader.SnapshotOptions opt = new GameReader.SnapshotOptions(radius, 0, true, true);
        long start = Clock.now();
        long end = start + (long) (seconds * 1000);
        long every = snapshotEvery <= 0 ? Long.MAX_VALUE : (long) (snapshotEvery * 1000);
        long cursor = EventLog.latestSeq();
        JsonArray snapshots = new JsonArray();
        JsonArray events = new JsonArray();
        snapshots.add(DevBridge.onClient(() -> GameReader.snapshot(opt)));
        long nextSnap = every == Long.MAX_VALUE ? Long.MAX_VALUE : start + every;
        while (Clock.now() < end) {
            long wait = Math.min(250, end - Clock.now());
            JsonArray got = EventLog.since(cursor, filter, EventLog.CAPACITY, Math.max(1, wait));
            for (JsonElement e : got) {
                events.add(e);
                cursor = e.getAsJsonObject().get("seq").getAsLong();
            }
            if (Clock.now() >= nextSnap && Clock.now() < end) {
                snapshots.add(DevBridge.onClient(() -> GameReader.snapshot(opt)));
                nextSnap += every;
            }
        }
        for (JsonElement e : EventLog.since(cursor, filter, EventLog.CAPACITY, 0)) {
            events.add(e);
        }
        snapshots.add(DevBridge.onClient(() -> GameReader.snapshot(opt)));

        Map<String, Integer> counts = new HashMap<>();
        for (JsonElement e : events) {
            counts.merge(e.getAsJsonObject().get("type").getAsString(), 1, Integer::sum);
        }
        JsonObject summary = new JsonObject();
        counts.forEach(summary::addProperty);

        JsonObject doc = new JsonObject();
        doc.addProperty("format", "kelpie-capture/1");
        doc.addProperty("name", safe);
        doc.addProperty("minecraft", SharedConstants.getCurrentVersion().name());
        doc.addProperty("startedAt", start);
        doc.addProperty("seconds", seconds);
        JsonObject f = new JsonObject();
        f.add("types", TextUtil.strings(List.copyOf(filter.types())));
        f.add("ids", TextUtil.strings(filter.ids()));
        f.addProperty("within", filter.radius());
        f.addProperty("cap", cap);
        doc.add("filter", f);
        doc.add("eventCounts", summary);
        doc.add("snapshots", snapshots);
        doc.add("events", events);

        Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("captures");
        Files.createDirectories(dir);
        Path file = dir.resolve(safe + "-" + LocalDateTime.now().format(DevActions.STAMP) + ".json");
        Files.writeString(file, DevBridge.GSON.toJson(doc));

        JsonObject o = new JsonObject();
        o.addProperty("path", file.toAbsolutePath().toString());
        o.addProperty("snapshots", snapshots.size());
        o.addProperty("events", events.size());
        o.add("eventCounts", summary);
        return o;
    }
}
