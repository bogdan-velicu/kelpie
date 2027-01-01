package io.github.bogdanvelicu.kelpie.gui;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.bogdanvelicu.kelpie.config.ConfigManager;
import io.github.bogdanvelicu.kelpie.config.KeybindManager;
import io.github.bogdanvelicu.kelpie.gui.style.ClickGuiStyle;
import io.github.bogdanvelicu.kelpie.gui.style.StyleRegistry;
import io.github.bogdanvelicu.kelpie.gui.theme.ColorUtil;
import io.github.bogdanvelicu.kelpie.gui.theme.Theme;
import io.github.bogdanvelicu.kelpie.gui.theme.ThemeColor;
import io.github.bogdanvelicu.kelpie.gui.theme.ThemeManager;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.setting.StringListSetting;
import io.github.bogdanvelicu.kelpie.setting.StringSetting;
import io.github.bogdanvelicu.kelpie.util.hud.HudCanvas;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Kelpie <b>ClickGUI</b> host screen. It owns everything that is the same in every look:
 * the themed backdrop (dim + optional blur), the open animation, input routing, the shared search
 * field, keybind capture, the bottom dock (style picker, theme switcher, "Customize") and the
 * {@link ThemeEditor} overlay. The module browser itself is drawn by the selected
 * {@link ClickGuiStyle} (Panels, Sidebar or Spotlight; see {@link StyleRegistry}) using the active
 * {@link Theme} from {@link ThemeManager}. Opened with the "Open Menu" keybind.
 *
 * <p><b>Rendering.</b> Everything is drawn by hand through {@link HudCanvas} (wrapped by {@link Ui}).
 * A {@code Screen} renders through {@code extractRenderState} and {@code extractBackground}, whose
 * signatures differ between the targeted versions: 1-arg on 26.4, 4-arg (mouse + partialTick) on
 * 26.2. Rather than split with Stonecutter, both overloads are defined here <i>without</i>
 * {@code @Override}; the one matching the running version's interface overrides and runs, the other
 * is inert. Neither calls {@code super}: this screen paints its own backdrop and owns no vanilla
 * widgets, so both bodies use only API common to both versions. (This mirrors {@code HudManager}.)
 *
 * <p><b>Input</b> ({@code mouseClicked/Released/Dragged/Scrolled}, {@code keyPressed},
 * {@code charTyped}) has identical signatures on both versions, so those are real overrides. Clicks
 * are matched against the regions the style registered while drawing the previous frame
 * ({@link Ui.Hit}), topmost first, so what is clicked is always exactly what was drawn.
 */
public class ClickGuiScreen extends Screen {

    private static final TextField SEARCH = new TextField(48);
    private static final Map<String, TextField> LIST_INPUTS = new HashMap<>();
    private static final Map<StringSetting, TextField> TEXT_INPUTS = new HashMap<>();

    private final Ui ui = new Ui(this);
    private final ThemeEditor editor = new ThemeEditor();
    private List<Ui.Hit> lastHits = new ArrayList<>();

    private Ui.Drag drag;
    private TextField focused;
    private Module binding;
    /** A modifier pressed while capturing a bind; bound alone if released before any other key. */
    private InputConstants.Key bindingModifier;
    /** The key that ended a key capture also arrives as a typed character; drop that one. */
    private boolean swallowNextChar;
    private boolean editorOpen;

    private double mouseX = -1, mouseY = -1;
    private long lastFrameNanos;
    private float openProgress;
    private Object tooltipKey;
    private long tooltipSince;

    public ClickGuiScreen() {
        super(Component.literal("Kelpie"));
    }

    // ── Shared state accessors used by styles and widgets ──

    /** The shared search field (its text survives reopening within a session). */
    public TextField searchField() {
        return SEARCH;
    }

    public String query() {
        return SEARCH.text().trim();
    }

    public boolean isFocused(TextField f) {
        return focused == f;
    }

    public void focus(TextField f) {
        focused = f;
        binding = null;
    }

    public void beginDrag(Ui.Drag d) {
        drag = d;
    }

    boolean dragActive() {
        return drag != null;
    }

    /** The "add entry" input of a string-list setting (Enter appends the typed value). */
    TextField listInput(String key, StringListSetting setting) {
        return LIST_INPUTS.computeIfAbsent(key, k -> {
            TextField f = new TextField(64);
            f.onSubmit(s -> {
                setting.add(s);
                f.setSilently("");
            });
            return f;
        });
    }

    /** The field of a text setting; what is typed applies at once. */
    TextField textInput(StringSetting setting) {
        TextField f = TEXT_INPUTS.computeIfAbsent(setting, s -> new TextField(s.getMaxLength()).onChange(s::set));
        if (!f.text().equals(setting.get())) {
            f.setSilently(setting.get());
        }
        return f;
    }

    public boolean isEditorOpen() {
        return editorOpen;
    }

    public void setEditorOpen(boolean open) {
        if (editorOpen && !open) {
            ThemeManager.saveIfDirty();
        }
        editorOpen = open;
        focused = null;
    }

    // ── Keybinds ──

    public boolean isBinding(Module m) {
        return binding == m;
    }

    public void startBinding(Module m) {
        binding = m;
        bindingModifier = null;
        focused = null;
    }

    public void unbind(Module m) {
        applyKey(m, InputConstants.UNKNOWN, 0);
        binding = null;
    }

    private static void applyKey(Module m, InputConstants.Key key, int mods) {
        KeyMapping km = KeybindManager.mappingFor(m);
        if (km == null) {
            return;
        }
        km.setKey(key);
        KeyMapping.resetMapping();
        Minecraft.getInstance().options.save();
        KeybindManager.setModifiers(m, key == InputConstants.UNKNOWN ? 0 : mods);
        ConfigManager.save();
    }

    /** Modifiers held during a key event (its flags, or the keyboard state), excluding the key itself. */
    private static int modifiers(KeyEvent event) {
        int flags = (event.hasControlDown() ? KeybindManager.CTRL : 0) | (event.hasShiftDown() ? KeybindManager.SHIFT : 0)
                | (event.hasAltDown() ? KeybindManager.ALT : 0);
        return (flags | KeybindManager.heldModifiers()) & ~KeybindManager.modifierOf(InputConstants.getKey(event));
    }

    /** Display name of the key (with any modifiers, "Ctrl+K") bound to {@code m}'s toggle, or {@code null} when unbound. */
    public static String boundKeyName(Module m) {
        KeyMapping km = KeybindManager.mappingFor(m);
        if (km == null || km.isUnbound()) {
            return null;
        }
        return KeybindManager.modifierPrefix(KeybindManager.modifiersOf(m)) + km.getTranslatedKeyMessage().getString();
    }

    /** What the bind row shows while capturing: the modifiers held so far ("Ctrl+…"), or {@code null}. */
    public static String bindingPreview() {
        String held = KeybindManager.modifierPrefix(KeybindManager.heldModifiers());
        return held.isEmpty() ? null : held + "…";
    }

    // ── Tooltips ──

    /** Shows {@code text} as a tooltip once the mouse has rested on {@code key} for a moment. */
    public void hoverTooltip(Ui u, Object key, boolean hovered, String text) {
        if (!hovered || text == null || text.isBlank()) {
            return;
        }
        long now = System.nanoTime();
        if (!key.equals(tooltipKey)) {
            tooltipKey = key;
            tooltipSince = now;
        } else if (now - tooltipSince > 550_000_000L) {
            u.tooltip(text);
        }
    }

    // ── Test / debug hooks ──

    /** The region registered under {@code tag} in the last frame ({@code [x, y, w, h]} in GUI pixels), or null. */
    public int[] hitRect(String tag) {
        for (int i = lastHits.size() - 1; i >= 0; i--) {
            Ui.Hit h = lastHits.get(i);
            if (tag.equals(h.tag())) {
                return new int[] {h.x(), h.y(), h.w(), h.h()};
            }
        }
        return null;
    }

    /** Every tag registered in the last frame (debugging aid for tests). */
    public List<String> hitTags() {
        List<String> out = new ArrayList<>();
        for (Ui.Hit h : lastHits) {
            if (h.tag() != null) {
                out.add(h.tag());
            }
        }
        return out;
    }

    // ── Lifecycle ──

    @Override
    protected void init() {
        lastFrameNanos = 0;
    }

    @Override
    public void removed() {
        ThemeManager.saveIfDirty();
        StyleState.saveAll();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ── Rendering (see class javadoc: both overloads intentional, neither calls super) ──

    /** Minecraft 26.4: {@code Screen#extractBackground(GuiGraphicsExtractor)}. */
    public void extractBackground(GuiGraphicsExtractor extractor) {
        backdrop(new HudCanvas(extractor, this.font));
    }

    /** Minecraft 26.2: {@code Screen#extractBackground(GuiGraphicsExtractor, int, int, float)}. */
    public void extractBackground(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        backdrop(new HudCanvas(extractor, this.font));
    }

    /** Minecraft 26.4: {@code Renderable#extractRenderState(GuiGraphicsExtractor)}. */
    public void extractRenderState(GuiGraphicsExtractor extractor) {
        Minecraft mc = Minecraft.getInstance();
        this.mouseX = mc.mouseHandler.getScaledXPos(mc.getWindow());
        this.mouseY = mc.mouseHandler.getScaledYPos(mc.getWindow());
        draw(new HudCanvas(extractor, this.font));
    }

    /** Minecraft 26.2: {@code Renderable#extractRenderState(GuiGraphicsExtractor, int, int, float)}. */
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        this.mouseX = mc.mouseHandler.getScaledXPos(mc.getWindow());
        this.mouseY = mc.mouseHandler.getScaledYPos(mc.getWindow());
        draw(new HudCanvas(extractor, this.font));
    }

    private void backdrop(HudCanvas c) {
        Theme t = ThemeManager.current();
        if (t.backdropBlur && Minecraft.getInstance().options.getMenuBackgroundBlurriness() >= 1) {
            c.blurBehind();
        }
        float p = t.openSpeed <= 0 ? 1f : Math.min(1f, openProgress + 0.25f);
        int dim = ColorUtil.withAlpha(t.backdropColor, Math.round(255 * t.backdropDim * p));
        if (ColorUtil.alpha(dim) > 0) {
            c.rect(0, 0, c.width(), c.height(), dim);
        }
    }

    private void draw(HudCanvas c) {
        Theme t = ThemeManager.current();
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0 ? 0f : Math.min(0.1f, (now - lastFrameNanos) / 1e9f);
        lastFrameNanos = now;
        if (t.openSpeed <= 0) {
            openProgress = 1f;
        } else {
            openProgress = Math.min(1f, openProgress + dt * 6f * t.openSpeed);
        }
        float eased = 1f - (1f - openProgress) * (1f - openProgress);
        ui.begin(c, t, mouseX, mouseY, dt, eased);
        boolean animating = eased < 1f;
        if (animating) {
            c.pushTransform(0f, (1f - eased) * 10f, 1f);
        }
        ClickGuiStyle style = StyleRegistry.current();
        StyleState state = StyleState.of(style.id());
        ui.setLayer(0);
        dropdownAnchor = null;
        style.render(ui, state, query());
        ui.setLayer(1);
        drawDock(style);
        drawDropdown();
        if (editorOpen) {
            ui.setLayer(2);
            ui.rect(0, 0, ui.width(), ui.height() - ClickGuiStyle.DOCK_SPACE, 0x70000000); // focus scrim
            editor.render(ui, this);
        }
        if (animating) {
            c.popTransform();
        }
        drawTooltip();
        lastHits = ui.hits;
    }

    // ── Option dropdown (a mode setting's options, drawn over everything but the editor and tooltips) ──

    /** The mode setting whose options are open, and its row's tag; null when closed. */
    private io.github.bogdanvelicu.kelpie.setting.ModeSetting dropdown;
    private String dropdownTag;
    /** Where the setting's value box is this frame (x, y, w, h), given by {@link Widgets#settings}; null: not drawn. */
    private int[] dropdownAnchor;
    private long dropdownOpenedAt;
    private float dropdownScroll;
    /** Option highlighted by the arrow keys; -1 for none. */
    private int dropdownCursor = -1;
    /** Options shown at once; longer lists scroll. */
    static final int DROPDOWN_ROWS = 8;

    /** Opens {@code s}'s options under its value box, or closes them when they are open. */
    public void toggleDropdown(io.github.bogdanvelicu.kelpie.setting.ModeSetting s, String tag) {
        if (tag.equals(dropdownTag)) {
            closeDropdown();
            return;
        }
        dropdown = s;
        dropdownTag = tag;
        dropdownOpenedAt = System.nanoTime();
        dropdownCursor = s.getIndex();
        // Start with the selected option in view.
        int over = Math.max(0, s.getOptions().length - DROPDOWN_ROWS);
        dropdownScroll = Math.min(over, Math.max(0, s.getIndex() - DROPDOWN_ROWS / 2)) * ui.t.rowHeight;
    }

    public void closeDropdown() {
        dropdown = null;
        dropdownTag = null;
    }

    public boolean dropdownOpen(String tag) {
        return tag.equals(dropdownTag);
    }

    /** The open dropdown's value box as drawn this frame. */
    public void dropdownAnchor(String tag, int x, int y, int w, int h) {
        if (tag.equals(dropdownTag)) {
            dropdownAnchor = new int[] {x, y, w, h};
        }
    }

    private void drawDropdown() {
        if (dropdown == null) {
            return;
        }
        int[] a = dropdownAnchor;
        if (a == null || editorOpen) {
            closeDropdown(); // its row scrolled out, its module folded, or the editor opened
            return;
        }
        Theme t = ui.t;
        String[] opts = dropdown.getOptions();
        int oh = t.rowHeight;
        int rows = Math.min(opts.length, DROPDOWN_ROWS);
        int w = a[2];
        for (String o : opts) {
            w = Math.max(w, ui.textW(o) + 24);
        }
        w = Math.min(w, Math.max(a[2], 220));
        int x = Math.max(2, Math.min(a[0] + a[2] - w, ui.width() - w - 2));
        int fullH = rows * oh + 4;
        float p = Math.min(1f, (System.nanoTime() - dropdownOpenedAt) / 120_000_000f);
        p = 1f - (1f - p) * (1f - p);
        int h = Math.max(1, Math.round(fullH * p));
        boolean up = a[1] + a[3] + 2 + fullH > ui.height() - ClickGuiStyle.DOCK_SPACE && a[1] - 2 - fullH >= 0;
        int y = up ? a[1] - 2 - h : a[1] + a[3] + 2;
        int r = Math.min(t.cornerRadius + 1, 4);
        int accent = ui.col(ThemeColor.ACCENT);

        ui.setLayer(2);
        // Anywhere else closes it (and does nothing else); the list's own hits sit on top of this one.
        ui.hit(0, 0, ui.width(), ui.height(), "dropdown:outside", (b, mx, my) -> {
            closeDropdown();
            return true;
        });
        ui.blocker(x, y, w, h);
        ui.surface(x, y, w, h, r, ui.col(ThemeColor.PANEL));
        ui.roundOutline(x, y, w, h, r, ColorUtil.fade(accent, 0.6f));
        ui.hit(x, y, w, h, "dropdown:list", (b, mx, my) -> true);
        int maxScroll = (opts.length - rows) * oh;
        dropdownScroll = Math.max(0, Math.min(maxScroll, dropdownScroll));
        ui.pushClip(x + 1, y + 2, w - 2, h - 4);
        int oy = y + 2 - Math.round(dropdownScroll);
        for (int i = 0; i < opts.length; i++, oy += oh) {
            if (oy + oh < y || oy > y + h) {
                continue;
            }
            final int idx = i;
            boolean selected = i == dropdown.getIndex();
            boolean hover = ui.hovered(x + 2, oy, w - 4, oh);
            if (hover) {
                dropdownCursor = i;
            }
            float hp = ui.hoverAnim(List.of("ddopt", dropdownTag, i), hover || i == dropdownCursor);
            if (hp > 0.01f) {
                ui.round(x + 2, oy, w - 4, oh, Math.max(1, r - 1), ColorUtil.fade(ui.col(ThemeColor.HOVER), hp));
            }
            if (selected) {
                ui.round(x + 3, oy + 3, 2, oh - 6, 1, accent);
            }
            int tc = selected ? accent : ColorUtil.lerp(ui.col(ThemeColor.MUTED_TEXT), ui.col(ThemeColor.TEXT), hp);
            ui.textV(ui.fit(opts[i], w - 22), x + 9, oy, oh, tc);
            if (selected) {
                ui.textRight("✔", x + w - 6, oy, oh, accent);
            }
            ui.hit(x + 2, oy, w - 4, oh, "dropdown:" + i, (b, mx, my) -> {
                dropdown.set(idx);
                closeDropdown();
                return true;
            });
        }
        ui.popClip();
        if (maxScroll > 0) {
            // A thin bar shows where in the list the view is.
            int barH = Math.max(6, (h - 4) * rows / opts.length);
            int barY = y + 2 + Math.round((h - 4 - barH) * (dropdownScroll / maxScroll));
            ui.round(x + w - 3, barY, 2, barH, 1, ColorUtil.fade(ui.col(ThemeColor.MUTED_TEXT), 0.6f));
            ui.scrollHit(x, y, w, h, "dropdown:scroll", amount -> {
                dropdownScroll = Math.max(0, Math.min(maxScroll, dropdownScroll - (float) amount * oh));
                return true;
            });
        }
    }

    /** Arrow keys move through the open options, Enter picks, Esc closes. True when the key was used. */
    private boolean dropdownKey(KeyEvent event) {
        if (dropdown == null) {
            return false;
        }
        int n = dropdown.getOptions().length;
        if (event.isEscape()) {
            closeDropdown();
        } else if (event.isUp() || event.isDown()) {
            dropdownCursor = Math.floorMod((dropdownCursor < 0 ? dropdown.getIndex() : dropdownCursor)
                    + (event.isDown() ? 1 : -1), n);
            int oh = ui.t.rowHeight;
            float top = dropdownCursor * oh;
            if (top < dropdownScroll) {
                dropdownScroll = top;
            } else if (top + oh > dropdownScroll + DROPDOWN_ROWS * oh) {
                dropdownScroll = top + oh - DROPDOWN_ROWS * oh;
            }
        } else if (event.isConfirmation()) {
            if (dropdownCursor >= 0 && dropdownCursor < n) {
                dropdown.set(dropdownCursor);
            }
            closeDropdown();
        } else {
            return false;
        }
        return true;
    }

    private void drawDock(ClickGuiStyle current) {
        Theme t = ui.t;
        int h = 16;
        int gap = 3;
        List<ClickGuiStyle> styles = StyleRegistry.all();
        int[] widths = new int[styles.size()];
        int total = 0;
        for (int i = 0; i < styles.size(); i++) {
            widths[i] = ui.textW(styles.get(i).displayName()) + 12;
            total += widths[i];
        }
        String themeLabel = "    " + t.name; // room for the accent swatch drawn below
        int themeW = Math.min(140, ui.textW(themeLabel) + 14);
        String editLabel = editorOpen ? "Close editor" : "Customize";
        int editW = ui.textW(editLabel) + 14;
        int w = total + themeW + editW + 4 * gap + 8;
        int x = (ui.width() - w) / 2;
        int y = ui.height() - h - 6;
        ui.blocker(x - 2, y - 2, w + 4, h + 4);
        ui.surface(x - 2, y - 2, w + 4, h + 4, Math.min(t.panelRadius + 2, 8), ui.col(ThemeColor.BACKGROUND));
        ui.hit(x - 2, y - 2, w + 4, h + 4, "dock", (b, mx, my) -> true);
        int cx = x + gap;
        for (int i = 0; i < styles.size(); i++) {
            ClickGuiStyle s = styles.get(i);
            boolean active = s == current;
            Widgets.button(ui, cx, y, widths[i], h, s.displayName(), "dock:style:" + s.id(), active, () -> {
                StyleRegistry.select(s.id());
            });
            cx += widths[i] + (i == styles.size() - 1 ? gap * 3 : 1);
        }
        Widgets.button(ui, cx, y, themeW, h, themeLabel, "dock:theme", false, () -> ThemeManager.cycle(1));
        int sw = 8;
        int swX = cx + (themeW - ui.textW(ui.fit(themeLabel, themeW - 4))) / 2;
        ui.round(swX, y + (h - sw) / 2, sw, sw, Math.min(4, t.cornerRadius + 2), ui.col(ThemeColor.ACCENT));
        ui.roundOutline(swX, y + (h - sw) / 2, sw, sw, Math.min(4, t.cornerRadius + 2), ui.col(ThemeColor.HEADER));
        // Right-click on the theme button goes backwards (left clicks fall through to the button).
        int themeX = cx;
        ui.hit(themeX, y, themeW, h, "dock:theme:prev", (b, mx, my) -> {
            if (b == 1) {
                ThemeManager.cycle(-1);
                return true;
            }
            return false;
        });
        ui.host.hoverTooltip(ui, "dock:theme", ui.hovered(themeX, y, themeW, h), "Click: next theme · Right-click: previous");
        cx += themeW + gap;
        Widgets.button(ui, cx, y, editW, h, editLabel, "dock:customize", editorOpen, () -> setEditorOpen(!editorOpen));
    }

    private void drawTooltip() {
        if (ui.tooltip == null) {
            return;
        }
        ui.setLayer(3);
        List<String> lines = ui.wrap(ui.tooltip, 170);
        int lh = ui.textH() + 2;
        int w = 0;
        for (String l : lines) {
            w = Math.max(w, ui.textW(l));
        }
        w += 10;
        int h = lines.size() * lh + 6;
        int x = (int) mouseX + 10, y = (int) mouseY + 10;
        if (x + w > ui.width() - 2) {
            x = (int) mouseX - w - 6;
        }
        if (y + h > ui.height() - 2) {
            y = (int) mouseY - h - 6;
        }
        ui.surface(x, y, w, h, Math.min(ui.t.cornerRadius + 1, 4), ui.col(ThemeColor.PANEL));
        ui.roundOutline(x, y, w, h, Math.min(ui.t.cornerRadius + 1, 4), ui.col(ThemeColor.OUTLINE));
        for (int i = 0; i < lines.size(); i++) {
            ui.text(lines.get(i), x + 5, y + 4 + i * lh, ui.col(ThemeColor.TEXT));
        }
    }

    // ── Input (real overrides: same signatures on 26.2 and 26.4) ──

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        mouseX = event.x();
        mouseY = event.y();
        int btn = button(event.button());
        if (binding != null) {
            binding = null; // clicking anywhere cancels key capture
        }
        focused = null; // a click on a field re-focuses it below
        for (int i = lastHits.size() - 1; i >= 0; i--) {
            Ui.Hit h = lastHits.get(i);
            if (h.click() != null && h.contains(mouseX, mouseY) && h.click().click(btn, mouseX, mouseY)) {
                return true;
            }
        }
        return true; // never click through to the world
    }

    /** 0 left, 1 right, 2 middle, as the menu counts them: the game's own numbers are others on 26.4 (SDL) than on 26.2 (GLFW). */
    private static int button(int games) {
        return switch (games) {
            case com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT -> 0;
            case com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT -> 1;
            case com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_MIDDLE -> 2;
            default -> 3;
        };
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        mouseX = event.x();
        mouseY = event.y();
        if (drag != null) {
            drag.drag(mouseX, mouseY);
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        // Every click ends here: persist layout / collapse / selection changes right away.
        StyleState.saveAll();
        if (drag != null) {
            drag.release();
            drag = null;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        for (int i = lastHits.size() - 1; i >= 0; i--) {
            Ui.Hit h = lastHits.get(i);
            if (h.scroll() != null && h.contains(x, y) && h.scroll().scroll(scrollY)) {
                return true;
            }
        }
        return true;
    }

    @Override
    public void mouseMoved(double x, double y) {
        mouseX = x;
        mouseY = y;
        super.mouseMoved(x, y);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        swallowNextChar = false;
        if (binding != null) {
            InputConstants.Key key = InputConstants.getKey(event);
            swallowNextChar = true;
            if (KeybindManager.modifierOf(key) != 0) {
                // Ctrl/Shift/Alt start a combo: wait for the main key (or bind the modifier alone on release).
                bindingModifier = key;
                return true;
            }
            Module m = binding;
            binding = null;
            int k = event.key();
            int mods = modifiers(event);
            if (event.isEscape() || mods == 0 && (k == InputConstants.KEY_BACKSPACE || k == InputConstants.KEY_DELETE)) {
                applyKey(m, InputConstants.UNKNOWN, 0);
            } else {
                applyKey(m, key, mods);
            }
            return true;
        }
        if (dropdownKey(event)) {
            return true;
        }
        if (focused != null) {
            int k = event.key();
            if (focused == SEARCH && !editorOpen && (event.isUp() || event.isDown() || event.isConfirmation())) {
                // The search box forwards list navigation (Spotlight: arrows + Enter) to the style.
                ClickGuiStyle style = StyleRegistry.current();
                style.keyPressed(event, StyleState.of(style.id()), query());
                return true;
            }
            if (event.isEscape()) {
                if (focused == SEARCH) {
                    SEARCH.set(""); // Esc clears the search; the next Esc closes the GUI
                }
                focused = null;
            } else if (k == InputConstants.KEY_BACKSPACE) {
                focused.backspace(event.hasControlDown());
            } else if (event.isConfirmation()) {
                focused.submit();
            } else if (event.isPaste()) {
                focused.type(Minecraft.getInstance().keyboardHandler.getClipboard());
            } else if (event.isSelectAll()) {
                focused.set("");
            }
            return true;
        }
        if (editorOpen) {
            if (event.isEscape()) {
                setEditorOpen(false);
            }
            return true;
        }
        if (KeybindManager.isMenuKey(event)) {
            onClose(); // the menu key toggles: a second press closes (typing in a field is handled above)
            return true;
        }
        ClickGuiStyle style = StyleRegistry.current();
        if (style.keyPressed(event, StyleState.of(style.id()), query())) {
            return true;
        }
        if (event.isEscape() && !SEARCH.text().isEmpty()) {
            SEARCH.set("");
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        InputConstants.Key key = InputConstants.getKey(event);
        if (binding != null && key.equals(bindingModifier)) {
            // A modifier pressed and released with nothing after it is the bind itself (e.g. Right Alt).
            Module m = binding;
            binding = null;
            bindingModifier = null;
            applyKey(m, key, modifiers(event));
            return true;
        }
        return super.keyReleased(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (binding != null || swallowNextChar) {
            swallowNextChar = false;
            return true;
        }
        if (!event.isAllowedChatCharacter()) {
            return false;
        }
        if (focused == null && !editorOpen) {
            focused = SEARCH; // type anywhere to search
        }
        if (focused != null) {
            focused.type(event.codepointAsString());
            return true;
        }
        return false;
    }
}
