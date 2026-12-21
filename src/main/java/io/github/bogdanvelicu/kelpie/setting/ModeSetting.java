package io.github.bogdanvelicu.kelpie.setting;

/** A multiple-choice setting stored as an int index into a fixed option list. */
public class ModeSetting extends Setting<Integer> {
    private final String[] options;

    public ModeSetting(String name, String description, String[] options, int defaultIndex) {
        super(name, description, clamp(defaultIndex, options.length));
        this.options = options.clone();
    }

    private static int clamp(int i, int len) {
        if (len == 0) return 0;
        return Math.max(0, Math.min(len - 1, i));
    }

    @Override
    public void set(Integer value) {
        super.set(clamp(value == null ? 0 : value, options.length));
    }

    public int getIndex() {
        return get();
    }

    public String getSelected() {
        return options[get()];
    }

    public String[] getOptions() {
        return options.clone();
    }

    /** True when the selected option equals {@code label} (case-insensitive). */
    public boolean is(String label) {
        return getSelected().equalsIgnoreCase(label);
    }

    @Override
    public String serialize() {
        return Integer.toString(get());
    }

    @Override
    public void deserialize(String raw) {
        try {
            if (raw != null) {
                set(Integer.parseInt(raw.trim()));
            }
        } catch (NumberFormatException ignored) {
            // keep current value
        }
    }
}
