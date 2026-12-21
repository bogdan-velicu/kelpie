package io.github.bogdanvelicu.kelpie.setting;

/** One line of text of at most {@link #getMaxLength()} characters (an emoji counts as two). */
public class StringSetting extends Setting<String> {
    private final int maxLength;

    public StringSetting(String name, String description, String defaultValue, int maxLength) {
        super(name, description, defaultValue);
        this.maxLength = maxLength;
    }

    public int getMaxLength() {
        return maxLength;
    }

    @Override
    public void set(String value) {
        String v = value == null ? "" : value;
        if (v.length() > maxLength) {
            boolean insidePair = maxLength > 0 && Character.isSurrogatePair(v.charAt(maxLength - 1), v.charAt(maxLength));
            v = v.substring(0, insidePair ? maxLength - 1 : maxLength);
        }
        super.set(v);
    }

    @Override
    public String serialize() {
        return get();
    }

    @Override
    public void deserialize(String raw) {
        if (raw != null) {
            set(raw);
        }
    }
}
