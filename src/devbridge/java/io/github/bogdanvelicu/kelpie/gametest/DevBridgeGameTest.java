package io.github.bogdanvelicu.kelpie.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.bogdanvelicu.kelpie.dev.bridge.DevBridge;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * The dev bridge's HTTP API, end to end over real localhost HTTP in a singleplayer world: auth, a
 * full snapshot (player, entities with stacked nametags, sidebar/tab, modules), events (injected chat),
 * blocks / look, module toggle and setting, and a screenshot. Suite name: {@code devbridge}.
 */
public class DevBridgeGameTest implements FabricClientGameTest {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private String base;
    private String token;
    private ClientGameTestContext ctx;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (Suites.skip("devbridge")) {
            return;
        }
        ctx = context;
        context.runOnClient(mc -> DevBridge.start(0));
        check(DevBridge.running(), "bridge did not start");
        base = "http://127.0.0.1:" + DevBridge.port();
        token = DevBridge.token();
        Path info = context.computeOnClient(mc -> mc.gameDirectory.toPath().resolve(DevBridge.INFO_FILE));
        check(Files.exists(info), "connection file missing: " + info);

        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            context.waitTicks(20);

            // ---- auth
            check(status("/health", null) == 401, "no token must be 401");
            check(status("/health", "wrong") == 401, "wrong token must be 401");
            JsonObject health = get("/health").getAsJsonObject();
            check(health.get("ok").getAsBoolean(), "health not ok: " + health);
            check(status("/nope", token) == 404, "unknown path must be 404");

            // ---- a mob with a Skyblock-style armor-stand nametag above it, and a held item
            world.getServer().runCommand("execute as @p at @s run summon minecraft:zombie ~3 ~ ~ "
                    + "{NoAI:1b,CustomName:\"Bridge Zombie\",equipment:{head:{id:\"minecraft:golden_helmet\",count:1}}}");
            world.getServer().runCommand("execute as @p at @s run summon minecraft:armor_stand ~3 ~2.2 ~ "
                    + "{Invisible:1b,NoGravity:1b,CustomNameVisible:1b,CustomName:\"[Lv5] Bridge Tester 100/100\"}");
            world.getServer().runCommand("give @p minecraft:diamond_sword");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(10);
            context.runOnClient(mc -> {
                io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil.overrideSidebarForTest(
                        java.util.List.of("SKYBLOCK", "⏣ Bridge Test", "Purse: 1,234"));
                io.github.bogdanvelicu.kelpie.util.hypixel.PlayerListUtil.overrideTabLinesForTest(
                        java.util.List.of("Area: Hub", "Server: m1A"));
            });

            // ---- snapshot
            JsonObject snap = get("/snapshot?radius=12").getAsJsonObject();
            check(snap.get("inWorld").getAsBoolean(), "snapshot not in world");
            JsonObject player = snap.getAsJsonObject("player");
            check(player.getAsJsonArray("pos").size() == 3, "player pos missing");
            check(player.get("health").getAsFloat() > 0, "player health");
            check(player.getAsJsonArray("hotbar").size() == 9, "hotbar size");
            check(snap.getAsJsonArray("sidebar").toString().contains("Bridge Test"), "sidebar: " + snap.get("sidebar"));
            check(snap.getAsJsonObject("location").get("area").getAsString().equals("Hub"), "area: " + snap.get("location"));
            JsonObject zombie = null;
            for (JsonElement e : snap.getAsJsonArray("entities")) {
                JsonObject o = e.getAsJsonObject();
                if (o.get("type").getAsString().equals("minecraft:zombie")) {
                    zombie = o;
                }
            }
            check(zombie != null, "zombie not in snapshot: " + snap.get("entities"));
            check("Bridge Zombie".equals(zombie.get("customName").getAsString()), "zombie name: " + zombie);
            check(zombie.has("labels") && zombie.getAsJsonArray("labels").toString().contains("Bridge Tester"),
                    "armor-stand label not stacked on zombie: " + zombie);
            check(zombie.getAsJsonObject("equipment").has("head"), "zombie equipment: " + zombie);
            check(snap.getAsJsonArray("modules") != null, "modules missing");
            System.out.println("[devbridge-gametest] snapshot bytes=" + snap.toString().length());

            // ---- events: injected chat is seen by the bridge's listeners
            long since = get("/events?since=-1").getAsJsonObject().get("next").getAsLong();
            CompletableFuture<JsonElement> poll = CompletableFuture.supplyAsync(
                    () -> send(getReq("/events?types=chat&timeout=5000&since=" + since)));
            post("/chat/local", "{\"text\":\"§aBRIDGE PING\",\"inject\":true}");
            JsonArray events = pump(poll).getAsJsonObject().getAsJsonArray("events");
            check(!events.isEmpty() && events.toString().contains("BRIDGE PING"), "chat event missing: " + events);
            JsonObject again = get("/snapshot?chat=5").getAsJsonObject();
            check(again.getAsJsonArray("chat").toString().contains("BRIDGE PING"), "chat not in snapshot");

            // action bar (overlay) and a server particle packet
            long since2 = get("/events?since=-1").getAsJsonObject().get("next").getAsLong();
            post("/chat/local", "{\"text\":\"§c❤ 100/100  §b✎ 50/50 Mana\",\"inject\":true,\"overlay\":true}");
            world.getServer().runCommand("execute as @p at @s run particle minecraft:flame ~ ~1 ~2 0 0 0 0 5 force");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(2);
            JsonArray later = get("/events?types=actionbar,particle&since=" + since2).getAsJsonObject().getAsJsonArray("events");
            check(later.toString().contains("\"type\":\"actionbar\"") && later.toString().contains("Mana"),
                    "actionbar event missing: " + later);
            check(later.toString().contains("minecraft:flame"), "particle event missing: " + later);
            check(get("/snapshot?chat=0").getAsJsonObject().getAsJsonObject("actionbar").toString().contains("Mana"),
                    "actionbar not in snapshot");

            // ---- per-tick cap vs. watched ids: 120 flame + 120 smoke packets in one server tick
            long s0 = get("/events?since=-1").getAsJsonObject().get("next").getAsLong();
            flood(world);
            JsonArray capped = get("/events?types=particle&limit=4000&since=" + s0).getAsJsonObject().getAsJsonArray("events");
            check(capped.size() <= 48, "unwatched particles should be capped at 48/tick, got " + capped.size());
            long s1 = get("/events?ids=flame&since=-1").getAsJsonObject().get("next").getAsLong(); // registers the watch
            flood(world);
            JsonArray flames = get("/events?ids=flame&limit=4000&since=" + s1).getAsJsonObject().getAsJsonArray("events");
            check(count(flames, "minecraft:flame") == 120 && flames.size() == 120,
                    "watched flame should pass at full rate and smoke be filtered out: " + flames.size());
            check(flames.get(0).getAsJsonObject().getAsJsonObject("data").has("dist"), "particle dist missing");
            JsonArray far = get("/events?ids=flame&within=0.5&limit=4000&since=" + s1).getAsJsonObject().getAsJsonArray("events");
            check(far.isEmpty(), "within=0.5 should exclude flames 2 blocks away: " + far.size());
            CompletableFuture<JsonElement> fcap = CompletableFuture.supplyAsync(() -> send(postReq("/capture",
                    "{\"name\":\"flames\",\"seconds\":2,\"snapshotEvery\":0,\"types\":[\"particle\"],"
                            + "\"ids\":[\"flame\"],\"within\":16,\"cap\":0}")));
            context.waitTicks(10);
            flood(world);
            JsonObject fres = pump(fcap).getAsJsonObject();
            check(fres.getAsJsonObject("eventCounts").get("particle").getAsInt() == 120, "filtered capture: " + fres);

            // ---- blocks + look
            JsonObject blocks = get("/blocks?radius=2").getAsJsonObject();
            check(blocks.getAsJsonArray("blocks").size() > 0, "no blocks around player");
            check(get("/look").getAsJsonObject().has("type"), "look");

            // ---- dev actions
            JsonObject mod = post("/module/toggle", "{\"name\":\"Rotation Debug HUD\",\"enabled\":true}").getAsJsonObject();
            check(mod.get("enabled").getAsBoolean(), "toggle on: " + mod);
            post("/module/toggle", "{\"name\":\"Rotation Debug HUD\",\"enabled\":false}");
            JsonObject set = post("/module/setting",
                    "{\"module\":\"Debug Log HUD\",\"setting\":\"Background\",\"value\":\"false\"}")
                    .getAsJsonObject();
            check("false".equals(set.get("value").getAsString()), "setting: " + set);
            post("/module/setting",
                    "{\"module\":\"Debug Log HUD\",\"setting\":\"Background\",\"value\":\"true\"}");
            check(status("/module/toggle", token, "{\"name\":\"No Such Module\"}") == 400, "bad module must be 400");
            JsonObject full = get("/modules?name=Debug%20Log%20HUD").getAsJsonObject();
            check(full.getAsJsonArray("settings").size() > 0, "module settings: " + full);

            // ---- screenshot
            JsonObject shot = get("/screenshot?base64=true&downscale=2").getAsJsonObject();
            check(Files.exists(Path.of(shot.get("path").getAsString())), "screenshot file");
            check(shot.get("base64").getAsString().length() > 100, "screenshot base64");

            // ---- capture (short)
            CompletableFuture<JsonElement> cap = CompletableFuture.supplyAsync(
                    () -> send(postReq("/capture", "{\"name\":\"gametest\",\"seconds\":1.5,\"snapshotEvery\":0.5}")));
            post("/chat/local", "{\"text\":\"captured line\",\"inject\":true}");
            JsonObject capRes = pump(cap).getAsJsonObject();
            check(Files.exists(Path.of(capRes.get("path").getAsString())), "capture file");
            check(capRes.get("snapshots").getAsInt() >= 2, "capture snapshots: " + capRes);
            System.out.println("[devbridge-gametest] PASS capture=" + capRes);

            context.runOnClient(mc -> {
                io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil.overrideSidebarForTest(null);
                io.github.bogdanvelicu.kelpie.util.hypixel.PlayerListUtil.overrideTabLinesForTest(null);
            });
        }
        context.runOnClient(mc -> DevBridge.stop());
    }

    /** 120 flame and 120 smoke particle packets, all in one server tick, 2 blocks from the player. */
    private void flood(TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().get(0);
            var level = (net.minecraft.server.level.ServerLevel) player.level();
            for (int i = 0; i < 120; i++) {
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME,
                        player.getX(), player.getY() + 1, player.getZ() + 2, 1, 0, 0, 0, 0);
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.SMOKE,
                        player.getX(), player.getY() + 1, player.getZ() + 2, 1, 0, 0, 0, 0);
            }
        });
        world.getConnection().waitForClientboundPackets();
        ctx.waitTicks(2);
    }

    private static int count(JsonArray events, String id) {
        int n = 0;
        for (JsonElement e : events) {
            if (id.equals(e.getAsJsonObject().getAsJsonObject("data").get("id").getAsString())) {
                n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ http helpers

    // The gametest harness only runs the client loop inside waitTick(s), and the bridge reads game
    // state on the client thread, so every request is sent off-thread while this thread keeps ticking.
    private JsonElement get(String path) {
        HttpRequest req = getReq(path);
        return pump(CompletableFuture.supplyAsync(() -> send(req)));
    }

    private JsonElement post(String path, String json) {
        HttpRequest req = postReq(path, json);
        return pump(CompletableFuture.supplyAsync(() -> send(req)));
    }

    private HttpRequest getReq(String path) {
        return HttpRequest.newBuilder(URI.create(base + path)).header("X-Kelpie-Token", token).GET().build();
    }

    private HttpRequest postReq(String path, String json) {
        return HttpRequest.newBuilder(URI.create(base + path)).header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(json)).build();
    }

    private <T> T pump(CompletableFuture<T> f) {
        while (!f.isDone()) {
            ctx.waitTick();
        }
        try {
            return f.join();
        } catch (java.util.concurrent.CompletionException e) {
            if (e.getCause() instanceof AssertionError a) {
                throw a;
            }
            throw e;
        }
    }

    private int status(String path, String tok) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).GET();
        if (tok != null) {
            b.header("X-Kelpie-Token", tok);
        }
        return raw(b.build()).statusCode();
    }

    private int status(String path, String tok, String json) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + path)).header("X-Kelpie-Token", tok)
                .POST(HttpRequest.BodyPublishers.ofString(json)).build();
        return pump(CompletableFuture.supplyAsync(() -> raw(req))).statusCode();
    }

    private JsonElement send(HttpRequest req) {
        HttpResponse<String> r = raw(req);
        check(r.statusCode() == 200, req.uri() + " -> " + r.statusCode() + " " + r.body());
        return JsonParser.parseString(r.body());
    }

    private HttpResponse<String> raw(HttpRequest req) {
        try {
            return http.send(req, HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            throw new AssertionError("request failed: " + req.uri() + ": " + e, e);
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
