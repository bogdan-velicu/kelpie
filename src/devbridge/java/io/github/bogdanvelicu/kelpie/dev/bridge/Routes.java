package io.github.bogdanvelicu.kelpie.dev.bridge;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.bogdanvelicu.kelpie.Kelpie;
import net.minecraft.SharedConstants;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Maps bridge endpoints to readers/actions. Returns null for an unknown path (404). */
final class Routes {
    private Routes() {
    }

    static JsonElement dispatch(String method, String path, Map<String, String> q, JsonObject body) throws Exception {
        boolean post = "POST".equalsIgnoreCase(method);
        return switch (path) {
            case "/health" -> health();
            case "/snapshot" -> {
                var opt = new GameReader.SnapshotOptions(
                        clamp(dbl(q, "radius", 16), 1, 64), (int) clamp(dbl(q, "chat", 30), 0, 500),
                        bool(q, "lore", true), bool(q, "inventory", false));
                yield DevBridge.onClient(() -> GameReader.snapshot(opt));
            }
            case "/blocks" -> {
                int r = (int) dbl(q, "radius", 4);
                boolean air = bool(q, "air", false);
                yield DevBridge.onClient(() -> GameReader.blocks(r, air));
            }
            case "/look" -> DevBridge.onClient(GameReader::look);
            case "/chunks" -> DevBridge.onClient(GameReader::chunks);
            case "/path" -> GameReader.path((int) dbl(q, "x", 0), (int) dbl(q, "y", 0), (int) dbl(q, "z", 0),
                    (int) dbl(q, "radius", 0), (int) dbl(q, "maxRange", 512), (long) dbl(q, "timeoutMs", 8000),
                    dbl(q, "weight", 1.5), (int) dbl(q, "maxNodes", 2_000_000));
            case "/modules" -> {
                boolean all = bool(q, "all", true);
                boolean settings = bool(q, "settings", true);
                String name = q.get("name");
                if (name != null && !name.isBlank()) {
                    yield DevBridge.onClient(() -> GameReader.module(DevActions.findModule(name), true));
                }
                yield DevBridge.onClient(() -> GameReader.modules(!all, settings));
            }
            case "/events" -> {
                long since = (long) dbl(q, "since", -1);
                if (since < 0) {
                    since = EventLog.latestSeq(); // first call: start from "now"
                }
                EventFilter filter = EventFilter.of(csvSet(q.get("types")), q.get("ids"), dbl(q, "within", 0));
                if (filter.hasNoiseFilter()) {
                    // Keep these ids at full rate between polls, not only during this one.
                    long watchMs = (long) (clamp(dbl(q, "watchSeconds", 300), 1, 3600) * 1000);
                    EventLog.watch("events:" + filter.ids() + "@" + filter.radius(), filter, watchMs, null);
                }
                int limit = (int) clamp(dbl(q, "limit", 200), 1, EventLog.CAPACITY);
                long timeout = (long) clamp(dbl(q, "timeout", 0), 0, 60_000);
                var events = EventLog.since(since, filter, limit, timeout);
                JsonObject o = new JsonObject();
                o.add("events", events);
                long next = events.isEmpty() ? since
                        : events.get(events.size() - 1).getAsJsonObject().get("seq").getAsLong();
                o.addProperty("next", next);
                o.addProperty("latest", EventLog.latestSeq());
                yield o;
            }
            case "/screenshot" -> DevActions.screenshot((int) dbl(q, "downscale", 1), bool(q, "base64", false));
            case "/capture" -> {
                requirePost(post, path);
                EventFilter filter = EventFilter.of(csvSet(strOrList(body, "types")), strOrList(body, "ids"),
                        num(body, "within", 0));
                Integer cap = body.has("cap") && !body.get("cap").isJsonNull() ? body.get("cap").getAsInt() : null;
                yield Capture.record(str(body, "name"), num(body, "seconds", 10), num(body, "snapshotEvery", 1),
                        clamp(num(body, "radius", 16), 1, 64), filter, cap);
            }
            case "/module/toggle" -> {
                requirePost(post, path);
                Boolean en = body.has("enabled") && !body.get("enabled").isJsonNull()
                        ? body.get("enabled").getAsBoolean() : null;
                yield DevActions.toggle(str(body, "name"), en);
            }
            case "/module/setting" -> {
                requirePost(post, path);
                JsonElement v = body.get("value");
                yield DevActions.setSetting(str(body, "module"), str(body, "setting"),
                        v == null || v.isJsonNull() ? null : (v.isJsonArray() ? joinArray(v) : v.getAsString()));
            }
            case "/chat/local" -> {
                requirePost(post, path);
                yield DevActions.chatLocal(str(body, "text"), body.has("inject") && body.get("inject").getAsBoolean(),
                        body.has("overlay") && body.get("overlay").getAsBoolean());
            }
            default -> null;
        };
    }

    private static JsonObject health() {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("mod", Kelpie.MOD_ID);
        o.addProperty("minecraft", SharedConstants.getCurrentVersion().name());
        o.addProperty("port", DevBridge.port());
        o.addProperty("eventSeq", EventLog.latestSeq());
        return o;
    }

    private static String joinArray(JsonElement v) {
        StringBuilder sb = new StringBuilder();
        for (JsonElement e : v.getAsJsonArray()) {
            if (!sb.isEmpty()) {
                sb.append(',');
            }
            sb.append(e.getAsString());
        }
        return sb.toString();
    }

    private static Set<String> csvSet(String csv) {
        return csv == null || csv.isBlank() ? Set.of()
                : Arrays.stream(csv.split(",")).map(String::trim).filter(x -> !x.isEmpty()).collect(Collectors.toSet());
    }

    /** A body field given either as a comma string or a JSON array of strings, as a comma string. */
    private static String strOrList(JsonObject b, String k) {
        if (!b.has(k) || b.get(k).isJsonNull()) {
            return null;
        }
        return b.get(k).isJsonArray() ? joinArray(b.get(k)) : b.get(k).getAsString();
    }

    private static void requirePost(boolean post, String path) {
        if (!post) {
            throw new IllegalArgumentException(path + " needs POST");
        }
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static double dbl(Map<String, String> q, String k, double def) {
        String v = q.get(k);
        if (v == null || v.isBlank()) {
            return def;
        }
        try {
            return Double.parseDouble(v);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("query '" + k + "' must be a number");
        }
    }

    private static boolean bool(Map<String, String> q, String k, boolean def) {
        String v = q.get(k);
        return v == null || v.isBlank() ? def : Boolean.parseBoolean(v) || v.equals("1");
    }

    private static String str(JsonObject b, String k) {
        return b.has(k) && !b.get(k).isJsonNull() ? b.get(k).getAsString() : null;
    }

    private static double num(JsonObject b, String k, double def) {
        return b.has(k) && !b.get(k).isJsonNull() ? b.get(k).getAsDouble() : def;
    }
}
