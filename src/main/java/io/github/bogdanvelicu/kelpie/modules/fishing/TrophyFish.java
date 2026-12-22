package io.github.bogdanvelicu.kelpie.modules.fishing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The trophy fish of the Crimson Isle: what each one needs to bite, and the chat line of a catch.
 *
 * <p>The needs are public facts, checked against the descriptions in SkyHanni's data repository
 * (constants/TrophyFish.json). {@link #note} holds what Kelpie cannot check for itself.
 */
enum TrophyFish {
    BLOBFISH("Blobfish"),
    FLYFISH("Flyfish", "you stand 8 blocks or more above the lava", "Blazing Volcano"),
    GOLDEN_FISH("Golden Fish", "you have fished for 8 to 12 minutes"),
    GUSHER("Gusher", "the volcano erupted 7 to 16 minutes ago", "Blazing Volcano"),
    KARATE_FISH("Karate Fish", "", "Dojo"),
    LAVAHORSE("Lavahorse"),
    MANA_RAY("Mana Ray", "you have at least 1,200 mana"),
    MOLDFIN("Moldfin", "", "Mystic Marsh"),
    OBFUSCATED_1("Obfuscated-1", "you use Corrupted Bait, or kill corrupted sea creatures"),
    OBFUSCATED_2("Obfuscated-2", "you use Obfuscated-1 as bait"),
    OBFUSCATED_3("Obfuscated-3", "you use Obfuscated-2 as bait"),
    SKELETON_FISH("Skeleton Fish", "", "Burning Desert", "Dragontail"),
    SLUGFISH("Slugfish"),
    SOUL_FISH("Soul Fish", "", "Stronghold"),
    STEAMING_HOT_FLOUNDER("Steaming-Hot Flounder", "the bobber is within 2 blocks of a geyser", "Blazing Volcano"),
    SULPHUR_SKITTER("Sulphur Skitter", "you stand within 4 blocks of a Sulphur block"),
    VANILLE("Vanille"),
    VOLCANIC_STONEFISH("Volcanic Stonefish", "", "Blazing Volcano");

    /** A caught trophy fish; {@code tier} is "" when the line had none. */
    record Caught(String fish, String tier) {
    }

    /** How long the bobber has to be out for a Slugfish (seconds). */
    static final int SLUGFISH_SECONDS = 20;
    /** The only rod a Vanille bites on, and only without enchantments. */
    static final String VANILLE_ROD = "Starter Lava Rod";

    /** Nothing but symbols may come before it: in "name: TROPHY FISH! ..." a player is talking. */
    private static final Pattern START = Pattern.compile("^[^\\p{L}\\p{N}:]*TROPHY FISH\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern LINE = Pattern.compile("TROPHY FISH\\W+You (?:have |just )?\\w+ (?:(?:an?|the|your first) )?"
            + "(.+?)(?:\\W+(BRONZE|SILVER|GOLD|DIAMOND)\\b.*)?[.!\\s]*$", Pattern.CASE_INSENSITIVE);

    final String label;
    final String note;
    final List<String> places;

    TrophyFish(String label) {
        this(label, "");
    }

    TrophyFish(String label, String note, String... places) {
        this.label = label;
        this.note = note;
        this.places = List.of(places);
    }

    /** Whether the server says something about a trophy fish; {@code text} without colours. */
    static boolean isLine(String text) {
        return START.matcher(text).find();
    }

    /** The fish a chat line says was caught, or null. */
    static Caught parse(String text) {
        Matcher m = LINE.matcher(text);
        if (!isLine(text) || !m.find()) {
            return null;
        }
        return new Caught(m.group(1).strip(), m.group(2) == null ? "" : m.group(2).toUpperCase(Locale.ROOT));
    }

    /** The line without what differs from catch to catch, to tell one wording from another. */
    static String wording(String text) {
        Caught c = parse(text);
        String t = c == null ? text : text.replace(c.fish, "<fish>");
        return t.replaceAll("(?i)\\b(BRONZE|SILVER|GOLD|DIAMOND)\\b", "<tier>").replaceAll("\\d+", "#").strip();
    }

    /** Whether {@code caught} is the fish the player typed, whatever the case, spaces and dashes. */
    static boolean matches(String typed, String caught) {
        String want = plain(typed);
        return !want.isEmpty() && plain(caught).contains(want);
    }

    /** The fish the player typed, or null when it is none of these or could be several. */
    static TrophyFish find(String typed) {
        TrophyFish found = null;
        for (TrophyFish f : values()) {
            if (plain(f.label).equals(plain(typed))) {
                return f;
            }
        }
        for (TrophyFish f : values()) {
            if (matches(typed, f.label)) {
                if (found != null) {
                    return null;
                }
                found = f;
            }
        }
        return found;
    }

    private static String plain(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** How long (ms) the bobber has to be out before reeling in can bring this fish. */
    long holdMs() {
        return this == SLUGFISH ? SLUGFISH_SECONDS * 1000L : 0;
    }

    /**
     * What stands in the way of this fish, one sentence each: {@code zone} is the sidebar's place, {@code rod} the name
     * of the rod. Conditions that cannot be checked are listed as something to look after.
     */
    List<String> problems(String zone, String rod, boolean enchanted) {
        List<String> out = new ArrayList<>();
        String z = zone.toLowerCase(Locale.ROOT);
        if (!places.isEmpty() && places.stream().noneMatch(p -> z.contains(p.toLowerCase(Locale.ROOT)))) {
            out.add(label + " only bites in the " + String.join(" or ", places) + (zone.isEmpty() ? "." : ", and you are in "
                    + zone + "."));
        }
        if (this == VANILLE && (!rod.contains(VANILLE_ROD) || enchanted)) {
            out.add(label + " only bites on a " + VANILLE_ROD + " without enchantments.");
        }
        if (!note.isEmpty()) {
            out.add(label + " only bites when " + note + "; look after that yourself.");
        }
        return out;
    }
}
