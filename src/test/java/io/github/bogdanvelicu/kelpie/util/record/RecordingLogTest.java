package io.github.bogdanvelicu.kelpie.util.record;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RecordingLogTest {
    private final List<JsonObject> lines = new ArrayList<>();
    private final RecordingLog log = new RecordingLog(s -> lines.add(JsonParser.parseString(s).getAsJsonObject()));

    private static RecordingLog.Sighting mob(int id, long health, double x, boolean dying) {
        return new RecordingLog.Sighting(id, new MobTag(67, "Automaton", health, 15000), "iron_golem", x, 100, 0, dying);
    }

    private List<JsonObject> all(String event) {
        return lines.stream().filter(o -> o.get("event").getAsString().equals(event)).toList();
    }

    private JsonObject only(String event) {
        assertEquals(1, all(event).size(), event);
        return all(event).getFirst();
    }

    @Test
    void aMobIsWrittenWhenItAppearsAndWhenItDied() {
        log.mobs(0, 0, 100, 0, List.of(mob(7, 15000, 10, false)));
        log.mobs(250, 0, 100, 0, List.of(mob(7, 3000, 11, false)));
        log.mobs(500, 0, 100, 0, List.of(mob(7, 0, 12, false)));
        log.mobs(1500, 0, 100, 0, List.of());
        JsonObject seen = only("mob");
        assertEquals("Automaton", seen.get("name").getAsString());
        assertEquals(10, seen.get("x").getAsDouble());
        assertEquals(10, seen.get("distance").getAsDouble());
        JsonObject gone = only("gone");
        assertTrue(gone.get("died").getAsBoolean());
        assertEquals(500, gone.get("t").getAsLong(), "the time it was last seen");
        assertEquals(12, gone.get("x").getAsDouble());
        assertEquals(1, log.deaths());
    }

    @Test
    void aDyingMobDiedWhateverItsTagStillSays() {
        log.mobs(0, 0, 100, 0, List.of(mob(7, 9000, 10, true)));
        log.mobs(5000, 0, 100, 0, List.of());
        assertTrue(only("gone").get("died").getAsBoolean());
    }

    @Test
    void aMobLeftBehindDidNotDie() {
        log.mobs(0, 0, 100, 0, List.of(mob(7, 15000, 60, false)));
        log.mobs(5000, -40, 100, 0, List.of());
        assertFalse(only("gone").get("died").getAsBoolean());
        assertEquals(0, log.deaths());
    }

    @Test
    void aShortGapIsTheSameMob() {
        log.mobs(0, 0, 100, 0, List.of(mob(7, 15000, 10, false)));
        log.mobs(RecordingLog.GONE_AFTER - 1, 0, 100, 0, List.of());
        log.mobs(RecordingLog.GONE_AFTER, 0, 100, 0, List.of(mob(7, 15000, 10, false)));
        assertEquals(1, all("mob").size());
        assertEquals(0, all("gone").size());
    }

    @Test
    void stoppingKeepsAMobThatJustDied() {
        log.mobs(0, 0, 100, 0, List.of(mob(7, 0, 10, false), mob(8, 15000, 10, false)));
        log.stop(100, "stopped");
        assertEquals(7, only("gone").get("id").getAsInt());
        assertEquals(1, log.deaths());
        assertEquals("stop", lines.getLast().get("event").getAsString());
    }

    @Test
    void onlyGainedItemsAreWritten() {
        log.inventory(0, Map.of("COAL", 5, "DRILL", 1));
        log.inventory(250, Map.of("COAL", 8));
        log.inventory(500, Map.of("COAL", 2, "FTX_3070", 1));
        assertEquals(List.of("COAL 3", "FTX_3070 1"), lines.stream()
                .map(o -> o.get("item").getAsString() + " " + o.get("count").getAsInt()).toList());
    }

    @Test
    void itemsMovedInAMenuAreNotGained() {
        log.inventory(0, Map.of("COAL", 5));
        log.forgetInventory();
        log.inventory(250, Map.of("COAL", 64));
        assertEquals(0, lines.size());
        log.inventory(500, Map.of("COAL", 65));
        assertEquals(1, only("item").get("count").getAsInt());
    }

    @Test
    void thePathIsThinned() {
        log.player(0, 0, 100, 0, 0, 0);
        log.player(50, 1, 100, 0, 0, 0);
        log.player(500, 2, 100, 0, 0, 0);
        log.player(1000, 2, 100, 0, 0, 0);
        log.player(1500, 2, 100, 0, 90, 0);
        assertEquals(List.of(0L, 500L, 1500L), all("at").stream().map(o -> o.get("t").getAsLong()).toList());
    }

    @Test
    void thePlaceIsWrittenWhenItChanges() {
        log.place(0, null, null);
        log.place(1, "Crystal Hollows", "Jungle");
        log.place(2, "Crystal Hollows", "Jungle");
        log.place(3, "Crystal Hollows", "Precursor Remnants");
        assertEquals(2, all("place").size());
    }

    @Test
    void startSaysWhichFormat() {
        log.start("test", "0.1.0", "26.2", "2026-12-21T21:00:00");
        assertEquals(RecordingLog.FORMAT, only("start").get("format").getAsInt());
    }

    @Test
    void theTabIsWrittenWhenItChanges() {
        log.tab(0, List.of("Faction Quests:", "Kill 10 Smoldering Blaze (0/10)"));
        log.tab(250, List.of("Faction Quests:", "Kill 10 Smoldering Blaze (0/10)"));
        log.tab(500, List.of("Faction Quests:", "Kill 10 Smoldering Blaze (1/10)"));
        assertEquals(2, all("tab").size());
        assertEquals("Kill 10 Smoldering Blaze (1/10)", all("tab").get(1).getAsJsonArray("lines").get(1).getAsString());
    }
}
