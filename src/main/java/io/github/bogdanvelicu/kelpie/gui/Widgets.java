package io.github.bogdanvelicu.kelpie.gui;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.gui.theme.ColorUtil;
import io.github.bogdanvelicu.kelpie.gui.theme.Theme;
import io.github.bogdanvelicu.kelpie.gui.theme.ThemeColor;
import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.ModeSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.setting.Setting;
import io.github.bogdanvelicu.kelpie.setting.StringListSetting;
import io.github.bogdanvelicu.kelpie.setting.StringSetting;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Themed controls shared by every {@link io.github.bogdanvelicu.kelpie.gui.style.ClickGuiStyle}: module rows,
 * the full settings editor of a module (boolean, number slider, mode, string list, keybind),
 * toggles, sliders, buttons and text fields. A new style gets every setting type for free by
 * calling {@link #settings}.
 */
public final class Widgets {
    private Widgets() {
    }

    // ── Search ──

    /** The modules of {@code cat} that match {@code query}, in registration order. */
    public static List<Module> modules(Category cat, String query) {
        List<Module> out = new ArrayList<>();
        for (Module m : ModuleManager.getModules()) {
            if (m.getCategory() == cat && matches(m, query)) {
                out.add(m);
            }
        }
        return out;
    }

    /** True when {@code m} matches the search query (name, description, category or a setting name). */
    public static boolean matches(Module m, String query) {
        if (query == null || query.isBlank()) {
            return true;
        }
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (m.getName().toLowerCase(Locale.ROOT).contains(q)
                || m.getCategory().getDisplayName().toLowerCase(Locale.ROOT).contains(q)
                || (m.getDescription() != null && m.getDescription().toLowerCase(Locale.ROOT).contains(q))) {
            return true;
        }
        for (Setting<?> s : m.displaySettings()) {
            if (s.getName().toLowerCase(Locale.ROOT).contains(q)) {
                return true;
            }
        }
        return false;
    }

    /** Sort key that puts name-prefix matches first, then name-contains, then other matches. */
    public static int relevance(Module m, String query) {
        if (query == null || query.isBlank()) {
            return 0;
        }
        String n = m.getName().toLowerCase(Locale.ROOT), q = query.trim().toLowerCase(Locale.ROOT);
        return n.startsWith(q) ? 0 : n.contains(q) ? 1 : 2;
    }

    /** Draws {@code s} with the part matching {@code query} emphasised (accent colour + underline). */
    public static void highlighted(Ui ui, String s, String query, int x, int y, int h, int base, int highlight) {
        int idx = query == null || query.isBlank() ? -1 : s.toLowerCase(Locale.ROOT).indexOf(query.trim().toLowerCase(Locale.ROOT));
        if (idx < 0) {
            ui.textV(s, x, y, h, base);
            return;
        }
        int len = query.trim().length();
        String a = s.substring(0, idx), b = s.substring(idx, idx + len), c = s.substring(idx + len);
        int ax = x, bx = ax + ui.textW(a), cx = bx + ui.textW(b);
        ui.textV(a, ax, y, h, base);
        ui.textV(b, bx, y, h, highlight);
        ui.textV(c, cx, y, h, base);
        int ty = y + (h - ui.textH() + 1) / 2 + ui.textH();
        ui.rect(bx, ty, ui.textW(b), 1, highlight);
    }

    // ── Module row ──

    /**
     * How a module row is drawn. {@code depth} 1 indents a grouped child; {@code group} is the parent row's child count
     * (0: not a parent), drawn as a fold arrow before the name that runs {@code onGroup} when clicked.
     */
    public record RowOptions(boolean selected, boolean showArrow, boolean expanded, boolean showToggle,
                             boolean showCategory, boolean showBind, int depth, int group, boolean groupOpen,
                             Runnable onGroup) {
        public RowOptions(boolean selected, boolean showArrow, boolean expanded, boolean showToggle,
                          boolean showCategory, boolean showBind) {
            this(selected, showArrow, expanded, showToggle, showCategory, showBind, 0, 0, false, null);
        }

        /** These options for {@code row} of a grouped list ({@link #rows}), its fold toggled in {@code st}. */
        public RowOptions in(Row row, StyleState st) {
            String key = groupKey(row.module());
            return new RowOptions(selected, showArrow, expanded, showToggle, showCategory, showBind, row.depth(),
                    row.children(), row.open(), () -> st.toggleExpanded(key));
        }
    }

    /** One row of a module list: a module, indented one level when it sits under its group's parent. */
    public record Row(Module module, int depth, int children, boolean open) {
    }

    private static String groupKey(Module m) {
        return "g:" + m.getName();
    }

    /**
     * {@code mods} as rows, families folded ({@link io.github.bogdanvelicu.kelpie.module.ModuleGroups}): a parent row followed, when
     * it is open, by its children from {@code mods}; children are not listed on their own. {@code flat} (searching)
     * lists every module as it is, so a match is never hidden in a closed group.
     */
    public static List<Row> rows(List<Module> mods, StyleState st, boolean flat) {
        List<Row> out = new ArrayList<>();
        if (flat) {
            for (Module m : mods) {
                out.add(new Row(m, 0, 0, false));
            }
            return out;
        }
        java.util.Set<Module> in = new java.util.HashSet<>(mods);
        for (Module m : mods) {
            Module parent = m.groupParent();
            if (parent != null && in.contains(parent)) {
                continue; // listed under its parent
            }
            List<Module> kids = new ArrayList<>();
            for (Module c : mods) {
                if (c.groupParent() == m) {
                    kids.add(c);
                }
            }
            boolean open = !kids.isEmpty() && st.expanded.contains(groupKey(m));
            out.add(new Row(m, 0, kids.size(), open));
            if (open) {
                for (Module c : kids) {
                    out.add(new Row(c, 1, 0, false));
                }
            }
        }
        return out;
    }

    /**
     * Draws one module row: enabled look (per theme), hover, search highlight, optional category
     * label, bound key, expand arrow and toggle. Registers {@code click} under {@code tag}.
     */
    public static void moduleRow(Ui ui, Module m, int x, int y, int w, int h, String query, RowOptions o,
                                 String tag, Ui.Click click) {
        Theme t = ui.t;
        if (o.depth() > 0) {
            int indent = 10 * o.depth();
            ui.rect(x + indent / 2, y + 2, 1, h - 4, ui.col(ThemeColor.OUTLINE)); // the group's guide line
            x += indent;
            w -= indent;
        }
        boolean hover = ui.hovered(x, y, w, h);
        float hp = ui.hoverAnim(List.of("row", tag), hover);
        float ep = ui.anim(List.of("on", m), m.isEnabled() ? 1f : 0f, t.hoverSpeed);
        int accent = ui.col(ThemeColor.ACCENT);
        int textCol = ColorUtil.lerp(ui.col(ThemeColor.MODULE_DISABLED), ui.col(ThemeColor.MODULE_ENABLED), ep);
        int r = Math.min(t.cornerRadius, h / 2);
        boolean filled = false;
        switch (t.enabledStyle) {
            case FILL -> {
                if (ep > 0.01f) {
                    ui.round(x + 1, y + 1, w - 2, h - 2, r, ColorUtil.fade(accent, 0.85f * ep));
                    textCol = ColorUtil.lerp(ui.col(ThemeColor.MODULE_DISABLED), ui.onColor(accent), ep);
                    filled = ep > 0.5f;
                }
            }
            case BAR -> {
                if (ep > 0.01f) {
                    ui.round(x + 1, y + 3, 2, h - 6, 1, ColorUtil.fade(accent, ep));
                }
            }
            case TEXT -> {
            }
        }
        if (hp > 0.01f) {
            ui.round(x + 1, y + 1, w - 2, h - 2, r, ColorUtil.fade(ui.col(ThemeColor.HOVER), hp));
        }
        if (o.selected()) {
            ui.roundOutline(x + 1, y + 1, w - 2, h - 2, r, accent);
        }
        int pad = t.padding + (t.enabledStyle == Theme.EnabledStyle.BAR ? 2 : 0);
        int right = x + w - t.padding;
        int muted = filled ? ColorUtil.fade(ui.onColor(accent), 0.75f) : ui.col(ThemeColor.MUTED_TEXT);
        if (o.showToggle()) {
            right -= toggleWidth(t);
            toggle(ui, right, y, h, m.isEnabled(), List.of("rowtoggle", tag));
            right -= 4;
        }
        if (o.showArrow()) {
            String arrow = o.expanded() ? "▾" : "▸";
            ui.textRight(arrow, right, y, h, muted);
            right -= ui.textW(arrow) + 3;
        }
        if (o.showBind()) {
            String key = ClickGuiScreen.boundKeyName(m);
            if (key != null) {
                String label = "[" + key + "]";
                ui.textRight(label, right, y, h, muted);
                right -= ui.textW(label) + 3;
            }
        }
        if (o.showCategory()) {
            String cat = m.getCategory().getDisplayName();
            if (ui.textW(cat) < (right - x) / 3) {
                ui.textRight(cat, right, y, h, muted);
                right -= ui.textW(cat) + 4;
            }
        }
        int nameX = x + pad;
        int foldW = 0;
        if (o.group() > 0) {
            String count = String.valueOf(o.group());
            ui.textRight(count, right, y, h, muted);
            right -= ui.textW(count) + 4;
            String fold = o.groupOpen() ? "▾" : "▸";
            foldW = ui.textW(fold) + 4;
            ui.textV(fold, nameX, y, h, ui.hovered(x, y, pad + foldW, h) ? accent : muted);
            nameX += foldW;
        }
        String name = ui.fit(m.getName(), right - nameX - 2);
        highlighted(ui, name, query, nameX, y, h, textCol, filled ? textCol : accent);
        ui.hit(x, y, w, h, tag, click);
        if (o.group() > 0 && o.onGroup() != null) {
            // On top of the row: a left click on the arrow opens or closes the group instead of toggling the module.
            ui.hit(x, y, pad + foldW, h, tag + ":group", (b, mx, my) -> {
                if (b != 0) {
                    return false;
                }
                o.onGroup().run();
                return true;
            });
        }
        ui.host.hoverTooltip(ui, List.of("desc", tag), hover, m.getDescription());
    }

    // ── Scrolling ──

    /**
     * Starts a vertically scrolling viewport: clips to the rectangle, registers the wheel handler
     * and returns the current (smoothed) scroll offset in pixels. Draw the content at
     * {@code y - offset}, then call {@link #endScroll} with the content height. The target offset
     * is stored in {@code st.scroll} under {@code id}, so it persists.
     */
    public static int beginScroll(Ui ui, StyleState st, String id, int x, int y, int w, int h) {
        String key = st.styleId + "/" + id;
        ui.scrollHit(x, y, w, h, "scroll:" + id, amount -> {
            int max = ui.scrollMax.getOrDefault(key, 0);
            if (max <= 0) {
                return false;
            }
            float target = st.scroll(id) - (float) amount * ui.t.rowHeight * 2;
            st.scroll.put(id, Math.max(0f, Math.min(max, target)));
            return true;
        });
        ui.pushClip(x, y, w, h);
        float target = st.scroll(id);
        return Math.round(ui.anim(List.of("scroll", key), target, 1.2f));
    }

    /** Ends a {@link #beginScroll} viewport: clamps the offset and draws a thin scrollbar if needed. */
    public static void endScroll(Ui ui, StyleState st, String id, int x, int y, int w, int h, int contentH) {
        ui.popClip();
        String key = st.styleId + "/" + id;
        int max = Math.max(0, contentH - h);
        ui.scrollMax.put(key, max);
        float target = st.scroll(id);
        if (target > max) {
            st.scroll.put(id, (float) max);
        }
        if (max > 0) {
            float shown = Math.max(0f, Math.min(max, st.scroll(id)));
            int barH = Math.max(12, h * h / Math.max(1, contentH));
            int barY = y + Math.round((h - barH) * (shown / max));
            ui.round(x + w - 3, y + 1, 2, h - 2, 1, ColorUtil.fade(ui.col(ThemeColor.SLIDER_TRACK), 0.6f));
            ui.round(x + w - 3, barY, 2, barH, 1, ColorUtil.fade(ui.col(ThemeColor.MUTED_TEXT), 0.8f));
        }
    }

    // ── Headers ──

    /**
     * Draws a title bar in the theme's {@link Theme.HeaderStyle} and returns the colour to use
     * for any extra text/icons on it. {@code r} is the radius of the surface it sits on.
     */
    public static int header(Ui ui, int x, int y, int w, int h, int r, String title, boolean roundBottom) {
        Theme t = ui.t;
        int hc = ui.col(ThemeColor.HEADER);
        int textCol;
        switch (t.headerStyle) {
            case FILLED -> {
                ui.round(x, y, w, h, r, hc, true, roundBottom);
                textCol = ui.col(ThemeColor.HEADER_TEXT);
            }
            case GRADIENT -> {
                ui.round(x, y, w, Math.min(h, r + 1), r, hc, true, false);
                int top = Math.min(h, r + 1);
                ui.gradient(x, y + top, w, h - top, hc, ColorUtil.lerp(hc, ui.col(ThemeColor.BACKGROUND), 0.55f));
                if (roundBottom) {
                    ui.round(x, y + h - r, w, r, r, ColorUtil.lerp(hc, ui.col(ThemeColor.BACKGROUND), 0.55f), false, true);
                }
                textCol = ui.col(ThemeColor.HEADER_TEXT);
            }
            case UNDERLINE -> {
                ui.rect(x + t.padding, y + h - 2, w - 2 * t.padding, 2, ui.col(ThemeColor.ACCENT));
                textCol = ui.col(ThemeColor.TEXT);
            }
            default -> textCol = ui.col(ThemeColor.ACCENT);
        }
        ui.textV(ui.fit(title, w - 2 * t.padding - 24), x + t.padding + 1, y, h, textCol);
        return textCol;
    }

    // ── Toggles, sliders, buttons, fields ──

    public static int toggleWidth(Theme t) {
        return switch (t.toggleStyle) {
            case SWITCH -> 16;
            case CHECKBOX -> 8;
            case PILL -> 14;
        };
    }

    /** Draws a toggle right of {@code x}, vertically centred in a row of height {@code h}; returns its width. */
    public static int toggle(Ui ui, int x, int y, int h, boolean on, Object key) {
        Theme t = ui.t;
        float p = ui.anim(List.of("toggle", key), on ? 1f : 0f, t.hoverSpeed);
        int onCol = t.toggleOn(), off = ui.col(ThemeColor.TOGGLE_OFF);
        int w = toggleWidth(t);
        int th = 8;
        int ty = y + (h - th) / 2;
        switch (t.toggleStyle) {
            case SWITCH -> {
                ui.round(x, ty, w, th, t.cornerRadius == 0 ? 0 : 4, ColorUtil.lerp(off, onCol, p));
                int kx = x + 1 + Math.round(p * (w - 8));
                ui.round(kx, ty + 1, 6, 6, t.cornerRadius == 0 ? 0 : 3, 0xFFF4F4F5);
            }
            case CHECKBOX -> {
                int r = Math.min(t.cornerRadius, 2);
                ui.round(x, ty, w, th, r, off);
                if (p > 0.01f) {
                    ui.round(x, ty, w, th, r, ColorUtil.fade(onCol, p));
                    ui.rect(x + 2, ty + 2, 4, 4, ColorUtil.fade(ui.onColor(onCol), p));
                }
            }
            case PILL -> {
                int r = t.cornerRadius == 0 ? 0 : 4;
                ui.roundOutline(x, ty, w, th, r, ColorUtil.lerp(off, onCol, p));
                if (p > 0.01f) {
                    ui.round(x + 2, ty + 2, w - 4, th - 4, r == 0 ? 0 : 2, ColorUtil.fade(onCol, p));
                }
            }
        }
        return w;
    }

    /** Slider bar at {@code (x, y)}, {@code w} wide, with {@code frac} (0-1) filled. */
    public static void slider(Ui ui, int x, int y, int w, float frac, boolean hovered, Object key) {
        Theme t = ui.t;
        float hp = ui.hoverAnim(List.of("slider", key), hovered);
        float shown = ui.anim(List.of("sliderv", key), frac, t.hoverSpeed * 1.5f);
        int r = t.cornerRadius == 0 ? 0 : 1;
        ui.round(x, y, w, 3, r, ui.col(ThemeColor.SLIDER_TRACK));
        int fw = Math.round(w * Math.max(0f, Math.min(1f, shown)));
        ui.round(x, y, fw, 3, r, ui.col(ThemeColor.SLIDER_FILL));
        int ks = 5 + Math.round(hp * 2);
        int kx = x + fw - ks / 2;
        ui.round(Math.max(x - 1, Math.min(x + w - ks + 1, kx)), y + 1 - ks / 2, ks, ks, t.cornerRadius == 0 ? 0 : ks / 2,
                ColorUtil.lerp(ui.col(ThemeColor.SLIDER_FILL), 0xFFFFFFFF, 0.35f + 0.3f * hp));
    }

    /** A rounded button; {@code primary} fills it with the accent. Returns nothing; clicks run {@code action}. */
    public static void button(Ui ui, int x, int y, int w, int h, String label, String tag, boolean primary, Runnable action) {
        Theme t = ui.t;
        boolean hover = ui.hovered(x, y, w, h);
        float hp = ui.hoverAnim(List.of("btn", tag), hover);
        int fill = primary ? ui.col(ThemeColor.ACCENT) : ui.col(ThemeColor.PANEL);
        ui.round(x, y, w, h, t.cornerRadius, fill);
        if (!primary && (t.outline || ColorUtil.alpha(fill) < 0x40)) {
            ui.roundOutline(x, y, w, h, t.cornerRadius, ui.col(ThemeColor.OUTLINE));
        }
        if (hp > 0.01f) {
            ui.round(x, y, w, h, t.cornerRadius, ColorUtil.fade(primary ? 0x30FFFFFF : ui.col(ThemeColor.HOVER), hp));
        }
        int tc = primary ? ui.onColor(fill) : ui.col(ThemeColor.TEXT);
        String s = ui.fit(label, w - 4);
        ui.textV(s, x + (w - ui.textW(s)) / 2, y, h, tc);
        ui.hit(x, y, w, h, tag, (b, mx, my) -> {
            if (b == 0) {
                action.run();
                return true;
            }
            return false;
        });
    }

    /** Draws an editable text field; clicking focuses it. */
    public static void textField(Ui ui, TextField f, int x, int y, int w, int h, String placeholder, String tag) {
        Theme t = ui.t;
        boolean focused = ui.host.isFocused(f);
        boolean hover = ui.hovered(x, y, w, h);
        float fp = ui.anim(List.of("focus", f), focused ? 1f : 0f, t.hoverSpeed);
        ui.round(x, y, w, h, t.cornerRadius, ui.col(ThemeColor.PANEL));
        int border = ColorUtil.lerp(hover ? ColorUtil.lerp(ui.col(ThemeColor.OUTLINE), ui.col(ThemeColor.MUTED_TEXT), 0.5f)
                : ui.col(ThemeColor.OUTLINE), ui.col(ThemeColor.ACCENT), fp);
        ui.roundOutline(x, y, w, h, t.cornerRadius, border);
        int pad = Math.max(3, t.padding - 1);
        int inner = w - 2 * pad;
        ui.pushClip(x + 1, y, w - 2, h);
        if (f.text().isEmpty()) {
            if (!focused || placeholder.length() > 0) {
                ui.textV(ui.fit(placeholder, inner), x + pad, y, h, ui.col(ThemeColor.MUTED_TEXT));
            }
        }
        String s = f.text();
        int tx = x + pad;
        int tw = ui.textW(s);
        if (tw > inner - 4) {
            tx -= tw - (inner - 4);
        }
        if (!s.isEmpty()) {
            ui.textV(s, tx, y, h, ui.col(ThemeColor.TEXT));
        }
        if (focused && (Clock.now() / 500) % 2 == 0) {
            int cx = s.isEmpty() ? x + pad : tx + tw + 1;
            ui.rect(cx, y + (h - ui.textH()) / 2, 1, ui.textH(), ui.col(ThemeColor.ACCENT));
        }
        ui.popClip();
        ui.hit(x, y, w, h, tag, (b, mx, my) -> {
            if (b == 1) {
                f.set("");
            }
            ui.host.focus(f);
            return true;
        });
    }

    // ── Settings editor ──

    /** Height {@link #settings} will use for {@code m} (lets styles size panels before drawing). */
    public static int settingsHeight(Ui ui, StyleState st, Module m) {
        int rowH = ui.t.rowHeight;
        int h = 0;
        for (Setting<?> s : m.displaySettings()) {
            if (s.isVisible()) {
                h += settingHeight(ui, st, m, s);
            }
        }
        return h + rowH; // keybind row
    }

    private static int settingHeight(Ui ui, StyleState st, Module m, Setting<?> s) {
        int rowH = ui.t.rowHeight;
        if (s instanceof NumberSetting) {
            return rowH + 5;
        }
        if (s instanceof StringListSetting sl && st.expanded.contains(listKey(m, s))) {
            return rowH + sl.get().size() * (rowH - 2) + rowH + 2;
        }
        return rowH;
    }

    private static String listKey(Module m, Setting<?> s) {
        return "list:" + m.getName() + "/" + s.getName();
    }

    /**
     * Draws every setting of {@code m} plus its keybind row in the column {@code (x, y, w)} and
     * returns the height used. Interaction: boolean click toggles; slider click/drag sets; mode
     * click opens its options in a dropdown; text is typed into its field; string list click expands (box switches an
     * entry off and on, × removes it, field and + add);
     * keybind click listens for a key (Esc/Backspace unbinds), right-click unbinds.
     */
    public static int settings(Ui ui, StyleState st, Module m, int x, int y, int w) {
        Theme t = ui.t;
        int rowH = t.rowHeight;
        int pad = t.padding;
        int cy = y;
        String id = m.getName();
        int label = ui.col(ThemeColor.TEXT);
        int muted = ui.col(ThemeColor.MUTED_TEXT);
        int accent = ui.col(ThemeColor.ACCENT);
        for (Setting<?> s : m.displaySettings()) {
            if (!s.isVisible()) {
                continue;
            }
            int h = settingHeight(ui, st, m, s);
            String tag = "setting:" + id + "/" + s.getName();
            boolean hover = ui.hovered(x, cy, w, h);
            float hp = ui.hoverAnim(List.of("set", tag), hover);
            if (hp > 0.01f) {
                ui.rect(x, cy, w, h, ColorUtil.fade(ui.col(ThemeColor.HOVER), hp));
            }
            ui.host.hoverTooltip(ui, List.of("setdesc", tag), hover, s.getDescription());
            if (s instanceof BooleanSetting b) {
                int tw = toggleWidth(t);
                ui.textV(ui.fit(s.getName(), w - 2 * pad - tw - 4), x + pad, cy, rowH, label);
                toggle(ui, x + w - pad - tw, cy, rowH, b.isEnabled(), tag);
                ui.hit(x, cy, w, h, tag, (btn, mx, my) -> {
                    b.set(!b.isEnabled());
                    return true;
                });
            } else if (s instanceof NumberSetting n) {
                String v = format(n);
                ui.textV(ui.fit(s.getName(), w - 2 * pad - ui.textW(v) - 4), x + pad, cy, rowH, label);
                ui.textRight(v, x + w - pad, cy, rowH, accent);
                int sx = x + pad, sw = w - 2 * pad;
                double range = n.getMax() - n.getMin();
                float frac = range <= 0 ? 0f : (float) ((n.getDouble() - n.getMin()) / range);
                slider(ui, sx, cy + rowH, sw, frac, hover, tag);
                ui.hit(x, cy, w, h, "slider:" + id + "/" + s.getName(), (btn, mx, my) -> {
                    Ui.Drag drag = (dx, dy) -> setFromMouse(n, sx, sw, dx);
                    drag.drag(mx, my);
                    ui.host.beginDrag(drag);
                    return true;
                });
            } else if (s instanceof ModeSetting md) {
                // A value box with an arrow; a click opens the options below it (ClickGuiScreen draws the list).
                boolean open = ui.host.dropdownOpen(tag);
                float op = ui.anim(List.of("ddopen", tag), open ? 1f : 0f, t.hoverSpeed);
                String arrow = open ? "▴" : "▾";
                int bw = Math.min(w / 2, ui.textW(md.getSelected()) + ui.textW(arrow) + 14);
                int bh = rowH - 4;
                int bx = x + w - pad - bw, by = cy + 2;
                int br = Math.min(t.cornerRadius + 1, bh / 2);
                ui.textV(ui.fit(s.getName(), bx - x - pad - 4), x + pad, cy, rowH, label);
                ui.round(bx, by, bw, bh, br, ColorUtil.lerp(ui.col(ThemeColor.BACKGROUND), ui.col(ThemeColor.PANEL), 0.5f));
                ui.roundOutline(bx, by, bw, bh, br, ColorUtil.lerp(ui.col(ThemeColor.OUTLINE), accent, Math.max(op, hp * 0.6f)));
                ui.textV(ui.fit(md.getSelected(), bw - ui.textW(arrow) - 12), bx + 5, by, bh, open ? accent : label);
                ui.textRight(arrow, bx + bw - 5, by, bh, ColorUtil.lerp(muted, accent, Math.max(op, hp)));
                ui.host.dropdownAnchor(tag, bx, by, bw, bh);
                ui.hit(x, cy, w, h, tag, (btn, mx, my) -> {
                    if (btn > 1) {
                        return false;
                    }
                    ui.host.toggleDropdown(md, tag);
                    return true;
                });
            } else if (s instanceof StringListSetting sl) {
                String key = listKey(m, s);
                boolean open = st.expanded.contains(key);
                int on = sl.active().size();
                String count = (on < sl.get().size() ? on + "/" : "") + sl.get().size() + (open ? " ▾" : " ▸");
                ui.textV(ui.fit(s.getName(), w - 2 * pad - ui.textW(count) - 4), x + pad, cy, rowH, label);
                ui.textRight(count, x + w - pad, cy, rowH, muted);
                ui.hit(x, cy, w, rowH, tag, (btn, mx, my) -> {
                    st.toggleExpanded(key);
                    return true;
                });
                if (open) {
                    int ey = cy + rowH;
                    List<String> items = sl.get();
                    int ih = rowH - 2;
                    for (int i = 0; i < items.size(); i++) {
                        final int idx = i;
                        String item = items.get(i);
                        int tx = x + pad + 4;
                        if (sl.isCheckable()) {
                            boolean ticked = sl.isActive(item);
                            checkBox(ui, x + pad, ey, ih, ticked, List.of(key, item));
                            tx = x + pad + CHECK + 4;
                            ui.hit(x, ey, w, ih, "listtoggle:" + id + "/" + s.getName() + "/" + i, (btn, mx, my) -> {
                                sl.setActive(item, !sl.isActive(item));
                                return true;
                            });
                            ui.textV(ui.fit(item, x + w - pad - 12 - tx), tx, ey, ih, ticked ? label : muted);
                        } else {
                            ui.rect(x + pad, ey + 2, 1, ih - 4, accent);
                            ui.textV(ui.fit(item, w - 3 * pad - 12), tx, ey, ih, label);
                        }
                        int xx = x + w - pad - ui.textW("×");
                        boolean xh = ui.hovered(xx - 2, ey, ui.textW("×") + 4, ih);
                        ui.textV("×", xx, ey, ih, xh ? 0xFFEF4444 : muted);
                        ui.hit(xx - 2, ey, ui.textW("×") + 4, ih, "listremove:" + id + "/" + s.getName() + "/" + i,
                                (btn, mx, my) -> {
                                    sl.remove(idx);
                                    return true;
                                });
                        ey += ih;
                    }
                    TextField add = ui.host.listInput(key, sl);
                    int ph = rowH - 1;
                    textField(ui, add, x + pad, ey + 1, w - 2 * pad - ph - 2, ph, "add…", "listadd:" + id + "/" + s.getName());
                    int px = x + w - pad - ph;
                    boolean ready = !add.text().isBlank();
                    float pp = ui.hoverAnim(List.of("listplus", key), ui.hovered(px, ey + 1, ph, ph));
                    ui.round(px, ey + 1, ph, ph, t.cornerRadius, ready ? accent : ui.col(ThemeColor.PANEL));
                    ui.roundOutline(px, ey + 1, ph, ph, t.cornerRadius,
                            ColorUtil.lerp(ready ? accent : ui.col(ThemeColor.OUTLINE), accent, pp));
                    int plus = ready ? ui.onColor(accent) : ColorUtil.lerp(muted, accent, pp);
                    int arm = 5, mx0 = px + (ph - arm) / 2, my0 = ey + 1 + (ph - arm) / 2;
                    ui.rect(mx0, my0 + arm / 2, arm, 1, plus);
                    ui.rect(mx0 + arm / 2, my0, 1, arm, plus);
                    ui.hit(px, ey + 1, ph, ph, "listplus:" + id + "/" + s.getName(), (btn, mx, my) -> {
                        add.submit();
                        ui.host.focus(add);
                        return true;
                    });
                }
            } else if (s instanceof StringSetting text) {
                int fw = w / 2;
                ui.textV(ui.fit(s.getName(), w - fw - 2 * pad - 4), x + pad, cy, rowH, label);
                textField(ui, ui.host.textInput(text), x + w - pad - fw, cy + 1, fw, rowH - 2, "", tag);
            } else {
                ui.textV(s.getName() + ": " + s.serialize(), x + pad, cy, rowH, muted);
            }
            cy += h;
        }
        // Keybind row
        String tag = "bind:" + id;
        boolean listening = ui.host.isBinding(m);
        boolean hover = ui.hovered(x, cy, w, rowH);
        float hp = ui.hoverAnim(List.of("set", tag), hover);
        if (hp > 0.01f) {
            ui.rect(x, cy, w, rowH, ColorUtil.fade(ui.col(ThemeColor.HOVER), hp));
        }
        String key = ClickGuiScreen.boundKeyName(m);
        String preview = listening ? ClickGuiScreen.bindingPreview() : null;
        String v = listening ? (preview != null ? preview : "press a key…") : key == null ? "none" : key;
        ui.textV("Keybind", x + pad, cy, rowH, muted);
        int bw = ui.textW(v) + 8;
        int bx = x + w - pad - bw;
        int by = cy + 2, bh = rowH - 4;
        ui.round(bx, by, bw, bh, t.cornerRadius, listening ? accent : ui.col(ThemeColor.PANEL));
        ui.roundOutline(bx, by, bw, bh, t.cornerRadius, listening ? accent : ui.col(ThemeColor.OUTLINE));
        ui.textV(v, bx + 4, by, bh, listening ? ui.onColor(accent) : key == null ? muted : label);
        ui.hit(x, cy, w, rowH, tag, (btn, mx, my) -> {
            if (btn == 1) {
                ui.host.unbind(m);
            } else {
                ui.host.startBinding(m);
            }
            return true;
        });
        ui.host.hoverTooltip(ui, List.of("binddesc", tag), hover, "Click, then press a key or a combo (Ctrl / Shift / Alt + key). Esc / right-click clears.");
        cy += rowH;
        return cy - y;
    }

    /** Side of a list entry's check box, pixels. */
    private static final int CHECK = 8;

    /** A check box in the row {@code (x, y, h)}: filled with a tick when on, an outline when off. */
    private static void checkBox(Ui ui, int x, int y, int h, boolean on, Object key) {
        float p = ui.anim(List.of("check", key), on ? 1f : 0f, ui.t.hoverSpeed);
        int by = y + (h - CHECK) / 2;
        int r = Math.min(ui.t.cornerRadius, 2);
        int accent = ui.col(ThemeColor.ACCENT);
        ui.round(x, by, CHECK, CHECK, r, ColorUtil.lerp(ui.col(ThemeColor.PANEL), accent, p));
        ui.roundOutline(x, by, CHECK, CHECK, r, ColorUtil.lerp(ui.col(ThemeColor.MUTED_TEXT), accent, p));
        if (p > 0.5f) {
            int tick = ui.onColor(accent);
            ui.rect(x + 2, by + 4, 1, 1, tick);
            ui.rect(x + 3, by + 5, 1, 1, tick);
            ui.rect(x + 4, by + 4, 1, 1, tick);
            ui.rect(x + 5, by + 3, 1, 1, tick);
        }
    }

    static void setFromMouse(NumberSetting n, int sx, int sw, double mx) {
        double frac = Math.max(0, Math.min(1, (mx - sx) / Math.max(1, sw)));
        double v = n.getMin() + frac * (n.getMax() - n.getMin());
        double step = n.getStep();
        if (step > 0) {
            v = n.getMin() + Math.round((v - n.getMin()) / step) * step;
        }
        n.set(Math.max(n.getMin(), Math.min(n.getMax(), v)));
    }

    /** Value text of a number setting with as many decimals as its step needs. */
    public static String format(NumberSetting n) {
        return format(n.getDouble(), n.getStep());
    }

    public static String format(double v, double step) {
        int decimals = 0;
        double s = step;
        while (decimals < 3 && s > 0 && Math.abs(s - Math.rint(s)) > 1e-9) {
            s *= 10;
            decimals++;
        }
        return decimals == 0 ? Long.toString(Math.round(v)) : String.format(Locale.ROOT, "%." + decimals + "f", v);
    }
}
