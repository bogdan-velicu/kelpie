package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import java.util.Locale;

/** The seven tests of the Dojo, by the name the sidebar gives them. */
public enum Challenge {
    CONTROL, DISCIPLINE, FORCE, MASTERY, SWIFTNESS, STAMINA, TENACITY;

    /** As the sidebar writes it: "Control". */
    public String label() {
        return name().charAt(0) + name().substring(1).toLowerCase(Locale.ROOT);
    }

    /** The test called {@code name}, or null. */
    static Challenge named(String name) {
        for (Challenge c : values()) {
            if (c.name().equalsIgnoreCase(name)) {
                return c;
            }
        }
        return null;
    }
}
