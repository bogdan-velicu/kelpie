package io.github.bogdanvelicu.kelpie.setting;

/**
 * Base class for a module setting. Pure-Java (no Minecraft dependency) so the
 * configuration model is testable and portable.
 *
 * @param <T> the value type
 */
public abstract class Setting<T> {
    private final String name;
    private final String description;
    protected T value;

    protected Setting(String name, String description, T defaultValue) {
        this.name = name;
        this.description = description;
        this.value = defaultValue;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    private java.util.function.BooleanSupplier visibility = () -> true;

    /**
     * Shows this setting in the GUI only while {@code condition} holds (e.g. only for one mode).
     * Hidden settings keep their value and are still saved. Returns {@code this} for chaining.
     */
    @SuppressWarnings("unchecked")
    public <S extends Setting<T>> S visibleWhen(java.util.function.BooleanSupplier condition) {
        this.visibility = condition == null ? () -> true : condition;
        return (S) this;
    }

    /** Whether the GUI should currently show this setting. */
    public boolean isVisible() {
        return visibility.getAsBoolean();
    }

    public T get() {
        return value;
    }

    public void set(T value) {
        this.value = value;
        fireChanged();
    }

    /**
     * Invoked after any value change so the config can persist it. Set once at startup by
     * {@link io.github.bogdanvelicu.kelpie.config.ConfigManager}; null (no-op) before that and during loading.
     */
    public static Runnable onChanged;

    /** Notifies the change listener, if one is installed. */
    protected void fireChanged() {
        Runnable r = onChanged;
        if (r != null) {
            r.run();
        }
    }

    /** Serialize the current value to a string for config persistence. */
    public abstract String serialize();

    /** Restore the value from a serialized string. Ignores malformed input. */
    public abstract void deserialize(String raw);
}
