package io.github.bogdanvelicu.kelpie.util.client;

import io.github.bogdanvelicu.kelpie.Kelpie;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The mod's debug log. Framework services and modules call {@link #log}; lines go to an in-memory
 * ring buffer (read by the Debug Log HUD) and are appended, off-thread, to
 * {@code .minecraft/Kelpie/logs/debug-<date>.log}. Nothing is printed to chat or the game log.
 */
public final class DebugLog {
    private static final int CAPACITY = 200;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Deque<String> BUFFER = new ArrayDeque<>();
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Kelpie debug log");
        t.setDaemon(true);
        return t;
    });
    private static boolean fileBroken;

    private DebugLog() {
    }

    /** Records {@code message} from {@code source} (e.g. a module or service name). Any thread. */
    public static void log(String source, String message) {
        String line = LocalTime.now().format(TIME) + " [" + source + "] " + message;
        synchronized (BUFFER) {
            BUFFER.addLast(line);
            while (BUFFER.size() > CAPACITY) {
                BUFFER.removeFirst();
            }
        }
        ActionRecorder.event(source, message);
        if (!fileBroken) {
            WRITER.execute(() -> append(line));
        }
    }

    /** The most recent {@code n} lines, oldest first. */
    public static List<String> recent(int n) {
        synchronized (BUFFER) {
            int skip = Math.max(0, BUFFER.size() - n);
            List<String> out = new ArrayList<>(Math.min(n, BUFFER.size()));
            int i = 0;
            for (String s : BUFFER) {
                if (i++ >= skip) {
                    out.add(s);
                }
            }
            return out;
        }
    }

    public static boolean isEmpty() {
        synchronized (BUFFER) {
            return BUFFER.isEmpty();
        }
    }

    public static void clear() {
        synchronized (BUFFER) {
            BUFFER.clear();
        }
    }

    public static Path logFile() {
        return Kelpie.DIR.resolve("logs")
                .resolve("debug-" + LocalDate.now() + ".log");
    }

    private static void append(String line) {
        try {
            Path file = logFile();
            Files.createDirectories(file.getParent());
            try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                w.write(line);
                w.write(System.lineSeparator());
            }
        } catch (IOException e) {
            fileBroken = true;
            Kelpie.LOGGER.warn("Debug log file unavailable: {}", e.toString());
        }
    }
}
