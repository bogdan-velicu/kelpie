package io.github.bogdanvelicu.kelpie.modules.common;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * The folder with the saved routes, one JSON file each. A route stays in the file it was read from, whatever that file
 * is called, and a new one never takes a file that exists: two names that make the same file name (all letters outside
 * A-Z become "_"), or a file that could not be read, are left alone.
 */
final class RouteFiles {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path dir;
    private final Consumer<String> problems;
    /** The file of each route, by {@link #key}. */
    private final Map<String, Path> files = new HashMap<>();

    RouteFiles(Path dir, Consumer<String> problems) {
        this.dir = dir;
        this.problems = problems;
    }

    /** Route names are the same whatever their case. */
    static String key(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    /** Reads every file; of two files with a route of the same name the first (by file name) is used. */
    Map<String, MiningRoutes.Route> load() {
        files.clear();
        Map<String, MiningRoutes.Route> out = new LinkedHashMap<>();
        if (!Files.isDirectory(dir)) {
            return out;
        }
        List<Path> found = new ArrayList<>();
        try (Stream<Path> all = Files.list(dir)) {
            all.filter(f -> f.getFileName().toString().endsWith(".json")).sorted().forEach(found::add);
        } catch (IOException e) {
            problems.accept("The routes could not be read: " + e.getMessage());
        }
        for (Path f : found) {
            try {
                MiningRoutes.Route r = MiningRoutes.fromJson(
                        JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject());
                if (r == null) {
                    problems.accept("Skipped " + f.getFileName() + ", it has no route name");
                } else if (out.putIfAbsent(key(r.name()), r) != null) {
                    problems.accept("Skipped " + f.getFileName() + ": " + files.get(key(r.name())).getFileName()
                            + " already has a route called " + r.name());
                } else {
                    files.put(key(r.name()), f);
                }
            } catch (Exception e) {
                problems.accept("Skipped " + f.getFileName() + ", it is not a route: " + e.getMessage());
            }
        }
        return out;
    }

    /** Writes a route; the old file stays whole until the new one is complete. False when that failed. */
    boolean write(MiningRoutes.Route r) {
        try {
            Files.createDirectories(dir);
            Path file = files.get(key(r.name()));
            if (file == null) {
                file = unused(r.name());
            }
            Path part = file.resolveSibling(file.getFileName() + ".part");
            Files.writeString(part, GSON.toJson(MiningRoutes.toJson(r)), StandardCharsets.UTF_8);
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
            files.put(key(r.name()), file);
            return true;
        } catch (IOException e) {
            problems.accept("The route " + r.name() + " could not be written: " + e.getMessage());
            return false;
        }
    }

    /** Deletes a route's file. False when that failed. */
    boolean delete(String name) {
        Path file = files.get(key(name));
        if (file == null) {
            return true;
        }
        try {
            Files.deleteIfExists(file);
            files.remove(key(name));
            return true;
        } catch (IOException e) {
            problems.accept("The file of route " + name + " could not be deleted: " + e.getMessage());
            return false;
        }
    }

    private Path unused(String name) {
        String base = name.trim().replaceAll("[^A-Za-z0-9 _-]", "_");
        Path f = dir.resolve(base + ".json");
        for (int i = 2; Files.exists(f); i++) {
            f = dir.resolve(base + " " + i + ".json");
        }
        return f;
    }
}
