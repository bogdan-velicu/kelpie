package io.github.bogdanvelicu.kelpie.gui.style;

import io.github.bogdanvelicu.kelpie.gui.StyleState;
import io.github.bogdanvelicu.kelpie.gui.Ui;
import net.minecraft.client.input.KeyEvent;

/**
 * A ClickGUI layout. The host screen ({@link io.github.bogdanvelicu.kelpie.gui.ClickGuiScreen}) owns input,
 * the backdrop, the open animation, the style/theme dock and the theme editor; a style only lays
 * out and draws the module browser for one frame.
 *
 * <p>Styles are immediate-mode: {@link #render} draws everything through {@link Ui} (which already
 * carries the active theme) and registers click/scroll regions while drawing. Anything that must
 * survive closing the GUI or restarting the game goes into the supplied {@link StyleState}, which
 * is per style and persisted automatically. Register a new style in {@link StyleRegistry}.
 */
public interface ClickGuiStyle {
    /** Stable id, used in the config ({@code gui::style}) and for the style's saved state. */
    String id();

    /** Name shown in the dock and the theme editor. */
    String displayName();

    /** One-line description for the style picker. */
    String description();

    /**
     * Draws the style for this frame. {@code query} is the shared search text (may be empty);
     * draw {@link Ui#host()}'s search field somewhere with
     * {@code Widgets.textField(ui, ui.host().searchField(), …, "search")} so typing has a visible home.
     */
    void render(Ui ui, StyleState state, String query);

    /** Optional keyboard handling (arrow keys, Enter …) when no text field is focused. */
    default boolean keyPressed(KeyEvent event, StyleState state, String query) {
        return false;
    }

    /** Height reserved at the bottom of the screen for the dock; styles should keep clear of it. */
    int DOCK_SPACE = 24;
}
