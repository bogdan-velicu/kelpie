package io.github.bogdanvelicu.kelpie.setting;

public class BooleanSetting extends Setting<Boolean> {
    public BooleanSetting(String name, String description, boolean defaultValue) {
        super(name, description, defaultValue);
    }

    public boolean isEnabled() {
        return get();
    }

    @Override
    public String serialize() {
        return Boolean.toString(value);
    }

    @Override
    public void deserialize(String raw) {
        if (raw != null) {
            this.value = Boolean.parseBoolean(raw.trim());
        }
    }
}
