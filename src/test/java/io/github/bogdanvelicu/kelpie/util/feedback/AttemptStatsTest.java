package io.github.bogdanvelicu.kelpie.util.feedback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class AttemptStatsTest {
    private static String rec(String kind, String outcome, String cause, long ms) {
        return "{\"kind\":\"" + kind + "\",\"outcome\":\"" + outcome + "\",\"ms\":" + ms
                + (cause == null ? "" : ",\"cause\":\"" + cause + "\"") + ",\"area\":\"Mines\"}";
    }

    @Test
    void summaryPerKind() {
        List<String> out = AttemptStats.summarise(List.of(
                rec("walk", "OK", null, 1000), rec("walk", "OK", null, 2000), rec("walk", "OK", null, 3000),
                rec("walk", "FAILED", "no path: stuck (x)", 4000),
                rec("commission", "OK", null, 60_000), rec("commission", "TIMEOUT", "no_progress", 180_000),
                "not json"));
        String walk = out.stream().filter(l -> l.startsWith("walk")).findFirst().orElseThrow();
        String comm = out.stream().filter(l -> l.startsWith("commission")).findFirst().orElseThrow();
        assertTrue(walk.startsWith("walk 4, 75% ok"), walk);
        assertTrue(walk.contains("no path ×1"), walk);
        assertTrue(comm.startsWith("commission 2, 50% ok"), comm);
        assertTrue(comm.contains("no_progress ×1"), comm);
        assertTrue(out.stream().anyMatch(l -> l.equals("most failures: Mines ×2")), out.toString());
    }

    @Test
    void abandonedIsNeitherSuccessNorFailure() {
        List<String> out = AttemptStats.summarise(List.of(rec("engage", "OK", null, 10),
                rec("engage", "ABANDONED", "cancelled", 10)));
        assertEquals("engage 2, 50% ok, median 0.0 s", out.get(0));
    }
}
