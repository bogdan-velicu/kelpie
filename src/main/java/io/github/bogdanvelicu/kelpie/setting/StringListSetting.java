package io.github.bogdanvelicu.kelpie.setting;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A list-of-strings setting, saved as one comma-separated line. A comma inside an entry is saved as {@code \,}; a
 * backslash before anything that needs none is taken as it is, so lists written without escapes load too.
 */
public class StringListSetting extends Setting<List<String>> {
    public StringListSetting(String name, String description, List<String> defaultValue) {
        super(name, description, new ArrayList<>(defaultValue));
    }

    public StringListSetting(String name, String description) {
        this(name, description, new ArrayList<>());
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
        return get().stream().map(StringListSetting::escape).collect(Collectors.joining(","));
    }

    @Override
    public void deserialize(String raw) {
        if (raw == null) return;
        List<String> parsed = new ArrayList<>();
        StringBuilder entry = new StringBuilder();
        int keep = 0; // unescaped spaces past this length are trimmed
        for (int i = 0; i <= raw.length(); i++) {
            char c = i < raw.length() ? raw.charAt(i) : ',';
            if (c == '\\' && i + 1 < raw.length() && isEscapable(raw.charAt(i + 1))) {
                entry.append(raw.charAt(++i));
                keep = entry.length();
            } else if (c == ',') {
                entry.setLength(keep);
                if (!entry.isEmpty()) {
                    parsed.add(entry.toString());
                }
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
