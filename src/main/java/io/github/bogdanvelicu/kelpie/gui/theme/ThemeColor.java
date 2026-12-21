package io.github.bogdanvelicu.kelpie.gui.theme;

/**
 * Every colour a theme defines. The {@link #key} is the field name inside the theme JSON's
 * {@code "colors"} object; {@link #label} and {@link #hint} are what the in-game editor shows.
 */
public enum ThemeColor {
    BACKGROUND("background", "Background", "Main window / panel body"),
    PANEL("panel", "Surface", "Cards, settings area, inputs"),
    HEADER("header", "Header", "Panel and window title bars"),
    HEADER_TEXT("headerText", "Header text", "Text on a header"),
    ACCENT("accent", "Accent", "Highlights, selection, focus"),
    MODULE_ENABLED("moduleEnabled", "Enabled module", "Name of an enabled module"),
    MODULE_DISABLED("moduleDisabled", "Disabled module", "Name of a disabled module"),
    TEXT("text", "Text", "Regular text"),
    MUTED_TEXT("mutedText", "Muted text", "Descriptions, hints, values"),
    OUTLINE("outline", "Outline", "Borders and separators"),
    HOVER("hover", "Hover", "Overlay on hovered rows"),
    SLIDER_TRACK("sliderTrack", "Slider track", "Empty part of a slider"),
    SLIDER_FILL("sliderFill", "Slider fill", "Filled part of a slider"),
    TOGGLE_OFF("toggleOff", "Toggle off", "Switch / checkbox when off"),
    SHADOW("shadow", "Shadow", "Drop shadow under panels");

    public final String key;
    public final String label;
    public final String hint;

    ThemeColor(String key, String label, String hint) {
        this.key = key;
        this.label = label;
        this.hint = hint;
    }
}
