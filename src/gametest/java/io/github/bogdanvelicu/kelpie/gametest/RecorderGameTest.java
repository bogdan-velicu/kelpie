package io.github.bogdanvelicu.kelpie.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.bogdanvelicu.kelpie.util.record.Recorder;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * {@code /kelpie record} in a real world: a mob with a SkyBlock nametag appears and is killed, an item is picked up, one
 * goes into the sacks, and the file says so. A mob named after a player is left out.
 */
public class RecorderGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        if (Suites.skip("recorder")) {
            return;
        }
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            var server = world.getServer();
            String player = context.computeOnClient(mc -> mc.player.getName().getString());
            var profit = (io.github.bogdanvelicu.kelpie.modules.hud.ProfitTracker) SolversGameTest.module("Profit Tracker");
            context.runOnClient(mc -> {
                io.github.bogdanvelicu.kelpie.util.price.ItemPrices.overrideForTest(io.github.bogdanvelicu.kelpie.util.price.PriceData
                        .forTest(java.util.Map.of("CONTROL_SWITCH", 37_000.0, "FTX_3070", 30_000.0),
                                java.util.Map.of("Control Switch", "CONTROL_SWITCH", "FTX 3070", "FTX_3070")));
                profit.setEnabled(true);
            });
            context.runOnClient(mc -> check(Recorder.start("My test: 1") == 1 && Recorder.start("again") == 0, "start"));
            context.waitTicks(10);
            server.runCommand("execute at @p run summon minecraft:pig ~4 ~ ~ {NoAI:1b,Tags:[\"mob\"]}");
            server.runCommand("execute at @p run summon minecraft:armor_stand ~4 ~1.5 ~ " + tag("[Lv67] Automaton 15,000/15,000❤"));
            server.runCommand("execute at @p run summon minecraft:armor_stand ~-4 ~1.5 ~ "
                    + tag("[Lv50] " + player + "'s Skeleton 100/100❤"));
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(20);
            server.runCommand("kill @e[tag=mob]");
            context.waitTicks(10);
            server.runCommand("kill @e[type=minecraft:armor_stand]");
            server.runCommand("give @p minecraft:coal 3");
            server.runCommand("tellraw @p {text:\"[Sacks] +1 item. (Last 30s.)\",hover_event:{action:\"show_text\","
                    + "value:\"+1 Control Switch (Crystal Hollows Sack)\"}}");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(40);
            context.runOnClient(mc -> Recorder.stop());
            Recorder.flush();

            // The same gains, priced: the sack's Control Switch by name, two FTX 3070 by their SkyBlock id; coal has no price.
            server.runCommand("give @p minecraft:iron_ingot[custom_data={ExtraAttributes:{id:\"FTX_3070\"}}] 2");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(20);
            List<String> rows = context.computeOnClient(mc -> profit.lines());
            context.runOnClient(mc -> {
                profit.setEnabled(false);
                io.github.bogdanvelicu.kelpie.util.price.ItemPrices.overrideForTest(null);
            });
            check(rows.getFirst().startsWith("Profit 97.0k"), "profit " + rows);
            check(rows.contains("2x FTX 3070  60.0k") && rows.contains("1x Control Switch  37.0k"), "profit lines " + rows);
            System.out.println("[gametest] profit ok: " + rows);
        }

        Path file = Recorder.file();
        List<JsonObject> lines = read(file);
        check(file.getFileName().toString().startsWith("My-test-1-"), "name " + file);
        check(lines.getFirst().get("event").getAsString().equals("start"), "first line " + lines.getFirst());
        check(lines.getLast().get("event").getAsString().equals("stop"), "last line " + lines.getLast());
        JsonObject mob = only(lines, "mob");
        check(mob.get("name").getAsString().equals("Automaton") && mob.get("type").getAsString().equals("pig")
                && Math.abs(mob.get("distance").getAsDouble() - 4) < 1, "mob " + mob);
        JsonObject gone = only(lines, "gone");
        check(gone.get("died").getAsBoolean() && gone.get("id").equals(mob.get("id")), "gone " + gone);
        JsonObject item = only(lines, "item");
        check(item.get("item").getAsString().equals("minecraft:coal") && item.get("count").getAsInt() == 3, "item " + item);
        JsonObject sack = only(lines, "sack");
        check(sack.get("item").getAsString().equals("Control Switch") && sack.get("count").getAsInt() == 1, "sack " + sack);
        check(lines.stream().noneMatch(l -> l.toString().contains("Skeleton")), "a player's mob was recorded");
        System.out.println("[gametest] recorder ok, " + lines.size() + " lines");
    }

    private static String tag(String name) {
        return "{Invisible:1b,Marker:1b,NoGravity:1b,CustomNameVisible:1b,CustomName:\"" + name + "\"}";
    }

    private static JsonObject only(List<JsonObject> lines, String event) {
        List<JsonObject> l = lines.stream().filter(o -> o.get("event").getAsString().equals(event)).toList();
        check(l.size() == 1, l.size() + " lines of " + event + ": " + l);
        return l.getFirst();
    }

    private static List<JsonObject> read(Path file) {
        try {
            return Files.readAllLines(file).stream().map(l -> JsonParser.parseString(l).getAsJsonObject()).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
