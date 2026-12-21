package io.github.bogdanvelicu.kelpie.util.feedback;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AttemptsTest {
    @TempDir
    Path tmp;
    private final AtomicReference<ZonedDateTime> now =
            new AtomicReference<>(ZonedDateTime.of(2026, 12, 20, 12, 0, 0, 0, ZoneOffset.UTC));

    @BeforeEach
    void setUp() {
        Attempts.dir(tmp);
        Attempts.clock(now::get);
    }

    @AfterEach
    void tearDown() {
        Attempts.abandonAll("test over");
        Attempts.flush();
        Attempts.clock(() -> ZonedDateTime.now(ZoneOffset.UTC));
    }

    private List<String> lines(LocalDate day) throws Exception {
        Attempts.flush();
        Path f = Attempts.file(tmp, day);
        return Files.exists(f) ? Files.readAllLines(f) : List.of();
    }

    @Test
    void aRecordPerEnd() throws Exception {
        Attempt a = Attempts.begin("Test", "walk", "to here");
        a.count("repath").count("repath");
        a.end(Attempt.Outcome.FAILED, "no_path");
        List<String> l = lines(LocalDate.of(2026, 12, 20));
        assertEquals(1, l.size());
        JsonObject o = JsonParser.parseString(l.get(0)).getAsJsonObject();
        assertEquals("FAILED", o.get("outcome").getAsString());
        assertEquals("no_path", o.get("cause").getAsString());
        assertEquals(2, o.getAsJsonObject("counts").get("repath").getAsInt());
        assertTrue(l.get(0).length() < 300);
    }

    @Test
    void endTwiceCountsOnce() throws Exception {
        Attempt a = Attempts.begin("Test", "walk", "");
        a.end(Attempt.Outcome.OK, "");
        a.end(Attempt.Outcome.ABANDONED, "cancelled");
        List<String> l = lines(LocalDate.of(2026, 12, 20));
        assertEquals(1, l.size());
        assertTrue(l.get(0).contains("\"OK\""));
    }

    @Test
    void abandonAllClosesOpen() throws Exception {
        Attempts.begin("Test", "walk", "");
        Attempts.begin("Other", "engage", "");
        Attempts.abandonAll("world change");
        List<String> l = lines(LocalDate.of(2026, 12, 20));
        assertEquals(2, l.size());
        assertTrue(l.stream().allMatch(s -> s.contains("ABANDONED") && s.contains("world change")));
    }

    @Test
    void abandonOwnedByLeavesOthers() throws Exception {
        Attempts.begin("Test", "walk", "");
        Attempt other = Attempts.begin("Other", "engage", "");
        Attempts.abandonOwnedBy("Test");
        assertEquals(1, lines(LocalDate.of(2026, 12, 20)).size());
        assertFalse(other.ended());
    }

    @Test
    void writesToTheDayItEnded() throws Exception {
        now.set(ZonedDateTime.of(2026, 12, 20, 23, 59, 59, 0, ZoneOffset.UTC));
        Attempts.begin("Test", "walk", "").end(Attempt.Outcome.OK, "");
        now.set(ZonedDateTime.of(2026, 12, 21, 0, 0, 1, 0, ZoneOffset.UTC));
        Attempts.begin("Test", "walk", "").end(Attempt.Outcome.OK, "");
        assertEquals(1, lines(LocalDate.of(2026, 12, 20)).size());
        assertEquals(1, lines(LocalDate.of(2026, 12, 21)).size());
    }

    @Test
    void unwritableDirDoesNotThrow() throws Exception {
        Path file = Files.writeString(tmp.resolve("plain"), "x");
        Attempts.dir(file.resolve("sub"));
        assertDoesNotThrow(() -> {
            Attempts.begin("Test", "walk", "").end(Attempt.Outcome.OK, "");
            Attempts.flush();
        });
    }

    @Test
    void pruneByAgeAndSize() throws Exception {
        LocalDate today = LocalDate.of(2026, 12, 20);
        byte[] fourMb = new byte[4 * 1024 * 1024];
        for (int d = 0; d < 16; d++) {
            Files.write(Attempts.file(tmp, today.minusDays(d)), fourMb);
        }
        Attempts.prune(tmp, today);
        long total = 0;
        try (var s = Files.list(tmp)) {
            for (Path p : s.toList()) {
                LocalDate day = LocalDate.parse(p.getFileName().toString().substring(9, 19));
                assertFalse(day.isBefore(today.minusDays(Attempts.KEEP_DAYS)), p.toString());
                total += Files.size(p);
            }
        }
        assertTrue(total <= Attempts.KEEP_BYTES, "total " + total);
        assertTrue(Files.exists(Attempts.file(tmp, today)), "today's file is kept");
    }

    @Test
    void attemptsNeverEndedAreClosedPastTheCap() throws Exception {
        Attempt first = Attempts.begin("Test", "engage", "dropped");
        for (int i = 0; i < Attempts.MAX_OPEN; i++) {
            Attempts.begin("Test", "engage", "");
        }
        assertTrue(first.ended());
        assertTrue(lines(LocalDate.of(2026, 12, 20)).get(0).contains("never ended"));
    }
}
