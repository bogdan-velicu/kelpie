package io.github.bogdanvelicu.kelpie.util.feedback;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.bogdanvelicu.kelpie.Kelpie;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Outcome records: one JSON line per {@link Attempt}, appended to {@code Kelpie/attempts/attempts-<date>.jsonl} by a
 * background thread (no disk work on the client thread). Records hold only the module's own facts (no player names,
 * no chat), so they can be sent in later with the player's agreement. Retention: 14 days and 50 MB, applied at
 * start-up ({@link #prune}).
 */
public final class Attempts {
    static final int KEEP_DAYS = 14;
    static final long KEEP_BYTES = 50L * 1024 * 1024;
    /** Open attempts kept at most; past it the oldest is closed as never ended. */
    static final int MAX_OPEN = 64;

    /** Where the game is for a record: area and block position; any part may be null. */
    public record Where(String area, int[] pos) { }

    private static final List<Attempt> OPEN = new ArrayList<>();
    private static final LinkedBlockingQueue<Job> QUEUE = new LinkedBlockingQueue<>();
    private static volatile Path dir;
    private static volatile Supplier<ZonedDateTime> clock = () -> ZonedDateTime.now(ZoneId.systemDefault());
    private static volatile Supplier<Where> where = () -> new Where(null, null);
    private static volatile String version = "?";
    private static volatile boolean warned;
    private static Thread writer;

    private record Job(LocalDate day, String line, Runnable done) { }

    private Attempts() { }

    /** Wire once at start-up: where the files go, the build, and how to read area and position; prunes old files. */
    public static synchronized void init(Path directory, String buildVersion, Supplier<Where> whereNow) {
        dir = directory;
        version = buildVersion;
        where = whereNow;
        try {
            prune(directory, clock.get().toLocalDate());
        } catch (RuntimeException e) {
            Kelpie.LOGGER.warn("Attempt records: pruning failed: {}", e.toString());
        }
    }

    /** Test hooks. */
    static void dir(Path d) {
        dir = d;
    }

    static void clock(Supplier<ZonedDateTime> c) {
        clock = c;
    }

    /** Starts an attempt by {@code module} of {@code kind} ("walk", "commission", ...), {@code detail} a few words. */
    public static Attempt begin(String module, String kind, String detail) {
        Where w = safeWhere();
        Attempt a = new Attempt(module, kind, detail, clock.get().toInstant().toEpochMilli(), w.area(), w.pos());
        Attempt lost = null;
        synchronized (OPEN) {
            OPEN.add(a);
            if (OPEN.size() > MAX_OPEN) {
                lost = OPEN.getFirst();
            }
        }
        if (lost != null) {
            // Something dropped an attempt without ending it: record it as lost rather than keep it forever.
            lost.end(Attempt.Outcome.ABANDONED, "never ended");
        }
        return a;
    }

    /** Ends every open attempt as abandoned (world change). */
    public static void abandonAll(String why) {
        List<Attempt> all;
        synchronized (OPEN) {
            all = new ArrayList<>(OPEN);
        }
        for (Attempt a : all) {
            a.end(Attempt.Outcome.ABANDONED, why);
        }
    }

    /** Ends the open attempts of {@code module} as abandoned (it was turned off). */
    public static void abandonOwnedBy(String module) {
        List<Attempt> mine = new ArrayList<>();
        synchronized (OPEN) {
            for (Attempt a : OPEN) {
                if (a.module.equals(module)) {
                    mine.add(a);
                }
            }
        }
        for (Attempt a : mine) {
            a.end(Attempt.Outcome.ABANDONED, "module off");
        }
    }

    /** Told how each attempt ended; {@code failed} covers running out of time, an abandoned one is neither. */
    @FunctionalInterface
    public interface Ended {
        void ended(String module, String kind, String cause, boolean ok, boolean failed);
    }

    private static final List<Ended> LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    public static void onEnded(Ended listener) {
        LISTENERS.add(listener);
    }

    static void ended(Attempt a, Attempt.Outcome outcome, String cause) {
        for (Ended l : LISTENERS) {
            l.ended(a.module, a.kind, cause, outcome == Attempt.Outcome.OK,
                    outcome == Attempt.Outcome.FAILED || outcome == Attempt.Outcome.TIMEOUT);
        }
        synchronized (OPEN) {
            OPEN.remove(a);
        }
        try {
            ZonedDateTime now = clock.get();
            QUEUE.add(new Job(now.toLocalDate(), json(a, outcome, cause, now.toInstant().toEpochMilli()), null));
            startWriter();
        } catch (RuntimeException e) {
            warnOnce(e);
        }
    }

    static String json(Attempt a, Attempt.Outcome outcome, String cause, long nowMs) {
        JsonObject o = new JsonObject();
        o.addProperty("t", nowMs);
        o.addProperty("v", version);
        o.addProperty("module", a.module);
        o.addProperty("kind", a.kind);
        if (a.detail != null && !a.detail.isEmpty()) {
            o.addProperty("detail", a.detail);
        }
        if (a.area != null) {
            o.addProperty("area", a.area);
        }
        if (a.from != null) {
            o.add("from", ints(a.from));
        }
        Where w = safeWhere();
        if (w.pos() != null) {
            o.add("to", ints(w.pos()));
        }
        o.addProperty("ms", Math.max(0, nowMs - a.startMs));
        o.addProperty("outcome", outcome.name());
        if (cause != null && !cause.isEmpty()) {
            o.addProperty("cause", cause);
        }
        if (!a.counts.isEmpty()) {
            JsonObject c = new JsonObject();
            a.counts.forEach(c::addProperty);
            o.add("counts", c);
        }
        if (a.incident != null) {
            o.addProperty("incident", a.incident);
        }
        if (a.repeat > 0) {
            o.addProperty("repeat", a.repeat);
        }
        return o.toString();
    }

    private static JsonArray ints(int[] v) {
        JsonArray arr = new JsonArray();
        for (int i : v) {
            arr.add(i);
        }
        return arr;
    }

    /** Where the player is now (area and block), as records see it. */
    public static Where whereNow() {
        return safeWhere();
    }

    private static Where safeWhere() {
        try {
            Where w = where.get();
            return w == null ? new Where(null, null) : w;
        } catch (RuntimeException e) {
            return new Where(null, null);
        }
    }

    /** Blocks until every record so far is on disk (tests, shutdown). */
    public static void flush() {
        java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        QUEUE.add(new Job(null, null, latch::countDown));
        startWriter();
        try {
            latch.await(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** The file of {@code day}. */
    public static Path file(Path directory, LocalDate day) {
        return directory.resolve("attempts-" + day + ".jsonl");
    }

    public static Path dir() {
        return dir;
    }

    private static synchronized void startWriter() {
        if (writer != null && writer.isAlive()) {
            return;
        }
        writer = new Thread(Attempts::drain, "Kelpie attempt records");
        writer.setDaemon(true);
        writer.start();
    }

    private static void drain() {
        while (true) {
            Job j;
            try {
                j = QUEUE.take();
            } catch (InterruptedException e) {
                return;
            }
            if (j.line() != null) {
                write(j.day(), j.line());
            }
            if (j.done() != null) {
                j.done().run();
            }
        }
    }

    private static void write(LocalDate day, String line) {
        Path d = dir;
        if (d == null) {
            return;
        }
        try {
            Files.createDirectories(d);
            try (Writer w = Files.newBufferedWriter(file(d, day), StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND)) {
                w.write(line);
                w.write('\n');
            }
        } catch (IOException | RuntimeException e) {
            warnOnce(e);
        }
    }

    private static void warnOnce(Exception e) {
        if (!warned) {
            warned = true;
            Kelpie.LOGGER.warn("Attempt records unavailable: {}", e.toString());
        }
    }

    /** Deletes record files older than {@value #KEEP_DAYS} days, then the oldest until the rest fit 50 MB. */
    static void prune(Path directory, LocalDate today) {
        if (directory == null || !Files.isDirectory(directory)) {
            return;
        }
        List<Path> files;
        try (Stream<Path> s = Files.list(directory)) {
            files = new ArrayList<>(s.filter(p -> p.getFileName().toString().matches("attempts-\\d{4}-\\d{2}-\\d{2}\\.jsonl"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString())).toList());
        } catch (IOException e) {
            return;
        }
        LocalDate oldest = today.minusDays(KEEP_DAYS);
        long total = 0;
        List<Path> kept = new ArrayList<>();
        for (Path p : files) {
            String name = p.getFileName().toString();
            LocalDate day = LocalDate.parse(name.substring(9, 19));
            if (day.isBefore(oldest)) {
                delete(p);
            } else {
                kept.add(p);
                total += size(p);
            }
        }
        for (int i = 0; i < kept.size() && total > KEEP_BYTES; i++) {
            total -= size(kept.get(i));
            delete(kept.get(i));
        }
    }

    private static long size(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return 0;
        }
    }

    private static void delete(Path p) {
        try {
            Files.deleteIfExists(p);
        } catch (IOException ignored) {
            // the next start-up tries again
        }
    }
}
