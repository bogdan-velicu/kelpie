package io.github.bogdanvelicu.kelpie.setting;

/** A bounded numeric setting (slider), stored as a double. */
public class NumberSetting extends Setting<Double> {
    private final double min;
    private final double max;
    private final double step;

    public NumberSetting(String name, String description, double defaultValue,
                         double min, double max, double step) {
        super(name, description, clamp(defaultValue, min, max));
        this.min = min;
        this.max = max;
        this.step = step;
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    @Override
    public void set(Double value) {
        super.set(clamp(value, min, max));
    }

    public double getDouble() {
        return get();
    }

    public int getInt() {
        return (int) Math.round(get());
    }

    public double getMin() {
        return min;
    }

    public double getMax() {
        return max;
    }

    public double getStep() {
        return step;
    }

    @Override
    public String serialize() {
        return Double.toString(value);
    }

    @Override
    public void deserialize(String raw) {
        try {
            if (raw != null) {
                set(Double.parseDouble(raw.trim()));
            }
        } catch (NumberFormatException ignored) {
            // keep current value on malformed input
        }
    }
}
