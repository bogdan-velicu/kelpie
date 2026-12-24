package io.github.bogdanvelicu.kelpie.setting;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A list-of-strings setting, saved as one comma-separated line. A comma inside an entry is saved as {@code \,}; a
 * backslash before anything that needs none is taken as it is, so lists written without escapes load too.
 *
 * <p>In a list made {@link #checkable} every entry has a check box: a cleared one stays in the list but is left out of
 * {@link #active}. It is saved with {@code \!} in front.
 */
public class StringListSetting extends Setting<List<String>> {
    /** In front of a saved entry whose box is cleared. */
    private static final String OFF = "\\!";

    public StringListSetting(String name, String description, List<String> defaultValue) {
        super(name, description, new ArrayList<>(defaultValue));
    }

    public StringListSetting(String name, String description) {
        this(name, description, new ArrayList<>());
    }

    private boolean checkable;
    /** The entries whose box is cleared, in lower case. */
    private final Set<String> off = new HashSet<>();

    /** Gives every entry a check box. */
    public StringListSetting checkable() {
        checkable = true;
        return this;
    }

    public boolean isCheckable() {
        return checkable;
    }

    public boolean isActive(String entry) {
        return !off.contains(key(entry));
    }

    public void setActive(String entry, boolean active) {
        if (active) {
            off.remove(key(entry));
        } else if (checkable) {
            off.add(key(entry));
        }
    }

    /** The entries whose box is ticked (all of them in a list without boxes). */
    public List<String> active() {
        return get().stream().filter(this::isActive).toList();
    }

    /** Removes the entry at {@code index}; added again later, it starts ticked. */
    public void remove(int index) {
        List<String> copy = new ArrayList<>(get());
        if (index >= 0 && index < copy.size()) {
            off.remove(key(copy.remove(index)));
            set(copy);
        }
    }

    /** Adds what was typed, one entry or several separated by commas, without doubles. */
    public void add(String typed) {
        List<String> copy = new ArrayList<>(get());
        for (String part : typed.split(",")) {
            String entry = part.trim();
            if (!entry.isEmpty() && copy.stream().noneMatch(entry::equalsIgnoreCase)) {
                copy.add(entry);
            }
        }
        set(copy);
    }

    private static String key(String entry) {
        return entry.toLowerCase(Locale.ROOT);
    }

    public boolean contains(String value) {
        if (value == null) return false;
        for (String s : get()) {
            if (s.equalsIgnoreCase(value)) return true;
        }
        return false;
    }

    public List<String> lowercased() {
        return get().stream().map(s -> s.toLowerCase().trim()).collect(Collectors.toList());
    }

    @Override
    public String serialize() {
        return get().stream().map(e -> (isActive(e) ? "" : OFF) + escape(e)).collect(Collectors.joining(","));
    }

    @Override
    public void deserialize(String raw) {
        if (raw == null) return;
        List<String> parsed = new ArrayList<>();
        off.clear();
        StringBuilder entry = new StringBuilder();
        boolean cleared = false;
        int keep = 0; // unescaped spaces past this length are trimmed
        for (int i = 0; i <= raw.length(); i++) {
            char c = i < raw.length() ? raw.charAt(i) : ',';
            if (checkable && entry.isEmpty() && raw.startsWith(OFF, i)) {
                cleared = true;
                i += OFF.length() - 1;
            } else if (c == '\\' && i + 1 < raw.length() && isEscapable(raw.charAt(i + 1))) {
                entry.append(raw.charAt(++i));
                keep = entry.length();
            } else if (c == ',') {
                entry.setLength(keep);
                if (!entry.isEmpty()) {
                    parsed.add(entry.toString());
                    if (cleared) {
                        off.add(key(entry.toString()));
                    }
                }
                cleared = false;
                entry.setLength(0);
                keep = 0;
            } else if (!Character.isWhitespace(c)) {
                entry.append(c);
                keep = entry.length();
            } else if (!entry.isEmpty()) {
                entry.append(c);
            }
        }
        set(parsed);
    }

    /** A comma, a backslash, and a space at either end of the entry get a backslash in front. */
    private static String escape(String entry) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < entry.length(); i++) {
            char c = entry.charAt(i);
            boolean end = i == 0 || i == entry.length() - 1;
            if (c == ',' || c == '\\' || end && Character.isWhitespace(c)) {
                out.append('\\');
            }
            out.append(c);
        }
        return out.toString();
    }

    private static boolean isEscapable(char c) {
        return c == ',' || c == '\\' || Character.isWhitespace(c);
    }
}
