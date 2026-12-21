package io.github.bogdanvelicu.kelpie.util.hypixel;

import io.github.bogdanvelicu.kelpie.Kelpie;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Finds NPCs by name among everything known about them: those loaded now, those remembered ({@link NpcMemory}) and the
 * list that comes with the mod ({@code assets/kelpie/npcs.txt}, made by {@code scripts/npcs.py}). Plain data in and
 * out; {@link NpcWatch} has the game's side.
 */
public final class NpcDirectory {
    /** Where a position comes from; the earlier one counts. */
    public enum Source { LOADED, REMEMBERED, SHIPPED }

    /** {@code plain}: the name as it is compared ({@link NpcDirectory#plain}), worked out once. */
    public record Entry(NpcSpot spot, Source source, String plain) {
        public Entry(NpcSpot spot, Source source) {
            this(spot, source, NpcDirectory.plain(spot.name()));
        }
    }

    /** The NPCs a name fits: on the player's island and elsewhere. */
    public record Result(List<Entry> here, List<Entry> elsewhere) {
        public boolean isEmpty() {
            return here.isEmpty() && elsewhere.isEmpty();
        }
    }

    static final int MAX_CLOSE = 3;
    /** Two positions of one name at most this far apart (blocks) are the same NPC. */
    public static final double NEAR = 16;
    private static final Pattern PUNCTUATION = Pattern.compile("[^\\p{L}\\p{N} ]");
    private static final Pattern SPACES = Pattern.compile(" +");
    /** Names made plain so far (tests count the work with it). */
    static long normalised;
    private static List<NpcSpot> shipped;

    private NpcDirectory() {
    }

    /** The list that comes with the mod. */
    public static synchronized List<NpcSpot> shipped() {
        if (shipped == null) {
            try (InputStream in = NpcDirectory.class.getResourceAsStream("/assets/kelpie/npcs.txt")) {
                shipped = parse(new BufferedReader(new InputStreamReader(Objects.requireNonNull(in), StandardCharsets.UTF_8)).lines().toList());
            } catch (IOException | RuntimeException e) {
                Kelpie.LOGGER.error("The list of NPCs is unavailable", e);
                shipped = List.of();
            }
        }
        return shipped;
    }

    /** Lines of {@code island|x|y|z|name}, the block the feet are in; comments and broken lines are left out. */
    static List<NpcSpot> parse(List<String> lines) {
        List<NpcSpot> out = new ArrayList<>();
        for (String line : lines) {
            String[] f = line.split("\\|", -1);
            if (line.startsWith("#") || f.length != 5 || f[4].isBlank()) {
                continue;
            }
            try {
                // the middle of the block
                out.add(new NpcSpot(f[4], f[0], Math.floor(Double.parseDouble(f[1])) + 0.5, Double.parseDouble(f[2]),
                        Math.floor(Double.parseDouble(f[3])) + 0.5));
            } catch (NumberFormatException e) {
                // left out
            }
        }
        return List.copyOf(out);
    }

    /**
     * Everybody known, each once: an NPC that is loaded or remembered takes the place of the nearest less certain entry
     * of its name within {@value #NEAR} blocks. One farther off may be another NPC with the same name.
     */
    public static List<Entry> merge(List<NpcSpot> loaded, List<NpcSpot> remembered, List<NpcSpot> shipped) {
        return merge(loaded, remembered, shipped, Set.of());
    }

    /**
     * The same without those of {@code shipped} that the player has seen {@code empty}, if another place on the island is
     * known for the name. The only one stays: some NPCs come and go.
     */
    static List<Entry> merge(List<NpcSpot> loaded, List<NpcSpot> remembered, List<NpcSpot> shipped, Set<NpcSpot> empty) {
        return mergeEntries(entries(loaded, Source.LOADED), entries(remembered, Source.REMEMBERED), entries(shipped, Source.SHIPPED), empty);
    }

    private static List<Entry> entries(List<NpcSpot> spots, Source source) {
        return spots.stream().map(s -> new Entry(s, source)).toList();
    }

    private static List<Entry> mergeEntries(List<Entry> loaded, List<Entry> remembered, List<Entry> shipped, Set<NpcSpot> empty) {
        record Who(String island, String plain) {
            Who(Entry e) {
                this(e.spot().island(), e.plain());
            }
        }
        Map<Who, List<Entry>> old = remembered.stream().collect(Collectors.groupingBy(Who::new));
        Map<Who, List<Entry>> list = shipped.stream().collect(Collectors.groupingBy(Who::new));
        Set<Entry> replaced = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Entry> out = new ArrayList<>(loaded.size() + remembered.size() + shipped.size());
        for (Entry e : loaded) {
            out.add(e);
            nearest(old.get(new Who(e)), e, replaced);
            nearest(list.get(new Who(e)), e, replaced);
        }
        for (Entry e : remembered) {
            if (!replaced.contains(e)) {
                out.add(e);
                nearest(list.get(new Who(e)), e, replaced);
            }
        }
        List<Entry> listed = shipped.stream().filter(e -> !replaced.contains(e)).toList();
        Set<Who> elsewhere = Stream.concat(out.stream(), listed.stream().filter(e -> !empty.contains(e.spot())))
                .map(Who::new).collect(Collectors.toSet());
        listed.stream().filter(e -> !empty.contains(e.spot()) || !elsewhere.contains(new Who(e))).forEach(out::add);
        return List.copyOf(out);
    }

    /** Adds the one of {@code same} (null: nobody) that {@code sure} takes the place of to {@code replaced}. */
    private static void nearest(List<Entry> same, Entry sure, Set<Entry> replaced) {
        if (same != null) {
            same.stream().filter(o -> !replaced.contains(o) && o.spot().distanceTo(sure.spot()) <= NEAR)
                    .min(Comparator.comparingDouble(o -> o.spot().distanceTo(sure.spot()))).ifPresent(replaced::add);
        }
    }

    /** {@link #merge}, done again only when somebody in it changed. */
    static final class Cache {
        private final List<Entry> shipped;
        private List<NpcSpot> loaded;
        private Object version;
        private List<Entry> remembered = List.of();
        private Set<NpcSpot> empty = Set.of();
        private List<Entry> all = List.of();
        /** How often the list was put together (tests). */
        int builds;

        Cache(List<NpcSpot> shipped) {
            this.shipped = entries(shipped, Source.SHIPPED);
        }

        /** {@code version} stands for what the two suppliers give, which are asked again only when it is another one. */
        List<Entry> get(List<NpcSpot> loaded, Object version, Supplier<List<NpcSpot>> remembered, Supplier<Set<NpcSpot>> empty) {
            boolean sameMemory = version.equals(this.version);
            if (sameMemory && loaded.equals(this.loaded)) {
                return all;
            }
            if (!sameMemory) {
                this.remembered = entries(remembered.get(), Source.REMEMBERED);
                this.empty = empty.get();
                this.version = version;
            }
            this.loaded = List.copyOf(loaded);
            all = mergeEntries(entries(loaded, Source.LOADED), this.remembered, shipped, this.empty);
            builds++;
            return all;
        }
    }

    /** The NPCs {@code query} fits, seen from the island {@code here}; whole names, if any, leave out partial ones. */
    public static Result find(String query, String here, List<Entry> all) {
        String q = plain(query);
        if (q.isEmpty()) {
            return new Result(List.of(), List.of());
        }
        List<Entry> hits = all.stream().filter(e -> e.plain().equals(q)).toList();
        if (hits.isEmpty()) {
            hits = all.stream().filter(e -> e.plain().contains(q)).toList();
        }
        return new Result(hits.stream().filter(e -> e.spot().island().equals(here)).toList(),
                hits.stream().filter(e -> !e.spot().island().equals(here)).toList());
    }

    /** Up to {@value #MAX_CLOSE} names {@code query} may be a misspelling of, the closest first. */
    public static List<String> closeNames(String query, List<Entry> all) {
        String q = plain(query);
        int most = Math.max(1, q.length() / 3);
        record Close(String name, int off) {
        }
        return all.stream().map(e -> e.spot().name()).distinct()
                .map(n -> new Close(n, Stream.concat(Stream.of(plain(n)), Stream.of(plain(n).split(" ")))
                        .mapToInt(part -> distance(q, part)).min().orElse(Integer.MAX_VALUE)))
                .filter(c -> c.off() <= most)
                .sorted(Comparator.comparingInt(Close::off).thenComparingInt(c -> c.name().length()).thenComparing(Close::name))
                .limit(MAX_CLOSE).map(Close::name).toList();
    }

    /** Names to complete {@code typed} with: those on the island {@code here}, and once something is typed, all others. */
    public static List<String> completions(String typed, String here, List<Entry> all) {
        String q = plain(typed);
        return all.stream().filter(e -> e.plain().contains(q))
                .filter(e -> !q.isEmpty() || e.spot().island().equals(here))
                .sorted(Comparator.comparing((Entry e) -> !e.spot().island().equals(here)).thenComparing(e -> e.spot().name()))
                .map(e -> e.spot().name()).distinct().toList();
    }

    /** A name as it is compared: lowercase, without punctuation. */
    public static String plain(String name) {
        normalised++;
        return SPACES.matcher(PUNCTUATION.matcher(name.toLowerCase(Locale.ROOT)).replaceAll("")).replaceAll(" ").trim();
    }

    /** Letters to add, drop or change to get from {@code a} to {@code b}. */
    private static int distance(String a, String b) {
        int[] row = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            row[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            int diagonal = row[0];
            row[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int above = row[j];
                row[j] = Math.min(Math.min(above, row[j - 1]) + 1, diagonal + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                diagonal = above;
            }
        }
        return row[b.length()];
    }
}
