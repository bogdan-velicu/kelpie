package io.github.bogdanvelicu.kelpie.util.hypixel;

import java.util.ArrayList;
import java.util.List;

/**
 * What to do for a name the player looks for: plain data in and out, the module does it.
 *
 * @param message what to tell the player; "" when going to the one NPC says it all
 * @param options who the name fits, those on the player's island first
 */
public record NpcSearch(Kind kind, String message, List<NpcDirectory.Entry> options) {
    public enum Kind {
        /** To the only option, on this island. */
        GO,
        /** To the only option, on another island. */
        ELSEWHERE,
        /** The player picks one; nothing starts by itself. */
        CHOOSE,
        /** Nobody has that name. */
        UNKNOWN
    }

    /** @param all from {@link NpcDirectory#merge} */
    public static NpcSearch of(String query, NpcPlace here, List<NpcDirectory.Entry> all) {
        NpcDirectory.Result found = NpcDirectory.find(query, here.island(), all);
        List<NpcDirectory.Entry> options = new ArrayList<>(found.here());
        options.addAll(found.elsewhere());
        if (options.isEmpty()) {
            List<String> close = NpcDirectory.closeNames(query, all);
            return new NpcSearch(Kind.UNKNOWN, "§cI don't know an NPC called " + query + "."
                    + (close.isEmpty() ? "" : " Did you mean " + String.join(", ", close) + "?")
                    + (here.personal() && !here.pending() ? " §7" + learned(here) : ""), options);
        }
        if (found.here().size() == 1) {
            return new NpcSearch(Kind.GO, "", found.here());
        }
        if (found.here().isEmpty() && here.pending()) {
            // The one meant may be right here: nothing starts before that is clear.
            return new NpcSearch(Kind.CHOOSE, "I don't know yet which island you are on. Try again in a moment, or click the one you mean:", options);
        }
        if (found.here().isEmpty() && here.personal()) {
            // Most likely the one here is meant, and that one nobody can know beforehand.
            boolean oneName = options.stream().map(NpcDirectory.Entry::plain).distinct().count() == 1;
            return new NpcSearch(Kind.CHOOSE, (oneName ? options.getFirst().spot().name() : query)
                    + (here.keep() == NpcPlace.Keep.NOTHING ? " isn't in sight here. "
                    : " hasn't been seen on " + NpcPlace.label(here.island()) + " yet. ") + learned(here) + " Elsewhere:", options);
        }
        if (options.size() == 1) {
            return new NpcSearch(Kind.ELSEWHERE, "", options);
        }
        return new NpcSearch(Kind.CHOOSE, options.size() + " NPCs match " + query + ". Click the one you mean:", options);
    }

    private static String learned(NpcPlace here) {
        return here.keep() == NpcPlace.Keep.NOTHING ? "NPCs on other players' islands are not remembered."
                : "NPCs here are learned when you come near them.";
    }
}
