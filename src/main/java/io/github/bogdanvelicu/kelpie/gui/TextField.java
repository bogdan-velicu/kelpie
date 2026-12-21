package io.github.bogdanvelicu.kelpie.gui;

import java.util.function.Consumer;
import java.util.function.IntPredicate;

/**
 * A minimal single-line text input model (append / backspace / paste / submit). The screen routes
 * typed characters and editing keys to whichever field is focused; {@link Widgets#textField} draws it.
 */
public final class TextField {
    private String text = "";
    private final int maxLength;
    private IntPredicate filter = cp -> true;
    private Consumer<String> onChange = s -> { };
    private Consumer<String> onSubmit = s -> { };

    public TextField(int maxLength) {
        this.maxLength = maxLength;
    }

    public TextField filter(IntPredicate f) {
        this.filter = f;
        return this;
    }

    public TextField onChange(Consumer<String> c) {
        this.onChange = c;
        return this;
    }

    public TextField onSubmit(Consumer<String> c) {
        this.onSubmit = c;
        return this;
    }

    public String text() {
        return text;
    }

    /** Replaces the text without firing listeners (for syncing from the model). */
    public void setSilently(String s) {
        this.text = s == null ? "" : s;
    }

    public void set(String s) {
        setSilently(s);
        onChange.accept(text);
    }

    public void type(String s) {
        StringBuilder sb = new StringBuilder(text);
        for (int cp : s.codePoints().toArray()) {
            if (cp >= 32 && cp != 127 && filter.test(cp)) {
                if (sb.length() + Character.charCount(cp) > maxLength) {
                    break; // whole characters only: half of an emoji is no text
                }
                sb.appendCodePoint(cp);
            }
        }
        if (!sb.toString().equals(text)) {
            text = sb.toString();
            onChange.accept(text);
        }
    }

    public void backspace(boolean word) {
        if (text.isEmpty()) {
            return;
        }
        if (word) {
            String trimmed = text.stripTrailing();
            int cut = trimmed.lastIndexOf(' ');
            text = cut < 0 ? "" : trimmed.substring(0, cut + 1);
        } else {
            text = text.substring(0, text.offsetByCodePoints(text.length(), -1));
        }
        onChange.accept(text);
    }

    public void submit() {
        onSubmit.accept(text);
    }
}
