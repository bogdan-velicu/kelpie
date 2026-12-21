package io.github.bogdanvelicu.kelpie.module;

/** Feature categories shown as GUI pages. */
public enum Category {
    MINING("Mining"),
    SKILLS("Skills"),
    QOL("QoL"),
    VISUALS("Visuals"),
    MISC("Misc");

    private final String displayName;

    Category(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
